# E06：让单据决定审批、领料与质检的先后

一批货架领了 20 块木板，质检失败后返工。返工要再扣一次料吗？什么时候才允许成品入库？

[版本 era-06](https://github.com/NormanShip/FactoryOS/tree/era-06) · [ProductionTask.java](https://github.com/NormanShip/FactoryOS/blob/era-06/src/main/java/factoryos/ProductionTask.java#L53-L74) · [流程测试](https://github.com/NormanShip/FactoryOS/blob/era-06/src/test/java/factoryos/WorkflowRulesTest.java) · [对比 E05 → E06](https://github.com/NormanShip/FactoryOS/compare/era-05...era-06)

## 当前世界与新需求

采购100块木板、生产10件货架的数量已经正确，但OPEN单据只有收货或完工，无法表达“先批准、再领料、质检合格才入成品”。本课把这些业务动作放到具体单据对象，允许和禁止的状态由同一规则决定。

受控正常样例见 `fixtures/workflow-input.txt`：PC-100审批后收货；TC-10审批后领20块木板，原料80、成品0；质检FAIL后返工、重新PASS，库存仍80/0；最后完工成为80/10。随后两张取消单不改库存。失败样例见 `workflow-failures-input.txt`，它先保留旧Golden，再验证受控TC-5的拒绝和正确完工，最后是70/15；整批退出1，不能把整批中成功动作也当作没有发生。

## 旧方案的具体问题

旧 `ProductionTask.complete` 同时扣料和增加成品，未领料或未质检没有独立状态可拒绝。在Controller添加检查会使CLI绕开规则，换一个入口就改变业务。

把所有旧创建命令直接改为DRAFT也会破坏已有日志：旧日志没有approve或quality，恢复时无法继续收货、完工。本次增加明确尾词 `controlled` 选择新流程；没有尾词仍创建OPEN，旧日志与输出继续成立。OPEN是已发布简化流程的兼容边界，没有自动审批或质检事实。

`reports/E06/baseline-workflow.json/txt`保存真实新需求反例：尚未重建的E05 CLI JAR通过旧12场景，却拒绝controlled和新动作，新增两个workflow场景失败。运行的是已构建E05产物，其SHA256为 `FBE593138024A90EE93B6F351556E21EAD0A377D67B0C986B41B109778EBEB1E`；记录的工作树源码哈希不能冒充该JAR来源。这说明旧版本未支持新需求，不代表旧默认入口错误。

## 本次最小设计

采购和生产各自有普通enum与具体方法，不引入通用工作流引擎。采购转换如下，其他状态调用同一动作均拒绝：

| 动作 | 允许的原状态 | 新状态 | 库存效果 |
|---|---|---|---|
| approve | DRAFT | APPROVED | 无 |
| receive | APPROVED；兼容OPEN | RECEIVED | 只收入指定原料 |
| cancel | DRAFT、APPROVED | CANCELLED | 无 |

生产转换如下；返工使用此前已领取的原料：

| 动作 | 允许的原状态 | 新状态 | 库存效果 |
|---|---|---|---|
| approve | DRAFT | APPROVED | 无；不预留原料 |
| issue | APPROVED | ISSUED | 扣全部所需原料一次 |
| quality PASS | ISSUED | QUALITY_PASSED | 无 |
| quality FAIL | ISSUED | QUALITY_FAILED | 无 |
| rework | QUALITY_FAILED | ISSUED | 无；不再次领料 |
| complete | QUALITY_PASSED | COMPLETED | 只增加成品 |
| complete | 兼容OPEN | COMPLETED | 保留旧先检查双库存再扣料/入成品 |
| cancel | DRAFT、APPROVED | CANCELLED | 无 |

单据拥有状态和副作用顺序，Inventory拥有数量/余额/容量，Factory连接已管理对象及验证ID。命令入口解析动作，HTTP继续调用同一对象规则。issue成功是先前已经提交的业务事实，后续质检FAIL或成品入库溢出不虚构退料；溢出拒绝保持QUALITY_PASSED及原料已扣状态。

## 沿代码走一遍

1. 从 `FactoryOS.execute` 到 `purchaseCommand`、`productionCommand`、`controlledCreation`，观察尾词大小写与参数数目如何验证，状态字符串怎样来自对象而非入口猜测。
2. 看 `Factory.createControlledPurchase/createControlledProduction`：引用和数量验证完成后才注册，失败不留下目录条目。
3. 看 `PurchaseOrder.controlled/approve/receive/cancel`：所有创建和动作进入同一个状态字段，没有任意setter。
4. 读 `ProductionTask.issue/recordQuality/rework`，再读 `complete` 的新旧分支；明确每份库存是在何时变化。
5. 看 `WorkflowRulesTest` 的状态枚举循环与 `rejectProduction/rejectPurchase`，允许动作核对效果，禁止动作核对全部关联事实。再读原料不足、成品溢出与多次返工测试。
6. 看 `StoreContractTest.assertWorkflowFixture` 的成功日志精确对照、`controlledFactsSurviveIndependentCliProcesses`，以及 `StoreContractIT.controlledMysqlWorkflowRestoresStocksAndCompletedStates`。最后读 `BootContractTest.controlledWorkflowAndRefusalsMatchServletAndCli`，两种真实HTTP入口接收相同正常与失败fixture。

领料、质检与返工段来自实际源码：

<!-- code: ../../../src/main/java/factoryos/ProductionTask.java#controlled-production -->
```java
/** 批准后领取一次全部原料；原料不足时保留APPROVED与所有库存。 */
public void issue() {
    requireStatus(Status.APPROVED, "issue");
    raw.issue(requiredRaw);
    status = Status.ISSUED;
}

/** 只对已领料任务记录整批PASS或FAIL；不改变库存。 */
public void recordQuality(QualityResult result) {
    if (result == null) {
        throw new FactoryException(FactoryException.Code.INVALID_INPUT,
                "quality result must be PASS or FAIL");
    }
    requireStatus(Status.ISSUED, "record quality");
    status = result == QualityResult.PASS ? Status.QUALITY_PASSED : Status.QUALITY_FAILED;
}

/** 失败批次重新进入待质检状态；沿用已领原料，不重复扣料。 */
public void rework() {
    requireStatus(Status.QUALITY_FAILED, "rework");
    status = Status.ISSUED;
}
```
<!-- /code -->

## 运行与失败实验

根目录先构建新产物，再运行同一组真实样例；旧12CLI和新增两个workflow各用新JVM：

```powershell
. ./tools/java-env.ps1 | Out-Null
./mvnw.cmd -B verify
pwsh -NoProfile -File run.ps1 -InputFile fixtures/workflow-input.txt
pwsh -NoProfile -File run.ps1 -InputFile fixtures/workflow-failures-input.txt
python tools/verify_cli.py --jar target/factoryos-0.1.0.jar --workflow
python tools/verify_server_process.py --boot --jar target/factoryos-0.1.0-web.jar --workflow
```

失败fixture的程序退出1是预期拒绝，检查器本身在逐项断言通过后退出0。HTTP检查器增加 `--workflow` 选择受控正常Golden并在完成后重复收货/完工；完整状态拒绝fixture由真实Boot/Servlet JUnit对照执行，不能把Golden网络运行当作每个拒绝分支的证明。

手工入口用 `pwsh -NoProfile -File serve.ps1 -Boot -Port 8080`，另一个终端执行 `python tools/verify_http.py --base-url http://127.0.0.1:8080 --workflow`。必须是新空工厂，已有ID的持久化世界应使用查询；不要重复初始化。

文件新进程恢复使用全新自有路径：

```powershell
$demoDirectory = Join-Path ([System.IO.Path]::GetTempPath()) ('factoryos-e06-' + [guid]::NewGuid())
New-Item -ItemType Directory -Path $demoDirectory | Out-Null
$workflowState = Join-Path $demoDirectory 'workflow.commands'
pwsh -NoProfile -File run.ps1 -StateFile $workflowState -InputFile fixtures/workflow-input.txt
@('stock WOOD-BOARD', 'stock SHELF', 'purchase show PC-100', 'production show TC-10') |
    pwsh -NoProfile -File run.ps1 -StateFile $workflowState

. ./.tools/mysql-env.ps1
./mvnw.cmd -B -Pmysql verify
```

恢复应查询80/10与RECEIVED/COMPLETED；日志只保存成功变更，查询及业务拒绝不追加。数据库集成必须在真实教学测试库上执行，内存或文件测试不能替代它。默认服务仍回环、合成数据与单写者持久化，不因状态增多而获得并发事务保证。

## 练习与参考

[EXERCISES.md](EXERCISES.md)要求预测返工、取消和入库溢出后的全部事实，追踪兼容日志，以及辨认正确的迁移与并发证据。[SOLUTIONS.md](SOLUTIONS.md)给出实际符号与推导。先手算状态/库存，再读测试断言，避免只记状态名。

## Change Design 与下一步

先行范围见 [CHANGE-DESIGN.md](CHANGE-DESIGN.md)，逐项实读见 [REVIEW.md](REVIEW.md)。`reports/E06/mysql.json/txt`实际通过96项单元（含18项状态矩阵/边界测试与真实HTTP对照）和8项MySQL集成，Failures、Errors、Skipped均为0；`cli-workflow.json/txt`实际通过旧12加新2共14项独立JVM；`web-workflow.json/txt`实际运行Boot Web JAR与受控HTTP Golden、重复拒绝、最后80/10。`clean.json/txt`实际从Git archive重新构建并通过96单元、8MySQL与旧12CLI，文件恢复加强版TC-5/取消单查询已执行。`book.json/txt`核对7课/35文档/7源码块，`tooling-final.json/txt`实际27工具回归通过，最终标签另核对发布报告。

当前没有真实审批人员权限、部分收货、多个BOM原料、领料后取消/退料/报废，也没有测量合格率；PASS/FAIL仅为整任务状态。下一课E07用真实数据库复现多个请求共同领走超额库存、写入一半和同请求重试，再明确事务与幂等边界。
