package factoryos.domain;

/** 一次已经成功的生产完工事实；不含SQL、框架或投递状态。 */
public record ProductionCompleted(String productionId, String productCode, int productPieces) {
    public ProductionCompleted {
        productionId = Identifiers.requireValid(productionId);
        productCode = Identifiers.requireValid(productCode);
        productPieces = Pieces.requirePositive(productPieces);
    }
}
