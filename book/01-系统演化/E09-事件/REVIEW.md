# E09 独立阅读审查

日期：2026-10-04。已实读FactoryOS类型明确结果、CommandOutcome/ProductionCompleted、JdbcRequestService同事务写入、V4、OutboxEvent/ReceiptResult/DispatchResult、JdbcCompletionConsumer、OutboxDispatcher与过程验收工具，以及ProductionOutcomeTest四项、EventValueTest四项和OutboxContractIT十项。125单元/47真实MySQL集成、五个fresh JVM过程及14普通CLI已实际PASS，源码与执行阅读门通过；出版、clean和标签由root在本课冻结后记录，最终以阶段报告核对。

| 维度 | 当前实读结论 | 证据与待执行项 |
|---|---|---|
| 主流程 | 可复述 | 真complete→typed事实→同事务journal/outbox/result→独立receipt→ack |
| 命名 | 清楚 | ProductionCompleted/OutboxEvent/ReceiptResult及recorded/duplicates/acknowledged |
| 规则归属 | 明确 | 原状态规则留ProductionTask；事实生成在成功点；重复payload比较归消费者 |
| 抽象成本 | 适当 | 具体本地消费者/派送器，没加通用EventBus、代理或后台框架 |
| 注释质量 | 有边界 | 为什么丢弃回放事件、为何不INSERT IGNORE、ack丢失须重投 |
| 测试价值 | 通过 | 类型/正常/拒绝，真实Outbox/ledger/receipt/ack触发器及恢复已在47MySQL集成中执行 |
| 教材对应 | 当前源码核对 | 七H2、真实dispatch区域、requests fixture、精确测试符号及具体命令 |
| 演化真实性 | 实际变化可查 | Design先行，旧E08新需求反例→实际typed事实/Outbox→125/47回归与独立进程；出版/clean/tag由最终记录确认 |

baseline-no-delivery实际执行旧FactoryOS.class SHA256`e8e5ea64cb67c119ee6e7ee90e30e30ba02fc138e7bde050879282c9a8536652`；受控与同key保持80/10，新入口不支持退出1。记录器工作树已有新代码不代表被运行旧artifact，旧版本契约正确。

核心outbox使用真实generated journal key和相同Connection；只有新成功完工走appendOutbox，同key返回原结果、新key被状态拒绝、旧回放丢弃结果均不生成重复事件。V4新表没有回填旧完工。receipt为完整持久行，不解析show文本或把打印消息当副作用。

consumer独立连接autocommit，特定主键重复后读既有全payload；碰撞拒绝，其他SQL失败不吞。dispatcher读取有界1..100、排序pending；消费提交在确认前，异常停止批次，早先已确认事实保持。ack0还核对存在且delivered_at非空，支持另一派送者已确认；不把缺失事件当成功。连接/语句有声明的有限超时且关闭。

十项真实数据库测试实读包含legacy/controlled两完工共60/20、正确journal来源及两个pending，原key跨实例重试快照不变、新key业务拒绝仅增加结果，超量/未审批无事件。真实Outbox插入trigger失败及之后ledger插入trigger失败均比较完整journal/results/outbox/receipt/pending快照，移除故障后同key成功；证明两个不同写入窗口的核心原子性。

receipt第二项trigger失败保留第一项receipt/ack，第二项仍pending，新实例继续并保持核心60/20。ack trigger失败明确receipt1/pending1，移除后duplicates1、receipt仍1，第三批全0。独立消费者制造同ID不同payload碰撞，dispatcher拒绝不ack；batch1每次只确认最早事件，其余留待下一实例。非法batch/null事件不增加任一事实，测试清理按receipt/outbox/result/journal顺序，仅操作教学库和自有故障trigger。

`mysql.json`实际125单元与47真实MySQL集成0失败/错误/跳过，包含上述四trigger窗口、去重、拒绝、批量及原兼容回归；`events-process.json`五个fresh JVM完成seed、dispatch1、再dispatch0、同key原OK/80/10及最后dispatch0，`cli-workflow.json`14普通JVM PASS。实读/可执行门通过；出版与干净导出当前由root执行并保存最终报告，未取得结果前不冒称PASS。两派送者同时读pending的代码有主键/ack0检查，但本课尚无真实并发派送实验，不能以一般请求并发替代该证据。默认只本地收件台账，人工重跑无后台承诺；保证至少一次与单行效果去重，不扩大为任意外部服务exactly-once。
