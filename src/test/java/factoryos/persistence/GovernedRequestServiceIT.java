package factoryos.persistence;

import factoryos.application.CommandRequest;
import factoryos.application.RequestResult;
import factoryos.application.port.StoreException;
import static factoryos.persistence.GovernedDatabaseTestSupport.clear;
import static factoryos.persistence.GovernedDatabaseTestSupport.count;
import static factoryos.persistence.GovernedDatabaseTestSupport.scalar;
import static factoryos.persistence.GovernedDatabaseTestSupport.sql;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import factoryos.domain.FactoryException;
import factoryos.governance.AccessException;
import factoryos.governance.Actor;
import factoryos.governance.Role;
import java.sql.SQLException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** 身份、共同确认与故障都通过真实MySQL，不借HTTP日志假装durable audit。 */
final class GovernedRequestServiceIT {
    private static final Actor MANAGER = new Actor("manager", Role.MANAGER);
    private static final Actor OPERATOR = new Actor("operator", Role.OPERATOR);
    private static final Actor VIEWER = new Actor("viewer", Role.VIEWER);
    private DatabaseSettings settings;

    @BeforeEach
    void prepare() throws SQLException {
        settings = GovernedDatabaseTestSupport.maintenanceSettings();
        SchemaBootstrap.prepare(settings, SchemaBootstrap.Mode.AUTO_LOCAL);
        clear(settings);
    }

    @AfterEach
    void removeOnlySyntheticData() throws SQLException {
        if (settings != null) {
            clear(settings);
        }
    }

    @Test
    void managerAllocatesOperatorIssuesAndViewerCanInspectWithoutChangingTheJournal() throws SQLException {
        try (JdbcRequestService service = JdbcRequestService.governed(settings)) {
            service.execute(OPERATOR, "RAW", "material add WOOD RAW");
            service.execute(OPERATOR, "PRODUCT", "material add SHELF PRODUCT");
            service.execute(OPERATOR, "BUY", "purchase create P WOOD 10 controlled");
            service.execute(MANAGER, "APPROVE-P", "purchase approve P");
            service.execute(OPERATOR, "RECEIVE", "purchase receive P");
            service.execute(OPERATOR, "MAKE", "production create A SHELF WOOD 3 2 controlled");
            service.execute(MANAGER, "APPROVE-A", "production approve A");
            assertThrows(AccessException.class, () -> service.execute(OPERATOR, "DENIED-1", "stock safety WOOD 0"));
            service.execute(MANAGER, "SAFETY", "stock safety WOOD 2");
            assertThrows(AccessException.class, () -> service.execute(OPERATOR, "DENIED-2", "production reserve A"));
            service.execute(MANAGER, "RESERVE", "production reserve A");
            assertThrows(AccessException.class, () -> service.execute(OPERATOR, "DENIED-3", "production release A"));
            assertEquals("STOCK WOOD ON_HAND 10 SAFETY 2 RESERVED 6 FREE 2",
                    service.execute(VIEWER, "READ", "stock detail WOOD"));
            assertEquals("OK production A ISSUED", service.execute(OPERATOR, "ISSUE", "production issue A"));
            assertEquals("STOCK WOOD ON_HAND 4 SAFETY 2 RESERVED 0 FREE 2",
                    service.execute(VIEWER, "READ-2", "stock detail WOOD"));
        }
        assertEquals(10, count(settings, "SELECT COUNT(*) FROM command_journal"));
        assertEquals(3, count(settings, "SELECT COUNT(*) FROM request_audit WHERE outcome_code='FORBIDDEN'"));
        assertEquals(0, count(settings, "SELECT COUNT(*) FROM production_outbox"));
    }

