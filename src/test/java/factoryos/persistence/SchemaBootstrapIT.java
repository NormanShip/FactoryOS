package factoryos.persistence;

import factoryos.application.port.StoreException;
import static factoryos.persistence.GovernedDatabaseTestSupport.clear;
import static factoryos.persistence.GovernedDatabaseTestSupport.count;
import static factoryos.persistence.GovernedDatabaseTestSupport.scalar;
import static factoryos.persistence.GovernedDatabaseTestSupport.sql;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.sql.SQLException;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** 修改迁移历史的实验仅在可清理的exact测试schema；finally恢复供其余IT使用。 */
final class SchemaBootstrapIT {
    private DatabaseSettings settings;

    @BeforeEach
    void prepare() throws SQLException {
        settings = GovernedDatabaseTestSupport.maintenanceSettings();
        SchemaBootstrap.prepare(settings, SchemaBootstrap.Mode.AUTO_LOCAL);
        clear(settings);
    }

    @AfterEach
    void restoreCurrentSchema() throws SQLException {
        if (settings != null) {
            SchemaBootstrap.prepare(settings, SchemaBootstrap.Mode.AUTO_LOCAL);
            clear(settings);
        }
    }

    @Test
    void emptySchemaFailsRequireCurrentWithoutCreatingAnyTable() throws SQLException {
        dropOnlyKnownTestTables();
        try {
            assertThrows(StoreException.class,
                    () -> SchemaBootstrap.prepare(settings, SchemaBootstrap.Mode.REQUIRE_CURRENT));
            assertEquals(0, tableCount());
        } finally {
            SchemaBootstrap.prepare(settings, SchemaBootstrap.Mode.AUTO_LOCAL);
        }
        SchemaBootstrap.prepare(settings, SchemaBootstrap.Mode.REQUIRE_CURRENT);
        assertEquals(6, tableCount());
    }

    @Test
    void pendingV5FailsWithoutDdlAndExplicitMigrationNamesOldLedgerActor() throws SQLException {
        DatabaseSettings migration = GovernedDatabaseTestSupport.migrationSettings();
        DatabaseSettings runtime = GovernedDatabaseTestSupport.runtimeSettings();
        assertNotEquals(settings.user(), migration.user(), "migration must use its own limited account");
        assertNotEquals(runtime.user(), migration.user(), "runtime cannot own the migration account");
        assertEquals(migration.user(), scalar(migration, "SELECT SUBSTRING_INDEX(CURRENT_USER(), '@', 1)"));
        dropOnlyKnownTestTables();
        try {
            Flyway.configure().dataSource(settings.url(), settings.user(), settings.password())
                    .locations("classpath:db/migration").target("4").load().migrate();
            sql(settings, "INSERT INTO command_journal(command_text, command_kind) "
                    + "VALUES ('material add WOOD RAW', 'MATERIAL_ADD')");
            sql(settings, "INSERT INTO request_result(request_key, command_text, result_text) "
                    + "VALUES ('LEGACY', 'material add WOOD RAW', 'OK material WOOD RAW')");
            assertThrows(StoreException.class,
                    () -> SchemaBootstrap.prepare(settings, SchemaBootstrap.Mode.REQUIRE_CURRENT));
            assertEquals(0, count(settings, "SELECT COUNT(*) FROM information_schema.tables "
                    + "WHERE table_schema = DATABASE() AND table_name = 'request_audit'"));
            assertEquals(4, count(settings, "SELECT COUNT(*) FROM flyway_schema_history"));
            SchemaBootstrap.prepare(migration, SchemaBootstrap.Mode.AUTO_LOCAL);
            assertEquals("local-teaching", scalar(settings,
                    "SELECT actor_id FROM request_result WHERE request_key = 'LEGACY'"));
            assertEquals("LOCAL_TEACHING", scalar(settings,
                    "SELECT actor_role FROM request_result WHERE request_key = 'LEGACY'"));
            assertEquals(0, count(settings, "SELECT COUNT(*) FROM request_audit"));
            assertEquals(5, count(settings, "SELECT COUNT(*) FROM flyway_schema_history WHERE success = TRUE"));
            SchemaBootstrap.prepare(migration, SchemaBootstrap.Mode.REQUIRE_CURRENT);
            SchemaBootstrap.prepare(runtime, SchemaBootstrap.Mode.REQUIRE_CURRENT);
        } finally {
            SchemaBootstrap.prepare(settings, SchemaBootstrap.Mode.AUTO_LOCAL);
        }
    }

    @Test
    void checksumMismatchFailsAndIsNeverSilentlyRepaired() throws SQLException {
        String original = scalar(settings, "SELECT checksum FROM flyway_schema_history WHERE version = '5'");
        try {
            sql(settings, "UPDATE flyway_schema_history SET checksum = checksum + 1 WHERE version = '5'");
            String changed = scalar(settings, "SELECT checksum FROM flyway_schema_history WHERE version = '5'");
            assertThrows(StoreException.class,
                    () -> SchemaBootstrap.prepare(settings, SchemaBootstrap.Mode.REQUIRE_CURRENT));
            assertEquals(changed, scalar(settings,
                    "SELECT checksum FROM flyway_schema_history WHERE version = '5'"));
        } finally {
            sql(settings, "UPDATE flyway_schema_history SET checksum = " + original + " WHERE version = '5'");
        }
    }

    @Test
    void futureAndFailedMigrationStatesAreRejectedWithoutHistoryWrites() throws SQLException {
        try {
            sql(settings, "INSERT INTO flyway_schema_history(installed_rank,version,description,type,script,"
                    + "checksum,installed_by,execution_time,success) "
                    + "VALUES (999,'999','isolated future state','SQL','V999__isolated.sql',0,'test',0,TRUE)");
            assertThrows(StoreException.class,
                    () -> SchemaBootstrap.prepare(settings, SchemaBootstrap.Mode.REQUIRE_CURRENT));
            assertEquals(1, count(settings, "SELECT COUNT(*) FROM flyway_schema_history WHERE version = '999'"));
            sql(settings, "UPDATE flyway_schema_history SET success = FALSE WHERE version = '999'");
            assertThrows(StoreException.class,
                    () -> SchemaBootstrap.prepare(settings, SchemaBootstrap.Mode.REQUIRE_CURRENT));
            assertEquals(0, count(settings,
                    "SELECT success FROM flyway_schema_history WHERE version = '999'"));
        } finally {
            sql(settings, "DELETE FROM flyway_schema_history WHERE version = '999'");
        }
    }

    private int tableCount() throws SQLException {
        return count(settings, "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE()");
    }

    private void dropOnlyKnownTestTables() throws SQLException {
        if (tableCount() != 6) {
            throw new AssertionError("isolated schema experiment requires exactly six owned production tables");
        }
        for (String table : new String[] {"request_audit", "production_completion_receipt", "production_outbox",
                "request_result", "command_journal", "flyway_schema_history"}) {
            sql(settings, "DROP TABLE " + table);
        }
    }
}
