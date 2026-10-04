package factoryos;

import java.util.Objects;

/** 一种原料生产一种成品；任务协调两份库存，但数量规则仍由库存负责。 */
public final class ProductionTask {
    public enum Status { OPEN, COMPLETED }

    private final String id;
    private final Inventory product;
    private final Inventory raw;
    private final int productPieces;
    private final int rawPerProduct;
    private final int requiredRaw;
    private Status status = Status.OPEN;

    public ProductionTask(
            String id, Inventory product, Inventory raw, int productPieces, int rawPerProduct) {
        this.id = Identifiers.requireValid(id);
        this.product = Objects.requireNonNull(product, "product");
        this.raw = Objects.requireNonNull(raw, "raw");
        product.material().requireKind(Material.Kind.PRODUCT);
        raw.material().requireKind(Material.Kind.RAW);
        this.productPieces = Pieces.requirePositive(productPieces);
        this.rawPerProduct = Pieces.requirePositive(rawPerProduct);
        requiredRaw = Pieces.multiply(productPieces, rawPerProduct);
    }

    // region production-complete
    /** 完工一次；可预期拒绝不改变两份库存与任务状态。仅限单线程内存使用。 */
    public void complete() {
        if (status != Status.OPEN) {
            throw new FactoryException(FactoryException.Code.STATE_CONFLICT,
                    "production already completed: " + id);
        }
        raw.requireCanIssue(requiredRaw);
        product.requireCanReceive(productPieces);
        // 单线程中检查与写回之间没有其他业务动作；不是并发锁或崩溃事务。
        raw.issue(requiredRaw);
        product.receive(productPieces);
        status = Status.COMPLETED;
    }
    // endregion production-complete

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
}
