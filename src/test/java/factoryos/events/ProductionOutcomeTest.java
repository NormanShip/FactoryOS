package factoryos.events;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import factoryos.CommandOutcome;
import factoryos.FactoryException;
import factoryos.FactoryOS;
import factoryos.ProductionCompleted;
import org.junit.jupiter.api.Test;

/** 事件事实来自真实成功动作，不通过解析show文本或回放累计事件推断。 */
final class ProductionOutcomeTest {
    @Test
    void legacyCompletionReturnsTypedFactAndQueriesHaveNoEvent() {
        FactoryOS factory = new FactoryOS();
        seedWithoutEvents(factory, "material add WOOD RAW", "material add SHELF PRODUCT",
                "purchase create P1 WOOD 100", "purchase receive P1",
                "production create T10 SHELF WOOD 10 2");
        CommandOutcome completed = factory.executeWithOutcome("production complete T10");
        assertEquals("OK production T10 COMPLETED", completed.result());
        assertEquals(new ProductionCompleted("T10", "SHELF", 10),
                completed.productionCompleted().orElseThrow());
        CommandOutcome raw = factory.executeWithOutcome("stock WOOD");
        assertEquals("STOCK WOOD 80", raw.result());
        assertTrue(raw.productionCompleted().isEmpty());
        CommandOutcome task = factory.executeWithOutcome("production show T10");
        assertEquals("PRODUCTION T10 SHELF WOOD 10 2 COMPLETED", task.result());
        assertTrue(task.productionCompleted().isEmpty());
    }

    @Test
    void controlledCompletionHasTheSameTypedFactAfterQualityPassOnly() {
        FactoryOS factory = new FactoryOS();
        seedWithoutEvents(factory, "material add WOOD RAW", "material add SHELF PRODUCT",
                "purchase create P1 WOOD 100", "purchase receive P1",
                "production create TC10 SHELF WOOD 10 2 controlled", "production approve TC10",
                "production issue TC10", "production quality TC10 FAIL", "production rework TC10",
                "production quality TC10 PASS");
        CommandOutcome completed = factory.executeWithOutcome("production complete TC10");
        assertEquals("OK production TC10 COMPLETED", completed.result());
        assertEquals(new ProductionCompleted("TC10", "SHELF", 10),
                completed.productionCompleted().orElseThrow());
        assertEquals("STOCK WOOD 80", factory.execute("stock WOOD"));
        assertEquals("STOCK SHELF 10", factory.execute("stock SHELF"));
    }

    @Test
    void rejectedCompletionReturnsNoOutcomeAndPreservesTheWorld() {
        FactoryOS factory = new FactoryOS();
        seedWithoutEvents(factory, "material add WOOD RAW", "material add SHELF PRODUCT",
                "purchase create P1 WOOD 100", "purchase receive P1",
                "production create OVER SHELF WOOD 101 1",
                "production create DRAFT SHELF WOOD 1 1 controlled");
        FactoryException insufficient = assertThrows(FactoryException.class,
                () -> factory.executeWithOutcome("production complete OVER"));
        assertEquals(FactoryException.Code.INSUFFICIENT_STOCK, insufficient.code());
        FactoryException unapproved = assertThrows(FactoryException.class,
                () -> factory.executeWithOutcome("production complete DRAFT"));
        assertEquals(FactoryException.Code.STATE_CONFLICT, unapproved.code());
        assertEquals("STOCK WOOD 100", factory.execute("stock WOOD"));
        assertEquals("STOCK SHELF 0", factory.execute("stock SHELF"));
        assertEquals("PRODUCTION OVER SHELF WOOD 101 1 OPEN", factory.execute("production show OVER"));
        assertTrue(factory.executeWithOutcome("production show OVER").productionCompleted().isEmpty());
    }

    @Test
    void repeatedCompletionIsRejectedInsteadOfProducingASecondFact() {
        FactoryOS factory = new FactoryOS();
        seedWithoutEvents(factory, "material add WOOD RAW", "material add SHELF PRODUCT",
                "purchase create P1 WOOD 10", "purchase receive P1",
                "production create T1 SHELF WOOD 1 1");
        assertTrue(factory.executeWithOutcome("production complete T1").productionCompleted().isPresent());
        FactoryException duplicate = assertThrows(FactoryException.class,
                () -> factory.executeWithOutcome("production complete T1"));
        assertEquals(FactoryException.Code.STATE_CONFLICT, duplicate.code());
        assertEquals("STOCK WOOD 9", factory.execute("stock WOOD"));
        assertEquals("STOCK SHELF 1", factory.execute("stock SHELF"));
    }

    private static void seedWithoutEvents(FactoryOS factory, String... commands) {
        for (String command : commands) {
            CommandOutcome outcome = factory.executeWithOutcome(command);
            assertTrue(outcome.result().startsWith("OK "), command);
            assertTrue(outcome.productionCompleted().isEmpty(), command);
        }
    }
}
