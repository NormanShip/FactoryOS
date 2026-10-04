# E07 练习：请求到底确认了什么

1. 两请求从10件库存分别领8和7，最后余额2。仅这个余额能否证明没有超发？列出必须同时核对的成功总量、任务状态和数据库记录，并找到对应真实IT。
2. 解释为什么先GET_LOCK再setAutoCommit(false)/读日志。若先读到旧事实后等待锁，锁最终取得能否让先前读到的数据自动更新？
3. 真trigger让request_result插入失败：比较正常JdbcRequestService与隔离autocommit实验中journal、ledger、库存和采购状态。为什么事后rollback不是万能撤销？
4. 请求key REFUSED原先查询不存在采购并保存NOT_FOUND，后来采购建立。同key再次收货为什么仍拒绝？什么时候应该创建新key？
5. key SNAPSHOT原先查询0，后来库存变10。同key查询应返回什么？无key查询应返回什么？解释它与缓存TTL的区别。
6. 分别预测 `Key`与`key`、同key的 `stock WOOD`与 `stock  WOOD`、同key的首尾空白、无key重复收货、旧file模式带key和重复HTTP Header。写对应实际符号。
7. commit后网络丢失响应，调用者可以确认业务没有发生吗？说明显式同key确认机制、未提供key的限制，以及哪些故障证据当前还需要真正执行。
