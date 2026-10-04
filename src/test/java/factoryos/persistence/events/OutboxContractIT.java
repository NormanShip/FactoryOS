package factoryos.persistence.events;

import factoryos.events.DispatchResult;
import factoryos.events.OutboxEvent;
import factoryos.events.ReceiptResult;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import factoryos.domain.FactoryException;
import factoryos.domain.ProductionCompleted;
import factoryos.application.CommandRequest;
import factoryos.persistence.DatabaseSettings;
import factoryos.persistence.JdbcRequestService;
import factoryos.persistence.SchemaBootstrap;
import factoryos.application.RequestResult;
import factoryos.application.port.StoreException;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** 只在明确的本地教学测试库注入真实trigger，不把投递效果替换成Mock。 */
final class OutboxContractIT {
    private static final List<String> FAULT_TRIGGERS = List.of(
            "e09_refuse_outbox", "e09_refuse_ledger", "e09_refuse_receipt", "e09_refuse_ack");
    private DatabaseSettings settings;

    @BeforeEach
    void prepareOnlyTheExplicitTeachingTestDatabase() throws SQLException {
        String url = System.getenv("FACTORYOS_TEST_JDBC_URL");
        if (url == null || !url.matches("jdbc:mysql://(?:127\\.0\\.0\\.1|localhost):[0-9]{1,5}"
                + "/factoryos_teaching_test(?:\\?[^\\r\\n]*)?")) {
            throw new StoreException("FACTORYOS_TEST_JDBC_URL must select factoryos_teaching_test");
        }
        settings = new DatabaseSettings(url, System.getenv("FACTORYOS_JDBC_USER"),
                System.getenv("FACTORYOS_JDBC_PASSWORD"));
        new JdbcRequestService(settings).close();
        clearTestData();
    }

    @AfterEach
    void removeOnlyThisTestsFaultInjectionAndData() throws SQLException {
        if (settings != null) {
            clearTestData();
        }
    }

    @Test
    void legacyAndControlledCompletionsPersistTypedFactsAtTheirRealJournalSequence()
            throws SQLException {
        try (JdbcRequestService service = new JdbcRequestService(settings)) {
            seed(service, "material add WOOD RAW", "material add SHELF PRODUCT",
                    "purchase create P1 WOOD 100", "purchase receive P1",
                    "production create T10 SHELF WOOD 10 2",
                    "production create TC10 SHELF WOOD 10 2 controlled",
                    "production approve TC10", "production issue TC10",
                    "production quality TC10 PASS");
            assertEquals(0, count("SELECT COUNT(*) FROM production_outbox"));
            assertEquals("OK production T10 COMPLETED",
                    service.execute("LEGACY-DONE", "production complete T10"));
            assertEquals("OK production TC10 COMPLETED",
                    service.execute("CONTROLLED-DONE", "production complete TC10"));
            List<OutboxEvent> events = outboxEvents();
            assertEquals(2, events.size());
            assertEquals(new ProductionCompleted("T10", "SHELF", 10), events.get(0).production());
            assertEquals(new ProductionCompleted("TC10", "SHELF", 10), events.get(1).production());
            assertTrue(events.get(0).eventId() < events.get(1).eventId());
            assertEquals(2, count("SELECT COUNT(*) FROM production_outbox o "
                    + "JOIN command_journal j ON j.sequence_number = o.event_id "
                    + "WHERE j.command_kind = 'PRODUCTION_COMPLETE' "
                    + "AND j.command_text = CONCAT('production complete ', o.production_id)"));
            assertEquals(2, count("SELECT COUNT(*) FROM production_outbox "
                    + "WHERE created_at IS NOT NULL AND delivered_at IS NULL"));
            assertEquals(0, count("SELECT COUNT(*) FROM production_completion_receipt"));
            assertEquals("STOCK WOOD 60", service.execute("stock WOOD"));
            assertEquals("STOCK SHELF 20", service.execute("stock SHELF"));
        }
    }

