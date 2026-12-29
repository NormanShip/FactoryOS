package factoryos.domain;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

/** 一种物料的进程内余额。只保证单线程局部规则，不提供数据库或并发事务。 */
public final class Inventory {
    private final Material material;
    private int onHand;
    private int safety;
    private final Map<String, Integer> reservations = new HashMap<>();
    private int reserved;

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

    /** 每份预留只属于一个任务。余额检查同时保证累计预留不会超过实物或整数上限。 */
    void reserve(String taskId, int pieces) {
        if (reservations.containsKey(taskId)) {
            throw new FactoryException(FactoryException.Code.STATE_CONFLICT, "already reserved: " + taskId);
        }
        requireCanIssue(pieces);
        reservations.put(taskId, pieces);
        reserved += pieces;
    }

    /** 释放不改变实物。领料时只能核销该任务原先承诺的件数。 */
    int release(String taskId) {
        Integer pieces = reservations.remove(taskId);
        if (pieces == null) {
            throw new FactoryException(FactoryException.Code.STATE_CONFLICT, "no reservation: " + taskId);
        }
        reserved -= pieces;
        return pieces;
    }

    void issueReserved(String taskId) {
        // 下限调高只影响新分配，不再用当前可分配量检查已确认的预留。
        onHand -= release(taskId);
    }

    void setSafety(int pieces) {
        material.requireKind(Material.Kind.RAW);
        if (pieces < 0) {
            throw new FactoryException(FactoryException.Code.INVALID_INPUT, "safety must not be negative");
        }
        safety = pieces;
    }

    StockPosition position() {
        return new StockPosition(onHand, safety, reserved);
    }

    /** 保留旧 API 的实物口径。可供新任务分配的数量见 position().free()。 */
    public int availablePieces() {
        return onHand;
    }
}
