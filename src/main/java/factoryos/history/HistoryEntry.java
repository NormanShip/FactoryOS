package factoryos.history;

import factoryos.domain.FactoryException;

/** 序号以十进制字符串输出，避免浏览器把BIGINT转换成不精确的浮点数。 */
public record HistoryEntry(String sequence, CommandKind kind, String command) {
    public HistoryEntry {
        if (sequence == null || !sequence.matches("[1-9][0-9]{0,18}") || kind == null) {
            throw invalid();
        }
        try {
            Long.parseLong(sequence);
        } catch (NumberFormatException invalidSequence) {
            throw invalid();
        }
        if (CommandKind.fromCommand(command) != kind) {
            throw invalid();
        }
    }

    private static FactoryException invalid() {
        return new FactoryException(FactoryException.Code.INVALID_INPUT,
                "history entry requires a positive BIGINT sequence and matching command kind");
    }
}
