package factoryos.application;

import factoryos.domain.FactoryException;
import factoryos.domain.ProductionCompleted;
import java.util.Optional;

/** 是否记账、是否产生完工事实和展示给调用者的文本是三个不同的问题。 */
public record CommandOutcome(String result, Optional<ProductionCompleted> productionCompleted, Effect effect) {
    public enum Effect { QUERY, MUTATION }

    public CommandOutcome {
        if (result == null || result.isBlank() || productionCompleted == null || effect == null
                || (effect == Effect.QUERY && productionCompleted.isPresent())) {
            throw new FactoryException(FactoryException.Code.INVALID_INPUT,
                    "command outcome requires a result, an effect and a compatible optional completion");
        }
    }

    public static CommandOutcome query(String result) {
        return new CommandOutcome(result, Optional.empty(), Effect.QUERY);
    }

    public static CommandOutcome mutation(String result) {
        return new CommandOutcome(result, Optional.empty(), Effect.MUTATION);
    }

    public static CommandOutcome withCompletion(String result, ProductionCompleted completed) {
        if (completed == null) {
            throw new FactoryException(FactoryException.Code.INVALID_INPUT,
                    "completed production fact must not be null");
        }
        return new CommandOutcome(result, Optional.of(completed), Effect.MUTATION);
    }

    /** 兼容 E09 公开的两参数构造器。旧调用没有显式语义，只能按旧协议转换。 */
    public CommandOutcome(String result, Optional<ProductionCompleted> completed) {
        this(result, completed, (completed != null && completed.isPresent())
                || (result != null && result.startsWith("OK ")) ? Effect.MUTATION : Effect.QUERY);
    }

    /** 兼容 E09 的旧调用。当前命令入口直接使用 query 或 mutation。 */
    public static CommandOutcome withoutEvent(String result) {
        return new CommandOutcome(result, Optional.empty());
    }
}
