# FactoryOS 实际交接

日期：2026-10-04，Asia/Shanghai。当前目录是唯一主线源码，原始ZIP和解压包未删除/覆盖，未修改全局Git配置、系统JDK或执行策略，未推送或公开仓库。

## 本次交付

E00最小命令行工厂：100块原料收货，10件成品×2块完工，结果80与10；拒绝非法数量、ID冲突、未知引用、超量、重复动作和溢出。E01将同一流程提取为物料、库存、采购单、生产任务和具体工厂目录。E02仅移动业务源码布局，加入固定Maven Wrapper与JUnit工程验证。E03在同一主线上增加成功命令日志，先严格UTF-8文件与新进程恢复，再替换为真实MySQL/Flyway的单写者持久化。E04增加回环Tomcat/Servlet入口、严格JSON与错误映射，真实HTTP继续复用普通对象与存储协调。E05以Spring Boot装配普通应用及Web入口，保留Servlet对照与原CLI，独立Web JAR通过内存及真实MySQL HTTP和新进程恢复。E06通过显式controlled创建审批、领料、质检、返工与取消流程，旧OPEN流程和日志继续兼容。各阶段有真实源码、正常/失败fixtures、阅读路线、Change Design、练习与答案、独立REVIEW和实际执行证据。

E07在同一主线加入显式可靠MySQL请求：每请求独立连接和合作短锁、命令/结果同事务、同key原结果、真实并发及隔离故障实验；原简化与单写者模式继续保留。

E08先隔离测量四历史SQL变体，再按真实结果保留PRIMARY与keyset，实现元数据V3、严格类型和有界GET/history。真实旧数据升级、117单元/37MySQL、14CLI、27工具与阅读门已通过，干净Git导出复验117+37+旧12CLI也已通过，真实`era-08`为`777542a5ffd5c044744fa8e4887435901d24ca1f`。

历史标签：E00 `era-00`＝`49a10d8`，E01 `era-01`＝`520648b`，E02 `era-02`＝`d2b06ab`，E03 `era-03`＝`a806b6c461f2e070f524533869c0fb0d44fe55d0`，E04 `era-04`＝`d4389e957b581c084cf2c7ab26abaf2f71a51d91`，E05 `era-05`＝`7ad41681b95513158ac653b67b048b2e6a81b158`，E06 `era-06`＝`cae9c0ddbf289f9e2e2ca651364bdc15a31671ff`，E07 `era-07`＝`7eac66ae47a33855b2605674b711c5b00ba97f76`，E08 `era-08`＝`777542a5ffd5c044744fa8e4887435901d24ca1f`。发布清单 `reports/GIT-RELEASES.json` 由真实Git解析生成，九阶段均已有干净导出复验。每次发布前出版器从已发布旧标签及明确pending工作区读取，不能把该pending结果说成从新标签复验。根 `progress.json` 保存实际阶段状态、完整commit与证据索引。

## 阅读与运行

从 `book/00-阅读指南.md` 阅读早期三课，再进入 `book/01-系统演化/E03-持久化/README.md`。当前主流程 `src/main/java/factoryos/FactoryOS.java`，持久化协调 `FactoryApplication.execute`，完工动作 `ProductionTask.complete`，数量规则 `Inventory.requireCanIssue/requireCanReceive`，相应测试在 `src/test/java/factoryos/`。

网络课入口是 `book/01-系统演化/E04-网络/README.md`，源码从 `ServletServer.main` → `CommandServlet.doPost` → `HttpPayload.command/execute` 进入原应用。运行 `pwsh -NoProfile -File serve.ps1 -Port 8080`，在另一终端运行 `python tools/verify_http.py --base-url http://127.0.0.1:8080`。必须使用新启动的空合成工厂；默认HTTP内存入口停止即丢失，不等于数据库服务。

