package factoryos.domain;

import static factoryos.domain.FactoryException.Code.*;
import static factoryos.domain.WarehouseId.MAIN;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.Random;
import org.junit.jupiter.api.Test;

final class WarehouseTest {
    private static final WarehouseId EAST = new WarehouseId("EAST");
    private final Factory factory = new Factory();

    WarehouseTest() {
        factory.addMaterial("WOOD", Material.Kind.RAW);
        factory.addWarehouse(EAST);
        factory.addMaterial("SHELF", Material.Kind.PRODUCT);
    }

    @Test
    void catalogIsGlobalAndUnknownWarehousesNeverGetCreatedByAccess() {
        var west = new WarehouseId("WEST");
        refused(DUPLICATE_ID, () -> factory.addWarehouse(new WarehouseId("MAIN")));
        refused(DUPLICATE_ID, () -> factory.addMaterial("WOOD", Material.Kind.PRODUCT));
        refused(NOT_FOUND, () -> factory.createPurchase(west, "P", "WOOD", 8));
        refused(NOT_FOUND, () -> factory.stockPosition(west, "WOOD"));
        refused(NOT_FOUND, () -> factory.totalOnHand("UNKNOWN"));
        factory.addWarehouse(west);
        factory.createPurchase(west, "P", "WOOD", 8);
        refused(DUPLICATE_ID, () -> factory.createPurchase("P", "WOOD", 8));
        factory.purchase("P").receive();
        assertEquals(0, factory.stockPieces("WOOD"));
        assertEquals(8, factory.totalOnHand("WOOD"));
        assertEquals(0, factory.stockPosition(west, "SHELF").onHand());
    }

    @Test
    void aTaskCannotBorrowFromAnotherWarehouseAndOutputStaysLocal() {
        receive("P", MAIN, 10);
        factory.setSafety("WOOD", 2);
        factory.createControlledProduction(MAIN, "A", "SHELF", "WOOD", 3, 2);
        var task = factory.production("A");
        task.approve();
        task.reserve();
        factory.createProduction(EAST, "B", "SHELF", "WOOD", 1, 2);
        var eastTask = factory.production("B");
        refused(INSUFFICIENT_STOCK, eastTask::complete);
        refused(INSUFFICIENT_STOCK, () -> move("M", MAIN, EAST, 3));
        refused(NOT_FOUND, () -> factory.transfer("M"));
        assertEquals(new StockPosition(10, 2, 6), factory.stockPosition("WOOD"));
        move("M", MAIN, EAST, 2);
        refused(DUPLICATE_ID, () -> move("M", EAST, MAIN, 1));
        assertEquals(10, factory.totalOnHand("WOOD"));
        assertEquals(new StockPosition(8, 2, 6), factory.stockPosition("WOOD"));
        assertEquals(new StockPosition(2, 0, 0), factory.stockPosition(EAST, "WOOD"));
        eastTask.complete();
        task.issue();
        assertEquals(2, factory.stockPieces("WOOD"));
        assertEquals(1, factory.stockPosition(EAST, "SHELF").onHand());
        factory.postTransfer(new StockTransfer("BACK", "SHELF", EAST, MAIN, 1));
        assertEquals(1, factory.stockPieces("SHELF"));
        assertEquals(0, factory.stockPosition(EAST, "SHELF").onHand());
    }

    @Test
    void checkBothSidesBeforeWritingAndAccumulateTotalsBeyondIntRange() {
        receive("P", MAIN, 2);
        receive("Q", EAST, Integer.MAX_VALUE);
        refused(INVALID_INPUT, () -> move("M", MAIN, new WarehouseId("MAIN"), 1));
        refused(INVALID_INPUT, () -> move("M", MAIN, EAST, 0));
        refused(QUANTITY_OVERFLOW, () -> move("M", MAIN, EAST, 1));
        refused(NOT_FOUND, () -> factory.transfer("M"));
        assertEquals(2, factory.stockPieces("WOOD"));
        assertEquals(2147483649L, factory.totalOnHand("WOOD"));
        move("M", EAST, MAIN, 1);
        assertEquals(3, factory.stockPieces("WOOD"));
        assertEquals(2147483649L, factory.totalOnHand("WOOD"));
    }

    @Test
    void alternatingTransfersNeverMoveSafetyOrLoseStock() {
        receive("P", MAIN, 60);
        receive("Q", EAST, 40);
        factory.setSafety("WOOD", 9);
        factory.setSafety(EAST, "WOOD", 13);
        var random = new Random(439);
        int main = 60;
        for (int i = 0; i < 500; i++) {
            String id = "M" + i;
            int pieces = random.nextInt(1, 80);
            boolean outbound = random.nextBoolean();
            int next = outbound ? main - pieces : main + pieces;
            var move = new StockTransfer(id, "WOOD", outbound ? MAIN : EAST, outbound ? EAST : MAIN, pieces);
            if (next < 9 || next > 87) {
                refused(INSUFFICIENT_STOCK, () -> factory.postTransfer(move));
                refused(NOT_FOUND, () -> factory.transfer(id));
            } else {
                factory.postTransfer(move);
                assertEquals(move, factory.transfer(id));
                main = next;
            }
            assertEquals(new StockPosition(main, 9, 0), factory.stockPosition("WOOD"));
            assertEquals(new StockPosition(100 - main, 13, 0), factory.stockPosition(EAST, "WOOD"));
            assertEquals(100L, factory.totalOnHand("WOOD"));
        }
    }

    private void receive(String id, WarehouseId warehouse, int pieces) {
        factory.createPurchase(warehouse, id, "WOOD", pieces);
        factory.purchase(id).receive();
    }

    private void move(String id, WarehouseId from, WarehouseId to, int pieces) {
        factory.postTransfer(new StockTransfer(id, "WOOD", from, to, pieces));
    }

    private static void refused(FactoryException.Code code, Runnable action) {
        assertEquals(code, assertThrows(FactoryException.class, action::run).code());
    }
}
