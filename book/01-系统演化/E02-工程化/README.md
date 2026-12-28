# E02：同一份工厂代码可以构建、测试与回读

在 IDE 里跑通了库存测试，能保证读者拿到的 JAR 也能读入同一份命令、逐行给出同样的结果吗？

[版本 era-02](https://github.com/NormanShip/FactoryOS/tree/era-02) · [ObjectRulesTest.java](https://github.com/NormanShip/FactoryOS/blob/era-02/src/test/java/factoryos/ObjectRulesTest.java#L115-L125) · [命令行测试](https://github.com/NormanShip/FactoryOS/blob/era-02/src/test/java/factoryos/CliContractTest.java) · [对比 E01 → E02](https://github.com/NormanShip/FactoryOS/compare/era-01...era-02)

本章使用 JDK 21。首次运行 Maven Wrapper 需要联网下载 Maven 和测试依赖。Windows 脚本使用 PowerShell 7，完整验证另需 Python 3。

## 当前世界与新需求

业务仍是采购100块木板、生产10件货架，每件耗2块，最终80与10。库存和单据对象不增加新规则，命令与fixtures不变。本课需要让读者从干净目录用一个明确工程约定编译、运行测试、得到程序，并定位历史版本。

业务地图没有因POM而改变：

| 业务输入 | 执行动作 | 事实结果 |
|---|---|---|
| 创建原料与成品 | 工厂登记物料库存 | 两种余额0 |
| 创建采购100并收货 | 采购单与库存动作 | 木板100、单据 `RECEIVED` |
| 创建10件×2并完工 | 生产任务与双方库存动作 | 木板80、货架10、任务 `COMPLETED` |
| 重复动作或超量 | 原对象规则拒绝 | 余额与对应状态保持 |

## 旧方案的具体问题

E01手工编译并运行一个测试main，再调用Python黑盒检查。每增加测试就要维护这个main中的调用和通过文字，测试报告也只有逐行输出。编译参数和目录约定分散在脚本里，依赖开始出现时还要自行解决来源与版本。

本课只采用Maven与JUnit解决构建、测试发现和报告，不因为有依赖工具就加入运行框架。Git此前已保存真实草稿和阶段标签；现在读者系统使用它比较阶段。作者工具使用时间、业务运行依赖与教材讲解顺序是三件不同的事。

## 本次最小设计

实现地图关注工程边界：

| 实际位置 | 责任 | 仍由谁负责业务 |
|---|---|---|
| `pom.xml` | Java21、UTF-8、固定JUnit与插件、可执行JAR入口 | 原普通Java对象 |
| `mvnw.cmd`／`mvnw` 与 `.mvn/wrapper` | 获取并调用固定Maven，不要求预装全局Maven | 不含业务逻辑 |
| `src/main/java/factoryos` | 原业务文件移动后的一份主线 | Inventory／单据／Factory |
| `src/test/java/factoryos` | JUnit直接对象与CLI fixture断言 | 测试调用真实业务对象 |
| `test.ps1` 与Python检查器 | 统一Java构建、独立CLI和教材引用检查 | 各检查实际说明其范围 |
| Git标签和课时索引 | 找到本课当时真实路径与源码区域 | 不用复制多套完整工程 |

Java编译目标21，无预览。JUnit Jupiter 5.14.4仅 `test` scope；Compiler 3.14.1开启 `-Xlint:all` 与 `-Werror`，Surefire 3.5.4在没有测试时失败，JAR 3.4.2写入 `factoryos.FactoryOS` 主类；Resources 3.3.1固定资源处理。官方Wrapper由3.3.4插件生成、固定Maven 3.9.16，并记录分发包SHA-256。

业务运行仍只依赖JDK。`.mvn/maven.config` 把项目依赖缓存放在 `.tools/m2`；缓存不是业务事实或第二份编辑源。精确版本与工具来源见 `reports/toolchain/ENVIRONMENT.md`；实际工程可用性由本课verify结果证明。

## 沿代码走一遍

1. 读 `pom.xml` 的 `maven.compiler.release` 与JUnit `scope`：明确编译基线与运行依赖边界；再看Surefire没有测试时不能“绿”。
2. 打开 `src/main/java/factoryos/FactoryOS.java`，从 `main`、`run` 到采购或生产命令，确认路径移动没有重做业务。
3. 看 `src/main/java/factoryos/ProductionTask.java#complete` 与 `Inventory`；对象职责和预检查顺序同E01。
4. 看 `src/test/java/factoryos/ObjectRulesTest.java` 的 `productionCompletesOnce` 与 `productionOverflowKeepsBothStocksAndTask`。JUnit接管发现与断言，测试仍检查原料、成品、状态三个事实。
5. 看 `src/test/java/factoryos/CliContractTest.java` 的 `goldenFixtureMatchesExactly` → `startCli`：真实JVM从stdin读fixture，经 `main` → `run` 输出结果，测试核对输出、stderr和进程退出码。再看流级的语法、512字符与I/O故障测试；独立Python黑盒场景继续守旧契约。
6. 看 `tools/verify_book.py` 按 `lesson.json` 的 `code_ref` 取历史源码：E00的老路径仍应从 `era-00` 读取，不能从HEAD猜。

下面是JUnit迁移后的真实拒绝测试。它没有把原来的状态断言缩成“抛了异常”：

<!-- code: ../../../src/test/java/factoryos/ObjectRulesTest.java#production-rejection-test -->
```java
@Test
void productionOverflowKeepsBothStocksAndTask() {
    Inventory raw = new Inventory(new Material("WOOD", Material.Kind.RAW), 3);
    Inventory product = new Inventory(
            new Material("SHELF", Material.Kind.PRODUCT), Integer.MAX_VALUE - 1);
    ProductionTask task = new ProductionTask("OVER", product, raw, 2, 1);
    rejected(FactoryException.Code.QUANTITY_OVERFLOW, task::complete);
    assertEquals(3, raw.availablePieces());
    assertEquals(Integer.MAX_VALUE - 1, product.availablePieces());
    assertEquals(ProductionTask.Status.OPEN, task.status());
}
```
<!-- /code -->

## 运行与失败实验

在项目根目录、JDK21可用的会话执行。已有Java17不能编译本课；设置 `JAVA_HOME` 与PATH指向自己的JDK21。当前交付机器另有项目本地工具链，`tools/java-env.ps1` 只调整调用进程，不改系统设置：

```powershell
. ./tools/java-env.ps1 | Out-Null
./mvnw.cmd -B verify
pwsh -NoProfile -File test.ps1
pwsh -NoProfile -File run.ps1 -InputFile fixtures/golden-input.txt
Get-Content -LiteralPath fixtures/golden-input.txt -Encoding UTF8 | java -jar target/factoryos-0.1.0.jar
pwsh -NoProfile -File run.ps1 -InputFile fixtures/failures-input.txt
```

Wrapper verify负责编译、JUnit与打包；`test.ps1` 还核对原12个CLI场景与教材。Golden和JAR演示的业务输出相同，退出0；最后失败演示预期退出1，拒绝后仍木板80、货架10，任务保留正确状态。完整测试应识别这些预期拒绝而返回0。发布前开发核对可用 `pwsh -NoProfile -File test.ps1 -PendingStage E02`，明确让教材检查读待发布工作区；发布后的默认命令读取真实标签。

类Unix的Wrapper入口是 `./mvnw -B verify`，需JDK21和下载条件。是否在本轮执行以报告为准；Windows通过不意味着类Unix也已验证。首次下载失败、代理或证书限制属于具体环境阻塞，不能跳过关键测试后称verified。

所有实验仍是合成内存数据。退出后事实丢失；JAR、构建缓存和JUnit报告不会保存工厂业务状态。没有数据库、网络服务或并发能力。

## 练习与参考

[EXERCISES.md](EXERCISES.md) 区分Maven test与完整验收的范围、评估一条边界测试的增量价值，并修正错误的历史阅读方式。[SOLUTIONS.md](SOLUTIONS.md) 给出实际命令与判断依据，不鼓励为测试数量修改业务类。

读构建失败时先看失败属于环境、编译、断言还是引用，再定位对应证据。`BUILD SUCCESS` 只是这次构建的结果，不自动证明所有教学与历史结论。

## Change Design 与下一步

本课范围见 [CHANGE-DESIGN.md](CHANGE-DESIGN.md)，阅读审查见 [REVIEW.md](REVIEW.md)。实际Wrapper verify通过23个JUnit测试，见 `reports/E02/maven-verify.json` 与 `maven-verify.txt`；可执行JAR的12个完整CLI场景通过，见 `packaged-cli.json` 与 `packaged-cli.txt`；9个业务文件和4个fixture逐字保持的比较见 `source-migration.txt`。发布后运行 `git diff --find-renames era-01 era-02`，看文件移动与测试迁移，不以目录或标签存在替代执行结果。

E00、E01、E02由三个真实标签保存，主线只有当前一份编辑源码。下一项具体工作是E03：先定义保存/恢复文件格式与损坏输入拒绝，用新进程证明已确认的事实可以恢复，再依据真实问题引入MySQL。当前版未支持这些能力。
