package factoryos.persistence;

import factoryos.application.CommandRequest;
import factoryos.application.Commands;
import factoryos.application.RequestResult;
import factoryos.application.port.StoreException;
import factoryos.application.WorkshopService;
import factoryos.application.WorkshopSnapshot;
import factoryos.application.CommandOutcome;
import factoryos.domain.ProductionCompleted;
import factoryos.domain.FactoryException;
import factoryos.application.FactoryReplay;
import factoryos.history.CommandKind;
import factoryos.governance.AccessException;
import factoryos.governance.AccessPolicy;
import factoryos.governance.Actor;
import factoryos.governance.Role;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * 每请求独立连接；合作锁保护最新事实，InnoDB事务同时确认命令与幂等结果。
 *
 * <p>不保护绕过同名锁的直接SQL写者。关闭阻止新调用，已开始的调用自行完成并释放连接。
 */
public final class JdbcRequestService implements WorkshopService {
    private static final String ACQUIRE_LOCK =
            "SELECT GET_LOCK(CONCAT('factoryos:', SHA1(DATABASE())), 2)";
    private static final String RELEASE_LOCK =
            "SELECT RELEASE_LOCK(CONCAT('factoryos:', SHA1(DATABASE())))";
    private final DatabaseSettings settings;
    private final boolean governed;
    private final AccessPolicy accessPolicy = new AccessPolicy();
    private volatile boolean closed;

    public JdbcRequestService(DatabaseSettings settings) {
        this(settings, SchemaBootstrap.Mode.AUTO_LOCAL);
    }

    public JdbcRequestService(DatabaseSettings settings, SchemaBootstrap.Mode mode) {
        this(settings, mode, false);
    }

    private JdbcRequestService(DatabaseSettings settings, SchemaBootstrap.Mode mode, boolean governed) {
        this.settings = Objects.requireNonNull(settings, "settings");
        this.governed = governed;
        SchemaBootstrap.prepare(settings, mode);
    }

    public static JdbcRequestService governed(DatabaseSettings settings) {
        return new JdbcRequestService(settings, SchemaBootstrap.Mode.REQUIRE_CURRENT, true);
    }

    @Override
    public String execute(String command) {
        return execute(new CommandRequest(UUID.randomUUID().toString(), command)).valueOrThrow();
    }

    @Override
    public String execute(String requestKey, String command) {
        return execute(new CommandRequest(requestKey, command)).valueOrThrow();
    }

    @Override
    public String execute(Actor actor, String requestKey, String command) {
        return execute(actor, new CommandRequest(requestKey == null
                ? UUID.randomUUID().toString() : requestKey, command)).valueOrThrow();
    }

    /** 一个有序 SELECT 读取同一个已提交视图。和历史页一样，读取不写业务日志和请求台账。 */
    @Override
    public WorkshopSnapshot snapshot() {
        if (closed) {
            throw new StoreException("request service is closed");
        }
        try (Connection connection = DriverManager.getConnection(
                settings.url(), settings.user(), settings.password())) {
            return FactoryReplay.restore(loadCommands(connection)).snapshot();
        } catch (SQLException failure) {
            throw new StoreException("cannot read workshop snapshot", failure);
        }
    }

    // region reliable-request
    /** 先取得锁，再建立读取快照；等待锁之前不得读取旧工厂事实。 */
    public RequestResult execute(CommandRequest request) {
        if (governed) {
            throw new AccessException(403, "FORBIDDEN", "governed requests require an explicit actor");
        }
        return execute(Actor.localTeaching(), request);
    }