框架课入口是 `book/01-系统演化/E05-框架/README.md`，源码从 `FactoryWeb.start` → `WebConfiguration.factoryApplication` → `CommandController.command` 进入相同HttpPayload与普通应用。`pwsh -NoProfile -File serve.ps1 -Boot -Port 8080` 启动Boot；Wrapper verify后可运行 `java -jar target/factoryos-0.1.0-web.jar --server.port=8080`，或用 `python tools/verify_server_process.py --boot --jar target/factoryos-0.1.0-web.jar` 自动创建全新内存JVM并验证。默认memory，显式 `--factoryos.store=file --factoryos.file=PATH` 或 `--factoryos.store=mysql` 选择既有持久化，错误配置失败而不回退。

业务模型入口是 `book/01-系统演化/E06-业务模型/README.md`，从FactoryOS尾词解析到PurchaseOrder、ProductionTask的具体动作。`run.ps1 -InputFile fixtures/workflow-input.txt`运行审批→领料→FAIL→返工→PASS→完工及取消，最终80/10；`workflow-failures-input.txt`混合旧正常流程与新拒绝后正确完成，最终70/15且程序退出1。自动验收为 `python tools/verify_cli.py --jar target/factoryos-0.1.0.jar --workflow` 和 `python tools/verify_server_process.py --boot --jar target/factoryos-0.1.0-web.jar --workflow`。

可靠性入口是 `book/01-系统演化/E07-可靠性/README.md`，从CommandRequest到JdbcRequestService完整锁/事务流程及FactoryReplay。CLI显式 `run.ps1 -ReliableMySql -InputFile fixtures/requests-input.txt`，用request KEY COMMAND选择持久幂等；Boot显式 `--factoryos.store=reliable-mysql`，Idempotency-Key选择调用者key。真实Web JAR检查为 `python tools/verify_server_process.py --boot --jar target/factoryos-0.1.0-web.jar --server-arg=--factoryos.store=reliable-mysql --requests`，同key返回原答复；加 `--inspect-only` 只查第二进程恢复事实。所有新演示需要自有合成教学数据库，不能清理用户业务库。

性能课入口是 `book/01-系统演化/E08-性能/README.md`：先读 `experiments/history/HistoryQueryExperiment.java` 与原测量，再读CommandKind、Java V3、JdbcHistoryQuery.page和HistoryController。Boot显式mysql/reliable-mysql可读 `GET /history?kind=PURCHASE_RECEIVE&after=0&limit=100`；新路径四槽、SQL最多101、返回最多100，序号字符串与nextAfter排他。隔离复测用 `pwsh -NoProfile -File experiments/history/run-experiment.ps1 -OutputFile NEW_REPORT_JSON`，须新输出路径及自有教学测试库。实际V2→V3路线报告为legacy-seed/build-for-upgrade/legacy-upgrade/legacy-http；当前新产物不可当作旧E07再次seed。

在根目录：

```powershell
pwsh -NoProfile -File run.ps1 -InputFile fixtures/golden-input.txt
pwsh -NoProfile -File test.ps1
. ./tools/java-env.ps1
./mvnw.cmd -B verify
Get-Content -LiteralPath fixtures/golden-input.txt -Encoding UTF8 | java -jar target/factoryos-0.1.0.jar

# E03文件演示必须使用全新文件；第二个进程查询同一已确认状态。
$demoDirectory = Join-Path ([System.IO.Path]::GetTempPath()) ('factoryos-handoff-' + [guid]::NewGuid())
New-Item -ItemType Directory -Path $demoDirectory | Out-Null
$demoState = Join-Path $demoDirectory 'factory.commands'
pwsh -NoProfile -File run.ps1 -StateFile $demoState -InputFile fixtures/golden-input.txt
pwsh -NoProfile -File run.ps1 -StateFile $demoState -InputFile book/01-系统演化/E03-持久化/examples/restart-input.txt

# 本交付机器的隔离数据库工具配置；其他机器须准备自己的合成教学实例。
. ./.tools/mysql-env.ps1
./mvnw.cmd -B -Pmysql verify
```

