package factoryos.experiment.distributed;

import factoryos.application.Commands;
import factoryos.application.FactoryReplay;
import factoryos.application.port.StoreException;
import factoryos.domain.ProductionCompleted;
import factoryos.events.OutboxEvent;
import factoryos.governance.Actor;
import factoryos.governance.Role;
import factoryos.persistence.DatabaseSettings;
import factoryos.persistence.JdbcRequestService;
import factoryos.persistence.SchemaBootstrap;
import java.net.URI;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** 初始必须空；清理前重新核对本轮十条合成事实归属，不接受任意测试库数据。 */
final class ExperimentDatabase {
    static final List<String> SEED = List.of(
            "material add WOOD-BOARD RAW", "material add SHELF PRODUCT",
            "purchase create PC-100 WOOD-BOARD 100 controlled", "purchase approve PC-100",
            "purchase receive PC-100",
            "production create T-10 SHELF WOOD-BOARD 10 2 controlled", "production approve T-10",
            "production issue T-10", "production quality T-10 PASS", "production complete T-10");
    private static final List<String> EXPECTED = List.of(
            "OK material WOOD-BOARD RAW", "OK material SHELF PRODUCT", "OK purchase PC-100 DRAFT",
            "OK purchase PC-100 APPROVED", "OK purchase PC-100 RECEIVED", "OK production T-10 DRAFT",
            "OK production T-10 APPROVED", "OK production T-10 ISSUED", "OK production T-10 QUALITY_PASSED",
            "OK production T-10 COMPLETED");
    private static final Set<String> TABLES = Set.of("command_journal", "request_result", "request_audit",
            "production_outbox", "production_completion_receipt", "flyway_schema_history");
    private static final List<String> FACTS = List.of("request_audit", "production_completion_receipt",
            "production_outbox", "request_result", "command_journal");
    final DatabaseSettings maintenance;
    final DatabaseSettings producer;
    final DatabaseSettings receiver;
    private final ExperimentChecks checks;

    ExperimentDatabase(ExperimentChecks checks) throws SQLException {
        this.checks = checks;
        maintenance = guarded(System.getenv("FACTORYOS_TEST_JDBC_URL"),
                System.getenv("FACTORYOS_JDBC_USER"), System.getenv("FACTORYOS_JDBC_PASSWORD"));
        producer = environment("FACTORYOS_RUNTIME_JDBC_");
        receiver = environment("FACTORYOS_RECEIPT_JDBC_");
        if (new HashSet<>(List.of(maintenance.user(), producer.user(), receiver.user())).size() != 3
                || port(maintenance) != port(producer) || port(producer) != port(receiver)) {
            throw new StoreException("experiment requires three distinct accounts on one owned loopback instance");
        }
        for (DatabaseSettings settings : List.of(maintenance, producer, receiver)) {
            SchemaBootstrap.prepare(settings, SchemaBootstrap.Mode.REQUIRE_CURRENT);
        }
        requireKnownSchema();
        requireEmpty();
        verifyAccountsAndReceiverPermissions();
    }

    static DatabaseSettings environment(String prefix) {
        return guarded(System.getenv(prefix + "URL"), System.getenv(prefix + "USER"),
                System.getenv(prefix + "PASSWORD"));
    }

    private static DatabaseSettings guarded(String url, String user, String password) {
        if (url == null || !url.matches("jdbc:mysql://(?:127\\.0\\.0\\.1|localhost):[0-9]{1,5}"
                + "/factoryos_teaching_test(?:\\?[^\\r\\n]*)?")) {
            throw new StoreException("distributed experiment requires exact factoryos_teaching_test");
        }
        return new DatabaseSettings(url, user, password);
    }

    private static int port(DatabaseSettings settings) {
        return URI.create(settings.url().substring("jdbc:".length())).getPort();
    }

    private void verifyAccountsAndReceiverPermissions() throws SQLException {
        for (DatabaseSettings settings : List.of(maintenance, producer, receiver)) {
            try (Connection connection = open(settings);
                    PreparedStatement query = statement(connection,
                            "SELECT SUBSTRING_INDEX(CURRENT_USER(), '@', 1)");
                    ResultSet row = query.executeQuery()) {
                checks.require("actual-account-row", row.next());
                checks.equal("actual-authenticated-account", settings.user(), row.getString(1));
            }
        }
        receiverDenied("receipt-account-cannot-read-journal", "SELECT command_text FROM command_journal");
        receiverDenied("receipt-account-cannot-update-effect",
                "UPDATE production_completion_receipt SET product_pieces = 999");
        receiverDenied("receipt-account-cannot-delete-dedup", "DELETE FROM production_completion_receipt");
    }

