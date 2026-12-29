package factoryos.persistence;

import factoryos.application.port.StoreException;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeout;
import static org.junit.jupiter.api.Assertions.assertTrue;

import db.migration.V3__command_kind;
import factoryos.domain.FactoryException;
import factoryos.FactoryOS;
import factoryos.history.CommandKind;
import factoryos.history.HistoryEntry;
import factoryos.history.HistoryPage;
import factoryos.history.HistoryQuery;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** 显式教学测试库上的真实分页、SQL失败与四连接容量；不把等待准备当性能采样。 */
final class JdbcHistoryQueryIT {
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
        new JdbcHistoryQuery(settings).close();
        clearTestData();
    }

    @AfterEach
    void removeOnlyThisTestsJournalAndResults() throws SQLException {
        if (settings != null) {
            clearTestData();
        }
    }

    @Test
    void emptyHistoryAndMaximumCursorDoNotWriteFacts() throws SQLException {
        try (JdbcHistoryQuery history = new JdbcHistoryQuery(settings)) {
            assertEquals(new HistoryPage(List.of(), null), history.page(new HistoryQuery(CommandKind.MATERIAL_ADD, 0, 100)));
            assertEquals(new HistoryPage(List.of(), null),
                    history.page(new HistoryQuery(CommandKind.PURCHASE_RECEIVE, Long.MAX_VALUE, 1)));
            FactoryException refusal = assertThrows(FactoryException.class, () -> history.page(null));
            assertEquals(FactoryException.Code.INVALID_INPUT, refusal.code());
        }
        assertEquals(0, count("SELECT COUNT(*) FROM command_journal"));
        assertEquals(0, count("SELECT COUNT(*) FROM request_result"));
    }

    @Test
    void keysetPagesSkipOtherKindsAndGapsWithoutDuplicatesOrLostRows() throws SQLException {
        List<String> commands = new ArrayList<>();
        commands.add("material add WOOD RAW");
        for (int number = 1; number <= 205; number++) {
            commands.add("purchase create P" + number + " WOOD 1");
            commands.add("purchase receive P" + number);
        }
        appendValidated(commands);
        List<HistoryEntry> expected = storedEntries(CommandKind.PURCHASE_RECEIVE);
        int before = count("SELECT COUNT(*) FROM command_journal");
        List<HistoryEntry> actual = new ArrayList<>();
        try (JdbcHistoryQuery history = new JdbcHistoryQuery(settings)) {
            HistoryPage first = history.page(new HistoryQuery(CommandKind.PURCHASE_RECEIVE, 0, 100));
            assertEquals(100, first.entries().size());
            assertEquals(first.entries().getLast().sequence(), first.nextAfter());
            actual.addAll(first.entries());
            HistoryPage second = history.page(new HistoryQuery(CommandKind.PURCHASE_RECEIVE,
                    Long.parseLong(first.nextAfter()), 100));
            assertEquals(100, second.entries().size());
            assertEquals(second.entries().getLast().sequence(), second.nextAfter());
            actual.addAll(second.entries());
            HistoryPage last = history.page(new HistoryQuery(CommandKind.PURCHASE_RECEIVE,
                    Long.parseLong(second.nextAfter()), 100));
            assertEquals(5, last.entries().size());
            assertNull(last.nextAfter());
            actual.addAll(last.entries());
            HistoryPage beyond = history.page(new HistoryQuery(CommandKind.PURCHASE_RECEIVE,
                    Long.parseLong(last.entries().getLast().sequence()), 100));
            assertTrue(beyond.entries().isEmpty());
            assertNull(beyond.nextAfter());
        }
        assertEquals(expected, actual);
        assertEquals(205, actual.stream().map(HistoryEntry::sequence).distinct().count());
        assertEquals(before, count("SELECT COUNT(*) FROM command_journal"));
        assertEquals(0, count("SELECT COUNT(*) FROM request_result"));
    }

    @Test
    void bothJdbcAppendPathsPreserveWhitespaceAndClassifyControlledActions() throws SQLException {
        String original = " \tmaterial\t add WOOD RAW \t";
        appendValidated(List.of(original, "material add SHELF PRODUCT"));
        try (JdbcRequestService requests = new JdbcRequestService(settings)) {
            for (String command : List.of("purchase create P WOOD 20 controlled", "purchase approve P", "purchase receive P",
                    "purchase create PC WOOD 1 controlled", "purchase cancel PC",
                    "production create T SHELF WOOD 4 1 controlled", "production approve T",
                    "stock safety WOOD 3", "production reserve T", "production release T",
                    "production issue T", "production quality T FAIL", "production rework T",
                    "production quality T PASS", "production complete T",
                    "production create TC SHELF WOOD 1 1 controlled", "production cancel TC",
                    "warehouse add EAST", "transfer post M WOOD MAIN EAST 1", "transfer post N WOOD EAST MAIN 1")) {
                assertTrue(requests.execute(command).startsWith("OK "));
            }
        }
        try (JdbcHistoryQuery history = new JdbcHistoryQuery(settings)) {
            assertEquals(original, history.page(new HistoryQuery(CommandKind.MATERIAL_ADD, 0, 100)).entries().getFirst().command());
            for (CommandKind kind : CommandKind.values()) {
                HistoryPage page = history.page(new HistoryQuery(kind, 0, 100));
                assertFalse(page.entries().isEmpty(), kind.name());
                assertTrue(page.entries().stream().allMatch(entry -> entry.kind() == kind));
            }
        }
    }

    @Test
    void flywayStoresANonNullActualV3ChecksumAndKeepsOnlyTheProvenPrimaryIndex() throws SQLException {
        try (Connection connection = connection();
                PreparedStatement query = connection.prepareStatement(
                        "SELECT checksum FROM flyway_schema_history WHERE version = '3' AND success = 1");
                ResultSet result = query.executeQuery()) {
            assertTrue(result.next());
            Integer checksum = result.getObject(1, Integer.class);
            assertNotNull(checksum);
            assertEquals(new V3__command_kind().getChecksum(), checksum);
            assertFalse(result.next());
        }
        assertEquals(1, count("SELECT COUNT(*) FROM information_schema.statistics "
                + "WHERE table_schema = 'factoryos_teaching_test' AND table_name = 'command_journal'"));
        assertEquals(1, count("SELECT COUNT(*) FROM information_schema.columns "
                + "WHERE table_schema = 'factoryos_teaching_test' AND table_name = 'command_journal' "
                + "AND column_name = 'command_kind' AND is_nullable = 'NO'"));
    }

    @Test
    void corruptMetadataIsAStorageFailureAndReleasesTheReaderSlot() throws SQLException {
        executeSql("INSERT INTO command_journal(command_text,command_kind) VALUES ('stock WOOD','MATERIAL_ADD')");
        try (JdbcHistoryQuery history = new JdbcHistoryQuery(settings)) {
            HistoryQuery query = new HistoryQuery(CommandKind.MATERIAL_ADD, 0, 1);
            for (int attempt = 0; attempt < 6; attempt++) {
                assertThrows(StoreException.class, () -> history.page(query));
            }
            executeSql("DELETE FROM command_journal WHERE command_text = 'stock WOOD'");
            assertTrue(history.page(query).entries().isEmpty());
        }
    }

    @Test
    void actualSqlFailuresReleaseConnectionsAndAllReaderSlots() throws SQLException {
        appendValidated(List.of("material add WOOD RAW"));
        String temporary = "e08_history_failure_" + UUID.randomUUID().toString().replace("-", "");
        try (JdbcHistoryQuery history = new JdbcHistoryQuery(settings)) {
            executeSql("RENAME TABLE command_journal TO " + temporary);
            try {
                for (int attempt = 0; attempt < 6; attempt++) {
                    assertThrows(StoreException.class,
                            () -> history.page(new HistoryQuery(CommandKind.MATERIAL_ADD, 0, 1)));
                }
            } finally {
                executeSql("RENAME TABLE " + temporary + " TO command_journal");
            }
            assertEquals(1, history.page(new HistoryQuery(CommandKind.MATERIAL_ADD, 0, 1)).entries().size());
        }
    }

    @Test
    void fourActualBlockedReadersRejectAFifthAndRecoverAfterUnlock() throws Exception {
        appendValidated(List.of("material add WOOD RAW"));
        try (JdbcHistoryQuery history = new JdbcHistoryQuery(settings);
                ExecutorService workers = Executors.newFixedThreadPool(4);
                Connection blocker = connection();
                Statement lock = blocker.createStatement()) {
            List<Future<HistoryPage>> readers = new ArrayList<>();
            lock.execute("LOCK TABLES command_journal WRITE");
            try {
                for (int reader = 0; reader < 4; reader++) {
                    readers.add(workers.submit(() -> history.page(new HistoryQuery(CommandKind.MATERIAL_ADD, 0, 1))));
                }
                awaitFourDatabaseReaders();
                assertTimeout(Duration.ofSeconds(1), () -> {
                    StoreException busy = assertThrows(StoreException.class,
                            () -> history.page(new HistoryQuery(CommandKind.MATERIAL_ADD, 0, 1)));
                    assertTrue(busy.getMessage().contains("capacity"));
                });
            } finally {
                lock.execute("UNLOCK TABLES");
            }
            for (Future<HistoryPage> reader : readers) {
                assertEquals(1, reader.get(3, TimeUnit.SECONDS).entries().size());
            }
            assertEquals(1, history.page(new HistoryQuery(CommandKind.MATERIAL_ADD, 0, 1)).entries().size());
        }
    }

    @Test
    void closedHistoryRejectsNewWork() {
        JdbcHistoryQuery history = new JdbcHistoryQuery(settings);
        history.close();
        assertThrows(StoreException.class, () -> history.page(new HistoryQuery(CommandKind.MATERIAL_ADD, 0, 1)));
    }

    private void awaitFourDatabaseReaders() throws SQLException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
        int observed = 0;
        while (System.nanoTime() < deadline) {
            observed = count("SELECT COUNT(*) FROM information_schema.PROCESSLIST "
                    + "WHERE DB = 'factoryos_teaching_test' AND INFO LIKE "
                    + "'SELECT sequence_number, command_kind, command_text FROM command_journal WHERE command_kind =%'");
            if (observed == 4) {
                return;
            }
            // 等待的是MySQL可观测条件；这段退避不是并发正确性或性能结论。
            LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(10));
        }
        assertEquals(4, observed, "four real SELECT connections must be waiting on the held table lock");
    }

    private void appendValidated(List<String> commands) {
        FactoryOS factory = new FactoryOS();
        try (JdbcCommandStore store = new JdbcCommandStore(settings)) {
            for (String command : commands) {
                assertTrue(factory.execute(command).startsWith("OK "));
                store.append(command);
            }
        }
    }

    private List<HistoryEntry> storedEntries(CommandKind kind) throws SQLException {
        List<HistoryEntry> entries = new ArrayList<>();
        try (Connection connection = connection();
                PreparedStatement query = connection.prepareStatement(
                        "SELECT sequence_number, command_kind, command_text FROM command_journal "
                                + "WHERE command_kind = ? ORDER BY sequence_number")) {
            query.setString(1, kind.name());
            query.setQueryTimeout(5);
            try (ResultSet rows = query.executeQuery()) {
                while (rows.next()) {
                    entries.add(new HistoryEntry(Long.toString(rows.getLong(1)),
                            CommandKind.valueOf(rows.getString(2)), rows.getString(3)));
                }
            }
        }
        return List.copyOf(entries);
    }

    private Connection connection() throws SQLException {
        return DriverManager.getConnection(settings.url(), settings.user(), settings.password());
    }

    private int count(String sql) throws SQLException {
        try (Connection connection = connection();
                PreparedStatement query = connection.prepareStatement(sql)) {
            query.setQueryTimeout(5);
            try (ResultSet result = query.executeQuery()) {
                assertTrue(result.next());
                return result.getInt(1);
            }
        }
    }

    private void executeSql(String sql) throws SQLException {
        try (Connection connection = connection();
                Statement statement = connection.createStatement()) {
            statement.setQueryTimeout(5);
            statement.execute(sql);
        }
    }

    private void clearTestData() throws SQLException {
        executeSql("DELETE FROM request_audit");
        executeSql("DELETE FROM production_completion_receipt");
        executeSql("DELETE FROM production_outbox");
        executeSql("DELETE FROM request_result");
        executeSql("DELETE FROM command_journal");
    }
}
