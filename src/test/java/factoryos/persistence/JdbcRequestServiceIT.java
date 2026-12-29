package factoryos.persistence;

import factoryos.application.CommandRequest;
import factoryos.application.RequestResult;
import factoryos.application.port.StoreException;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeout;
import static org.junit.jupiter.api.Assertions.assertTrue;

import factoryos.domain.FactoryException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** 只在明确的教学测试库运行；真实连接、锁、trigger和InnoDB事务都不使用替身。 */
final class JdbcRequestServiceIT {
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
    void independentConnectionsCanIssueEightOrSevenButNeverBothFromTen() throws Exception {
        try (JdbcRequestService first = new JdbcRequestService(settings);
                JdbcRequestService second = new JdbcRequestService(settings)) {
            seedApprovedTasks(first);
            int before = count("SELECT COUNT(*) FROM command_journal");
            List<RequestResult> results = concurrent(
                    () -> first.execute(new CommandRequest("ISSUE-8", "production issue T8")),
                    () -> second.execute(new CommandRequest("ISSUE-7", "production issue T7")));

            assertEquals(1, results.stream().filter(result -> result.code() == null).count());
            assertEquals(1, results.stream()
                    .filter(result -> result.code() == FactoryException.Code.INSUFFICIENT_STOCK).count());
            int successfulPieces = (results.get(0).code() == null ? 8 : 0)
                    + (results.get(1).code() == null ? 7 : 0);
            assertTrue(successfulPieces <= 10, "sum of accepted issues must not exceed initial stock");
            assertEquals("STOCK WOOD " + (10 - successfulPieces), first.execute("stock WOOD"));
            assertEquals("STOCK SHELF 0", first.execute("stock SHELF"));
            assertEquals("PRODUCTION T8 SHELF WOOD 8 1 "
                    + (results.get(0).code() == null ? "ISSUED" : "APPROVED"),
                    first.execute("production show T8"));
            assertEquals("PRODUCTION T7 SHELF WOOD 7 1 "
                    + (results.get(1).code() == null ? "ISSUED" : "APPROVED"),
                    first.execute("production show T7"));
            assertEquals(before + 1, count("SELECT COUNT(*) FROM command_journal"));
            assertEquals(2, count("SELECT COUNT(*) FROM request_result "
                    + "WHERE request_key IN ('ISSUE-8', 'ISSUE-7')"));
        }
    }

    @Test
    void transferAndReservationCompeteForTheSameFreePiecesAcrossConnections() throws Exception {
        var move = new CommandRequest("MOVE", "transfer post M WOOD MAIN EAST 3");
        var hold = new CommandRequest("HOLD", "production reserve A");
        List<RequestResult> results;
        try (var first = new JdbcRequestService(settings); var second = new JdbcRequestService(settings)) {
            seed(first, "material add WOOD RAW", "material add SHELF PRODUCT", "warehouse add EAST",
                    "purchase create P WOOD 10", "purchase receive P", "stock safety WOOD 2",
                    "production create A SHELF WOOD 3 2 controlled", "production approve A");
            results = concurrent(() -> first.execute(move), () -> second.execute(hold));
            assertEquals(1, results.stream().filter(r -> r.code() == null).count());
            assertEquals(1, results.stream().filter(r -> r.code() == FactoryException.Code.INSUFFICIENT_STOCK).count());
            assertEquals(9, count("SELECT COUNT(*) FROM command_journal"));
        }
        try (var restarted = new JdbcRequestService(settings)) {
            boolean moved = results.getFirst().code() == null;
            assertEquals(moved ? "STOCK WOOD ON_HAND 7 SAFETY 2 RESERVED 0 FREE 5"
                    : "STOCK WOOD ON_HAND 10 SAFETY 2 RESERVED 6 FREE 2", restarted.execute("stock detail WOOD"));
            assertEquals("STOCK WOOD " + (moved ? 3 : 0) + " AT EAST", restarted.execute("stock WOOD at EAST"));
            assertEquals("STOCK WOOD TOTAL 10", restarted.execute("stock total WOOD"));
            assertEquals(results.getFirst(), restarted.execute(move));
            assertEquals(results.getLast(), restarted.execute(hold));
            if (!moved) {
                restarted.execute("production release A");
                assertEquals(results.getFirst(), restarted.execute(move));
                assertEquals("OK transfer M POSTED", restarted.execute("NEW-MOVE", move.command()));
            }
            assertEquals(FactoryException.Code.DUPLICATE_ID,
                    restarted.execute(new CommandRequest("NEW-KEY", move.command())).code());
            assertEquals(1, count("SELECT COUNT(*) FROM command_journal WHERE command_kind='TRANSFER_POST'"));
            assertEquals(0, count("SELECT COUNT(*) FROM production_outbox"));
            assertEquals("STOCK WOOD 3 AT EAST", restarted.execute("stock WOOD at EAST"));
        }
    }

