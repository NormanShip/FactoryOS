package factoryos.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

/** 同一批 E01 对象规则，交由 E02 的 JUnit 执行和报告。 */
final class ObjectRulesTest {
    @Test
    void inventoryReceivesAndIssues() {
        Material wood = new Material("WOOD-BOARD", Material.Kind.RAW);
        Inventory inventory = new Inventory(wood, 100);
        inventory.requireCanIssue(20);
        inventory.requireCanReceive(10);
        assertEquals(100, inventory.availablePieces());
        inventory.issue(20);
        inventory.receive(10);
        assertEquals(90, inventory.availablePieces());
        assertEquals(wood, inventory.material());
    }

    @Test
    void inventoryRejectsInvalidQuantities() {
        Material wood = new Material("WOOD", Material.Kind.RAW);
        rejected(FactoryException.Code.INVALID_INPUT, () -> new Inventory(wood, -1));
        Inventory inventory = new Inventory(wood, 10);
        for (int invalid : new int[] {0, -1}) {
            rejected(FactoryException.Code.INVALID_INPUT, () -> inventory.requireCanIssue(invalid));
            rejected(FactoryException.Code.INVALID_INPUT,
                    () -> inventory.requireCanReceive(invalid));
            rejected(FactoryException.Code.INVALID_INPUT, () -> inventory.issue(invalid));
            rejected(FactoryException.Code.INVALID_INPUT, () -> inventory.receive(invalid));
            assertEquals(10, inventory.availablePieces());
        }
    }

    @Test
    void inventoryChecksIntegerBoundaries() {
        Inventory inventory = new Inventory(new Material("WOOD", Material.Kind.RAW), 80);
        rejected(FactoryException.Code.INSUFFICIENT_STOCK, () -> inventory.requireCanIssue(81));
        rejected(FactoryException.Code.INSUFFICIENT_STOCK, () -> inventory.issue(81));
        assertEquals(80, inventory.availablePieces());
        Inventory full = new Inventory(new Material("METAL", Material.Kind.RAW), Integer.MAX_VALUE);
        rejected(FactoryException.Code.QUANTITY_OVERFLOW, () -> full.requireCanReceive(1));
        rejected(FactoryException.Code.QUANTITY_OVERFLOW, () -> full.receive(1));
        assertEquals(Integer.MAX_VALUE, full.availablePieces());
        full.issue(Integer.MAX_VALUE);
        assertEquals(0, full.availablePieces());
        full.receive(Integer.MAX_VALUE);
        assertEquals(Integer.MAX_VALUE, full.availablePieces());
    }

    @Test
    void purchaseReceivesOnceAndChangesOnlyTarget() {
        Inventory target = new Inventory(new Material("WOOD", Material.Kind.RAW), 0);
        Inventory other = new Inventory(new Material("METAL", Material.Kind.RAW), 7);
        PurchaseOrder order = new PurchaseOrder("P-100", new PurchaseReceipt(target), 100);
        assertEquals("P-100", order.id());
        assertEquals("WOOD", order.materialCode());
        assertEquals(100, order.pieces());
        assertEquals(PurchaseOrder.Status.OPEN, order.status());
        order.receive();
        assertEquals(100, target.availablePieces());
        assertEquals(7, other.availablePieces());
        assertEquals(PurchaseOrder.Status.RECEIVED, order.status());
        rejected(FactoryException.Code.STATE_CONFLICT, order::receive);
        assertEquals(100, target.availablePieces());
        assertEquals(7, other.availablePieces());
        assertEquals(PurchaseOrder.Status.RECEIVED, order.status());
    }

    @Test
    void purchaseOverflowKeepsOrderOpen() {
        Inventory target = new Inventory(
                new Material("WOOD", Material.Kind.RAW), Integer.MAX_VALUE);
        PurchaseOrder order = new PurchaseOrder("P-1", new PurchaseReceipt(target), 1);
        rejected(FactoryException.Code.QUANTITY_OVERFLOW, order::receive);
        assertEquals(Integer.MAX_VALUE, target.availablePieces());
        assertEquals(PurchaseOrder.Status.OPEN, order.status());
    }

    @Test
    void productionCompletesOnce() {
        Inventory raw = new Inventory(new Material("WOOD-BOARD", Material.Kind.RAW), 100);
        Inventory product = new Inventory(new Material("SHELF", Material.Kind.PRODUCT), 0);
        ProductionTask task = new ProductionTask("T-10", new ProductionStock(product, raw), 10, 2);
        assertEquals("T-10", task.id());
        assertEquals("SHELF", task.productCode());
        assertEquals("WOOD-BOARD", task.rawCode());
        assertEquals(10, task.productPieces());
        assertEquals(2, task.rawPerProduct());
        task.complete();
        assertEquals(80, raw.availablePieces());
        assertEquals(10, product.availablePieces());
        assertEquals(ProductionTask.Status.COMPLETED, task.status());
        rejected(FactoryException.Code.STATE_CONFLICT, task::complete);
        assertEquals(80, raw.availablePieces());
        assertEquals(10, product.availablePieces());
        assertEquals(ProductionTask.Status.COMPLETED, task.status());
    }

