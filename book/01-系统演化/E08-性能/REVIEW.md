# E08 独立阅读审查

日期：2026-10-04。已实读隔离实验、全部实际统计与late执行计划、CommandKind、HistoryQuery/Entry/Page、JdbcHistoryQuery、HistoryController、Java V3及6项HistoryRulesTest、6项HistoryControllerTest、8项JdbcHistoryQueryIT、4项HistoryHttpIT。隔离测量、真实旧数据迁移、HTTP逐字核对及117单元/37真实MySQL集成已实际PASS，阅读门通过；Git树archive干净复验117+37+12CLI也已通过，真实发布标签由发布记录确认。

## 复述测量与生产选择

先用一个真实FactoryOS执行100002有效命令，固定循环得原料0/成品25000；两实验表逐行/hash对照。四变体和三页面共12case，5轮预热、30轮seed42交错，各页面精确等价，保留360样本及计划，cleanup只实际创建表。SQL时窗明确包含执行/取回/100映射/ResultSet关闭。

实际late PRIMARY OFFSET22.73ms与keyset0.50ms，扫描96400变400；复合keyset扫描100但p50为0.74ms。由实测决定保留已有PRIMARY，不加复合索引，之后才实现V3元数据和GET/history。正常写入仍通过原事务，不用实验batch写真实journal或结果表。

## 人工审阅表

| 维度 | 实读结论 | 证据或待执行项 |
|---|---|---|
| 主流程 | 清楚 | 实验从验证到测量/cleanup，生产从typed query到slot/SQL/cursor/finally |
| 命名 | 清楚 | CommandKind、HistoryQuery、Entry、Page、after/nextAfter表达筛选与游标 |
| 规则归属 | 明确 | 分类元数据共用fromCommand；历史读取不复制领域规则或回放全部工厂 |
| 抽象成本 | 适当 | 具体JDBC查询、typed records与Controller，未引入缓存/Redis或通用Repository |
| 注释质量 | 有边界 | 计时范围、UUID表所有权、PRIMARY选择、BIGINT字符串及末页非快照 |
| 测试价值 | 已实际通过 | 真FactoryOS种子、四变体同页、360原样本/计划/cleanup；真实V2→V3、117单元/37MySQL、14CLI与27工具测试 |
| 教材对应 | 基于真实结果 | 七H2、准确四变体p50/p95、真实SQL区域、最小选择不夸大索引 |
| 演化真实性 | 顺序可查 | Design→only实验→实际测量→选择PRIMARY/keyset→旧产物seed→新迁移与逐字HTTP→完整回归→真实Git树archive复验；标签由发布记录确认 |

## 具体审查与边界

`query-experiment.json/txt`与 `query-measurements.json`实际PASS，数据为固定25,000循环，seed42只交错查询顺序；两表各100002、12case各30样本，计划与慢结果保留，两表均DROPPED。报告明确排除连接/准备、验证/导入、哈希/断言、计划与HTTP，不能给端到端加速结论。

生产query限制limit1..100、after非负；SQL最多101行，递增sequence字符串与nextAfter不可变。每实例四槽立即拒绝第五读取，不排无界队列，finally释放；闭合后新请求拒绝，既有读取自行完成。HTTP唯一已知参数、明确kind、默认0/50，方法405/Allow GET、不支持501、存储503均有类型边界。

V3按同一Java分类器分页500回填合法旧空白，command_text不改；自身字节码CRC32非null校验，迁移类和包须保持。MySQL DDL失败非整段事务撤销，不删除Flyway历史或改旧tag获得迁移通过。`legacy-seed.json`实际运行保留V2、尚无V3的旧编译产物，在schema2写六条合法多空格/TAB事实；`build-for-upgrade.json`仅skipTests构建新代码，不能作测试通过证据。`legacy-upgrade.json`实际V2→V3并恢复库存80/10与单据状态，`legacy-http.json`在新Boot Web JAR逐字核对六条原command与分类，全部PASS。FactoryOS.class本阶段未变，两次相同SHA正常；周边JDBC与新增迁移的变化仍由源码哈希记录。seed入口新增V2存在/V3不存在前置检查，避免在新产物上误称运行旧版本。

测试实读已覆盖12动作类别、旧空白不改字节、非变更/多行拒绝、BIGINT字符串、不可变递增页与严格参数。真实JDBC测试准备205条匹配事实，100/100/5三页与完整有序列表精确相等；SQL重命名故障和腐败元数据连拒六次后仍可正常读取。四连接容量测试由真实LOCK TABLES与PROCESSLIST观测四条阻塞SELECT后才测试第五拒绝，解锁后全部返回并可再读；10毫秒park仅条件退避，不算性能样本或以时间猜测并发。

真实HistoryHttpIT涵盖101条首100与后页新增事实可见、两表事实不变、空/最大cursor/参数/方法拒绝、legacy mysql也能读、Context关闭query、503不泄露连接详情。`mysql.json`实际117单元与37真实MySQL集成，0失败/错误/跳过，包括8项历史查询和4项真实HTTP数据库测试；`cli-workflow.json`14独立JVM与`tooling.json`27工具测试均PASS。`book-final.json`和`book-release.json`实际9课/45文档/9源码块核对PASS，发布前E08使用明确pending工作区而非尚未发布标签。`clean.json`从真实Git树`a60b0617626d3390e40a71a80f87ac3d6df8d465`的archive重新构建并通过117单元、37MySQL与旧12CLI；新增2CLI另有cli-workflow证据。阅读门通过；当前stock/业务写入全回放没有解决，分页不是跨请求快照，复合索引未比PRIMARY更快不代表永远无用。容量测试、性能样本和一般正确性结论各自报告，不互相代替。
