package factoryos.domain;

import factoryos.FactoryOS;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringReader;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;

/** E06流程表直接驱动允许/禁止动作断言；每次拒绝同时检查关联库存和单据状态。 */
final class WorkflowRulesTest {
    @Test
    void purchaseApprovalIsAllowedOnlyForControlledDraft() {
        for (PurchaseOrder.Status status : PurchaseOrder.Status.values()) {
            PurchaseScenario scenario = purchaseAt(status);
            if (status == PurchaseOrder.Status.DRAFT) {
                scenario.order().approve();
                assertEquals(new PurchaseFacts(0, 7, PurchaseOrder.Status.APPROVED), facts(scenario));
            } else {
                rejectPurchase(scenario, scenario.order()::approve);
            }
        }
    }

    @Test
    void purchaseReceiptAllowsSimplifiedOpenOrApprovedControlledOrder() {
        for (PurchaseOrder.Status status : PurchaseOrder.Status.values()) {
            PurchaseScenario scenario = purchaseAt(status);
            if (status == PurchaseOrder.Status.OPEN || status == PurchaseOrder.Status.APPROVED) {
                scenario.order().receive();
                assertEquals(new PurchaseFacts(100, 7, PurchaseOrder.Status.RECEIVED), facts(scenario));
            } else {
                rejectPurchase(scenario, scenario.order()::receive);
            }
        }
    }

    @Test
    void purchaseCancellationIsAllowedOnlyBeforeControlledReceipt() {
        for (PurchaseOrder.Status status : PurchaseOrder.Status.values()) {
            PurchaseScenario scenario = purchaseAt(status);
            if (status == PurchaseOrder.Status.DRAFT || status == PurchaseOrder.Status.APPROVED) {
                scenario.order().cancel();
                assertEquals(new PurchaseFacts(0, 7, PurchaseOrder.Status.CANCELLED), facts(scenario));
            } else {
                rejectPurchase(scenario, scenario.order()::cancel);
            }
        }
    }

    @Test
    void overflowingReceiptKeepsApprovalAndEveryStock() {
        Inventory wood = new Inventory(new Material("WOOD", Material.Kind.RAW), Integer.MAX_VALUE);
        Inventory other = new Inventory(new Material("METAL", Material.Kind.RAW), 7);
        PurchaseOrder order = PurchaseOrder.controlled("P", new PurchaseReceipt(wood), 1);
        order.approve();
        PurchaseScenario scenario = new PurchaseScenario(order, wood, other);
        PurchaseFacts before = facts(scenario);

        FactoryException refusal = assertThrows(FactoryException.class, order::receive);

        assertEquals(FactoryException.Code.QUANTITY_OVERFLOW, refusal.code());
        assertEquals(before, facts(scenario));
    }

    @Test
    void productionApprovalIsAllowedOnlyForControlledDraft() {
        for (ProductionTask.Status status : ProductionTask.Status.values()) {
            ProductionScenario scenario = productionAt(status);
            if (status == ProductionTask.Status.DRAFT) {
                scenario.task().approve();
                assertEquals(new ProductionFacts(100, 0, 7, 0, ProductionTask.Status.APPROVED),
                        facts(scenario));
            } else {
                rejectProduction(scenario, scenario.task()::approve);
            }
        }
    }

    @Test
    void reserveAndReleaseOnlyMoveBetweenApprovedAndReserved() {
        for (ProductionTask.Status status : ProductionTask.Status.values()) {
            ProductionScenario scenario = productionAt(status);
            if (status == ProductionTask.Status.APPROVED) {
                scenario.task().reserve();
                assertEquals(new ProductionFacts(100, 0, 7, 20, ProductionTask.Status.RESERVED), facts(scenario));
            } else {
                rejectProduction(scenario, scenario.task()::reserve);
            }

            ProductionScenario other = productionAt(status);
            if (status == ProductionTask.Status.RESERVED) {
                other.task().release();
                assertEquals(new ProductionFacts(100, 0, 7, 0, ProductionTask.Status.APPROVED), facts(other));
            } else {
                rejectProduction(other, other.task()::release);
            }
        }
    }

    @Test
    void productionIssueFromApprovalOrReservationDeductsRawExactlyOnce() {
        for (ProductionTask.Status status : ProductionTask.Status.values()) {
            ProductionScenario scenario = productionAt(status);
            if (status == ProductionTask.Status.APPROVED || status == ProductionTask.Status.RESERVED) {
                scenario.task().issue();
                assertEquals(new ProductionFacts(80, 0, 7, 0, ProductionTask.Status.ISSUED),
                        facts(scenario));
            } else {
                rejectProduction(scenario, scenario.task()::issue);
            }
        }
    }