    @Test
    void productionInsufficiencyKeepsBothStocksAndTask() {
        Inventory raw = new Inventory(new Material("WOOD", Material.Kind.RAW), 80);
        Inventory product = new Inventory(new Material("SHELF", Material.Kind.PRODUCT), 10);
        ProductionTask task = new ProductionTask("TOO-MUCH", new ProductionStock(product, raw), 81, 1);
        rejected(FactoryException.Code.INSUFFICIENT_STOCK, task::complete);
        assertEquals(80, raw.availablePieces());
        assertEquals(10, product.availablePieces());
        assertEquals(ProductionTask.Status.OPEN, task.status());
    }

    // region production-rejection-test
    @Test
    void productionOverflowKeepsBothStocksAndTask() {
        Inventory raw = new Inventory(new Material("WOOD", Material.Kind.RAW), 3);
        Inventory product = new Inventory(
                new Material("SHELF", Material.Kind.PRODUCT), Integer.MAX_VALUE - 1);
        ProductionTask task = new ProductionTask("OVER", new ProductionStock(product, raw), 2, 1);
        rejected(FactoryException.Code.QUANTITY_OVERFLOW, task::complete);
        assertEquals(3, raw.availablePieces());
        assertEquals(Integer.MAX_VALUE - 1, product.availablePieces());
        assertEquals(ProductionTask.Status.OPEN, task.status());
    }
    // endregion production-rejection-test

    @Test
    void multiplicationIsCheckedBeforeTaskExists() {
        Inventory raw = new Inventory(new Material("WOOD", Material.Kind.RAW), Integer.MAX_VALUE);
        Inventory product = new Inventory(new Material("SHELF", Material.Kind.PRODUCT), 0);
        rejected(FactoryException.Code.QUANTITY_OVERFLOW,
                () -> new ProductionTask("OVER", new ProductionStock(product, raw), Integer.MAX_VALUE, 2));
        assertEquals(Integer.MAX_VALUE, raw.availablePieces());
        assertEquals(0, product.availablePieces());
        ProductionTask largest = new ProductionTask(
                "MAX", new ProductionStock(product, raw), Integer.MAX_VALUE, 1);
        largest.complete();
        assertEquals(0, raw.availablePieces());
        assertEquals(Integer.MAX_VALUE, product.availablePieces());
        assertEquals(ProductionTask.Status.COMPLETED, largest.status());
    }

    @Test
    void directObjectsRejectWrongKinds() {
        Inventory raw = new Inventory(new Material("WOOD", Material.Kind.RAW), 10);
        Inventory product = new Inventory(new Material("SHELF", Material.Kind.PRODUCT), 0);
        rejected(FactoryException.Code.WRONG_KIND, () -> new PurchaseReceipt(product));
        rejected(FactoryException.Code.WRONG_KIND, () -> new ProductionStock(raw, raw));
        rejected(FactoryException.Code.WRONG_KIND, () -> new ProductionStock(product, product));
        assertEquals(10, raw.availablePieces());
        assertEquals(0, product.availablePieces());
    }

    @Test
    void directConstructorsValidateIdsAndQuantities() {
        Inventory raw = new Inventory(new Material("WOOD", Material.Kind.RAW), 0);
        Inventory product = new Inventory(new Material("SHELF", Material.Kind.PRODUCT), 0);
        for (String invalid : new String[] {null, "", "lower", "1WOOD", "A".repeat(41)}) {
            rejected(FactoryException.Code.INVALID_INPUT,
                    () -> new Material(invalid, Material.Kind.RAW));
            rejected(FactoryException.Code.INVALID_INPUT,
                    () -> new PurchaseOrder(invalid, new PurchaseReceipt(raw), 1));
            rejected(FactoryException.Code.INVALID_INPUT,
                    () -> new ProductionTask(invalid, new ProductionStock(product, raw), 1, 1));
        }
        assertEquals("A".repeat(40), new Material("A".repeat(40), Material.Kind.RAW).code());
        for (int invalid : new int[] {0, -1}) {
            rejected(FactoryException.Code.INVALID_INPUT,
                    () -> new PurchaseOrder("P", new PurchaseReceipt(raw), invalid));
            rejected(FactoryException.Code.INVALID_INPUT,
                    () -> new ProductionTask("T", new ProductionStock(product, raw), invalid, 1));
            rejected(FactoryException.Code.INVALID_INPUT,
                    () -> new ProductionTask("T", new ProductionStock(product, raw), 1, invalid));
        }
        assertEquals(0, raw.availablePieces());
        assertEquals(0, product.availablePieces());
    }

