package factoryos;

import java.util.Objects;

/** 固定物料和件数的采购单，收货状态由采购单自身守住。 */
public final class PurchaseOrder {
    public enum Status { OPEN, RECEIVED }

    private final String id;
    private final Inventory target;
    private final int pieces;
    private Status status = Status.OPEN;

    public PurchaseOrder(String id, Inventory target, int pieces) {
        this.id = Identifiers.requireValid(id);
        this.target = Objects.requireNonNull(target, "target");
        target.material().requireKind(Material.Kind.RAW);
        this.pieces = Pieces.requirePositive(pieces);
    }

    /** 收货一次；已收货或库存溢出时库存和单据状态都不变。 */
    public void receive() {
        if (status != Status.OPEN) {
            throw new FactoryException(FactoryException.Code.STATE_CONFLICT,
                    "purchase already received: " + id);
        }
        target.receive(pieces);
        status = Status.RECEIVED;
    }

    public String id() {
        return id;
    }

    public String materialCode() {
        return target.material().code();
    }

    public int pieces() {
        return pieces;
    }

    public Status status() {
        return status;
    }
}
