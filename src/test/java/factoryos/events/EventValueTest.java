package factoryos.events;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import factoryos.application.CommandOutcome;
import factoryos.domain.FactoryException;
import factoryos.domain.ProductionCompleted;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/** 公共值对象的字段边界；数据库提交和去重另由真实MySQL测试证明。 */
final class EventValueTest {
    @Test
    void productionFactRequiresValidIdentitiesAndPositivePieces() {
        ProductionCompleted largest = new ProductionCompleted("T-1", "SHELF", Integer.MAX_VALUE);
        assertEquals(Integer.MAX_VALUE, largest.productPieces());
        for (String invalid : new String[] {null, "", "lower", "1BAD", "A".repeat(41)}) {
            invalid(() -> new ProductionCompleted(invalid, "SHELF", 1));
            invalid(() -> new ProductionCompleted("T1", invalid, 1));
        }
        invalid(() -> new ProductionCompleted("T1", "SHELF", 0));
        invalid(() -> new ProductionCompleted("T1", "SHELF", -1));
    }

    @Test
    void eventIdentityIsPositiveAndPayloadIsRequired() {
        ProductionCompleted payload = new ProductionCompleted("T1", "SHELF", 1);
        OutboxEvent event = new OutboxEvent(Long.MAX_VALUE, payload);
        assertEquals(Long.MAX_VALUE, event.eventId());
        assertEquals(payload, event.production());
        invalid(() -> new OutboxEvent(0, payload));
        invalid(() -> new OutboxEvent(-1, payload));
        invalid(() -> new OutboxEvent(1, null));
    }

    @Test
    void commandOutcomeRequiresResultAndAnExplicitOptionalFact() {
        assertTrue(new CommandOutcome("STOCK WOOD 0", Optional.empty()).productionCompleted().isEmpty());
        ProductionCompleted payload = new ProductionCompleted("T1", "SHELF", 1);
        assertEquals(payload, new CommandOutcome("OK production T1 COMPLETED", Optional.of(payload))
                .productionCompleted().orElseThrow());
        invalid(() -> new CommandOutcome(null, Optional.empty()));
        invalid(() -> new CommandOutcome("", Optional.empty()));
        invalid(() -> new CommandOutcome("  ", Optional.empty()));
        invalid(() -> new CommandOutcome("STOCK WOOD 0", null));
    }

    @Test
    void onlyExplicitChangesCanCarryCompletionRegardlessOfDisplayLabel() {
        assertEquals(CommandOutcome.Effect.QUERY, CommandOutcome.query("OK read").effect());
        assertEquals(CommandOutcome.Effect.MUTATION, CommandOutcome.mutation("UPDATED").effect());
        ProductionCompleted completed = new ProductionCompleted("A", "SHELF", 1);
        assertEquals(CommandOutcome.Effect.MUTATION, CommandOutcome.withCompletion("DONE", completed).effect());
        invalid(() -> new CommandOutcome("read", Optional.of(completed), CommandOutcome.Effect.QUERY));
        invalid(() -> new CommandOutcome("read", Optional.empty(), null));
    }

    @Test
    void dispatchResultCountsCannotBeNegative() {
        DispatchResult empty = new DispatchResult(0, 0, 0, 0);
        assertEquals(0, empty.loaded());
        DispatchResult completed = new DispatchResult(5, 2, 3, 5);
        assertEquals(5, completed.acknowledged());
        invalid(() -> new DispatchResult(-1, 0, 0, 0));
        invalid(() -> new DispatchResult(0, -1, 0, 0));
        invalid(() -> new DispatchResult(0, 0, -1, 0));
        invalid(() -> new DispatchResult(0, 0, 0, -1));
    }

    private static void invalid(Runnable action) {
        FactoryException failure = assertThrows(FactoryException.class, action::run);
        assertEquals(FactoryException.Code.INVALID_INPUT, failure.code());
    }
}
