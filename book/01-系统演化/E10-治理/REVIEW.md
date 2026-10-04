# E10 独立阅读审查

日期：2026-10-04。已实读Actor/Role/TokenAuthenticator/AccessPolicy、CommandExecutor、两个Controller、WebConfiguration、SchemaBootstrap、MigrationTool、JdbcRequestService授权/归属/审计事务、V5、15治理单元与7项GovernedHttpIT、9项GovernedRequestServiceIT、4项SchemaBootstrapIT及2项RuntimePermissionIT。完整运维初始化/common/backup/restore、DatabaseSnapshotCli、RecoveryProbe和restore guard已读，真实140单元/69MySQL、治理入口、最小权限与备份恢复均PASS，阅读门通过；clean尚NOT_RUN，真实发布由后续报告确认。

| 维度 | 当前结论 | 证据与待完成项 |
|---|---|---|
| 主流程 | 通过 | 身份→政策→旧确认/领域→原事实与审计→commit，读取仅认证 |
| 命名 | 通过 | Actor/Role、outcome_code/is_retry、REQUIRE_CURRENT与独立migration凭据 |
| 规则归属 | 通过 | 政策控制角色/controlled，数量状态仍领域；HTTP不复制授权 |
| 抽象成本 | 通过 | 具体三token/政策/schema准备，未引身份平台或通用上下文 |
| 注释质量 | 通过 | why controlled、授权先旧结果、审计确认后拒绝、history非持久访问审计 |
| 测试价值 | 通过 | 全角色矩阵、真HTTP/key/audit trigger/runtime/schema，六表恢复、原key/pending/receipt与拒绝覆盖均已执行 |
| 教材对应 | 通过 | 七H2/实际policy摘录、治理/运维/恢复真实符号与pwsh命令，结果可查 |
| 演化真实性 | 通过 | E09新身份反例真实200→最小治理→140/69回归→新目标恢复；clean/tag由最终发布确认 |

服务器只读私有env三token，严格字符/长度/互异，无默认token；scheme可忽略大小写而token精确，重复/逗号合并/空白异常401。两个HTTP路由所有方法都先认证，OPTIONS不会成为读取绕过；认证后的未知JSON actor仍400。policy对全部治理角色拒绝OPEN创建，避免旧语义绕审批。

可信Actor进入同一可靠事务，AccessPolicy先于savedResult，精确ID/role/command归属；403和key冲突保存尝试audit但不占新ledger。audit插入失败与本次原事实共同回滚；确认拒绝在commit和锁清理后抛出，不走失败回滚。旧本地模式命名local-teaching，HTTP不提供该身份；governed服务显式LOCAL_TEACHING/noActor入口guard已实读，403在数据库之前且不audit，新增真实IT检查各表0。

SchemaBootstrap不以validate成功代替完整schema：REQUIRE_CURRENT须current、无pending、全SUCCESS且不执行migrate，清理禁用。旧构造AUTO_LOCAL保持教材便捷模式，MigrationTool使用另一套明确环境。V3字节码checksum类保持原包/源码，不能为命名改迁移历史。

实读GovernedHttpIT核对无/错/重复token、401不改事实、403审计但无业务、manager真实受控fixture、伪actor/重复JSON无效果、跨actor不复用、HTTPContext重开、OPEN403及history认证且不增访问audit。GovernedRequestServiceIT核对原成功/拒绝恢复、角色变化先授权、精确actor/key及真实audit trigger回滚；故障后不仅比journal/ledger/audit/outbox，还实际查成品0、原料2、任务QUALITY_PASSED，移除trigger后同key可完成。

Schema四IT真实隔离空schema/pending V5/checksum/future及failed状态，finally明确恢复测试库，不静默repair。Runtime两IT用不同账号完成真实controlled、history、收件与ack，DDL/DELETE/事件payload UPDATE必须MySQL42000权限拒绝，列级UPDATE(delivered_at)脚本已核对。ops只接受明确两个schema，自有目录拒绝reparse/CreateNew、ACL当前用户、已有账号不改密码、restore存在拒绝不DROP；元数据清点用root，dump仅backup账号，导入仅新restore迁移账号，密码在私有cnf且Start-Process Hidden。

DatabaseSnapshotCli只读REPEATABLE_READ、UTC、六表按PK排序全值，规范化列/PK/AUTO_INCREMENT和全行hash，SQL NULL保留且200000总上限；backup前后与restore逐表hash/行数对照，原文件hash另核对。当前canonical不包括二级索引/FK/CHECK完整DDL，教材明确这一比较范围；single-transaction不承诺并发DDL。恢复相等完成后才做业务原key重试，避免新audit干扰原表比较。

实际`ci-mysql-current.json`执行140单元、69真实MySQL集成0失败/错误/跳过，14CLI、11课/55文档/11区域通过；`migration-account/migration-v5-current`记录独立账号实际迁移，runtime许可与DDL/DELETE/payload改写拒绝在真实数据库执行。`governed-web/governed-restart`真实fat JAR和第二JVM最小权限HTTP通过缺/错/重复token、越权、身份注入、OPEN绕审批、跨actor、history及80/10。

`backup-source`先构造两个事件、一已收件一pending且原80/10，`backup-current`非空真实dump及源before/after相等；`backup-manifest/restore-manifest`公开六表逐表行数/hash完全一致：20/5/1/2/40/32，两个schema名导致完整snapshot hash不同属预期。`restore`实际新schema导入及canonical一致；`restored-function`恢复runtime原key原结果、旧receipt去重、pending继续并最终receipt2/pending0。`existing-restore-refused`是预期非零失败记录；`restore-guard`真正对调用前后六表canonical比较，明确拒绝覆盖且数据完全保留，不能把只检查失败退出当保护证据。

两次backup真实环境失败保留，PowerShell5模块与pwsh Set-Acl的SeSecurityPrivilege分别有日志；最后common改.NET Access-only DACL，不请求SACL或重设owner/group，pwsh实际backup/restore通过。Java-D参数已明确引用，当前Maven classpath准确解析。阅读门通过；clean与发布尚待root最终记录，不冒称已执行。远程CI、Linux/macOS运维、线上DDL/PITR与完整访问审计未执行/不支持，不能由本地CI或恢复推出。

干净Git树3adb3383c21c25147d2f9ca42c6956fedabe2afd的实际archive重编译49个生产类和27测试类，通过140单元、69真实MySQL、旧12个fresh JVM CLI，0失败/错误/跳过，见reports/E10/clean.json。该树后仅补充教材/报告结果，不改变被验证的生产代码和工具。
