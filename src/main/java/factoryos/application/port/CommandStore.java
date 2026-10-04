package factoryos.application.port;

import java.util.List;

/** 已成功变更命令的有序存储；业务解释由应用负责，存储失败不得报告成功。 */
public interface CommandStore extends AutoCloseable {
    /** 返回不可变命令序列；数据损坏或不可读取时抛出 StoreException。 */
    List<String> load();

    /** 确认一条新命令；明确未提交的拒绝保留旧事实，连接故障可能意味着提交结果未知。 */
    void append(String command);

    /** 释放此实例持有的资源；关闭后不允许读写。 */
    @Override
    void close();
}