    @Test
    void directConstructorsRejectNullReferences() {
        Inventory raw = new Inventory(new Material("WOOD", Material.Kind.RAW), 0);
        Inventory product = new Inventory(new Material("SHELF", Material.Kind.PRODUCT), 0);
        rejected(FactoryException.Code.INVALID_INPUT, () -> new Material("WOOD", null));
        assertThrows(NullPointerException.class, () -> new Inventory(null, 0));
        assertThrows(NullPointerException.class, () -> new PurchaseOrder("P", null, 1));
        assertThrows(NullPointerException.class, () -> new ProductionTask("T", null, 1, 1));
        assertThrows(NullPointerException.class, () -> new PurchaseReceipt(null));
        assertThrows(NullPointerException.class, () -> new ProductionStock(null, raw));
        assertThrows(NullPointerException.class, () -> new ProductionStock(product, null));
    }

    @Test
    void factoryOwnsUniqueIdsAndExistingReferences() {
        Factory factory = new Factory();
        factory.addMaterial("WOOD", Material.Kind.RAW);
        factory.addMaterial("SHELF", Material.Kind.PRODUCT);
        rejected(FactoryException.Code.DUPLICATE_ID,
                () -> factory.addMaterial("WOOD", Material.Kind.PRODUCT));
        rejected(FactoryException.Code.NOT_FOUND, () -> factory.createPurchase("P", "MISSING", 1));
        rejected(FactoryException.Code.NOT_FOUND, () -> factory.purchase("P"));
        rejected(FactoryException.Code.NOT_FOUND, () -> factory.stockPieces("MISSING"));
        factory.createPurchase("P", "WOOD", 5);
        rejected(FactoryException.Code.DUPLICATE_ID, () -> factory.createPurchase("P", "WOOD", 9));
        assertEquals(5, factory.purchase("P").pieces());
        rejected(FactoryException.Code.NOT_FOUND,
                () -> factory.createProduction("T", "SHELF", "MISSING", 1, 1));
        rejected(FactoryException.Code.NOT_FOUND, () -> factory.production("T"));
        factory.createProduction("T", "SHELF", "WOOD", 1, 1);
        rejected(FactoryException.Code.DUPLICATE_ID,
                () -> factory.createProduction("T", "SHELF", "WOOD", 9, 9));
        assertEquals(1, factory.production("T").productPieces());
        assertEquals(1, factory.production("T").rawPerProduct());
        assertEquals(0, factory.stockPieces("WOOD"));
        assertEquals(0, factory.stockPieces("SHELF"));
    }

    @Test
    void ordersShareCurrentInventoryInsteadOfSnapshots() {
        Inventory raw = new Inventory(new Material("WOOD", Material.Kind.RAW), 0);
        Inventory product = new Inventory(new Material("SHELF", Material.Kind.PRODUCT), 0);
        PurchaseOrder firstReceipt = new PurchaseOrder("P-1", new PurchaseReceipt(raw), 5);
        PurchaseOrder secondReceipt = new PurchaseOrder("P-2", new PurchaseReceipt(raw), 5);
        ProductionTask firstTask = new ProductionTask("T-1", new ProductionStock(product, raw), 4, 1);
        ProductionTask secondTask = new ProductionTask("T-2", new ProductionStock(product, raw), 7, 1);
        firstReceipt.receive();
        secondReceipt.receive();
        firstTask.complete();
        rejected(FactoryException.Code.INSUFFICIENT_STOCK, secondTask::complete);
        assertEquals(6, raw.availablePieces());
        assertEquals(4, product.availablePieces());
        assertEquals(ProductionTask.Status.OPEN, secondTask.status());
        new PurchaseOrder("P-3", new PurchaseReceipt(raw), 1).receive();
        secondTask.complete();
        assertEquals(0, raw.availablePieces());
        assertEquals(11, product.availablePieces());
        assertEquals(PurchaseOrder.Status.RECEIVED, firstReceipt.status());
        assertEquals(PurchaseOrder.Status.RECEIVED, secondReceipt.status());
        assertEquals(ProductionTask.Status.COMPLETED, firstTask.status());
        assertEquals(ProductionTask.Status.COMPLETED, secondTask.status());
    }

    private static void rejected(FactoryException.Code expected, Runnable action) {
        FactoryException refusal = assertThrows(FactoryException.class, action::run);
        assertEquals(expected, refusal.code());
    }
}
