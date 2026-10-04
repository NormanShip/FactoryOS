# E01 独立阅读审查

日期：2026-10-04。审查对象：实际 `FactoryOS`、`Factory`、`Material`、`Inventory`、`PurchaseOrder`、`ProductionTask`、`Pieces`、`Identifiers`、`FactoryException`、`ObjectRulesTest` 与本课教材。阅读门通过，真实对象与CLI运行日志已核对；发布真实性仍由真实diff、标签与干净目录结果确认。

## 直接复述收货与完工

`FactoryOS` 的命令分支解析件数并格式化结果；`Factory` 的三个目录负责唯一ID与存在性。创建单据时先完成构造，再登记，因此构造拒绝不会登记半个对象。

收货从 `factory.purchase(id).receive()` 进入采购单：先拒绝非 `OPEN` 状态，再由目标库存接收正整数件数，成功后采购状态才是 `RECEIVED`。余额合法性归库存，重复收货归采购单，不在CLI再次判断。

完工从 `factory.production(id).complete()` 进入任务：构造时类型、正件数与精确乘法确定 `requiredRaw`；动作先拒绝重复完成，再检查原料能发与产品能收，之后发原料、收产品、改 `COMPLETED`。余额规则由库存唯一实现，任务只协调双方。种类检查排除了同一库存同时作为原料与成品。

状态是私有字段，物料record不可变，没有任意setter。持久化边界仍是进程内存；只读预检查在单线程内防预期拒绝的半更新，不提供跨线程或崩溃事务。

## 人工审阅表

| 维度 | 结论 | 证据 |
|---|---|---|
| 主流程 | 通过 | CLI → Factory查对象 → 单据动作 → Inventory检查/变化，每条路径可直接复述 |
| 命名 | 通过 | `productPieces`、`rawPerProduct`、`requiredRaw`、`requireCanReceive` 说明单位、公式和只读意图 |
| 规则归属 | 通过 | 库存数量、采购状态、生产协作、ID目录与命令语法各有实际所有者 |
| 抽象成本 | 通过 | 具体对象对应现有字段和规则；无接口层、Base类或框架；Pieces/Identifiers各管一个明确边界 |
| 注释质量 | 通过 | 预检查注释指出单线程保证；没有把它叫事务或逐行翻译Java |
| 测试价值 | 通过 | 14个命名对象测试覆盖预检查只读、收发边界、构造拒绝、重复动作、双方库存/状态保护及共享当前余额；原12个CLI场景保留，真实日志全通过 |
| 教材对应 | 通过 | 七个H2、两张地图、实际符号、真实完工区域、分别保存的练习与答案 |
| 演化真实性 | 待发布证据 | 源码继续在同一主线；E00真实标签存在，E01需真实diff/标签与干净目录复验 |

## 已实际执行的编辑检查

使用 `verify_pack.validate_markdown` 核对本课四份Markdown，退出0，输出 `PASS 4 E01 documents; 1 source block`。它证明文档结构、本地链接及完工块与当前E01源码一致。

实际读取 `test/factoryos/ObjectRulesTest.java` 与 `reports/E01/object-and-cli.json`、`object-and-cli.txt`：`pwsh -NoProfile -File test.ps1` 退出0，14个对象规则测试和12个CLI场景通过。成品溢出测试同时断言原料3、成品 `Integer.MAX_VALUE - 1` 和任务 `OPEN`，没有只看异常；共享余额测试让第二张任务先拒绝，补充收货后再成功，排除任务持有库存快照的误解。

## 发布剩余动作

核对fixtures字节保持，执行隔离反向验证。真实创建 `era-01` 并从干净历史目录复验后，再更新阶段状态。不得移动 `era-00` 来让旧章节匹配当前代码。