    @Test
    void managerTransfersWhileScopedCreationStillRequiresApprovalAndDenialsAreAudited() throws SQLException {
        try (var service = JdbcRequestService.governed(settings)) {
            service.execute(OPERATOR, "RAW", "material add WOOD RAW");
            service.execute(MANAGER, "EAST", "warehouse add EAST");
            assertThrows(AccessException.class, () ->
                    service.execute(MANAGER, "BYPASS", "purchase create P WOOD 8 at EAST"));
            service.execute(OPERATOR, "BUY", "purchase create P WOOD 8 controlled at EAST");
            service.execute(MANAGER, "APPROVE", "purchase approve P");
            service.execute(OPERATOR, "RECEIVE", "purchase receive P");
            String transfer = "transfer post M WOOD EAST MAIN 4";
            assertThrows(AccessException.class, () -> service.execute(OPERATOR, "DENIED", transfer));
            assertEquals("OK transfer M POSTED", service.execute(MANAGER, "MOVE", transfer));
            assertEquals("TRANSFER M WOOD EAST MAIN 4 POSTED", service.execute(VIEWER, "SHOW", "transfer show M"));
            assertEquals("STOCK WOOD 4 AT EAST", service.execute(VIEWER, "LOCAL", "stock WOOD at EAST"));
            assertEquals("STOCK WOOD TOTAL 8", service.execute(VIEWER, "TOTAL", "stock total WOOD"));
        }
        assertEquals(6, count(settings, "SELECT COUNT(*) FROM command_journal"));
        assertEquals(2, count(settings, "SELECT COUNT(*) FROM request_audit WHERE outcome_code='FORBIDDEN'"));
        assertEquals(1, count(settings, "SELECT COUNT(*) FROM command_journal WHERE command_kind='TRANSFER_POST'"));
    }

    @Test
    void successfulRetryAfterRestartAppendsAuditWithoutRepeatingBusiness() throws SQLException {
        try (JdbcRequestService service = JdbcRequestService.governed(settings)) {
            assertEquals("OK material WOOD RAW", service.execute(MANAGER, "ADD", "material add WOOD RAW"));
        }
        try (JdbcRequestService restarted = JdbcRequestService.governed(settings)) {
            assertEquals("OK material WOOD RAW", restarted.execute(MANAGER, "ADD", "material add WOOD RAW"));
        }
        assertEquals(1, count(settings, "SELECT COUNT(*) FROM command_journal"));
        assertEquals(1, count(settings, "SELECT COUNT(*) FROM request_result"));
        assertEquals(2, count(settings, "SELECT COUNT(*) FROM request_audit WHERE actor_id = 'manager'"
                + " AND actor_role = 'MANAGER' AND request_key = 'ADD' AND outcome_code = 'SUCCESS'"));
        assertEquals(1, count(settings, "SELECT COUNT(*) FROM request_audit WHERE is_retry = TRUE"));
    }

    @Test
    void businessRefusalRemainsOriginalAndAuditableAfterWorldChanges() throws SQLException {
        try (JdbcRequestService service = JdbcRequestService.governed(settings)) {
            RequestResult refused = service.execute(VIEWER, new CommandRequest("READ", "stock WOOD"));
            assertEquals(FactoryException.Code.NOT_FOUND, refused.code());
            service.execute(MANAGER, "ADD", "material add WOOD RAW");
        }
        try (JdbcRequestService restarted = JdbcRequestService.governed(settings)) {
            assertEquals(FactoryException.Code.NOT_FOUND,
                    restarted.execute(VIEWER, new CommandRequest("READ", "stock WOOD")).code());
        }
        assertEquals(2, count(settings, "SELECT COUNT(*) FROM request_audit WHERE request_key = 'READ'"
                + " AND outcome_code = 'BUSINESS_REFUSAL'"));
        assertEquals(1, count(settings, "SELECT COUNT(*) FROM command_journal"));
    }

    @Test
    void keyBelongsToExactActorRoleAndCommandWithoutDisclosingStoredResult() throws SQLException {
        try (JdbcRequestService service = JdbcRequestService.governed(settings)) {
            service.execute(MANAGER, "ADD", "material add WOOD RAW");
            assertEquals("STOCK WOOD 0", service.execute(MANAGER, "READ", "stock WOOD"));
            for (Actor other : new Actor[] {OPERATOR, new Actor("Manager", Role.MANAGER),
                    new Actor("manager", Role.OPERATOR)}) {
                AccessException conflict = assertThrows(AccessException.class,
                        () -> service.execute(other, "READ", "stock WOOD"));
                assertEquals(403, conflict.status());
                assertEquals("FORBIDDEN", conflict.code());
            }
            FactoryException different = assertThrows(FactoryException.class,
                    () -> service.execute(MANAGER, "READ", "purchase show P1"));
            assertEquals(FactoryException.Code.STATE_CONFLICT, different.code());
        }
        assertEquals(2, count(settings, "SELECT COUNT(*) FROM request_result"));
        assertEquals(3, count(settings, "SELECT COUNT(*) FROM request_audit WHERE outcome_code = 'KEY_CONFLICT'"
                + " AND result_text IS NULL AND error_code = 'FORBIDDEN'"));
        assertEquals(1, count(settings, "SELECT COUNT(*) FROM request_audit WHERE outcome_code = 'KEY_CONFLICT'"
                + " AND result_text IS NULL AND error_code = 'STATE_CONFLICT'"));
        assertEquals("manager", scalar(settings, "SELECT actor_id FROM request_result WHERE request_key = 'READ'"));
    }

