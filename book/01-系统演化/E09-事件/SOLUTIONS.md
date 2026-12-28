# E09 参考答案

1. JdbcRequestService同一Connection提交journal、Outbox和request_result；完成后核心事实与pending可见、receipt仍可缺。JdbcCompletionConsumer独立autocommit提交receipt；此时确认尚可缺。OutboxDispatcher.acknowledge再更新delivered_at。任何跨后两个时点失败都不能反向撤销已提交核心。
2. savedResult命中不走decide/appendCommand/appendOutbox；新key再次完工由ProductionTask状态拒绝，只保存可预期拒绝结果。FactoryReplay使用旧execute文本结果，丢弃executeWithOutcome当前值，不累积历史事件，V4不回填旧完工。
3. receipt完整行既是本地效果又是去重凭据，eventId只标身份；同ID不同生产ID、物料或件数必须拒绝碰撞。accept只捕获1062/23000后查询并按record相等比较；其他SQL错误继续失败。INSERT IGNORE可能把约束或截断错误也伪装成可确认投递。
4. dispatchBatch抛异常，不返回完整DispatchResult。前两项delivered_at保留；第三项pending再出现，consumer得到相同receipt返回ALREADY_RECORDED，再尝试ack。若之后成功，这批duplicates增加，但receipt行仍一份。方法不是整个批次事务，故障报告不能宣称全部回滚。
5. Outbox必须有真实成功journal序号，外键保持核心来源。receipt属于消费者可查询数据，不依赖源表生命周期；E09尚无自动删除/保留规则。created_at是Outbox创建，received_at是收件提交，delivered_at是后续确认，不能冒充同一瞬间。
6. 当前承诺只能写成“核心事务生成持久完工Outbox；人工派送可重投，真实本地收件完整行按eventId去重并核对payload”。是否实际验证重启、故障和并发，要逐项查真实报告。当前没有邮件、外部MQ、网络服务副作用或端到端exactly-once；一份receipt也不能替代任意外部效果的幂等设计。

## 两次确认只对应一笔事件

按题设顺序，甲先写入台账，乙认出完整内容相同的重复事件。乙先执行带 `delivered_at IS NULL` 条件的更新，影响一行。甲恢复时更新零行，随后读到已存在的确认时间，正常结束。

| 派送员 | loaded | recorded | duplicates | acknowledged | 自己更新的行数 |
|---|---:|---:|---:|---:|---:|
| 甲 | 1 | 1 | 0 | 1 | 0 |
| 乙 | 1 | 0 | 1 | 1 | 1 |

`acknowledged` 表示本次调用确认了多少笔事件已送达。两个调用都能确定这笔事件已送达。按事件统计时应按唯一的 `event_id` 计数，表中只有一条带确认时间的 Outbox 记录和一条收件记录。

零行更新本身无法说明原因。如果查不到该事件，或读回的确认时间仍为空，`alreadyAcknowledged` 都会返回 `false`，派送失败。这个分支可以直接在 [OutboxDispatcher](https://github.com/NormanShip/FactoryOS/blob/era-09/src/main/java/factoryos/events/OutboxDispatcher.java) 中核对。这里推演了一个可能的交错顺序，未测量并发发生的频率。