本机系统PATH原为Temurin17；脚本选用本项目已校验 `.tools/jdk21` 的Temurin21.0.12.1。新机器需自行准备JDK21并设置当前会话JAVA_HOME/PATH；Maven Wrapper3.3.4固定Maven3.9.16和发行SHA256。首次联网下载依赖，缓存仅是工具产物。E00—E02运行只依赖JDK；E03增加固定MySQL JDBC 9.4.0、Flyway11.20.0及其MySQL支持，领域对象仍是普通Java。E05固定Boot3.5.7及Spring6.2.12，已解析依赖树证明旧Tomcat10.1.48、Jackson2.19.1、JUnit5.14.4与数据库依赖保持。完整出版/黑盒验收使用当前已有Python3.14.3；独立Git导出工具需Python3.12+。

失败输入 `fixtures/failures-input.txt` 的程序最终退出1，后续查询证明状态不变；这属于被捕获和断言的预期业务拒绝，验收命令退出0。

完整 `test.ps1` 还依赖Git与对应真实阶段标签，必须在保留 `.git` 的仓库内运行。无Git历史的archive/ZIP目录可运行业务、Wrapper verify和CLI验收；历史教材校验应在原仓库执行。默认Wrapper verify不包含真实MySQL检查，数据库完整验收必须明确运行 `-Pmysql verify`，缺配置会失败。

## 实际通过

E00：严格Java21编译、12个独立JVM CLI场景、11个CLI检查器测试、7个原包出版测试修复后通过、17个独立库存参照测试、隔离变异、真实Git树干净复验及阅读门。

E01：14个直接对象规则测试、同一12CLI场景、22个出版/验收器测试、隔离变异、9个对象相关源码的真实重构diff、干净Git树复验及阅读门。

E02：Wrapper verify的23个JUnit（14+9，0失败/错误/跳过）、生成JAR的12CLI场景、9业务源码与4fixtures逐字迁移验证、26个出版/验收器测试修复后通过、隔离变异、历史教材绑定检查、统一test.ps1入口、干净Git树重新构建及阅读门。详见 `reports/E00-VERIFICATION.md`、`E01-VERIFICATION.md`、`E02-VERIFICATION.md` 与各目录真实JSON/文本输出。

E03：51项单元测试、6项真实MySQL集成测试（失败/错误/跳过均0），原12项独立JVM CLI场景、独立进程文件恢复与拒绝、实际文件写入故障、真实另一JVM文件锁、MySQL新会话恢复及会话锁、阅读门、4课/20文档/4区域出版核对。`reports/E03/clean.json` 与 `clean.txt` 证明从真实Git树的archive重新执行51单元、6数据库与12CLI全部通过；详见 `reports/E03-VERIFICATION.md` 及 `mysql.json`、`cli.json`、`book.json`。

E04：60项单元（含9项真实Tomcat/JDK HTTP测试）、6项MySQL集成均0失败/错误/跳过；独立全新Servlet JVM由Python发真实HTTP跑Golden、重复拒绝及最终80/10；旧12CLI与26工具测试通过。真实文件故障映射503，核对文件字节、库存和单据；5课/25文档/5区域出版核对及阅读门通过。隔离副本移除库存保护后仍能编译，CLI明确检出库存-1/成品91错误，主线哈希保持；这是单次反向验证。`reports/E04/clean.json` 证明archive重跑60单元、6MySQL与12CLI通过，见本阶段mysql/http-process/cli/tooling/book/mutation及clean报告。

E05：74项单元（含14项真实Boot/Servlet HTTP、配置与Context生命周期测试）及6项MySQL集成均0失败/错误/跳过；普通CLI JAR的12项独立JVM通过，真实Web JAR的内存HTTP Golden和重复拒绝、真实MySQL HTTP Golden及第二Boot/MySQL JVM恢复查询80/10与两单据状态通过。实际依赖解析树、阅读门、6课/30文档/6区域出版核对通过。`reports/E05/clean.json` 证明仅从真实Git树archive重跑74单元、6MySQL与12CLI通过；见本阶段mysql/web-jar/mysql-http/mysql-http-restart/cli-jar/dependencies/book-final/clean及 `reports/E05-VERIFICATION.md`。数据库实验串行使用自有教学测试库，通常教学库未被清理。