    @Test
    void forbiddenAttemptsAreDurableButDoNotOccupyBusinessLedger() throws SQLException {
        try (JdbcRequestService service = JdbcRequestService.governed(settings)) {
            AccessException viewer = assertThrows(AccessException.class,
                    () -> service.execute(VIEWER, "DENIED-VIEWER", "material add WOOD RAW"));
            assertEquals(403, viewer.status());
            AccessException operator = assertThrows(AccessException.class,
                    () -> service.execute(OPERATOR, "DENIED-OPERATOR", "purchase approve P1"));
            assertEquals("FORBIDDEN", operator.code());
        }
        assertEquals(0, count(settings, "SELECT COUNT(*) FROM command_journal"));
        assertEquals(0, count(settings, "SELECT COUNT(*) FROM request_result"));
        assertEquals(2, count(settings, "SELECT COUNT(*) FROM request_audit WHERE outcome_code = 'FORBIDDEN'"));
    }

    @Test
    void currentAuthorizationIsCheckedBeforeReusingAnEarlierManagersResult() throws SQLException {
        try (JdbcRequestService service = JdbcRequestService.governed(settings)) {
            service.execute(MANAGER, "ADD", "material add WOOD RAW");
            service.execute(MANAGER, "CREATE", "purchase create P1 WOOD 10 controlled");
            service.execute(MANAGER, "APPROVE", "purchase approve P1");
            Actor nowOperator = new Actor("manager", Role.OPERATOR);
            AccessException denied = assertThrows(AccessException.class,
                    () -> service.execute(nowOperator, "APPROVE", "purchase approve P1"));
            assertEquals(403, denied.status());
            assertEquals("PURCHASE P1 WOOD 10 APPROVED",
                    service.execute(VIEWER, "VERIFY", "purchase show P1"));
        }
        assertEquals(1, count(settings, "SELECT COUNT(*) FROM request_audit WHERE request_key = 'APPROVE'"
                + " AND actor_role = 'OPERATOR' AND outcome_code = 'FORBIDDEN' AND is_retry = FALSE"));
        assertEquals("MANAGER", scalar(settings,
                "SELECT actor_role FROM request_result WHERE request_key = 'APPROVE'"));
        assertEquals(1, count(settings,
                "SELECT COUNT(*) FROM command_journal WHERE command_text = 'purchase approve P1'"));
    }

    @Test
    void actualAuditFailureRollsBackJournalLedgerAndProductionOutboxTogether() throws SQLException {
        try (JdbcRequestService service = JdbcRequestService.governed(settings)) {
            String[] setup = {"material add WOOD RAW", "material add SHELF PRODUCT",
                "purchase create P1 WOOD 10 controlled", "purchase approve P1", "purchase receive P1",
                "production create T1 SHELF WOOD 8 1 controlled", "production approve T1",
                "production issue T1", "production quality T1 PASS"};
            for (int index = 0; index < setup.length; index++) {
                service.execute(MANAGER, "SEED-" + index, setup[index]);
            }
            int beforeJournal = count(settings, "SELECT COUNT(*) FROM command_journal");
            int beforeLedger = count(settings, "SELECT COUNT(*) FROM request_result");
            int beforeAudit = count(settings, "SELECT COUNT(*) FROM request_audit");
            failAuditFor("COMPLETE");
            StoreException failure = assertThrows(StoreException.class,
                    () -> service.execute(OPERATOR, "COMPLETE", "production complete T1"));
            assertNotNull(failure.getCause());
            assertEquals(beforeJournal, count(settings, "SELECT COUNT(*) FROM command_journal"));
            assertEquals(beforeLedger, count(settings, "SELECT COUNT(*) FROM request_result"));
            assertEquals(beforeAudit, count(settings, "SELECT COUNT(*) FROM request_audit"));
            assertEquals(0, count(settings, "SELECT COUNT(*) FROM production_outbox"));
            assertEquals("STOCK SHELF 0", service.execute(VIEWER, "VERIFY-UNCHANGED", "stock SHELF"));
            assertEquals("STOCK WOOD 2", service.execute(VIEWER, "VERIFY-RAW", "stock WOOD"));
            assertEquals("PRODUCTION T1 SHELF WOOD 8 1 QUALITY_PASSED",
                    service.execute(VIEWER, "VERIFY-TASK", "production show T1"));
            sql(settings, "DROP TRIGGER e10_refuse_audit");
            assertEquals("OK production T1 COMPLETED",
                    service.execute(OPERATOR, "COMPLETE", "production complete T1"));
            assertEquals(1, count(settings, "SELECT COUNT(*) FROM production_outbox"));
        }
    }

