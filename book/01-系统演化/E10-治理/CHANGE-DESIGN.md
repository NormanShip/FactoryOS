# E10 Change Design：把调用者、数据库权限与恢复责任写清楚

## 当前状态与实施前置

本文件在E08工作期间准备，E09尚未验收。须等真实era-09及本阶段开始通知，才能改生产代码、建账号、迁移、备份或恢复数据库。E09的Outbox、回执和实际表名落地后再核对本文件；没有读到的实现不能算已有能力。

已实际阅读：CommandController.command、HistoryController.history、HttpPayload.execute(CommandExecutor, command, requestKey)、WebConfiguration.factoryApplication、JdbcRequestService.execute(CommandRequest)、JdbcHistoryQuery.page、DatabaseSettings及V1/V2迁移。当前三个JDBC构造都会调用Flyway migrate；HTTP调用者和历史读取没有身份，请求key没有actor归属。本文件中的新增类与能力均为计划，尚未执行。

## 旧行为与可复现矛盾

### E09验收后确认的实施API

前置现已满足：era-09实际提交为44061c362d5bfb44a511b05e1f44dff1506fd757。实际迁移调用有四处：JdbcCommandStore、JdbcRequestService、JdbcHistoryQuery、JdbcCompletionConsumer；OutboxDispatcher经consumer装配，是第五个需要显式模式的边界。统一SchemaBootstrap.prepare(settings, Mode.AUTO_LOCAL/REQUIRE_CURRENT)，旧构造保留AUTO_LOCAL，各类增加mode重载。JdbcRequestService.governed(settings)要求REQUIRE_CURRENT且拒绝无Actor入口；CommandExecutor新增execute(Actor, nullableKey, command)，service另公开execute(Actor, CommandRequest)。MigrationTool仅用FACTORYOS_MIGRATION_JDBC_URL/USER/PASSWORD显式迁移。Actor/Role/AccessPolicy由治理类型实现者提供，actor ID为64字符上限，LOCAL_TEACHING只用于旧教学入口。

V5固定审计表名request_audit，request_result增加actor_id/actor_role，旧行明确local-teaching/LOCAL_TEACHING。同连接事务先授权、再复用结果，key要求actor ID、角色和command都精确一致。成功、业务拒绝、同actor重试、403越权及key归属冲突具有实际审计；403和key冲突不占新ledger，审计确认后才抛原异常。audit失败回滚本次journal、ledger和outbox并返回STORAGE。读取history只做认证，本阶段不声称持久访问审计。治理备份包含六张生产表（含Flyway），权限与脚本由并行实现者按真实表核对。本段新增行为尚未验证，主代理集中执行Maven和数据库实验。

最终协议区分：跨actor ID或角色占用的key返回403 FORBIDDEN，不泄露已存业务结果；同actor同角色的key改command仍返回409 STATE_CONFLICT，保持E07契约。审计outcome_code为SUCCESS、BUSINESS_REFUSAL、FORBIDDEN或KEY_CONFLICT，重试由is_retry表达。runtime Outbox权限收紧为UPDATE(delivered_at)，payload列不能更新。实际权限IT环境为FACTORYOS_RUNTIME_JDBC_URL/USER/PASSWORD，其中URL必须明确factoryos_teaching_test；维护凭据仍来自旧变量，两者不能同账号。

governed还拒绝显式传入LOCAL_TEACHING，防止Java调用者把旧教学身份当作管理员捷径；与无Actor旧入口相同，这是身份入口配置拒绝，未确认为可用治理actor，不写business audit。普通AUTO_LOCAL教学执行器仍可使用该身份并明确审计为local-teaching。

可靠请求已经能共同确认命令与幂等结果，历史读取正建立有界SQL路径，但仍不能回答“谁批准或收货”“这个调用者能否做这个动作”。运行账号必须能迁移schema，也没有数据库最小权限边界。若备份只有journal，丢失请求结果、Outbox、回执或审计，恢复后的重试和副作用可能重复。

旧版本未承诺治理，不把未支持能力宣称成既有错误。越权和故障实验仅在自有合成测试环境运行，默认业务入口不增加故意错误。

## 最小变化与认证授权

