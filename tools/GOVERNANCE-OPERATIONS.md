# E10 隔离教学库的权限、备份与恢复

这些工具仅操作 `127.0.0.1:13306` 上明确拥有的 `factoryos_teaching_test` 和全新 `factoryos_restore_test`。保留 Java 21、MySQL 8.4.11 和现有 Jackson；不增加依赖、不修改普通教学库、旧账号、全局 Git 或 MySQL 配置。

## 阅读入口

1. `governance-common.ps1` 的 `Get-RuntimeGrants`：权限的唯一脚本定义。
2. `initialize-governance.ps1`：先保存私有所有权凭据，再创建独立账号。
3. `DatabaseSnapshotCli.snapshot-main`：验证目标、只读一致性事务、逐表取值、输出规范化证据。
4. `backup-governance.ps1`：有权限的元数据清点、导出前后快照、真实 dump 摘要。
5. `restore-governance.ps1`：拒绝已有恢复库、受限账号导入、六张表全部值对照。

## 准备与权限初始化

使用 Windows 上的 PowerShell 7（`pwsh`），从仓库根目录执行。不要从继承了 pwsh 模块路径的会话调用旧 `powershell.exe`。先确认本次阶段全部 migration 已由维护账号应用，六张表已存在。运行时账号没有自动迁移权限。

```powershell
. ./tools/java-env.ps1
./mvnw.cmd -B verify
./mvnw.cmd -B dependency:build-classpath '-Dmdep.outputFile=target/classpath.txt'
pwsh -NoProfile -File tools/initialize-governance.ps1
```

初始化使用已存在的 `.tools/mysql-runtime/root-client.cnf`，只创建随机新账号。凭据只写入已忽略的 `.tools/governance/`；该目录 DACL 禁用继承，只授当前 Windows 用户访问，所有生成文件用 `CreateNew`。ACL 使用 .NET 的 Access-only 读写，保留 owner/group 与 SACL，不调用 `Set-Acl` 或请求审计权限；重复调用保持同一限制。命令行、公开 manifest 和输出不携带密码。初始化发现已有凭据会拒绝；确认是本工具先前创建的账号后，显式执行：

```powershell
pwsh -NoProfile -File tools/initialize-governance.ps1 -ReuseExisting
```

复用检查私有 metadata、全部账号与凭据文件，保留密码与现有授权，不自动修复部分失败。若某次建账号过程中失败，查看私有客户端错误与 `accounts.json`，保留现场；不要删除文件后盲目重跑。

| 账号 | 限定权限 |
|---|---|
| runtime | journal/result/audit/receipt 的 `SELECT, INSERT`；outbox 的 `SELECT, INSERT` 与仅 `UPDATE(delivered_at)`；Flyway history 的 `SELECT` |
| migration | 当前隔离 schema 的 `CREATE, ALTER, INDEX, REFERENCES, SELECT, INSERT, UPDATE, DELETE` |
| backup | 当前隔离 schema 的 `SELECT` |

`runtime-env.ps1` 只设置 `FACTORYOS_RUNTIME_JDBC_URL/USER/PASSWORD`，不会替换原维护账号，供最小权限测试使用。`migration-env.ps1` 设置 `FACTORYOS_MIGRATION_JDBC_*`，与 `MigrationTool` 一致。真正启动受治理业务时，显式将 runtime 三项映射到应用的普通 JDBC 变量，并使用 REQUIRE_CURRENT 入口：

```powershell
. ./.tools/governance/runtime-env.ps1
$env:FACTORYOS_JDBC_URL = $env:FACTORYOS_RUNTIME_JDBC_URL
$env:FACTORYOS_JDBC_USER = $env:FACTORYOS_RUNTIME_JDBC_USER
$env:FACTORYOS_JDBC_PASSWORD = $env:FACTORYOS_RUNTIME_JDBC_PASSWORD
```

不要在整套集成测试前这样映射；旧故障实验仍需要独立维护凭据。

