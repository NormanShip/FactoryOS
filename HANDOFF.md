# FactoryOS 实际交接

日期：2026-10-04，Asia/Shanghai。当前目录是唯一持续演化的业务源码；输入 ZIP 与解压包保留。未改全局 Git 配置、系统 JDK 或执行策略，未推送或公开仓库。

## 当前交付状态

E00—E12 已通过行为、阅读、教材和干净 Git 导出验收，十三个不可重用标签均真实建立。E12 正常网络实现、独立 JVM 入口和隔离故障实验已完成，以下结果均实际执行。历史结果不能替代这一轮的实际运行：

| 最终检查 | 当前记录 |
|---|---|
| 核心 JUnit / 真实 MySQL | 140 单元、71 真实 MySQL，失败/错误/跳过均 0；52 生产文件、27 测试文件。[实际记录](reports/E12/maven-current.json) |
| 独立 JVM / HTTP / MySQL 网络实验 | 严格编译 4 main、5 test；实际 550 断言、12 场景、7 个独立收件 JVM 全部退出、0 跳过。[summary](reports/E12/distributed/summary.json) / [协调日志](reports/E12/distributed/coordinator.log) |
| CLI / 工具 / 架构 | 14 CLI、46 工具测试、架构 0 违规及真实禁止边变异检出通过。[CLI](reports/E12/cli-workflow.json) / [工具](reports/E12/tooling.json) / [架构](reports/E12/architecture-current.json) / [变异](reports/E12/architecture-mutation.json) |
| 统一 CI / 教材出版 / 独立阅读 | 140/71、网络550/12/7、14CLI、架构与13课/65文档/13源码块全部PASS，独立八项阅读维度PASS。[CI](reports/E12/ci-complete.json) / [出版](reports/E12/book-final.json) / [阅读](book/01-系统演化/E12-分布式实验/REVIEW.md) |
| 干净 Git archive 重建及网络复验 | Git树317d037d56c78e1afa175ac2df8bb095cf2b0374重新编译52生产/27测试、140/71、架构、网络550/12/7及旧12CLI全部PASS；14CLI由统一CI另证明。[clean](reports/E12/clean.json) |
| E12 发布 | `era-12`＝`669ad1c180990278f02429679f98b7fc6bec7c34`；实际Git解析，业务/实验/构建运行器与clean树一致。完整清单见 [GIT-RELEASES](reports/GIT-RELEASES.json) |

十三阶段的阅读顺序和 `era-00` 至 `era-12` 见 [README](README.md)。完整commit、tree、证据与不可移动标签以 [reports/GIT-RELEASES.json](reports/GIT-RELEASES.json) 为准；机器可读状态在 [progress.json](progress.json)，下一阶段为null。`tools/verify_releases.py`逐个解析真实标签，核对十三阶段的状态、SHA/tree及成功clean记录；它检查记录一致性，不代替行为与阅读门。

发布后整书实际从十三个标签核对13课/65文档/13源码块，见 [book-release](reports/E12/book-release.json)。发布记录辅助检查器修复了E00—E02早期清单读取：保留 [首次失败](reports/releases/all-stages.json)，[修复后实际核对](reports/releases/all-stages-current.json)全部通过；只修辅助工具，核心/实验/构建/CI/clean未改。修订另建`era-12-r1`，没有移动阶段标签，见 [修订记录](reports/releases/RELEASE-CHECK-CORRECTION.md)。

## 本轮交付内容与阅读地图

E00—E02 先形成命令行世界、对象职责和 Maven/JUnit 工程；E03—E05 再加入文件/MySQL日志、严格 Servlet HTTP 和 Boot 装配；E06 增加显式受控审批、领料、质检、返工与取消；E07 加入事务、真实并发与持久请求 key；E08 实测后引入有界 keyset 历史；E09 保存 typed 完工事实与可恢复收件；E10 增加身份、权限、事务审计、最小权限与备份恢复；E11 用真实 compiled 依赖图约束模块和 SQL 归属。每一阶段的完整数量与原始输出在 `reports/E00-VERIFICATION.md` 至 `reports/E11-VERIFICATION.md`，不把各次历史测试数相加成当前测试数。

E12 仅将一个收件边界放进独立进程，默认仍是单 Maven 模块化单体，没有网络拆分要求、故障开关或新增生产依赖。成功事实在核心先提交，收件与 ACK 保持分别提交；故障入口只在实验 test 源码中。

