package factoryos.application.port;

import factoryos.history.HistoryPage;
import factoryos.history.HistoryQuery;

/** HTTP确实需要的有界历史读取；调用方不依赖SQL实现或自行回放日志。 */
@FunctionalInterface
public interface HistoryReader {
    HistoryPage page(HistoryQuery query);
}
