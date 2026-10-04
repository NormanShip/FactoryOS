package factoryos.domain;

/** 整数件数的正数与表示范围规则；不处理单位换算。 */
public final class Pieces {
    private Pieces() {
    }

    public static int requirePositive(int pieces) {
        if (pieces <= 0) {
            throw new FactoryException(FactoryException.Code.INVALID_INPUT,
                    "pieces must be an integer in 1..2147483647");
        }
        return pieces;
    }

    static int add(int available, int received) {
        try {
            return Math.addExact(available, received);
        } catch (ArithmeticException overflow) {
            throw new FactoryException(FactoryException.Code.QUANTITY_OVERFLOW,
                    "stock exceeds 2147483647 pieces");
        }
    }

    static int multiply(int pieces, int perProduct) {
        try {
            return Math.multiplyExact(pieces, perProduct);
        } catch (ArithmeticException overflow) {
            throw new FactoryException(FactoryException.Code.QUANTITY_OVERFLOW,
                    "raw requirement exceeds 2147483647 pieces");
        }
    }
}
