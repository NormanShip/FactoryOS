package factoryos.domain;

/** 一张即时过账的调拨单。调拨号在全厂范围内唯一。 */
public record StockTransfer(String id, String code, WarehouseId from, WarehouseId to, int pieces) {
    public StockTransfer {
        Identifiers.requireValid(id);
        Identifiers.requireValid(code);
        if (from == null || to == null || from.equals(to)) {
            throw new FactoryException(FactoryException.Code.INVALID_INPUT, "transfer requires two distinct warehouses");
        }
        Pieces.requirePositive(pieces);
    }
}
