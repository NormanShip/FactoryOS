package factoryos.application;

import factoryos.domain.FactoryException;
import factoryos.application.port.StoreException;
import java.util.List;
import java.util.Objects;

/** 日志恢复的唯一权威：拒绝和查询都不能冒充已确认的变更事实。 */
public final class FactoryReplay {
    private FactoryReplay() {
    }

    public static Commands restore(List<String> commands) {
        Objects.requireNonNull(commands, "commands");
        Commands restored = new Commands();
        for (String command : commands) {
            if (command == null || command.isBlank() || command.length() > 512
                    || command.indexOf('\n') >= 0 || command.indexOf('\r') >= 0
                    || !java.nio.charset.StandardCharsets.UTF_8.newEncoder().canEncode(command)) {
                throw new StoreException("journal contains an invalid command line");
            }
            try {
                if (restored.executeWithOutcome(command).effect() != CommandOutcome.Effect.MUTATION) {
                    throw new StoreException("journal contains a query");
                }
            } catch (FactoryException invalidHistory) {
                throw new StoreException("journal violates business rules", invalidHistory);
            }
        }
        return restored;
    }
}
