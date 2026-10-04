# E11 独立阅读审查

日期：2026-10-04。已实读冻结后的入口、Commands、domain验证与库存/状态、应用/端口、JDBC可靠请求、历史HTTP/装配、persistence.events、operations快照及架构检查器、负例与真实编译mutation源码。旧业务语义按真实回归核对，新增架构护栏按编译图和数据owner核对。阅读门PASS；clean与发布标签尚待根验收，不预称完成。

| 维度 | 当前状态 | 具体证据 |
|---|---|---|
| 主流程 | PASS | FactoryOS保留入口/CLI装配，Commands解释动作；Replay恢复Commands，应用和JDBC不再回指装配类 |
| 命名 | PASS | domain表达库存/单据，application表达命令与协调，三个port只表达真实调用协议；SQL与运维owner独立定位 |
| 规则归属 | PASS | Identifiers/Pieces公共验证仍是同一权威；库存与状态只在domain，Controller没有业务规则或SQL |
| 抽象成本 | PASS | 唯一兼容FactoryOS有既有main/execute/run理由；没有领域wrapper、Base层、新Maven模块或新依赖 |
| 注释质量 | PASS | 同Connection、消费/确认窗口、端口生命周期、V3永久约束与checker盲区解释决定，未逐行翻译Java |
| 测试价值 | PASS | mysql实际140 unit +69 MySQL IT无失败/错误/跳过；CLI14、事件/治理新进程、恢复库pin/六表guard与46工具检查均PASS，真实隔离编译禁止边被检出 |
| 教材对应 | PASS | 7段正文、真实阅读符号、单个durable-command精确摘录、正常/拒绝/架构路径及练习答案对应源码 |
| 演化真实性 | PASS，发布待实证 | Design在搬包之前；旧图49类，新图51类；原V3源码/class/database checksum保留；Git标签不预填 |

baseline精确三边FactoryOS→FactoryApplication→FactoryReplay→FactoryOS已读；实际SCC还包含JdbcRequestService。另一包循环包括SnapshotCli→DatabaseSettings与JdbcRequestService→AccessPolicy，最终旧包SCC含factoryos、events、governance、history与persistence。baseline按E11矩阵拒绝包含旧类位置，不将每项说成旧业务错误。其SQL检查明确NOT_RUN，源码已改变时不得把当前源码当成旧版本。

新编译图 `architecture-current.json` 及detail实际读取51个生产顶层类、1056原始依赖、26条SQL、零违规、零类/包非平凡SCC。嵌套类合并仅去掉同一顶层类内部边，原始依赖仍保留；限定名和同包边由jdeps读取，不止检查import。四个装配例外限定到具体类；纯规则白名单排除SQL、文件IO及外部框架。Controller只持有HistoryReader，WebConfiguration返回可close的具体Bean，因此读取契约不增加调用者未需要的生命周期动作。

JdbcRequestService仍拥有journal/result/audit/outbox的同Connection确认；SQL表及写入列声明按真实owner核对。consumer独立提交完整receipt并严格比payload，dispatcher只写delivered_at。快照动态SELECT仅允许已读的六表白名单和主键标识符拼接，不给任意SQL拼接放行。V3和CommandKind FQN保留，MigrationPinProbe在E10已经存在的恢复库真实核对新class SHA、CRC1597029548、实际Flyway checksum及REQUIRE_CURRENT，无repair/迁移DDL。pom和SQL migrations未增加变化。

已存在的真实证据：

- `reports/E11/mysql.json/.txt`：实际Wrapper构建140单元测试与69 MySQL集成测试，零失败/错误/跳过。
- `reports/E11/cli-workflow.json/.txt`：14个新JVM的原Golden、拒绝与controlled状态/返工样例通过。
- `reports/E11/events-process.json/.txt`：新JVM seed、dispatch1、dispatch0、同key重启80/10与dispatch0通过。
- `reports/E11/migration-pin-restored.json/.txt`：原恢复库与重建V3原指纹/数据库checksum一致。
- `reports/E11/architecture-current.json`及detail：当前实际编译图、逐文件hash、SQL及原迁移指纹通过。
- `reports/E11/tooling.json/.txt`：46项工具测试通过，其中19项为新架构正反例。
- `reports/E11/architecture-mutation.json/.txt`：临时副本Inventory完全限定SQL字段实际严格编译成功，真实jdeps检出禁止边，默认源码hash不变。
- `reports/E11/governed-inspect.json`、`governed-restart.json`：两个Web JAR/runtime新JVM认证读取80/10与保护历史，不冒称重新seed完整角色矩阵。
- `reports/E11/restored-snapshot-guard.json`：新operations快照入口真实读取旧恢复库，拒绝再次restore后六表全部保持。
- `reports/E11/baseline-architecture-final.json`：保留旧编译图对新边界的预期拒绝；并非默认入口故障。
- `reports/E11/architecture-initial-fail.json`：checker曾把业务动作字符串create误识SQL；修正语句识别并保留负例回归，不修改业务迁就检查器。

`test_verify_architecture.py`已实读并实际通过具体禁止边、SCC、表/列owner、schema、动态SQL、未知参数和反射负例；另有真实编译副本实验。独立git show era-10对照16个搬迁类，去除package/import与空白后实现正文相同；JDBC/历史diff为Commands和port引用，两个验证入口改public以满足跨包访问。静态图不能解释反射/动态插件，SQL扫描不是完整Java数据流与SQL语法；外部框架内部未递归扫描。上述检查不是JVM或进程安全隔离，也不代替数据库授权与行为回归。出版、clean与标签尚未在本审查预称通过。

干净Git树566fd62feb3b36a42bec3c91f4f2705f33fa78bb的archive真实重新编译51生产/27测试，140单元、69MySQL、架构0违规及旧12fresh JVM CLI均PASS，见reports/E11/clean.json。后续仅补教材和结果，生产源码及验证工具未变化。
