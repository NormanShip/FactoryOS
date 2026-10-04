# E06 Change Design：把审批、领料与质检写成对象规则

## 旧行为与可复现矛盾

E05已发布真实 `era-05`，普通对象、CLI、Servlet与Boot共享原短闭环。采购创建为OPEN后直接收货；生产创建为OPEN，完工时一次检查、扣原料和入成品。旧日志可恢复，但没有表达审批、领取生产原料和质检的先后条件。

例如，旧 `production complete T-10` 无法说明原料是否已经领取、质检是否通过。仅在Controller添加审批字段会使CLI绕开规则；把旧创建命令改成DRAFT则会使已发布日志回放在收货或完工处失败。这两个矛盾必须在对象规则和迁移边界一起处理。

## 新需求与本次最小变化

在同一业务源码增量加入明确受控流程。旧创建命令不带尾词时仍创建OPEN，保留既有收货和一次完工行为；创建命令显式带 `controlled` 时创建DRAFT，调用者选择已声明的审批与质检规则。旧流程是兼容路径，不自动生成审批或质检记录，不据此宣称旧单据已经受控。

采购受控路径为DRAFT → approve → APPROVED → receive → RECEIVED；DRAFT或APPROVED可cancel到CANCELLED。生产受控路径为DRAFT → approve → APPROVED → issue → ISSUED → quality PASS或FAIL → QUALITY_PASSED或QUALITY_FAILED；QUALITY_FAILED可rework回ISSUED，返工不再次领取原料；仅QUALITY_PASSED可complete入成品并变为COMPLETED。生产DRAFT或APPROVED可cancel到CANCELLED，领料后取消、退料和报废本阶段未支持。

每个动作先由对应单据检查当前状态，再检查实际库存容量，最后执行允许的副作用与状态变化。采购对象拥有审批、取消与收货规则；生产对象协调两种库存并拥有其流程规则；Inventory仍集中负责数量、余额和溢出。Factory连接已管理对象并保证ID与引用，命令入口只解析动作，不成为另一份状态机。

## 不变量与兼容边界

INV-01—INV-09及原Golden的80/10保持。旧OPEN生产完工保留先检查两份库存再写回的单线程边界；受控生产在issue时只扣原料，quality与rework不改库存，complete时只增加成品。两条路径的区别在真实状态和命令中可见，禁止混用动作。

已承诺拒绝均须检查原料、成品、采购或生产状态保持：未审批收货、未审批领料、未领料质检、未通过质检完工、重复领料/收货/完工、错误状态审批/返工/取消、原料不足与成品溢出。领料成功后后续质检失败不返还原料，这属于流程事实而非失败半更新；入库溢出拒绝仍保持QUALITY_PASSED以便诊断。本阶段不把这些内存与日志边界扩成跨事务并发保证。

旧成功命令日志按旧命令语义继续恢复；新增成功动作写入既有命令日志，重启时重建相同受控状态、库存与返工次数所表达的效果。查询与拒绝不追加成功日志。CLI、Servlet和Boot都调用同一对象规则，HTTP拒绝继续映射现有STATE_CONFLICT、INSUFFICIENT_STOCK或QUANTITY_OVERFLOW等类别。

## 允许改动与验证命令

允许在PurchaseOrder、ProductionTask及Factory增量加入明确状态和动作，在FactoryOS解析受控尾词及相应命令，增加实际对象规则测试、正常与失败workflow fixtures、入口对照与持久化恢复证据。使用普通enum和具体方法，不引入通用工作流引擎、DSL、Spring业务对象或新的生产依赖。

先保持原对象、CLI、Servlet、Boot及MySQL特征测试，再逐项验证每个新增允许/禁止转换，检查所有关联事实而非只断言异常。数量不足和溢出需实际边界数据；返工后重新质检/完工必须证明原料只领取一次。实际CLI与HTTP运行同一workflow样例，文件或MySQL新进程恢复要同时查询库存和单据状态。旧日志恢复与旧Golden继续执行，证明迁移不是改写历史。

根目录计划验证命令：

```powershell
. ./tools/java-env.ps1 | Out-Null
./mvnw.cmd -B verify
. ./.tools/mysql-env.ps1
./mvnw.cmd -B -Pmysql verify
python tools/verify_cli.py --jar target/factoryos-0.1.0.jar
python tools/verify_server_process.py --boot --jar target/factoryos-0.1.0-web.jar
```

本文件先于本阶段业务实现。新增workflow fixture、HTTP和恢复实验的准确命令在实际源码及验证工具落地后写入教材；当前新增流程的执行结果为NOT_RUN，不能用旧入口通过代替新状态验收。发布仍需独立阅读门、教材源码核对、干净Git导出和真实不可重用标签。

## 暂不解决与下一矛盾

本阶段没有真实组织审批权限、人员责任、部分收货、多物料BOM、领料后退料/取消/报废，质检仅表达任务级PASS或FAIL，不构成完整制造或质量系统。审批是谁做的与运行权限留给后续治理；多请求同时领料、数据库多条写入、未知提交和安全重试仍是E07要复现并解决的问题。
