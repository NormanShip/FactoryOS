package factoryos;

import java.util.Objects;

/** E01 直接调用对象证明规则归属；E02 会把这些命名用例迁入 JUnit。 */
public final class ObjectRulesTest {
    private ObjectRulesTest() {
    }

    public static void main(String[] args) {
        inventoryReceivesAndIssues();
        System.out.println("PASS inventoryReceivesAndIssues");
        inventoryRejectsInvalidQuantities();
        System.out.println("PASS inventoryRejectsInvalidQuantities");
        inventoryChecksIntegerBoundaries();
        System.out.println("PASS inventoryChecksIntegerBoundaries");
        purchaseReceivesOnceAndChangesOnlyTarget();
        System.out.println("PASS purchaseReceivesOnceAndChangesOnlyTarget");
        purchaseOverflowKeepsOrderOpen();
        System.out.println("PASS purchaseOverflowKeepsOrderOpen");
        productionCompletesOnce();
        System.out.println("PASS productionCompletesOnce");
        productionInsufficiencyKeepsBothStocksAndTask();
        System.out.println("PASS productionInsufficiencyKeepsBothStocksAndTask");
        productionOverflowKeepsBothStocksAndTask();
        System.out.println("PASS productionOverflowKeepsBothStocksAndTask");
        multiplicationIsCheckedBeforeTaskExists();
        System.out.println("PASS multiplicationIsCheckedBeforeTaskExists");
        directObjectsRejectWrongKinds();
        System.out.println("PASS directObjectsRejectWrongKinds");
        directConstructorsValidateIdsAndQuantities();
        System.out.println("PASS directConstructorsValidateIdsAndQuantities");
        directConstructorsRejectNullReferences();
        System.out.println("PASS directConstructorsRejectNullReferences");
        factoryOwnsUniqueIdsAndExistingReferences();
        System.out.println("PASS factoryOwnsUniqueIdsAndExistingReferences");
        ordersShareCurrentInventoryInsteadOfSnapshots();
        System.out.println("PASS ordersShareCurrentInventoryInsteadOfSnapshots");
        System.out.println("Object rules: 14 tests passed");
    }

    private static void inventoryReceivesAndIssues() {
        Material wood = new Material("WOOD-BOARD", Material.Kind.RAW);
        Inventory inventory = new Inventory(wood, 100);
        inventory.requireCanIssue(20);
        inventory.requireCanReceive(10);
        equal(100, inventory.availablePieces());
        inventory.issue(20);
        inventory.receive(10);
        equal(90, inventory.availablePieces());
        equal(wood, inventory.material());
    }

    private static void inventoryRejectsInvalidQuantities() {
        Material wood = new Material("WOOD", Material.Kind.RAW);
        rejected(FactoryException.Code.INVALID_INPUT, () -> new Inventory(wood, -1));
        Inventory inventory = new Inventory(wood, 10);
        for (int invalid : new int[] {0, -1}) {
            rejected(FactoryException.Code.INVALID_INPUT, () -> inventory.requireCanIssue(invalid));
            rejected(FactoryException.Code.INVALID_INPUT,
                    () -> inventory.requireCanReceive(invalid));
            rejected(FactoryException.Code.INVALID_INPUT, () -> inventory.issue(invalid));
            rejected(FactoryException.Code.INVALID_INPUT, () -> inventory.receive(invalid));
            equal(10, inventory.availablePieces());
        }
    }

    private static void inventoryChecksIntegerBoundaries() {
        Inventory inventory = new Inventory(new Material("WOOD", Material.Kind.RAW), 80);
        rejected(FactoryException.Code.INSUFFICIENT_STOCK, () -> inventory.requireCanIssue(81));
        rejected(FactoryException.Code.INSUFFICIENT_STOCK, () -> inventory.issue(81));
        equal(80, inventory.availablePieces());
        Inventory full = new Inventory(new Material("METAL", Material.Kind.RAW), Integer.MAX_VALUE);
        rejected(FactoryException.Code.QUANTITY_OVERFLOW, () -> full.requireCanReceive(1));
        rejected(FactoryException.Code.QUANTITY_OVERFLOW, () -> full.receive(1));
        equal(Integer.MAX_VALUE, full.availablePieces());
        full.issue(Integer.MAX_VALUE);
        equal(0, full.availablePieces());
        full.receive(Integer.MAX_VALUE);
        equal(Integer.MAX_VALUE, full.availablePieces());
    }

