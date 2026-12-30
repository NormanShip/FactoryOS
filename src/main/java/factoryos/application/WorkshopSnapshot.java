package factoryos.application;

import factoryos.domain.Factory;
import factoryos.domain.Material;
import factoryos.domain.WarehouseId;
import java.util.List;

/** 一次重放的只读结果。只传递值，不能让 HTTP 序列化器触碰持有库存写权限的单据。 */
public record WorkshopSnapshot(List<String> warehouses, List<Material> materials,
        List<Balance> positions, List<Purchase> purchases, List<Production> productions, List<Transfer> transfers) {
    public record Balance(String warehouse, String code, int onHand, int safety, int reserved, int free) {}
    public record Purchase(String id, String warehouse, String code, int pieces, String status) {}
    public record Production(String id, String warehouse, String product, String raw,
            int pieces, int perProduct, String status) {}
    public record Transfer(String id, String code, String from, String to, int pieces) {}

    static WorkshopSnapshot from(Factory factory) {
        var warehouses = factory.warehouses();
        // 只传递已建立的余额。两份目录内未出现的组合初始为零。
        var balances = warehouses.stream().flatMap(w -> factory.positions(w).entrySet().stream().map(entry -> {
            var s = entry.getValue();
            return new Balance(w.value(), entry.getKey(), s.onHand(), s.safety(), s.reserved(), s.free());
        })).toList();
        var purchases = factory.purchaseIds().stream().map(id -> {
            var p = factory.purchase(id);
            return new Purchase(id, p.warehouse().value(), p.materialCode(), p.pieces(), p.status().name());
        }).toList();
        var productions = factory.productionIds().stream().map(id -> {
            var p = factory.production(id);
            return new Production(id, p.warehouse().value(), p.productCode(), p.rawCode(),
                    p.productPieces(), p.rawPerProduct(), p.status().name());
        }).toList();
        var transfers = factory.transfers().stream().map(t ->
                new Transfer(t.id(), t.code(), t.from().value(), t.to().value(), t.pieces())).toList();
        return new WorkshopSnapshot(warehouses.stream().map(WarehouseId::value).toList(), factory.materials(),
                balances, purchases, productions, transfers);
    }
}
