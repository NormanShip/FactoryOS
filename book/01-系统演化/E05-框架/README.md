# E05：让框架装配入口，让普通对象保留规则

登记物料和查询库存分属两次 HTTP 请求。每次执行都会重建工厂，第二次请求靠什么认出第一次登记的物料？

[版本 era-05](https://github.com/NormanShip/FactoryOS/tree/era-05) · [WebConfiguration.java](https://github.com/NormanShip/FactoryOS/blob/era-05/src/main/java/factoryos/web/WebConfiguration.java#L21-L42) · [容器测试](https://github.com/NormanShip/FactoryOS/blob/era-05/src/test/java/factoryos/web/BootContractTest.java) · [对比 E04 → E05](https://github.com/NormanShip/FactoryOS/compare/era-04...era-05)

## 当前世界与新需求

真实HTTP已经能运行100木板→80木板与10货架，但装配Tomcat、注册Servlet、设置映射和写响应仍由入口手工完成。本课用框架管理这些工作，让一个普通工厂应用通过构造器进入Web适配器。

| 业务事实 | Servlet入口 | Boot入口 |
|---|---|---|
| 采购创建并收货 | 原应用和采购对象 | 同一普通应用与采购对象 |
| 生产创建并完工 | 原应用和生产对象 | 同一普通应用与生产对象 |
| 非法输入或重复动作 | HTTP格式/业务拒绝 | 相同HTTP格式/业务拒绝 |
| 成功命令保存 | 明确选择的CommandStore | Bean装配选择的CommandStore |

框架没有增加审批、税务或完整ERP业务。默认仍是内存演示；显式配置文件或MySQL时才进入既有持久化边界。普通对象不主动查找Spring Context。

## 旧方案的具体问题

E04的 `ServletServer` 直接完成容器、Connector和路由注册，`CommandServlet` 直接完成响应字节、Header与状态设置。业务入口增加时，这些基础设施约定需要反复维护。库存数量与单据状态已经有明确对象责任，没有因框架进入而重做的理由。

本课先表达装配关系，再用框架映射请求，最后提供启动与打包约定。共享 `HttpPayload` 保留E04严格输入与错误协议；如果直接采用默认JSON绑定和默认错误页，会改变未知字段、宽松类型、415/405及响应形状，这种变化不是工程化带来的自然正确结果。

## 本次最小设计

| 实际位置 | 责任 | 关键选择 |
|---|---|---|
| `FactoryWeb` | Boot启动和Context生命周期入口 | 不由Boot隐式创建DataSource或迁移存储 |
| `WebConfiguration.factoryApplication` | 选择具体store，建立普通应用Bean | 应用拥有store，Context只关闭应用一次 |
| `WebConfiguration.localTomcat` | 强制回环与有限连接资源 | 在Boot属性定制之后执行 |
| `CommandController.command` | 路径映射、有界字节与ResponseEntity | 共享已验证HttpPayload，不复制领域规则 |
| `CommandController.options` | 保留非POST协议 | 显式OPTIONS返回原405形状 |
| `FactoryApplication`及原对象 | 原命令、保存确认与业务规则 | 不依赖Spring容器可直接测试 |

POM固定Spring Boot 3.5.7。先导入已有JUnit 5.14.4与Jackson 2.19.1的BOM，再引入Boot管理新框架依赖，避免无声改变旧版本。普通 `factoryos-0.1.0.jar` 保留CLI主类；Boot插件另生成包含运行依赖的 `factoryos-0.1.0-web.jar`，两者入口和用途明确。

配置只在装配处解释：`factoryos.store` 为 `memory`、`file` 或 `mysql`；文件模式必须指定非空 `factoryos.file`，其他模式不得夹带这个路径。数据库口令来自既有环境配置。默认内存不需要数据库，显式JDBC仍由自己的Flyway迁移及连接拥有边界控制，Boot自动DataSource/Flyway装配被排除。

`FactoryWeb.start`在Context初始化时放入优先级最高的协议属性，使外部 `spring.mvc.dispatch-options-request=false` 不能关闭显式OPTIONS路由。连接定制也约束回环、16线程、32等待队列与5秒连接等待，外部Boot属性不能扩大这些已声明边界。测试可用端口0让系统分配；正式main拒绝0并关闭已经创建的Context，不悄悄禁用或随机改变读者入口。

## 沿代码走一遍

1. 读 `pom.xml` 的BOM顺序和Boot插件 `classifier`，区分编译基线、旧依赖冻结和Web打包入口。
2. 从 `src/main/java/factoryos/web/FactoryWeb.java#main` 到 `start`：SpringApplication创建Context，打印实际监听端口。正式入口由关闭钩子管理Context，测试调用者明确关闭它。
3. 看 `WebConfiguration.factoryApplication`：根据明确配置创建具体store，再直接构造普通应用。没有Service Locator，没有给每个领域对象生成Bean。
4. 看 `CommandController.command` 的构造器注入、有界读取和共享HttpPayload。`@RequestMapping`声明网络映射，原 `FactoryApplication.execute` 才是业务入口；状态仍由原单据对象检查。
5. 对照E04 `CommandServlet.doPost`：输入验证与业务执行没有改成框架专有规则，响应输出从手工Servlet写入变为ResponseEntity。再看显式OPTIONS处理，理解框架默认行为也需用契约约束。
6. 看 `BootContractTest.goldenFixtureMatchesServletAndCliOverRealHttp`、`mediaTypeFailuresStay400InsteadOfFramework415` 与 `realFileAppendFailureMatchesServlet503AndLeavesNoPartialState`，相同请求分别到真实Servlet和Boot端口并比较结果。再看唯一Bean的文件锁直到Context关闭，以及外部配置不能扩大回环/资源上限的测试。

装配段来自真实源码，资源所有权也在这里写明：

<!-- code: ../../../src/main/java/factoryos/web/WebConfiguration.java#bean-assembly -->
```java
/** 应用拥有存储；Context只关闭应用一次，避免两个Bean重复释放同一锁。 */
@Bean(destroyMethod = "close")
public FactoryApplication factoryApplication(Environment environment) {
    String mode = environment.getProperty("factoryos.store", "memory");
    String file = environment.getProperty("factoryos.file");
    if (!mode.equals("file") && file != null) {
        throw new IllegalArgumentException("factoryos.file requires factoryos.store=file");
    }
    CommandStore store = switch (mode) {
        case "memory" -> new MemoryCommandStore();
        case "file" -> {
            if (file == null || file.isBlank()) {
                throw new IllegalArgumentException("file store requires factoryos.file=PATH");
            }
            yield new FileCommandStore(Path.of(file));
        }
        case "mysql" -> new JdbcCommandStore(DatabaseSettings.fromEnvironment());
        default -> throw new IllegalArgumentException(
                "factoryos.store must be memory, file or mysql");
    };
    return new FactoryApplication(store);
}
```
<!-- /code -->

## 每次都重建工厂，为什么还能查到刚登记的物料

在空工厂里先发 `material add WOOD RAW`，再用另一个 HTTP 请求查 `stock WOOD`。库存为零和物料不存在有什么区别？返回 `STOCK WOOD 0`，说明工厂记得刚登记的物料。返回 `NOT_FOUND`，说明这次查询看不到那次登记。

顺着构造器往回找，E04 的 `ServletServer` 已经在用依赖注入（Dependency Injection）。它把现成的应用传给 `new CommandServlet(application)`。到 E05，Spring 根据 `WebConfiguration` 的装配规则，把应用传给 `CommandController`。两个入口都把“选哪一份存储”留给了创建应用的人。

再往里走一步，`FactoryApplication.execute` 每次都从 `store.load()` 重建一个新的 `FactoryOS`。上一次的工厂对象早已用完，第二次请求仍能认出 `WOOD`，因为它读到了上一次成功追加的命令。

| 登记成功后改变什么 | 再查 `stock WOOD` | 哪部分状态留了下来 |
|---|---|---|
| 在默认内存模式下保留同一应用，发起下一次请求 | `STOCK WOOD 0` | 内存中的命令列表仍在 |
| 关闭容器，以默认内存模式重新启动 | `404 NOT_FOUND` | 新存储的命令列表为空 |
| 关闭文件模式的容器，用普通 Java 应用重新打开同一文件 | `STOCK WOOD 0` | 文件保留了命令，旧容器已释放写锁 |

在 `BootContractTest` 里对照 `defaultMemoryDoesNotSurviveASecondContext` 和 `oneApplicationBeanOwnsFileLockUntilContextCloses`。后一个测试让第二个写者在容器关闭前后各试一次。第一次拿不到写锁，连应用都无法建好。第二次成功取得锁，才有机会回放命令、查询库存。

## 运行与失败实验

根目录构建后可以在两个新服务上分别运行同一HTTP检查器。每次Golden验证都需新启动的空内存工厂，不在已经初始化的服务上重复添加ID：

```powershell
. ./tools/java-env.ps1 | Out-Null
./mvnw.cmd -B verify
pwsh -NoProfile -File serve.ps1 -Boot -Port 8080
```

另一个终端执行 `python tools/verify_http.py --base-url http://127.0.0.1:8080`。停止Boot后，再用 `serve.ps1 -Port 8080` 启动原Servlet并运行同一检查器。两个入口都应完成Golden、重复拒绝与最终80/10。

自动新进程路线与Web JAR入口：

```powershell
./mvnw.cmd -q compile dependency:build-classpath '-Dmdep.outputFile=target/classpath.txt'
python tools/verify_server_process.py --main factoryos.web.FactoryWeb --boot
python tools/verify_server_process.py --jar target/factoryos-0.1.0-web.jar --boot
java -jar target/factoryos-0.1.0-web.jar --server.port=8081
```

后一个命令保持运行；在另一终端向8081发请求，Ctrl+C结束。普通CLI入口仍使用 `run.ps1 -InputFile fixtures/golden-input.txt`。Web的fat JAR包含运行依赖，不需要读者自行拼运行classpath；这与普通CLI JAR是不同产物。

文件恢复实验使用全新自有路径，先由CLI保存事实，再由Boot恢复：

```powershell
$demoDirectory = Join-Path ([System.IO.Path]::GetTempPath()) ('factoryos-e05-' + [guid]::NewGuid())
New-Item -ItemType Directory -Path $demoDirectory | Out-Null
$webState = Join-Path $demoDirectory 'factory.commands'
pwsh -NoProfile -File run.ps1 -StateFile $webState -InputFile fixtures/golden-input.txt
java -jar target/factoryos-0.1.0-web.jar --server.port=8081 --factoryos.store=file "--factoryos.file=$webState"
```

在另一终端发送 `stock WOOD-BOARD` 与 `stock SHELF`，应是80和10。CLI进程退出先释放文件锁，Boot才取得它；同时打开第二写者仍应拒绝。缺少文件路径的 `java -jar target/factoryos-0.1.0-web.jar --factoryos.store=file` 必须启动失败，不退回内存并假称数据保存成功。

显式MySQL模式另需要回环教学库环境，可用本机 `. ./.tools/mysql-env.ps1` 后运行 `java -jar target/factoryos-0.1.0-web.jar --server.port=8081 --factoryos.store=mysql`。这不是默认模式；完整数据库回归仍需 `./mvnw.cmd -B -Pmysql verify`。E04严格JSON、400/404/409/503、405及拒绝后状态都需要实际新入口测试证明，不能只看容器启动成功。

## 练习与参考

[练习](EXERCISES.md)要求追踪应用与存储的装配关系、预测配置错误、比较两个 JAR，并辨认框架默认行为可能引起的协议变化。最后用两次请求定位物料消失的原因。[参考解析](SOLUTIONS.md)给出源码依据，区分普通对象的规则测试和实际 HTTP 请求能证明的行为。

本课新增容器与自动配置约定。普通对象仍能在没有Context的JUnit中运行；但“对象可独立测试”并不证明Controller、Bean配置或打包必然正确，这些边界必须另有对应测试。

## Change Design 与下一步

范围见 [CHANGE-DESIGN.md](CHANGE-DESIGN.md)，实读见 [REVIEW.md](REVIEW.md)。本阶段执行和干净发布结果存入 `reports/E05/`；没有运行的命令仍是NOT_RUN，不因为Boot或fat JAR存在就标记verified。

已实际通过完整 `-Pmysql verify`：74项单元（含14项Boot真实HTTP/配置测试）和6项MySQL集成，Failures、Errors、Skipped均为0，见 `mysql.json/txt`。`web-jar.json/txt`实际用 `java -jar`启动web classifier，并通过HTTP Golden、重复拒绝和最后80/10；`mysql-http.json/txt`将同一JAR显式装配为MySQL模式，在自有教学测试库上通过相同网络事实核对，通常的教学库未被清理。`mysql-http-restart.json/txt`另启动第二个Boot/MySQL JVM，实际HTTP只查询已保存的80/10及RECEIVED/COMPLETED状态，证明进程间恢复。普通CLI JAR的12项新JVM场景实际通过，见 `cli-jar.json/txt`。固定依赖的实际解析树见 `dependencies.json` 与 `dependency-tree.txt`。`clean.json/txt`证明真实Git树archive重新构建并执行74单元、6MySQL与12CLI通过；教材出版与最终标签另核对对应发布报告，不把某一种运行方式的结果扩成全部环境保证。

下一课E06由采购审批、生产领料与质检的具体允许/禁止状态驱动模型演化。当前没有新增业务流程、数据库多写者事务或安全重试保证；框架进入时机与业务规则深化是不同问题。