| 阅读目的 | 实际入口 |
|---|---|
| 教材顺序与每课路线 | [book/00-阅读指南.md](book/00-阅读指南.md) |
| 默认命令行与业务规则 | `FactoryOS` → `application.Commands` → `domain.Factory`、库存与单据 |
| 可靠请求事务与权限审计 | `persistence.JdbcRequestService`；`governance.AccessPolicy` |
| 完工事实、收件与 ACK | `events.CompletionSink` → `persistence.events.OutboxDispatcher` / `JdbcCompletionConsumer` |
| 正常第二 JVM 与严格网络协议 | `experiments/distributed/src/main/java/factoryos/experiment/distributed/` |
| 进程闸门与真实故障协调 | `experiments/distributed/src/test/java/factoryos/experiment/distributed/` |
| E12 因果链与实验边界 | [E12 Change Design](book/01-系统演化/E12-分布式实验/CHANGE-DESIGN.md) |

E11 兼容 CLI 入口保留，业务 parser 在 `application.Commands`；V3 Java migration 与 `history.CommandKind` 原 FQN 冻结。模块搬包没有重写 SQL、业务输出或历史 migration。

## 运行命令

在根目录用 PowerShell 7：

```powershell
pwsh -NoProfile -File run.ps1 -InputFile fixtures/golden-input.txt
pwsh -NoProfile -File run.ps1 -InputFile fixtures/workflow-input.txt
pwsh -NoProfile -File tools/ci-verify.ps1

. ./tools/java-env.ps1
./mvnw.cmd -B verify
```

默认 CI 检查普通构建、真实 compiled 架构、14 个 CLI 场景和历史教材，明确 MySQL 未执行。直接 Wrapper 的普通 `verify` 不包含数据库 profile，也不编译 E12 隔离实验。原 `test.ps1` 继续保留，其 CLI 入口为旧 12 场景。

本机完整检查须加载现有私有环境，再串行运行：

```powershell
. ./tools/java-env.ps1
. ./.tools/mysql-env.ps1
. ./.tools/governance/runtime-env.ps1
. ./.tools/governance/migration-env.ps1
. ./.tools/governance-token-env.ps1
. ./.tools/governance/receipt-env.ps1

pwsh -NoProfile -File tools/ci-verify.ps1 -MySql -Distributed

# 核心已构建后独立重跑；报告写入构建目录。
./mvnw.cmd -B dependency:build-classpath '-Dmdep.outputFile=target/classpath.txt'
python tools/verify_distributed.py --report-dir target/distributed-evidence

# 从已经发布的真实标签重新构建。
python tools/verify_clean.py --ref era-12 --maven --mysql --architecture --distributed
python tools/verify_releases.py
```

新机器不会从 Git 获得 `.tools/` 凭据；先按 [治理操作说明](tools/GOVERNANCE-OPERATIONS.md) 配置自有隔离实例和独立账号，再用 `initialize-receipt-experiment.ps1` 创建收件账号。既有 owned 配置使用 `-ReuseExisting`，不得删除私有 metadata 后盲目重建。整套测试保留维护 `FACTORYOS_JDBC_*`，runtime/migration/receipt 各使用自己的前缀；不要把 runtime 映射覆盖维护变量后运行故障测试。

网络实验要求明确的 `factoryos_teaching_test`、初始空事实、三个独立账号和私有收件 token，清理前核对本轮合成事实。停止同库写入者后运行，不能与另一次集成测试、备份或 dispatcher 并行。工具不清理用户业务库；账号、密码、token、备份和原始数据快照仅保留在 ignored 私有目录。

完整教材核对需要保留 `.git` 与历史标签；archive/ZIP 导出可运行核心与网络实验，历史教材引用须回原仓库检查。干净导出只取实际 Git 树并继承当前进程环境，不能包含未提交工作区文件。

## 已发布证据与保留的失败

E11历史结果为140单元、69真实MySQL、14CLI、46工具，并通过架构、禁止JDBC边、V3指纹、事件/治理新JVM和干净导出，见 [E11验证](reports/E11-VERIFICATION.md)。E10六表备份与全新库恢复逐值比较、功能恢复及拒绝已有恢复库见 [E10验证](reports/E10-VERIFICATION.md)。当前E12结果见 [E12完整验证](reports/E12-VERIFICATION.md)，不把历史测试数相加成当前测试数。

