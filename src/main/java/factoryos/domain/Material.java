package factoryos.domain;

/** 物料身份与种类；种类不同使生产的输入和输出库存不可能是同一对象。 */
public record Material(String code, Kind kind) {
    public enum Kind { RAW, PRODUCT }

    public Material {
        Identifiers.requireValid(code);
        if (kind == null) {
            throw new FactoryException(FactoryException.Code.INVALID_INPUT,
                    "material kind must be RAW or PRODUCT");
        }
    }

    public void requireKind(Kind expected) {
        if (kind != expected) {
            throw new FactoryException(FactoryException.Code.WRONG_KIND,
                    "material " + code + " must be " + expected);
        }
    }
}