    @Test
    void qualityCanBeRecordedOnlyForIssuedProductionAndNeverChangesStocks() {
        for (ProductionTask.Status status : ProductionTask.Status.values()) {
            for (ProductionTask.QualityResult result : ProductionTask.QualityResult.values()) {
                ProductionScenario scenario = productionAt(status);
                if (status == ProductionTask.Status.ISSUED) {
                    scenario.task().recordQuality(result);
                    ProductionTask.Status expected = result == ProductionTask.QualityResult.PASS
                            ? ProductionTask.Status.QUALITY_PASSED : ProductionTask.Status.QUALITY_FAILED;
                    assertEquals(new ProductionFacts(80, 0, 7, 0, expected), facts(scenario));
                } else {
                    rejectProduction(scenario, () -> scenario.task().recordQuality(result));
                }
            }
        }
    }

    @Test
    void reworkIsAllowedOnlyForFailedQualityAndDoesNotIssueMoreRaw() {
        for (ProductionTask.Status status : ProductionTask.Status.values()) {
            ProductionScenario scenario = productionAt(status);
            if (status == ProductionTask.Status.QUALITY_FAILED) {
                scenario.task().rework();
                assertEquals(new ProductionFacts(80, 0, 7, 0, ProductionTask.Status.ISSUED),
                        facts(scenario));
            } else {
                rejectProduction(scenario, scenario.task()::rework);
            }
        }
    }

    @Test
    void completionAllowsSimplifiedOpenOrPassedQualityAndHasDifferentRawEffect() {
        for (ProductionTask.Status status : ProductionTask.Status.values()) {
            ProductionScenario scenario = productionAt(status);
            if (status == ProductionTask.Status.OPEN
                    || status == ProductionTask.Status.QUALITY_PASSED) {
                scenario.task().complete();
                assertEquals(new ProductionFacts(80, 10, 7, 0, ProductionTask.Status.COMPLETED),
                        facts(scenario));
            } else {
                rejectProduction(scenario, scenario.task()::complete);
            }
        }
    }

    @Test
    void cancellationBeforeIssueReleasesAnyReservation() {
        for (ProductionTask.Status status : ProductionTask.Status.values()) {
            ProductionScenario scenario = productionAt(status);
            if (status == ProductionTask.Status.DRAFT || status == ProductionTask.Status.APPROVED
                    || status == ProductionTask.Status.RESERVED) {
                scenario.task().cancel();
                assertEquals(new ProductionFacts(100, 0, 7, 0, ProductionTask.Status.CANCELLED),
                        facts(scenario));
            } else {
                rejectProduction(scenario, scenario.task()::cancel);
            }
        }
    }

    @Test
    void insufficientRawKeepsApprovedTaskAndAllStocks() {
        Inventory wood = new Inventory(new Material("WOOD", Material.Kind.RAW), 19);
        Inventory shelf = new Inventory(new Material("SHELF", Material.Kind.PRODUCT), 0);
        Inventory other = new Inventory(new Material("METAL", Material.Kind.RAW), 7);
        ProductionTask task = ProductionTask.controlled("T", new ProductionStock(shelf, wood), 10, 2);
        task.approve();
        ProductionScenario scenario = new ProductionScenario(task, wood, shelf, other);
        ProductionFacts before = facts(scenario);

        FactoryException refusal = assertThrows(FactoryException.class, task::issue);

        assertEquals(FactoryException.Code.INSUFFICIENT_STOCK, refusal.code());
        assertEquals(before, facts(scenario));
    }

    @Test
    void overflowingCompletionPreservesPassedQualityAndPriorMaterialIssue() {
        Inventory wood = new Inventory(new Material("WOOD", Material.Kind.RAW), 100);
        Inventory shelf = new Inventory(new Material("SHELF", Material.Kind.PRODUCT), Integer.MAX_VALUE);
        Inventory other = new Inventory(new Material("METAL", Material.Kind.RAW), 7);
        ProductionTask task = ProductionTask.controlled("T", new ProductionStock(shelf, wood), 10, 2);
        task.approve();
        task.issue();
        task.recordQuality(ProductionTask.QualityResult.PASS);
        ProductionScenario scenario = new ProductionScenario(task, wood, shelf, other);
        ProductionFacts before = facts(scenario);

        FactoryException refusal = assertThrows(FactoryException.class, task::complete);

        assertEquals(FactoryException.Code.QUANTITY_OVERFLOW, refusal.code());
        assertEquals(before, facts(scenario));
        assertEquals(80, wood.availablePieces());
        assertEquals(ProductionTask.Status.QUALITY_PASSED, task.status());
    }

