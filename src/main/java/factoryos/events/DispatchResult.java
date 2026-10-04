package factoryos.events;

import factoryos.domain.FactoryException;

/** 正常完成的一批投递；部分失败会抛异常，已确认前项仍保留。 */
public record DispatchResult(int loaded, int recorded, int duplicates, int acknowledged) {
    public DispatchResult {
        if (loaded < 0 || recorded < 0 || duplicates < 0 || acknowledged < 0
                || (long) recorded + duplicates != loaded || acknowledged != loaded) {
            throw new FactoryException(FactoryException.Code.INVALID_INPUT,
                    "dispatch counts must describe a confirmed batch");
        }
    }
}