    @Test
    void forbiddenAndRetryAuditFailuresReturnStorageWithoutLosingOriginalFact() throws SQLException {
        try (JdbcRequestService service = JdbcRequestService.governed(settings)) {
            service.execute(MANAGER, "ADD", "material add WOOD RAW");
            failAuditFor("DENIED");
            assertThrows(StoreException.class,
                    () -> service.execute(VIEWER, "DENIED", "material add SHELF PRODUCT"));
            assertEquals(1, count(settings, "SELECT COUNT(*) FROM request_result"));
            assertEquals(1, count(settings, "SELECT COUNT(*) FROM request_audit"));
            sql(settings, "DROP TRIGGER e10_refuse_audit");
            failAuditFor("ADD");
            assertThrows(StoreException.class,
                    () -> service.execute(MANAGER, "ADD", "material add WOOD RAW"));
            assertEquals(1, count(settings, "SELECT COUNT(*) FROM command_journal"));
            assertEquals(1, count(settings, "SELECT COUNT(*) FROM request_result"));
            assertEquals(1, count(settings, "SELECT COUNT(*) FROM request_audit"));
            sql(settings, "DROP TRIGGER e10_refuse_audit");
            assertEquals("OK material WOOD RAW", service.execute(MANAGER, "ADD", "material add WOOD RAW"));
        }
    }

    @Test
    void governedOldEntryRefusesImplicitIdentityAndLegacyEntryNamesItsActor() throws SQLException {
        try (JdbcRequestService governed = JdbcRequestService.governed(settings)) {
            assertThrows(AccessException.class, () -> governed.execute("stock WOOD"));
            assertThrows(AccessException.class, () -> governed.execute("READ", "stock WOOD"));
            assertThrows(AccessException.class,
                    () -> governed.execute(new CommandRequest("READ", "stock WOOD")));
            assertEquals(0, count(settings, "SELECT COUNT(*) FROM request_audit"));
        }
        try (JdbcRequestService local = new JdbcRequestService(settings)) {
            assertEquals("OK material WOOD RAW", local.execute("material add WOOD RAW"));
        }
        assertEquals("local-teaching", scalar(settings, "SELECT actor_id FROM request_audit"));
        assertEquals("LOCAL_TEACHING", scalar(settings, "SELECT actor_role FROM request_result"));
    }

    @Test
    void explicitlyPassingLocalTeachingCannotBypassGovernedIdentityRequirement() throws SQLException {
        try (JdbcRequestService service = JdbcRequestService.governed(settings)) {
            AccessException stringEntry = assertThrows(AccessException.class,
                    () -> service.execute(Actor.localTeaching(), "BYPASS", "material add WOOD RAW"));
            assertEquals(403, stringEntry.status());
            assertThrows(AccessException.class, () -> service.execute(Actor.localTeaching(),
                    new CommandRequest("BYPASS-TYPED", "material add WOOD RAW")));
        }
        for (String table : new String[] {"command_journal", "request_result", "production_outbox", "request_audit"}) {
            assertEquals(0, count(settings, "SELECT COUNT(*) FROM " + table));
        }
    }

    private void failAuditFor(String key) throws SQLException {
        sql(settings, "CREATE TRIGGER e10_refuse_audit BEFORE INSERT ON request_audit FOR EACH ROW "
                + "BEGIN IF NEW.request_key = '" + key + "' THEN SIGNAL SQLSTATE '45000' "
                + "SET MESSAGE_TEXT = 'isolated audit failure'; END IF; END");
    }
}
