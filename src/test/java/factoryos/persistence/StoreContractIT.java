package factoryos.persistence;

import factoryos.application.port.CommandStore;
import factoryos.application.port.StoreException;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeout;
import static org.junit.jupiter.api.Assertions.assertTrue;

import factoryos.application.FactoryApplication;
import factoryos.domain.FactoryException;
import java.io.IOException;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** -Pmysql必须真实执行；缺失测试库配置明确失败，绝不假装跳过后通过。 */
final class StoreContractIT {
    private DatabaseSettings settings;

    @BeforeEach
    void migrateAndClearOnlyTheExplicitTeachingTestDatabase() throws SQLException {
        String url = System.getenv("FACTORYOS_TEST_JDBC_URL");
        if (url == null || !url.matches("jdbc:mysql://(?:127\\.0\\.0\\.1|localhost):[0-9]{1,5}"
                + "/factoryos_teaching_test(?:\\?[^\\r\\n]*)?")) {
            throw new StoreException("FACTORYOS_TEST_JDBC_URL must select factoryos_teaching_test");
        }
        settings = new DatabaseSettings(url, System.getenv("FACTORYOS_JDBC_USER"),
                System.getenv("FACTORYOS_JDBC_PASSWORD"));
        try (CommandStore store = new JdbcCommandStore(settings)) {
            store.load();
            clearTestJournal();
        }
    }

    @AfterEach
    void removeOnlyThisTestsCommands() throws SQLException {
        if (settings != null) {
            clearTestJournal();
        }
    }

    @Test
    void mysqlRunsTheSameGoldenFixtureAsMemoryAndFile() throws IOException {
        try (CommandStore store = new JdbcCommandStore(settings)) {
            StoreContractTest.assertGoldenFixture(store);
        }
    }

    @Test
    void controlledMysqlWorkflowRestoresStocksAndCompletedStates() throws IOException {
        List<String> queries = List.of("stock WOOD-BOARD", "stock SHELF",
                "purchase show PC-100", "production show TC-10");
        List<String> before;
        try (CommandStore store = new JdbcCommandStore(settings)) {
            StoreContractTest.assertWorkflowFixture(store, "workflow");
            FactoryApplication application = new FactoryApplication(store);
            before = queries.stream().map(application::execute).toList();
        }
        try (FactoryApplication reopened = new FactoryApplication(new JdbcCommandStore(settings))) {
            assertEquals(before, queries.stream().map(reopened::execute).toList());
        }
    }

    @Test
    void controlledMysqlRefusalsDoNotAppendOrChangeFacts() throws IOException {
        try (CommandStore store = new JdbcCommandStore(settings)) {
            StoreContractTest.assertWorkflowFixture(store, "workflow-failures");
        }
    }

    @Test
    void reservationsAndTransfersReplayThroughTheSingleWriterJournal() throws IOException, SQLException {
        for (String fixture : List.of("reservation", "reservation-failures",
                "warehouse", "warehouse-failures")) {
            clearTestJournal();
            try (CommandStore store = new JdbcCommandStore(settings)) {
                StoreContractTest.assertWorkflowFixture(store, fixture);
            }
        }
    }

    @Test
    void mysqlRunsTheSameFailureFixtureAndPreservesRelatedState() throws IOException {
        try (CommandStore store = new JdbcCommandStore(settings)) {
            StoreContractTest.assertFailureFixture(store);
        }
    }

    @Test
    void mysqlQueriesDoNotAddCommittedCommands() {
        try (CommandStore store = new JdbcCommandStore(settings)) {
            StoreContractTest.assertQueriesDoNotAppend(store);
        }
    }

    @Test
    void aNewDatabaseSessionRestoresTheCompleteGoldenState() throws IOException {
        try (CommandStore first = new JdbcCommandStore(settings)) {
            StoreContractTest.assertGoldenFixture(first);
        }
        try (FactoryApplication restarted = new FactoryApplication(new JdbcCommandStore(settings))) {
            StoreContractTest.assertGoldenQueries(restarted);
        }
    }

    @Test
    void databaseSessionLockRejectsAnotherWriterAndReleasesOnClose() {
        try (CommandStore first = new JdbcCommandStore(settings)) {
            first.append("material add WOOD-BOARD RAW");
            assertTimeout(Duration.ofSeconds(8), () -> assertThrows(StoreException.class,
                    () -> new JdbcCommandStore(settings)));
            assertEquals(List.of("material add WOOD-BOARD RAW"), first.load());
        }
        try (CommandStore nextOwner = new JdbcCommandStore(settings)) {
            assertEquals(List.of("material add WOOD-BOARD RAW"), nextOwner.load());
            nextOwner.append("material add SHELF PRODUCT");
            assertEquals(2, nextOwner.load().size());
        }
    }

    @Test
    void businessCorruptionInRealDatabaseIsNotAnEmptyFactory() {
        try (CommandStore store = new JdbcCommandStore(settings)) {
            store.append("purchase receive MISSING");

            StoreException corrupted = assertThrows(StoreException.class,
                    () -> new FactoryApplication(store));

            assertTrue(corrupted.getCause() instanceof FactoryException);
        }
        try (CommandStore reopened = new JdbcCommandStore(settings)) {
            assertEquals(List.of("purchase receive MISSING"), reopened.load());
        }
    }

    private void clearTestJournal() throws SQLException {
        try (Connection connection = DriverManager.getConnection(settings.url(),
                settings.user(), settings.password());
                PreparedStatement delete = connection.prepareStatement("DELETE FROM command_journal")) {
            for (String table : List.of("request_audit", "production_completion_receipt", "production_outbox")) {
                try (PreparedStatement events = connection.prepareStatement("DELETE FROM " + table)) {
                    events.setQueryTimeout(5);
                    events.executeUpdate();
                }
            }
            try (PreparedStatement requests = connection.prepareStatement("DELETE FROM request_result")) {
                requests.setQueryTimeout(5);
                requests.executeUpdate();
            }
            delete.setQueryTimeout(5);
            delete.executeUpdate();
        }
    }
}
