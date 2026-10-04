# E12 独立阅读审查

日期：2026-10-04。独立实读CompletionSink、consumer/dispatcher最终diff、实验四个正常main、五个test、初始化脚本及Python运行器，并核对本次真实MySQL/进程日志。阅读门PASS；根验收追加的完整CI与clean实际结果见末尾，发布身份由真实清单记录。

| 维度 | 状态 | 具体证据 |
|---|---|---|
| 主流程 | PASS | dispatcher→sink→client/protocol→receiver→receipt→ACK；确定响应之前不写delivered_at |
| 命名 | PASS | accept、ReceiptResult、pending、RECEIVED/COMMITTED与actual signal对应；没有万能上下文或通用远程服务层 |
| 规则归属 | PASS | core完工/库存原规则未改；EventProtocol验证字节/类型，consumer比较完整事实，client验证当前eventId收件结果 |
| 抽象成本 | PASS | 出现第二实现才加CompletionSink；默认构造本地，新增显式构造有当前调用者；未加Maven依赖、schema或框架 |
| 注释质量 | PASS | 完整body、未知结果、取消/关闭、server慢请求限制、单producer/shared schema均解释实际决定 |
| 测试价值 | PASS | 140 unit/71真实MySQL IT、CLI14与46工具；网络550实际断言/12场景/7receiver JVM全部退出/0skip |
| 教材对应 | PASS | 真实入口与短region、7段正文、PowerShell引用参数、正常/失败状态表、练习/答案及未执行项一致 |
| 演化真实性 | PASS，最终归档/发布待实证 | E11真发布后实施，Design先行；旧JAR新需求反例有独立artifact SHA；实验/fault源码隔离，默认正确入口保留 |

本课新增收益是receiver生命周期独立，核心在收件停机时仍可提交属于E09回归。实际默认源码只有CompletionSink和consumer/dispatcher联动：已有consumer正文未改；新构造验证sink并准备schema，返回null/抛错不能ACK。核心JdbcRequestService、领域对象、POM和SQL migrations没有diff，三处确认没有被网络层拆散。

HttpCompletionSink只接受固定回环协议与显式端口，禁止代理/redirect，限四个调用槽；BoundedBody在积累前检查2048字节并仅在完整body结束后完成future。accept从sendAsync起按剩余deadline等该future，超时/中断/畸形响应转存储拒绝，finally取消未完成请求；close先取消再shutdownNow/五秒回收。成功200仍必须唯一JSON UTF8 Content-Type、严格receipt结构、当前eventId和已知enum。它不根据timeout推测是否commit，也不内部隐式重试。

ReceiptServer先认证再exact路径/方法/query/Content-Type/UTF8与类型，readNBytes上限+1明确413；四worker、八queue、两个收件槽，close停止server并有期限回收workers。ReceiverMain是正常入口，只有port和私有环境，没有故障模式。FaultReceiverMain只在test：RECEIVED时尚未消费，COMMITTED时consumer真实提交并关闭连接后才打印信号，闸门20秒；ChildJvm以有限stdout队列/期限等待、实际Process和waitFor停止自己的子JVM。不存在固定sleep猜测失败时点。

DistributedExperiment真实12场景分为四个独立receiver生命周期场景和八个明确同JVM真实HTTP畸形响应场景。RECEIVED/partial-body配置1500ms，COMMITTED kill配置8000ms防普通deadline抢先，外层Future还有6秒完成断言；时间日志包括数据库/协调动作，不作性能承诺。COMMITTED真实receipt1/pending1后杀进程，新receiver返回重复1、ACK1，receipt仍1/pending0。RECEIVED和headers/一字节body都有实际信号，失败后事件pending/完整payload、原十条journal、80/10和任务COMPLETED全部核对。

ExperimentDatabase验证三账号实际CURRENT_USER、同实例/确切教学测试schema，receiver SELECT journal和UPDATE/DELETE receipt真实被拒绝。初始五张事实表必须空，六BASE TABLE且无额外对象；清理前核对E12 key/actor/日志/结果/audit/payload，事务清理后保留Flyway历史。此维护操作要求独占合成测试世界，不宣称能隔离其他直接SQL写者。运行器严格检查JDK21并编译四main/五test，输出固定于target两个自有子目录；删除前解析路径仍在workspace，不能跟随外部target。逐行交叉核对CHECK、SCENARIO_PASS、RESULT和七个真实PID/exit，Windows超时只终止拥有的协调进程树。其他平台分支有代码，不把它当成本次已验收平台。

已核对真实证据：

- `maven-current.json/.txt`：52生产/27测试严格编译，140单元与71真实MySQL集成，失败/错误/跳过均0。
- `cli-workflow.json`、`tooling.json`、`architecture-current.json/detail`、`architecture-mutation.json`：CLI14、工具46、新真实图与隔离真实编译禁止边均PASS。
- `distributed.json`、`distributed/summary.json`、`coordinator.log`与compile-main/test.log：协调退出0，550检查/12场景/7receiver JVM启动和退出/0skip。Windows自有Process被关闭/强杀退出1是明示动作，不伪报child自然退出0。
- `events-local-process.json`：五个新CLI JVM回归默认本地receipt/ACK、原key与80/10；两个governed inspect/restart新JVM实际认证读取，该两条不冒称完整角色重新seed。
- `migration-pin-restored.json`、`restored-snapshot-guard.json`：原V3class/数据库CRC1597029548稳定，旧恢复库再restore被拒绝且六表逐值保持。
- `baseline-artifact.json`、`baseline-no-remote-sink.json`：实际E11 JAR缺新sink的预期新需求FAIL，当前working source hash与执行artifact分开。
- `initialize-receipt.json`真实PowerShell解析FAIL保留，修正后的initialize-receipt-current真实PASS；未借文档覆盖失败日志。

正文列出的compile-only、直接手动ReceiverMain启动未分别执行；完整runner已实际编译且启动同正常类，二者严格区分。最后CI、出版、clean及标签由根报告追加。客户端整个响应有期限不代表server慢请求body有公开deadline；shared MySQL/schema、单producer身份和至少一次重投去重不等于数据库故障隔离、全局ID或端到端exactly-once。原核心commit后精确响应丢失仍NOT_RUN，本课只证明receipt commit窗口；Linux/macOS、跨机、公网TLS/MQ、远程CI、PITR与吞吐扩容未验收。独立审查未发现仍待修复的具体源码问题；保留网络作为隔离对照，默认单体继续本地收件。

根验收追加：ci-complete实际通过140单元/71真实MySQL、网络550断言/12场景/7receiver JVM、架构、14CLI及13课/65文档/13块出版。clean从真实Git树317d037d56c78e1afa175ac2df8bb095cf2b0374重新编译后通过140/71、架构、网络550/12/7和旧12CLI；源码、构建与执行工具此后冻结，教材/证据补记不替代新的源码运行。最终阶段执行门和阅读门均PASS。