    @Test
    void sameRequestKeySurvivesReconstructionWithoutDuplicatingCompletionOrOutbox()
            throws SQLException {
        CommandRequest completion = new CommandRequest("DONE", "production complete T10");
        RequestResult original;
        Snapshot committed;
        try (JdbcRequestService service = new JdbcRequestService(settings)) {
            readyLegacyTask(service);
            original = service.execute(completion);
            assertEquals("OK production T10 COMPLETED", original.valueOrThrow());
            committed = snapshot();
            assertEquals(original, service.execute(completion));
            assertEquals(committed, snapshot());
        }
        try (JdbcRequestService restarted = new JdbcRequestService(settings)) {
            assertEquals(original, restarted.execute(completion));
            assertEquals(committed, snapshot());
            RequestResult repeated = restarted.execute(
                    new CommandRequest("NEW-DONE", "production complete T10"));
            assertEquals(FactoryException.Code.STATE_CONFLICT, repeated.code());
            assertEquals(committed.journal(), snapshot().journal());
            assertEquals(1, snapshot().outbox());
            assertEquals(committed.results() + 1, snapshot().results());
            assertEquals("STOCK WOOD 80", restarted.execute("stock WOOD"));
            assertEquals("STOCK SHELF 10", restarted.execute("stock SHELF"));
        }
    }

    @Test
    void insufficientStockAndUnapprovedCompletionSaveRefusalsWithoutEvents() throws SQLException {
        try (JdbcRequestService service = new JdbcRequestService(settings)) {
            seed(service, "material add WOOD RAW", "material add SHELF PRODUCT",
                    "purchase create P1 WOOD 100", "purchase receive P1",
                    "production create OVER SHELF WOOD 101 1",
                    "production create DRAFT SHELF WOOD 1 1 controlled");
            Snapshot before = snapshot();
            assertEquals(FactoryException.Code.INSUFFICIENT_STOCK,
                    service.execute(new CommandRequest("OVER", "production complete OVER")).code());
            assertEquals(FactoryException.Code.STATE_CONFLICT,
                    service.execute(new CommandRequest("DRAFT", "production complete DRAFT")).code());
            assertEquals(new Snapshot(before.journal(), before.results() + 2, 0, 0, 0), snapshot());
            assertEquals("STOCK WOOD 100", service.execute("stock WOOD"));
            assertEquals("STOCK SHELF 0", service.execute("stock SHELF"));
            assertEquals("PRODUCTION OVER SHELF WOOD 101 1 OPEN",
                    service.execute("production show OVER"));
            assertEquals(0, count("SELECT COUNT(*) FROM production_outbox"));
        }
    }

    @Test
    void realOutboxInsertFailureRollsBackJournalOutboxAndRequestResult() throws SQLException {
        try (JdbcRequestService service = new JdbcRequestService(settings)) {
            readyLegacyTask(service);
            Snapshot before = snapshot();
            executeSql("CREATE TRIGGER e09_refuse_outbox BEFORE INSERT ON production_outbox "
                    + "FOR EACH ROW SIGNAL SQLSTATE '45000' "
                    + "SET MESSAGE_TEXT = 'isolated outbox insert failure'");
            try {
                StoreException failure = assertThrows(StoreException.class,
                        () -> service.execute("FAULT", "production complete T10"));
                assertNotNull(failure.getCause());
                assertEquals(before, snapshot());
                assertLegacyTaskStillOpen(service);
            } finally {
                executeSql("DROP TRIGGER IF EXISTS e09_refuse_outbox");
            }
            assertEquals("OK production T10 COMPLETED",
                    service.execute("FAULT", "production complete T10"));
            assertEquals(1, count("SELECT COUNT(*) FROM production_outbox"));
            assertEquals(1, count("SELECT COUNT(*) FROM request_result WHERE request_key = 'FAULT'"));
        }
    }

    @Test
    void realRequestResultFailureAlsoRollsBackTheAlreadyInsertedOutbox() throws SQLException {
        try (JdbcRequestService service = new JdbcRequestService(settings)) {
            readyLegacyTask(service);
            Snapshot before = snapshot();
            executeSql("CREATE TRIGGER e09_refuse_ledger BEFORE INSERT ON request_result "
                    + "FOR EACH ROW BEGIN IF NEW.request_key = 'FAULT' THEN "
                    + "SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'isolated ledger insert failure'; "
                    + "END IF; END");
            try {
                assertThrows(StoreException.class,
                        () -> service.execute("FAULT", "production complete T10"));
                assertEquals(before, snapshot());
                assertLegacyTaskStillOpen(service);
            } finally {
                executeSql("DROP TRIGGER IF EXISTS e09_refuse_ledger");
            }
            assertEquals("OK production T10 COMPLETED",
                    service.execute("FAULT", "production complete T10"));
            assertEquals(1, count("SELECT COUNT(*) FROM production_outbox"));
            assertEquals(1, count("SELECT COUNT(*) FROM command_journal "
                    + "WHERE command_text = 'production complete T10'"));
        }
    }