    @Test
    void concurrentReservationsRespectSafetyAndRetriesRememberBothDecisions() throws Exception {
        CommandRequest eight = new CommandRequest("HOLD-8", "production reserve T8");
        CommandRequest seven = new CommandRequest("HOLD-7", "production reserve T7");
        List<RequestResult> results;
        try (JdbcRequestService first = new JdbcRequestService(settings);
                JdbcRequestService second = new JdbcRequestService(settings)) {
            seedApprovedTasks(first);
            first.execute("stock safety WOOD 2");
            results = concurrent(() -> first.execute(eight), () -> second.execute(seven));
            assertEquals(1, results.stream().filter(r -> r.code() == null).count());
            assertEquals(1, results.stream().filter(r -> r.code() == FactoryException.Code.INSUFFICIENT_STOCK).count());
            int held = results.get(0).code() == null ? 8 : 7;
            assertEquals("STOCK WOOD ON_HAND 10 SAFETY 2 RESERVED " + held + " FREE " + (8 - held),
                    second.execute("stock detail WOOD"));
            assertEquals(1, count("SELECT COUNT(*) FROM command_journal WHERE command_kind='PRODUCTION_RESERVE'"));
            assertEquals(1, count("SELECT COUNT(*) FROM command_journal WHERE command_kind='STOCK_SAFETY'"));
            assertEquals(0, count("SELECT COUNT(*) FROM production_outbox"));
            first.execute("production release T" + held);
        }

        try (JdbcRequestService restarted = new JdbcRequestService(settings)) {
            // 即使释放后两个请求都可满足，原 key 返回当时的成功或拒绝，不能重复冻结。
            assertEquals(results.get(0), restarted.execute(eight));
            assertEquals(results.get(1), restarted.execute(seven));
            assertEquals("STOCK WOOD ON_HAND 10 SAFETY 2 RESERVED 0 FREE 8",
                    restarted.execute("stock detail WOOD"));
            String loser = results.get(0).code() == null ? "T7" : "T8";
            assertEquals("OK production " + loser + " RESERVED",
                    restarted.execute("NEW-ATTEMPT", "production reserve " + loser));
            assertEquals(2, count("SELECT COUNT(*) FROM command_journal WHERE command_kind='PRODUCTION_RESERVE'"));
            assertEquals(1, count("SELECT COUNT(*) FROM command_journal WHERE command_kind='PRODUCTION_RELEASE'"));
            assertEquals(2, count("SELECT COUNT(*) FROM request_audit WHERE is_retry=TRUE"));
        }
    }

    @Test
    void corruptMultilineHistoryCannotBecomeAValidNewRequest() throws Exception {
        try (Connection connection = DriverManager.getConnection(settings.url(), settings.user(), settings.password());
                PreparedStatement insert = connection.prepareStatement(
                        "INSERT INTO command_journal(command_text, command_kind) VALUES (?, 'MATERIAL_ADD')")) {
            insert.setString(1, "material\nadd\nWOOD\nRAW");
            insert.setQueryTimeout(5);
            assertEquals(1, insert.executeUpdate());
        }
        try (JdbcRequestService service = new JdbcRequestService(settings)) {
            assertThrows(StoreException.class, () -> service.execute("CORRUPT", "stock WOOD"));
            assertEquals(1, count("SELECT COUNT(*) FROM command_journal"));
            assertEquals(0, count("SELECT COUNT(*) FROM request_result"));
        }
    }