    /** 授权先于旧结果复用；审计与本次确认共享事务，token不进入持久层。 */
    public RequestResult execute(Actor actor, CommandRequest request) {
        Objects.requireNonNull(actor, "actor");
        Objects.requireNonNull(request, "request");
        if (governed && actor.role() == Role.LOCAL_TEACHING) {
            throw new AccessException(403, "FORBIDDEN", "teaching identity is unavailable in governed mode");
        }
        if (closed) {
            throw new StoreException("request service is closed");
        }
        try (Connection connection = DriverManager.getConnection(
                settings.url(), settings.user(), settings.password())) {
            boolean locked = false;
            boolean transaction = false;
            boolean committing = false;
            RuntimeException operationFailure = null;
            RuntimeException confirmedRefusal = null;
            RequestResult result = null;
            try {
                acquireLock(connection);
                locked = true;
                connection.setAutoCommit(false);
                transaction = true;
                try {
                    accessPolicy.authorize(actor, request.command());
                } catch (AccessException forbidden) {
                    confirmedRefusal = forbidden;
                    appendAudit(connection, actor, request, "FORBIDDEN", false,
                            null, forbidden.code(), forbidden.getMessage());
                }
                if (confirmedRefusal == null) {
                    try {
                        result = savedResult(connection, actor, request);
                    } catch (AccessException wrongActor) {
                        confirmedRefusal = wrongActor;
                        appendAudit(connection, actor, request, "KEY_CONFLICT", false,
                                null, wrongActor.code(), wrongActor.getMessage());
                    } catch (FactoryException conflict) {
                        confirmedRefusal = conflict;
                        appendAudit(connection, actor, request, "KEY_CONFLICT", false,
                                null, conflict.code().name(), conflict.getMessage());
                    }
                    if (confirmedRefusal == null) {
                        boolean retry = result != null;
                        if (!retry) {
                            Commands factory = FactoryReplay.restore(loadCommands(connection));
                            Decision decision = decide(factory, request.command());
                            result = decision.result();
                            if (decision.change().isPresent()) {
                                CommandOutcome change = decision.change().orElseThrow();
                                long sequence = appendCommand(connection, request.command());
                                if (change.productionCompleted().isPresent()) {
                                    appendOutbox(connection, sequence,
                                            change.productionCompleted().orElseThrow());
                                }
                            }
                            saveResult(connection, actor, request, result);
                        }
                        appendAudit(connection, actor, request,
                                result.code() == null ? "SUCCESS" : "BUSINESS_REFUSAL", retry,
                                result.result(), result.code() == null ? null : result.code().name(),
                                result.message());
                    }
                }
                committing = true;
                connection.commit();
            } catch (SQLException sqlFailure) {
                rollback(connection, transaction, sqlFailure);
                operationFailure = new StoreException(committing
                        ? "cannot confirm request commit; retry with the same request key"
                        : "cannot execute database request", sqlFailure);
                throw operationFailure;
            } catch (RuntimeException failure) {
                rollback(connection, transaction, failure);
                operationFailure = failure;
                throw failure;
            } finally {
                if (locked) {
                    try {
                        releaseLock(connection);
                    } catch (SQLException cleanupFailure) {
                        if (operationFailure != null) {
                            operationFailure.addSuppressed(cleanupFailure);
                        } else {
                            throw new StoreException(
                                    "cannot confirm request cleanup; retry with the same request key",
                                    cleanupFailure);
                        }
                    }
                }
            }
            // 拒绝尝试的审计已确认；不能把它与未确认事务的失败混为一谈。
            if (confirmedRefusal != null) {
                throw confirmedRefusal;
            }
            return result;
        } catch (SQLException connectionFailure) {
            throw new StoreException("database request connection failed; retry with the same request key",
                    connectionFailure);
        }
    }
    // endregion reliable-request

    private static Decision decide(Commands factory, String command) {
        try {
            CommandOutcome outcome = factory.executeWithOutcome(command);
            return new Decision(RequestResult.success(outcome.result()),
                    outcome.effect() == CommandOutcome.Effect.MUTATION ? Optional.of(outcome) : Optional.empty());
        } catch (FactoryException refusal) {
            return new Decision(RequestResult.refusal(refusal), Optional.empty());
        }
    }

    private record Decision(RequestResult result, Optional<CommandOutcome> change) {
    }

    private static void acquireLock(Connection connection) throws SQLException {
        try (PreparedStatement lock = query(connection, ACQUIRE_LOCK);
                ResultSet result = lock.executeQuery()) {
            if (!result.next() || result.getInt(1) != 1) {
                throw new StoreException("database request lock timed out or was unavailable");
            }
        }
    }

    private static void releaseLock(Connection connection) throws SQLException {
        try (PreparedStatement unlock = query(connection, RELEASE_LOCK);
                ResultSet result = unlock.executeQuery()) {
            if (!result.next() || result.getInt(1) != 1) {
                throw new SQLException("request did not release its database lock");
            }
        }
    }

    private static RequestResult savedResult(Connection connection, Actor actor, CommandRequest request)
            throws SQLException {
        try (PreparedStatement query = query(connection,
                "SELECT command_text, result_text, error_code, error_message, actor_id, actor_role "
                        + "FROM request_result WHERE request_key = ?")) {
            query.setString(1, request.requestKey());
            try (ResultSet row = query.executeQuery()) {
                if (!row.next()) {
                    return null;
                }
                if (!actor.id().equals(row.getString(5)) || !actor.role().name().equals(row.getString(6))) {
                    throw new AccessException(403, "FORBIDDEN", "request key belongs to another actor");
                }
                if (!request.command().equals(row.getString(1))) {
                    throw new FactoryException(FactoryException.Code.STATE_CONFLICT,
                            "request key already belongs to another command");
                }
                try {
                    String code = row.getString(3);
                    return new RequestResult(row.getString(2),
                            code == null ? null : FactoryException.Code.valueOf(code), row.getString(4));
                } catch (IllegalArgumentException corruptResult) {
                    throw new StoreException("stored request result is invalid", corruptResult);
                }
            }
        }
    }