    @Test
    void repeatedReworkDoesNotTakeMaterialTwice() {
        ProductionScenario scenario = productionAt(ProductionTask.Status.ISSUED);
        for (int rework = 0; rework < 3; rework++) {
            scenario.task().recordQuality(ProductionTask.QualityResult.FAIL);
            scenario.task().rework();
            assertEquals(new ProductionFacts(80, 0, 7, 0, ProductionTask.Status.ISSUED), facts(scenario));
        }
        scenario.task().recordQuality(ProductionTask.QualityResult.PASS);
        scenario.task().complete();
        assertEquals(new ProductionFacts(80, 10, 7, 0, ProductionTask.Status.COMPLETED), facts(scenario));
    }

    @Test
    void missingQualityResultIsRejectedWithoutChangingIssuedFacts() {
        ProductionScenario scenario = productionAt(ProductionTask.Status.ISSUED);
        ProductionFacts before = facts(scenario);
        FactoryException refusal = assertThrows(FactoryException.class,
                () -> scenario.task().recordQuality(null));
        assertEquals(FactoryException.Code.INVALID_INPUT, refusal.code());
        assertEquals(before, facts(scenario));
    }

    @Test
    void invalidControlledCreationDoesNotRegisterOrdersOrChangeStocks() {
        Factory factory = new Factory();
        factory.addMaterial("WOOD", Material.Kind.RAW);
        factory.addMaterial("SHELF", Material.Kind.PRODUCT);
        assertThrows(FactoryException.class, () -> factory.createControlledPurchase("P", "WOOD", 0));
        FactoryException missingPurchase = assertThrows(FactoryException.class, () -> factory.purchase("P"));
        assertEquals(FactoryException.Code.NOT_FOUND, missingPurchase.code());
        FactoryException overflow = assertThrows(FactoryException.class,
                () -> factory.createControlledProduction("T", "SHELF", "WOOD", Integer.MAX_VALUE, 2));
        assertEquals(FactoryException.Code.QUANTITY_OVERFLOW, overflow.code());
        FactoryException missingTask = assertThrows(FactoryException.class, () -> factory.production("T"));
        assertEquals(FactoryException.Code.NOT_FOUND, missingTask.code());
        assertEquals(0, factory.stockPieces("WOOD"));
        assertEquals(0, factory.stockPieces("SHELF"));
    }

    @Test
    void controlledWorkflowFixtureRunsWithHandComputedStocks() throws IOException {
        assertFixture("workflow-input.txt", "workflow-output.txt", 0);
    }

    @Test
    void rejectedWorkflowFixtureContinuesAndPreservesFacts() throws IOException {
        assertFixture("workflow-failures-input.txt", "workflow-failures-output.txt", 1);
    }

    @Test
    void invalidWorkflowSyntaxCannotCreateOrAdvanceOrders() {
        FactoryOS cli = new FactoryOS();
        cli.execute("material add WOOD RAW");
        cli.execute("material add SHELF PRODUCT");
        for (String invalid : List.of("purchase create P WOOD 100 CONTROLLED",
                "purchase create P WOOD 100 controlled extra",
                "production create T SHELF WOOD 10 2 controlled extra")) {
            FactoryException refusal = assertThrows(FactoryException.class, () -> cli.execute(invalid));
            assertEquals(FactoryException.Code.INVALID_INPUT, refusal.code());
        }
        assertEquals("OK production T DRAFT", cli.execute("production create T SHELF WOOD 10 2 controlled"));
        for (String invalid : List.of("production quality T MAYBE", "production quality T",
                "production approve T extra", "purchase cancel")) {
            FactoryException refusal = assertThrows(FactoryException.class, () -> cli.execute(invalid));
            assertEquals(FactoryException.Code.INVALID_INPUT, refusal.code());
        }
        assertEquals("PRODUCTION T SHELF WOOD 10 2 DRAFT", cli.execute("production show T"));
        assertEquals("STOCK WOOD 0", cli.execute("stock WOOD"));
        assertEquals("STOCK SHELF 0", cli.execute("stock SHELF"));
    }

    private static PurchaseScenario purchaseAt(PurchaseOrder.Status status) {
        Inventory wood = new Inventory(new Material("WOOD", Material.Kind.RAW), 0);
        Inventory other = new Inventory(new Material("METAL", Material.Kind.RAW), 7);
        PurchaseReceipt receipt = new PurchaseReceipt(wood);
        PurchaseOrder order = status == PurchaseOrder.Status.OPEN
                ? new PurchaseOrder("P", receipt, 100) : PurchaseOrder.controlled("P", receipt, 100);
        switch (status) {
            case OPEN, DRAFT -> { }
            case APPROVED -> order.approve();
            case RECEIVED -> {
                order.approve();
                order.receive();
            }
            case CANCELLED -> order.cancel();
        }
        assertEquals(status, order.status(), "scenario preparation");
        return new PurchaseScenario(order, wood, other);
    }