    @Test
    void receiptFailureStopsBatchAfterItsCommittedPrefixAndPendingResumesInANewInstance()
            throws SQLException {
        try (JdbcRequestService service = new JdbcRequestService(settings)) {
            readyLegacyTask(service);
            seed(service, "production create T20 SHELF WOOD 10 2", "production complete T10",
                    "production complete T20");
            Snapshot completed = snapshot();
            executeSql("CREATE TRIGGER e09_refuse_receipt "
                    + "BEFORE INSERT ON production_completion_receipt "
                    + "FOR EACH ROW BEGIN IF NEW.production_id = 'T20' THEN "
                    + "SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'isolated receipt insert failure'; "
                    + "END IF; END");
            try {
                assertThrows(StoreException.class,
                        () -> new OutboxDispatcher(settings).dispatchBatch(2));
                assertEquals(new Snapshot(completed.journal(), completed.results(), 2, 1, 1),
                        snapshot());
                assertEquals(1, count("SELECT COUNT(*) FROM production_outbox "
                        + "WHERE production_id = 'T10' AND delivered_at IS NOT NULL"));
                assertEquals(1, count("SELECT COUNT(*) FROM production_outbox "
                        + "WHERE production_id = 'T20' AND delivered_at IS NULL"));
            } finally {
                executeSql("DROP TRIGGER IF EXISTS e09_refuse_receipt");
            }
            assertEquals(new DispatchResult(1, 1, 0, 1),
                    new OutboxDispatcher(settings).dispatchBatch(1));
            assertEquals(new Snapshot(completed.journal(), completed.results(), 2, 2, 0), snapshot());
            assertEquals(2, count("SELECT COUNT(*) FROM production_completion_receipt "
                    + "WHERE received_at IS NOT NULL"));
            assertEquals("STOCK WOOD 60", service.execute("stock WOOD"));
            assertEquals("STOCK SHELF 20", service.execute("stock SHELF"));
        }
    }

    @Test
    void acknowledgementFailureLeavesCommittedReceiptAndRetryDeduplicatesBeforeAck()
            throws SQLException {
        try (JdbcRequestService service = new JdbcRequestService(settings)) {
            readyLegacyTask(service);
            service.execute("DONE", "production complete T10");
            Snapshot completed = snapshot();
            executeSql("CREATE TRIGGER e09_refuse_ack BEFORE UPDATE ON production_outbox "
                    + "FOR EACH ROW BEGIN IF NEW.delivered_at IS NOT NULL THEN "
                    + "SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'isolated acknowledgement failure'; "
                    + "END IF; END");
            try {
                assertThrows(StoreException.class,
                        () -> new OutboxDispatcher(settings).dispatchBatch(1));
                assertEquals(new Snapshot(completed.journal(), completed.results(), 1, 1, 1),
                        snapshot());
                assertEquals(outboxEvents().get(0).production(), receiptFact());
            } finally {
                executeSql("DROP TRIGGER IF EXISTS e09_refuse_ack");
            }
            assertEquals(new DispatchResult(1, 0, 1, 1),
                    new OutboxDispatcher(settings).dispatchBatch(1));
            assertEquals(new Snapshot(completed.journal(), completed.results(), 1, 1, 0), snapshot());
            assertEquals(new DispatchResult(0, 0, 0, 0),
                    new OutboxDispatcher(settings).dispatchBatch(1));
        }
    }

