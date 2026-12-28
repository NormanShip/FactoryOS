# E07 练习：请求到底确认了什么

1. 两请求从10件库存分别领8和7，最后余额2。仅这个余额能否证明没有超发？列出必须同时核对的成功总量、任务状态和数据库记录，并找到对应真实IT。
2. 解释为什么先GET_LOCK再setAutoCommit(false)/读日志。若先读到旧事实后等待锁，锁最终取得能否让先前读到的数据自动更新？
3. 真trigger让request_result插入失败：比较正常JdbcRequestService与隔离autocommit实验中journal、ledger、库存和采购状态。为什么事后rollback不是万能撤销？
4. 请求key REFUSED原先查询不存在采购并保存NOT_FOUND，后来采购建立。同key再次收货为什么仍拒绝？什么时候应该创建新key？
5. key SNAPSHOT原先查询0，后来库存变10。同key查询应返回什么？无key查询应返回什么？解释它与缓存TTL的区别。
6. 分别预测 `Key`与`key`、同key的 `stock WOOD`与 `stock  WOOD`、同key的首尾空白、无key重复收货、旧file模式带key和重复HTTP Header。写对应实际符号。
7. commit后网络丢失响应，调用者可以确认业务没有发生吗？说明显式同key确认机制、未提供key的限制，以及哪些故障证据当前还需要真正执行。

## 两次成功能否拼成一段历史

在 `era-07` 中，用下面八条成功命令作为共同历史。只在内存中回放，无需改动数据库。

```text
material add WOOD RAW
material add SHELF PRODUCT
purchase create P1 WOOD 10
purchase receive P1
production create T8 SHELF WOOD 8 1 controlled
production approve T8
production create T7 SHELF WOOD 7 1 controlled
production approve T7
```

1. 用 `FactoryReplay.restore` 从共同历史分别创建两份工厂。第一份执行 `production issue T8`，第二份执行 `production issue T7`。各自能否成功？
2. 把两条领料命令按先 T8、后 T7 的顺序追加到共同历史末尾，整体交给 `restore`。交换顺序再试。哪个对象先拒绝领料？调用 `restore` 的人最终看见什么异常？
3. 只追加第一条成功命令，恢复后把第二条当作新请求执行。与上一步相比，为什么同样的库存不足，这次还能继续查询余额？

[参考解析](SOLUTIONS.md)里有一份可独立运行的 JUnit 测试。先预测两个顺序下各自的剩余库存，再核对断言。