E06：96单元（含18项完整状态矩阵/边界及真实Boot/Servlet受控成功/失败对照）与8MySQL集成均0失败/错误/跳过；旧12加新2共14CLI独立JVM、实际Boot Web JAR受控HTTP Golden与重复拒绝通过。真实文件/JDBC恢复与仅成功动作日志核对、27工具测试、7课/35文档/7区域出版及阅读门通过。`reports/E06/clean.json`从Git树 `2902055c10da51226f1eddb75e7ebccca4a58196` 的archive重跑96单元、8MySQL及旧12CLI通过，包括加强TC-5/取消单恢复断言；新增2CLI由cli-workflow另证明，见 `reports/E06-VERIFICATION.md`。

E07：105单元、25真实MySQL集成（8旧store+13可靠请求+4实际HTTP/CLI）均0失败/错误/跳过，含10领8/7独立连接与网络多事实、真trigger第二写失败事务回滚、同key并发/重开、原拒绝/查询、两隔离无协调/无事务反例。独立可靠CLI成功/失败/TAB/第二JVM、额外可靠pwsh脚本、Boot fat JAR相同key重复原OK/异key重复拒绝及第二JVM80/10恢复、旧14workflow CLI通过。8课/40文档/8区域出版及阅读门通过；`reports/E07/clean.json`从真实Git树 `6be24966d7d78a666517e207bd6ec8b81354cc3f` 的archive重跑105单元、25MySQL（含独立CLI）与旧12CLI通过，见 `reports/E07-VERIFICATION.md`。

E08：两自有实验表各100002有效命令、12case与360SQL样本，真实计划与cleanup均PASS。late PRIMARY OFFSET/keyset p50为22.73/0.50ms、实际扫描96400/400；复合keyset扫描100但p50为0.74ms，没有加未证明必要的复合索引。真实schema2旧产物seed六条合法多空格/TAB日志后，新V3迁移恢复80/10与两单据，Boot Web JAR逐字/kind核对通过；相同FactoryOS.class SHA源于该类未改，skipTests构建单独不算测试。`mysql.json`117单元+37真实MySQL均0失败/错误/跳过，含8History查询与4History HTTP；`cli-workflow.json`14JVM、`tooling.json`27工具、book-final/book-release的9课/45文档/9区域及阅读门通过。`clean.json`从真实Git树`a60b0617626d3390e40a71a80f87ac3d6df8d465` archive通过117单元、37MySQL与旧12CLI，已真实发布。

## 失败记录、边界与未执行

保留原包Windows临时测试夹具CRLF导致的失败，修复写入LF后通过；保留原包reference-style/run.ps1签名策略阻塞（BLOCKED），不放宽策略，显式javac/java验证同源码通过。保留Wrapper生成命令参数引用失败后修正成功。保留出版工具漏识别JUnit包可见方法的失败，修正解析和补回归后通过。

本轮E03保留Windows子进程启动路径失败及记录器编码失败，修正工具后完整重跑，没有降低测试断言。干净验证的首次控制台编码失败也保留在 `reports/E03/clean-encoding-failure.json`，成功复验另存 `clean.json`。本机隔离MySQL下载、哈希、初始化与JDBC探针见 `reports/runtime/SETUP.md`；凭据只在受Git忽略的本机工具目录，不写入教材。

E04保留Servlet可序列化基类字段警告导致的严格编译失败，使用明确 `final transient` 边界后全套重跑，没有放宽 `-Werror`。工具临时Git夹具换行失败通过命令范围的 `core.autocrlf=false` 修正，未改全局Git配置，失败日志保留。

