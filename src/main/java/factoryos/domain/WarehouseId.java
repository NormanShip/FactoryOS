package factoryos.domain;

/** 旧命令和旧日志都指向同一个固定的主仓。 */
public record WarehouseId(String value) {
    public static final WarehouseId MAIN = new WarehouseId("MAIN");

    public WarehouseId {
        Identifiers.requireValid(value);
    }
}
