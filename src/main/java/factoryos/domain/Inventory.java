package factoryos.domain;

import java.util.Objects;

/** 一种物料的进程内余额。只保证单线程局部规则，不提供数据库或并发事务。 */
public final class Inventory {
    private final Material material;
    private int onHand;
    private int safety;

    public Inventory(Material material, int initialPieces) {
        this.material = Objects.requireNonNull(material, "material");
        if (initialPieces < 0) {
            throw new FactoryException(FactoryException.Code.INVALID_INPUT,
                    "initial pieces must not be negative");
        }
        onHand = initialPieces;
    }

    /** 验证收入可行，不修改余额；用于多对象动作在写回前完成所有可预期检查。 */
    public void requireCanReceive(int receivedPieces) {
        Pieces.requirePositive(receivedPieces);
        Pieces.add(onHand, receivedPieces);
    }

    // region inventory-issue
    /** 验证领料可行，不修改余额。 */
    public void requireCanIssue(int requestedPieces) {
        Pieces.requirePositive(requestedPieces);
        int availablePieces = position().free();
        if (requestedPieces > availablePieces) {
            throw new FactoryException(FactoryException.Code.INSUFFICIENT_STOCK,
                    "material=" + material.code() + ", available=" + availablePieces
                            + ", requested=" + requestedPieces);
        }
    }

    /** 领取正整数件数；拒绝时余额不变。 */
    public void issue(int requestedPieces) {
        requireCanIssue(requestedPieces);
        onHand -= requestedPieces;
    }
    // endregion inventory-issue

    /** 收入正整数件数；溢出或数量非法时余额不变。 */
    public void receive(int receivedPieces) {
        requireCanReceive(receivedPieces);
        onHand = Pieces.add(onHand, receivedPieces);
    }

    public Material material() {
        return material;
    }

    void setSafety(int pieces) {
        material.requireKind(Material.Kind.RAW);
        if (pieces < 0) {
            throw new FactoryException(FactoryException.Code.INVALID_INPUT, "safety must not be negative");
        }
        safety = pieces;
    }

    StockPosition position() {
        return new StockPosition(onHand, safety, 0);
    }

    /** 保留旧 API 的实物口径。可供新任务分配的数量见 position().free()。 */
    public int availablePieces() {
        return onHand;
    }
}