## 导出与全量比对

停止该隔离库的业务写入、迁移与 dispatcher，再执行：

```powershell
pwsh -NoProfile -File tools/backup-governance.ps1
```

默认输出到一个全新 `.tools/governance/backups/e10-<UTC>-<UUID>/`。可用 `-OutputDirectory` 指定这个私有 backups 目录下的全新子目录，已有目录拒绝。

脚本先用既有 root 配置读取当前 schema 的 metadata，确认恰好六个已知 base table，并确认 triggers、views、routines、events 都为零；未知表或任何这些对象导致导出拒绝。只有这次真实清点合格，才允许 `--skip-triggers`。不能用权限不足的 backup 账号观察到零对象来代替清点。

数据导出只使用 backup 账号：`--defaults-extra-file` 为第一参数，`--single-transaction --no-tablespaces --set-gtid-purged=OFF --skip-lock-tables --skip-add-locks --skip-add-drop-table`。不使用 `--databases`，并拒绝 `USE`、`CREATE/DROP DATABASE` 与跨 schema 表指令。导出前后都生成只读快照，任何变化导致失败并保留文件，不生成成功 manifest。

快照记录每表全部列的名称、SQL 类型、空值/默认值、字符集/排序规则、主键顺序、自增序列与按主键排序的全部行。值以字符串保留大整数、小数和微秒时间精度，SQL NULL 是 JSON null，二进制值为 Base64。Flyway checksum 与全部历史行自然包括在内。每表 SHA-256 覆盖这些规范化字段；总行数上限 200000，超过明确拒绝。本工具为小规模教材库设计，不宣称线上热备或 PITR。

`manifest.json` 记录真实客户端/服务器版本、源 schema、UTC、dump 与两份快照 SHA-256、逐表行数与摘要。原始行快照、dump、凭据与 private 客户端日志可能含教学数据，都留在 ignored 私有目录；公开报告只应摘取不含凭据的摘要和验证结果。

## 恢复到全新 schema

```powershell
pwsh -NoProfile -File tools/restore-governance.ps1 -BackupDirectory '<备份命令返回的绝对目录>'
```

脚本先校验三份文件的 SHA-256 与固定名称，核对源快照，再检查 `factoryos_restore_test` 不存在。root 只创建这个全新库与随机 restore 账号；数据通过只拥有恢复库权限的 migration 账号输入到 mysql 原生客户端。所有客户端都用 PowerShell `Start-Process -WindowStyle Hidden` 和文件 stdin，密码不进入参数。不执行 DROP，也不改源库。恢复导入完成才授予恢复 runtime 表权限。

`restored.json` 与 `restore-manifest.json` 保存完整恢复证据；逐表列定义、主键、自增序列、全部行与源快照完全相等才输出 `RESTORE_OK`。原始快照的 schema 名称不同属预期，不用整个文件摘要冒充数据相等。

恢复库已存在时重跑会失败，明确说明已保留该库；这是验证拒绝覆盖的失败样例。中途失败同样保留 schema、私有所有权 metadata 与日志，本工具不自动清理或重新初始化。随后由调用者使用 `.tools/governance/restore-runtime-env.ps1` 的 runtime 三项，显式映射 JDBC 变量，在 REQUIRE_CURRENT 模式启动业务并重试原 request key。业务查询和重试会产生审计事实，应在 `restored.json` 已完成之后执行，不污染恢复全量相等的证据。

## 验证边界

脚本语法检查不等于数据库验证；编译、最小权限的真实拒绝、成功 dump、完整恢复、拒绝已有库、require-current 启动及原 key 重试必须由阶段验收实际执行并记录。调用者需要固定便携 MySQL 客户端与 root 配置、已编译 helper、当前 Maven 生成的 `target/classpath.txt`（或者已复制的 `target/dependency/*.jar`）、独占静止的隔离教学库；缺失时明确失败，不跳过。
