# E08 参考答案：结果、成本与边界

1. late PRIMARY OFFSET22.73/34.67ms，复合OFFSET34.51/49.65，PRIMARY keyset0.50/0.99，复合keyset0.74/1.11。计划显示96400、24100、400、100行，样本却未证明复合keyset耗时更低，当前最小选择是已有PRIMARY+keyset。first/middle、冷热/并发、其他数据分布与硬件可能不同，不能泛化成永远更快。原样本和更慢结果保留；推测“二次查行带来成本”只能标为解释假设，当前没有独立成本分解证明。
2. `HistoryQueryExperiment.queryOnce`在已准备并绑定的statement内调用nanoTime，从executeQuery到ResultSet取完、100条Entry映射及关闭；连接、prepare/bind、种子、导入、哈希、正确性断言、EXPLAIN、报告与HTTP均不计。这里是SQL取回100行样本，不能和HTTP总请求时长拼成倍数。5轮预热、30轮交错与nearest-rank定义可在实际源码/报告复核。
3. 返回一条sequence="10"，nextAfter="10"，探测到20说明还有下一匹配条；下一次after=10排他。只取回10时nextAfter=null表示本次读取未见再一条，后续写入不受该读的跨请求快照约束。`JdbcHistoryQuery.page`取limit+1、移除最后探测条；`HistoryPage`要求列表递增和cursor精确等于最后返回序号。
4. BIGINT可能超出浏览器精确整数范围，十进制字符串保留全部位数。query的after允许0，但entry序号必须正；HistoryController先验证十进制、唯一已知参数，再parseLong和类型范围，超限400。slot只是当前实例最多4次短连接读取，未测调度、不同SQL延迟与并发负载就不能得吞吐结论；finally释放须独立失败测试。
5. 不修改原命令。`CommandKind.fromCommand`按入口一致的空白识别前两个词，Java V3分页500回填元数据，自身字节码CRC32使Flyway能检测该迁移误改；迁移类/包须保持。先用真实E07编译产物在版本2保存日志，再在新版本运行迁移并逐字查原文本/80/10，证明实际旧数据升级。当前工作树哈希或只在新schema造数据不能替代。MySQL DDL不是整段自动回滚，失败须诊断而非删历史变绿。
6. 未证明。history SQL不回放对象，stock/new写入仍走JdbcRequestService.loadCommands和FactoryReplay。下一步可测历史长度与重复查询下的实际加载/回放/连接/锁等待分布；再决定是否需要投影或缓存及其失效/一致性规则。缓存有复杂性和事实边界，不能以“性能时代”这个标题作引入理由。
