import factoryos.domain.ProductionCompleted;
import factoryos.events.DispatchResult;
import factoryos.persistence.events.JdbcCompletionConsumer;
import factoryos.persistence.events.OutboxDispatcher;
import factoryos.events.OutboxEvent;
import factoryos.events.ReceiptResult;
import factoryos.governance.Actor;
import factoryos.governance.Role;
import factoryos.persistence.DatabaseSettings;
import factoryos.persistence.JdbcRequestService;
import factoryos.persistence.SchemaBootstrap;
import java.sql.DriverManager;

/** 独立合成恢复探针：先有已收件事实，再有待投递事实，复制整库后验证两种边界。 */
public final class RecoveryProbe {
    private static final Actor OPERATOR = new Actor("operator", Role.OPERATOR);
    private static final Actor MANAGER = new Actor("manager", Role.MANAGER);

    public static void main(String[] arguments) throws Exception {
        if (arguments.length != 1 || !(arguments[0].equals("prepare") || arguments[0].equals("verify"))) {
            throw new IllegalArgumentException("expected prepare or verify");
        }
        DatabaseSettings settings = DatabaseSettings.fromEnvironment();
        String schema = arguments[0].equals("prepare") ? "factoryos_teaching_test" : "factoryos_restore_test";
        if (!settings.url().matches("jdbc:mysql://(?:127\\.0\\.0\\.1|localhost):[0-9]{1,5}/"
                + schema + "(?:\\?[^\\r\\n]*)?")) {
            throw new IllegalArgumentException("only the explicitly owned source or fresh restored test schema is allowed");
        }
        SchemaBootstrap.prepare(settings, SchemaBootstrap.Mode.REQUIRE_CURRENT);
        if (arguments[0].equals("prepare")) {
            prepare(settings);
        } else {
            verify(settings);
        }
    }

    private static void prepare(DatabaseSettings settings) throws Exception {
        require(count(settings, "SELECT COUNT(*) FROM production_outbox") == 1, "one original completion required");
        require(count(settings, "SELECT COUNT(*) FROM production_completion_receipt") == 0, "no previous receipt required");
        OutboxDispatcher dispatcher = new OutboxDispatcher(settings, SchemaBootstrap.Mode.REQUIRE_CURRENT);
        require(dispatcher.dispatchBatch(1).equals(new DispatchResult(1, 1, 0, 1)), "first completion must be consumed");
        try (JdbcRequestService service = JdbcRequestService.governed(settings)) {
            execute(service, OPERATOR, "B-RAW", "material add BACKUP-RAW RAW", "OK material BACKUP-RAW RAW");
            execute(service, OPERATOR, "B-PRODUCT", "material add BACKUP-PRODUCT PRODUCT", "OK material BACKUP-PRODUCT PRODUCT");
            execute(service, OPERATOR, "B-P-CREATE", "purchase create B-P BACKUP-RAW 2 controlled", "OK purchase B-P DRAFT");
            execute(service, MANAGER, "B-P-APPROVE", "purchase approve B-P", "OK purchase B-P APPROVED");
            execute(service, OPERATOR, "B-P-RECEIVE", "purchase receive B-P", "OK purchase B-P RECEIVED");
            execute(service, OPERATOR, "B-T-CREATE", "production create B-T BACKUP-PRODUCT BACKUP-RAW 1 2 controlled", "OK production B-T DRAFT");
            execute(service, MANAGER, "B-T-APPROVE", "production approve B-T", "OK production B-T APPROVED");
            execute(service, OPERATOR, "B-T-ISSUE", "production issue B-T", "OK production B-T ISSUED");
            execute(service, OPERATOR, "B-T-QUALITY", "production quality B-T PASS", "OK production B-T QUALITY_PASSED");
            execute(service, OPERATOR, "B-T-COMPLETE", "production complete B-T", "OK production B-T COMPLETED");
            stockFacts(service);
        }
        require(count(settings, "SELECT COUNT(*) FROM production_outbox WHERE delivered_at IS NULL") == 1, "second completion pending");
        require(count(settings, "SELECT COUNT(*) FROM production_completion_receipt") == 1, "first durable receipt retained");
        System.out.println("PASS backup source: 80/10 original facts, one durable receipt and one pending completion; writers quiescent");
    }