    @Test
    void sameEventIdWithDifferentPayloadIsRefusedAndNeverAcknowledged() throws SQLException {
        try (JdbcRequestService service = new JdbcRequestService(settings)) {
            readyLegacyTask(service);
            service.execute("DONE", "production complete T10");
            OutboxEvent actual = outboxEvents().get(0);
            ProductionCompleted conflicting = new ProductionCompleted("OTHER", "SHELF", 11);
            JdbcCompletionConsumer consumer = new JdbcCompletionConsumer(settings);
            // 独立消费者拥有自己的事实；仅本测试制造ID碰撞，不改真实Outbox的payload。
            OutboxEvent collision = new OutboxEvent(actual.eventId(), conflicting);
            assertEquals(ReceiptResult.RECORDED, consumer.accept(collision));
            assertEquals(ReceiptResult.ALREADY_RECORDED,
                    new JdbcCompletionConsumer(settings).accept(collision));
            assertThrows(StoreException.class, () -> consumer.accept(actual));
            assertThrows(StoreException.class,
                    () -> new OutboxDispatcher(settings).dispatchBatch(1));
            assertEquals(conflicting, receiptFact());
            assertEquals(1, count("SELECT COUNT(*) FROM production_completion_receipt"));
            assertEquals(1, count("SELECT COUNT(*) FROM production_outbox WHERE delivered_at IS NULL"));
        }
    }

    @Test
    void batchOfOneAcknowledgesOnlyOldestPendingEventAndReconstructionResumesRemainder()
            throws SQLException {
        try (JdbcRequestService service = new JdbcRequestService(settings)) {
            readyLegacyTask(service);
            seed(service, "production create T20 SHELF WOOD 2 1",
                    "production create T30 SHELF WOOD 3 1", "production complete T10",
                    "production complete T20", "production complete T30");
        }
        List<OutboxEvent> events = outboxEvents();
        assertEquals(3, events.size());
        for (int index = 0; index < events.size(); index++) {
            assertEquals(new DispatchResult(1, 1, 0, 1),
                    new OutboxDispatcher(settings).dispatchBatch(1));
            assertEquals(index + 1, count("SELECT COUNT(*) FROM production_completion_receipt"));
            assertEquals(2 - index,
                    count("SELECT COUNT(*) FROM production_outbox WHERE delivered_at IS NULL"));
            assertEquals(1, count("SELECT COUNT(*) FROM production_outbox WHERE event_id = "
                    + events.get(index).eventId() + " AND delivered_at IS NOT NULL"));
            if (index + 1 < events.size()) {
                assertEquals(1, count("SELECT COUNT(*) FROM production_outbox WHERE event_id = "
                        + events.get(index + 1).eventId() + " AND delivered_at IS NULL"));
            }
        }
        assertEquals(new DispatchResult(0, 0, 0, 0),
                new OutboxDispatcher(settings).dispatchBatch(100));
    }

    @Test
    void invalidBatchAndNullEventAreRejectedWithoutDatabaseWrites() throws SQLException {
        OutboxDispatcher dispatcher = new OutboxDispatcher(settings);
        JdbcCompletionConsumer consumer = new JdbcCompletionConsumer(settings);
        Snapshot before = snapshot();
        for (int invalid : new int[] {-1, 0, 101, Integer.MAX_VALUE}) {
            FactoryException failure = assertThrows(FactoryException.class,
                    () -> dispatcher.dispatchBatch(invalid));
            assertEquals(FactoryException.Code.INVALID_INPUT, failure.code());
        }
        FactoryException nullEvent = assertThrows(FactoryException.class,
                () -> consumer.accept(null));
        assertEquals(FactoryException.Code.INVALID_INPUT, nullEvent.code());
        assertEquals(before, snapshot());
        assertEquals(new DispatchResult(0, 0, 0, 0), dispatcher.dispatchBatch(100));
    }

    @Test
    void injectedNullReceiptNeverAcknowledgesTheRealPendingEvent() throws SQLException {
        try (JdbcRequestService service = new JdbcRequestService(settings)) {
            readyLegacyTask(service);
            service.execute("DONE", "production complete T10");
        }
        Snapshot before = snapshot();
        assertThrows(NullPointerException.class,
                () -> new OutboxDispatcher(settings, SchemaBootstrap.Mode.REQUIRE_CURRENT, null));
        OutboxDispatcher dispatcher = new OutboxDispatcher(settings,
                SchemaBootstrap.Mode.REQUIRE_CURRENT, event -> null);
        assertThrows(StoreException.class, () -> dispatcher.dispatchBatch(1));
        assertEquals(before, snapshot());
        assertEquals(new DispatchResult(1, 1, 0, 1), new OutboxDispatcher(settings).dispatchBatch(1));
    }

