# FactoryOS 本机真实运行环境

核验日期：2026-10-04（Asia/Shanghai）。这是为教学合成数据准备的局部环境证据，不是生产部署承诺，也不代表 E03—E12 功能已经验收。

## MySQL 8.4 LTS

- 版本：MySQL Community Server 8.4.11，Windows x86-64 ZIP；实际 `mysqld --no-defaults --version` 与 SQL `SELECT VERSION()` 均返回 8.4.11。
- 官方下载：[mysql-8.4.11-winx64.zip](https://cdn.mysql.com/Downloads/MySQL-8.4/mysql-8.4.11-winx64.zip)，实际 HTTP 200，281191914 字节。
- 本机下载文件 SHA-256：`A492371D687D2BAB088B0062581144A0044B8964BAEFDF4FAA579292B423D25C`。此值是实际下载字节的本机计算结果，未宣称完成独立发布者签名验证。
- 官方说明：[8.4.11 release notes](https://dev.mysql.com/doc/relnotes/mysql/8.4/en/news-8-4-11.html)、[ZIP 手动安装](https://dev.mysql.com/doc/refman/8.4/en/windows-install-archive.html)、[初始化数据目录](https://dev.mysql.com/doc/refman/8.4/en/data-directory-initialization.html)。[8.4.12 release notes](https://dev.mysql.com/doc/relnotes/mysql/8.4/en/news-8-4-12.html) 明确该 patch 只针对 Docker 镜像，因此没有选择不存在的 8.4.12 Windows ZIP。
- 二进制：`.tools/mysql-8.4.11-winx64/`。专用新数据目录：`.tools/mysql-runtime/data/`，初始化采用 `--initialize`。
- 仅监听 `127.0.0.1:13306`；创建前确认端口空闲；禁用 X Protocol、binlog、local infile。未安装 Windows 系统服务，未修改全局 PATH、MySQL 配置或用户原有数据库。
- 两个合成数据 schema：`factoryos_teaching` 用于运行样例，`factoryos_teaching_test` 用于可清理的集成测试。教学账户只对这两个 schema 有权限；`SHOW GRANTS` 实际核验通过。
- 默认事务隔离级别：实际查询返回 `REPEATABLE-READ`。
- 随机凭据、客户端配置和初始化日志保留在已被 Git 忽略的 `.tools/mysql-runtime/`，不得提交。启动后含密码的 bootstrap SQL 已删除。报告、命令行参数和测试输出没有打印密码。

## 实际执行结果

| 检查 | 状态 | 证据 |
|---|---|---|
| MySQL 官方 ZIP 下载与解压 | PASS | HTTP 200、文件长度、SHA-256、真实二进制版本 |
| 安全初始化新 datadir | PASS | `--initialize` 退出码 0 |
| 教学账户真实连接 | PASS | `SELECT VERSION(), @@port, @@bind_address, DATABASE(), CURRENT_USER()` |
| 两个 schema 的权限隔离 | PASS | `SHOW GRANTS` 仅列两 schema 的写权限，无全局写权限 |
| 环境加载 | PASS | URL、USER、SCHEMA 与密码存在布尔值；密码不输出 |
| 优雅停止及重新启动 | PASS | `mysqladmin shutdown` 成功；随后启动并再次认证成功 |
| Connector/J 真实 JDBC 连接 | PASS | `JDBC_CONNECTED_MYSQL=8.4.11` |
| InnoDB 回滚探针 | PASS | 临时表初始 10 件，事务改成 2 后 rollback，查询仍 10；随后删临时表 |
| 探针清理 | PASS | 两个 schema 的表数量在业务测试前均为 0 |
| 业务迁移、并发与应用阶段验收 | NOT_RUN | 本报告只证明环境可用；由各阶段源码和测试分别给出证据 |

首次优雅停止探针发现 `skip-name-resolve` 下 `root@localhost` 不能通过 127.0.0.1 TCP 认证。仅对这个刚创建、尚无业务表的专用实例进行一次进程中断并启动账户引导，增加仅回环管理账号，随后重新执行真正的优雅停止/启动并通过。没有把那次中断记为优雅关闭。

当前实例保持运行，后续业务验证可直接连接；使用停止脚本只会识别此二进制且携带本局部 `my.ini` 的进程。

## 本机命令

在项目根目录的 PowerShell 中执行：

```powershell
& ./.tools/mysql-start.ps1
. ./tools/java-env.ps1
. ./.tools/mysql-env.ps1
# 随后执行本阶段 Maven / JAR 命令。
& ./.tools/mysql-stop.ps1
```

`mysql-env.ps1` 设置 `FACTORYOS_JDBC_URL`、`FACTORYOS_JDBC_USER`、`FACTORYOS_JDBC_PASSWORD`、`FACTORYOS_JDBC_SCHEMA`、`FACTORYOS_TEST_JDBC_URL`。后者指向 `factoryos_teaching_test`，不得用测试清理去删运行样例的数据。

独立环境探针的真实执行命令：

```powershell
. ./tools/java-env.ps1
. ./.tools/mysql-env.ps1
java --class-path .tools/downloads/mysql-connector-j-9.4.0.jar .tools/mysql-runtime/JdbcProbe.java
```

`.tools` 是本机忽略目录；另一个 checkout 不会凭空具备该下载包和凭据。需要按官方手动 ZIP 流程准备同样的专用实例，或用阶段文档声明的外部 MySQL 环境。当前本机操作没有安装系统级软件。

## 稳定依赖坐标的真实可解析性

下列精确版本于核验日期对 Maven Central 官方仓库执行 HEAD，均返回 HTTP 200。这证明 artifact 存在，不等同于项目已经使用或测试了它们；具体引入由相应阶段决定。

| 用途 | 精确坐标 | HTTP 200 的 POM |
|---|---|---|
| JDBC | `com.mysql:mysql-connector-j:9.4.0` | [官方 POM](https://repo.maven.apache.org/maven2/com/mysql/mysql-connector-j/9.4.0/mysql-connector-j-9.4.0.pom) |
| Migration | `org.flywaydb:flyway-core:11.20.0` | [官方 POM](https://repo.maven.apache.org/maven2/org/flywaydb/flyway-core/11.20.0/flyway-core-11.20.0.pom) |
| MySQL migration support | `org.flywaydb:flyway-mysql:11.20.0` | [官方 POM](https://repo.maven.apache.org/maven2/org/flywaydb/flyway-mysql/11.20.0/flyway-mysql-11.20.0.pom) |
| Servlet container | `org.apache.tomcat.embed:tomcat-embed-core:10.1.48` | [官方 POM](https://repo.maven.apache.org/maven2/org/apache/tomcat/embed/tomcat-embed-core/10.1.48/tomcat-embed-core-10.1.48.pom) |
| Spring Boot | `org.springframework.boot:spring-boot-starter-parent:3.5.7` | [官方 POM](https://repo.maven.apache.org/maven2/org/springframework/boot/spring-boot-starter-parent/3.5.7/spring-boot-starter-parent-3.5.7.pom) |

Connector/J 的官方 [9.4.0 release notes](https://dev.mysql.com/doc/relnotes/connector-j/en/news-9-4-0.html) 已核对；实际探针使用该 JAR，并与 Maven Central 发布的 `.sha1` 比对相同。本机 JAR SHA-256 为 `49ED93C8B2BEA9CB0929B85A8A28837B191D0F8EAC6919FDCEF16E36E2CD53B3`。Spring Boot 的 [3.5 系统要求](https://docs.spring.io/spring-boot/3.5/system-requirements.html) 和 Tomcat 的 [10.1 官方文档](https://tomcat.apache.org/tomcat-10.1-doc/index.html) 是后续入口边界的核对来源。
