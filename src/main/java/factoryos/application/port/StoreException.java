package factoryos.application.port;

/** 存储不可用、数据损坏或写入失败；不能当作领域拒绝，也不能静默恢复为空工厂。 */
public final class StoreException extends RuntimeException {
    private static final long serialVersionUID = 1L;

    public StoreException(String message) {
        super(message);
    }

    public StoreException(String message, Throwable cause) {
        super(message, cause);
    }
}
