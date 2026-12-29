package factoryos.domain;

import java.util.Objects;

/** 固定物料和件数的采购单；简化收货与受控审批的规则都由单据自身守住。 */
public final class PurchaseOrder {
    public enum Status { OPEN, DRAFT, APPROVED, RECEIVED, CANCELLED }

    private final String id;
    private final PurchaseReceipt receipt;
    private final int pieces;
    private Status status;

    /** 保留已发布的简化流程：OPEN可直接收货。 */
    public PurchaseOrder(String id, PurchaseReceipt receipt, int pieces) {
        this(id, receipt, pieces, Status.OPEN);
    }

    /** 显式选择审批流程；创建DRAFT，不增加库存，也不代表已经批准。 */
    public static PurchaseOrder controlled(String id, PurchaseReceipt receipt, int pieces) {
        return new PurchaseOrder(id, receipt, pieces, Status.DRAFT);
    }

    private PurchaseOrder(String id, PurchaseReceipt receipt, int pieces, Status initialStatus) {
        this.id = Identifiers.requireValid(id);
        this.receipt = Objects.requireNonNull(receipt, "receipt");
        this.pieces = Pieces.requirePositive(pieces);
        status = initialStatus;
    }

    /** 只批准受控草稿；其他状态拒绝，库存不变。审批身份权限尚未在本课建模。 */
    public void approve() {
        if (status != Status.DRAFT) {
            throw stateConflict("approve");
        }
        status = Status.APPROVED;
    }

    /** 收货一次；受控单必须先批准，状态错误或库存溢出时事实都不变。 */
    public void receive() {
        if (status != Status.OPEN && status != Status.APPROVED) {
            throw stateConflict("receive");
        }
        receipt.receive(pieces);
        status = Status.RECEIVED;
    }

    /** 受控单尚未收货才能取消；取消不会收入库存，收货后的退货本课未支持。 */
    public void cancel() {
        if (status != Status.DRAFT && status != Status.APPROVED) {
            throw stateConflict("cancel");
        }
        status = Status.CANCELLED;
    }

    public WarehouseId warehouse() {
        return receipt.warehouse();
    }

    public String id() {
        return id;
    }

    public String materialCode() {
        return receipt.materialCode();
    }

    public int pieces() {
        return pieces;
    }

    public Status status() {
        return status;
    }

    private FactoryException stateConflict(String action) {
        return new FactoryException(FactoryException.Code.STATE_CONFLICT,
                "cannot " + action + " purchase " + id + " from " + status);
    }
}
