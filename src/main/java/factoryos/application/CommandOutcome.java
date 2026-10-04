package factoryos.application;

import factoryos.domain.FactoryException;
import factoryos.domain.ProductionCompleted;
import java.util.Optional;

/** 当前命令的类型明确结果；重放时丢弃它，不积累待发布的旧事件。 */
public record CommandOutcome(String result, Optional<ProductionCompleted> productionCompleted) {
    public CommandOutcome {
        if (result == null || result.isBlank() || productionCompleted == null) {
            throw new FactoryException(FactoryException.Code.INVALID_INPUT,
                    "command outcome requires a result and explicit optional completion");
        }
    }

    public static CommandOutcome withoutEvent(String result) {
        return new CommandOutcome(result, Optional.empty());
    }

    public static CommandOutcome withCompletion(String result, ProductionCompleted completed) {
        if (completed == null) {
            throw new FactoryException(FactoryException.Code.INVALID_INPUT,
                    "completed production fact must not be null");
        }
        return new CommandOutcome(result, Optional.of(completed));
    }
}
