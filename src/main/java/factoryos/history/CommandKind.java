package factoryos.history;

import factoryos.domain.FactoryException;

/** 已成功变更的筛选元数据；分类不重新决定业务，也不改写原命令。 */
public enum CommandKind {
    MATERIAL_ADD, STOCK_SAFETY, WAREHOUSE_ADD, TRANSFER_POST,
    PURCHASE_CREATE, PURCHASE_APPROVE, PURCHASE_CANCEL, PURCHASE_RECEIVE,
    PRODUCTION_CREATE, PRODUCTION_APPROVE, PRODUCTION_ISSUE, PRODUCTION_REWORK,
    PRODUCTION_CANCEL, PRODUCTION_QUALITY, PRODUCTION_COMPLETE,
    PRODUCTION_RESERVE, PRODUCTION_RELEASE;

    /** 与命令入口一致地识别前两个词；只用于已被入口接受的单行事实。 */
    public static CommandKind fromCommand(String command) {
        if (command == null || command.isBlank() || command.length() > 512
                || command.indexOf('\n') >= 0 || command.indexOf('\r') >= 0) {
            throw invalid("history command must be one nonblank line of at most 512 characters");
        }
        String[] words = command.strip().split("\\s+", 3);
        if (words.length < 2) {
            throw invalid("history requires a known mutation command");
        }
        return switch (words[0] + " " + words[1]) {
            case "material add" -> MATERIAL_ADD;
            case "stock safety" -> STOCK_SAFETY;
            case "warehouse add" -> WAREHOUSE_ADD;
            case "transfer post" -> TRANSFER_POST;
            case "purchase create" -> PURCHASE_CREATE;
            case "purchase approve" -> PURCHASE_APPROVE;
            case "purchase cancel" -> PURCHASE_CANCEL;
            case "purchase receive" -> PURCHASE_RECEIVE;
            case "production create" -> PRODUCTION_CREATE;
            case "production approve" -> PRODUCTION_APPROVE;
            case "production reserve" -> PRODUCTION_RESERVE;
            case "production release" -> PRODUCTION_RELEASE;
            case "production issue" -> PRODUCTION_ISSUE;
            case "production rework" -> PRODUCTION_REWORK;
            case "production cancel" -> PRODUCTION_CANCEL;
            case "production quality" -> PRODUCTION_QUALITY;
            case "production complete" -> PRODUCTION_COMPLETE;
            default -> throw invalid("history requires a known mutation command");
        };
    }

    private static FactoryException invalid(String message) {
        return new FactoryException(FactoryException.Code.INVALID_INPUT, message);
    }
}