增加显式governed运行模式；保留当前Java 21、Spring Boot 3.5.7、Jackson、Flyway和MySQL版本，不引认证平台、JWT、登录会话或管理前端。旧memory/file/mysql/reliable-mysql语义保持。governed必须同时具有有效认证配置、已迁移schema和最小权限runtime账号，否则启动失败。

本机教学Bearer token由服务器私有环境提供，绑定固定viewer、operator、manager actor。用JDK安全随机数生成token，JDK MessageDigest.isEqual比较字节；不手写密码算法。token不进入URL、SQL、Git、教材或日志。缺失、重复和不满足明确长度/字符范围的配置使启动失败；本课轮换需要重启。

一个具体AccessPolicy集中判定动作权限，数量、引用和单据状态仍由原领域对象验证：

| 角色 | 当前业务权限 |
|---|---|
| VIEWER | stock、单据show、history及E09实际支持的事件读取 |
| OPERATOR | VIEWER，加物料/单据建立、收货、领料、质检、返工、完工 |
| MANAGER | OPERATOR，加采购/生产审批和取消 |

这是教学权限选择，不声称代表真实企业岗位。未知业务语法沿用原输入拒绝，不重做一套领域规则。governed保护全部已有数据HTTP路由，包括commands、history和E09实际路由，不能留下读取绕过。缺/错/重复认证返回401；已认证但越权返回403；保留原400/404/409/503和严格JSON。客户端actor字段不是身份，仍作为未知字段拒绝。

## 准确变更表

| 现有边界 | 最小修改 | 责任 |
|---|---|---|
| CommandController及现有读取Controller | governed解析一次Authorization，取得服务器actor并调用集中政策 | HTTP协议 |
| 新Actor、Role、AccessPolicy | 普通类型及具体认证/动作权限逻辑 | actor来源与权限 |
| CommandExecutor | 增加明确actor命令入口，旧实现默认拒绝不支持的审计要求 | 不默默降级的契约 |
| JdbcRequestService.execute | 复用锁/事务，以actor重载在同连接确认业务结果、审计和E09事件 | 本次持久确认 |
| 新V5迁移 | audit表及请求结果actor归属，旧记录明确为local-teaching | schema演化 |
| 三个JDBC构造及E09实际数据库装配 | 经一个具体SchemaBootstrap选择AUTO_LOCAL或REQUIRE_CURRENT，旧构造默认AUTO | 迁移与运行分开 |
| 独立migration main/脚本 | 用独立migration凭据migrate，不启动HTTP | 发布前迁移 |
| backup/restore脚本与manifest | 现有MySQL工具、完整生产表清单、全新测试目标 | 恢复证明 |
| CI workflow或等价入口 | 调用真实Wrapper和项目验证工具，固定基线 | 可重复验证 |

主流程是“严格HTTP输入 → 服务器actor → 集中授权 → 既有可靠事务 → 原领域动作 → journal、ledger、Outbox、actor审计共同确认 → 明确结果”。不加ThreadLocal万能上下文、多层转发或领域中的Servlet/Spring/token依赖。后续教材须以真实落地符号替换计划名。

## 审计与幂等不变量

audit至少保存服务器记录ID、actor/role、请求key、命令、已确认结果类别、时间及重试标记，不保存token或密码。已授权业务成功和可预期拒绝须持久审计；audit插入失败与本次journal、ledger和Outbox一起回滚，不能伪称“以后补日志”也是共同确认。

认证和当前授权发生在旧结果复用之前。请求key绑定服务器actor和精确命令，不允许另一actor取回原结果或冒领责任。旧ledger通过迁移明确为local-teaching，不倒填给新用户。同actor同key重试保留原业务结果和事件效果；新增审计可以记录本次重试而不修改原结果。

403若保存审计，仅记录拒绝尝试，不占业务ledger或冒充动作；audit不可用时明确503并保持无业务效果。401没有可信actor，不算已确认业务actor记录。读取路由的实际审计范围逐一写明，不声称几条日志已经覆盖全部访问。

## 显式schema与最小权限

AUTO_LOCAL保持旧教材自动迁移。REQUIRE_CURRENT用runtime凭据验证已应用迁移、checksum、当前版本和无pending；空history、缺迁移、future/异常状态或checksum不匹配都失败，不migrate、不建schema、不关闭validate。仅调用validate不能代替“schema已实际迁移”的明确检查。

