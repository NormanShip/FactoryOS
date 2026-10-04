# FactoryOS：从命令行到可验证工程

当前完成 E00、E01、E02 三个连续可运行版本，一份 Java 21 业务源码，真实 Git 标签保存历史。库存参照 `reference-style/` 仍是独立小例子；本项目尚未实现数据库、网络或完整 ERP。

## 从哪里阅读

先读 [阅读指南](book/00-阅读指南.md)，再按顺序阅读：

| 阶段 | 教材入口 | 代码标签 |
|---|---|---|
| E00 命令行世界 | [命令行工厂](book/01-系统演化/E00-命令行工厂/README.md) | `era-00` |
| E01 对象职责 | [库存与单据](book/01-系统演化/E01-对象职责/README.md) | `era-01` |
| E02 工程化 | [Maven与JUnit](book/01-系统演化/E02-工程化/README.md) | `era-02` |

每课包含实际阅读符号、Change Design、正常与失败样例、练习/答案及独立阅读审查。当前源码在 `src/main/java/factoryos/`，从 `FactoryOS.main` → `run` → 命令解析 → 具体库存/单据动作读取。

## 运行与验证

在项目根目录用 PowerShell7运行。脚本自动使用现有项目内 `.tools/jdk21`；新机器先准备 JDK21、PowerShell7、Python3.12+和Git，并为当前进程设置 JAVA_HOME/PATH。Wrapper首次运行需要联网，固定Maven3.9.16并验证SHA-256。

```powershell
pwsh -NoProfile -File run.ps1 -InputFile fixtures/golden-input.txt
pwsh -NoProfile -File test.ps1
```

第一个命令只依赖JDK，最终库存 WOOD-BOARD=80、SHELF=10。第二个执行Wrapper编译/23个JUnit/构建、12个真实JVM CLI场景及绑定历史标签的教材检查。

完整 `test.ps1` 必须在带 `.git` 与 `era-00`、`era-01`、`era-02` 标签的仓库中执行。`git archive` 或ZIP导出的源码没有Git历史，可使用 `run.ps1`、下面的Maven入口和 `tools/verify_cli.py` 验证业务；历史教材检查需回到原仓库。

直接使用工程入口：

```powershell
. ./tools/java-env.ps1
./mvnw.cmd -B verify
Get-Content -LiteralPath fixtures/golden-input.txt -Encoding UTF8 | java -jar target/factoryos-0.1.0.jar
```

运行 `fixtures/failures-input.txt` 可观察拒绝与之后的状态；整批退出码1是预期失败。自动验收明确捕获并断言这一点，验收本身退出码0。所有输入按格式、编码、数量和当前业务规则验证。

## 保证、来源与证据

仅承诺单线程进程内、整数件数、采购原料、单原料生产单成品。可预期拒绝不留下库存/订单半更新；没有并发、崩溃恢复、金额或单位换算保证，退出后重启为空工厂。

实时状态见 [progress.json](progress.json)，实际运行与局限见 [HANDOFF.md](HANDOFF.md)。每条运行记录保留命令、退出码、时间、源码哈希和输出；源码、测试和教材均经过审查，历史由真实Git对象核对。

输入ZIP和解压目录原样保留。实际使用的是包内已注明来源的提炼约束，没有取得缺失原稿正文，见 [工作区决定](docs/09-WORKSPACE-DECISIONS.md)。`SHA256SUMS.txt` 只属于输入包与初始Git基线。原包脚本遇到签名策略时采用显式javac/java验证，不改系统策略。
