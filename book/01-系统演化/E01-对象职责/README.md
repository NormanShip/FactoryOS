# E01：库存与单据开始拥有规则

第二次收货为什么会被拒绝？如果库存只知道自己有多少块木板，谁还记得这张采购单已经收过货？

[版本 era-01](https://github.com/NormanShip/FactoryOS/tree/era-01) · [ProductionTask.java](https://github.com/NormanShip/FactoryOS/blob/era-01/src/factoryos/ProductionTask.java#L30-L42) · [对象测试](https://github.com/NormanShip/FactoryOS/blob/era-01/test/factoryos/ObjectRulesTest.java) · [对比 E00 → E01](https://github.com/NormanShip/FactoryOS/compare/era-00...era-01)

## 当前世界与新需求

还是同一个仓库：采购100块 `WOOD-BOARD`，生产10件 `SHELF`，每件耗2块，得到80和10。本课没有新增业务功能；需要的是让“谁保存事实、谁决定合法变化”能从对象本身读出来。

业务地图保持不变：

| 动作 | 事实所有者 | 动作完成后 |
|---|---|---|
| 建物料 | `Material` 的编码与种类，工厂登记其库存 | 该物料库存0 |
| 建采购单 | `PurchaseOrder` 保存目标库存与件数 | 状态 `OPEN`，未加库存 |
| 收货 | 采购单决定能否再收，库存决定能否接收 | 原料100，采购 `RECEIVED` |
| 建生产任务 | `ProductionTask` 保存双方库存与用料 | 状态 `OPEN`，未扣库存 |
| 完工 | 任务协调双方库存，库存各守局部数量 | 原料80、成品10、任务 `COMPLETED` |

## 旧方案的具体问题

在 `era-00:src/factoryos/FactoryOS.java` 中，编码、数量、状态、余额和命令输出都由一个类照顾。嵌套record保存状态，却不能通过自身动作拒绝重复收货或重复完工；添加入口就容易复制判断。

E00在它承诺的单线程范围内是正确的。本课的压力是职责混合：稳定的物料、库存和单据规则已经能具体指出，却仍必须由CLI协调者记住。这次提取保留旧特征测试，拒绝“为获得对象结构而改变命令行为”。

## 本次最小设计

实现地图按实际类阅读：

| 类型 | 保存什么／负责什么 | 不负责什么 |
|---|---|---|
| `FactoryOS` | 一条输入的语法、字符串转数值、结果格式、退出码 | 库存余额与单据状态 |
| `Factory` | 物料库存和单据目录，各类ID唯一，找到真实对象 | 再写一套收货或完工规则 |
| `Material` | 不可变编码与 `Kind.RAW`／`PRODUCT` | 收发数量与单据动作 |
| `Inventory` | 余额、正件数、溢出与超量拒绝 | 重复采购单业务判断 |
| `PurchaseOrder` | 固定目标与件数、一次收货状态 | CLI格式、数据库写入 |
| `ProductionTask` | 用料与产出计划、一次完工状态、双方协作 | 绕开库存的局部检查 |
| 包内 `Pieces`／`Identifiers` | 正件数与精确算术／单个编码格式 | 万能验证框架 |
| `FactoryException` | 明确的拒绝类别和原因 | 隐藏未知系统故障 |

没有给每个类配接口，没有Base类或只转发的服务。`Factory` 不是为了“分层”而存在：三个目录以及创建前唯一性、查找后存在性必须由一个真实所有者持有。单据直接引用已管理库存，避免用多个可写副本表达同一个余额。

## 沿代码走一遍

在 `era-01` 的源码中按以下顺序走一次完工：

1. `FactoryOS.main` → `run` → `execute` → `productionCommand`：找到 `production complete T-10`。CLI通过 `Factory.production` 找到任务，并调用其动作。
2. `Factory.createProduction`：找到产品与原料库存，构造任务成功后才登记。重复ID、未知引用或构造拒绝不会留下半张任务。
3. `ProductionTask` 构造器：产品必须 `PRODUCT`，原料必须 `RAW`；正件数与精确乘法得到 `requiredRaw=20`。种类同时排除了把同一个库存当输入和输出。
4. `ProductionTask.complete`：先拒绝重复状态，再要求原料能发20、成品能收10；之后才发、收并改状态。
5. `Inventory.requireCanIssue`／`requireCanReceive`：只检查，不写余额。`issue`／`receive` 再执行相同权威规则，合法动作是余额的唯一变更入口。
6. `test/factoryos/ObjectRulesTest.java`：先看 `productionCompletesOnce`，再看 `productionOverflowKeepsBothStocksAndTask` 与 `ordersShareCurrentInventoryInsteadOfSnapshots`；直接对象断言表明规则能脱离CLI运行，而且多张单据引用当前同一余额。再看旧CLI检查器，确认对象重构没有改变外部契约。

完工的真实区域如下。两个只读预检查的理由，是在任何余额改变前找到所有可预期拒绝：

<!-- code: ../../../src/factoryos/ProductionTask.java#production-complete -->
```java
/** 完工一次；可预期拒绝不改变两份库存与任务状态。仅限单线程内存使用。 */
public void complete() {
    if (status != Status.OPEN) {
        throw new FactoryException(FactoryException.Code.STATE_CONFLICT,
                "production already completed: " + id);
    }
    raw.requireCanIssue(requiredRaw);
    product.requireCanReceive(productPieces);
    // 单线程中检查与写回之间没有其他业务动作；不是并发锁或崩溃事务。
    raw.issue(requiredRaw);
    product.receive(productPieces);
    status = Status.COMPLETED;
}
```
<!-- /code -->

多线程可能在检查与写回之间改变余额，因此上述顺序没有并发保证；进程也可能在两次写回之间被结束。本课明确只提供单线程内存中的正常拒绝保护，不把代码的“先检查”说成数据库事务。

## 运行与失败实验

从本课绑定版本的根目录执行：

```powershell
pwsh -NoProfile -File test.ps1
pwsh -NoProfile -File run.ps1 -InputFile fixtures/golden-input.txt
pwsh -NoProfile -File run.ps1 -InputFile fixtures/failures-input.txt
```

所有fixture沿用E00。Golden最终仍为 `STOCK WOOD-BOARD 80`、`STOCK SHELF 10`，退出0；超量完工和重复动作输出拒绝，查询得到相同余额与原状态，进程退出1。测试脚本应验证预期失败后返回0。

命令格式、编码 `[A-Z][A-Z0-9-]{0,39}`、正整数范围1至2147483647、512字符行限、空行及行首注释约定均沿用。`<message>` 仍只在期望文件中表示非空原因标记；类别、库存、状态和退出码仍受断言。

对象层另覆盖直接构造、正数与边界、错误物料种类、重复收货/完工、成品溢出前双方状态。这样换掉CLI也不能绕过对象规则。所有实验是新进程中的合成数据，没有用户文件或业务数据库要清理。

## 练习与参考

[EXERCISES.md](EXERCISES.md) 让你预测两次收货、说明预检查的作用，并改变一张任务的用料数据。先指出规则所在地，再做断言。

[SOLUTIONS.md](SOLUTIONS.md) 解释为何“两个库存对象各自正确”仍不自动保证整个生产动作正确。隔离删除成品预检查的实验，应检出半更新；不得污染默认入口。

## Change Design 与下一步

变化范围和原契约见 [CHANGE-DESIGN.md](CHANGE-DESIGN.md)。发布后运行 `git diff era-00 era-01 -- src`，看原有规则如何从命令类移到状态所有者；不是重新实现另一套工厂。

实际14个对象测试和12个CLI场景通过，见 `reports/E01/object-and-cli.json` 与 `object-and-cli.txt`；人工阅读记录见 [REVIEW.md](REVIEW.md)。反向与发布验证仍按报告中的真实状态核对，未执行不能当作通过。本课增加类与包内协作，手工编译和对象测试入口也开始增长。E02将同一份源码移入Maven布局，用固定JUnit和真实Wrapper统一验证；业务模型、命令和fixtures继续保持。
