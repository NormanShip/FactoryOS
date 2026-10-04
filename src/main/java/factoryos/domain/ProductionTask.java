package factoryos.domain;

import java.util.Objects;

/** 一种原料生产一种成品；任务拥有流程规则，库存对象仍负责数量和容量。 */
public final class ProductionTask {
    public enum Status {
        OPEN, DRAFT, APPROVED, ISSUED, QUALITY_PASSED, QUALITY_FAILED, COMPLETED, CANCELLED
    }

    public enum QualityResult { PASS, FAIL }

    private final String id;
    private final Inventory product;
    private final Inventory raw;
    private final int productPieces;
    private final int rawPerProduct;
    private final int requiredRaw;
    private Status status;

    /** 保留已发布的简化流程：OPEN完工时一次扣料与入成品。 */
    public ProductionTask(
            String id, Inventory product, Inventory raw, int productPieces, int rawPerProduct) {
        this(id, product, raw, productPieces, rawPerProduct, Status.OPEN);
    }

    /** 显式选择审批、领料与质检；创建DRAFT，未领料且未增加成品。 */
    public static ProductionTask controlled(
            String id, Inventory product, Inventory raw, int productPieces, int rawPerProduct) {
        return new ProductionTask(id, product, raw, productPieces, rawPerProduct, Status.DRAFT);
    }

    private ProductionTask(String id, Inventory product, Inventory raw, int productPieces,
            int rawPerProduct, Status initialStatus) {
        this.id = Identifiers.requireValid(id);
        this.product = Objects.requireNonNull(product, "product");
        this.raw = Objects.requireNonNull(raw, "raw");
        product.material().requireKind(Material.Kind.PRODUCT);
        raw.material().requireKind(Material.Kind.RAW);
        this.productPieces = Pieces.requirePositive(productPieces);
        this.rawPerProduct = Pieces.requirePositive(rawPerProduct);
        requiredRaw = Pieces.multiply(productPieces, rawPerProduct);
        status = initialStatus;
    }

    /** 只批准受控草稿；批准不预留或扣除原料。 */
    public void approve() {
        requireStatus(Status.DRAFT, "approve");
        status = Status.APPROVED;
    }

    // region controlled-production
    /** 批准后领取一次全部原料；原料不足时保留APPROVED与所有库存。 */
    public void issue() {
        requireStatus(Status.APPROVED, "issue");
        raw.issue(requiredRaw);
        status = Status.ISSUED;
    }

    /** 只对已领料任务记录整批PASS或FAIL；不改变库存。 */
    public void recordQuality(QualityResult result) {
        if (result == null) {
            throw new FactoryException(FactoryException.Code.INVALID_INPUT,
                    "quality result must be PASS or FAIL");
        }
        requireStatus(Status.ISSUED, "record quality");
        status = result == QualityResult.PASS ? Status.QUALITY_PASSED : Status.QUALITY_FAILED;
    }

    /** 失败批次重新进入待质检状态；沿用已领原料，不重复扣料。 */
    public void rework() {
        requireStatus(Status.QUALITY_FAILED, "rework");
        status = Status.ISSUED;
    }
    // endregion controlled-production

    // region production-complete
    /** 完工一次；简化任务检查双库存，受控任务须通过质检且只入成品。 */
    public void complete() {
        if (status == Status.OPEN) {
            raw.requireCanIssue(requiredRaw);
            product.requireCanReceive(productPieces);
            // 简化流程仍是单线程先查后写；不是并发锁或数据库事务。
            raw.issue(requiredRaw);
            product.receive(productPieces);
        } else {
            requireStatus(Status.QUALITY_PASSED, "complete");
            // 领料是此前已经成功的动作；入库失败不伪装成退料。
            product.receive(productPieces);
        }
        status = Status.COMPLETED;
    }
    // endregion production-complete

    /** 受控任务尚未领料才能取消；领料后的退料和报废本课未支持。 */
    public void cancel() {
        if (status != Status.DRAFT && status != Status.APPROVED) {
            throw stateConflict("cancel");
        }
        status = Status.CANCELLED;
    }

    public String id() {
        return id;
    }

    public String productCode() {
        return product.material().code();
    }

    public String rawCode() {
        return raw.material().code();
    }

    public int productPieces() {
        return productPieces;
    }

    public int rawPerProduct() {
        return rawPerProduct;
    }

    public Status status() {
        return status;
    }

    private void requireStatus(Status required, String action) {
        if (status != required) {
            throw stateConflict(action);
        }
    }

    private FactoryException stateConflict(String action) {
        return new FactoryException(FactoryException.Code.STATE_CONFLICT,
                "cannot " + action + " production " + id + " from " + status);
    }
}
