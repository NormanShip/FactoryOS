# FactoryOS：从命令行到可验证工程

当前已完成 E00—E11 十二个连续可运行版本，一份 Java 21 业务源码，真实 Git 标签保存历史。已实现命令行、对象规则、Maven/JUnit、文件/MySQL持久化、Servlet HTTP、Boot装配、显式受控审批/领料/质检/返工、可靠MySQL请求事务/并发/幂等、有界历史分页，以及可恢复本地完工Outbox与收件去重。`era-09`为`44061c362d5bfb44a511b05e1f44dff1506fd757`；E10治理与E11模块边界均已通过真实执行、阅读与干净导出验收。库存参照 `reference-style/` 仍是独立小例子，当前业务也不是完整 ERP。

## 从哪里阅读

先读 [阅读指南](book/00-阅读指南.md)，再按顺序阅读：

| 阶段 | 教材入口 | 代码标签 |
|---|---|---|
| E00 命令行世界 | [命令行工厂](book/01-系统演化/E00-命令行工厂/README.md) | `era-00` |
| E01 对象职责 | [库存与单据](book/01-系统演化/E01-对象职责/README.md) | `era-01` |
| E02 工程化 | [Maven与JUnit](book/01-系统演化/E02-工程化/README.md) | `era-02` |
| E03 持久化 | [文件与MySQL命令日志](book/01-系统演化/E03-持久化/README.md) | `era-03` |
| E04 网络 | [严格HTTP与Servlet](book/01-系统演化/E04-网络/README.md) | `era-04` |
| E05 框架 | [Boot装配与普通对象](book/01-系统演化/E05-框架/README.md) | `era-05` |
| E06 业务模型 | [审批、领料与质检](book/01-系统演化/E06-业务模型/README.md) | `era-06` |
| E07 可靠性 | [事务、并发与持久幂等](book/01-系统演化/E07-可靠性/README.md) | `era-07` |
| E08 性能 | [实测与有界历史分页](book/01-系统演化/E08-性能/README.md) | `era-08` |
| E09 事件 | [完工事实与可恢复收件](book/01-系统演化/E09-事件/README.md) | `era-09` |
| E10 治理 | [身份、审计与恢复](book/01-系统演化/E10-治理/README.md) | `era-10` |
| E11 模块化 | [边界与数据所有权](book/01-系统演化/E11-模块化/README.md) | `era-11` |

每课包含实际阅读符号、Change Design、正常与失败样例、练习/答案及独立阅读审查。当前源码在 `src/main/java/factoryos/`，从 `FactoryOS.main` → `run` → `application.Commands` → `domain` 库存/单据动作读取。

## 运行与验证

在项目根目录用 PowerShell7运行。脚本自动使用现有项目内 `.tools/jdk21`；新机器先准备 JDK21、PowerShell7、Python3.12+和Git，并为当前进程设置 JAVA_HOME/PATH。Wrapper首次运行需要联网，固定Maven3.9.16并验证SHA-256。

```powershell
pwsh -NoProfile -File run.ps1 -InputFile fixtures/golden-input.txt
pwsh -NoProfile -File test.ps1
```

第一个命令使用JDK21和Wrapper解析固定依赖后编译运行，最终库存 WOOD-BOARD=80、SHELF=10。第二个执行Wrapper编译/JUnit/构建、12个真实JVM CLI场景及绑定历史标签的教材检查；默认不运行真实MySQL集成，完整数据库验收需显式启用profile。

完整 `test.ps1` 必须在带 `.git` 与实际阶段标签的仓库中执行。`git archive` 或ZIP导出的源码没有Git历史，可使用 `run.ps1`、下面的Maven入口和 `tools/verify_cli.py` 验证业务；历史教材检查需回到原仓库。

直接使用工程入口：

```powershell
. ./tools/java-env.ps1
./mvnw.cmd -B verify
Get-Content -LiteralPath fixtures/golden-input.txt -Encoding UTF8 | java -jar target/factoryos-0.1.0.jar

# 当前机器的隔离教学数据库环境；其他机器配置自己的MySQL教学测试库。
. ./.tools/mysql-env.ps1
./mvnw.cmd -B -Pmysql verify

# 默认内存Boot入口；另一个终端向全新服务执行HTTP Golden。
pwsh -NoProfile -File serve.ps1 -Boot -Port 8080
# python tools/verify_http.py --base-url http://127.0.0.1:8080
```

普通CLI JAR与 `target/factoryos-0.1.0-web.jar` 分别服务命令行和Boot。后者用 `java -jar target/factoryos-0.1.0-web.jar --server.port=8080` 启动；不带 `-Boot` 的serve脚本仍提供原Servlet对照。HTTP服务强制回环、严格UTF-8 JSON与有限请求体。文件/MySQL必须显式选择：CLI的 `run.ps1 -StateFile PATH` 或 `-MySql`，Boot的 `--factoryos.store=file --factoryos.file=PATH` 或 `--factoryos.store=mysql`。Golden创建固定ID，需用新空工厂或新文件，已保存数据用查询恢复验证。

运行 `fixtures/failures-input.txt` 可观察拒绝与之后的状态；整批退出码1是预期失败。自动验收明确捕获并断言这一点，验收本身退出码0。所有输入按格式、编码、数量和当前业务规则验证。

