# E11 模块边界与数据所有权验证

2026-10-04，Java21 / Maven3.9.16 / MySQL8.4.11；同一工程从49演化为51个生产源码，新增Commands和当前HTTP实际使用的HistoryReader。没有新增依赖、schema或进程。

## 实际前后对照

旧E10编译图在搬包前由JDK21 jdeps捕获，49个顶层类及源/class指纹保存在baseline-inputs.json和baseline-jdeps-utf8.txt。baseline-architecture-final.json按本课新矩阵真实FAIL，保留FactoryOS/FactoryApplication/FactoryReplay/JdbcRequestService四类强连通循环及包循环；不是旧版本业务不合格。其source SQL明确NOT_RUN，不能用保存的旧图冒充新源码检查。

`agent-clean-test-compile-1.txt`实际先clean再严格编译51生产与27测试文件，避免增量target残留旧包。`mysql.json`真实Wrapper verify及构建通过：140单元、69真实MySQL集成，0失败/错误/跳过；完整旧领域、Servlet/Boot、审批/质量、并发/幂等、事务/审计、Outbox和最小权限均回归。`cli-workflow.json`14个独立JVM场景通过。

`architecture-current.json`实际重新调用JDK jdeps，detail中51个顶层类/1056原始依赖、51源码/26SQL语句、零违规，无类或包循环；三个应用协议及StoreException归port，只有四个明确装配例外。纯规则排除SQL/IO/框架，Controller没有JDBC依赖，生产SQL写入按表与列归属验证。初次工具七条误识（业务create/SQL常量）保留architecture-initial-fail.json，补充回归后修正，未删真实循环或放宽业务边界。

`tooling.json`实际46项工具测试通过，其中19项新架构正/反例检查。`architecture-mutation.json`在临时副本给Inventory添加完全限定java.sql.Connection字段；真实Java21严格编译成功，再由真实jdeps检出禁止依赖，默认源码哈希不变。不是只手写一条边然后假称编译实验。

`events-process.json`以五个fresh CLI JVM完成受控Golden、实际本地receipt/ACK、第二批为空、原key重试和80/10恢复；FactoryOS.class SHA-256为131bfd372ed38c27ad7d1a2e70e32ace10356a921fcc7d8d431576620b62ae57。`governed-inspect.json`和`governed-restart.json`以两个新Web JAR JVM及runtime账号读取该世界：认证与历史契约、80/10恢复均通过。它们是inspect，不冒称重新seed全角色用例；完整角色/拒绝矩阵由真实69 IT中的治理测试证明。

`migration-pin-restored.json`真实恢复库REQUIRE_CURRENT检查：已发布V3 class SHA-256为5e32c7e7afdaba2c2e7975bd587eb859f1d72184257f3b60c600aaf2af388dee，CRC32=1597029548，与实际Flyway历史相等，所有五迁移验证、不执行DDL/repair。`restored-snapshot-guard.json`用迁至operations的新快照入口读取恢复库；再次restore明确拒绝，前后六表逐值相等。E10完整备份恢复证据保留，本课没有覆盖该恢复库再造一次演练。

## 保持的确认边界与限制

JdbcRequestService仍由一条Connection共同确认journal、请求结果、Outbox和audit；consumer拥有receipt，dispatcher只更新确认列。包划分没有拆散原事务。FactoryOS保留真实CLI/公开入口的单一兼容facade，Replay与JDBC依赖Commands而不绕回启动类；未生成领域转发兼容类或多Maven层。

架构检查是实际静态约束，不是完整Java/SQL解释器、方法新鲜编译证明或JVM安全隔离；反射/运行期插件、第三方内部边与精确声明的一处snapshot动态SELECT边界见报告blindSpots。当前真实fresh编译、数据库权限与行为实验分别提供补充证据。网络拆分尚未实现，仅有E12先行设计；默认仍为单体。

干净Git树566fd62feb3b36a42bec3c91f4f2705f33fa78bb的archive真实重新编译51生产/27测试，140单元、69MySQL、架构0违规及旧12fresh JVM CLI均PASS，见reports/E11/clean.json。后续仅补教材和结果，生产源码及验证工具未变化。