| 保留记录 | 说明 |
|---|---|
| [原参照 Windows 脚本记录](reports/E00/reference-windows.json) | 原签名策略阻塞保留，未放宽系统策略；另以显式 javac/java 验证参照源码 |
| [Wrapper生成](reports/E02/wrapper-generation.json) / [干净导出编码失败](reports/E03/clean-encoding-failure.json) | 工具引用及控制台编码失败原样保留，修复后的结果另存 |
| [Servlet严格编译失败](reports/E04/mysql-compile-serial-failure.json) / [工具换行失败](reports/E04/tooling-archive-newline-failure.json) | 保留原失败，不降低 `-Werror` 或改全局 Git 配置 |
| [受控需求旧版反例](reports/E06/baseline-workflow.json) / [无投递旧版反例](reports/E09/baseline-no-delivery.json) | 旧产物不支持新能力，不是其已承诺行为错误 |
| [身份契约旧版反例](reports/E10/baseline-no-identity-contract.json) | 明确区分无治理旧模式与新增 governed 入口；首次 probe 自身失败也保留在 E10 目录 |
| [E11出版失败](reports/E11/book-final.json) / [修复后发布核对](reports/E11/book-release.json) | 证据 JSON 换行修复后重跑，没有移动历史标签 |
| [E12旧产物记录](reports/E12/baseline-artifact.json) / [远程边界反例](reports/E12/baseline-no-remote-sink.json) | 使用实际 E11 产物，不把新增网络能力不足写成旧本地契约错误 |

文件与真实 MySQL 故障、触发器回滚、并发和恢复原始记录均保留在各阶段报告目录；当前验收若失败，应保留失败输出并另存修复后的完整运行，不覆盖失败证据。

## 来源、安全边界与未执行

本轮未取得 S01—S05 原稿正文，仅使用执行包中注明来源的提炼约束；[来源决定](docs/01-SOURCE-DECISIONS.md) 的检索说明属于编包过程，[工作区决定](docs/09-WORKSPACE-DECISIONS.md) 才是本轮读取事实。`SHA256SUMS.txt` 对应输入包与初始基线，不是当前工程源码总校验。库存参照不等于完整 FactoryOS。

默认内存停止即丢失；旧 file/mysql 是单写者生命周期。可靠模式的锁只协调合作调用者，同 key 用于确认未知提交；无 key 的 UUID 不保证调用者重试幂等，不能换 key 盲目重试。文件没有断电目录项耐久性承诺。history 使用有界 keyset，但跨页快照、stock/业务写入性能改进及每次读取的持久访问审计未支持。

E12 只实验独立收件 JVM，两个进程仍共享同一 MySQL 实例/schema。客户端约束完整响应的时间与字节数；有限服务端线程/队列及请求字节数不能证明慢 body 读取时间有界。网络失败不转为 ACK，receipt 按事件 ID 与完整事实去重；不宣称端到端 exactly-once、数据库故障隔离或独立扩容收益。核心未知提交的精确断网实验，不能由收件 commit 后响应丢失实验代替。

Linux/macOS、远程 CI、跨机公网/TLS、独立数据库、外部消息代理、线上热备及 PITR 均未执行或未支持。金额、单位换算与完整制造业务未建模。故障注入只在隔离实验入口，默认入口不存在教学故意错误。

没有阻塞本冻结主线的剩余项。原参照Windows脚本的签名策略BLOCKED保留，已用显式javac/java验证同源码，不放宽系统策略；它不是FactoryOS阶段验收。MySQL本机自有进程仍在运行，按reports/runtime/SETUP.md的已提供入口启停，不安装系统服务。普通教学库、既有恢复库和私有备份保留；本轮仅串行管理明确合成测试事实。

## 下一项具体工作

这条冻结的 E00—E12 主线已完成，不虚构 E13，也不承诺后台继续。

主线完成后的下一项具体扩展可以先补“核心 MySQL 提交后响应丢失”实验：本轮网络证据只覆盖独立收件 commit 后响应丢失，不能据此推导核心事务也已接受同一故障验证。另立 Change Design，以真实连接/进程边界同步提交、丢失响应和同 key 确认，保留原库与失败证据，不新增虚构阶段。跨平台、跨机或新业务也应由用户另行选择范围。
