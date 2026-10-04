# E05 框架边界验证

2026-10-04，Java21 / Maven3.9.16 / Spring Boot3.5.7。项目依赖保持JUnit5.14.4、Jackson2.19.1、Tomcat10.1.48、Flyway11.20.0和Connector/J9.4.0；实际 [依赖树](E05/dependency-tree.txt) 已记录。本阶段业务对象与CLI解析器未改。

## 真实执行

- `mvnw.cmd -B -Pmysql verify`：74项单元测试（14项Boot真实HTTP/装配测试）、6项真实MySQL集成测试；失败0、错误0、跳过0。见 [mysql.json](E05/mysql.json)。
- 新旧入口逐条执行Golden与拒绝fixture，实际HTTP状态/三字段JSON一致；损坏输入、真实文件.pending写失败503及多处状态、Bean关闭释放文件锁、内存生命周期和配置边界均已验证。
- 真正 `java -jar target/factoryos-0.1.0-web.jar` 启动新进程，实际HTTP验证80/10和重复业务拒绝，见 [web-jar.json](E05/web-jar.json)。普通CLI JAR另跑12个独立JVM场景全部通过，见 [cli-jar.json](E05/cli-jar.json)。
- 同一Web JAR显式配置MySQL，通过仅本次进程环境选择隔离测试库，实际HTTP跑通相同Golden与重复拒绝，见 [mysql-http.json](E05/mysql-http.json)；正常教学库未清理或改写。
- 关闭该进程后启动第二个Web JAR/MySQL进程，仅查询确认库存80/10、采购已收货、生产已完成，见 [mysql-http-restart.json](E05/mysql-http-restart.json)。
- `book.json`记录历史版本与当前源码对应；`clean.json`从真实Git树全新导出并通过Wrapper、所有本阶段单元和MySQL集成、CLI。阅读门见课程 `REVIEW.md`。

## 本课边界

Boot只承担装配、启动和Web映射。DataSource/Flyway自动配置明确排除，已有存储边界仍拥有连接和迁移，只有一个FactoryApplication Bean承担关闭。日志写标准错误以保持CLI标准输出业务契约。HTTP方法、JSON上限、回环地址和资源上限继续明确，不以框架默认行为替代。

默认存储为内存；只有显式file/mysql配置保留事实。main要求正端口，程序化start允许0供测试；未知存储、错配文件、无效端口启动失败。未新增审批模型、事务并发、请求幂等、身份或公网部署保证。
