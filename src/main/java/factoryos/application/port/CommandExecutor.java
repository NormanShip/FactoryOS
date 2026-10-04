package factoryos.application.port;

import factoryos.domain.FactoryException;
import factoryos.governance.AccessException;
import factoryos.governance.Actor;

/** 两个真实执行边界：单写者命令日志，与每请求事务及持久幂等。 */
public interface CommandExecutor extends AutoCloseable {
    String execute(String command);

    /** 旧内存/文件/会话存储不能默默忽略调用者要求的持久幂等。 */
    default String execute(String requestKey, String command) {
        throw new FactoryException(FactoryException.Code.INVALID_INPUT,
                "idempotency keys require reliable-mysql");
    }

    /** 显式调用者要求授权与持久审计；旧执行器不能冒充支持治理。 */
    default String execute(Actor actor, String requestKey, String command) {
        throw new AccessException(403, "FORBIDDEN", "actor commands require governed-mysql");
    }

    @Override
    void close();
}