    private static void purchaseReceivesOnceAndChangesOnlyTarget() {
        Inventory target = new Inventory(new Material("WOOD", Material.Kind.RAW), 0);
        Inventory other = new Inventory(new Material("METAL", Material.Kind.RAW), 7);
        PurchaseOrder order = new PurchaseOrder("P-100", target, 100);
        equal("P-100", order.id());
        equal("WOOD", order.materialCode());
        equal(100, order.pieces());
        equal(PurchaseOrder.Status.OPEN, order.status());
        order.receive();
        equal(100, target.availablePieces());
        equal(7, other.availablePieces());
        equal(PurchaseOrder.Status.RECEIVED, order.status());
        rejected(FactoryException.Code.STATE_CONFLICT, order::receive);
        equal(100, target.availablePieces());
        equal(7, other.availablePieces());
        equal(PurchaseOrder.Status.RECEIVED, order.status());
    }

    private static void purchaseOverflowKeepsOrderOpen() {
        Inventory target = new Inventory(
                new Material("WOOD", Material.Kind.RAW), Integer.MAX_VALUE);
        PurchaseOrder order = new PurchaseOrder("P-1", target, 1);
        rejected(FactoryException.Code.QUANTITY_OVERFLOW, order::receive);
        equal(Integer.MAX_VALUE, target.availablePieces());
        equal(PurchaseOrder.Status.OPEN, order.status());
    }

    private static void productionCompletesOnce() {
        Inventory raw = new Inventory(new Material("WOOD-BOARD", Material.Kind.RAW), 100);
        Inventory product = new Inventory(new Material("SHELF", Material.Kind.PRODUCT), 0);
        ProductionTask task = new ProductionTask("T-10", product, raw, 10, 2);
        equal("T-10", task.id());
        equal("SHELF", task.productCode());
        equal("WOOD-BOARD", task.rawCode());
        equal(10, task.productPieces());
        equal(2, task.rawPerProduct());
        task.complete();
        equal(80, raw.availablePieces());
        equal(10, product.availablePieces());
        equal(ProductionTask.Status.COMPLETED, task.status());
        rejected(FactoryException.Code.STATE_CONFLICT, task::complete);
        equal(80, raw.availablePieces());
        equal(10, product.availablePieces());
        equal(ProductionTask.Status.COMPLETED, task.status());
    }

    private static void productionInsufficiencyKeepsBothStocksAndTask() {
        Inventory raw = new Inventory(new Material("WOOD", Material.Kind.RAW), 80);
        Inventory product = new Inventory(new Material("SHELF", Material.Kind.PRODUCT), 10);
        ProductionTask task = new ProductionTask("TOO-MUCH", product, raw, 81, 1);
        rejected(FactoryException.Code.INSUFFICIENT_STOCK, task::complete);
        equal(80, raw.availablePieces());
        equal(10, product.availablePieces());
        equal(ProductionTask.Status.OPEN, task.status());
    }

    private static void productionOverflowKeepsBothStocksAndTask() {
        Inventory raw = new Inventory(new Material("WOOD", Material.Kind.RAW), 3);
        Inventory product = new Inventory(
                new Material("SHELF", Material.Kind.PRODUCT), Integer.MAX_VALUE - 1);
        ProductionTask task = new ProductionTask("OVER", product, raw, 2, 1);
        rejected(FactoryException.Code.QUANTITY_OVERFLOW, task::complete);
        equal(3, raw.availablePieces());
        equal(Integer.MAX_VALUE - 1, product.availablePieces());
        equal(ProductionTask.Status.OPEN, task.status());
    }

    private static void multiplicationIsCheckedBeforeTaskExists() {
        Inventory raw = new Inventory(new Material("WOOD", Material.Kind.RAW), Integer.MAX_VALUE);
        Inventory product = new Inventory(new Material("SHELF", Material.Kind.PRODUCT), 0);
        rejected(FactoryException.Code.QUANTITY_OVERFLOW,
                () -> new ProductionTask("OVER", product, raw, Integer.MAX_VALUE, 2));
        equal(Integer.MAX_VALUE, raw.availablePieces());
        equal(0, product.availablePieces());
        ProductionTask largest = new ProductionTask("MAX", product, raw, Integer.MAX_VALUE, 1);
        largest.complete();
        equal(0, raw.availablePieces());
        equal(Integer.MAX_VALUE, product.availablePieces());
        equal(ProductionTask.Status.COMPLETED, largest.status());
    }

    private static void directObjectsRejectWrongKinds() {
        Inventory raw = new Inventory(new Material("WOOD", Material.Kind.RAW), 10);
        Inventory product = new Inventory(new Material("SHELF", Material.Kind.PRODUCT), 0);
        rejected(FactoryException.Code.WRONG_KIND, () -> new PurchaseOrder("P", product, 1));
        rejected(FactoryException.Code.WRONG_KIND, () -> new ProductionTask("T", raw, raw, 1, 1));
        rejected(FactoryException.Code.WRONG_KIND,
                () -> new ProductionTask("T", product, product, 1, 1));
        equal(10, raw.availablePieces());
        equal(0, product.availablePieces());
    }

