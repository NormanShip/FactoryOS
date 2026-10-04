package factoryos;

import factoryos.persistence.CommandStore;
import factoryos.persistence.StoreException;
import java.util.List;

/** 持久化协调只接收成功命令；领域规则仍由普通工厂对象决定。 */
public final class FactoryApplication implements AutoCloseable {
    private final CommandStore store;

    public FactoryApplication(CommandStore store) {
        this.store = java.util.Objects.requireNonNull(store, "store");
        try {
            restore(store.load());
        } catch (RuntimeException failure) {
            try {
                store.close();
            } catch (RuntimeException closeFailure) {
                failure.addSuppressed(closeFailure);
            }
            throw failure;
        }
    }

    // region durable-command
    /** E03是单写者边界；先验证候选状态，落盘成功后才发布它。 */
    public synchronized String execute(String command) {
        FactoryOS candidate = restore(store.load());
        String result = candidate.execute(command);
        if (result.startsWith("OK ")) {
            store.append(command.strip());
        }
        return result;
    }
    // endregion durable-command

    private static FactoryOS restore(List<String> commands) {
        FactoryOS restored = new FactoryOS();
        for (String command : commands) {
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

    @Override
    public void close() {
        store.close();
    }
}
