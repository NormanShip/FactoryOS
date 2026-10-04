package factoryos.persistence;

import static factoryos.persistence.GovernedDatabaseTestSupport.clear;
import static factoryos.persistence.GovernedDatabaseTestSupport.count;
import static factoryos.persistence.GovernedDatabaseTestSupport.scalar;
import static factoryos.persistence.GovernedDatabaseTestSupport.sql;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import factoryos.events.DispatchResult;
import factoryos.persistence.events.JdbcCompletionConsumer;
import factoryos.persistence.events.OutboxDispatcher;
import factoryos.governance.Actor;
import factoryos.governance.Role;
import factoryos.history.CommandKind;
import factoryos.history.HistoryQuery;
import java.sql.SQLException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** 运行账号的边界由真实MySQL授权判定；维护账号仅准备/清理合成测试数据。 */
final class RuntimePermissionIT {
    private DatabaseSettings maintenance;
    private DatabaseSettings runtime;

    @BeforeEach
    void prepare() throws SQLException {
        maintenance = GovernedDatabaseTestSupport.maintenanceSettings();
        runtime = GovernedDatabaseTestSupport.runtimeSettings();
        assertTrue(!maintenance.user().equals(runtime.user()), "runtime must have a distinct account");
        SchemaBootstrap.prepare(maintenance, SchemaBootstrap.Mode.AUTO_LOCAL);
        clear(maintenance);
    }

    @AfterEach
    void removeOnlySyntheticData() throws SQLException {
        if (maintenance != null) {
            clear(maintenance);
        }
    }

    @Test
    void runtimeCanValidateConfirmReadConsumeAndAcknowledgeWithoutDdl() throws SQLException {
        Actor manager = new Actor("manager", Role.MANAGER);
        try (JdbcRequestService service = JdbcRequestService.governed(runtime)) {
            String[] commands = {"material add WOOD RAW", "material add SHELF PRODUCT",
                "purchase create P1 WOOD 10 controlled", "purchase approve P1", "purchase receive P1",
                "production create T1 SHELF WOOD 8 1 controlled", "production approve T1",
                "production issue T1", "production quality T1 PASS", "production complete T1"};
            for (int index = 0; index < commands.length; index++) {
                assertTrue(service.execute(manager, "SEED-" + index, commands[index]).startsWith("OK "));
            }
            assertEquals("STOCK SHELF 8", service.execute(manager, "READ", "stock SHELF"));
        }
        try (JdbcHistoryQuery history = new JdbcHistoryQuery(runtime, SchemaBootstrap.Mode.REQUIRE_CURRENT)) {
            assertEquals(1, history.page(new HistoryQuery(CommandKind.PRODUCTION_COMPLETE, 0, 10))
                    .entries().size());
        }
        try (JdbcCommandStore oldReader = new JdbcCommandStore(runtime, SchemaBootstrap.Mode.REQUIRE_CURRENT)) {
            assertEquals(10, oldReader.load().size());
        }
        // consumer构造也是只读schema核验，不依赖默认AUTO_LOCAL的DDL权限。
        new JdbcCompletionConsumer(runtime, SchemaBootstrap.Mode.REQUIRE_CURRENT);
        DispatchResult batch = new OutboxDispatcher(runtime, SchemaBootstrap.Mode.REQUIRE_CURRENT)
                .dispatchBatch(10);
        assertEquals(new DispatchResult(1, 1, 0, 1), batch);
        assertEquals(1, count(maintenance, "SELECT COUNT(*) FROM production_completion_receipt"));
        assertEquals(1, count(maintenance, "SELECT COUNT(*) FROM production_outbox WHERE delivered_at IS NOT NULL"));
        assertEquals(11, count(maintenance, "SELECT COUNT(*) FROM request_audit"));
    }

    @Test
    void runtimeCannotCreateAlterDropDeleteOrRewriteEventPayload() throws SQLException {
        try (JdbcRequestService service = JdbcRequestService.governed(runtime)) {
            service.execute(new Actor("manager", Role.MANAGER), "ADD", "material add WOOD RAW");
        }
        for (String forbidden : new String[] {
                "CREATE TABLE e10_runtime_ddl_probe(id INT)",
                "ALTER TABLE request_audit ADD COLUMN e10_forbidden INT",
                "DROP TABLE request_result",
                "DELETE FROM command_journal",
                "UPDATE production_outbox SET product_pieces = 2",
                "UPDATE production_outbox SET production_id = 'FORGED'"}) {
            SQLException denied = assertThrows(SQLException.class, () -> sql(runtime, forbidden));
            assertEquals("42000", denied.getSQLState());
            assertTrue(denied.getErrorCode() == 1142 || denied.getErrorCode() == 1143
                    || denied.getErrorCode() == 1044, "expected an actual MySQL privilege rejection");
        }
        assertEquals(1, count(maintenance, "SELECT COUNT(*) FROM command_journal"));
        assertEquals(1, count(maintenance, "SELECT COUNT(*) FROM request_result"));
        assertEquals(1, count(maintenance, "SELECT COUNT(*) FROM request_audit"));
        assertEquals("material add WOOD RAW", scalar(maintenance, "SELECT command_text FROM command_journal"));
        assertEquals(0, count(maintenance, "SELECT COUNT(*) FROM information_schema.tables "
                + "WHERE table_schema = DATABASE() AND table_name = 'e10_runtime_ddl_probe'"));
        assertEquals(0, count(maintenance, "SELECT COUNT(*) FROM information_schema.columns "
                + "WHERE table_schema = DATABASE() AND table_name = 'request_audit' AND column_name = 'e10_forbidden'"));
    }
}