    private static void directConstructorsValidateIdsAndQuantities() {
        Inventory raw = new Inventory(new Material("WOOD", Material.Kind.RAW), 0);
        Inventory product = new Inventory(new Material("SHELF", Material.Kind.PRODUCT), 0);
        for (String invalid : new String[] {null, "", "lower", "1WOOD", "A".repeat(41)}) {
            rejected(FactoryException.Code.INVALID_INPUT,
                    () -> new Material(invalid, Material.Kind.RAW));
            rejected(FactoryException.Code.INVALID_INPUT, () -> new PurchaseOrder(invalid, raw, 1));
            rejected(FactoryException.Code.INVALID_INPUT,
                    () -> new ProductionTask(invalid, product, raw, 1, 1));
        }
        equal("A".repeat(40), new Material("A".repeat(40), Material.Kind.RAW).code());
        for (int invalid : new int[] {0, -1}) {
            rejected(FactoryException.Code.INVALID_INPUT,
                    () -> new PurchaseOrder("P", raw, invalid));
            rejected(FactoryException.Code.INVALID_INPUT,
                    () -> new ProductionTask("T", product, raw, invalid, 1));
            rejected(FactoryException.Code.INVALID_INPUT,
                    () -> new ProductionTask("T", product, raw, 1, invalid));
        }
        equal(0, raw.availablePieces());
        equal(0, product.availablePieces());
    }

    private static void directConstructorsRejectNullReferences() {
        Inventory raw = new Inventory(new Material("WOOD", Material.Kind.RAW), 0);
        Inventory product = new Inventory(new Material("SHELF", Material.Kind.PRODUCT), 0);
        rejected(FactoryException.Code.INVALID_INPUT, () -> new Material("WOOD", null));
        nullRejected(() -> new Inventory(null, 0));
        nullRejected(() -> new PurchaseOrder("P", null, 1));
        nullRejected(() -> new ProductionTask("T", null, raw, 1, 1));
        nullRejected(() -> new ProductionTask("T", product, null, 1, 1));
    }

    private static void factoryOwnsUniqueIdsAndExistingReferences() {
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
        equal(5, factory.purchase("P").pieces());
        rejected(FactoryException.Code.NOT_FOUND,
                () -> factory.createProduction("T", "SHELF", "MISSING", 1, 1));
        rejected(FactoryException.Code.NOT_FOUND, () -> factory.production("T"));
        factory.createProduction("T", "SHELF", "WOOD", 1, 1);
        rejected(FactoryException.Code.DUPLICATE_ID,
                () -> factory.createProduction("T", "SHELF", "WOOD", 9, 9));
        equal(1, factory.production("T").productPieces());
        equal(1, factory.production("T").rawPerProduct());
        equal(0, factory.stockPieces("WOOD"));
        equal(0, factory.stockPieces("SHELF"));
    }

    private static void ordersShareCurrentInventoryInsteadOfSnapshots() {
        Inventory raw = new Inventory(new Material("WOOD", Material.Kind.RAW), 0);
        Inventory product = new Inventory(new Material("SHELF", Material.Kind.PRODUCT), 0);
        PurchaseOrder firstReceipt = new PurchaseOrder("P-1", raw, 5);
        PurchaseOrder secondReceipt = new PurchaseOrder("P-2", raw, 5);
        ProductionTask firstTask = new ProductionTask("T-1", product, raw, 4, 1);
        ProductionTask secondTask = new ProductionTask("T-2", product, raw, 7, 1);
        firstReceipt.receive();
        secondReceipt.receive();
        firstTask.complete();
        rejected(FactoryException.Code.INSUFFICIENT_STOCK, secondTask::complete);
        equal(6, raw.availablePieces());
        equal(4, product.availablePieces());
        equal(ProductionTask.Status.OPEN, secondTask.status());
        new PurchaseOrder("P-3", raw, 1).receive();
        secondTask.complete();
        equal(0, raw.availablePieces());
        equal(11, product.availablePieces());
        equal(PurchaseOrder.Status.RECEIVED, firstReceipt.status());
        equal(PurchaseOrder.Status.RECEIVED, secondReceipt.status());
        equal(ProductionTask.Status.COMPLETED, firstTask.status());
        equal(ProductionTask.Status.COMPLETED, secondTask.status());
    }

    private static void equal(Object expected, Object actual) {
        if (!Objects.equals(expected, actual)) {
            throw new AssertionError("Expected " + expected + " but was " + actual);
        }
    }

    private static void rejected(FactoryException.Code expected, Runnable action) {
        try {
            action.run();
        } catch (FactoryException refusal) {
            equal(expected, refusal.code());
            return;
        }
        throw new AssertionError("Expected refusal " + expected);
    }

    private static void nullRejected(Runnable action) {
        try {
            action.run();
        } catch (NullPointerException refusal) {
            return;
        }
        throw new AssertionError("Expected null reference rejection");
    }
}