    @Test
    void isolatedUncoordinatedExperimentAcceptsFifteenWhileBalanceStillLooksValid() throws Exception {
        executeSql("CREATE TABLE e07_uncoordinated_stock "
                + "(id INTEGER PRIMARY KEY, pieces INTEGER NOT NULL CHECK (pieces >= 0)) ENGINE=InnoDB");
        executeSql("CREATE TABLE e07_uncoordinated_issues "
                + "(request_key VARCHAR(8) PRIMARY KEY, pieces INTEGER NOT NULL) ENGINE=InnoDB");
        try {
            executeSql("INSERT INTO e07_uncoordinated_stock VALUES (1, 10)");
            CyclicBarrier bothReadTen = new CyclicBarrier(2);
            List<RequestResult> accepted = concurrent(
                    () -> uncoordinatedIssue(8, bothReadTen),
                    () -> uncoordinatedIssue(7, bothReadTen));
            assertEquals(2, accepted.stream().filter(result -> result.code() == null).count());
            int balance = count("SELECT pieces FROM e07_uncoordinated_stock WHERE id = 1");
            int successfulPieces = count("SELECT SUM(pieces) FROM e07_uncoordinated_issues");
            assertTrue(balance == 2 || balance == 3, "lost update leaves an apparently valid balance");
            assertEquals(15, successfulPieces);
            assertTrue(successfulPieces > 10, "the missing coordination accepted more than the initial stock");
        } finally {
            executeSql("DROP TABLE IF EXISTS e07_uncoordinated_issues");
            executeSql("DROP TABLE IF EXISTS e07_uncoordinated_stock");
        }
    }

    @Test
    void simultaneousSameKeyReturnsOneCommittedSuccessAndSurvivesRestart() throws Exception {
        CommandRequest request = new CommandRequest("RECEIVE-ONCE", "purchase receive P1");
        try (JdbcRequestService first = new JdbcRequestService(settings);
                JdbcRequestService second = new JdbcRequestService(settings)) {
            seed(first, "material add WOOD RAW", "purchase create P1 WOOD 10");
            int before = count("SELECT COUNT(*) FROM command_journal");
            List<RequestResult> results = concurrent(() -> first.execute(request), () -> second.execute(request));
            assertEquals(results.get(0), results.get(1));
            assertEquals("OK purchase P1 RECEIVED", results.get(0).valueOrThrow());
            assertEquals(before + 1, count("SELECT COUNT(*) FROM command_journal"));
            assertEquals(1, count("SELECT COUNT(*) FROM request_result WHERE request_key = 'RECEIVE-ONCE'"));
        }
        try (JdbcRequestService restarted = new JdbcRequestService(settings)) {
            assertEquals("OK purchase P1 RECEIVED", restarted.execute(request).valueOrThrow());
            assertEquals("STOCK WOOD 10", restarted.execute("stock WOOD"));
            assertEquals(1, count("SELECT COUNT(*) FROM command_journal "
                    + "WHERE command_text = 'purchase receive P1'"));
        }
    }

    @Test
    void sameKeyDifferentCommandIsConflictAndDoesNotReplaceOriginalResult() {
        try (JdbcRequestService service = new JdbcRequestService(settings)) {
            RequestResult original = service.execute(new CommandRequest("BOUND", "material add WOOD RAW"));
            FactoryException conflict = assertThrows(FactoryException.class,
                    () -> service.execute("BOUND", "material add SHELF PRODUCT"));
            assertEquals(FactoryException.Code.STATE_CONFLICT, conflict.code());
            assertEquals(original, service.execute(new CommandRequest("BOUND", "material add WOOD RAW")));
            assertThrows(FactoryException.class, () -> service.execute("stock SHELF"));
            assertEquals("STOCK WOOD 0", service.execute("stock WOOD"));
        }
    }

    @Test
    void businessRefusalRemainsOriginalEvenWhenTheWorldLaterAllowsTheCommand() throws SQLException {
        CommandRequest refused = new CommandRequest("REFUSED", "purchase receive P1");
        RequestResult original;
        try (JdbcRequestService service = new JdbcRequestService(settings)) {
            seed(service, "material add WOOD RAW");
            original = service.execute(refused);
            assertEquals(FactoryException.Code.NOT_FOUND, original.code());
            service.execute("purchase create P1 WOOD 10");
        }
        try (JdbcRequestService restarted = new JdbcRequestService(settings)) {
            assertEquals(original, restarted.execute(refused));
            assertEquals(FactoryException.Code.NOT_FOUND,
                    assertThrows(FactoryException.class,
                            () -> restarted.execute("REFUSED", "purchase receive P1")).code());
            assertEquals("STOCK WOOD 0", restarted.execute("stock WOOD"));
            assertEquals("PURCHASE P1 WOOD 10 OPEN", restarted.execute("purchase show P1"));
            assertEquals("OK purchase P1 RECEIVED", restarted.execute("NEW-REQUEST", "purchase receive P1"));
            assertEquals("STOCK WOOD 10", restarted.execute("stock WOOD"));
            assertEquals(1, count("SELECT COUNT(*) FROM request_result WHERE request_key = 'REFUSED'"));
        }
    }

