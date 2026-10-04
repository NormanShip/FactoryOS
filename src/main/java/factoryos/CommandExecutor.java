package factoryos;

/** 两个真实执行边界：单写者命令日志，与每请求事务及持久幂等。 */
public interface CommandExecutor extends AutoCloseable {
    String execute(String command);

    /** 旧内存/文件/会话存储不能默默忽略调用者要求的持久幂等。 */
    default String execute(String requestKey, String command) {
        throw new FactoryException(FactoryException.Code.INVALID_INPUT,
                "idempotency keys require reliable-mysql");
    }

    @Override
    void close();
}
