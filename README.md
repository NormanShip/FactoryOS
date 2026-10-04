# FactoryOS：可运行的工厂演化教材

一份持续演化的 Java 21 源码，从命令行工厂逐阶段引入必要设计。实时状态见 [progress.json](progress.json)，每课都绑定真实 Git 标签。`reference-style/` 只是局部库存风格参照。

先读 [阅读指南](book/00-阅读指南.md)，再读 [E00 命令行工厂](book/01-系统演化/E00-命令行工厂/README.md)。当前目录是唯一主线；输入 ZIP 和解压目录原样保留。没有取得缺失的原稿正文，使用包内提炼约束，见 [工作区决定](docs/09-WORKSPACE-DECISIONS.md)。

需要 JDK 21。Windows 当前进程可设置 JAVA_HOME/PATH，或使用项目内 `.tools/jdk21`。在项目根目录运行：

```powershell
pwsh -NoProfile -File run.ps1 -InputFile fixtures/golden-input.txt
pwsh -NoProfile -File test.ps1
```

Golden Path 的最终库存为 WOOD-BOARD 80、SHELF 10。运行 `fixtures/failures-input.txt` 可观察失败与拒绝后的状态，整批退出码1；黑盒验收捕获并断言这个预期失败，验收自身退出码0。只有 JDK 是业务运行依赖；Python 是出版与黑盒验收工具。

当前只支持单线程内存、整数件数、一种原料组成一种成品；退出后状态丢失。未提供数据库、并发、HTTP、金额、单位换算或终态 ERP 能力。

每阶段记录真实自动检查和独立阅读审查。原包脚本遇到本机签名策略时使用显式 javac/java 路径，不修改全局策略。`SHA256SUMS.txt` 属于保留的输入包与初始 Git 基线，不是演化后文件清单。
