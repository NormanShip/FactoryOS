package factoryos.example;

import java.util.List;
import java.util.Objects;

/**
 * 无第三方依赖的风格样例测试入口，不是项目自建测试框架。
 * 正式 FactoryOS 进入 E02 后使用 JUnit，不扩展这里的断言工具。
 */
public final class InventoryTest {
    private InventoryTest() {
    }

    public static void main(String[] args) {
        List<TestCase> tests = List.of(
                new TestCase("initial state", InventoryTest::preservesInitialState),
                new TestCase("receive", InventoryTest::receiptIncreasesStock),
                new TestCase("issue", InventoryTest::issueDecreasesStock),
                new TestCase("issue all", InventoryTest::canIssueAllAvailableStock),
                new TestCase("negative initial stock", InventoryTest::rejectsNegativeInitialStock),
                new TestCase("null material", InventoryTest::rejectsNullMaterialCode),
                new TestCase("blank material", InventoryTest::rejectsBlankMaterialCode),
                new TestCase("zero receipt", InventoryTest::rejectsZeroReceiptWithoutChange),
                new TestCase("negative receipt",
                        InventoryTest::rejectsNegativeReceiptWithoutChange),
                new TestCase("zero issue", InventoryTest::rejectsZeroIssueWithoutChange),
                new TestCase("negative issue", InventoryTest::rejectsNegativeIssueWithoutChange),
                new TestCase("insufficient stock", InventoryTest::rejectedIssuePreservesState),
                new TestCase("overflow receipt", InventoryTest::overflowPreservesState),
                new TestCase("maximum receipt", InventoryTest::canReceiveUpToIntegerLimit),
                new TestCase("maximum issue", InventoryTest::canIssueIntegerLimit),
                new TestCase("separate materials", InventoryTest::materialsDoNotShareState),
                new TestCase("small state space", InventoryTest::checksSmallStateSpace));

        for (TestCase test : tests) {
            test.body().run();
            System.out.println("PASS " + test.name());
        }
        System.out.println("PASS " + tests.size() + " tests");
    }

    private static void preservesInitialState() {
        Inventory inventory = new Inventory("WOOD-BOARD", 100);
        equal("WOOD-BOARD", inventory.materialCode());
        equal(100, inventory.availablePieces());
    }

    private static void receiptIncreasesStock() {
        Inventory inventory = new Inventory("WOOD-BOARD", 10);
        inventory.receive(5);
        equal(15, inventory.availablePieces());
    }

    private static void issueDecreasesStock() {
        Inventory inventory = new Inventory("WOOD-BOARD", 100);
        inventory.issue(20);
        equal(80, inventory.availablePieces());
    }

    private static void canIssueAllAvailableStock() {
        Inventory inventory = new Inventory("WOOD-BOARD", 20);
        inventory.issue(20);
        equal(0, inventory.availablePieces());
    }

    private static void rejectsNegativeInitialStock() {
        expectThrows(IllegalArgumentException.class, () -> new Inventory("WOOD-BOARD", -1));
    }

    private static void rejectsNullMaterialCode() {
        expectThrows(NullPointerException.class, () -> new Inventory(null, 0));
    }

    private static void rejectsBlankMaterialCode() {
        expectThrows(IllegalArgumentException.class, () -> new Inventory("  ", 0));
    }

    private static void rejectsZeroReceiptWithoutChange() {
        Inventory inventory = new Inventory("WOOD-BOARD", 10);
        expectThrows(IllegalArgumentException.class, () -> inventory.receive(0));
        equal(10, inventory.availablePieces());
    }

    private static void rejectsNegativeReceiptWithoutChange() {
        Inventory inventory = new Inventory("WOOD-BOARD", 10);
        expectThrows(IllegalArgumentException.class, () -> inventory.receive(-5));
        equal(10, inventory.availablePieces());
    }

    private static void rejectsZeroIssueWithoutChange() {
        Inventory inventory = new Inventory("WOOD-BOARD", 10);
        expectThrows(IllegalArgumentException.class, () -> inventory.issue(0));
        equal(10, inventory.availablePieces());
    }

    private static void rejectsNegativeIssueWithoutChange() {
        Inventory inventory = new Inventory("WOOD-BOARD", 10);
        expectThrows(IllegalArgumentException.class, () -> inventory.issue(-5));
        equal(10, inventory.availablePieces());
    }

    // region rejected-issue-test
    private static void rejectedIssuePreservesState() {
        Inventory inventory = new Inventory("WOOD-BOARD", 80);

        InsufficientStockException exception = expectThrows(
                InsufficientStockException.class, () -> inventory.issue(81));

        equal("WOOD-BOARD", exception.materialCode());
        equal(80, exception.availablePieces());
        equal(81, exception.requestedPieces());
        equal(80, inventory.availablePieces());
    }
    // endregion rejected-issue-test

    private static void overflowPreservesState() {
        Inventory inventory = new Inventory("WOOD-BOARD", Integer.MAX_VALUE);
        expectThrows(ArithmeticException.class, () -> inventory.receive(1));
        equal(Integer.MAX_VALUE, inventory.availablePieces());
    }

    private static void canReceiveUpToIntegerLimit() {
        Inventory inventory = new Inventory("WOOD-BOARD", 0);
        inventory.receive(Integer.MAX_VALUE);
        equal(Integer.MAX_VALUE, inventory.availablePieces());
    }

    private static void canIssueIntegerLimit() {
        Inventory inventory = new Inventory("WOOD-BOARD", Integer.MAX_VALUE);
        inventory.issue(Integer.MAX_VALUE);
        equal(0, inventory.availablePieces());
    }

    private static void materialsDoNotShareState() {
        Inventory wood = new Inventory("WOOD-BOARD", 100);
        Inventory steel = new Inventory("STEEL-PLATE", 50);
        wood.issue(20);
        equal(80, wood.availablePieces());
        equal(50, steel.availablePieces());
    }

    private static void checksSmallStateSpace() {
        for (int initial = 0; initial <= 20; initial++) {
            for (int requested = -2; requested <= 22; requested++) {
                Inventory inventory = new Inventory("WOOD-BOARD", initial);
                int request = requested;
                if (requested <= 0) {
                    expectThrows(IllegalArgumentException.class, () -> inventory.issue(request));
                    equal(initial, inventory.availablePieces());
                } else if (requested > initial) {
                    expectThrows(InsufficientStockException.class, () -> inventory.issue(request));
                    equal(initial, inventory.availablePieces());
                } else {
                    inventory.issue(requested);
                    equal(initial - requested, inventory.availablePieces());
                }
            }
        }
    }

    private static void equal(Object expected, Object actual) {
        if (!Objects.equals(expected, actual)) {
            throw new AssertionError("Expected " + expected + " but was " + actual);
        }
    }

    private static <T extends RuntimeException> T expectThrows(
            Class<T> expectedType, Runnable action) {
        try {
            action.run();
        } catch (RuntimeException exception) {
            if (expectedType.isInstance(exception)) {
                return expectedType.cast(exception);
            }
            throw new AssertionError("Expected " + expectedType.getSimpleName()
                    + " but caught " + exception.getClass().getSimpleName(), exception);
        }
        throw new AssertionError("Expected " + expectedType.getSimpleName()
                + " but no exception was thrown");
    }

    private record TestCase(String name, Runnable body) {
    }
}
