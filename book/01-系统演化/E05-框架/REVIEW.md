# E05 独立阅读审查

日期：2026-10-04。已实读实际 `FactoryWeb`、`WebConfiguration`、`CommandController`、14项 `BootContractTest`、实际依赖树、POM、脚本与本课教材。已核对 `mysql.json`、`web-jar.json/txt`、`mysql-http.json/txt`、`mysql-http-restart.json/txt`、`cli-jar.json/txt`、`dependencies.json` 与 `clean.json/txt`：完整单元/MySQL、两个实际JAR、Boot的真实MySQL HTTP和另一进程恢复、解析依赖及干净导出通过，阅读门通过。出版与最终标签由其报告继续核对。

## 复述装配和一次请求

`FactoryWeb.start`运行Boot Context。配置Bean明确选择store并创建普通应用，应用拥有store，Context只关闭应用一次。Controller构造器接收应用，读取有限字节，经共享HttpPayload验证并执行原用例，返回ResponseEntity。Controller未创建采购单、修改库存或复制状态检查。

DataSource与Flyway自动配置排除，已有JDBC store保持自身迁移、连接和锁所有权。Tomcat最后定制回环及有限资源；默认内存，文件和MySQL显式选择。普通CLI包与Boot web classifier分开，旧Servlet入口真实保留作对照。

## 人工审阅表

| 维度 | 结论 | 实读证据 |
|---|---|---|
| 主流程 | 通过 | Boot启动 → 具体Bean构造 → Controller → sharedPayload → 普通应用与原对象 |
| 命名 | 通过 | FactoryWeb、WebConfiguration、CommandController按启动、装配、网络入口区分 |
| 规则归属 | 通过 | Spring仅装配/映射；原领域与严格协议共享实现，没有复制库存或JSON规则 |
| 抽象成本 | 通过 | 三个实际边界类与固定starter，未加入业务框架全家桶或泛型转发服务 |
| 注释质量 | 通过 | 解释资源唯一所有权、显式排除自动存储、默认协议风险与回环顺序 |
| 测试价值 | 通过 | 14项Boot测试覆盖真实新旧HTTP、严格格式、真文件503、多事实拒绝、方法、唯一Bean/锁生命周期、memory寿命、错误配置、回环资源及main0关闭；实际74单元+6MySQL通过，Web JAR内存/MySQL网络与CLI JAR12场景通过，干净导出重跑通过 |
| 教材对应 | 通过（实读） | 七个H2、两表、真实Bean区域、准确当前配置键、CLI/Servlet/Boot比较与独立练习 |
| 演化真实性 | 通过（内容） | E05 Change Design先写，POM冻结旧版本并有实际解析树，框架仅在边界新增；旧Servlet与普通对象回归保持；真实标签与干净验证另核对 |

## 边界与实际结果

默认HTTP仍是内存演示。Bean装配和HTTP生命周期不等于新增业务状态机、并发事务或请求幂等。先前仅设置OPTIONS默认属性可被用户覆盖，已改为initializer最高优先级协议属性，真实测试显式传入false后仍逐项比较原405；回环与有限连接设置也测试外部属性不能扩大边界。测试入口允许随机端口0，正式main拒绝0并关闭Context以释放文件锁。

`reports/E05/dependency-tree.txt`实际解析树显示Boot3.5.7、新Spring6.2.12，同时已有Tomcat10.1.48、Jackson2.19.1、JUnit5.14.4、JDBC9.4.0与Flyway11.20.0保持。这里的版本事实来自已解析树，而非只读POM声明；它不代替完整编译与执行。

`mysql.json`实际记录Wrapper `-Pmysql verify`退出0，74项单元（含14项Boot测试）与6项真实数据库集成均无失败、错误和跳过。普通对象测试仍直接构造领域对象；新旧HTTP对照同时运行真实Servlet和Boot，并使用有限超时的JDK客户端比较响应和拒绝后的事实，不采用MockMvc替代网络结果。

`web-jar.json`实际通过 `tools/verify_server_process.py --boot --jar target/factoryos-0.1.0-web.jar` 创建独立Java进程；日志明确HTTP Golden和重复拒绝、最后80/10，测试后只终止自己创建的进程。`cli-jar.json`与文本实际记录普通JAR的12项新JVM契约通过，不仅检查包文件存在。

`mysql-http.json/txt`实际以同一Web JAR加 `--server-arg=--factoryos.store=mysql` 运行，子进程环境将JDBC地址明确指向自有 `factoryos_teaching_test` 教学测试库；真实HTTP Golden、重复拒绝与最后80/10通过。此实验未清理或写入通常的 `factoryos_teaching` 库。它补充证明Boot装配选中了真实JDBC边界，不把直接store集成测试当成Boot网络证据。

`mysql-http-restart.json/txt`另启动第二个Boot JAR/MySQL JVM，以HTTP检查器的 `--inspect-only` 查询已经保存的事实：WOOD-BOARD为80、SHELF为10、P-100为RECEIVED、T-10为COMPLETED，全部通过。查询没有重建ID或重新执行收货/完工，因而证明的是从前一个进程的已确认日志恢复，不能用再跑Golden覆盖恢复证据。

`clean.json/txt`退出0，源码仅来自 `git archive` 的树 `494350ab03886dbb2b3ffd62eaf4e5ab6c5401b1`，重新构建并执行74单元、6MySQL与12CLI通过。干净导出与当前工作区是不同输入，完整MySQL检查串行执行，未让两套实验同时修改共享教学测试库。

本阶段源码摘录核对曾发现实施过程中的换行与README不一致，已同步真实区域并重新核对。出版与最终标签仍核对各自报告；没有运行的Linux/macOS或其他部署环境不记PASS。