    private void receiverDenied(String name, String sql) throws SQLException {
        boolean denied = false;
        try (Connection connection = open(receiver);
                PreparedStatement query = statement(connection, sql)) {
            query.execute();
        } catch (SQLException permissionFailure) {
            checks.equal(name + "-sql-state", "42000", permissionFailure.getSQLState());
            checks.require(name + "-privilege-code",
                    permissionFailure.getErrorCode() == 1142 || permissionFailure.getErrorCode() == 1143);
            denied = true;
        }
        checks.require(name + "-denied", denied);
    }

    private void requireKnownSchema() throws SQLException {
        Set<String> tables = new HashSet<>(strings(
                "SELECT table_name FROM information_schema.tables"
                        + " WHERE table_schema = DATABASE() AND table_type = 'BASE TABLE'"));
        if (!TABLES.equals(tables) || count("SELECT COUNT(*) FROM information_schema.triggers"
                + " WHERE trigger_schema = DATABASE()") != 0
                || count("SELECT COUNT(*) FROM information_schema.routines WHERE routine_schema = DATABASE()") != 0
                || count("SELECT COUNT(*) FROM information_schema.events WHERE event_schema = DATABASE()") != 0
                || count("SELECT COUNT(*) FROM information_schema.tables"
                        + " WHERE table_schema = DATABASE()") != TABLES.size()) {
            throw new StoreException("unknown schema objects cannot be cleared by the experiment");
        }
    }

    void requireEmpty() throws SQLException {
        for (String table : FACTS) {
            if (count("SELECT COUNT(*) FROM " + table) != 0) {
                throw new StoreException("initial experiment facts must be empty; unknown data is never deleted");
            }
        }
    }

    OutboxEvent seed() throws SQLException {
        requireEmpty();
        try (JdbcRequestService service = JdbcRequestService.governed(producer)) {
            for (int index = 0; index < SEED.size(); index++) {
                checks.equal("seed-command-" + index, EXPECTED.get(index),
                        service.execute(new Actor("manager", Role.MANAGER), key(index), SEED.get(index)));
            }
        }
        checks.equal("seed-journal", 10, count("SELECT COUNT(*) FROM command_journal"));
        checks.equal("seed-ledger", 10, count("SELECT COUNT(*) FROM request_result"));
        checks.equal("seed-audit", 10, count("SELECT COUNT(*) FROM request_audit"));
        checks.equal("seed-outbox", 1, count("SELECT COUNT(*) FROM production_outbox"));
        return event();
    }

    OutboxEvent event() throws SQLException {
        try (Connection connection = open(maintenance);
                PreparedStatement query = statement(connection,
                        "SELECT event_id, production_id, product_code, product_pieces FROM production_outbox");
                ResultSet result = query.executeQuery()) {
            if (!result.next()) {
                throw new AssertionError("one synthetic production event is required");
            }
            OutboxEvent event = new OutboxEvent(result.getLong(1),
                    new ProductionCompleted(result.getString(2), result.getString(3), result.getInt(4)));
            if (result.next()) {
                throw new AssertionError("unexpected extra event");
            }
            return event;
        }
    }

    void facts(String name, int receipts, int pending) throws SQLException {
        checks.equal(name + "-receipt-count", receipts, count("SELECT COUNT(*) FROM production_completion_receipt"));
        checks.equal(name + "-pending-count", pending,
                count("SELECT COUNT(*) FROM production_outbox WHERE delivered_at IS NULL"));
        checks.equal(name + "-journal", SEED, journal());
        Commands factory = FactoryReplay.restore(journal());
        checks.equal(name + "-raw-80", "STOCK WOOD-BOARD 80", factory.execute("stock WOOD-BOARD"));
        checks.equal(name + "-product-10", "STOCK SHELF 10", factory.execute("stock SHELF"));
        checks.equal(name + "-task-completed", "PRODUCTION T-10 SHELF WOOD-BOARD 10 2 COMPLETED",
                factory.execute("production show T-10"));
        if (receipts == 1) {
            OutboxEvent expected = event();
            try (Connection connection = open(maintenance);
                    PreparedStatement query = statement(connection,
                            "SELECT event_id, production_id, product_code, product_pieces"
                                    + " FROM production_completion_receipt");
                    ResultSet row = query.executeQuery()) {
                checks.require(name + "-receipt-exists", row.next());
                checks.equal(name + "-receipt-payload", expected, new OutboxEvent(row.getLong(1),
                        new ProductionCompleted(row.getString(2), row.getString(3), row.getInt(4))));
            }
        }
        System.out.println("FACTS " + name + " receipts=" + receipts + " pending=" + pending + " raw=80 product=10");
    }

