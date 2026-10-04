package factoryos.example;

import java.util.Objects;

/**
 * 一种物料的可用库存，数量单位为件。
 *
 * <p>本例只保证单线程、单对象操作中的数量规则；不提供持久化、收货去重或跨对象事务。
 */
public final class Inventory {
    private final String materialCode;
    private int availablePieces;

    public Inventory(String materialCode, int initialPieces) {
        Objects.requireNonNull(materialCode, "materialCode must not be null");
        if (materialCode.isBlank()) {
            throw new IllegalArgumentException("materialCode must not be blank");
        }
        if (initialPieces < 0) {
            throw new IllegalArgumentException("initialPieces must not be negative");
        }
        this.materialCode = materialCode;
        this.availablePieces = initialPieces;
    }

    // region inventory-receive
    /** 增加库存；数量非法或整数溢出时，原库存保持不变。 */
    public void receive(int receivedPieces) {
        requirePositive(receivedPieces, "receivedPieces");
        int afterReceipt = Math.addExact(availablePieces, receivedPieces);
        availablePieces = afterReceipt;
    }
    // endregion inventory-receive

    // region inventory-issue
    /** 领取库存；数量非法或库存不足时，原库存保持不变。 */
    public void issue(int requestedPieces) {
        requirePositive(requestedPieces, "requestedPieces");
        if (requestedPieces > availablePieces) {
            throw new InsufficientStockException(
                    materialCode, availablePieces, requestedPieces);
        }
        availablePieces -= requestedPieces;
    }
    // endregion inventory-issue

    public String materialCode() {
        return materialCode;
    }

    public int availablePieces() {
        return availablePieces;
    }

    private static void requirePositive(int pieces, String parameterName) {
        if (pieces <= 0) {
            throw new IllegalArgumentException(parameterName + " must be positive");
        }
    }
}
