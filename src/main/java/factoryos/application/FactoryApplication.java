package factoryos.application;

import factoryos.application.port.CommandStore;
import factoryos.application.port.StoreException;

/** 持久化协调只接收成功命令；领域规则仍由普通工厂对象决定。 */
public final class FactoryApplication implements WorkshopService {
    private final CommandStore store;

    public FactoryApplication(CommandStore store) {
        this.store = java.util.Objects.requireNonNull(store, "store");
        try {
            FactoryReplay.restore(store.load());
        } catch (RuntimeException failure) {
            try {
                store.close();
            } catch (RuntimeException closeFailure) {
                failure.addSuppressed(closeFailure);
            }
            throw failure;
        }
    }

    @Override
    public synchronized WorkshopSnapshot snapshot() {
        return FactoryReplay.restore(store.load()).snapshot();
    }

    // region durable-command
    /** E03是单写者边界；先验证候选状态，落盘成功后才发布它。 */
    @Override
    public synchronized String execute(String command) {
        Commands candidate = FactoryReplay.restore(store.load());
        CommandOutcome outcome = candidate.executeWithOutcome(command);
        if (outcome.effect() == CommandOutcome.Effect.MUTATION) {
            store.append(command.strip());
        }
        return outcome.result();
    }
    // endregion durable-command

    @Override
    public void close() {
        store.close();
    }
}
