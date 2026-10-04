# FactoryOS：可运行的软件演化教材

FactoryOS 用一份 Java 21 源码演示 E00—E12 十三个语义阶段：从命令行工厂到有明确模块边界的单体，再隔离一个独立收件进程实验。每阶段通过真实 Git 标签保存，配套正常与失败样例、Change Design、阅读路线、练习、答案和执行证据。

E00—E12 均已验收，`era-00` 至 `era-12` 十三个真实标签已建立。最终阶段实际通过140项单元、71项真实MySQL集成，独立网络实验550条断言/12场景/7收件JVM，以及干净Git导出、独立阅读和整书核对。状态见 [progress.json](progress.json)、[交接说明](HANDOFF.md) 与 [真实发布清单](reports/GIT-RELEASES.json)。库存风格参照 `reference-style/` 是独立小例子，FactoryOS 也没有承诺完整 ERP。

## 阅读入口与历史版本

先读 [阅读指南](book/00-阅读指南.md)，再沿主线逐课阅读。每课的代码摘录来自真实源码；早期课应切到对应标签阅读，不能用当前终态替代历史实现。

| 阶段 | 教材入口 | 历史标签 |
|---|---|---|
| E00 命令行世界 | [命令行工厂](book/01-系统演化/E00-命令行工厂/README.md) | `era-00` |
| E01 对象职责 | [库存与单据](book/01-系统演化/E01-对象职责/README.md) | `era-01` |
| E02 工程化 | [Maven 与 JUnit](book/01-系统演化/E02-工程化/README.md) | `era-02` |
| E03 持久化 | [文件与 MySQL 命令日志](book/01-系统演化/E03-持久化/README.md) | `era-03` |
| E04 网络 | [严格 HTTP 与 Servlet](book/01-系统演化/E04-网络/README.md) | `era-04` |
| E05 框架 | [Boot 装配与普通对象](book/01-系统演化/E05-框架/README.md) | `era-05` |
| E06 业务模型 | [审批、领料与质检](book/01-系统演化/E06-业务模型/README.md) | `era-06` |
| E07 可靠性 | [事务、并发与持久幂等](book/01-系统演化/E07-可靠性/README.md) | `era-07` |
| E08 性能 | [实测与有界历史分页](book/01-系统演化/E08-性能/README.md) | `era-08` |
| E09 事件 | [完工事实与可恢复收件](book/01-系统演化/E09-事件/README.md) | `era-09` |
| E10 治理 | [身份、审计与恢复](book/01-系统演化/E10-治理/README.md) | `era-10` |
| E11 模块化 | [边界与数据所有权](book/01-系统演化/E11-模块化/README.md) | `era-11` |
| E12 分布式实验 | [独立收件进程](book/01-系统演化/E12-分布式实验/README.md) | `era-12` |

完整 commit、tree 与干净复验索引集中记录在 [GIT-RELEASES.json](reports/GIT-RELEASES.json)，不在本文复制另一套 SHA 清单。标签不可移动，勘误应新增修订标签。

`era-12-r1`只修订发布记录检查器对早期清单的读取；阶段仍为十三个，默认业务与网络实验未改。修订原因和实际失败/重跑见 [发布检查修订](reports/releases/RELEASE-CHECK-CORRECTION.md)。

当前默认流程从 `FactoryOS.main` → `application.Commands` → `domain.Factory` → 库存与单据动作阅读。持久化看 `application.FactoryApplication` 和 `persistence.JdbcRequestService`；HTTP 看 `web.FactoryWeb`、`WebConfiguration` 与两个 Controller；事件看 `persistence.events.OutboxDispatcher`。E12 的网络实现与故障入口仅在 `experiments/distributed/`，默认 Maven 制品仍可独立运行。

## 默认运行与验证

在仓库根目录使用 PowerShell 7。脚本优先选用现有项目内 JDK 21；新机器准备 JDK 21、PowerShell 7、Python 3.12+ 和 Git，并设置当前会话的 `JAVA_HOME/PATH`。本机出版工具实际使用既有 Python 3.14.3；Python 不属于业务运行依赖。Wrapper 固定 Maven 3.9.16，首次解析依赖需要联网。

```powershell
pwsh -NoProfile -File run.ps1 -InputFile fixtures/golden-input.txt
pwsh -NoProfile -File run.ps1 -InputFile fixtures/workflow-input.txt

# 默认本地 CI：Maven、架构、14 个 CLI 场景与教材引用。
pwsh -NoProfile -File tools/ci-verify.ps1

# 直接工程入口。
. ./tools/java-env.ps1
./mvnw.cmd -B verify
Get-Content -LiteralPath fixtures/golden-input.txt -Encoding UTF8 |
    java -jar target/factoryos-0.1.0.jar
```

原 Golden 最终为 WOOD-BOARD=80、SHELF=10；受控样例通过显式 `controlled` 选择审批、领料和质检流程。失败样例 `fixtures/failures-input.txt` 的业务进程退出 1 是预期拒绝，之后的查询证明状态保护；检查器断言这些结果后自身退出 0。演示创建固定 ID，应使用全新内存世界、新文件或明确自有的合成教学库。

