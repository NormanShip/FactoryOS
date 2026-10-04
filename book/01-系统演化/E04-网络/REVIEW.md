# E04 独立阅读审查

日期：2026-10-04。实读范围：实际 `ServletServer`、`CommandServlet`、`HttpPayload`、`ServletContractTest`、启动脚本、HTTP/服务进程检查器及本课教材。已核对真实 `mysql.txt`、`http-process.json/txt`、`cli.json` 和 `tooling.txt`：执行门的Java/MySQL、独立HTTP进程、原CLI与工具回归通过，阅读门通过。出版与干净Git验证由发布记录继续核对。

## 沿入口复述

`ServletServer.main`创建普通应用和内存存储；构造器绑定回环、配置有限资源、注册 `/commands` 并启动Tomcat。Servlet检查POST，读取有界字节，`HttpPayload`严格解码并验证JSON，随后只调用 `FactoryApplication.execute`。原对象完成业务，响应适配把已知拒绝映射到稳定类别；未知程序故障不会伪装成成功。

默认演示退出即丢失事实，持久化实现仍可由应用装配选择。源码明确E03单写者边界，未把一个synchronized方法宣称为独立数据库并发事务正确性。

## 人工审阅表

| 维度 | 结论 | 实读证据 |
|---|---|---|
| 主流程 | 通过 | server装配 → `doPost` → `HttpPayload.command/execute` → 原应用与普通对象，HTTP主流程直接可定位 |
| 命名 | 通过 | server、servlet、payload、outcome区分资源、入口、协议与结果 |
| 规则归属 | 通过 | 字节/JSON属于HTTP边界，数量和状态仍属于原对象，保存确认仍属于应用 |
| 抽象成本 | 通过 | 三个具体HTTP类、明确record，没有新增业务ServiceImpl、万能路由或Spring |
| 注释质量 | 通过 | 解释严格JSON、未知故障、连接及存储边界，避免逐行语法翻译 |
| 测试价值 | 通过 | 9个Servlet测试均用真实Tomcat/JDK客户端；正常/失败fixture、格式后无新物料、大小/UTF-8边界、媒体类型、类别区分、真实文件503及拒绝后多事实、405与资源所有权；实际60单元+6MySQL均0失败/错误/跳过 |
| 教材对应 | 通过（实读） | 七个H2、两表、真实Servlet区域、两终端命令、400/404/409例子、内存重启边界 |
| 演化真实性 | 通过（内容） | Change Design先写，HTTP适配增量添加，原CLI/存储与规则保留并有12CLI回归；标签和干净版本由发布流程核对 |

## 实际执行与边界

`reports/E04/mysql.txt`实际记录60项单元测试及6项MySQL集成通过，无Failures、Errors、Skipped。9项Servlet协议测试不是Mock容器：每项启动回环Tomcat，用有2秒连接/5秒请求上限的JDK客户端请求，并按结果清理服务与调用者资源。

`http-process.json`与日志实际记录新JVM `factoryos.http.ServletServer`，Python通过真实HTTP跑同一Golden、重复动作拒绝及最后80/10，然后工具只终止自己创建的进程。`cli.json`记录12项原CLI新JVM场景通过，`tooling.txt`记录26项工具测试通过；工具测试不是HTTP行为证据，但这里有独立网络结果。

首次Java编译因Servlet可序列化基类的字段警告失败，严格 `-Werror` 没有放宽；应用字段改为明确非序列化的 `final transient`，全套重新运行，失败记录保留在 `mysql-compile-serial-failure`。出版工具的临时Git夹具曾因换行失败，改为命令范围的 `core.autocrlf=false` 后26项通过，未改全局Git配置，失败保留在 `tooling-archive-newline-failure`。

当前不承诺公开部署、权限治理、数据库多写者事务、幂等重试或性能结论。有限连接等待与线程配置只是资源边界，没有压测前不能称已经优化吞吐量。

独立实读指出过媒体类型实现移除任意引号会接受畸形charset，已补精确解析及真实HTTP拒绝测试 `application/json;charset="UTF"-8`。测试在每次非法输入后查询未知物料，证明没有意外创建；文件503实验检查原字节、无路径泄露、采购不存在和余额0，再清理测试自己创建的临时目录并证明请求可恢复。