    private static void verify(DatabaseSettings settings) throws Exception {
        require(count(settings, "SELECT COUNT(*) FROM production_outbox") == 2, "both original events restored");
        require(count(settings, "SELECT COUNT(*) FROM production_completion_receipt") == 1, "original receipt restored");
        require(count(settings, "SELECT COUNT(*) FROM production_outbox WHERE delivered_at IS NULL") == 1, "pending boundary restored");
        try (JdbcRequestService service = JdbcRequestService.governed(settings)) {
            execute(service, OPERATOR, "R-T-COMPLETE", "production complete T-10", "OK production T-10 COMPLETED");
            execute(service, OPERATOR, "B-T-COMPLETE", "production complete B-T", "OK production B-T COMPLETED");
            stockFacts(service);
        }
        require(count(settings, "SELECT COUNT(*) FROM production_outbox") == 2, "key replays must not publish new events");
        OutboxEvent received = firstEvent(settings);
        JdbcCompletionConsumer consumer = new JdbcCompletionConsumer(settings, SchemaBootstrap.Mode.REQUIRE_CURRENT);
        require(consumer.accept(received) == ReceiptResult.ALREADY_RECORDED, "restored receipt still deduplicates");
        OutboxDispatcher dispatcher = new OutboxDispatcher(settings, SchemaBootstrap.Mode.REQUIRE_CURRENT);
        require(dispatcher.dispatchBatch(100).equals(new DispatchResult(1, 1, 0, 1)), "only pending completion resumes");
        require(dispatcher.dispatchBatch(100).equals(new DispatchResult(0, 0, 0, 0)), "no remaining event after recovery");
        require(count(settings, "SELECT COUNT(*) FROM production_completion_receipt") == 2, "one receipt for each restored event");
        require(count(settings, "SELECT COUNT(*) FROM production_outbox WHERE delivered_at IS NULL") == 0, "all confirmations persisted");
        System.out.println("PASS fresh restored schema with least-privilege runtime: same-key original results, 80/10, receipt dedup and pending recovery");
    }

    private static void stockFacts(JdbcRequestService service) {
        execute(service, OPERATOR, null, "stock WOOD-BOARD", "STOCK WOOD-BOARD 80");
        execute(service, OPERATOR, null, "stock SHELF", "STOCK SHELF 10");
        execute(service, OPERATOR, null, "stock BACKUP-RAW", "STOCK BACKUP-RAW 0");
        execute(service, OPERATOR, null, "stock BACKUP-PRODUCT", "STOCK BACKUP-PRODUCT 1");
    }

    private static void execute(JdbcRequestService service, Actor actor, String key, String command, String expected) {
        require(service.execute(actor, key, command).equals(expected), "unexpected result for " + command);
    }

    private static long count(DatabaseSettings settings, String sql) throws Exception {
        try (var connection = DriverManager.getConnection(settings.url(), settings.user(), settings.password());
                var statement = connection.prepareStatement(sql)) {
            statement.setQueryTimeout(5);
            try (var row = statement.executeQuery()) {
                require(row.next(), "scalar row required");
                return row.getLong(1);
            }
        }
    }

    private static OutboxEvent firstEvent(DatabaseSettings settings) throws Exception {
        try (var connection = DriverManager.getConnection(settings.url(), settings.user(), settings.password());
                var statement = connection.prepareStatement("SELECT event_id, production_id, product_code, product_pieces "
                        + "FROM production_outbox ORDER BY event_id LIMIT 1")) {
            statement.setQueryTimeout(5);
            try (var row = statement.executeQuery()) {
                require(row.next(), "existing event required");
                return new OutboxEvent(row.getLong(1), new ProductionCompleted(row.getString(2), row.getString(3), row.getInt(4)));
            }
        }
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