默认 CI 不运行 MySQL profile 或独立网络实验，会明确报告数据库检查未执行。原 `test.ps1` 仍可用，但它的 CLI 部分检查原 12 场景；完整受控场景由上述 CI 的 `--workflow` 验证。

```powershell
# 默认内存 Boot；不带 -Boot 可运行 Servlet 对照。
pwsh -NoProfile -File serve.ps1 -Boot -Port 8080

# verify 已生成独立 Web JAR 后也可直接启动。
java -jar target/factoryos-0.1.0-web.jar --server.port=8080
```

HTTP 强制回环、严格 UTF-8 JSON 和有限输入。显式持久化选择为 CLI 的 `-StateFile PATH`、`-MySql` 或 `-ReliableMySql`，以及 Boot 的 `--factoryos.store=file|mysql|reliable-mysql|governed-mysql`；file 还需 `--factoryos.file=PATH`。治理模式要求三个私有角色 token，所有 commands/history 方法都先认证，不能凭请求体自行指定身份。

## 完整本机 MySQL 与网络实验

以下命令使用本交付机器已保存的私有配置，不包含密码或 token。新机器须先按 [治理操作说明](tools/GOVERNANCE-OPERATIONS.md) 准备自有隔离 MySQL、当前迁移、维护/runtime/migration 账号与角色 token；收件账号通过 `tools/initialize-receipt-experiment.ps1` 单独创建，已由该工具创建的配置才使用 `-ReuseExisting`。缺配置应失败，不自动跳过或回退内存。

```powershell
. ./tools/java-env.ps1
. ./.tools/mysql-env.ps1
. ./.tools/governance/runtime-env.ps1
. ./.tools/governance/migration-env.ps1
. ./.tools/governance-token-env.ps1
. ./.tools/governance/receipt-env.ps1

pwsh -NoProfile -File tools/ci-verify.ps1 -MySql -Distributed
```

这些私有文件被 Git 忽略，不能复制进公开报告。整套集成测试保留维护账号的 `FACTORYOS_JDBC_*`；不要在测试前用 runtime 覆盖它。E12 自动实验只接受 `factoryos_teaching_test`、三个独立账号与初始空事实，清理前再次核对本轮合成事实归属；不要对用户业务库执行它。停止同库写入者后串行运行，不能同时运行另一套集成测试、备份或 dispatcher。

CI 在默认主线验证之后手工编译隔离实验，并保存 `target/distributed-evidence/`。单独重复实验的准确入口为：

```powershell
./mvnw.cmd -B dependency:build-classpath '-Dmdep.outputFile=target/classpath.txt'
python tools/verify_distributed.py --report-dir target/distributed-evidence
```

`-Distributed` 必须同时指定 `-MySql`。从真实发布的 Git 树重新构建并执行同一实验：

```powershell
python tools/verify_clean.py --ref era-12 --maven --mysql --architecture --distributed
python tools/verify_releases.py
```

历史教材检查依赖原仓库的 `.git` 和阶段标签；无 Git 历史的 ZIP/archive 可运行 Maven、业务与独立实验，教材历史引用核对须回到原仓库。干净导出工具会继承当前进程的上述私有环境。

## 保证与边界

领域规则承诺整数件数、采购原料、单原料生产单成品及拒绝后的状态保护。普通内存退出即丢失，旧 file/mysql 仍是单写者生命周期。reliable/governed MySQL 每请求独立连接，合作短锁协调完整 journal 回放，命令、结果、审计与 Outbox 同事务；不提供 key 时分配 UUID，不保证调用者重试幂等，合作锁也不保护绕过协议的 SQL 写者。

历史查询使用 keyset，最多取 101、返回 100，游标以字符串传输；不承诺跨页快照或 stock/业务写入加速。E08 原始测量保留在 [query-measurements.json](reports/E08/query-measurements.json)，复合索引未证明必要，因此生产只保留已有 PRIMARY。

完工 receipt 独立提交，只有明确收件结果才确认 Outbox；同 ID 与完整 payload 去重拒绝冲突，不宣称端到端 exactly-once。E12 的新边界是独立收件 JVM 的生命周期与网络确认失败，收件停机时核心仍提交是 E09 已有能力。两个进程共享同一 MySQL schema，不能称为数据库故障隔离。客户端限制整次完整响应时间与字节数；JDK HttpServer 的有限线程/队列和请求字节数不证明慢 body 读取时间有界，因此服务器仅用于可信回环实验。

金额、单位换算、完整制造流程、外部 MQ、跨机公网部署、TLS、公网生产身份治理与 PITR 未支持；Linux/macOS 与远程 CI 未实际验证。文件持久化不承诺断电后的目录项耐久性。治理 history 已认证授权，但没有承诺每次历史读取的持久访问审计。

本轮保留输入 ZIP 与解压资产，只实际读取包内已注明来源的提炼约束，没有取得缺失原稿正文。[来源决定](docs/01-SOURCE-DECISIONS.md) 描述编包来源，[工作区决定](docs/09-WORKSPACE-DECISIONS.md) 记录本轮读取边界；`SHA256SUMS.txt` 只对应输入包与初始基线。历史失败与修复证据、当前待验收项和后续可选工作见 [HANDOFF.md](HANDOFF.md)。
