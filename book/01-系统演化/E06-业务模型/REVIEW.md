# E06 独立阅读审查

日期：2026-10-04。已实读实际PurchaseOrder、ProductionTask、Factory、FactoryOS、18项WorkflowRulesTest、成功/失败workflow fixtures、共享存储断言、真实MySQL恢复测试、Boot/Servlet对照及三个验证器的新workflow开关。已核对mysql、cli-workflow、web-workflow、clean、book及tooling-final实际报告，阅读门通过；加强恢复断言已在干净导出执行，最终标签另核对。

## 复述主流程与转换

命令入口验证controlled尾词、动作、数量与结果，Factory连接已管理库存后创建单据。采购单拥有审批、取消和收货状态；生产任务拥有审批、领料、质检、返工与完工状态；库存继续负责容量与数量。领料扣原料，质检/返工只转换状态，通过后的完工只入成品。旧OPEN完工保留双库存先检查后写回，旧日志不需要虚构新状态。

## 人工审阅表

| 维度 | 实读结论 | 证据或待验证项 |
|---|---|---|
| 主流程 | 清楚 | 解析 → Factory连接对象 → 单据检查状态 → 库存副作用 → 状态更新 |
| 命名 | 清楚 | controlled、approve、issue、recordQuality、rework、complete表达具体业务 |
| 规则归属 | 集中 | 单据拥有转换，Inventory拥有数量，HTTP没有另写审批判断 |
| 抽象成本 | 适当 | enum和具体方法，没有工作流DSL、框架依赖或任意setter |
| 注释质量 | 解释边界 | 旧OPEN兼容、返工不重复领料、入库失败不虚构退料及取消限制 |
| 测试价值 | 通过 | 全状态矩阵同时核对两库存/非目标库存/状态，真实新旧入口与存储复用fixtures；不足、溢出、三轮返工及语法拒绝；实际96单元、8MySQL、14新JVM CLI及Boot JAR网络通过 |
| 教材对应 | 已按实际源码编写 | 七H2、明确状态表、真实领料/质检/返工摘录、正常80/10与失败70/15区别 |
| 演化真实性 | 开工顺序成立，发布待证据 | Change Design先于E06代码；真实E05构建JAR的新需求反例保留，旧12场景仍通过；最终Git标签与干净导出待执行 |

## 证据与边界

`baseline-workflow.json/txt`实际退出1：E05已构建CLI产物旧12场景通过、新两个workflow失败。它不能当成E06当前源码测试失败或E05已承诺功能错误。旧JAR的独立SHA256与记录器当时工作树哈希需区分，README已明确。

正常fixture在质检FAIL和返工时查询原料保持80，最终80/10且两取消单状态明确；失败fixture先执行旧Golden，再完成新TC-5，最终70/15。共享store断言严格比较仅成功变更的日志，拒绝不追加。对象测试通过矩阵覆盖所有声明状态，而不是只测试一条happy path。

`mysql.json/txt`退出0，实际96项单元与8项MySQL集成无失败、错误、跳过；对象规则、同fixture真实Boot/Servlet响应对照、内存/文件日志及独立CLI文件进程恢复均在单元套件内，数据库workflow恢复/拒绝在实际IT内。`cli-workflow.json/txt`退出0，旧12加新2共14个fresh JVM通过；`web-workflow.json/txt`退出0，实际Web JAR新JVM运行受控流程与重复拒绝并查询最后80/10。JAR网络检查器的workflow只选择正常受控Golden，不取代完整失败fixture的网络JUnit对照。

实读发现文件失败fixture重开原先只查旧P-100/T-10，现已加强查询PC-CANCEL及TC-5；正常分支另查TC-CANCEL。`clean.json/txt`实际从Git树 `2902055c10da51226f1eddb75e7ebccca4a58196` 的archive重跑96单元、8MySQL及旧12CLI通过，已执行加强版恢复断言。新增两个workflow CLI另由cli-workflow的真实14场景证明，不能把clean的12写成14。

教材初轮符号校验发现已有工具把静态controlled方法与controlled-production区域按子串混淆。出版器现已改为整行区域匹配，并新增二者共存的真实回归；`tooling-final.json/txt`实际27项通过，阅读映射恢复准确controlled方法。`book.json/txt`实际核对7课、35文档、7源码块，已发布课从真实标签、E06从明确pending工作区读取。没有修改或放松业务断言。

此阶段仅有单写者的现有存储协调，不证明独立事务并发、请求幂等或安全重试。领料成功后成品溢出仍保留领料事实和QUALITY_PASSED，本阶段没有退料/报废动作；审批身份与质检业务数据尚未建模。教材校验、干净发布与标签仍由对应报告核对。
