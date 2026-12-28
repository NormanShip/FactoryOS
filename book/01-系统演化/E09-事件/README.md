# E09：完工事实与可恢复收件

一笔完工仍在待投递列表里，收件台账却已经有了记录。下一步该重投、补确认，还是重新执行完工？

[版本 era-09](https://github.com/NormanShip/FactoryOS/tree/era-09) · [OutboxDispatcher.java](https://github.com/NormanShip/FactoryOS/blob/era-09/src/main/java/factoryos/events/OutboxDispatcher.java#L27-L48) · [投递测试](https://github.com/NormanShip/FactoryOS/blob/era-09/src/test/java/factoryos/events/OutboxContractIT.java) · [对比 E08 → E09](https://github.com/NormanShip/FactoryOS/compare/era-08...era-09)

## 当前世界与新需求

可靠请求已经确认库存、单据、成功日志和请求结果。现在生产完工后，需要留下可恢复的完工收件事实：生产ID、成品物料和件数。核心完工不能因为收件暂时失败而撤销；进程退出也不能丢掉尚未投递的事实。

本课只在显式reliable-mysql的新成功完工中生成Outbox，不倒补历史事件。普通内存、文件和生命周期MySQL仍按原契约运行；调用这些旧模式完成生产不会产生持久Outbox。

## 旧方案的具体问题

同步调用收件者会把其故障放进核心请求；只在内存保存待办则会随进程消失。不能以“线程已经启动”代替可恢复记录。

`reports/E09/baseline-no-delivery.json/txt`实际运行旧E08编译产物：受控流程与同key重复保持80/10，但新`--dispatch-outbox`入口退出1。这是尚未支持的新需求反例，旧版本没有承诺事件投递。被执行FactoryOS.class SHA256为`e8e5ea64cb67c119ee6e7ee90e30e30ba02fc138e7bde050879282c9a8536652`；记录器当前工作树源码哈希不能冒充这个旧产物。

## 本次最小设计

| 实际位置 | 责任与成功边界 |
|---|---|
| FactoryOS.executeWithOutcome | 完工成功后从真实任务字段生成ProductionCompleted；旧execute仍返回原文本 |
| CommandOutcome/ProductionCompleted | 当前命令结果与可选不可变事实，领域不含SQL或投递状态 |
| JdbcRequestService.execute/appendOutbox | 成功journal序号、Outbox、请求结果在同一InnoDB事务确认 |
| JdbcCompletionConsumer.accept | 独立连接提交完整收件事实，eventId主键去重且核对全部payload |
| OutboxDispatcher.dispatchBatch | 有界读取pending，先收件再ack；失败停止本批，已确认前项保留 |
| V4__production_outbox.sql | journal外键、pending索引、独立收件台账与两种时间 |

成功完工生成类型明确事实，回放旧日志时丢弃当前结果，没有累积旧事件列表。可靠请求命中savedResult时直接返回原结果，不再执行完工或插Outbox；新key重复完工被领域拒绝，也不生成事件。

核心事务提交后，Outbox可以pending且收件还没有记录。消费者一条完整receipt INSERT是本地可观察副作用，也是去重凭据；只将MySQL1062/23000视为重复，查出既有完整事实相等才返回ALREADY_RECORDED，不用INSERT IGNORE隐藏其他错误。收件提交和Outbox确认分属后续提交：确认失败可留下“receipt已存在、Outbox仍pending”，下一次重投不会增加第二份receipt。

## 沿代码走一遍

1. 读 `FactoryOS.executeWithOutcome/production-completed-event`，从complete真正成功的位置取任务ID、productCode和productPieces，观察查询/其他动作没有事件。
2. 看 `CommandOutcome`、`ProductionCompleted` 与 `OutboxEvent`，区分业务事实、命令结果和稳定journal序号。
3. 从 `JdbcRequestService.execute#reliable-request` 看savedResult分支与原锁/事务，再看 `appendCommand`取得真实generated key、`appendOutbox#transactional-outbox`共用连接、saveResult及commit。
4. 读V4两张表。Outbox event_id外键指向journal，receipt不依赖生产/Outbox表；created_at、received_at、delivered_at代表不同提交时点。
5. 读 `JdbcCompletionConsumer.accept#completion-consume` 的独立autocommit、特定重复错误及全payload比较，找到消费者拒绝与存储失败的位置。
6. 从 `OutboxDispatcher.dispatchBatch` 读pending→accept→ack，继续看pendingEvents的排序/LIMIT、acknowledge条件UPDATE及另一投递者已确认时的合法0行。
7. 读 `ProductionOutcomeTest.legacyCompletionReturnsTypedFactAndQueriesHaveNoEvent/rejectedCompletionReturnsNoOutcomeAndPreservesTheWorld`，再读 `OutboxContractIT.realOutboxInsertFailureRollsBackJournalOutboxAndRequestResult/realRequestResultFailureAlsoRollsBackTheAlreadyInsertedOutbox`，对照完整核心回滚。随后读 `receiptFailureStopsBatchAfterItsCommittedPrefixAndPendingResumesInANewInstance/acknowledgementFailureLeavesCommittedReceiptAndRetryDeduplicatesBeforeAck` 区分后续两种失败。最后看 `tools/verify_events_process.py` 的不同JVM创建、投递、再投递、同key重试与查询80/10。源码存在不等于检查已经运行，阶段报告才给结果。

实际批处理主流程如下，先后顺序就是故障边界：

<!-- code: ../../../src/main/java/factoryos/events/OutboxDispatcher.java#outbox-dispatch -->
```java
/** 先独立提交消费，再确认Outbox；确认丢失时下一次重投依靠收件主键去重。 */
public DispatchResult dispatchBatch(int maxBatch) {
    if (maxBatch < 1 || maxBatch > 100) {
        throw new FactoryException(FactoryException.Code.INVALID_INPUT,
                "outbox batch must be in 1..100");
    }
    List<OutboxEvent> pending = pendingEvents(maxBatch);
    int recorded = 0;
    int duplicates = 0;
    int acknowledged = 0;
    for (OutboxEvent event : pending) {
        ReceiptResult receipt = consumer.accept(event);
        if (receipt == ReceiptResult.RECORDED) {
            recorded++;
        } else {
            duplicates++;
        }
        acknowledge(event.eventId());
        acknowledged++;
    }
    return new DispatchResult(pending.size(), recorded, duplicates, acknowledged);
}
```
<!-- /code -->

## 一笔待投递的完工，为什么已经有了收件记录

生产单 `T10` 完工，10 件货架已经入库。派送程序报错退出。值班的人看见 `production_outbox.delivered_at` 仍然为空，准备让车间再报一次完工。先停一下，查一查同一个 `event_id` 在收件台账里留下了什么。

| 派送中断的位置 | 待确认 | 收件行数 | 排除故障后，用原事件重投一笔 |
|---|---:|---:|---|
| 收件写入失败 | 1 | 0 | 首次写入，得到 `RECORDED`，再确认 |
| 收件已提交，确认更新失败 | 1 | 1 | 核对内容相同，得到 `ALREADY_RECORDED`，再确认 |
| 台账里已有同号、不同内容的记录 | 1 | 1 | 报错并保留现场，需要调查事件身份 |

第二行和第三行的计数完全一样。试着只保留台账主键，删掉生产单号、物料和件数。此时两次重投碰到的都是主键冲突，程序再也分辨不出该确认哪一笔。这就是 `JdbcCompletionConsumer.accept` 碰到重复键后还要读回整条事实的原因。

用章首的投递测试交叉核对。搜 `acknowledgementFailureLeavesCommittedReceiptAndRetryDeduplicatesBeforeAck`，重投返回 `DispatchResult(1, 0, 1, 1)`。四个数依次表示读到一笔、新增零笔、认出一笔重复、确认一笔。再看 `sameEventIdWithDifferentPayloadIsRefusedAndNeverAcknowledged`，台账里是 `OTHER` 的 11 件货架，派送方拿来的却是 `T10` 的 10 件。此时方法抛出异常，旧记录保留，原事件也仍在待投递列表里。

两条恢复路径都不需要车间重新完工。到 [E12](../E12-分布式实验/README.md)，收件程序搬进另一个进程，派送方甚至可能不知道故障落在前两行中的哪一行。

## 运行与失败实验

先准备JDK21、固定依赖和自有空教学测试库。完整集成测试会清理明确测试schema，不能指向业务库。下面过程验收工具将JDBC_URL只在子进程改为TEST_JDBC_URL：

```powershell
. ./tools/java-env.ps1 | Out-Null
. ./.tools/mysql-env.ps1
./mvnw.cmd -B -Pmysql verify
./mvnw.cmd -q dependency:build-classpath '-Dmdep.outputFile=target/classpath.txt'
python tools/verify_events_process.py --seed
```

`--seed`要求空测试工厂，使用 `fixtures/requests-input.txt/output.txt`：采购受控100、生产受控10×2、同key重复，最终80/10。第一投递JVM为`DISPATCH loaded=1 recorded=1 duplicates=0 acknowledged=1`，第二投递JVM全0；随后同key完工仍原OK，查询仍80/10，第三投递全0。`events-process.json`实际在五个fresh JVM执行这整条路线并PASS。

手动入口在同一已配置合成世界使用：

```powershell
$factoryClasspath = 'target/classes;' + (Get-Content -Raw target/classpath.txt).Trim()
java -cp $factoryClasspath factoryos.FactoryOS --dispatch-outbox 100
java -cp $factoryClasspath factoryos.FactoryOS --dispatch-outbox 0
```

第二条必须输出ERROR INVALID_INPUT并退出1，批量格式/范围在数据库访问之前验证。存储失败输出ERROR STORAGE，不输出成功批次；部分批次失败抛异常而非返回假完整计数。真实触发器实验分别验证Outbox插入失败令核心事务回滚、receipt失败保留核心成功、ack失败后pending重投只保留一份收件；以独立测试库和实际断言为准，不在默认入口注入故障。

## 练习与参考

[EXERCISES.md](EXERCISES.md)要求定位三个提交时点、判断重投窗口与数据所有权；[SOLUTIONS.md](SOLUTIONS.md)给实际符号和表字段。先复述核心、Outbox、receipt和ack事实，再看计数；一次正常派送不足以证明故障恢复。

## Change Design 与下一步

先行设计见 [CHANGE-DESIGN.md](CHANGE-DESIGN.md)，独立实读见 [REVIEW.md](REVIEW.md)。`mysql.json`实际Wrapper编译/构建、125单元与47真实MySQL集成均0失败/错误/跳过，包含8事件单元和10Outbox集成；`events-process.json`五个fresh JVM派送/重启/重试与80/10、`cli-workflow.json`14普通CLI JVM均PASS，阅读门通过。出版、干净Git树复验及真实发布标签在本课冻结后由root记录，不能把计划命令说成已执行；最终核对`reports/E09/`及progress。

本课是至少一次投递与本地收件去重，收件本身由唯一完整行表达；不能推广为邮件、MQ或任意外部效果的exactly-once。没有后台循环、死信、保留期、多路消费者或实时WebSocket；人工批次失败后须明确重跑。分页与业务完整回放成本也未解决。E10继续身份、责任、配置与真实恢复。