## 保证、来源与证据

已发布主线承诺整数件数、采购原料、单原料生产单成品，原Golden可预期拒绝保持全部库存与单据事实。默认内存退出即丢失；显式文件或MySQL命令日志可在声明的故障边界恢复，真实新进程证据已执行。旧memory/file/mysql仍为单写者边界；E07新增显式reliable-mysql每请求独立连接、同名合作锁和journal/结果同事务，真实10领8/7实验及同key原结果已验收。CLI用 `run.ps1 -ReliableMySql` 与 `request KEY COMMAND`，Boot用 `--factoryos.store=reliable-mysql` 与Idempotency-Key Header。未提供key分配新UUID，不承诺调用者重试幂等；锁不保护绕过协议的直接SQL写者。文件不承诺断电目录项耐久性，数据库失去响应可能未知提交，显式同key确认机制不等于已执行精确commit后断网实验。金额、单位换算与完整制造流程未支持。

E05实际通过74项单元、6项真实MySQL集成、原12项独立JVM CLI、Boot Web JAR真实HTTP、MySQL HTTP及第二进程恢复，见 [E05执行证据](reports/E05-VERIFICATION.md)。E06实际通过96单元、8MySQL（失败/错误/跳过均0）、旧12加新2共14个CLI JVM、受控Boot Web JAR网络、27工具回归、阅读/出版及干净Git archive重跑96+8+旧12CLI，见 [E06执行证据](reports/E06-VERIFICATION.md)。受控流程由创建命令尾词controlled选择；旧无尾词OPEN流程与日志保持兼容，不能将其称为已经审批/质检。新增样例命令为 `run.ps1 -InputFile fixtures/workflow-input.txt` 与检查器 `--workflow`；后续未验收能力不计入这些历史结果。

E07实际通过105单元、25真实MySQL集成（0失败/错误/跳过），包括独立连接/HTTP并发、成功总量、真trigger回滚、同key并发/恢复、原拒绝/查询、两个隔离反例及独立CLI正常/失败/TAB/重启；额外可靠脚本、Web JAR重试与第二JVM查询、14普通workflow CLI、教材阅读/出版及干净archive复验通过，见 [E07执行证据](reports/E07-VERIFICATION.md)。

E08实际比较100002有效命令、四SQL变体与360原样本，保留已有PRIMARY并使用keyset；late SQL p50从OFFSET22.73ms到keyset0.50ms，该样本不代表HTTP或整个业务加速。真实旧V2产物→V3迁移、空白逐字历史HTTP、117单元/37MySQL集成（0失败/错误/跳过）、14CLI、27工具和9课/45文档/9区域出版均通过，Git树archive另重跑117+37+旧12CLI，见 [测量原样本](reports/E08/query-measurements.json)、[干净导出复验](reports/E08/clean.json) 与 [阅读审查](book/01-系统演化/E08-性能/REVIEW.md)。Boot显式mysql/reliable-mysql支持 `GET /history?kind=PURCHASE_RECEIVE&after=0&limit=100`，最多取101、返回100、每实例四读取槽；memory/file明确501。stock/业务写入全回放、跨页快照及缓存仍未支持。

实时状态见 [progress.json](progress.json)，实际运行与局限见 [HANDOFF.md](HANDOFF.md)。每条运行记录保留命令、退出码、时间、源码哈希和输出；源码、测试和教材均经过审查，历史由真实Git对象核对。

E09实际通过125单元、47真实MySQL集成、14CLI及五个fresh JVM创建/派送/重试/恢复80/10；真实Outbox、ledger、receipt与ack触发器覆盖分别提交与失败恢复，clean archive另重跑125+47+旧12CLI。见 [E09阅读审查](book/01-系统演化/E09-事件/REVIEW.md) 与 [干净复验](reports/E09/clean.json)。派送是显式人工批次，本地完整receipt按eventId/payload去重，未提供外部消息代理、后台循环或端到端exactly-once。

输入ZIP和解压目录原样保留。实际使用的是包内已注明来源的提炼约束，没有取得缺失原稿正文，见 [工作区决定](docs/09-WORKSPACE-DECISIONS.md)。`SHA256SUMS.txt` 只属于输入包与初始Git基线。原包脚本遇到签名策略时采用显式javac/java验证，不改系统策略。

E10治理入口使用显式governed-mysql，三个私有token固定viewer/operator/manager身份；受控单据审批、同key身份归属与共同事务审计已验证。140单元、69真实MySQL、14CLI、最小权限runtime HTTP/新JVM恢复，以及六表真实备份与全新恢复库比较和功能恢复通过。运行完整MySQL检查还需独立runtime/migration账号与token环境，见 tools/GOVERNANCE-OPERATIONS.md 和 reports/E10-VERIFICATION.md；默认内存入口保持可独立运行。

E11的实际compiled依赖图与生产SQL归属均通过；真实临时编译禁止JDBC边会被拒绝。140单元/69MySQL/14CLI、46工具测试、五个事件JVM、治理读取/重启、V3历史指纹与恢复库保护、Git archive重新构建已通过，见 [E11验证](reports/E11-VERIFICATION.md)。默认保持单Maven模块化单体，E12随后仅拆独立收件实验。
