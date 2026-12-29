package factoryos.domain;

/** 一个时点的库存快照。安全库存可以高于现存量，已承诺数量不能超过实物。 */
public record StockPosition(int onHand, int safety, int reserved) {
    public StockPosition {
        if (onHand < 0 || safety < 0 || reserved < 0 || reserved > onHand) {
            throw new FactoryException(FactoryException.Code.INVALID_INPUT, "invalid stock position");
        }
    }

    /** 先扣预留再扣下限，即使两项之和超过整数上限也不会溢出。 */
    public int free() {
        return Math.max(0, onHand - reserved - safety);
    }
}
