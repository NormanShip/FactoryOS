package factoryos.domain;

/** 所有命令和对象构造使用同一个标识符范围。 */
public final class Identifiers {
    private Identifiers() {
    }

    public static String requireValid(String value) {
        if (value == null || !value.matches("[A-Z][A-Z0-9-]{0,39}")) {
            throw new FactoryException(FactoryException.Code.INVALID_INPUT,
                    "identifier must match [A-Z][A-Z0-9-]{0,39}");
        }
        return value;
    }
}
