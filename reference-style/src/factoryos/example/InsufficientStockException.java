package factoryos.example;

/** 当前库存不足以满足领取数量，调用者可以读取失败时的业务事实。 */
public final class InsufficientStockException extends IllegalStateException {
    private static final long serialVersionUID = 1L;

    private final String materialCode;
    private final int availablePieces;
    private final int requestedPieces;

    public InsufficientStockException(
            String materialCode, int availablePieces, int requestedPieces) {
        super("Insufficient stock: material=" + materialCode
                + ", available=" + availablePieces + ", requested=" + requestedPieces);
        this.materialCode = materialCode;
        this.availablePieces = availablePieces;
        this.requestedPieces = requestedPieces;
    }

    public String materialCode() {
        return materialCode;
    }

    public int availablePieces() {
        return availablePieces;
    }

    public int requestedPieces() {
        return requestedPieces;
    }
}
