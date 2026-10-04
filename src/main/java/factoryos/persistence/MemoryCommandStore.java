package factoryos.persistence;

import factoryos.application.port.CommandStore;
import factoryos.application.port.StoreException;
import java.util.ArrayList;
import java.util.List;

/** 进程内实现用于验证同一存储契约；退出后不保留事实。 */
public final class MemoryCommandStore implements CommandStore {
    private final List<String> commands = new ArrayList<>();
    private boolean closed;

    @Override
    public List<String> load() {
        requireOpen();
        return List.copyOf(commands);
    }

    @Override
    public void append(String command) {
        requireOpen();
        if (command == null || command.isBlank() || command.length() > 512
                || command.contains("\n") || command.contains("\r")) {
            throw new StoreException("invalid journal command");
        }
        commands.add(command);
    }

    @Override
    public void close() {
        closed = true;
    }

    private void requireOpen() {
        if (closed) {
            throw new StoreException("command store is closed");
        }
    }
}
