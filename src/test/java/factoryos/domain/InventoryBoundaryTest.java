package factoryos.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** 通过工厂公开动作建立初始余额，改造前后共用同一组可观察事实。 */
final class InventoryBoundaryTest {
    private record Step(String action, int raw, int product, ProductionTask.Status status,
                        FactoryException.Code error) {}

    @Test
    void teachingTracesMatchBothWorkflowsWithAndWithoutRoom() throws IOException {
        var json = new ObjectMapper();
        var expected = json.readTree(Path.of("fixtures/inventory-traces.json").toFile());
        var actual = Map.of(
                "open", Map.of("room", trace(false, false), "full", trace(false, true)),
                "controlled", Map.of("room", trace(true, false), "full", trace(true, true)));
        assertEquals(expected, json.valueToTree(actual));
    }

    private static List<Step> trace(boolean controlled, boolean full) {
        Factory factory = factoryWithStock(10, full);
        if (controlled) {
            factory.createControlledProduction("T", "SHELF", "WOOD", 4, 2);
        } else {
            factory.createProduction("T", "SHELF", "WOOD", 4, 2);
        }
        ProductionTask task = factory.production("T");
        List<Step> steps = new ArrayList<>();
        steps.add(snapshot(factory, "创建", null));
        if (controlled) {
            task.approve();
            steps.add(snapshot(factory, "审批", null));
            task.issue();
            steps.add(snapshot(factory, "领料", null));
            task.recordQuality(ProductionTask.QualityResult.PASS);
            steps.add(snapshot(factory, "质检", null));
        }
        if (full) {
            var refusal = assertThrows(FactoryException.class, task::complete);
            steps.add(snapshot(factory, "完工", refusal.code()));
        } else {
            task.complete();
            steps.add(snapshot(factory, "完工", null));
        }
        return steps;
    }

    private static Step snapshot(Factory factory, String action, FactoryException.Code error) {
        return new Step(action, factory.stockPieces("WOOD"), factory.stockPieces("SHELF"),
                factory.production("T").status(), error);
    }

    @Test
    void shortageTakesPrecedenceAndRetryWithEnoughRawStillPreservesBothBalances() {
        Factory factory = factoryWithStock(7, true);
        factory.createProduction("T", "SHELF", "WOOD", 4, 2);
        ProductionTask task = factory.production("T");
        assertEquals(FactoryException.Code.INSUFFICIENT_STOCK,
                assertThrows(FactoryException.class, task::complete).code());
        assertEquals(7, factory.stockPieces("WOOD"));
        assertEquals(Integer.MAX_VALUE, factory.stockPieces("SHELF"));
        assertEquals(ProductionTask.Status.OPEN, task.status());

        factory.createPurchase("MORE", "WOOD", 1);
        factory.purchase("MORE").receive();
        assertEquals(FactoryException.Code.QUANTITY_OVERFLOW,
                assertThrows(FactoryException.class, task::complete).code());
        assertEquals(8, factory.stockPieces("WOOD"));
        assertEquals(Integer.MAX_VALUE, factory.stockPieces("SHELF"));
        assertEquals(ProductionTask.Status.OPEN, task.status());
    }

    private static Factory factoryWithStock(int wood, boolean full) {
        Factory factory = new Factory();
        factory.addMaterial("WOOD", Material.Kind.RAW);
        factory.addMaterial("SHELF", Material.Kind.PRODUCT);
        if (full) {
            factory.createPurchase("MAX", "WOOD", Integer.MAX_VALUE);
            factory.purchase("MAX").receive();
            factory.createProduction("FILL", "SHELF", "WOOD", Integer.MAX_VALUE, 1);
            factory.production("FILL").complete();
        }
        factory.createPurchase("P", "WOOD", wood);
        factory.purchase("P").receive();
        return factory;
    }
}