    private static ProductionScenario productionAt(ProductionTask.Status status) {
        Inventory wood = new Inventory(new Material("WOOD", Material.Kind.RAW), 100);
        Inventory shelf = new Inventory(new Material("SHELF", Material.Kind.PRODUCT), 0);
        Inventory other = new Inventory(new Material("METAL", Material.Kind.RAW), 7);
        ProductionStock stock = new ProductionStock(shelf, wood);
        ProductionTask task = status == ProductionTask.Status.OPEN
                ? new ProductionTask("T", stock, 10, 2)
                : ProductionTask.controlled("T", stock, 10, 2);
        switch (status) {
            case OPEN, DRAFT -> { }
            case APPROVED -> task.approve();
            case RESERVED -> {
                task.approve();
                task.reserve();
            }
            case CANCELLED -> task.cancel();
            case ISSUED, QUALITY_PASSED, QUALITY_FAILED, COMPLETED -> {
                task.approve();
                task.issue();
                if (status == ProductionTask.Status.QUALITY_FAILED) {
                    task.recordQuality(ProductionTask.QualityResult.FAIL);
                } else if (status != ProductionTask.Status.ISSUED) {
                    task.recordQuality(ProductionTask.QualityResult.PASS);
                    if (status == ProductionTask.Status.COMPLETED) {
                        task.complete();
                    }
                }
            }
        }
        assertEquals(status, task.status(), "scenario preparation");
        return new ProductionScenario(task, wood, shelf, other);
    }

    private static void rejectPurchase(PurchaseScenario scenario, Runnable action) {
        PurchaseFacts before = facts(scenario);
        FactoryException refusal = assertThrows(FactoryException.class, action::run);
        assertEquals(FactoryException.Code.STATE_CONFLICT, refusal.code());
        assertEquals(before, facts(scenario));
    }

    private static void rejectProduction(ProductionScenario scenario, Runnable action) {
        ProductionFacts before = facts(scenario);
        FactoryException refusal = assertThrows(FactoryException.class, action::run);
        assertEquals(FactoryException.Code.STATE_CONFLICT, refusal.code());
        assertEquals(before, facts(scenario));
    }

    private static PurchaseFacts facts(PurchaseScenario scenario) {
        return new PurchaseFacts(scenario.wood().availablePieces(), scenario.other().availablePieces(),
                scenario.order().status());
    }

    private static ProductionFacts facts(ProductionScenario scenario) {
        return new ProductionFacts(scenario.wood().availablePieces(), scenario.shelf().availablePieces(),
                scenario.other().availablePieces(), scenario.wood().position().reserved(), scenario.task().status());
    }

    private static void assertFixture(String inputName, String outputName, int expectedExit) throws IOException {
        StringWriter output = new StringWriter();
        String input = Files.readString(Path.of("fixtures", inputName), StandardCharsets.UTF_8);
        int exit = new FactoryOS().run(new StringReader(input), new PrintWriter(output));
        assertEquals(expectedExit, exit);
        List<String> expected = Files.readAllLines(Path.of("fixtures", outputName), StandardCharsets.UTF_8);
        List<String> actual = output.toString().lines().toList();
        assertEquals(expected.size(), actual.size());
        for (int line = 0; line < expected.size(); line++) {
            String expectedLine = expected.get(line);
            if (expectedLine.endsWith(" <message>")) {
                String prefix = expectedLine.substring(0, expectedLine.length() - "<message>".length());
                assertTrue(actual.get(line).startsWith(prefix), "fixture line " + (line + 1));
                assertTrue(!actual.get(line).substring(prefix.length()).isBlank());
            } else {
                assertEquals(expectedLine, actual.get(line), "fixture line " + (line + 1));
            }
        }
    }

    private record PurchaseScenario(PurchaseOrder order, Inventory wood, Inventory other) {
    }
    private record PurchaseFacts(int woodPieces, int otherPieces, PurchaseOrder.Status status) {
    }
    private record ProductionScenario(
            ProductionTask task, Inventory wood, Inventory shelf, Inventory other) {
    }
    private record ProductionFacts(
            int woodPieces, int shelfPieces, int otherPieces, int reserved, ProductionTask.Status status) {
    }
}
