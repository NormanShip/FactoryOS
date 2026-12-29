package factoryos.governance;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import factoryos.domain.FactoryException;
import java.util.List;
import org.junit.jupiter.api.Test;

final class AccessPolicyTest {
    private static final List<String> READS = List.of(
            "stock WOOD", "stock detail WOOD", "stock WOOD at EAST", "stock detail WOOD at EAST",
            "stock total WOOD", "transfer show M", "purchase show P1", "production show T1");
    private static final List<String> OPERATIONS = List.of("material add WOOD RAW",
            "purchase create P1 WOOD 100 controlled at EAST", "production create T1 SHELF WOOD 10 2 controlled at EAST",
            "purchase create P1 WOOD 100 controlled", "purchase receive P1",
            "production create T1 SHELF WOOD 10 2 controlled", "production issue T1",
            "production quality T1 PASS", "production rework T1", "production complete T1");
    private static final List<String> MANAGEMENT = List.of("stock safety WOOD 3",
            "warehouse add EAST", "stock safety WOOD 3 at EAST", "transfer post M WOOD MAIN EAST 1",
            "purchase approve P1", "purchase cancel P1",
            "production approve T1", "production reserve T1", "production release T1", "production cancel T1");
    private final AccessPolicy policy = new AccessPolicy();

    @Test
    void actorHasAnExplicitBoundedAsciiIdentityAndRole() {
        assertEquals(new Actor("local-teaching", Role.LOCAL_TEACHING), Actor.localTeaching());
        assertEquals("A".repeat(64), new Actor("A".repeat(64), Role.MANAGER).id());
        assertEquals(Role.OPERATOR, new Actor("operator._:-1", Role.OPERATOR).role());
    }

    @Test
    void invalidActorFieldsAreRejected() {
        for (String id : new String[] {null, "", " actor", "actor ", "中文", "A".repeat(65)}) {
            invalid(() -> new Actor(id, Role.VIEWER));
        }
        invalid(() -> new Actor("viewer", null));
        invalid(() -> policy.authorize(null, "stock WOOD"));
    }

    @Test
    void viewerCanReadButCannotPerformAnyCurrentMutation() {
        Actor viewer = new Actor("viewer", Role.VIEWER);
        READS.forEach(command -> assertDoesNotThrow(() -> policy.authorize(viewer, command)));
        OPERATIONS.forEach(command -> forbidden(viewer, command));
        MANAGEMENT.forEach(command -> forbidden(viewer, command));
    }

    @Test
    void operatorCanOperateButCannotApproveOrCancelEitherDocument() {
        Actor operator = new Actor("operator", Role.OPERATOR);
        READS.forEach(command -> assertDoesNotThrow(() -> policy.authorize(operator, command)));
        OPERATIONS.forEach(command -> assertDoesNotThrow(() -> policy.authorize(operator, command)));
        MANAGEMENT.forEach(command -> forbidden(operator, command));
    }

    @Test
    void managerCanPerformAllCurrentControlledActions() {
        Actor manager = new Actor("manager", Role.MANAGER);
        READS.forEach(command -> assertDoesNotThrow(() -> policy.authorize(manager, command)));
        OPERATIONS.forEach(command -> assertDoesNotThrow(() -> policy.authorize(manager, command)));
        MANAGEMENT.forEach(command -> assertDoesNotThrow(() -> policy.authorize(manager, command)));
    }

    @Test
    void localTeachingKeepsLegacyCreationAndExistingWorkflow() {
        Actor local = Actor.localTeaching();
        invalid(() -> policy.authorize(local, "stock WOOD\nstock WOOD"));
        assertDoesNotThrow(() -> policy.authorize(local, "purchase receive P at EAST"));
        assertDoesNotThrow(() -> policy.authorize(local, "unknown legacy command"));
        assertDoesNotThrow(() -> policy.authorize(local, "purchase create P1 WOOD 100"));
        assertDoesNotThrow(() -> policy.authorize(local, "production create T1 SHELF WOOD 10 2"));
        OPERATIONS.forEach(command -> assertDoesNotThrow(() -> policy.authorize(local, command)));
        MANAGEMENT.forEach(command -> assertDoesNotThrow(() -> policy.authorize(local, command)));
    }

    @Test
    void everyGovernedRoleMustCreateControlledDocuments() {
        for (Role role : List.of(Role.VIEWER, Role.OPERATOR, Role.MANAGER)) {
            Actor actor = new Actor("actor", role);
            forbidden(actor, "purchase create P1 WOOD 100 at EAST");
            forbidden(actor, "production create T1 SHELF WOOD 10 2 at MAIN");
            forbidden(actor, "purchase create P1 WOOD 100");
            forbidden(actor, "production create T1 SHELF WOOD 10 2");
        }
    }

    @Test
    void unknownOrMalformedSyntaxRemainsInvalidInputInsteadOfBeingANewPermission() {
        Actor viewer = new Actor("viewer", Role.VIEWER);
        for (String command : new String[] {null, "", " ", "x".repeat(513), "stock\nWOOD",
                "unknown", "stock", "stock WOOD extra", "material remove WOOD RAW",
                "purchase", "purchase create P1 WOOD 1 bypass", "production explode T1",
                "production quality T1", "production reserve", "production release T1 3",
                "warehouse add", "transfer show M extra", "transfer post M WOOD MAIN EAST",
                "production issue T1 at MAIN", "purchase receive P1 at EAST", "stock total WOOD at MAIN",
                "purchase create P1 WOOD 100 at EAST controlled", "purchase create P1 WOOD 100 at controlled",
                "production create T1 SHELF WOOD 1 1 CONTROLLED"}) {
            invalid(() -> policy.authorize(viewer, command));
        }
    }

    @Test
    void policyLeavesQuantityIdentifiersAndBusinessStateToTheDomain() {
        Actor operator = new Actor("operator", Role.OPERATOR);
        for (String command : List.of("material add lower UNKNOWN",
                "purchase create P1 WOOD -1 controlled", "production quality MISSING UNKNOWN",
                "production issue MISSING", "production complete MISSING")) {
            assertDoesNotThrow(() -> policy.authorize(operator, command));
        }
    }

    private void forbidden(Actor actor, String command) {
        AccessException failure = assertThrows(AccessException.class,
                () -> policy.authorize(actor, command));
        assertEquals(403, failure.status());
        assertEquals("FORBIDDEN", failure.code());
    }

    private static void invalid(Runnable action) {
        assertEquals(FactoryException.Code.INVALID_INPUT,
                assertThrows(FactoryException.class, action::run).code());
    }
}
