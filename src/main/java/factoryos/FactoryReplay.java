package factoryos;

import factoryos.persistence.StoreException;
import java.util.List;
import java.util.Objects;

/** 日志恢复的唯一权威：拒绝和查询都不能冒充已确认的变更事实。 */
public final class FactoryReplay {
    private FactoryReplay() {
    }

    public static FactoryOS restore(List<String> commands) {
        Objects.requireNonNull(commands, "commands");
        FactoryOS restored = new FactoryOS();
        for (String command : commands) {
            if (command == null || command.isBlank() || command.length() > 512
                    || command.indexOf('\n') >= 0 || command.indexOf('\r') >= 0
                    || !java.nio.charset.StandardCharsets.UTF_8.newEncoder().canEncode(command)) {
                throw new StoreException("journal contains an invalid command line");
            }
            try {
                if (!restored.execute(command).startsWith("OK ")) {
                    throw new StoreException("journal contains a query");
                }
            } catch (FactoryException invalidHistory) {
                throw new StoreException("journal violates business rules", invalidHistory);
            }
        }
        return restored;
    }
}
