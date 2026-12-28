# E11：用真实依赖收束单体边界

把领域类移进独立的包之后，怎样证明下一次改动没有悄悄把数据库依赖带回来？

[版本 era-11](https://github.com/NormanShip/FactoryOS/tree/era-11) · [FactoryApplication.java](https://github.com/NormanShip/FactoryOS/blob/era-11/src/main/java/factoryos/application/FactoryApplication.java#L26-L35) · [架构检查](https://github.com/NormanShip/FactoryOS/blob/era-11/tools/verify_architecture.py) · [对比 E10 → E11](https://github.com/NormanShip/FactoryOS/compare/era-10...era-11)

## 当前世界与新需求

同一工厂已运行CLI、两种Web入口、可靠MySQL、历史查询、治理与本地收件。现在需要让规则、应用协调、输入协议和数据所有权可以从依赖图直接读出，也让后续改动不能轻易绕过这些边界。

本课仍保留一个Maven项目、一个进程与同一业务源码，不新增依赖或schema。包的划分必须解决已经存在的依赖矛盾，目录名称不能代替证据。

## 旧方案的具体问题

`reports/E11/baseline-capture.json`实际运行JDK21 jdeps，`baseline-jdeps.txt`显示FactoryOS→FactoryApplication→FactoryReplay→FactoryOS真实类循环。Replay和JdbcRequestService依赖带具体入口装配的FactoryOS，普通应用又通过persistence里的存储契约依赖基础设施。

另一组真实边是governance.DatabaseSnapshotCli→persistence.DatabaseSettings与persistence.JdbcRequestService→governance.AccessPolicy，身份规则包被快照工具卷入基础设施循环。HistoryController还直接持有JdbcHistoryQuery，读取需要的契约归SQL实现。旧行为仍正确，这些变化不以“有循环就已违反库存规则”作为结论。

## 本次最小设计

先行 [CHANGE-DESIGN.md](CHANGE-DESIGN.md) 对应当前实际包/API：

| 包与真实入口 | 当下责任与允许方向 |
|---|---|
| domain.Factory/Inventory/单据 | 数量、引用、库存与状态，普通Java规则 |
| application.Commands/FactoryReplay | 业务命令解释/成功日志恢复，只使用普通模型与应用类型 |
| application.FactoryApplication | 单写者协调，依赖CommandStore port而非具体文件/SQL |
| application.port | CommandExecutor、CommandStore、HistoryReader和StoreException，调用者所需协议 |
| governance | Actor/Role、认证/权限，不含快照或具体数据库 |
| history/events | 保留历史/事件值类型，CommandKind稳定FQN |
| persistence及persistence.events | JDBC/文件具体实现、收件和派送，依赖应用port与规则 |
| operations.DatabaseSnapshotCli | 六表只读运维快照；不进入身份规则包 |
| web/http/FactoryOS | 输入协议与明确装配；Controller消费port，FactoryOS只兼容与CLI装配 |

保留factoryos.FactoryOS这一已发布CLI FQN和公开execute/run等兼容入口；业务解析进入独立Commands，历史回放与JDBC直接使用该应用入口。兼容类的理由是旧JAR manifest、脚本和直接调用契约，不为每个领域类生成转发包装。

`Identifiers.requireValid`、`Pieces.requirePositive`开放为应用解析确实需要的公共验证入口；规则仍只在domain定义。`MigrationTool`保持已公开的`factoryos.persistence.MigrationTool`，架构检查对其精确类名列装配例外，不放宽整个包。四个允许装配类是FactoryOS、WebConfiguration、ServletServer和MigrationTool。

包调整不能拆散原提交边界：可靠请求仍用同一Connection共同确认journal、request_result、request_audit与Outbox；consumer只负责receipt，dispatcher只负责Outbox确认。迁移拥有DDL，快照只读六表，Controller不能随包变化复制业务或开事务。

| 数据 | 实际写入owner | 读取与边界 |
|---|---|---|
| command_journal | JdbcCommandStore或JdbcRequestService | 有序回放、JdbcHistoryQuery只读分页 |
| request_result/request_audit | JdbcRequestService | 精确身份/key、授权与审计同事务 |
| production_outbox | JdbcRequestService插入；OutboxDispatcher仅确认delivered_at | pending有界读取，不能改完工payload |
| production_completion_receipt | JdbcCompletionConsumer | 完整事实与稳定去重，独立提交 |
| schema/Flyway | SchemaBootstrap/MigrationTool与迁移 | REQUIRE_CURRENT只核验，snapshot只读六表 |

## 沿代码走一遍

1. 从 `FactoryOS.main/execute/run` 看manifest、CLI装配与兼容方法，再进入 `application.Commands.executeWithOutcome`，确认解析没有SQL/Servlet装配。
2. 读 `domain.Factory` 与 `Inventory.requireCanIssue/requireCanReceive`、`ProductionTask.complete`，找规则与失败前置检查；只改变包归属，不改变整数件数和状态语义。
3. 读 `application.FactoryReplay.restore`，成功日志唯一解释现在返回Commands，不再创建CLI FactoryOS。
4. 从 `FactoryApplication.execute` 看候选→Commands→CommandStore port，随后读三个应用协议与StoreException，解释每个契约的当前调用者。HistoryReader只声明page，Context通过具体JdbcHistoryQuery Bean关闭它，调用者不承担未需要的资源管理。
5. 看 `HistoryController` 的 `Optional<HistoryReader>` 与 `JdbcHistoryQuery` 实现，对照只有WebConfiguration装配具体SQL；治理纯身份与operations快照分开。
6. 读 `JdbcRequestService.execute` 的同Connection、`persistence.events.JdbcCompletionConsumer.accept` 与 `OutboxDispatcher.dispatchBatch`，用上表定位数据owner，而非按目录拆事务。
7. 最后读 `tools/verify_architecture.py` 的ALLOWED_MODULES/COMPOSITION、dependency_violations、strongly_connected、source_sql_violations与migration_violations；对照保留旧jdeps和真实新图，再读 `test_verify_architecture.py` 中禁止依赖、循环及越界写入负例。

应用协调现在直接读出依赖方向，以下为真实源码：

<!-- code: ../../../src/main/java/factoryos/application/FactoryApplication.java#durable-command -->
```java
/** E03是单写者边界；先验证候选状态，落盘成功后才发布它。 */
@Override
public synchronized String execute(String command) {
    Commands candidate = FactoryReplay.restore(store.load());
    String result = candidate.execute(command);
    if (result.startsWith("OK ")) {
        store.append(command.strip());
    }
    return result;
}
```
<!-- /code -->

V3 Java migration必须保持原包、类、源码及字节码CRC；CommandKind原FQN也保留。Design记录源码SHA256`6709a983a30ba5ef7c06f7f47c5be7bdbd2282033ffb3d0922bb7b3cf3d55909`、原class SHA256`5e32c7e7afdaba2c2e7975bd587eb859f1d72184257f3b60c600aaf2af388dee`及CRC32`1597029548`。`migration-pin-restored.json`已在E10留下的真实恢复库用新构建与REQUIRE_CURRENT核对，原class/实际数据库checksum一致，没有repair或DDL。

## 让一次能编译的改动触发架构检查

假设有人给 `Inventory` 加了一个类型为 `java.sql.Connection` 的私有字段，值固定为 `null`，所有库存计算保持原样。JDK 自带这个类型，编译能通过。库存加减的测试也没有理由读这个字段。要拦住这次改动，需要检查编译后的依赖。

在仓库当前的 `main` 分支上，用 JDK 21 和 Python 即可做对照，不需要连接数据库。Windows 把第一行的 `./mvnw` 换成 `./mvnw.cmd`。

```bash
./mvnw -B compile
python tools/verify_architecture.py
python tools/verify_architecture_mutation.py
```

第一遍检查项目本身。第二遍由脚本把源码和编译产物复制到临时目录，只在副本中加字段，重新编译 `Inventory`，再要求检查器报告从 `factoryos.domain.Inventory` 到 `java.sql.Connection` 的违规依赖。若副本根本没有编译成功，或者只报了另一个错误，实验都会失败。最后核对原文件摘要，确认工作区中的库存类没有变化。

若你正在读 `era-11` 标签，当时的脚本还需要 `target/classpath.txt`，请按下一节的命令生成。当前脚本编译这个领域类只用已有项目类和 JDK。

## 运行与失败实验

旧Golden与failure fixtures继续是行为参照。在私有教学维护/runtime/token环境已配置后运行：

```powershell
. ./tools/java-env.ps1 | Out-Null
./mvnw.cmd -B -Pmysql verify dependency:build-classpath '-Dmdep.outputFile=target/classpath.txt'
pwsh -NoProfile -File run.ps1 -InputFile fixtures/golden-input.txt
python tools/verify_cli.py --jar target/factoryos-0.1.0.jar --workflow
python tools/verify_events_process.py --seed
python tools/verify_architecture.py
python -m unittest discover -s tools -p test_verify_architecture.py
python tools/verify_architecture_mutation.py
```

events过程须自有空合成测试工厂，完整MySQL回归清理后再执行；已确认世界不能再次seed固定ID。如直接运行 `pwsh -NoProfile -File run.ps1 -InputFile fixtures/failures-input.txt`，整批返回1是预期业务拒绝；CLI验收器检查stdout与最后库存，不能把退出1误判为未保存失败前合法命令。

治理HTTP在上述事件样例完成的教学测试库、三个私有token及独立runtime环境已配置后执行；只在本次服务进程把runtime凭据映射为FACTORYOS_JDBC变量，不覆盖维护凭据文件。下面两个命令各启动新JVM，只认证读取已确认的80/10和历史，完整新世界角色/拒绝矩阵由69项IT中的治理测试证明：

```powershell
python tools/verify_server_process.py --boot --jar target/factoryos-0.1.0-web.jar --server-arg=--factoryos.store=governed-mysql --http-check tools/verify_governed_http.py --inspect-only
python tools/verify_server_process.py --boot --jar target/factoryos-0.1.0-web.jar --server-arg=--factoryos.store=governed-mysql --http-check tools/verify_governed_http.py --inspect-only
$factoryClasspath = 'target/classes;' + (Get-Content -Raw target/classpath.txt).Trim()
java '-Dfile.encoding=UTF-8' -cp $factoryClasspath tools/MigrationPinProbe.java
```

最后一条只允许已配置的factoryos_teaching_test或factoryos_restore_test，读取当前schema及V3checksum；此处不会迁移空库。无需数据库的架构复现先编译，再运行 `verify_architecture.py`。运行 `python tools/verify_architecture.py --baseline --jdeps-input reports/E11/baseline-jdeps-utf8.txt --report .tools/e11-baseline-review.json` 对保留旧图检查，新矩阵拒绝旧布局是预期退出1。它不读取正在改变的源码SQL，不能把旧图报告的违规数量都解释为旧业务错误。

正常样例仍100原料→80/10；失败输入整批退出1但状态按原契约保持，验收器捕获并断言。架构负例与故障实验必须隔离，不能为了教学把禁止边或故意错误放进默认主线。

## 练习与参考

[EXERCISES.md](EXERCISES.md)要求复述旧循环、契约方向、SQL owner与迁移约束；[SOLUTIONS.md](SOLUTIONS.md)给Design、实际源码与真实图依据。静态结构检查不能替代业务与真实数据库回归。

## Change Design 与下一步

先行设计见 [CHANGE-DESIGN.md](CHANGE-DESIGN.md)，独立审查见 [REVIEW.md](REVIEW.md)，版本基线与验证说明见 [版本演进与验证基线](../../02-架构思考与附录/03-版本演进与验证基线.md)。已执行mysql、CLI14、事件新进程、两个治理inspect新进程、恢复库V3 pin及六表拒绝覆盖guard。architecture-current及detail实际51个生产顶层类、1056原始依赖、26条声明SQL，类与包的非平凡SCC均为空；tooling实际46项通过，其中19项架构正反例。architecture-mutation在隔离副本给Inventory增加完全限定java.sql.Connection字段，严格真实编译成功后，真实jdeps明确拒绝禁止边并确认默认源码hash不变。出版、clean及标签由最终报告记录。

`architecture-initial-fail.json`保留checker把业务动作字符串create误当SQL的真实失败；修为带语句结构的识别并加入回归，不修改业务来迁就工具。jdeps读取编译后的限定名与同包依赖，合并嵌套类时保留原始边，不靠删除边消除循环。SQL检查按当前字面量/常量及拼接规则校验表、写入列和有限schema，唯一动态SELECT例外是六表快照的白名单标识符路径。它不是完整Java数据流或SQL语法分析器；反射、运行插件、框架内部和进程安全隔离仍不由此证明。

包级边界不是JVM强隔离，静态工具有明确解析盲区；仍是一份单体、合作锁与完整日志回放。只有E12隔离实验才对照某个真实本地边界和网络故障成本，默认入口不会因此自动拆成多个服务。
