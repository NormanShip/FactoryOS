# FactoryOS 教材型源码：Codex 执行包

## 这份包交付什么

这是一组让 Codex 实现、整理和审查 FactoryOS 教材配套源码的文件。核心目标不是“多写代码”，而是让代码具备可读的主线、精确的行为契约、真实的运行证据，以及能逐课追踪的演化历史。

本包包含任务书、长期工作协议、代码品味规范、十三阶段路线、验收规则、课时模板，以及一个可运行的 Java 21 库存风格样例。**它不是已经实现全部时代的 FactoryOS。** `progress.json` 中所有 FactoryOS 阶段初始状态都是 `not_started`。

## 最直接的使用方法

新建项目时，将本包解压到准备让 Codex 工作的目录，在该目录启动 Codex，提交 [启动指令](START_HERE.md) 中的正文。无需先手工创建 Spring 工程。

已有 FactoryOS 仓库时，先把本包放在仓库旁边，向 Codex 提供本包路径和仓库路径。让它阅读、审查后按差异合并；**不要直接覆盖已有 `AGENTS.md`、README、进度文件或同名目录。**

主要入口是 [实施任务书](FactoryOS-Codex-实施任务书.md)。根目录的 [AGENTS.md](AGENTS.md) 保存短而稳定的工作规则，长规则保留在独立 Markdown 中。

## 主要文件

| 文件 | 作用 |
|---|---|
| [START_HERE.md](START_HERE.md) | 直接给 Codex 的启动指令 |
| [FactoryOS-Codex-实施任务书.md](FactoryOS-Codex-实施任务书.md) | 目标、交付结构、执行闭环、完成标准 |
| [来源与编排决定](docs/01-SOURCE-DECISIONS.md) | 已读文档的提炼、路线冲突和本次选择 |
| [代码品味](docs/02-CODE-TASTE.md) | 命名、结构、注释、错误、抽象、测试的具体规则 |
| [教材交付协议](docs/03-TEACHING-DELIVERY.md) | 章节、源码、测试、diff、历史版本怎样对应 |
| [时代路线](docs/04-ERA-ROADMAP.md) | E00—E12 的触发条件、最小变化和验收 |
| [验收标准](docs/05-ACCEPTANCE.md) | 不变量、故障实验、证据和人工审阅 |
| [执行计划](docs/06-EXECUTION-PLAN.md) | 新建、改造、阶段推进和断点交接 |
| [风格样例导读](docs/07-REFERENCE-STYLE-REVIEW.md) | 怎样从一个小对象读出代码品味 |
| [外部参考](docs/08-REFERENCES.md) | 官方规则和本项目自定规则的区别 |
| `templates/` | 每课、Change Design、审查、交接模板 |
| `reference-style/` | Java 21 库存对象、示例和测试；不依赖第三方库 |
| `tools/verify_pack.py` | 文档结构、源码引用、清单与样例运行校验 |
| `tools/check_reference_mutation.py` | 在临时副本中验证测试能抓住一个真实逻辑缺陷 |
| [验证记录](evidence/PACK-VALIDATION.md) | 本次实际执行结果，以及明确未验证的范围 |

## 先看一眼目标代码

打开 `reference-style/src/factoryos/example/Inventory.java`，然后阅读对应测试与风格导读。它刻意不包含 Service 接口、DTO 转换层、Spring 容器和 Repository，因为这个局部示例没有这些需求。

Windows / PowerShell：

```powershell
powershell -NoProfile -File .\reference-style\run.ps1
```

Linux / macOS / Git Bash（须有可用的 JDK 21 或更高版本）：

```bash
bash reference-style/run.sh
```

有 Python 3.10 或更高版本时，可以检查整个执行包并实际编译、运行样例：

```text
python tools/verify_pack.py --run-java
```

运行脚本只使用临时编译目录，不联网、不安装软件、不修改系统配置。脚本被本机执行策略阻止时，不要自动放宽全局策略；可以改用明确的 `javac` / `java` 命令或先审阅脚本。Windows 脚本的实际验证状态见 [本次验证记录](evidence/PACK-VALIDATION.md)。

## 来源边界

已检索阅读到多份 FactoryOS 总纲、时代演化总设计和映射规范。本包携带的是基于这些文本提炼的约束与来源索引，**没有伪装成原始上传文件的副本**。原始字节导出未成功，也没有读取或修改你的本地 FactoryOS 仓库。

阶段采用 E00—E12 作为本次执行标识，避免混用不同文档中的 F0—F9、0.x、1.x 编号。这个选择及对原稿的勘误均写在来源文件中；它不声称某份原稿必然是最新稿。

## 如何判断 Codex 做对了

读者可以从指定章节进入真实代码，按顺序阅读主流程，运行固定输入，得到可核对的输出；再执行失败实验，看到哪条规则保护了状态；最后打开前后版本 diff，看清为什么只改了这些地方。

代码多、类多、框架多、注释多，都不能代替这条闭环。
