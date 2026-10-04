# E09 完工事件与可靠本地投递验证

2026-10-04，Java21 / Maven3.9.16 / MySQL8.4.11；没有新增依赖。V4新增Outbox及独立收件台账。

## 实际执行与需求对照

`baseline-no-delivery.json`是实际执行旧E08编译产物的FAIL：原受控流程与同key重试正确得到80/10，新投递入口尚未支持。这是新增需求的反例，不是旧版本违反已承诺规则。被执行FactoryOS.class SHA为e8e5ea64cb67c119ee6e7ee90e30e30ba02fc138e7bde050879282c9a8536652，记录器工作区源码哈希不代表被执行旧产物。

`mysql.json`真实Wrapper `-Pmysql verify`：125项单元测试、47项真实MySQL集成测试，失败/错误/跳过均0；包含新增8项普通对象测试与10项OutboxContractIT。

`events-process.json`通过五个独立JVM：可靠CLI写入并同key重复完工，首次派送一条真实收件、第二次零条；另一次新JVM重试原完工key并恢复库存80/10；最后一次派送仍零条。实际新FactoryOS.class SHA为638f3cf5d30f6bf8558824b2a6ada67fac71c3ab51ec0ac72ac18da3c79d0a5a。`cli-workflow.json`旧12及受控2个fresh JVM场景均PASS。

## 真实数据库边界

成功legacy与controlled完工各产一个类型明确事件，真实event_id来自对应journal生成序号。查询、拒绝、同key重试与已完成动作不产生新事件；历史重放丢弃当前事件，不倒补历史通知。

真实MySQL trigger分别拒绝Outbox INSERT和后续request_result INSERT；核对journal、ledger、Outbox、receipt完整快照及库存/任务均回滚，清除自有trigger后原key可重试。第二项receipt INSERT失败时第一项已收件且已确认，核心完工事实不撤销；新dispatcher继续处理剩余pending。Outbox UPDATE失败时receipt已持久提交、事件仍pending；恢复重投统计duplicates=1、receipt仍一份。相同ID异payload直接拒绝且不确认。批量1按序处理、未处理项保留，非法批量或null事件无写。

消费和确认使用独立短连接，单批1..100、SQL5秒、连接/socket有界。完整payload主键去重不是INSERT IGNORE，也不把其他约束错误当重复。阅读门见本课REVIEW，出版与干净Git树实际执行另见book/clean记录。

## 未支持与未执行

只有可靠MySQL入口生成Outbox；文件与旧生命周期MySQL入口保留原契约。本地收件台账就是本阶段实际副作用，不声称邮件、MQ或远程通知。至少一次投递配合收件去重，不承诺端到端exactly-once。后台轮询、外部系统、多消费者路由和保留期尚未支持。两dispatcher同时投递的真实并发实验为NOT_RUN；主键及ACK零行复查不能替代该实验。网络拆分在E12隔离线验证。
