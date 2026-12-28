# E07：最新事实、事务与请求重试一起决定结果

仓库只有 10 块木板，两个人分别来领 8 块和 7 块。即使最后的余额没有变成负数，能断定仓库没有超发吗？

[版本 era-07](https://github.com/NormanShip/FactoryOS/tree/era-07) · [JdbcRequestService.java](https://github.com/NormanShip/FactoryOS/blob/era-07/src/main/java/factoryos/persistence/JdbcRequestService.java#L52-L110) · [并发测试](https://github.com/NormanShip/FactoryOS/blob/era-07/src/test/java/factoryos/persistence/JdbcRequestServiceIT.java) · [对比 E06 → E07](https://github.com/NormanShip/FactoryOS/compare/era-06...era-07)

## 当前世界与新需求

从10件原料同时领8和7，只能允许一笔成功；最后余额必须2或3，已成功领料总量也必须不超过10。请求收货已经提交但调用者准备重试时，需要返回第一次的结果，而不是再次增加库存或仅给“已经收过”的不同答复。

本课正常样例 `fixtures/requests-input.txt`在创建、收货与完工处重复同key同命令，重复行仍返回原OK，最终80/10。失败样例 `requests-failures-input.txt`将同key换成另一个命令，必须STATE_CONFLICT，非法key也拒绝；WOOD仍0，METAL不存在。

## 旧方案的具体问题

E06的JdbcCommandStore从打开到关闭持有合作会话锁，第二写者拒绝是正确的单写者边界。它没有承诺独立请求多连接协作或调用者请求key；不能为演化故事宣称旧默认入口已经超发。

两个隔离数据库实验说明新问题。`isolatedUncoordinatedExperimentAcceptsFifteenWhileBalanceStillLooksValid`让两连接都读10，再各自写余额并记录成功量，余额仍2或3却共同接受15。`isolatedAutocommitExperimentCannotUndoItsFirstWriteAfterSecondWriteFails`让第一条journal在autocommit中成功，第二条结果写入被真实trigger拒绝，事后rollback不能撤回第一条。故意缺协调/事务只存在教学测试库实验中，正常入口没有这些错误。

## 本次最小设计

| 实际位置 | 责任 | 边界 |
|---|---|---|
| CommandExecutor | 两个已有执行方式的统一入口 | 旧实现显式拒绝带key调用 |
| CommandRequest | key与命令的运行时验证 | key为1..64 ASCII、区分大小写；命令单行、Unicode、至多512字符 |
| RequestResult | 已确认成功或业务拒绝 | 存储故障不是确认结果 |
| JdbcRequestService | 每请求连接、合作锁、事务及原结果 | 先锁后建立快照；SQL有界等待 |
| FactoryReplay | 成功日志恢复的唯一规则入口 | 查询或拒绝不能冒充历史变更 |
| V2请求结果表 | key唯一、结果形状与保存事实 | 与成功journal同事务；InnoDB |

新请求建立独立连接并取得与旧JdbcCommandStore同名的GET_LOCK。锁成功后才开启事务，先查key；没有原结果才读取最新日志、重建普通对象、执行规则、写成功变更及结果，然后commit。finally释放会话锁，连接由try资源关闭。业务状态继续由原对象决定，没有在SQL层重写审批、质检或数量规则。

| 请求情况 | 返回与事实 |
|---|---|
| 同key、同命令 | 原成功或原业务拒绝，不重复变更 |
| 同key、不同命令 | STATE_CONFLICT，原绑定不变 |
| 新key、可预期业务拒绝 | 保存原拒绝；没有成功journal |
| 同key的查询重试 | 原查询结果，可能不同于现在世界 |
| 存储失败 | 不确认为业务成功；已开始事务尝试回滚 |
| 未提供key | 分配新UUID；调用者没有同key重试保证 |

CommandRequest只strip首尾空白，不合并内部空白；`stock WOOD`与`stock  WOOD`对同key是不同文本。数据库key为ascii_bin，命令为utf8mb4二进制排序，Java也精确比较。默认connectTimeout=2000毫秒、socketTimeout=8000毫秒，GET_LOCK等待2秒，每条SQLquery timeout5秒；配置不能改成无限等待。

## 沿代码走一遍

1. 读 `FactoryOS.main/executeRequestLine` 和 `WebConfiguration.factoryApplication`，明确可靠模式是显式选择；普通命令生成新UUID，CLI的request前缀或HTTP的Idempotency-Key才保存调用者key。
2. 读 `CommandRequest` 的规范化，再读 `RequestResult.valueOrThrow`。结果保存了当时答复，业务拒绝与SQL失败有不同类型。
3. 从 `JdbcRequestService.execute(CommandRequest)` 由上到下读锁、事务、查原结果、最新回放、两类写入和commit，再看rollback、releaseLock以及资源关闭。
4. 读 `FactoryReplay.restore` 与原 `ProductionTask.issue/complete`，确认可靠性协调复用了同一规则。
5. 读 `JdbcRequestServiceIT.independentConnectionsCanIssueEightOrSevenButNeverBothFromTen`，核对恰好一个成功、成功量、两库存、任务状态、journal和请求结果；再读trigger失败回滚与同key并发/重开测试。
6. 看两个隔离坏例与 `oldLifecycleWriterAndNewRequestsUseTheSameBoundedLock`，区分反例、正确实现和兼容锁边界。最后看 `ReliableHttpIT` 的真实Servlet/Boot数据库请求对照、并发网络与独立CLI进程恢复。

回放还独立验证日志行格式：CR/LF、空行、过长和非法Unicode不能因命令按空白拆分而变成合法历史。`corruptMultilineHistoryCannotBecomeAValidNewRequest`把多行伪命令真实插入教学数据库，可靠请求必须拒绝且不写结果。

可靠请求主流程来自真实源码，异常与资源释放也是保证的一部分：

<!-- code: ../../../src/main/java/factoryos/persistence/JdbcRequestService.java#reliable-request -->
```java
/** 先取得锁，再建立读取快照；等待锁之前不得读取旧工厂事实。 */
public RequestResult execute(CommandRequest request) {
    Objects.requireNonNull(request, "request");
    if (closed) {
        throw new StoreException("request service is closed");
    }
    try (Connection connection = DriverManager.getConnection(
            settings.url(), settings.user(), settings.password())) {
        boolean locked = false;
        boolean transaction = false;
        boolean committing = false;
        RuntimeException operationFailure = null;
        try {
            acquireLock(connection);
            locked = true;
            connection.setAutoCommit(false);
            transaction = true;
            RequestResult result = savedResult(connection, request);
            if (result == null) {
                FactoryOS factory = FactoryReplay.restore(loadCommands(connection));
                result = decide(factory, request.command());
                if (result.code() == null && result.result().startsWith("OK ")) {
                    appendCommand(connection, request.command());
                }
                saveResult(connection, request, result);
            }
            committing = true;
            connection.commit();
            return result;
        } catch (SQLException sqlFailure) {
            rollback(connection, transaction, sqlFailure);
            operationFailure = new StoreException(committing
                    ? "cannot confirm request commit; retry with the same request key"
                    : "cannot execute database request", sqlFailure);
            throw operationFailure;
        } catch (RuntimeException failure) {
            rollback(connection, transaction, failure);
            operationFailure = failure;
            throw failure;
        } finally {
            if (locked) {
                try {
                    releaseLock(connection);
                } catch (SQLException cleanupFailure) {
                    if (operationFailure != null) {
                        operationFailure.addSuppressed(cleanupFailure);
                    } else {
                        throw new StoreException(
                                "cannot confirm request cleanup; retry with the same request key",
                                cleanupFailure);
                    }
                }
            }
        }
    } catch (SQLException connectionFailure) {
        throw new StoreException("database request connection failed; retry with the same request key",
                connectionFailure);
    }
}
```
<!-- /code -->

## 为什么不能等到写日志时再加锁

设想把 `acquireLock` 推迟到写入前，仍让每个请求在同一笔事务里保存命令和结果。这样能缩短持锁时间。代价是什么？

沿用 `JdbcRequestServiceIT.seedApprovedTasks` 的工厂。仓库里有 10 块木板，任务 T8 和 T7 都已批准。批准时没有预留木板，领料时才检查余额。假设两位领料员都先读完了同一段历史。

| 时刻 | 请求 `ISSUE-8` | 请求 `ISSUE-7` |
|---|---|---|
| 各自回放 | 看见 10 块 | 也看见 10 块 |
| 各自执行 `ProductionTask.issue` | 领 8 块，本地剩 2 块 | 领 7 块，本地剩 3 块 |
| 轮到写入 | 先取得锁，记下 T8 领料成功并提交 | 等待锁 |
| 锁已交接 | 释放锁 | 沿用刚才的判断，记下 T7 领料成功并提交 |

两个请求键不同，`request_result` 的主键允许它们各占一行。两次写入也确实排了队。问题出在下一个新请求。它调用 `FactoryReplay.restore`，读到 T8 领完只剩 2 块，再执行 T7 时就会遭到拒绝。成功日志里出现一条无法执行的命令，恢复过程因此抛出 `StoreException`。

这里要分清两个反例。前面的隔离实验把余额直接写回一行，后写的数字会盖住先写的数字。这里推演的是追加日志，两条记录都保留了，却无法按顺序重现两次成功。只检查“有没有丢记录”会漏掉后一种错误。

实际的 `JdbcRequestService.execute` 把读取、判断和提交都放在同一把合作锁内。若 T8 先提交，T7 随后读到 2 块，得到 `INSUFFICIENT_STOCK`，任务仍为 `APPROVED`。这两次请求合计新增一条成功命令和两条请求结果。代价也由此可见，后一个请求要等前一个请求回放完历史、作出决定并提交，才能取得锁。

## 运行与失败实验

先运行旧回归，再运行真实数据库验收；本机配置只属于自有回环教学实例，其他机器准备自己的配置：

```powershell
. ./tools/java-env.ps1 | Out-Null
./mvnw.cmd -B verify
. ./.tools/mysql-env.ps1
./mvnw.cmd -B -Pmysql verify
python tools/verify_cli.py --jar target/factoryos-0.1.0.jar --workflow
python tools/verify_server_process.py --boot --jar target/factoryos-0.1.0-web.jar --workflow
```

真实IT只清理明确的 `factoryos_teaching_test` 库；不将普通教学库或已有业务库作为实验目标。独立连接、latch/barrier与有限Future等待由测试控制，没有固定sleep伪装并发证据。trigger只在该测试库注入并在finally/afterEach清理。

在自己准备的空合成工厂数据库中，可靠CLI正常与失败路线分别为：

```powershell
pwsh -NoProfile -File run.ps1 -ReliableMySql -InputFile fixtures/requests-input.txt
pwsh -NoProfile -File run.ps1 -ReliableMySql -InputFile fixtures/requests-failures-input.txt
```

两fixture要求各自新世界，不能在已有数据上拿重复ID失败冒充预期结果。正常批次重复R-P-RECEIVE/R-T-COMPLETE仍返回原OK；失败批次退出1，后续查询证明WOOD为0、METAL不存在。无request前缀的查询每次是新请求，能看到现在余额。

Boot用 `java -jar target/factoryos-0.1.0-web.jar --server.port=8080 --factoryos.store=reliable-mysql` 启动；数据库地址默认环境，也可显式 `--factoryos.jdbc-url=LOOPBACK-TEACHING-URL`，口令仍来自环境。空合成世界中可在另一终端发送同一key两次：

```powershell
$headers = @{ 'Idempotency-Key' = 'HTTP-WOOD' }
$body = '{"command":"material add WOOD RAW"}'
Invoke-RestMethod http://127.0.0.1:8080/commands -Method Post -Headers $headers -ContentType 'application/json; charset=UTF-8' -Body $body
Invoke-RestMethod http://127.0.0.1:8080/commands -Method Post -Headers $headers -ContentType 'application/json; charset=UTF-8' -Body $body
```

两次都返回原OK；同key改成 `material add METAL RAW` 必须409，METAL仍不存在。旧memory/file/mysql收到明确key返回400“不支持”，多个Idempotency-Key Header变更前拒绝，不默默挑选或忽略。完整网络/独立进程事实以真实IT及阶段报告核对。

自动新JVM路线为 `python tools/verify_server_process.py --boot --jar target/factoryos-0.1.0-web.jar --server-arg=--factoryos.store=reliable-mysql --requests`；检查器从requests fixture提取真实key与命令。同key重试可在原世界执行并取得原结果；另加 `--inspect-only` 仅查询重启后的80/10与两单据状态。它要求明确自有教学数据库，不替调用者清理已有数据。

## 练习与参考

[练习](EXERCISES.md)从余额、任务状态和请求结果追查超发、回滚与重试，最后用两份独立的工厂重现旧判断如何破坏回放。[参考解析](SOLUTIONS.md)给出对应的测试。对象实验能验证一段历史是否自洽，两个连接如何等待和提交仍要看真实数据库实验。

## Change Design 与下一步

先行范围见 [CHANGE-DESIGN.md](CHANGE-DESIGN.md)，实读见 [REVIEW.md](REVIEW.md)。`reports/E07/mysql-final.json/txt`实际通过105单元和25项真实MySQL集成（8原store、13可靠请求、4实际HTTP/CLI），Failures、Errors、Skipped均0。`reliable-script.json/txt`实际运行pwsh脚本可靠CLI，重复key仍原OK及80/10；`web-requests.json/txt`实际Boot Web JAR读取相同key取得原结果、无key重复动作拒绝；`web-restart.json/txt`另一JVM查询恢复80/10与单据状态，原workflow的14CLI场景也通过。`clean.json/txt`从真实Git archive重新构建并执行105单元、25MySQL及旧12CLI通过，`book.json/txt`核对8课/40文档/8源码块；最终标签另核对发布证据，未执行项保持NOT_RUN。

合作锁串行化请求，不保护绕过它的直接SQL写者。commit或清理阶段失去响应时调用者可能未知结果，明确同key重试查询原结果；未提供key时没有这种重试保证。真实网络断线恰好发生在commit后的故障实验若未运行，不声明已通过。关闭service阻止新调用，已开始请求自行释放连接完成。

当前仍是有序命令日志模型，没有关系库存全模型、跨库/外部服务事务或高吞吐结论。每个新请求可能加载并回放全部成功历史，查询结果表也增长。E08先用固定数据、执行计划和多次测量确认哪条读取路径值得改变，再讨论索引与分页。