E06保留baseline-workflow真实新需求反例：已构建E05 CLI JAR仍通过旧12场景，却不支持controlled及新动作，新增2场景失败；不是E05已承诺契约错误，记录的工作树哈希与被执行旧JAR须区分。实读补强文件恢复的受控/取消状态断言，干净验证已执行；出版器方法/区域前缀混淆已改整行匹配并通过新增回归，27工具测试实际通过。

本轮未取得缺失的S01—S05原稿正文，使用包内来源提炼约束，不宣称读过原稿。Linux/macOS脚本和Wrapper没有实际执行（NOT_RUN）；E09事件、E10治理、E11模块化与E12分布式实验尚未验收。commit后精确断网实验未执行，普通重启/trigger故障与同key确认不冒充该实验。性能计时不包含HTTP，stock/业务写入仍完整回放，历史页不承诺跨请求快照。

当前提供整数件数规则、已承诺拒绝保护与可选持久化恢复；无参内存入口仍退出即丢失。旧file/mysql保持生命周期单写者，E07可靠模式采用每请求独立连接、同名合作短锁与journal/请求结果同事务；未提供key的新UUID没有调用者重试幂等保证，合作锁也不保护绕过协议的SQL写者。文件不承诺断电后的目录项耐久性，MySQL响应丢失可能未知提交；明确同key确认，不能换key盲目重试。E03历史本身没有并发事务/幂等，E07也没有外部异步副作用事务。历史阶段标签不移动，勘误应新增修订标签。

## 下一项具体工作

E08已发布，进入E09。E09已先行记录Change Design；最小矛盾是本地事实提交后，外部副作用可能失败或重复。下一步在成功命令同事务保存Outbox，本地投递与消费去重各保留持久事实，隔离证明投递失败/重复可恢复，避免以Mock或只打印消息宣称可靠事件。E09真实源码落地后执行 `./mvnw.cmd -B -Pmysql verify` 与实际入口实验，再写最终教材结论。

## E09 实际续交付

E09在同一源码加入成功完工typed事实、journal/outbox/请求结果同事务、本地独立收件去重与有界人工dispatcher。125单元、47真实MySQL集成、14CLI、5独立JVM投递/恢复已PASS；Git树6f9a757509c5027b30e110eb16df9644b916e334干净导出重跑125+47+12CLI通过，出版10课/50文档/10源码块和阅读门通过。真实标签/完整SHA由reports/GIT-RELEASES.json记录。入口book/01-系统演化/E09-事件/README.md；完整证据reports/E09-VERIFICATION.md。下一项E10身份/权限/审计与备份恢复。两dispatcher同时派送和远程通知尚未执行，旧未支持说明以本节后续交付为准。

## E10本轮执行与后续

实际CI140单元+69真实MySQL+14CLI、治理Web JAR及第二JVM80/10、有限migration V4→V5与runtime许可拒绝、audit真实trigger回滚通过。六表backup-current/restore逐值canonical相等、restored-function恢复原key/receipt/pending通过；重复恢复明确拒绝且六表不变。详见reports/E10-VERIFICATION.md与E10全部原始JSON/txt，失败输出保留。E10已实际发布era-10；E11也完成阅读及干净导出，随后立即推进E12独立收件进程实验。原正常教学库保持，fresh恢复测试库及ignored备份保留；未做Linux、远程CI、公网或PITR。

## E11本轮实际验收

51生产/27测试严格clean编译、140单元+69真实MySQL+14CLI、46工具、真实compiled架构0违规/无循环、临时实际javac禁止JDBC边检出、5事件JVM、2治理Web读取/重启80/10、restore快照保护与V3真实1597029548已通过。干净Git树566fd62feb3b36a42bec3c91f4f2705f33fa78bb archive重编译140+69+架构+旧12CLI通过；出版12课60文档12区域和阅读门通过。book-final保留CRLF失败，工作树仅补证据JSON恢复LF，book-release完整通过。下一项E12仅实验收件进程，默认模块化单体仍可独立运行。
