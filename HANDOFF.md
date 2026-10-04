# FactoryOS 实际交接

日期：2026-10-04，Asia/Shanghai。当前目录是唯一主线源码，原始ZIP和解压包未删除/覆盖，未修改全局Git配置、系统JDK或执行策略，未推送或公开仓库。

## 本次交付

E00最小命令行工厂：100块原料收货，10件成品×2块完工，结果80与10；拒绝非法数量、ID冲突、未知引用、超量、重复动作和溢出。E01将同一流程提取为物料、库存、采购单、生产任务和具体工厂目录。E02仅移动业务源码布局，加入固定Maven Wrapper与JUnit工程验证。各阶段有真实源码、正常/失败fixtures、阅读路线、Change Design、练习与答案、独立REVIEW和实际执行证据。

历史标签：E00 `era-00`＝`49a10d8`，E01 `era-01`＝`520648b`，E02 `era-02`＝`d2b06ab`。发布清单 `reports/GIT-RELEASES.json` 由真实Git解析生成，三个发布标签均已从干净导出目录复验通过；三课出版检查也已使用实际标签通过，未使用pending豁免。根 `progress.json` 保存实际阶段状态、完整commit与证据索引。

## 阅读与运行

从 `book/00-阅读指南.md` 进入三课；当前主流程 `src/main/java/factoryos/FactoryOS.java`，完工动作 `ProductionTask.complete`，数量规则 `Inventory.requireCanIssue/requireCanReceive`，相应测试在 `src/test/java/factoryos/`。

在根目录：

```powershell
pwsh -NoProfile -File run.ps1 -InputFile fixtures/golden-input.txt
pwsh -NoProfile -File test.ps1
. ./tools/java-env.ps1
./mvnw.cmd -B verify
Get-Content -LiteralPath fixtures/golden-input.txt -Encoding UTF8 | java -jar target/factoryos-0.1.0.jar
```

本机系统PATH原为Temurin17；脚本选用本项目已校验 `.tools/jdk21` 的Temurin21.0.12.1。新机器需自行准备JDK21并设置当前会话JAVA_HOME/PATH；Maven Wrapper3.3.4固定Maven3.9.16和发行SHA256。首次联网下载依赖，缓存仅是工具产物；只有JDK是业务运行依赖。完整出版/黑盒验收使用当前已有Python3.14.3；独立Git导出工具需Python3.12+。

失败输入 `fixtures/failures-input.txt` 的程序最终退出1，后续查询证明状态不变；这属于被捕获和断言的预期业务拒绝，验收命令退出0。

完整 `test.ps1` 还依赖Git与三个真实阶段标签，必须在保留 `.git` 的仓库内运行。无Git历史的archive/ZIP目录可运行业务、Wrapper verify和CLI验收；历史教材校验应在原仓库执行。

## 实际通过

E00：严格Java21编译、12个独立JVM CLI场景、11个CLI检查器测试、7个原包出版测试修复后通过、17个独立库存参照测试、隔离变异、真实Git树干净复验及阅读门。

E01：14个直接对象规则测试、同一12CLI场景、22个出版/验收器测试、隔离变异、9个对象相关源码的真实重构diff、干净Git树复验及阅读门。

E02：Wrapper verify的23个JUnit（14+9，0失败/错误/跳过）、生成JAR的12CLI场景、9业务源码与4fixtures逐字迁移验证、26个出版/验收器测试修复后通过、隔离变异、历史教材绑定检查、统一test.ps1入口、干净Git树重新构建及阅读门。详见 `reports/E00-VERIFICATION.md`、`E01-VERIFICATION.md`、`E02-VERIFICATION.md` 与各目录真实JSON/文本输出。

## 失败记录、边界与未执行

保留原包Windows临时测试夹具CRLF导致的失败，修复写入LF后通过；保留原包reference-style/run.ps1签名策略阻塞（BLOCKED），不放宽策略，显式javac/java验证同源码通过。保留Wrapper生成命令参数引用失败后修正成功。保留出版工具漏识别JUnit包可见方法的失败，修正解析和补回归后通过。

本轮未取得缺失的S01—S05原稿正文，使用包内来源提炼约束，不宣称读过原稿。Linux/macOS脚本和Wrapper没有实际执行（NOT_RUN），真实MySQL、HTTP、并发及性能实验没有执行。E03—E12不计完成。

当前仅保证单线程进程内整数件数规则与可预期拒绝保护；退出后为空仓，不能处理持久化、并发或崩溃恢复。历史阶段标签不移动，勘误应新增修订标签。

## 下一项具体工作

E03先写针对状态退出即丢失的Change Design，以当前Golden Path建立文件保存/新进程恢复的特征测试；损坏文件必须明确失败，禁止静默创建空工厂。先实现文件阶段并验证，再根据查询/关系/更新的真实矛盾引入JDBC/MySQL存储边界，真实数据库不可用时记录BLOCKED，不用H2或内存替代数据库结论。
