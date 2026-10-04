# E07 独立阅读审查

日期：2026-10-04。已实读实际CommandExecutor、FactoryApplication/FactoryReplay、CommandRequest、RequestResult、JdbcRequestService、DatabaseSettings、V2迁移、CLI及两个HTTP入口适配，4项ReliableInputTest、4项ReliableEntryTest、13项JdbcRequestServiceIT和4项ReliableHttpIT。已核对mysql-final、reliable-script、web-requests、web-restart、cli-workflow、clean与book真实报告，阅读门、教材与干净导出通过；最终标签另核对。

## 复述一次可靠请求

入口明确选择可靠模式，验证调用者key及命令；没有key生成UUID。请求新建连接并先取得合作会话锁，才开启事务。原key存在则精确比较命令并取原答复；否则最新日志通过唯一FactoryReplay重建普通对象并执行领域规则。成功变更写journal，成功/可预期拒绝写request_result，一次commit确认；异常尝试rollback，finally解锁，连接关闭。旧store生命周期锁与新短请求同名，避免两类合作写者同时改事实。

## 人工审阅表

| 维度 | 实读结论 | 证据或待执行项 |
|---|---|---|
| 主流程 | 可由上到下复述 | reliable-request区域保留完整锁、事务、原结果、写入及清理顺序 |
| 命名 | 表达业务边界 | CommandRequest、RequestResult、savedResult、decide、appendCommand/saveResult明确输入与结果 |
| 规则归属 | 原规则复用 | FactoryReplay唯一恢复，采购/生产/库存不依赖框架或SQL |
| 抽象成本 | 有当前理由 | CommandExecutor只有两类真实实现，旧实现拒绝key；无空转发服务 |
| 注释质量 | 解释不变量 | 先锁后快照、合作写者、已有请求自行释放、未知commit与同key确认 |
| 测试价值 | 通过 | 真连接latch/barrier、成功总量/状态/journal/ledger，真实trigger回滚、同key并发/恢复及两个隔离坏例，实际105单元+25IT与CLI/Boot JAR通过 |
| 教材对应 | 按实际源码 | 七H2、两个表、完整可靠请求区域、请求fixture与不同结果边界 |
| 演化真实性 | 正确区分旧边界与新需求 | Change Design先写；旧单写者第二连接拒绝不是超发，故意错误只在明确测试库实验 |

## 具体审查与诚实边界

CommandRequest验证key1..64 ASCII标识字符，区分大小写；命令合法Unicode、单行、至多512字符，strip首尾但保留内部空白。V2结果表使用ascii_bin key、二进制命令、主键与成功/拒绝CHECK；Java精确比较已有命令，不依赖默认SQL不区分大小写排序。

JdbcRequestService在取得GET_LOCK后才建立事务读取，锁在commit之后释放；SQL异常与运行时失败都尝试rollback，清理失败通过抑制异常保留原失败。数据库设置对Flyway及JDBC集中添加有限连接/socket默认值，允许的参数须唯一且有界，query逐项设有限超时。

两个并发IT分别覆盖受控issue与真实HTTP兼容complete；都核对成功数量、库存事实及错误类别。隔离无协调实验通过barrier确保两连接先读10，成功量15与合法余额同时断言；隔离autocommit实验真实第二写失败，证明第一写不能事后撤销。正常trigger实验核对两表不增及恢复后库存/采购状态，再移除故障用同key执行成功。

同key原拒绝和查询是协议的刻意结果，世界后来改变不会改写原答复。未提供key的内部UUID不是调用者已知重试契约。旧memory/file/mysql收到key拒绝，重复HTTP Header两入口变更前拒绝；存储故障仍503且响应不泄露内部连接详情。

实读指出TAB分隔请求原先混入invalid列表，实际因旧模式不支持key而拒绝，不能作为语法拒绝证据。现已区分旧模式unsupported说明，并在真正可靠CLI第二JVM用TAB分隔返回原完工OK；输入语法与能力拒绝均有准确断言。回放还补上独立行格式guard及真数据库多行腐败日志拒绝实验，防止宽泛空白拆分使损坏历史变合法。

`mysql-final.json/txt`实际退出0，105单元、25MySQL集成均0失败/错误/跳过；13项可靠数据库测试含两个隔离反例，4项ReliableHttpIT含实际网络并发和独立CLI正常/失败/恢复。前一次mysql.json的104/23保留，最终结论采用补强后的完整执行。

`reliable-script.json/txt`实际执行pwsh run.ps1 -ReliableMySql与requests fixture，原key重复返回原OK、库存80/10；`web-requests.json/txt`以同一数据库的相同key通过Boot fat JAR真实HTTP再次返回原结果，随后无key新请求的重复收货/完工409；`web-restart.json/txt`第二个JVM实际查询80/10和RECEIVED/COMPLETED。`cli-workflow.json/txt`原12加受控2共14新JVM场景通过，旧普通入口行为保持。

`clean.json/txt`实际从Git树 `6be24966d7d78a666517e207bd6ec8b81354cc3f` 的archive重新构建并执行105单元、25MySQL集成（含独立CLI正常/失败/恢复）及旧12CLI全部通过。`book.json/txt`实际核对8课、40文档、8源码块，E00—E06读取真实标签、E07读取明确pending工作区。最终标签另核对发布报告。

未知commit后精确网络断线实验未执行，仍NOT_RUN；代码的同key确认机制、trigger失败回滚和正常重启不代替该特定故障实验。当前不保护非合作直接SQL写者，不证明吞吐、关系库存全模型或外部副作用事务。
