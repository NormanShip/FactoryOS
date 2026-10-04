package factoryos.history;

import factoryos.domain.FactoryException;

/** after是排他的既有序号；一页1..100条，不能用无界limit浏览全部事实。 */
public record HistoryQuery(CommandKind kind, long after, int limit) {
    public HistoryQuery {
        if (kind == null || after < 0 || limit < 1 || limit > 100) {
            throw new FactoryException(FactoryException.Code.INVALID_INPUT,
                    "history requires kind, after in 0..9223372036854775807 and limit in 1..100");
        }
    }
}