    private static java.util.List<String> loadCommands(Connection connection) throws SQLException {
        ArrayList<String> commands = new ArrayList<>();
        try (PreparedStatement query = query(connection,
                "SELECT command_text FROM command_journal ORDER BY sequence_number");
                ResultSet rows = query.executeQuery()) {
            while (rows.next()) {
                commands.add(rows.getString(1));
            }
        }
        return java.util.List.copyOf(commands);
    }

    private static long appendCommand(Connection connection, String command) throws SQLException {
        try (PreparedStatement append = connection.prepareStatement(
                "INSERT INTO command_journal(command_text, command_kind) VALUES (?, ?)",
                Statement.RETURN_GENERATED_KEYS)) {
            append.setQueryTimeout(5);
            append.setString(1, command);
            append.setString(2, CommandKind.fromCommand(command).name());
            if (append.executeUpdate() != 1) {
                throw new SQLException("journal append affected unexpected rows");
            }
            try (ResultSet keys = append.getGeneratedKeys()) {
                if (!keys.next() || keys.getLong(1) <= 0) {
                    throw new SQLException("journal append has no generated sequence");
                }
                return keys.getLong(1);
            }
        }
    }

    // region transactional-outbox
    /** 与journal和request_result共用当前事务；插入失败不能留下已确认完工。 */
    private static void appendOutbox(Connection connection, long sequence, ProductionCompleted completed)
            throws SQLException {
        try (PreparedStatement insert = query(connection,
                "INSERT INTO production_outbox(event_id, production_id, product_code, product_pieces)"
                        + " VALUES (?, ?, ?, ?)")) {
            insert.setLong(1, sequence);
            insert.setString(2, completed.productionId());
            insert.setString(3, completed.productCode());
            insert.setInt(4, completed.productPieces());
            if (insert.executeUpdate() != 1) {
                throw new SQLException("outbox insert affected unexpected rows");
            }
        }
    }
    // endregion transactional-outbox

    private static void saveResult(Connection connection, Actor actor, CommandRequest request,
            RequestResult result)
            throws SQLException {
        try (PreparedStatement insert = query(connection,
                "INSERT INTO request_result(request_key, command_text, result_text, error_code, error_message,"
                        + " actor_id, actor_role) VALUES (?, ?, ?, ?, ?, ?, ?)")) {
            insert.setString(1, request.requestKey());
            insert.setString(2, request.command());
            insert.setString(3, result.result());
            insert.setString(4, result.code() == null ? null : result.code().name());
            insert.setString(5, result.message());
            insert.setString(6, actor.id());
            insert.setString(7, actor.role().name());
            if (insert.executeUpdate() != 1) {
                throw new SQLException("request result insert affected unexpected rows");
            }
        }
    }

    // region transactional-actor-audit
    /** 不引用ledger外键：越权及key冲突只有尝试，没有新的业务确认。 */
    private static void appendAudit(Connection connection, Actor actor, CommandRequest request,
            String outcome, boolean retry, String result, String errorCode, String errorMessage)
            throws SQLException {
        try (PreparedStatement insert = query(connection,
                "INSERT INTO request_audit(actor_id, actor_role, request_key, command_text, outcome_code,"
                        + " is_retry, result_text, error_code, error_message) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
            insert.setString(1, actor.id());
            insert.setString(2, actor.role().name());
            insert.setString(3, request.requestKey());
            insert.setString(4, request.command());
            insert.setString(5, outcome);
            insert.setBoolean(6, retry);
            insert.setString(7, result);
            insert.setString(8, errorCode);
            insert.setString(9, errorMessage);
            if (insert.executeUpdate() != 1) {
                throw new SQLException("request audit insert affected unexpected rows");
            }
        }
    }
    // endregion transactional-actor-audit

    private static PreparedStatement query(Connection connection, String sql) throws SQLException {
        PreparedStatement statement = connection.prepareStatement(sql);
        try {
            statement.setQueryTimeout(5);
            return statement;
        } catch (SQLException configurationFailure) {
            try {
                statement.close();
            } catch (SQLException closeFailure) {
                configurationFailure.addSuppressed(closeFailure);
            }
            throw configurationFailure;
        }
    }

    private static void rollback(Connection connection, boolean transaction, Throwable failure) {
        if (transaction) {
            try {
                connection.rollback();
            } catch (SQLException rollbackFailure) {
                failure.addSuppressed(rollbackFailure);
            }
        }
    }

    @Override
    public void close() {
        closed = true;
    }
}
