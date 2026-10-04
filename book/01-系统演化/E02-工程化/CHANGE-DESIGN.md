# E02 Change Design：用可重复构建保存同一份业务

## 变化之前

E01 已发布真实 `era-01`；直接对象测试14项与CLI场景12项在干净历史导出中实际通过。对象责任已经稳定：库存守余额，单据守状态，工厂守目录，CLI解析与格式化。本课保留这些业务内容与全部fixtures。

手工脚本按目录收集Java文件、运行一个main测试入口，再单独运行黑盒检查。类和测试数量增加后，编译基线、测试发现、报告和依赖来源分散在命令中；读者也需要一个干净目录可重复执行的统一构建命令。这个问题是工程管理，不是需要重做业务模型。

## 候选方案与决定

继续增加脚本分支可以短期运行，却会继续自行承担依赖解析和测试发现。引入完整Web或企业框架又不解决当前最小问题。因此把同一源码移动到Maven标准目录，引入仅测试范围的固定JUnit，用真实官方Wrapper提供固定Maven。

业务源码用Git文件移动保留内容；14个对象规则从main中的手工断言迁为命名JUnit用例，增加CLI fixtures的JUnit对照。JUnit已有的断言与报告代替扩展自建测试框架。原12个CLI黑盒场景仍作为独立契约回归，实际入口和输出不变。

## 改动范围

允许移动 `src/factoryos` 到 `src/main/java/factoryos`，测试进入 `src/test/java/factoryos`；新增 `pom.xml`、真实 `mvnw`／`mvnw.cmd`／`.mvn/wrapper`，修改运行/验证脚本适配布局，编排可执行JAR与本课教材。业务源码内容和fixtures不因工程化改变。

固定Java21；JUnit Jupiter 5.14.4仅test scope；Compiler Plugin 3.14.1、Surefire 3.5.4、JAR Plugin 3.4.2、Resources 3.3.1；Wrapper由3.3.4官方插件生成，固定Maven 3.9.16，保存分发包校验和。版本存在性与来源核对见 `reports/toolchain/ENVIRONMENT.md`，解析成功仍需实际verify证明可用。

不引Spring、数据库、持久化、Docker、前端或生产库。`run.ps1` 仍可直接用JDK编译当前业务源码，不以Maven成为运行工厂的必要条件；`test.ps1` 统一Wrapper verify、旧CLI回归和教材引用验证。

## 正确性与边界

INV-01—INV-08继续成立，业务模型不变。测试迁移保持拒绝类别、两个关联余额与单据状态的断言，不删测试或只改成“没有异常”。Maven verify应实际编译、运行JUnit、打包；CLI契约与历史教材需分别核对，不能以构建成功替代全部验收。

Git发布标签不可重用，旧章节从 `era-00`、`era-01` 读取当时路径，不能指向已经移动的HEAD。Wrapper首次运行需要JDK21及联网下载固定Maven和项目依赖；下载或环境失败必须明确记录，不能自动跳过测试。依然没有持久化、并发或崩溃恢复保证。

## 证据

已实际执行Wrapper `mvnw.cmd -B verify`，23个JUnit测试、编译和打包通过，见 `reports/E02/maven-verify.json` 与 `maven-verify.txt`；`tools/verify_cli.py --jar target/factoryos-0.1.0.jar` 在真实可执行JAR上运行12个场景通过，见 `packaged-cli.json` 与 `packaged-cli.txt`。JDK直接入口的Golden也已执行，见 `jdk-run.json` 与 `jdk-run.txt`。

业务迁移与fixtures真实字节比较见 `source-migration.json` 与 `source-migration.txt`；隔离移除超量领料保护被旧CLI拒绝场景检测到，主线源哈希未改变，见 `mutation.json` 与 `mutation.txt`。官方Wrapper生成首次PowerShell参数拆分错误后重试成功，两个尝试保存在 `wrapper-generation.json` 与 `wrapper-generation.txt`，最终实际版本为Maven3.9.16。

本文件先于工程移动与测试迁移写成，随后补充真实运行结果；人工阅读审查另见本课 `REVIEW.md`。干净构建、统一验证和发布核对继续保存到 `reports/E02/`，所有必需检查通过后才发布真实 `era-02` 并标记verified。

## 变化之后

从 `pom.xml` 看编译与测试约定，从JUnit用例看规则证据，再沿原CLI到对象动作阅读。`git diff --find-renames era-01 era-02` 应显示业务内容移动和测试工程化的原因，而不是另一套FactoryOS。

本课增加固定测试依赖、构建约定和首次联网成本，换来统一测试发现、报告与打包。下一阶段的具体问题仍是进程退出后事实丢失；E03先用文件保存/恢复及损坏输入实验，再按实际问题进入MySQL，不因为本课有POM就提前增加组件。
