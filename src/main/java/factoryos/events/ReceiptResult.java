package factoryos.events;

/** 新收件与同事实重投可区分；两者都允许确认Outbox。 */
public enum ReceiptResult {
    RECORDED, ALREADY_RECORDED
}
