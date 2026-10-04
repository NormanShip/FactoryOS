package factoryos.example;

/** 固定输入的可运行样例；运行结果与 expected-output.txt 一起构成阅读入口。 */
public final class InventoryDemo {
    private InventoryDemo() {
    }

    public static void main(String[] args) {
        Inventory inventory = new Inventory("WOOD-BOARD", 0);
        System.out.println("material=" + inventory.materialCode());

        inventory.receive(100);
        System.out.println("after receipt=" + inventory.availablePieces());

        inventory.issue(20);
        System.out.println("after issue=" + inventory.availablePieces());

        try {
            inventory.issue(81);
        } catch (InsufficientStockException exception) {
            System.out.println("rejected: available=" + exception.availablePieces()
                    + ", requested=" + exception.requestedPieces());
        }

        System.out.println("after rejected issue=" + inventory.availablePieces());
    }
}
