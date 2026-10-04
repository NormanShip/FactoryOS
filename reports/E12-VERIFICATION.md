# E12 独立收件进程实验验证

2026-10-04，Windows PowerShell7、Temurin21.0.12.1、Maven3.9.16、真实MySQL8.4.11。同一源码从E11继续演化；默认仍为模块化单体，网络实现和故障测试仅在experiments/distributed。没有新增Maven依赖、迁移或消息框架。

## 旧版本与最小变化

baseline-artifact.json记录实际已发布era-11和修改前JAR SHA-256：5624553236f110a6d427697a75e5f73fcb4327239673b612678aca54bf5cf26c。baseline-no-remote-sink.json实际退出1，证明旧产物只有本地consumer，没有CompletionSink及显式网络收件构造；不把新需求失败说成E11原业务错误。

新增CompletionSink是出现第二个真实实现后的协议。原consumer实现它，dispatcher保留旧本地构造，只有显式三参数构造才选择另一个sink。收到null或异常不得ACK，新增两项真实Outbox IT核对全部事实后用本地入口恢复。核心journal/result/outbox/audit共同事务没有拆分，默认CLI/Web制品不含实验源码。

## 实际执行门

maven-current.json严格编译52个生产源码和27个测试源码，140项单元、71项真实MySQL集成均通过，失败/错误/跳过均0。包含领域、Servlet/Boot、审批/质检、独立连接并发、请求幂等、触发器回滚、审计和有限权限回归。cli-workflow.json通过14个独立JVM场景；tooling.json实际46项工具回归通过。architecture-current.json/detail实际JDK jdeps核对52顶层类、SQL归属、无类/包循环且0违规；architecture-mutation.json在临时副本真实编译禁止的Inventory→java.sql.Connection，并被检查器拒绝，默认源码未改。

distributed.json以及distributed/summary.json实际调用Java21严格编译实验的4个正常main与5个test源码，再运行真实HTTP/MySQL协调进程：550条执行中的断言、12场景、7个独立receiver JVM、0跳过。summary收集每个实际PID、停止动作及退出码；coordinator退出0，Windows被本次拥有的Process停止的子进程退出1，这属于显式关闭/故障动作，不冒称健康进程自然退出0。八种畸形响应服务明确是同JVM真实HTTP实验，其余receiver生命周期实验是独立JVM。

| 真实失败窗口 | 失败后可查询事实 | 恢复结果 |
|---|---|---|
| receiver停止 | receipt=0，pending=1，80/10 | 同端口新JVM收件1、ACK1 |
| 收到RECEIVED信号、尚未commit | receipt=0，pending=1，调用者存活 | 杀掉本轮fault JVM，新receiver收件1、ACK1 |
| 收件已commit，收到COMMITTED后杀进程 | receipt=1，pending=1，调用者存活 | 新receiver重复1、ACK1，receipt仍1、pending=0 |
| 错token、协议/完整响应无效 | 不产生ACK，原event仍pending | 保留原事件供明确重投 |

所有事实窗口同时核对十条原journal、两项库存80/10、任务COMPLETED和实际receipt完整payload。信号来自子进程stdout或真实partial-body latch，不使用固定sleep。第一次RECEIVED全调用耗时1603ms、partial-body耗时1619ms，client配置1500ms，外层实际dispatch断言小于6秒（包括数据库读取与调用开销）。COMMITTED杀进程实验使用8秒client期限，实际140ms失败，独立小于6秒门排除把普通超时冒充杀进程结果；这些时间仅描述该次实验，不是吞吐/性能承诺。

三个账户实际CURRENT_USER分别核对；receiver真实SELECT journal、UPDATE receipt、DELETE receipt均被MySQL权限拒绝。初始化只给receipt表SELECT/INSERT及Flyway历史SELECT，凭据/token留在ignored私有目录。initialize-receipt.json保留PowerShell换行解析失败；修正后initialize-receipt-current.json真实创建成功。所有数据库实验仅接受确切factoryos_teaching_test，初始五张事实表必须空，清理前核对本轮合成日志/key/actor/payload归属；遇到未知事实拒绝。要求没有其他writer，不宣称维护清理可以抵御直接SQL竞争。

events-local-process.json另以五个新CLI JVM回归默认本地收件、同key完工/重投和80/10恢复；governed-inspect.json/governed-restart.json以两个新Web JAR/runtime JVM认证读取同一世界。这两项是inspect，不冒称重新seed完整治理矩阵；完整角色行为由本课71项IT证明。migration-pin-restored.json真实比较已发布V3 class SHA-256/CRC32=1597029548与恢复库Flyway记录，五个迁移校验通过且不执行DDL/repair。restored-snapshot-guard.json再次实际拒绝覆盖既有恢复库，前后六表逐值相等。

## 决定与局限

保留网络实验，默认本地单体保持。独立receiver生命周期是新增可执行收益；消费者停机不阻止核心提交是E09已有能力回归。三处确认依次为核心事务、独立receipt提交、发送方ACK，至少一次重投配合完整事实去重，不是端到端exactly-once。

client期限覆盖完整响应，2048字节上限在累计前检查；server四线程/八排队、两个收件槽、严格认证/路径/输入与字节上限。JDK HttpServer公开API没有本实现可设置的慢请求body读取deadline，容量与字节限制不证明服务端读取时间有界。这里只支持可信回环、单producer/shared schema，未支持独立数据库、公网TLS、跨机器、MQ或吞吐独立扩容。原核心MySQL事务commit之后的精确响应丢失实验仍NOT_RUN；本课证明的是收件commit之后的网络响应丢失，不能互换。Linux/macOS、远程CI、公网部署、PITR仍NOT_RUN。

## 最终闭环

ci-complete.json实际通过统一入口：140单元、71真实MySQL、隔离网络550断言/12场景/7receiver JVM、架构、14CLI及13课/65文档/13源码块出版。独立REVIEW的八项阅读维度全部PASS。普通业务结果和网络实验计数分开，不将550断言称为JUnit测试。

clean.json只从真实Git树317d037d56c78e1afa175ac2df8bb095cf2b0374的archive导出到全新临时目录，严格重新编译52生产/27测试、140单元/71MySQL（失败/错误/跳过0）、真实架构0违规，再分开编译4实验main/5test并重新执行550断言/12场景/7receiver JVM/0skip，最后旧12个fresh CLI场景全部PASS。14CLI由cli-workflow和统一CI另证明，不能把clean的12写成14。后续只同步教材/状态/证据，源码、构建及执行工具不再改动。

所有必需执行门和阅读门通过；真实era-12与十三阶段一致性由reports/GIT-RELEASES.json、progress.json及发布后tools/verify_releases.py解析，不在源码提交内猜测自身SHA。

发布后book-release.json实际从十三个标签核对13课/65文档/13源码块。最后新增的发布记录检查器曾未兼容E00—E02早期清单，all-stages.json保留失败；仅修正该辅助工具，all-stages-current.json实际十三阶段通过，详见reports/releases/RELEASE-CHECK-CORRECTION.md及独立era-12-r1修订。主线、实验、构建及CI/clean执行工具与clean树未改；不将辅助检查器修正说成重新执行业务测试。