    @Test
    void repeatedQueryReturnsOriginalSnapshotWithoutAddingJournalCommands() throws SQLException {
        try (JdbcRequestService service = new JdbcRequestService(settings)) {
            seed(service, "material add WOOD RAW", "purchase create P1 WOOD 10");
            assertEquals("STOCK WOOD 0", service.execute("SNAPSHOT", "stock WOOD"));
            service.execute("purchase receive P1");
            int committed = count("SELECT COUNT(*) FROM command_journal");
            assertEquals("STOCK WOOD 0", service.execute("SNAPSHOT", "stock WOOD"));
            assertEquals("STOCK WOOD 10", service.execute("stock WOOD"));
            assertEquals(committed, count("SELECT COUNT(*) FROM command_journal"));
        }
    }

    @Test
    void keysAndCommandsAreComparedPreciselyInsteadOfUsingDefaultDatabaseCollation() throws SQLException {
        try (JdbcRequestService service = new JdbcRequestService(settings)) {
            seed(service, "material add WOOD RAW");
            service.execute("Key", "stock WOOD");
            service.execute("key", "stock WOOD");
            assertEquals(2, count("SELECT COUNT(*) FROM request_result WHERE request_key IN ('Key', 'key')"));
            FactoryException differentText = assertThrows(FactoryException.class,
                    () -> service.execute("Key", "stock  WOOD"));
            assertEquals(FactoryException.Code.STATE_CONFLICT, differentText.code());
            assertEquals("STOCK WOOD 0", service.execute("Key", "  stock WOOD  "));
        }
    }

    @Test
    void actualLedgerInsertFailureRollsBackThePreviouslyInsertedBusinessCommand() throws Exception {
        try (JdbcRequestService service = new JdbcRequestService(settings)) {
            seed(service, "material add WOOD RAW", "purchase create P1 WOOD 10");
            int beforeJournal = count("SELECT COUNT(*) FROM command_journal");
            int beforeResults = count("SELECT COUNT(*) FROM request_result");
            executeSql("CREATE TRIGGER e07_refuse_request BEFORE INSERT ON request_result "
                    + "FOR EACH ROW BEGIN IF NEW.request_key = 'FAULT' THEN "
                    + "SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'isolated teaching ledger failure'; "
                    + "END IF; END");
            try {
                StoreException failure = assertThrows(StoreException.class,
                        () -> service.execute("FAULT", "purchase receive P1"));
                assertNotNull(failure.getCause());
                assertTrue(failure.getCause() instanceof SQLException);
                assertEquals(beforeJournal, count("SELECT COUNT(*) FROM command_journal"));
                assertEquals(beforeResults, count("SELECT COUNT(*) FROM request_result"));
                assertEquals("STOCK WOOD 0", service.execute("stock WOOD"));
                assertEquals("PURCHASE P1 WOOD 10 OPEN", service.execute("purchase show P1"));
                assertEquals(0, count("SELECT COUNT(*) FROM request_result WHERE request_key = 'FAULT'"));
            } finally {
                executeSql("DROP TRIGGER IF EXISTS e07_refuse_request");
            }
            assertEquals("OK purchase P1 RECEIVED", service.execute("FAULT", "purchase receive P1"));
            assertEquals("STOCK WOOD 10", service.execute("stock WOOD"));
            assertEquals(1, count("SELECT COUNT(*) FROM command_journal "
                    + "WHERE command_text = 'purchase receive P1'"));
        }
    }

