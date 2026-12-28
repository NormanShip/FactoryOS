# E03：让工厂事实跨越进程寿命

工厂算出了完工后的库存，写文件时却失败了。下一次查询应该看到哪一份库存？重启之后呢？

[版本 era-03](https://github.com/NormanShip/FactoryOS/tree/era-03) · [FactoryApplication.java](https://github.com/NormanShip/FactoryOS/blob/era-03/src/main/java/factoryos/FactoryApplication.java#L26-L34) · [存储测试](https://github.com/NormanShip/FactoryOS/blob/era-03/src/test/java/factoryos/persistence/StoreContractTest.java) · [对比 E02 → E03](https://github.com/NormanShip/FactoryOS/compare/era-02...era-03)

## 当前世界与新需求

工厂仍采购100块 `WOOD-BOARD`，生产10件 `SHELF`，每件耗2块木板，最终余额80与10。E02 中这组事实只能活在一个进程里。本课要求成功操作经过保存后，另一个应用或新进程还能查询原余额和单据状态。

| 现实动作 | 当前模型事实 | 保存内容 |
|---|---|---|
| 登记原料与成品 | 两份初始余额为0 | 两条成功创建命令 |
| 采购100并收货 | 采购状态 `RECEIVED`，木板100 | 创建与收货命令 |
| 生产10件并完工 | 木板80、货架10、任务 `COMPLETED` | 创建与完工命令 |
| 查询或被拒绝的动作 | 不产生新业务事实 | 不追加命令 |

原 Golden Path 包含查询，但只保存6条成功变更命令。存储层不把查询输出作为库存事实，也不保存错误命令。无参数运行仍是内存命令行；选择 `-StateFile` 或 `-MySql` 才进入相应持久化边界。

## 旧方案的具体问题

只保存内存对象不能跨越进程退出；把异常吞掉并创建空仓库又会把数据损坏伪装成初始状态。文件子课先解决明确格式、恢复、单写者和整次替换，让错误在存储边界出现。

文件每次追加重写完整快照，查询记录顺序也需要解析文本。随后用同一有序命令契约替换为 MySQL 表：一条命令一次参数化 INSERT，SQL 可以定位顺序与内容。这个变化提供可诊断的持久存储，没有建立完整 ERP 关系模型；领域余额仍需重放历史。本课不以数据库存在为理由提前宣称事务并发已解决。

## 本次最小设计

| 实际位置 | 当前责任 | 保证边界 |
|---|---|---|
| `FactoryOS` | 命令格式、业务输出、入口选择 | 继续使用原单据与库存规则 |
| `FactoryApplication` | 恢复候选工厂、执行业务、确认保存后返回 | 业务拒绝不写日志；存储失败不报告成功 |
| `CommandStore` | 有序成功命令的存储契约 | 不解释库存或单据规则 |
| `MemoryCommandStore` | 同契约的进程内基准实现 | 退出后不保留事实 |
| `FileCommandStore` | UTF-8版本文件、写者锁、原子快照替换 | 单写者；不承诺断电后的目录项耐久性 |
| `JdbcCommandStore` | Flyway迁移、会话锁、有序SELECT和参数化INSERT | 一个数据库写者；不是E07并发事务模型 |
| `DatabaseSettings` | 回环教学库配置校验 | 缺配置明确失败，不内置口令 |

文件头是 `FACTORYOS-COMMANDS 1`，文件最大8 MiB，每条命令为不超过512字符的非空单行。缺失文件是新工厂；已有但空、损坏、非法UTF-8或缺少完整末行的文件必须失败。写入先创建 `.pending`，强制数据后以原子移动替换；未知残留不得自动覆盖。旁边 `.lock` 文件的存在不等于仍有写者，实际 `FileLock` 的所有者决定独占。

MySQL JDBC 9.4.0、Flyway 11.20.0及其MySQL支持固定在POM。`V1__command_journal.sql` 保存序号和命令文本。专用连接通过有限等待的 `GET_LOCK` 持有数据库写者权直到关闭，第二个应用明确拒绝。领域对象没有JDBC或Flyway依赖。

## 沿代码走一遍

1. 从 `src/main/java/factoryos/FactoryOS.java#main` 进入 `--file` 或 `--mysql` 分支，再看 `runCommands` 如何分别输出业务拒绝和 `ERROR STORAGE`。
2. 在 `FactoryApplication.execute` 设置断点：`store.load` → 恢复候选工厂 → `candidate.execute` → 成功变更才 `append` → 返回。每次重放的候选不是另一个持久事实源。
3. 沿 `FactoryOS` 到 `PurchaseOrder.receive` 或 `ProductionTask.complete`。数量、重复动作、两份库存的拒绝保护仍由原普通对象负责。
4. 看 `FileCommandStore.load` 的严格解码与版本边界；再看 `append` 的 `CREATE_NEW`、`force`、`ATOMIC_MOVE`，区分已提交文件和待调查残留。
5. 看 `JdbcCommandStore` 的迁移、锁连接、有序读取与参数化插入。关连接会释放会话锁；构造失败也必须关闭已打开的连接。
6. 看 `StoreContractTest.assertGoldenFixture` 与 `assertFailureFixture`，确认三种存储使用同一输出和拒绝后状态断言；真实MySQL从 `StoreContractIT` 调用它们。再看 `FileCommandStoreTest.realFileLockRejectsAnotherJvmAndAllowsItAfterClose`，证据来自真实另一JVM。

下面是应用协调的实际源码区域。查询没有进入追加分支，保存失败也不会走到成功返回：

<!-- code: ../../../src/main/java/factoryos/FactoryApplication.java#durable-command -->
```java
/** E03是单写者边界；先验证候选状态，落盘成功后才发布它。 */
public synchronized String execute(String command) {
    FactoryOS candidate = restore(store.load());
    String result = candidate.execute(command);
    if (result.startsWith("OK ")) {
        store.append(command.strip());
    }
    return result;
}
```
<!-- /code -->

## 运行与失败实验

在根目录创建属于这次演示的全新临时目录。不要在已有业务文件上重复初始化，也不要为让样例通过而删除旧文件：

```powershell
. ./tools/java-env.ps1 | Out-Null
./mvnw.cmd -B verify
$demoDirectory = Join-Path ([System.IO.Path]::GetTempPath()) ('factoryos-e03-' + [guid]::NewGuid())
New-Item -ItemType Directory -Path $demoDirectory | Out-Null
$demoState = Join-Path $demoDirectory 'factory.commands'
pwsh -NoProfile -File run.ps1 -StateFile $demoState -InputFile fixtures/golden-input.txt
pwsh -NoProfile -File run.ps1 -StateFile $demoState -InputFile book/01-系统演化/E03-持久化/examples/restart-input.txt
```

第一次结果与 `fixtures/golden-output.txt` 相同。第二个进程只执行 [四条查询](examples/restart-input.txt)，对照[重启后的输出](examples/restart-output.txt)，应看到木板 80 块、货架 10 件、采购已收货、生产已完成。再次执行初始化命令会因为重复 ID 被拒绝。查询不会新增日志。

用另一个全新临时文件演示损坏：

```powershell
$corruptState = Join-Path $demoDirectory 'corrupt.commands'
[System.IO.File]::WriteAllText($corruptState, "broken`n", [System.Text.UTF8Encoding]::new($false))
pwsh -NoProfile -File run.ps1 -StateFile $corruptState -InputFile book/01-系统演化/E03-持久化/examples/restart-input.txt
```

预期输出 `ERROR STORAGE`，退出1，损坏文件保持原样。自动测试另以真实目录占据 `.pending` 路径造成写入失败，并同时检查已提交字节、库存和采购状态；未知残留只供人工调查，默认入口不自动清理它。

真实数据库验证与纯Java验证分开。测试只允许显式选择 `factoryos_teaching_test`；`-Pmysql` 缺配置会失败，不会跳过后变绿：

```powershell
. ./tools/java-env.ps1 | Out-Null
# 本交付机器的项目本地隔离MySQL环境；其他机器配置自己的教学实例。
. ./.tools/mysql-env.ps1
./mvnw.cmd -B -Pmysql verify
pwsh -NoProfile -File run.ps1 -MySql -InputFile fixtures/golden-input.txt
pwsh -NoProfile -File run.ps1 -MySql -InputFile book/01-系统演化/E03-持久化/examples/restart-input.txt
```

`.tools` 是本机工具和凭据目录，受Git忽略，不属于发布源码；在其他机器需提供 `FACTORYOS_JDBC_URL`、`FACTORYOS_JDBC_USER`、`FACTORYOS_JDBC_PASSWORD` 与测试用 `FACTORYOS_TEST_JDBC_URL`。CLI的演示库必须是专用空合成库，不能在已有业务库重复执行初始化。集成测试的清理只能针对明确的测试库。文件故障、数据库故障与业务拒绝是不同出口；INSERT响应丢失可能使提交结果未知，应重开查询诊断，不能直接重试并声称毫无影响。

## 练习与参考

[EXERCISES.md](EXERCISES.md) 要求预测哪些命令会保存、追踪拒绝后状态、诊断一个损坏文件，并区分会话锁与并发事务的结论。[SOLUTIONS.md](SOLUTIONS.md) 指向真实测试和机制，不以Mock结果替代数据库证据。

练习使用全新临时目录与合成数据。源码规则没有因为存储替换改变；存储边界新增的代价是日志重放、格式演进、文件资源所有权以及数据库连接、迁移和运行条件。

## Change Design 与下一步

范围由 [CHANGE-DESIGN.md](CHANGE-DESIGN.md) 约束，独立实读见 [REVIEW.md](REVIEW.md)。`reports/E03/mysql.json` 与 `mysql.txt` 记录实际 Wrapper `-Pmysql verify` 退出0：51项单元测试与6项真实MySQL集成测试，Failures、Errors、Skipped均为0；其中单元测试包含独立CLI进程恢复、重复动作拒绝、损坏文件和构造失败释放锁。`reports/E03/cli.json` 与 `cli.txt` 记录原12项新JVM CLI场景全部通过。教材引用与干净发布目录验证另由 `reports/E03/` 的出版和发布记录核对，文件检查不代替数据库检查。

下一阶段E04从真实HTTP客户端触发同一应用契约，保留CLI与普通业务对象。当前E03没有HTTP服务器、多写者并发保证、请求幂等、完整关系库存模型或高规模性能承诺。