migration账号只对明确教学schema拥有本次CREATE/ALTER/INDEX/REFERENCES及必要数据迁移权限，无全局管理权限。runtime逐表授予：journal、ledger为SELECT/INSERT；Outbox按实际ack语句增加UPDATE；回执通常SELECT/INSERT；audit为SELECT/INSERT；Flyway历史仅SELECT。没有CREATE/ALTER/DROP/DELETE。E09去重SQL需要什么权限，以真实源码决定，不提前授schema ALL。

新凭据只在ignored env/cnf；不改原teaching账号、系统服务、全局PATH或配置。故障和清理仅在明确测试schema执行，正常factoryos_teaching数据保持。

## 备份恢复与CI

准备时只运行了便携mysqldump的无连接version命令，实际为8.4.11；没有执行备份。计划以首参数defaults-extra-file加载私有凭据，使用single-transaction、no-tablespaces、set-gtid-purged=OFF、skip-lock-tables、skip-add-locks、skip-add-drop-table和result-file保存SQL字节，避免PowerShell重定向编码变化。不加databases，避免导出对原库的CREATE/USE。

表清单来自当前已迁移schema，包含journal、请求结果/actor、V3分类/index、E09 Outbox/回执、audit和Flyway元数据。若默认没有trigger/view/routine，可明确相应边界；发现新对象不能静默漏掉。single-transaction不保护并发DDL；本轮验收暂停自有合成写者/dispatcher，不承诺在线PITR。

目标为全新的factoryos_restore_test，存在即拒绝，不自动DROP或覆盖。校验dump无跨库语句，以MySQL客户端文件stdin导入。先逐表比较行数、主键排序canonical值与hash，再验证REQUIRE_CURRENT、原key重试和业务/事件/审计事实；不能跨schema读取原ledger假装恢复。

CI文件调用真实验证命令，本机以同样命令及干净副本执行。GitHub远程任务只有实际跑过才PASS；未授权push/远程执行时NOT_RUN。workflow存在不等于云端通过。部署证据来自确实运行的本机fresh配置、最小权限账号、require-current启动和HTTP探针，不推断Linux或公网。

## 验证与阅读门

回归E00—E09对象、CLI、HTTP、MySQL、历史与事件。真实HTTP验证token缺/错/重复、viewer越权、operator不能审批、manager运行Golden/受控流程、读取绕过拒绝、actor注入拒绝，检查拒绝后的库存、单据、journal、ledger、事件和audit。

真实runtime连接验证正常SELECT/业务INSERT/派送UPDATE，以及CREATE/ALTER/DROP/DELETE被拒且原表不变。仅测试库trigger让audit真实写失败，验证多表回滚；同actor重试、跨actor同key拒绝和重启audit保留有实际证据。空/欠迁移/checksum异常schema启动失败；显式迁移后runtime启动正常。

备份退出0、非空、真实SHA-256；fresh restore逐表及功能检查。运行Wrapper verify、mysql profile、既有CLI/server工具、新治理/恢复工具、出版检查和独立阅读。具体新命令及数量在源码实际落地后写入课程；当前新增能力均NOT_RUN，不创建E10标签或标verified。

## 代价、边界与核对来源

新增角色/配置检查、audit写入与恢复操作成本；原合作锁和串行回放成本仍在。本课不提供SSO、多租户、密码登录、远程密钥管理、生产TLS网关、动态撤权或异地容灾。观测只记录实际request/actor/key/结果关联及实测运行信息，不加监控全家桶或虚构延迟。正式模块依赖收束留给E11。

核对资料：[MySQL mysqldump](https://dev.mysql.com/doc/refman/8.4/en/mysqldump.html)、[MySQL GRANT](https://dev.mysql.com/doc/refman/8.4/en/grant.html)、[Flyway validate](https://documentation.red-gate.com/flyway/reference/commands/validate)、[Java 21 MessageDigest](https://docs.oracle.com/en/java/javase/21/docs/api/java.base/java/security/MessageDigest.html)。这些只支持选择边界，不替代真实权限、审计和恢复实验。
