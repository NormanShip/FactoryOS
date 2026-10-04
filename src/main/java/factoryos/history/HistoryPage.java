package factoryos.history;

import factoryos.domain.FactoryException;
import java.util.List;

/** nextAfter为最后返回序号；null明确表示本次读取没有再一条匹配事实。 */
public record HistoryPage(List<HistoryEntry> entries, String nextAfter) {
    public HistoryPage {
        if (entries == null || entries.size() > 100 || entries.stream().anyMatch(entry -> entry == null)) {
            throw invalid();
        }
        entries = List.copyOf(entries);
        long previous = 0;
        for (HistoryEntry entry : entries) {
            long current = Long.parseLong(entry.sequence());
            if (current <= previous) {
                throw invalid();
            }
            previous = current;
        }
        if (nextAfter != null && (entries.isEmpty() || !nextAfter.equals(entries.getLast().sequence()))) {
            throw invalid();
        }
    }

    private static FactoryException invalid() {
        return new FactoryException(FactoryException.Code.INVALID_INPUT,
                "history page must contain at most 100 increasing entries and an exact next cursor");
    }
}
