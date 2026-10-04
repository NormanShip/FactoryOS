package factoryos.persistence;

import factoryos.CommandExecutor;
import factoryos.CommandOutcome;
import factoryos.ProductionCompleted;
import factoryos.FactoryException;
import factoryos.FactoryOS;
import factoryos.FactoryReplay;
import factoryos.history.CommandKind;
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
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.FlywayException;

/**
 * 每请求独立连接；合作锁保护最新事实，InnoDB事务同时确认命令与幂等结果。
 *
 * <p>不保护绕过同名锁的直接SQL写者。关闭阻止新调用，已开始的调用自行完成并释放连接。
 */
public final class JdbcRequestService implements CommandExecutor {
    private static final String ACQUIRE_LOCK =
            "SELECT GET_LOCK(CONCAT('factoryos:', SHA1(DATABASE())), 2)";
    private static final String RELEASE_LOCK =
            "SELECT RELEASE_LOCK(CONCAT('factoryos:', SHA1(DATABASE())))";
    private final DatabaseSettings settings;
    private volatile boolean closed;

    public JdbcRequestService(DatabaseSettings settings) {
        this.settings = Objects.requireNonNull(settings, "settings");
        try {
            Flyway.configure().dataSource(settings.url(), settings.user(), settings.password())
                    .locations("classpath:db/migration").load().migrate();
        } catch (FlywayException migrationFailure) {
            throw new StoreException("database migration failed", migrationFailure);
        }
    }

    @Override
    public String execute(String command) {
        return execute(new CommandRequest(UUID.randomUUID().toString(), command)).valueOrThrow();
    }

    @Override
    public String execute(String requestKey, String command) {
        return execute(new CommandRequest(requestKey, command)).valueOrThrow();
    }

    // region reliable-request
    /** 先取得锁，再建立读取快照；等待锁之前不得读取旧工厂事实。 */
    public RequestResult execute(CommandRequest request) {
        Objects.requireNonNull(request, "request");
        if (closed) {
            throw new StoreException("request service is closed");
        }
        try (Connection connection = DriverManager.getConnection(
                settings.url(), settings.user(), settings.password())) {
            boolean locked = false;
            boolean transaction = false;
            boolean committing = false;
            RuntimeException operationFailure = null;
            try {
                acquireLock(connection);
                locked = true;
                connection.setAutoCommit(false);
                transaction = true;
                RequestResult result = savedResult(connection, request);
                if (result == null) {
                    FactoryOS factory = FactoryReplay.restore(loadCommands(connection));
                    Decision decision = decide(factory, request.command());
                    result = decision.result();
                    if (result.code() == null && result.result().startsWith("OK ")) {
                        long sequence = appendCommand(connection, request.command());
                        if (decision.productionCompleted().isPresent()) {
                            appendOutbox(connection, sequence, decision.productionCompleted().orElseThrow());
                        }
                    }
                    saveResult(connection, request, result);
                }
                committing = true;
                connection.commit();
                return result;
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
        } catch (SQLException connectionFailure) {
            throw new StoreException("database request connection failed; retry with the same request key",
                    connectionFailure);
        }
    }
    // endregion reliable-request

    private static Decision decide(FactoryOS factory, String command) {
        try {
            CommandOutcome outcome = factory.executeWithOutcome(command);
            return new Decision(RequestResult.success(outcome.result()), outcome.productionCompleted());
        } catch (FactoryException refusal) {
            return new Decision(RequestResult.refusal(refusal), Optional.empty());
        }
    }

    private record Decision(RequestResult result, Optional<ProductionCompleted> productionCompleted) {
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

    private static RequestResult savedResult(Connection connection, CommandRequest request)
            throws SQLException {
        try (PreparedStatement query = query(connection,
                "SELECT command_text, result_text, error_code, error_message "
                        + "FROM request_result WHERE request_key = ?")) {
            query.setString(1, request.requestKey());
            try (ResultSet row = query.executeQuery()) {
                if (!row.next()) {
                    return null;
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

    private static void saveResult(Connection connection, CommandRequest request, RequestResult result)
            throws SQLException {
        try (PreparedStatement insert = query(connection,
                "INSERT INTO request_result(request_key, command_text, result_text, error_code, error_message)"
                        + " VALUES (?, ?, ?, ?, ?)")) {
            insert.setString(1, request.requestKey());
            insert.setString(2, request.command());
            insert.setString(3, result.result());
            insert.setString(4, result.code() == null ? null : result.code().name());
            insert.setString(5, result.message());
            if (insert.executeUpdate() != 1) {
                throw new SQLException("request result insert affected unexpected rows");
            }
        }
    }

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
