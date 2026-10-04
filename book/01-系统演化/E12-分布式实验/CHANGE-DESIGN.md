# E12 Change Design：把完工收件者放进独立进程，测量新的失败边界

这是先行实验设计；E11实际完整验收和不可重用era-11发布后才开始代码修改、建账号或网络实验。默认主线仍是可独立运行的模块化单体，不强制网络拆分。

## 旧行为与具体需求

E09已经让核心完工与后续收件解耦，收件停机时核心仍可提交并留下pending。这属于旧能力回归，不算本课新增收益。当前dispatcher直接调用本地JdbcCompletionConsumer；收件实现与派送者必须一起装载、启动和更新。实验只拆这一个边界，展示独立收件JVM退出/重启而派送调用者仍存活，并观察网络在收件commit后无法确认结果的新代价。

## 最小实施

第二个真实实现出现时才增加events.CompletionSink.accept(OutboxEvent)->ReceiptResult，由现有本地consumer实现；dispatcher增加显式sink构造，默认继续本地调用，核心命令入口不增加故障开关。网络client/server/启动器及故障运行器都放experiments/distributed，明确手工编译和运行，与默认制品隔离。使用Java21 JDK HttpClient/HttpServer和既有固定Jackson，无新生产依赖/MQ/网关/注册中心。

正常receiver仅回环绑定，独立Bearer token来自私有环境，无默认口令；只使用收件SELECT/INSERT与Flyway历史SELECT账号。生产核心仍使用独立runtime账号；实验协调者只在明确factoryos_teaching_test管理自有合成facts。共享同一MySQL实例与schema是明确剩余耦合，不能声称数据库故障隔离。

网络协议带十进制字符串eventId、productionId、productCode、正整数productPieces；字段集合、UTF-8、重复JSON、数量、标识符、整数范围和请求体上限严格验证。响应带匹配eventId和RECORDED/ALREADY_RECORDED；非法、过量、失败状态或不匹配响应都不允许ACK。client有连接及整次请求deadline，响应有字节上限，取消超时future；不能拿只限制headers的timeout冒充整次body有界。server检查exact路径，因为HttpServer上下文匹配前缀。有限线程/队列和请求字节上限不证明服务端慢请求读取时间有界，明确其公开API限制及仅回环可信实验边界。

## 确认、不变量与故障实验

本地与网络都保持INV-01至INV-12。核心journal/ledger/audit/outbox同事务；receipt独立提交；只有收到确定的匹配收件结果才确认Outbox。receipt以eventId及完整payload拒绝同ID异事实，至少一次重投配合去重，不宣称端到端exactly-once。单producer/schema内eventId唯一，不扩展成多producer全局身份。

故障实现仅存在实验test源码，不放进正常receiver入口：实际RECEIVED信号后闸门阻塞测整次超时；实际COMMITTED后终止自有收件JVM测响应丢失；核心仍有pending，新的receiver重启后完整去重并ACK。通过进程stdout信号、latch/有期限队列和实际退出确认同步，不以固定sleep猜状态。还验证正常独立JVM、重复投递、同ID异payload、错token/方法/路径/非法UTF8/字段/过量响应、服务停机与恢复；检查receipt、pending、原80/10及调用者存活。

## 验证、阅读与决定

先保留实际E11本地投递成功，独立正常/失败client样例与可执行实验入口；重复同一事实在本地和网络都只留一份receipt。主线完整Wrapper/MySQL、14CLI、架构正反例、V3pin及历史书籍门继续运行。隔离实验的所有检查用真实进程、HTTP和MySQL；从干净Git archive再编译并执行，不用Mock或内存表替代。

报告保存实际命令、时间、源码/制品hash、进程边界、退出码和日志；代码阅读明确从dispatcher到sink、网络验证、receipt确认和ACK，解释新成本。只有真实结果后才决定保留实验或采纳拆分；默认单体不变。未做独立数据库、跨机部署、公网TLS、性能独立扩容或外部消息代理，不凭一次时间测量宣传吞吐收益。
