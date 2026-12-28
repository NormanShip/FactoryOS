# E12：用独立收件进程观察网络失败边界

派送方没拿到响应。收件进程可能还没写入，也可能已经提交。为什么这两种情况可以用同一个动作恢复？

[版本 era-12](https://github.com/NormanShip/FactoryOS/tree/era-12) · [HttpCompletionSink.java](https://github.com/NormanShip/FactoryOS/blob/era-12/experiments/distributed/src/main/java/factoryos/experiment/distributed/HttpCompletionSink.java#L92-L104) · [故障实验](https://github.com/NormanShip/FactoryOS/blob/era-12/experiments/distributed/src/test/java/factoryos/experiment/distributed/DistributedExperiment.java) · [对比 E11 → E12](https://github.com/NormanShip/FactoryOS/compare/era-11...era-12)

## 当前世界与新需求

同一工厂已有核心事务、Outbox、本地收件和人工派送。收件停机时核心仍能提交并留下pending，这是E09已经完成的能力。本课只观察一个新增需求：让收件者作为独立进程退出、重启或更新时，派送调用者继续存活。

实验仍共享MySQL实例和教学schema。独立JVM能够展示进程生命周期，却不能据此声称数据库故障隔离、跨机器部署或吞吐收益。默认CLI和Web继续使用本地收件，网络实验单独启动。

## 旧方案的具体问题

原OutboxDispatcher直接调用JdbcCompletionConsumer，派送者和收件实现一起装载。这个边界保持正确，但不能独立停止收件进程来观察调用者的生存和恢复。

`baseline-no-remote-sink.json/.txt`实际执行先前保存的E11 JAR，打印两个旧构造与具体consumer字段，新增CompletionSink不存在而退出1；这是新需求反例，不是旧入口错误。执行制品SHA与tag在 `baseline-artifact.json`，不能用记录器当前源码hash冒充所执行的旧源码。

跨HTTP以后多了一个实质矛盾：receipt可能已经提交，响应却没有回到调用者。调用超时既不能证明消费失败，也不能成为ACK依据。只给headers设置timeout还不足以限制持续传输的body；协议校验和整个响应的等待范围都需精确。

## 本次最小设计

先行 [CHANGE-DESIGN.md](CHANGE-DESIGN.md) 对应实际 `events.CompletionSink.accept(OutboxEvent)→ReceiptResult`。JdbcCompletionConsumer与HttpCompletionSink是两个真实实现，OutboxDispatcher的旧构造仍本地，新三参数构造才显式选择sink；null或未知结果不能ACK。网络四个main源码进入`experiments/distributed/src/main/java`，故障receiver和协调器在该实验的test源码，手工编译到target/distributed-main与distributed-test，不进入默认Maven制品。

核心journal/result/audit/outbox仍同事务确认，receipt是独立收件提交，收到确定且匹配的结果后才ACK。网络只替换收件调用边界，不给核心命令入口添加故障开关，也不增加MQ、注册中心或生产依赖。

## 沿代码走一遍

1. 读CompletionSink与OutboxDispatcher.dispatchBatch：确定sink返回RECORDED/ALREADY_RECORDED，随后才调用acknowledge。
2. 读HttpCompletionSink构造与accept：只接受127.0.0.1、显式端口和/receipts路径的HTTP URI，无代理/重定向；私有token、正数且不超过30秒deadline。四client槽之外拒绝，不自动猜测成功或内部重试。
3. 读下面真实region及其相邻finally/BoundedBody：sendAsync的自定义subscriber只有整个body读完才完成future，get按剩余deadline等待，finally取消未完成请求，累计前检查2048字节。decodeReceipt校验当前eventId和明确enum；完整payload相等由receiver调用的JdbcCompletionConsumer保证，不在响应中传回payload。
4. 读EventProtocol.decodeEvent/decodeReceipt和ReceiptServer.handle：先认证，再检查exact原始路径、POST、query和唯一JSON Content-Type；请求过量413，输入格式400，身份401，错路径404，方法405，收件不可确认503。
5. 读ReceiverMain：仅正常健康入口，REQUIRE_CURRENT收件账号，回环port0或显式port，READY真实端口；token、URL和cause不会进入启动诊断。
6. 读DistributedExperiment.distributed-scenarios、FaultReceiverMain、ChildJvm与ExperimentDatabase：十条受控事实→RECEIVED/COMMITTED信号→实际退出或body闸门→新receiver→receipt/pending/80/10断言。最后读verify_distributed.py如何真实编译、收集检查计数、进程退出与hash。

网络sink由实验调用者try-with-resources拥有；close取消在途future，并有期限回收HttpClient。server固定四worker/八队列/两个收件槽，停止服务再终止workers；ChildJvm只持有自己创建的Process。协议结构、资源数量和等待期限各有不同保证，不能合并成服务端慢请求时间上限。

<!-- code: ../../../experiments/distributed/src/main/java/factoryos/experiment/distributed/HttpCompletionSink.java#remote-receipt-confirmation -->
```java
long started = System.nanoTime();
request = client.sendAsync(message, response -> new BoundedBody());
inFlight.add(request);
long remaining = deadline.toNanos() - (System.nanoTime() - started);
if (remaining <= 0) {
    throw new TimeoutException("receipt deadline elapsed");
}
HttpResponse<byte[]> response = request.get(remaining, TimeUnit.NANOSECONDS);
if (response.statusCode() != 200 || response.headers().allValues("Content-Type").size() != 1) {
    throw new StoreException("remote service did not confirm a receipt");
}
EventProtocol.requireJsonUtf8(response.headers().firstValue("Content-Type").orElseThrow());
return EventProtocol.decodeReceipt(response.body(), event.eventId());
```
<!-- /code -->

eventId使用十进制字符串，单producer/schema内有稳定身份；productionId、productCode与正整数productPieces复用现有业务验证。响应必须匹配eventId并明确RECORDED或ALREADY_RECORDED；未知字段、重复JSON、非法UTF-8、越界数量、过大body、不匹配响应和失败状态均不能成为ACK。

## 运行与失败实验

本次环境是Windows pwsh/JDK21与真实MySQL。先配置E10私有维护/runtime环境，显式初始化独立receipt账号；已有账号用-ReuseExisting保留。receiver仅receipt的SELECT/INSERT及Flyway历史SELECT，producer使用独立runtime，协调器才使用测试维护账号核对自有合成事实。三个账号同实例、不同用户名，URL只能是factoryos_teaching_test。

```powershell
. ./tools/java-env.ps1 | Out-Null
. ./.tools/mysql-env.ps1
. ./.tools/governance/migration-env.ps1
. ./.tools/governance/runtime-env.ps1
. ./.tools/governance-token-env.ps1
pwsh -NoProfile -File tools/initialize-receipt-experiment.ps1 -ReuseExisting
. ./.tools/governance/receipt-env.ps1
./mvnw.cmd -B -Pmysql verify dependency:build-classpath '-Dmdep.outputFile=target/classpath.txt'
python tools/verify_cli.py --jar target/factoryos-0.1.0.jar --workflow
python tools/verify_distributed.py --compile-only --report-dir reports/E12/distributed-compile
python tools/verify_distributed.py --report-dir reports/E12/distributed
```

上面的私有环境文件须先按E10/E12初始化，三角色token与收件token不混用；Maven点号参数用单引号保持PowerShell传参。`--compile-only`入口可用但本次未单独执行，记NOT_RUN；完整runner确实执行同样main/test严格编译后再运行实验，不能把该事实说成单独编译命令也执行过。完整运行前五张事实表必须空，保留五个Flyway迁移；遇到未知事实立即拒绝，不让读者为跑例子删除真实数据。协调器核对六张BASE TABLE且无额外view/trigger/routine/event，每场景结束只在核对本轮合成日志/请求/审计/event归属后清理；此实验要求无其他writer，不提供清理与外部并发写入的隔离。

只运行正常receiver时，在独立终端加载相同java/receipt环境，再使用已编译main目录：

```powershell
$receiptClasspath = 'target/distributed-main;target/classes;' + (Get-Content -Raw target/classpath.txt).Trim()
java '-Dfile.encoding=UTF-8' --add-modules jdk.httpserver -cp $receiptClasspath factoryos.experiment.distributed.ReceiverMain 0
```

它打印实际READY端口并保持正常服务；Ctrl+C关闭自己。这个直接手动启动命令未单独验收；完整runner实际以同一个ReceiverMain类启动五个正常子JVM。另两个故障子JVM只使用test里的FaultReceiverMain。Windows运行器只结束本次创建的协调进程树；每个启动与退出都有实际PID/exit记录，不把受控终止的child退出1冒充自然退出0。

正常样例观察独立receiver收件、重复投递只留一条receipt、派送ACK和原80/10。失败样例在收到实际RECEIVED信号后阻塞响应，或在COMMITTED后结束自有receiver；超时/退出后pending保留，重启重投用原eventId完整去重再确认。拒绝样例验证错token、方法、路径、输入和响应，不能以固定sleep猜测消费时点。

| 实际场景 | 故障/恢复后的receipt与pending | 对应确认 |
|---|---|---|
| 正常独立receiver | 首次收件1/1，重投去重ACK后1/0 | DispatchResult(1,0,1,1)，第二批全0 |
| receiver停止后恢复 | 停机0/1，原端口新receiver后1/0 | 原事件RECORDED，调用者继续运行 |
| RECEIVED闸门超时 | 提交前0/1，重启后1/0 | 实际信号后检查，再重投RECORDED |
| COMMITTED后响应丢失 | 杀进程前1/1，重启后仍1/0 | 重复1、ACK1，receipt没有新增 |
| 八种畸形/挂起响应 | 各场景0/1，原event保持 | 同JVM真实HTTP反例，均不ACK |

每个场景的日志还核对原journal、任务COMPLETED、原料80和成品10。实验输入/预期由ExperimentDatabase.SEED/EXPECTED给出，PC-100/T-10十条受控动作；lesson保留既有可靠CLI正常fixture作兼容对照，不将两组ID说成逐字相同。三个实际CURRENT_USER也核对；receiver读取journal、UPDATE/DELETE receipt都真实被权限拒绝。

RECEIVED及部分body挂起使用1500ms client deadline，COMMITTED丢响应用8000ms给信号/数据库确认留窗口，再实际杀进程；协调Future另有6秒完成门。日志中的调用耗时包含测试动作和数据库开销，是失败窗口证据，不是吞吐或生产延迟结论。

## 从两次失败中找出真正丢掉的东西

打开 [era-12 的协调器日志](https://github.com/NormanShip/FactoryOS/blob/era-12/reports/E12/distributed/coordinator.log)，搜索下面四条 `FACTS`。前两条和后两条分属两个独立实验。每组第一条记录故障现场，第二条记录重启后的结果。

```text
FACTS received-but-not-committed receipts=0 pending=1 raw=80 product=10
FACTS received-timeout-recovered receipts=1 pending=0 raw=80 product=10
FACTS committed-but-response-lost receipts=1 pending=1 raw=80 product=10
FACTS commit-loss-recovered receipts=1 pending=0 raw=80 product=10
```

先遮住 `receipts` 一列。两次故障都剩一条待投递记录，库存都是 80 块木板和 10 件货架。仅凭派送方没拿到确认，无法判断是否需要新增收件记录。再露出这一列，第一组从 0 变成 1，第二组始终是 1。

两次恢复都重投原事件。第一组由收件者首次写入，返回 `RECORDED`。第二组由收件者核对旧记录，返回 `ALREADY_RECORDED`。派送方只在拿到与原事件匹配的确认后更新 Outbox。若换成一个新事件号，第二组就失去了认出原记录的依据。

现在回看 [E09 的本地收件](../E09-事件/README.md)。把网络去掉，仍然可能遇到「台账已写、确认未写」。跨进程后多出来的难题是，哪怕收件操作已经正常返回给服务器，客户端也可能永远听不到那句答复。

## 练习与参考

[EXERCISES.md](EXERCISES.md)要求分别解释进程独立收益、三个提交时点、结果未知、完整body deadline与共享数据库边界；[SOLUTIONS.md](SOLUTIONS.md)对应实际符号和已执行证据。550是本次实际断言计数，12是场景数，不把它们改称JUnit数量或7个独立部署服务。

## Change Design 与决定

设计见 [CHANGE-DESIGN.md](CHANGE-DESIGN.md)，独立阅读记录见 [REVIEW.md](REVIEW.md)，版本基线与验证说明见 [版本演进与验证基线](../../02-架构思考与附录/03-版本演进与验证基线.md)。主线与网络原始输出均保留，默认本地收件、治理inspect/restart、恢复库V3 pin与六表保护也实际PASS，不将inspect重称完整角色重新seed。统一CI实际通过140/71、网络550/12/7、14CLI、架构及13课/65文档/13块引用；clean从真实Git树317d037d56c78e1afa175ac2df8bb095cf2b0374的archive重新编译并通过140/71、架构、网络550/12/7和旧12CLI。见 `reports/E12/ci-complete.json` 和 `clean.json`，独立阅读门PASS；真实标签由发布清单解析，后续仅补教材与证据。

有限线程、队列和body上限不证明HttpServer服务端慢请求读取有公开deadline；这里只接受回环可信实验。至少一次重投配合稳定收件去重不等于端到端exactly-once，单producer事件身份不扩展成多producer全局ID。独立数据库、公网TLS、跨机部署、MQ及性能扩容均未支持。

本次提交后丢失响应发生在receipt收件窗口，原核心MySQL事务commit后的精确响应丢失实验仍NOT_RUN，不能互换；Linux/macOS、远程CI和公网部署也未执行。

本次保留网络对照作为隔离实验：它真实展示接收进程独立重启和响应丢失代价，尚无收益证据要求默认工厂改成多个服务。E00—E12是一份源码的完整教学演化，不把本地实验边界宣布为终态ERP。
