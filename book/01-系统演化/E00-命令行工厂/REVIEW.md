# E00 独立阅读审查

审查日期：2026-10-04。审查对象：E00待发布主线 `src/factoryos/FactoryOS.java`、`tools/verify_cli.py`、四个fixtures、本课教材及运行脚本。这里记录阅读门，不代替执行证据；源码、测试与样例的真实运行结果见 `reports/E00/cli.json` 与 `cli.txt`。

## 不先看长文，能否复述用例

可以。`main` 建立 UTF-8输入输出，`run` 逐行调用 `execute`。物料建立得到零库存；采购创建记录原料和正整数件数，`receivePurchase` 在状态与溢出检查后增加库存并替换已收货记录。生产创建记录计划；`completeProduction` 检查未完成、计算耗料、检查余额、计算成品目标余额，再写回两个库存与完成记录。查询读取Map中的事实。已预见拒绝由 `Rejected` 分类，`run` 输出原因并继续；最终返回1。

状态持有者是一个 `FactoryOS` 实例的四个私有Map。采购和生产的嵌套record只是只读事实，还没有领域职责。持久化边界是当前进程内存；没有文件、SQL或网络。原料与成品种类不能相同，因此完工的两个库存写回不会覆盖同一个键。

## 验收逐项判断

| 维度 | 结论 | 实际证据 |
|---|---|---|
| 主流程 | 通过 | `run` → `execute` → `receivePurchase`／`completeProduction`，直接看到检查、变化和输出 |
| 命名 | 通过 | `stockPieces`、`productPieces`、`rawPerProduct` 表达单位和方向，状态输出 `OPEN`／`RECEIVED`／`COMPLETED` |
| 规则归属 | 通过（E00边界） | 输入验证集中在 `syntax`、`identifier`、`positivePieces`；收货/完工规则只在相应动作里决定 |
| 抽象成本 | 通过 | 无框架、空接口或Base类；两个record保存采购和生产事实，`Rejected`承载CLI分类 |
| 注释质量 | 通过 | 数量写回前的注释说明可预期拒绝保证，且明确不是并发事务或崩溃恢复 |
| 测试价值 | 通过 | 黑盒场景同时核对数量、单据状态、错误类别、退出码与stderr；含拒绝后状态和非目标物料；实际日志12个CLI场景全通过 |
| 教材对应 | 通过 | 七个H2、两张真实地图、准确符号/状态/命令、分离练习答案；完工代码块已与真实源码逐字校验 |
| 演化真实性 | 待发布证据 | 初始包与首版之间是真实新增；提交/标签需由阶段发布记录核对，本文不虚构SHA |

## 本次实际执行的编辑核对

在仓库根目录执行 Python 调用 `verify_pack.validate_markdown` 验证本课 README，退出码0，输出 `SOURCE BLOCKS 1`。它证明一个代码区域与源码一致且Markdown本地链接存在；不能证明业务测试通过或历史标签已经发布。

发现并修正：实际失败fixture为复数 `failures-input.txt`／`failures-output.txt`，教材已统一；实际验证脚本依赖Python3，运行环境说明已补充；输出中的 `<message>` 明确是检查器标记，不是程序实际打印内容；新运行脚本以实际执行过的 `pwsh` 为入口。

已阅读真实日志：`reports/E00/cli.txt` 为12个CLI场景通过；`publishing-tests-fixed.txt` 为7个出版检查测试通过；`pack.txt` 为结构与17个独立库存风格测试通过。原始风格PowerShell脚本的两个尝试退出1，受本机签名策略阻塞，原始记录保留；直接 `verify_pack.py --run-java` 路径已实际验证同一库存源码，没有放宽系统策略。

## 发布时剩余动作

执行隔离反向验证并记录实际结果。创建真实不可重用 `era-00` 后，从新临时目录按课文命令复验，核对源码块从这个标签提取；通过后将 `lesson.json` 的状态改为 `verified`。任何必需项失败或未执行，均不能由本次阅读通过抵消。
