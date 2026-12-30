package factoryos.domain;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 全厂共享物料目录。每个仓库按需建立独立余额，单据只拿到本流程所需的操作。 */
final class Stockroom {
    private final Map<String, Material> materials = new LinkedHashMap<>();
    private final Map<WarehouseId, Map<String, Inventory>> warehouses = new LinkedHashMap<>();
    private final Map<String, StockTransfer> transfers = new LinkedHashMap<>();

    Stockroom() {
        addWarehouse(WarehouseId.MAIN);
    }

    List<WarehouseId> warehouses() {
        return List.copyOf(warehouses.keySet());
    }

    List<Material> materials() {
        return List.copyOf(materials.values());
    }

    List<StockTransfer> transfers() {
        return List.copyOf(transfers.values());
    }

    Map<String, StockPosition> positions(WarehouseId warehouse) {
        var result = new LinkedHashMap<String, StockPosition>();
        balances(warehouse).forEach((code, balance) -> result.put(code, balance.position()));
        return Collections.unmodifiableMap(result);
    }

    void addWarehouse(WarehouseId warehouse) {
        if (warehouse == null) {
            throw new FactoryException(FactoryException.Code.INVALID_INPUT, "warehouse required");
        }
        if (warehouses.putIfAbsent(warehouse, new LinkedHashMap<>()) != null) {
            throw duplicate(warehouse.value());
        }
    }

    void addMaterial(String code, Material.Kind kind) {
        if (materials.putIfAbsent(code, new Material(code, kind)) != null) {
            throw duplicate(code);
        }
    }

    void setSafety(WarehouseId warehouse, String code, int pieces) {
        inventory(warehouse, code).setSafety(pieces);
    }

    StockPosition position(WarehouseId warehouse, String code) {
        requireMaterial(code);
        Inventory balance = balances(warehouse).get(code);
        return balance == null ? new StockPosition(0, 0, 0) : balance.position();
    }

    long totalOnHand(String code) {
        requireMaterial(code);
        long total = 0;
        for (var balances : warehouses.values()) {
            Inventory inventory = balances.get(code);
            if (inventory != null) {
                total += inventory.position().onHand();
            }
        }
        return total;
    }

    PurchaseReceipt forPurchase(WarehouseId warehouse, String code) {
        return new PurchaseReceipt(warehouse, inventory(warehouse, code));
    }

    ProductionStock forProduction(WarehouseId warehouse, String productCode, String rawCode) {
        return new ProductionStock(warehouse, inventory(warehouse, productCode), inventory(warehouse, rawCode));
    }

    /** 同一个写入者内先检查两端，再移动实物。预留和安全库存留在各自的仓库。 */
    void post(StockTransfer transfer) {
        if (transfers.containsKey(transfer.id())) {
            throw duplicate(transfer.id());
        }
        Inventory source = inventory(transfer.from(), transfer.code());
        Inventory destination = inventory(transfer.to(), transfer.code());
        source.requireCanIssue(transfer.pieces());
        destination.requireCanReceive(transfer.pieces());
        source.issue(transfer.pieces());
        destination.receive(transfer.pieces());
        transfers.put(transfer.id(), transfer);
    }

    StockTransfer transfer(String id) {
        StockTransfer transfer = transfers.get(Identifiers.requireValid(id));
        if (transfer == null) {
            throw new FactoryException(FactoryException.Code.NOT_FOUND, "transfer not found: " + id);
        }
        return transfer;
    }

    private Map<String, Inventory> balances(WarehouseId warehouse) {
        if (warehouse == null) {
            throw new FactoryException(FactoryException.Code.INVALID_INPUT, "warehouse required");
        }
        var balances = warehouses.get(warehouse);
        if (balances == null) {
            throw new FactoryException(FactoryException.Code.NOT_FOUND, "warehouse not found: " + warehouse.value());
        }
        return balances;
    }

    private Inventory inventory(WarehouseId warehouse, String code) {
        Material material = requireMaterial(code);
        return balances(warehouse).computeIfAbsent(code, ignored -> new Inventory(material, 0));
    }

    private Material requireMaterial(String code) {
        Material material = materials.get(Identifiers.requireValid(code));
        if (material == null) {
            throw new FactoryException(FactoryException.Code.NOT_FOUND, "material not found: " + code);
        }
        return material;
    }

    private static FactoryException duplicate(String id) {
        return new FactoryException(FactoryException.Code.DUPLICATE_ID, "duplicate id: " + id);
    }
}
