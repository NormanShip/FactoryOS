# E10 身份、审计、最小权限与恢复验证

2026-10-04，Java21 / Maven3.9.16 / MySQL8.4.11；没有新增依赖。V5绑定旧请求的local-teaching身份并新增实际请求审计。

## 已执行

`ci-mysql-current.json`实际调用本地CI入口：140项单元测试、69项真实MySQL集成测试，失败/错误/跳过均0；普通CLI的旧12与受控2个fresh JVM场景、11课/55文档/11源码区域出版引用均通过。首轮`ci-mysql.json`保留FAIL：未知store提示新增governed-mysql后旧精确文本断言未同步；同步完整文本后重跑，没有删除断言。

`baseline-no-identity-contract.json`实际旧E09 Web JAR对无身份写请求返回200而非新要求的401；这是新增治理需求反例。`baseline-artifact.json`记录被执行旧JAR SHA-256 f5dde7063ade539e1c06eb0a0072e4440b7246921be474fbfbb2fe08d2684b65，工作树哈希与被执行旧产物不同。

`initialize-accounts.json`实际创建仅回环、仅教学测试库的runtime、migration与backup账号；私有env/cnf受忽略、不保存到教材。`migration-account.json`验证实际migration账号可读取当前V5，真正V4→V5的有限账号迁移由SchemaBootstrapIT执行。运行账户可读写当前业务，但CREATE/ALTER/DROP/DELETE和事件payload UPDATE均真实拒绝；仅UPDATE(delivered_at)允许。

`governed-web.json`使用新Web JAR和最小权限runtime账号，实际HTTP验证无/错/重复token401、viewer写403、operator审批403、OPEN创建403、JSON actor注入400、跨身份key403；manager审批受控Golden，库存80/10。`governed-restart.json`另一个fresh JVM恢复相同80/10和完工历史，读取与OPTIONS均要求身份。

真实audit INSERT trigger使本次journal、ledger、Outbox与审计共同回滚，库存和任务保持；清除自有trigger后原key可完成。授权先于旧结果复用；成功、业务拒绝、重试与有可信actor的403/409保存各自审计，不保存token。401没有可信actor，history只有认证而无持久访问审计。

## 恢复演练状态

`backup-source.json`实际构造80/10原事实、一份已提交receipt和另一条pending事件，所有自有写进程已退出。`backup-current.json`实际mysqldump退出0，dump SHA-256为c3feb26e9966735de05f779ac92cf1402f904a42e18036cda98e0ae16e6e28f0；导出前后六表canonical相等。`restore.json`只用新restore迁移账号导入全新factoryos_restore_test，功能探针前六表列、主键、AUTO_INCREMENT和全部值与原快照相等；公开行数/摘要见backup-manifest.json与restore-manifest.json。

`restored-function.json`实际新restore运行账号执行REQUIRE_CURRENT、两个原完工key重试及80/10/额外0/1库存；Outbox仍两条，原receipt仍去重，另一pending实际收件/确认后receipt=2、pending=0。`existing-restore-refused.json`保留预期退出1，`restore-guard.json`以拒绝前后全表快照断言六表完全不变，整体退出0。

首次备份的PowerShell5模块加载失败和pwsh的SeSecurityPrivilege失败保留；修复为.NET Access-only DACL读写，仅当前SID独占访问、不处理SACL/owner/group，未申请管理员权限。当前备份与恢复均以PowerShell7真实运行。Java编码参数的早期PowerShell拆分失败及修复后的migration检查也保留，不冒充数据库故障。

## 边界与未执行

当前身份是三个私有Bearer token对应固定角色，未实现密码登录、SSO、动态撤权、多租户或公网TLS。仅本机Windows/PowerShell7运行部署；Linux、远程CI和公网部署NOT_RUN。备份只覆盖暂停自有写者的六表事实；不承诺并发DDL或时间点恢复。canonical比较包括列、主键、AUTO_INCREMENT及所有值，未比较全部二级索引、FK、CHECK定义。原包样例不是完整FactoryOS，当前主线也不是完整ERP。

干净Git树3adb3383c21c25147d2f9ca42c6956fedabe2afd的实际archive重编译49个生产类和27测试类，通过140单元、69真实MySQL、旧12个fresh JVM CLI，0失败/错误/跳过，见reports/E10/clean.json。该树后仅补充教材/报告结果，不改变被验证的生产代码和工具。
