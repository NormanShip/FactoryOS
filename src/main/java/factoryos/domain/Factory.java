package factoryos.domain;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 工厂管理单据目录，把每张单据连接到对应的库存操作。 */
public final class Factory {
    private final Stockroom stockroom = new Stockroom();
    private final Map<String, PurchaseOrder> purchases = new LinkedHashMap<>();
    private final Map<String, ProductionTask> productions = new LinkedHashMap<>();

    public List<WarehouseId> warehouses() {
        return stockroom.warehouses();
    }

    public List<Material> materials() {
        return stockroom.materials();
    }

    public Map<String, StockPosition> positions(WarehouseId warehouse) {
        return stockroom.positions(warehouse);
    }

    public List<StockTransfer> transfers() {
        return stockroom.transfers();
    }

    public List<String> purchaseIds() {
        return List.copyOf(purchases.keySet());
    }

    public List<String> productionIds() {
        return List.copyOf(productions.keySet());
    }

    public void addWarehouse(WarehouseId warehouse) {
        stockroom.addWarehouse(warehouse);
    }

    public void postTransfer(StockTransfer transfer) {
        stockroom.post(transfer);
    }

    public StockTransfer transfer(String id) {
        return stockroom.transfer(id);
    }

    public long totalOnHand(String code) {
        return stockroom.totalOnHand(code);
    }

    public void addMaterial(String code, Material.Kind kind) {
        stockroom.addMaterial(code, kind);
    }

    public void createPurchase(String id, String code, int pieces) {
        createPurchase(WarehouseId.MAIN, id, code, pieces);
    }

    public void createPurchase(WarehouseId warehouse, String id, String code, int pieces) {
        Identifiers.requireValid(id);
        requireNewId(purchases, id);
        PurchaseOrder purchase = new PurchaseOrder(id, stockroom.forPurchase(warehouse, code), pieces);
        purchases.put(id, purchase);
    }

    /** 连接受控采购草稿到已管理的原料库存；创建失败不注册单据。 */
    public void createControlledPurchase(String id, String code, int pieces) {
        createControlledPurchase(WarehouseId.MAIN, id, code, pieces);
    }

    public void createControlledPurchase(WarehouseId warehouse, String id, String code, int pieces) {
        Identifiers.requireValid(id);
        requireNewId(purchases, id);
        PurchaseOrder purchase = PurchaseOrder.controlled(id, stockroom.forPurchase(warehouse, code), pieces);
        purchases.put(id, purchase);
    }

    public void createProduction(
            String id, String productCode, String rawCode, int productPieces, int rawPerProduct) {
        createProduction(WarehouseId.MAIN, id, productCode, rawCode, productPieces, rawPerProduct);
    }

    public void createProduction(WarehouseId warehouse,
            String id, String productCode, String rawCode, int productPieces, int rawPerProduct) {
        Identifiers.requireValid(id);
        requireNewId(productions, id);
        ProductionTask production = new ProductionTask(
                id, stockroom.forProduction(warehouse, productCode, rawCode), productPieces, rawPerProduct);
        productions.put(id, production);
    }

    /** 连接受控生产草稿到两份库存；数量与引用先验证，最后注册。 */
    public void createControlledProduction(
            String id, String productCode, String rawCode, int productPieces, int rawPerProduct) {
        createControlledProduction(WarehouseId.MAIN, id, productCode, rawCode, productPieces, rawPerProduct);
    }

    public void createControlledProduction(WarehouseId warehouse,
            String id, String productCode, String rawCode, int productPieces, int rawPerProduct) {
        Identifiers.requireValid(id);
        requireNewId(productions, id);
        ProductionTask production = ProductionTask.controlled(
                id, stockroom.forProduction(warehouse, productCode, rawCode), productPieces, rawPerProduct);
        productions.put(id, production);
    }

    public int stockPieces(String code) {
        return stockPosition(code).onHand();
    }

    public StockPosition stockPosition(String code) {
        return stockPosition(WarehouseId.MAIN, code);
    }

    public StockPosition stockPosition(WarehouseId warehouse, String code) {
        return stockroom.position(warehouse, code);
    }

    public void setSafety(String code, int pieces) {
        setSafety(WarehouseId.MAIN, code, pieces);
    }

    public void setSafety(WarehouseId warehouse, String code, int pieces) {
        stockroom.setSafety(warehouse, code, pieces);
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