    @Test
    void injectedSinkFailureLeavesCoreFactsAndPendingConfirmationUnchanged() throws SQLException {
        try (JdbcRequestService service = new JdbcRequestService(settings)) {
            readyLegacyTask(service);
            service.execute("DONE", "production complete T10");
        }
        Snapshot before = snapshot();
        OutboxDispatcher dispatcher = new OutboxDispatcher(settings,
                SchemaBootstrap.Mode.REQUIRE_CURRENT, event -> {
                    throw new StoreException("isolated sink refusal");
                });
        assertThrows(StoreException.class, () -> dispatcher.dispatchBatch(1));
        assertEquals(before, snapshot());
    }

    private static void readyLegacyTask(JdbcRequestService service) {
        seed(service, "material add WOOD RAW", "material add SHELF PRODUCT",
                "purchase create P1 WOOD 100", "purchase receive P1",
                "production create T10 SHELF WOOD 10 2");
    }

    private static void seed(JdbcRequestService service, String... commands) {
        for (String command : commands) {
            assertTrue(service.execute(command).startsWith("OK "), command);
        }
    }

    private static void assertLegacyTaskStillOpen(JdbcRequestService service) {
        assertEquals("STOCK WOOD 100", service.execute("stock WOOD"));
        assertEquals("STOCK SHELF 0", service.execute("stock SHELF"));
        assertEquals("PRODUCTION T10 SHELF WOOD 10 2 OPEN", service.execute("production show T10"));
    }

    private Snapshot snapshot() throws SQLException {
        return new Snapshot(count("SELECT COUNT(*) FROM command_journal"),
                count("SELECT COUNT(*) FROM request_result"),
                count("SELECT COUNT(*) FROM production_outbox"),
                count("SELECT COUNT(*) FROM production_completion_receipt"),
                count("SELECT COUNT(*) FROM production_outbox WHERE delivered_at IS NULL"));
    }

    private record Snapshot(int journal, int results, int outbox, int receipts, int pending) {
    }

    private List<OutboxEvent> outboxEvents() throws SQLException {
        ArrayList<OutboxEvent> events = new ArrayList<>();
        try (Connection connection = connection();
                PreparedStatement query = connection.prepareStatement(
                        "SELECT event_id, production_id, product_code, product_pieces "
                                + "FROM production_outbox ORDER BY event_id")) {
            query.setQueryTimeout(5);
            try (ResultSet rows = query.executeQuery()) {
                while (rows.next()) {
                    events.add(new OutboxEvent(rows.getLong(1), new ProductionCompleted(
                            rows.getString(2), rows.getString(3), rows.getInt(4))));
                }
            }
        }
        return List.copyOf(events);
    }

    private ProductionCompleted receiptFact() throws SQLException {
        try (Connection connection = connection();
                PreparedStatement query = connection.prepareStatement(
                        "SELECT production_id, product_code, product_pieces "
                                + "FROM production_completion_receipt")) {
            query.setQueryTimeout(5);
            try (ResultSet row = query.executeQuery()) {
                assertTrue(row.next());
                ProductionCompleted fact = new ProductionCompleted(
                        row.getString(1), row.getString(2), row.getInt(3));
                assertTrue(!row.next(), "this scenario expects exactly one receipt");
                return fact;
            }
        }
    }

    private Connection connection() throws SQLException {
        return DriverManager.getConnection(settings.url(), settings.user(), settings.password());
    }

    private int count(String sql) throws SQLException {
        try (Connection connection = connection();
                PreparedStatement query = connection.prepareStatement(sql)) {
            query.setQueryTimeout(5);
            try (ResultSet row = query.executeQuery()) {
                assertTrue(row.next());
                return row.getInt(1);
            }
        }
    }

    private void executeSql(String sql) throws SQLException {
        try (Connection connection = connection();
                PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setQueryTimeout(5);
            statement.execute();
        }
    }

    private void clearTestData() throws SQLException {
        for (String trigger : FAULT_TRIGGERS) {
            executeSql("DROP TRIGGER IF EXISTS " + trigger);
        }
        executeSql("DELETE FROM request_audit");
        executeSql("DELETE FROM production_completion_receipt");
        executeSql("DELETE FROM production_outbox");
        executeSql("DELETE FROM request_result");
        executeSql("DELETE FROM command_journal");
    }
}
