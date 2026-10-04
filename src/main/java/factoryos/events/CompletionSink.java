package factoryos.events;

/** 本地与真实网络收件的共同边界；只返回已经明确确认的收件结果。 */
@FunctionalInterface
public interface CompletionSink {
    ReceiptResult accept(OutboxEvent event);
}
