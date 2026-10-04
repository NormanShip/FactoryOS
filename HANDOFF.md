# FactoryOS 实际交接

日期：2026-10-04，Asia/Shanghai。当前目录是唯一主线源码，原始ZIP和解压包未删除/覆盖，未修改全局Git配置、系统JDK或执行策略，未推送或公开仓库。

## 本次交付

E00最小命令行工厂：100块原料收货，10件成品×2块完工，结果80与10；拒绝非法数量、ID冲突、未知引用、超量、重复动作和溢出。E01将同一流程提取为物料、库存、采购单、生产任务和具体工厂目录。E02仅移动业务源码布局，加入固定Maven Wrapper与JUnit工程验证。E03在同一主线上增加成功命令日志，先严格UTF-8文件与新进程恢复，再替换为真实MySQL/Flyway的单写者持久化。各阶段有真实源码、正常/失败fixtures、阅读路线、Change Design、练习与答案、独立REVIEW和实际执行证据。

历史标签：E00 `era-00`＝`49a10d8`，E01 `era-01`＝`520648b`，E02 `era-02`＝`d2b06ab`，E03 `era-03`＝`a806b6c461f2e070f524533869c0fb0d44fe55d0`。发布清单 `reports/GIT-RELEASES.json` 由真实Git解析生成，四阶段均已有干净导出复验。前三课此前已从实际标签出版核对；E03发布前使用明确pending工作区核对，不能把这次结果说成已经从新标签复验。根 `progress.json` 保存实际阶段状态、完整commit与证据索引。

## 阅读与运行

从 `book/00-阅读指南.md` 阅读早期三课，再进入 `book/01-系统演化/E03-持久化/README.md`。当前主流程 `src/main/java/factoryos/FactoryOS.java`，持久化协调 `FactoryApplication.execute`，完工动作 `ProductionTask.complete`，数量规则 `Inventory.requireCanIssue/requireCanReceive`，相应测试在 `src/test/java/factoryos/`。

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

本机系统PATH原为Temurin17；脚本选用本项目已校验 `.tools/jdk21` 的Temurin21.0.12.1。新机器需自行准备JDK21并设置当前会话JAVA_HOME/PATH；Maven Wrapper3.3.4固定Maven3.9.16和发行SHA256。首次联网下载依赖，缓存仅是工具产物。E00—E02运行只依赖JDK；E03增加固定MySQL JDBC 9.4.0、Flyway11.20.0及其MySQL支持，领域对象仍是普通Java。完整出版/黑盒验收使用当前已有Python3.14.3；独立Git导出工具需Python3.12+。

失败输入 `fixtures/failures-input.txt` 的程序最终退出1，后续查询证明状态不变；这属于被捕获和断言的预期业务拒绝，验收命令退出0。

完整 `test.ps1` 还依赖Git与对应真实阶段标签，必须在保留 `.git` 的仓库内运行。无Git历史的archive/ZIP目录可运行业务、Wrapper verify和CLI验收；历史教材校验应在原仓库执行。默认Wrapper verify不包含真实MySQL检查，数据库完整验收必须明确运行 `-Pmysql verify`，缺配置会失败。

## 实际通过

E00：严格Java21编译、12个独立JVM CLI场景、11个CLI检查器测试、7个原包出版测试修复后通过、17个独立库存参照测试、隔离变异、真实Git树干净复验及阅读门。

E01：14个直接对象规则测试、同一12CLI场景、22个出版/验收器测试、隔离变异、9个对象相关源码的真实重构diff、干净Git树复验及阅读门。

E02：Wrapper verify的23个JUnit（14+9，0失败/错误/跳过）、生成JAR的12CLI场景、9业务源码与4fixtures逐字迁移验证、26个出版/验收器测试修复后通过、隔离变异、历史教材绑定检查、统一test.ps1入口、干净Git树重新构建及阅读门。详见 `reports/E00-VERIFICATION.md`、`E01-VERIFICATION.md`、`E02-VERIFICATION.md` 与各目录真实JSON/文本输出。

E03：51项单元测试、6项真实MySQL集成测试（失败/错误/跳过均0），原12项独立JVM CLI场景、独立进程文件恢复与拒绝、实际文件写入故障、真实另一JVM文件锁、MySQL新会话恢复及会话锁、阅读门、4课/20文档/4区域出版核对。`reports/E03/clean.json` 与 `clean.txt` 证明从真实Git树的archive重新执行51单元、6数据库与12CLI全部通过；详见 `reports/E03-VERIFICATION.md` 及 `mysql.json`、`cli.json`、`book.json`。

## 失败记录、边界与未执行

保留原包Windows临时测试夹具CRLF导致的失败，修复写入LF后通过；保留原包reference-style/run.ps1签名策略阻塞（BLOCKED），不放宽策略，显式javac/java验证同源码通过。保留Wrapper生成命令参数引用失败后修正成功。保留出版工具漏识别JUnit包可见方法的失败，修正解析和补回归后通过。

本轮E03保留Windows子进程启动路径失败及记录器编码失败，修正工具后完整重跑，没有降低测试断言。干净验证的首次控制台编码失败也保留在 `reports/E03/clean-encoding-failure.json`，成功复验另存 `clean.json`。本机隔离MySQL下载、哈希、初始化与JDBC探针见 `reports/runtime/SETUP.md`；凭据只在受Git忽略的本机工具目录，不写入教材。

本轮未取得缺失的S01—S05原稿正文，使用包内来源提炼约束，不宣称读过原稿。Linux/macOS脚本和Wrapper没有实际执行（NOT_RUN）；HTTP、独立并发事务、性能、事件、治理、模块化与分布式实验尚未验收。E04已先记录Change Design，E04—E12不计完成。

当前提供整数件数规则、已承诺拒绝保护与可选单写者持久化恢复；无参内存入口仍退出即丢失。文件不承诺断电后的目录项耐久性，MySQL响应丢失可能造成未知提交；重开诊断后再决定动作，不能盲目重试。E03没有多写者事务并发、请求幂等或异步副作用保证。历史阶段标签不移动，勘误应新增修订标签。

## 下一项具体工作

E04的设计已在 `book/01-系统演化/E04-网络/CHANGE-DESIGN.md`：固定Tomcat/JSON入口，回环 `POST /commands` 复用 `FactoryApplication.execute`，严格输入与明确400/404/409/503边界。下一步实现真实Servlet与HTTP客户端契约测试，回归 `mvnw.cmd -B -Pmysql verify`，真实HTTP运行同一Golden Path和拒绝后查询；源码落地后补准确网络运行命令、课程资产、出版与干净Git证据。
