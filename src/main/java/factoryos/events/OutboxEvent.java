package factoryos.events;

import factoryos.domain.FactoryException;
import factoryos.domain.ProductionCompleted;

/** 真实journal序号作为稳定投递身份；payload是不可变的完工事实。 */
public record OutboxEvent(long eventId, ProductionCompleted production) {
    public OutboxEvent {
        if (eventId <= 0 || production == null) {
            throw new FactoryException(FactoryException.Code.INVALID_INPUT,
                    "outbox event requires a positive ID and production fact");
        }
    }
}
