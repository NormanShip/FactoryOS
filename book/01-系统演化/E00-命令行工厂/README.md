# E00：一个进程里的采购、库存与生产

仓库还剩 80 块木板，又接到一张要用 81 块的生产单。完工失败后，除了木板数量，还得查什么才能确认工厂没有被改坏？

[版本 era-00](https://github.com/NormanShip/FactoryOS/tree/era-00) · [FactoryOS.java](https://github.com/NormanShip/FactoryOS/blob/era-00/src/factoryos/FactoryOS.java#L172-L191) · [失败样例](https://github.com/NormanShip/FactoryOS/blob/era-00/fixtures/failures-input.txt)

读这章只需了解 Java 方法、集合和异常。运行示例需要 JDK 21 和 PowerShell 7，黑盒检查另需 Python 3。第一次接触历史标签，可以先看[如何导出本章源码](../../00-阅读指南.md)。

## 当前世界与新需求

一个操作者需要记录原料收货和生产完成。仓库开始没有库存：采购100块 `WOOD-BOARD`，收货后生产10件 `SHELF`，每件消耗2块木板。结束时应有80块木板和10件货架，采购和生产单据都已完成其动作。

业务地图：

| 现实动作 | 模型中记录的事实 | 可观察结果 |
|---|---|---|
| 建立物料 | 编码与 `RAW`／`PRODUCT` 类型 | 新物料库存0 |
| 建采购单 | 单据ID、原料、件数 | 单据已创建，库存未变化 |
| 收货 | 采购单状态、指定原料库存 | 原料0→100 |
| 建生产任务 | 成品、原料、产出件数、每件耗料 | 任务已创建，尚未领料 |
| 完工 | 两个库存、任务状态 | 原料100→80，成品0→10 |

创建计划与执行动作分开。采购单不是库存，生产任务也不是成品；只有对应动作成功，库存才改变。

## 旧方案的具体问题

初始包的库存样例能给一种物料收发，不能回答“同一采购单第二次收货怎么办”或“完工同时影响两种库存时失败留下什么”。重复运行样例也无法得到完整单据闭环。

本课没有可重构的旧 FactoryOS 业务源码，因此建立第一版真实行为。先固定命令和成功输出，再让失败样例在同一个进程里查询状态。这些契约成为下一阶段的特征测试，避免职责重构时偷偷改变业务。

## 本次最小设计

只用一个 `FactoryOS` 类持有类型明确的内存集合并执行命令。一个命令从验证到改变事实顺序可读，不引入用例接口、基础服务或框架装配。

实现地图：

| 阅读位置 | 责任 | 边界 |
|---|---|---|
| `main` | 打开标准输入与输出，设置最终退出码 | 不把控制台成功等同于业务全成功 |
| `run` | 逐行运行，输出成功或分类拒绝 | 业务拒绝后继续；异常输入不能静默成功 |
| `execute` | 识别命令并调用本类业务动作 | 语法输入先验证，不开放字段任意写入 |
| 内存 Map 与状态字段 | 保存物料、余额和单据事实 | 只有当前进程寿命，没有磁盘或数据库 |
| 收货与完工动作 | 先检查、先计算，最后修改相关状态 | 正常拒绝没有半更新；不提供并发保证 |
| 测试与 fixtures | 同时观察输出、库存与状态 | 只证明实际覆盖的规则 |

数量是 `int` 件数，允许1至 `Integer.MAX_VALUE`，没有小数、金额或单位换算。命令名与 `RAW`／`PRODUCT` 值区分大小写；编码和ID必须符合 `[A-Z][A-Z0-9-]{0,39}`，最多40个字符。采购和生产各自检查其ID唯一。单行命令最多512个字符；空行和行首 `#` 注释由 `run` 忽略。未知命令、参数数量错误、非法数字和未知引用都明确拒绝。

## 沿代码走一遍

先在绑定的历史源码中打开 `src/factoryos/FactoryOS.java`，按下列顺序看，不必先背整个文件：

1. `main` → `run`：输入如何进入；一行拒绝后为何还会读取后续查询；最终退出码如何汇总。
2. `execute`：将 fixture 中每条命令找到对应分支。先看 `material add` 与 `purchase create`，确定编码和数量何时被验证。
3. `purchaseCommand` → `receivePurchase`：先看创建分支的 `requireNewId`，再看收货状态和 `checkedAdd`；在改变余额前设断点。`WOOD-BOARD` 由0变100，采购状态由 `OPEN` 变 `RECEIVED`。
4. `productionCommand` → `createProduction` → `completeProduction`：创建先用 `checkedMultiply` 拒绝表示不了的用料；完工求 `10×2=20`，核对原料足够和成品目标余额。所有检查成功后才得到80、10与 `COMPLETED` 状态。
5. `stock`、`purchase show`、`production show` 查询：它们读取事实而不改变事实。用查询检查拒绝后状态。
6. 打开 `tools/verify_cli.py` 与 `fixtures/`，找超量完工、重复收货、重复完工、加法与乘法溢出断言。特别确认成品溢出时原料没有先被扣掉。这个薄的黑盒检查器不扩展成测试框架，E02改用JUnit。

完工核心源码如下，来源为本课绑定版本的 `production-complete` 区域。检查、计算与写回顺序正是 INV-08 的内存保证：

<!-- code: ../../../src/factoryos/FactoryOS.java#production-complete -->
```java
private String completeProduction(String id) {
    Production production = requireProduction(id);
    if (production.completed) {
        throw reject("STATE_CONFLICT", "production already completed: " + id);
    }
    int requiredRaw = checkedMultiply(production.productPieces, production.rawPerProduct);
    int availableRaw = stockPieces.get(production.rawCode);
    if (requiredRaw > availableRaw) {
        throw reject("INSUFFICIENT_STOCK", "material=" + production.rawCode
                + ", available=" + availableRaw + ", requested=" + requiredRaw);
    }
    // 所有可预期拒绝先于写回；这不是崩溃恢复或并发事务。
    int afterProduction = checkedAdd(
            stockPieces.get(production.productCode), production.productPieces);
    stockPieces.put(production.rawCode, availableRaw - requiredRaw);
    stockPieces.put(production.productCode, afterProduction);
    productions.put(id, new Production(production.productCode, production.rawCode,
            production.productPieces, production.rawPerProduct, true));
    return "OK production " + id + " COMPLETED";
}
```
<!-- /code -->

这里的协调者、状态和规则都暂在一个类中。字段已稳定、规则开始围绕库存和单据聚集，正是 E01 的可见设计压力；本课不会提前把图画成不存在的对象层。

## 运行与失败实验

在 `era-00` 导出的根目录运行。取得历史目录的方法见 [阅读指南](../../00-阅读指南.md)。

```powershell
pwsh -NoProfile -File test.ps1
pwsh -NoProfile -File run.ps1 -InputFile fixtures/golden-input.txt
pwsh -NoProfile -File run.ps1 -InputFile fixtures/failures-input.txt
```

第一条验证脚本应返回0。Golden输入和精确输出分别见 `fixtures/golden-input.txt` 与 `fixtures/golden-output.txt`；成功运行最终退出码0，不能只看最后一行库存。失败输入和期望见 `fixtures/failures-input.txt` 与 `fixtures/failures-output.txt`。失败样例预期运行退出码1，测试脚本负责核对这种预期拒绝，正确识别后测试仍应返回0。期望文件中的 `<message>` 是检查器约定的占位符，实际程序打印具体原因；错误类别、非空原因、后续数量和状态、输出行数以及空stderr仍受断言约束。

固定命令表：

| 命令 | 输入与动作 |
|---|---|
| `material add CODE RAW\|PRODUCT` | 新物料与零库存 |
| `purchase create ID CODE PIECES` | 给已有原料创建正整数件数采购单 |
| `purchase receive ID` | 给未收货采购单收货一次 |
| `production create ID PRODUCT RAW PRODUCT_PIECES RAW_PER_PRODUCT` | 给已有成品和原料创建生产计划 |
| `production complete ID` | 一次性扣原料、加成品并完成任务 |
| `stock CODE` | 查询物料余额 |
| `purchase show ID` | 查询采购事实与状态 |
| `production show ID` | 查询生产事实与状态 |

失败实验从 Golden结果80与10继续：请求消耗81块木板必须拒绝，两个库存和生产任务的 `OPEN` 状态不变；重复收货和重复完工同样不改变事实。每个失败输出为 `ERROR`、具体类别与原因；后续查询仍执行。类别包括 `INVALID_INPUT`、`DUPLICATE_ID`、`NOT_FOUND`、`WRONG_KIND`、`STATE_CONFLICT`、`INSUFFICIENT_STOCK` 和 `QUANTITY_OVERFLOW`。未知物料、重复ID、0、负数、超过整数表示范围和计算溢出由测试分别覆盖。

本课是一个输入会话：两个独立 `run.ps1` 进程不共享库存。实验只建立合成数据，没有文件业务状态要清空。正常拒绝保护不等于数据库事务、线程安全或崩溃恢复。

## 练习与参考

先做 [EXERCISES.md](EXERCISES.md)，预测创建任务与完工的不同结果；再修改一组输入，确认用料是数据而非硬编码。最后诊断“先扣原料，再发现成品溢出”的半更新问题。

答案见 [SOLUTIONS.md](SOLUTIONS.md)。它解释判断依据和必须检查的关联状态，不以“抛异常”替代业务事实断言。

## Change Design 与下一步

本课的范围、备选方案和不变量见 [CHANGE-DESIGN.md](CHANGE-DESIGN.md)。源码、测试、样例和阅读审查全部完成后，真实提交与不可重用标签 `era-00` 保存这个版本，已通过全部 12 个 CLI 场景验证；阅读结论见 [REVIEW.md](REVIEW.md)。

下一步 E01 将本类已经稳定的物料、库存与单据字段提取为拥有责任的具体对象。保留当前命令、Golden输出、失败分类与拒绝后状态，通过真实diff说明哪些规则移动到对象，避免增加转发层或重写业务。