    @Test
    void isolatedAutocommitExperimentCannotUndoItsFirstWriteAfterSecondWriteFails() throws Exception {
        try (JdbcRequestService service = new JdbcRequestService(settings)) {
            seed(service, "material add WOOD RAW", "purchase create P1 WOOD 10");
            int before = count("SELECT COUNT(*) FROM command_journal");
            executeSql("CREATE TRIGGER e07_refuse_request BEFORE INSERT ON request_result "
                    + "FOR EACH ROW SIGNAL SQLSTATE '45000' "
                    + "SET MESSAGE_TEXT = 'isolated autocommit experiment'");
            try (Connection connection = connection()) {
                assertTrue(connection.getAutoCommit());
                try (PreparedStatement firstWrite = connection.prepareStatement(
                        "INSERT INTO command_journal(command_text, command_kind) "
                                + "VALUES ('purchase receive P1', 'PURCHASE_RECEIVE')");
                        PreparedStatement secondWrite = connection.prepareStatement(
                                "INSERT INTO request_result(request_key, command_text, result_text) "
                                        + "VALUES ('AUTOCOMMIT', 'purchase receive P1', 'OK purchase P1 RECEIVED')")) {
                    firstWrite.setQueryTimeout(5);
                    secondWrite.setQueryTimeout(5);
                    assertEquals(1, firstWrite.executeUpdate());
                    assertThrows(SQLException.class, secondWrite::executeUpdate);
                    // 默认autoCommit已提交第一条，驱动也拒绝事后拿rollback当补救。
                    assertThrows(SQLException.class, connection::rollback);
                    assertEquals(before + 1, count("SELECT COUNT(*) FROM command_journal"));
                    assertEquals(0, count("SELECT COUNT(*) FROM request_result "
                            + "WHERE request_key = 'AUTOCOMMIT'"));
                }
            } finally {
                executeSql("DROP TRIGGER IF EXISTS e07_refuse_request");
            }
            assertEquals("STOCK WOOD 10", service.execute("stock WOOD"));
        }
    }

    @Test
    void oldLifecycleWriterAndNewRequestsUseTheSameBoundedLock() {
        try (JdbcRequestService service = new JdbcRequestService(settings)) {
            try (JdbcCommandStore oldWriter = new JdbcCommandStore(settings)) {
                oldWriter.append("material add WOOD RAW");
                assertTimeout(Duration.ofSeconds(7), () -> assertThrows(StoreException.class,
                        () -> service.execute("WAITING", "stock WOOD")));
            }
            assertEquals("STOCK WOOD 0", service.execute("WAITING", "stock WOOD"));
            RequestResult refusal = service.execute(new CommandRequest("BUSINESS-REFUSAL", "stock MISSING"));
            assertEquals(FactoryException.Code.NOT_FOUND, refusal.code());
            try (JdbcCommandStore nextOldWriter = new JdbcCommandStore(settings)) {
                assertEquals(List.of("material add WOOD RAW"), nextOldWriter.load());
            }
            assertEquals("STOCK WOOD 0", service.execute("stock WOOD"));
        }
    }

    @Test
    void localRequestRecordsInvalidWarehouseSuffixAsAReplayableRefusal() throws SQLException {
        var request = new CommandRequest("BAD-LOCATION", "purchase receive P at EAST");
        RequestResult original;
        try (var service = new JdbcRequestService(settings)) {
            original = service.execute(request);
            assertEquals(FactoryException.Code.INVALID_INPUT, original.code());
        }
        try (var restarted = new JdbcRequestService(settings)) {
            assertEquals(original, restarted.execute(request));
        }
        assertEquals(1, count("SELECT COUNT(*) FROM request_result"));
        assertEquals(1, count("SELECT COUNT(*) FROM request_audit WHERE is_retry=TRUE"));
        assertEquals(0, count("SELECT COUNT(*) FROM command_journal"));
    }

    @Test
    void reliableRequestsPreserveGoldenAndFailureFixturesExactly() throws Exception {
        for (String fixture : List.of("golden", "failures", "workflow", "workflow-failures",
                "reservation", "reservation-failures",
                "warehouse", "warehouse-failures")) {
            clearTestData();
            try (JdbcRequestService service = new JdbcRequestService(settings)) {
                List<String> commands = Files.readString(Path.of("fixtures", fixture + "-input.txt"),
                        StandardCharsets.UTF_8).lines()
                        .filter(line -> !line.isBlank() && !line.stripLeading().startsWith("#")).toList();
                List<String> expected = Files.readString(Path.of("fixtures", fixture + "-output.txt"),
                        StandardCharsets.UTF_8).lines().toList();
                assertEquals(expected.size(), commands.size());
                for (int index = 0; index < commands.size(); index++) {
                    RequestResult result = service.execute(new CommandRequest("FIXTURE-" + index,
                            commands.get(index)));
                    String expectedLine = expected.get(index);
                    if (expectedLine.startsWith("ERROR ")) {
                        assertEquals(FactoryException.Code.valueOf(expectedLine.split(" ", 3)[1]), result.code());
                        assertFalse(result.message().isBlank());
                    } else {
                        assertEquals(expectedLine, result.valueOrThrow());
                    }
                }
            }
        }
    }

