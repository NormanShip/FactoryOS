# E10：身份、审计与恢复责任

昨天批准采购单的主管今天换了岗位。他用同一个请求键再次提交审批，系统应该先查旧结果，还是先判断他现在能做什么？

[版本 era-10](https://github.com/NormanShip/FactoryOS/tree/era-10) · [AccessPolicy.java](https://github.com/NormanShip/FactoryOS/blob/era-10/src/main/java/factoryos/governance/AccessPolicy.java#L8-L28) · [审计测试](https://github.com/NormanShip/FactoryOS/blob/era-10/src/test/java/factoryos/persistence/GovernedRequestServiceIT.java) · [对比 E09 → E10](https://github.com/NormanShip/FactoryOS/compare/era-09...era-10)

## 当前世界与新需求

可靠请求与本地收件可以恢复，但还不能回答谁批准、调用者能做什么、运行账号是否能修改schema，以及完整恢复后重试会不会重复。新需求覆盖可信身份、动作权限、持久审计、迁移/运行分权与完整六表备份恢复。

本课增加显式governed-mysql。原memory/file/mysql/reliable-mysql保持已发布教学入口；这些未治理入口只能用于它们声明的本地边界。治理HTTP的身份来自服务器私有Bearer配置，不接受command JSON中的actor字段。

## 旧方案的具体问题

`baseline-no-identity-contract.json/txt`真实旧E09 Web JAR在无token时返回200，新要求应为401；旧版本尚未承诺身份，所以这是新需求反例。`baseline-artifact.json`记录被执行旧Web JAR SHA256`f5dde7063ade539e1c06eb0a0072e4440b7246921be474fbfbb2fe08d2684b65`与真实era-09来源；当前工作树哈希不能替代其编译来源。首次probe的连接资源关闭TypeError另有失败记录，修正工具后才得到真正协议反例，不能把工具失败当认证结论。

只有journal的备份会丢请求结果、Outbox、回执及责任记录。相同key恢复后再次执行，或者已消费事件重新派送，都可能失去原确认依据。恢复需要核对完整数据与schema，还要在新目标用原key重试，而不是继续读取原库。

## 本次最小设计

| 实际位置 | 责任与边界 |
|---|---|
| Actor/Role/TokenAuthenticator | 服务器固定viewer/operator/manager；三不同私有token，无默认密码 |
| AccessPolicy.authorize | 唯一动作权限与governed创建必须controlled；领域仍验证数量、引用及状态 |
| CommandController/HistoryController | 认证先于方法/输入；命令身份进入应用事务，history仅认证 |
| JdbcRequestService.execute(Actor,request) | 先授权后复用结果，精确actor/role/command归属，审计共同确认 |
| V5__request_actor_audit.sql | 旧ledger明确local-teaching；request_audit持久责任、结果、重试标记 |
| SchemaBootstrap/MigrationTool | AUTO_LOCAL与REQUIRE_CURRENT分开，显式迁移凭据 |
| initialize/backup/restore-governance.ps1 | 自有账号、最小权限、六表canonical备份与全新目标恢复 |
| DatabaseSnapshotCli.read | 只读一致性事务、逐表列/主键/自增序列/全行规范化摘要，最多200000行 |

VIEWER只能stock/show及history；OPERATOR加建立、收货、领料、质检、返工、完工；MANAGER加审批和取消。所有治理角色新建单据都必须controlled，不能利用legacy OPEN跳过审批。权限不是领域状态：操作获准后仍可能缺货、引用未知或状态不允许。

认证后当前授权先于原结果复用；key绑定精确actor ID、role与command。同actor重试保留原效果并另增is_retry审计；越权或key冲突审计确认后才返回403/409，不占新业务ledger。audit失败则本次journal、ledger、Outbox与audit共同回滚，HTTP503。401无可信actor不写业务审计，严格JSON拒绝也未进入应用；history只认证不持久访问审计，不能声称记录了所有访问。

governed服务拒绝无Actor与显式LOCAL_TEACHING，在进入数据库前403、不写审计；普通可靠教学构造仍支持local/可信Actor调用。HTTP三token不会产生LOCAL_TEACHING，调用者JSON也不能声明Actor。runtime仅必要SELECT/INSERT与Outbox的UPDATE(delivered_at)，无DDL、DELETE或改事件payload的权限；迁移和备份各用独立账号。

## 昨天批准过，今天还能拿到昨天的成功答复吗

打开章首的审计测试，找到 `currentAuthorizationIsCheckedBeforeReusingAnEarlierManagersResult`。用户 `manager` 以主管身份批准了采购单 `P1`。保持用户 ID、请求键 `APPROVE` 和命令 `purchase approve P1` 全部不变，只把角色从 `MANAGER` 改成 `OPERATOR`，再发一次请求。这个测试直接向应用传入两个身份对象，模拟权限变更。

第二次返回 403。先别据此判断采购单的状态。分别查三张表，会看到三个不同的问题各有答案。

| 要回答的问题 | 应该查哪里 | 这次实验的结果 |
|---|---|---|
| 采购单曾经获批吗？ | `command_journal` | 审批命令只有一条，查单仍为 `APPROVED` |
| 谁持有原来的成功结果？ | `request_result` | 键 `APPROVE` 仍属于原来的 `MANAGER` |
| 今天谁尝试了审批？ | `request_audit` | 新增一条 `OPERATOR` 的 `FORBIDDEN` 记录，`is_retry` 为假 |

最后一格最容易猜错。调用者确实又发了一次请求，但这次在授权处就被拦住了，程序没有复用旧结果。沿着 `JdbcRequestService.execute` 找到 `authorize` 和 `savedResult` 的调用顺序，再回头读 [E07 的请求键语义](../E07-可靠性/README.md)，就能说清复用答复多了什么前提。

## 沿代码走一遍

1. 从 `WebConfiguration.tokenAuthenticator/factoryApplication` 看governed-mysql先检查三私有token，再用已迁移schema装配；凭据只来自环境。
2. 读 `TokenAuthenticator.authenticate#bearer-authentication`：唯一Header、严格32..128 ASCII token、scheme不区分大小写而token精确，JDK MessageDigest比较全部候选后选固定Actor。
3. 读 `AccessPolicy.authorize/permission`，对照三角色、controlled与未知语法边界，再回原领域看为什么数量和单据状态仍只由业务对象决定。
4. 从 `CommandController.command/options` 看认证先于405/JSON，actor字段严格拒绝，401 WWW-Authenticate Bearer；再看 `HistoryController.history/options` 没有认证的GET/OPTIONS同样401。
5. 看 `JdbcRequestService.execute#reliable-request` 的授权→savedResult→领域→原确认→appendAudit→commit→已确认拒绝，别把拒绝尝试审计误读为业务成功。V5旧actor默认与本次服务器身份不同。
6. 读 `SchemaBootstrap.prepare` 的REQUIRE_CURRENT：validate成功仍须current存在、无pending、全部SUCCESS；它不migrate。`MigrationTool.main`只读取独立migration环境，先显式迁移再核验。
7. 读真实 `AccessPolicyTest`、`TokenAuthenticatorTest`、`GovernedHttpIT` 与 `GovernedRequestServiceIT`，看越权前后完整事实、key归属、重启、真实audit trigger。再读 `SchemaBootstrapIT` 空/pending/checksum/future拒绝与 `RuntimePermissionIT` 真runtime许可/拒绝，最后按 `tools/GOVERNANCE-OPERATIONS.md` 进入Get-RuntimeGrants→DatabaseSnapshotCli.read/readTable→backup→restore逐表比较。

实际权限入口如下；这里识别动作，领域检查继续在原对象中：

<!-- code: ../../../src/main/java/factoryos/governance/AccessPolicy.java#access-policy -->
```java
public void authorize(Actor actor, String command) {
    if (actor == null || command == null || command.isBlank() || command.length() > 512
            || command.indexOf('\n') >= 0 || command.indexOf('\r') >= 0) {
        throw invalid("authorization requires an actor and one command line");
    }
    String[] words = command.strip().split("\\s+");
    if (actor.role() == Role.LOCAL_TEACHING) {
        return;
    }
    Permission permission = permission(words);
    if ((words[0].equals("purchase") || words[0].equals("production"))
            && words.length > 1 && words[1].equals("create")
            && !words[words.length - 1].equals("controlled")) {
        throw forbidden("governed creation requires controlled approval workflow");
    }
    if (permission == Permission.READ || actor.role() == Role.MANAGER
            || (permission == Permission.OPERATE && actor.role() == Role.OPERATOR)) {
        return;
    }
    throw forbidden("actor role does not allow this action");
}
```
<!-- /code -->

## 运行与失败实验

完整IT同时要求维护账号、已经初始化的独立runtime账号、已迁移的六表与三token；首次准备按 [运维说明](../../02-架构思考与附录/04-治理与隔离实验运维.md) 完成自有schema与账号。下面在这些前置已经具备的本机加载私有环境，runtime-env此时只设置独立RUNTIME变量，不替换维护账号。文件不进入教材/Git，其他机器须准备自己的合成配置；缺配置不得跳过测试：

```powershell
. ./tools/java-env.ps1 | Out-Null
. ./.tools/mysql-env.ps1
. ./.tools/governance-token-env.ps1
. ./.tools/governance/runtime-env.ps1
./mvnw.cmd -B -Pmysql verify
```

维护账号先准备本机自有测试schema，初始化仅创建新随机账号；重复初始化须明确-ReuseExisting，不重置已有口令。显式迁移使用独立变量：

```powershell
./mvnw.cmd -q compile dependency:build-classpath '-Dmdep.outputFile=target/classpath.txt'
pwsh -NoProfile -File tools/initialize-governance.ps1
. ./.tools/governance/migration-env.ps1
$governanceClasspath = 'target/classes;' + (Get-Content -Raw target/classpath.txt).Trim()
java '-Dfile.encoding=UTF-8' -cp $governanceClasspath factoryos.persistence.MigrationTool
```

在已完成显式迁移、配置最小权限runtime及三私有token的合成世界启动；runtime-env只设置独立RUNTIME变量，须在当前启动进程明确映射，不能在全套IT前替换维护账号：

```powershell
. ./.tools/governance/runtime-env.ps1
$env:FACTORYOS_JDBC_URL = $env:FACTORYOS_RUNTIME_JDBC_URL
$env:FACTORYOS_JDBC_USER = $env:FACTORYOS_RUNTIME_JDBC_USER
$env:FACTORYOS_JDBC_PASSWORD = $env:FACTORYOS_RUNTIME_JDBC_PASSWORD
java -jar target/factoryos-0.1.0-web.jar --server.port=8080 --factoryos.store=governed-mysql
# 另一终端同样加载三私有token，目标须全新空测试工厂。
python tools/verify_governed_http.py --base-url http://127.0.0.1:8080
```

过程工具分operator执行、manager审批，同key仍原OK，最终80/10；无/错/重复token401，viewer写入/operator审批403，OPEN绕过403，伪actor字段400，跨actor旧key403，history无身份401。加 `--inspect-only`只核对第二进程已恢复历史与库存；不能在已有固定ID上把重新seed错误当成功。

停止自有测试库写者、迁移和dispatcher后，用backup账号导出，随后恢复到固定全新factoryos_restore_test：

```powershell
pwsh -NoProfile -File tools/backup-governance.ps1
pwsh -NoProfile -File tools/restore-governance.ps1 -BackupDirectory '<备份输出的绝对目录>'
```

脚本拒绝已有输出/恢复库，保留中途失败，不DROP或覆盖。高权限元数据清点须恰好六base tables且无trigger/view/routine/event，才允许跳过这些对象；dump客户端由文件stdin和第一参数私有cnf启动，密码不进参数。源before/after与restored逐表比对列定义/字符集/排序、PK、自增序列及全部值hash，SQL NULL保持null，大数/小数/微秒以字符串、二进制Base64；总行数上限200000。canonical当前不比较二级索引/FK/CHECK的完整DDL，mysqldump保留它们，不把Flywaychecksum说成所有实际结构已相等。先完成restore相等证据，再映射restore-runtime环境启动REQUIRE_CURRENT功能重试，避免新增审计污染逐表比较。

本轮从已确认的80/10世界开始，`tools/RecoveryProbe.java prepare`先收件原完工，再新建独立合成完工，构成两个事件、一个已收件和一个pending。运行备份与新目标恢复后，先有六表逐值相等，再用恢复runtime验证原key与两种事件边界。实际命令形状如下，prepare要求前述源状态，verify要求已完成新目标恢复；不要在任意已有数据上重跑prepare：

```powershell
java '-Dfile.encoding=UTF-8' -cp $governanceClasspath tools/RecoveryProbe.java prepare
# backup/restore相等完成后，再加载恢复账号并验证功能。
. ./.tools/governance/restore-runtime-env.ps1
$env:FACTORYOS_JDBC_URL = $env:FACTORYOS_RUNTIME_JDBC_URL
$env:FACTORYOS_JDBC_USER = $env:FACTORYOS_RUNTIME_JDBC_USER
$env:FACTORYOS_JDBC_PASSWORD = $env:FACTORYOS_RUNTIME_JDBC_PASSWORD
java '-Dfile.encoding=UTF-8' -cp $governanceClasspath tools/RecoveryProbe.java verify
pwsh -NoProfile -File tools/verify_restore_guard.ps1 -BackupDirectory '<同一备份绝对目录>'
```

`backup-manifest.json/restore-manifest.json`公开摘要逐表一致：journal20、Flyway5、receipt1、Outbox2、audit40、ledger32，dump SHA256为`c3feb26e9966735de05f779ac92cf1402f904a42e18036cda98e0ae16e6e28f0`。整份源/恢复snapshot因schema名称不同而hash不同，判断依据是每表类型/值摘要一致。`restored-function.json`实际恢复runtime在新schema返回原key原OK、80/10，旧receipt ALREADY_RECORDED，仅pending继续，最终receipt2/pending0。`restore-guard.json`在之后再次调用restore，断言拒绝且调用前后六表canonical完全相同；原`existing-restore-refused.json`保留预期失败，不冒称失败命令PASS。

运维使用Windows PowerShell7 `pwsh`。两次真实失败保留：旧PowerShell5模块加载、pwsh Set-Acl要求SeSecurityPrivilege；common现用.NET Access-only仅修改DACL，保留owner/group和SACL，随后backup-current/restore实际PASS。不以放宽权限或删恢复目标获得成功。

本地CI入口是 `pwsh -NoProfile -File tools/ci-verify.ps1 -MySql -PendingStage E10`，实际ci-mysql-current已执行真实Wrapper、14CLI及出版检查。无-MySql会明确输出数据库NOT_RUN；远程CI没有执行，保持NOT_RUN。

## 练习与参考

[EXERCISES.md](EXERCISES.md)要求区分认证/授权/领域拒绝、审计与业务确认、备份与恢复；[SOLUTIONS.md](SOLUTIONS.md)按当前真实符号给依据。一次有token的200不足以证明治理，必须核对拒绝、责任、最小权限和恢复后的事实。

## Change Design 与下一步

先行设计与后续API核对见 [CHANGE-DESIGN.md](CHANGE-DESIGN.md)，实读见 [REVIEW.md](REVIEW.md)。`ci-mysql-current.json`实际140单元/69真实MySQL集成均0失败/错误/跳过、14CLI与11课/55文档/11区域出版PASS；治理Web JAR及第二JVM用runtime最小权限运行80/10，独立migration、真实权限拒绝、backup-current/restore/restored-function/restore-guard均PASS，阅读门通过。clean尚NOT_RUN，真实标签和最终出版/干净复验待root记录；当前不把这些后续步骤宣称通过。

固定三角色是教学选择；token轮换须重启，未提供SSO、用户管理、动态撤权、TLS入口或多租户。默认服务仍回环。备份只支持静止的明确教学schema，不能称在线PITR或异地容灾；原合作锁、完整回放和人工Outbox成本仍在。E11再通过真实依赖图收束包边界。
