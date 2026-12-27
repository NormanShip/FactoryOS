# E09 Change Design：完工事实先提交，收件副作用随后恢复

## 旧行为与最小可复现需求

E08的JdbcRequestService已在同一InnoDB事务保存command_journal和request_result；同key重试返回已确认结果。生产完工后没有可恢复的后续收件台账。若同步写收件账，收件故障会拖累核心请求；若仅在内存中通知，完工提交后进程退出会丢掉尚未处理的事实。

本课只为可靠MySQL入口新增“生产完工收件台账”，它是可查询的本地副作用，不宣称发送邮件或接入MQ。原CLI、文件、普通MySQL和旧日志语义保留；不为历史完工倒补事件。

## 本次最小变化与实际API

FactoryOS新增executeWithOutcome(String)，旧execute(String)只取其result。普通Java的CommandOutcome携带 `Optional<ProductionCompleted>`；ProductionCompleted保存生产ID、成品物料和成品件数。事件在ProductionTask.complete成功之后，从任务的类型明确字段生成；不解析show文本、不积累事件列表，回放所得结果可直接丢弃。

JdbcRequestService现有reliable-request流程在成功变更时插入journal并取得真实sequence；有完工事实时用同一Connection插production_outbox，之后保存request_result并commit。savedResult命中直接返回，不能重复产生事件；业务拒绝只保存现有拒绝结果。

具体JdbcCompletionConsumer.accept(OutboxEvent)写入完整、持久的收件事实，以eventId唯一键去重并核对重复payload。具体OutboxDispatcher.dispatchBatch(maxBatch)按eventId读取未确认事件，先独立提交收件，再更新Outbox确认。maxBatch限定1..100；一次故障停止本批，已完成前项保留，下一次运行恢复剩余pending。暂不增加EventBus、线程池、MQ或WebSocket。

## V4迁移与成功边界

V4新增production_outbox：event_id为真实journal序号及外键，完整生产事实、created_at、可空delivered_at，pending查询有(delivered_at,event_id)索引。production_completion_receipt以event_id为主键，保存完整事实与收件时间；不外键到生产表或Outbox，保持消费数据所有权。

业务日志、Outbox和请求结果要么共同提交，要么共同回滚。消费与确认分属后续独立提交：消费者失败不撤销已完工事实；消费成功而确认失败时，事件仍pending，重投只返回ALREADY_RECORDED且不重复收件。这里是至少一次投递与本地收件去重，不是端到端exactly-once。

旧集成测试保留，并在隔离测试库按receipt、outbox、request_result、journal的顺序清理；不以CASCADE或删除旧断言掩盖外键事实。

## 不变量、允许改动与验证

INV-01—INV-11及旧Golden保持；新增INV-12要求核心提交与收件效果的成功边界可观察。只有真实成功完工生成一个事件；查询、失败、重复业务动作和同key重试不再生成事件。非法批量参数、非法事件字段、相同eventId不同payload明确拒绝。连接、语句与等待保持有界并关闭，凭据仍由本地环境提供。

允许修改FactoryOS的类型明确结果、JdbcRequestService的同事务Outbox插入，新增普通事件/消费/投递类型、V4迁移及明确CLI入口。测试由独立agent先写，root运行验证；本文件不代表执行结果已通过。

根目录验证计划：`mvnw.cmd -B verify`；加载`.tools/mysql-env.ps1`后`mvnw.cmd -B -Pmysql verify`。真实MySQL实验须用触发器分别拒绝Outbox插入、receipt插入、Outbox确认：检查业务回滚、消费者失败后核心仍成功、确认丢失后恢复且收件仅一份。另验同key重试、重复投递、payload冲突、批量上限、新实例恢复、原Golden及HTTP回归。命令与日志由实际执行记录器保存，再做阅读门和干净导出；当前新增检查为NOT_RUN。

## 暂不解决

本阶段不接真实消息代理，不声称网络服务、实时推送或外部通知已经交付；默认收件者是独立连接/事务的真实本地MySQL台账。多消费者路由、死信、自动后台循环、保留期和外部副作用事务尚未支持。网络收件对照留给隔离E12实验，默认应用不会因此被拆分。