    @Test
    void closedServiceRejectsNewRequestsWithoutHoldingConnections() {
        JdbcRequestService service = new JdbcRequestService(settings);
        service.close();
        assertThrows(StoreException.class, () -> service.execute("stock WOOD"));
        try (JdbcCommandStore oldWriter = new JdbcCommandStore(settings)) {
            assertEquals(List.of(), oldWriter.load());
        }
    }

    private static void seedApprovedTasks(JdbcRequestService service) {
        seed(service, "material add WOOD RAW", "material add SHELF PRODUCT",
                "purchase create P1 WOOD 10", "purchase receive P1",
                "production create T8 SHELF WOOD 8 1 controlled", "production approve T8",
                "production create T7 SHELF WOOD 7 1 controlled", "production approve T7");
    }

    private static void seed(JdbcRequestService service, String... commands) {
        for (int index = 0; index < commands.length; index++) {
            assertTrue(service.execute("SEED-" + index, commands[index]).startsWith("OK "));
        }
    }

    private static List<RequestResult> concurrent(Callable<RequestResult> first,
            Callable<RequestResult> second) throws Exception {
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService workers = Executors.newFixedThreadPool(2);
        ArrayList<Future<RequestResult>> futures = new ArrayList<>();
        try {
            for (Callable<RequestResult> action : List.of(first, second)) {
                futures.add(workers.submit(() -> {
                    ready.countDown();
                    if (!start.await(5, TimeUnit.SECONDS)) {
                        throw new AssertionError("parallel requests did not receive start signal");
                    }
                    return action.call();
                }));
            }
            assertTrue(ready.await(5, TimeUnit.SECONDS), "both workers must be ready before starting");
            start.countDown();
            return List.of(futures.get(0).get(10, TimeUnit.SECONDS),
                    futures.get(1).get(10, TimeUnit.SECONDS));
        } finally {
            start.countDown();
            futures.forEach(future -> future.cancel(true));
            workers.shutdownNow();
            assertTrue(workers.awaitTermination(10, TimeUnit.SECONDS), "workers must release resources");
        }
    }

    private Connection connection() throws SQLException {
        return DriverManager.getConnection(settings.url(), settings.user(), settings.password());
    }

    /** 故意缺协调的代码仅在两张本测试创建的隔离表运行，不是默认业务入口。 */
    private RequestResult uncoordinatedIssue(int requestedPieces, CyclicBarrier bothReadTen)
            throws Exception {
        try (Connection connection = connection();
                PreparedStatement read = connection.prepareStatement(
                        "SELECT pieces FROM e07_uncoordinated_stock WHERE id = 1")) {
            read.setQueryTimeout(5);
            int observedPieces;
            try (ResultSet row = read.executeQuery()) {
                assertTrue(row.next());
                observedPieces = row.getInt(1);
            }
            assertEquals(10, observedPieces);
            bothReadTen.await(5, TimeUnit.SECONDS);
            try (PreparedStatement update = connection.prepareStatement(
                    "UPDATE e07_uncoordinated_stock SET pieces = ? WHERE id = 1");
                    PreparedStatement accepted = connection.prepareStatement(
                            "INSERT INTO e07_uncoordinated_issues(request_key, pieces) VALUES (?, ?)")) {
                update.setQueryTimeout(5);
                accepted.setQueryTimeout(5);
                update.setInt(1, observedPieces - requestedPieces);
                assertEquals(1, update.executeUpdate());
                accepted.setString(1, "ISSUE-" + requestedPieces);
                accepted.setInt(2, requestedPieces);
                assertEquals(1, accepted.executeUpdate());
            }
            return RequestResult.success("accepted " + requestedPieces);
        }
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
                PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setQueryTimeout(5);
            statement.execute();
        }
    }

    private void clearTestData() throws SQLException {
        executeSql("DROP TRIGGER IF EXISTS e07_refuse_request");
        executeSql("DROP TABLE IF EXISTS e07_uncoordinated_issues");
        executeSql("DROP TABLE IF EXISTS e07_uncoordinated_stock");
        executeSql("DELETE FROM request_audit");
        executeSql("DELETE FROM production_completion_receipt");
        executeSql("DELETE FROM production_outbox");
        executeSql("DELETE FROM request_result");
        executeSql("DELETE FROM command_journal");
    }
}
