package factoryos.protocol;

import factoryos.domain.FactoryException;
import factoryos.domain.WarehouseId;
import java.util.Arrays;

/** 执行与授权共用同一套建单语法。先分离可选仓库，再识别审批流程。 */
public record CommandLine(String[] words, WarehouseId warehouse) {
    public static void requireSingleLine(String command) {
        if (command == null || command.length() > 512 || command.isBlank()
                || command.indexOf('\n') >= 0 || command.indexOf('\r') >= 0) {
            throw invalid("command must be a single line of 1..512 characters");
        }
    }

    public static CommandLine parse(String command) {
        requireSingleLine(command);
        String[] words = command.strip().split("\\s+");
        int end = words.length;
        if (end >= 4 && words[end - 2].equals("at")) {
            boolean stock = words[0].equals("stock") && !words[1].equals("total");
            boolean creation = (words[0].equals("purchase") || words[0].equals("production"))
                    && words[1].equals("create");
            if (!stock && !creation) {
                throw invalid("warehouse suffix only allowed on local stock and document creation");
            }
            return new CommandLine(Arrays.copyOf(words, end - 2), new WarehouseId(words[end - 1]));
        }
        return new CommandLine(words, WarehouseId.MAIN);
    }

    /** 只在采购和生产建单时调用。简化流程保留给旧日志与本地教学。 */
    public boolean controlledCreation() {
        int count = switch (words[0]) {
            case "purchase" -> 5;
            case "production" -> 7;
            default -> throw invalid("expected purchase or production");
        };
        if (words.length == count) {
            return false;
        }
        if (words.length == count + 1 && words[count].equals("controlled")) {
            return true;
        }
        throw invalid("expected optional final token: controlled");
    }

    private static FactoryException invalid(String message) {
        return new FactoryException(FactoryException.Code.INVALID_INPUT, message);
    }
}
