package factoryos.domain;

import java.util.Objects;

/** 采购单只能给绑定的原料入库，不能领料或改写其他物料。 */
public final class PurchaseReceipt {
    private final Inventory raw;
    private final WarehouseId warehouse;

    public PurchaseReceipt(Inventory raw) {
        this(WarehouseId.MAIN, raw);
    }

    public WarehouseId warehouse() {
        return warehouse;
    }

    PurchaseReceipt(WarehouseId warehouse, Inventory raw) {
        this.warehouse = Objects.requireNonNull(warehouse, "warehouse");
        this.raw = Objects.requireNonNull(raw, "raw");
        raw.material().requireKind(Material.Kind.RAW);
    }

    public String materialCode() {
        return raw.material().code();
    }

    public void receive(int pieces) {
        raw.receive(pieces);
    }
}
