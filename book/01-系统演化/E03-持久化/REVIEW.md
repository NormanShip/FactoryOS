# E03 独立阅读审查

日期：2026-10-04。范围：实际 `FactoryApplication`、CLI入口、三个CommandStore实现、配置记录、文件测试与同契约测试，以及本课教材。已读取真实 `reports/E03/mysql.json`、`mysql.txt`、`cli.json` 与 `cli.txt`；执行门中单元、真实MySQL与旧CLI回归通过，阅读门通过。出版核对及干净发布记录由发布流程继续保存。

## 不依赖长文复述用例

`FactoryOS.main` 选择内存或持久化入口。持久化命令进入 `FactoryApplication.execute`，从日志恢复普通工厂对象，执行业务，成功变更才保存。查询不追加，业务异常离开追加之前。文件实现先验证输入和原文件，再创建完整待提交快照并原子替换；数据库实现先迁移，用专用连接取得单写者锁，再按序读与参数化写。

规则仍在原 `Inventory`、`PurchaseOrder` 与 `ProductionTask`。新接口仅用于当前内存、文件、MySQL替换，不为每个业务对象配接口。数据库表是命令日志，尚不是完整库存关系模型；每次重放及单写者限制都明确保留。

## 人工审阅表

| 维度 | 结论 | 实读证据 |
|---|---|---|
| 主流程 | 通过 | `main` → `runCommands` → `FactoryApplication.execute` → 原命令/对象动作 → `append`，副作用点明确 |
| 命名 | 通过 | `CommandStore`、`stateFile`、`pendingFile`、`writerLock` 与有序日志表达当前责任 |
| 规则归属 | 通过 | 领域仍拥有数量和状态；文件拥有字节格式，数据库拥有迁移及会话连接；应用拥有恢复与保存顺序 |
| 抽象成本 | 通过 | 一个实际存储替换接口，无ORM实体、万能仓库或转发服务层 |
| 注释质量 | 通过 | 解释候选确认、原子替换、单写者、断电边界，不逐行翻译语法 |
| 测试价值 | 通过 | 同fixture正常与拒绝后状态；真文件写失败、真另一JVM锁、真MySQL契约；日志实证51项单元、6项集成、12项旧CLI均通过，无失败、错误、跳过 |
| 教材对应 | 通过（实读） | 七个H2、两张职责地图、实际区域、正常/损坏/重启路径、独立练习答案；自动引用核对另留报告 |
| 演化真实性 | 通过（内容） | Change Design先于存储变更；已有fixtures继续复用；发布时真实提交、标签与干净版本执行另核对 |

## 实读发现与修正

最初JDBC构造路径在取得连接后发生锁SQL异常可能泄漏连接，已改为局部资源失败关闭，再返回成功连接。锁名不再简单拼接最长数据库名，使用固定前缀加数据库名摘要限制长度。数据库读取也检查命令格式，未知INSERT确认的错误说明要求重开检查，避免声称所有存储异常都绝无效果。

这些是实际读到的改动，不代表已经用测试证明所有驱动故障。连接网络中断、主机断电和不合作的外部写入仍按本课边界解释。数据库并发事务与幂等不在E03保证范围。

## 执行与发布核对

现有E02回归基线见 `reports/E03/baseline-regression.json`。实际 `mvnw.cmd -B -Pmysql verify` 于本机隔离的MySQL 8.4教学测试库执行：51项单元测试与6项集成测试通过，退出0，Failures、Errors、Skipped均为0；日志包含Flyway对已存在迁移的验证与重复运行，未用H2或Mock替代数据库。原12项CLI场景分别使用新JVM，`cli.txt` 明确记录12 passed、0 failed。

`StoreContractTest.independentCliProcessesRestoreGoldenFactsAndRefuseDuplicateActions` 实际在新进程恢复80/10及单据状态，并重复收货/完工后检查原文件字节；`independentCliRejectsCorruptFileBeforeExecutingNewCommands` 检查坏版本和业务损坏只产生存储失败；`failedApplicationConstructionReleasesTheOwnedFileLock` 检查失败构造没有泄漏写者权。真实数据库 `StoreContractIT` 则用新会话恢复、拒绝第二写者、关闭后重开以及保留业务损坏日志证明对应边界。

默认 `verify` 的51项单元测试不等于6项真实数据库测试；完整阶段需明确运行 `-Pmysql verify`。首次启动JVM失败记录另保留，成功结果没有抹掉失败尝试。出版核对用 `python tools/verify_book.py --pending E03` 显式读取工作区；发布后默认从真实 `era-03` 读取本课源码。干净Git导出、真实标签和全部自动引用结果由最终阶段报告与发布清单核对，不据本机通过宣称Linux已执行。