    void clearOwned() throws SQLException {
        // 协调器独占合成测试库；这些ownership核对不替代其他直接SQL写者的并发隔离。
        requireKnownSchema();
        List<String> journal = journal();
        if (journal.size() > SEED.size() || !journal.equals(SEED.subList(0, journal.size()))) {
            throw new StoreException("journal does not belong to this synthetic experiment");
        }
        if (count("SELECT COUNT(*) FROM request_result") != journal.size()
                || count("SELECT COUNT(*) FROM request_audit") != journal.size()) {
            throw new StoreException("unowned request or audit facts prevent cleanup");
        }
        for (int index = 0; index < journal.size(); index++) {
            try (Connection connection = open(maintenance);
                    PreparedStatement query = statement(connection,
                            "SELECT command_text, actor_id, actor_role, result_text, error_code, error_message"
                                    + " FROM request_result WHERE request_key = ?")) {
                query.setString(1, key(index));
                try (ResultSet row = query.executeQuery()) {
                    if (!row.next() || !SEED.get(index).equals(row.getString(1))
                            || !"manager".equals(row.getString(2)) || !"MANAGER".equals(row.getString(3))
                            || !EXPECTED.get(index).equals(row.getString(4))
                            || row.getString(5) != null || row.getString(6) != null) {
                        throw new StoreException("request identity does not belong to this experiment");
                    }
                }
            }
        }
        try (Connection connection = open(maintenance);
                PreparedStatement query = statement(connection,
                        "SELECT request_key, command_text, actor_id, actor_role, outcome_code,"
                                + " is_retry, result_text, error_code, error_message"
                                + " FROM request_audit ORDER BY audit_id");
                ResultSet rows = query.executeQuery()) {
            int index = 0;
            while (rows.next()) {
                if (index >= journal.size() || !key(index).equals(rows.getString(1))
                        || !SEED.get(index).equals(rows.getString(2)) || !"manager".equals(rows.getString(3))
                        || !"MANAGER".equals(rows.getString(4)) || !"SUCCESS".equals(rows.getString(5))
                        || rows.getBoolean(6) || !EXPECTED.get(index).equals(rows.getString(7))
                        || rows.getString(8) != null || rows.getString(9) != null) {
                    throw new StoreException("audit fact does not belong to this experiment");
                }
                index++;
            }
        }
        int outbox = count("SELECT COUNT(*) FROM production_outbox");
        int receipts = count("SELECT COUNT(*) FROM production_completion_receipt");
        if (outbox != (journal.size() == SEED.size() ? 1 : 0) || receipts > outbox) {
            throw new StoreException("unexpected event facts prevent cleanup");
        }
        if (outbox == 1 && !event().production().equals(new ProductionCompleted("T-10", "SHELF", 10))) {
            throw new StoreException("unowned outbox payload prevents cleanup");
        }
        if (receipts == 1) {
            facts("cleanup-ownership", 1,
                    count("SELECT COUNT(*) FROM production_outbox WHERE delivered_at IS NULL"));
        }
        try (Connection connection = open(maintenance)) {
            connection.setAutoCommit(false);
            try {
                for (String table : FACTS) {
                    try (PreparedStatement delete = statement(connection, "DELETE FROM " + table)) {
                        delete.executeUpdate();
                    }
                }
                connection.commit();
            } catch (SQLException failure) {
                connection.rollback();
                throw failure;
            }
        }
        requireEmpty();
        System.out.println("RESET owned E12 synthetic facts; migration history retained");
    }

    private List<String> journal() throws SQLException {
        return strings("SELECT command_text FROM command_journal ORDER BY sequence_number");
    }

    private static String key(int index) {
        return "E12-SEED-" + index;
    }

    int count(String sql) throws SQLException {
        List<String> results = strings(sql);
        if (results.size() != 1) {
            throw new AssertionError("expected one scalar result");
        }
        return Integer.parseInt(results.getFirst());
    }

    private List<String> strings(String sql) throws SQLException {
        List<String> values = new ArrayList<>();
        try (Connection connection = open(maintenance);
                PreparedStatement query = statement(connection, sql);
                ResultSet rows = query.executeQuery()) {
            while (rows.next()) {
                values.add(rows.getString(1));
            }
        }
        return List.copyOf(values);
    }

    static Connection open(DatabaseSettings settings) throws SQLException {
        return DriverManager.getConnection(settings.url(), settings.user(), settings.password());
    }

    private static PreparedStatement statement(Connection connection, String sql) throws SQLException {
        PreparedStatement statement = connection.prepareStatement(sql);
        statement.setQueryTimeout(5);
        return statement;
    }
}
