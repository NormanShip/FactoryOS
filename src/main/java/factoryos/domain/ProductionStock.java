package factoryos.domain;

import java.util.Objects;

/** 生产可用的库存动作。物料种类保证原料与成品是两个不同的余额。 */
public final class ProductionStock {
    private final Inventory product;
    private final Inventory raw;
    private final WarehouseId warehouse;

    public ProductionStock(Inventory product, Inventory raw) {
        this(WarehouseId.MAIN, product, raw);
    }

    public WarehouseId warehouse() {
        return warehouse;
    }

    ProductionStock(WarehouseId warehouse, Inventory product, Inventory raw) {
        this.warehouse = Objects.requireNonNull(warehouse, "warehouse");
        this.product = Objects.requireNonNull(product, "product");
        this.raw = Objects.requireNonNull(raw, "raw");
        product.material().requireKind(Material.Kind.PRODUCT);
        raw.material().requireKind(Material.Kind.RAW);
    }

    public String productCode() {
        return product.material().code();
    }

    public String rawCode() {
        return raw.material().code();
    }

    /** 简化完工。单写者下先检查两份余额，再一起写回。原料不足优先于成品溢出。 */
    public void convert(int rawPieces, int productPieces) {
        raw.requireCanIssue(rawPieces);
        product.requireCanReceive(productPieces);
        raw.issue(rawPieces);
        product.receive(productPieces);
    }

    void reserveRaw(String taskId, int pieces) {
        raw.reserve(taskId, pieces);
    }

    void releaseRaw(String taskId) {
        raw.release(taskId);
    }

    void issueReservedRaw(String taskId) {
        raw.issueReserved(taskId);
    }

    public void issueRaw(int pieces) {
        raw.issue(pieces);
    }

    public void receiveProduct(int pieces) {
        product.receive(pieces);
    }
}
