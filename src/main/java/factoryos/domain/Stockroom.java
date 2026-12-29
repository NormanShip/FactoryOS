package factoryos.domain;

import java.util.HashMap;
import java.util.Map;

/** 每个工厂一份物料目录。单据绑定同一份实时余额，只拿到本流程所需的操作。 */
final class Stockroom {
    private final Map<String, Inventory> inventories = new HashMap<>();

    void addMaterial(String code, Material.Kind kind) {
        Material material = new Material(code, kind);
        if (inventories.putIfAbsent(code, new Inventory(material, 0)) != null) {
            throw new FactoryException(FactoryException.Code.DUPLICATE_ID, "duplicate id: " + code);
        }
    }

    void setSafety(String code, int pieces) {
        inventory(code).setSafety(pieces);
    }

    StockPosition position(String code) {
        return inventory(code).position();
    }

    PurchaseReceipt forPurchase(String code) {
        return new PurchaseReceipt(inventory(code));
    }

    ProductionStock forProduction(String productCode, String rawCode) {
        return new ProductionStock(inventory(productCode), inventory(rawCode));
    }

    private Inventory inventory(String code) {
        Identifiers.requireValid(code);
        Inventory inventory = inventories.get(code);
        if (inventory == null) {
            throw new FactoryException(FactoryException.Code.NOT_FOUND, "material not found: " + code);
        }
        return inventory;
    }
}
