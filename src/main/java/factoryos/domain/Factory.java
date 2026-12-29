package factoryos.domain;

import java.util.LinkedHashMap;
import java.util.Map;

/** 工厂管理单据目录，把每张单据连接到对应的库存操作。 */
public final class Factory {
    private final Stockroom stockroom = new Stockroom();
    private final Map<String, PurchaseOrder> purchases = new LinkedHashMap<>();
    private final Map<String, ProductionTask> productions = new LinkedHashMap<>();

    public void addMaterial(String code, Material.Kind kind) {
        stockroom.addMaterial(code, kind);
    }

    public void createPurchase(String id, String code, int pieces) {
        Identifiers.requireValid(id);
        requireNewId(purchases, id);
        PurchaseOrder purchase = new PurchaseOrder(id, stockroom.forPurchase(code), pieces);
        purchases.put(id, purchase);
    }

    /** 连接受控采购草稿到已管理的原料库存；创建失败不注册单据。 */
    public void createControlledPurchase(String id, String code, int pieces) {
        Identifiers.requireValid(id);
        requireNewId(purchases, id);
        PurchaseOrder purchase = PurchaseOrder.controlled(id, stockroom.forPurchase(code), pieces);
        purchases.put(id, purchase);
    }

    public void createProduction(
            String id, String productCode, String rawCode, int productPieces, int rawPerProduct) {
        Identifiers.requireValid(id);
        requireNewId(productions, id);
        ProductionTask production = new ProductionTask(
                id, stockroom.forProduction(productCode, rawCode), productPieces, rawPerProduct);
        productions.put(id, production);
    }

    /** 连接受控生产草稿到两份库存；数量与引用先验证，最后注册。 */
    public void createControlledProduction(
            String id, String productCode, String rawCode, int productPieces, int rawPerProduct) {
        Identifiers.requireValid(id);
        requireNewId(productions, id);
        ProductionTask production = ProductionTask.controlled(
                id, stockroom.forProduction(productCode, rawCode), productPieces, rawPerProduct);
        productions.put(id, production);
    }

    public int stockPieces(String code) {
        return stockPosition(code).onHand();
    }

    public StockPosition stockPosition(String code) {
        return stockroom.position(code);
    }

    public void setSafety(String code, int pieces) {
        stockroom.setSafety(code, pieces);
    }

    public PurchaseOrder purchase(String id) {
        Identifiers.requireValid(id);
        PurchaseOrder purchase = purchases.get(id);
        if (purchase == null) {
            throw new FactoryException(FactoryException.Code.NOT_FOUND,
                    "purchase not found: " + id);
        }
        return purchase;
    }

    public ProductionTask production(String id) {
        Identifiers.requireValid(id);
        ProductionTask production = productions.get(id);
        if (production == null) {
            throw new FactoryException(FactoryException.Code.NOT_FOUND,
                    "production not found: " + id);
        }
        return production;
    }

    private static void requireNewId(Map<String, ?> entries, String id) {
        if (entries.containsKey(id)) {
            throw new FactoryException(FactoryException.Code.DUPLICATE_ID,
                    "duplicate id: " + id);
        }
    }
}
