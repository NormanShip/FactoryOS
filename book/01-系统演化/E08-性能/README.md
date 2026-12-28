# E08：先测历史页，保留真正有收益的变化

同样取出 100 笔收货记录，为什么数据库有时要读 96,400 行？把扫描量从 400 行降到 100 行，查询就一定更快吗？

[版本 era-08](https://github.com/NormanShip/FactoryOS/tree/era-08) · [JdbcHistoryQuery.java](https://github.com/NormanShip/FactoryOS/blob/era-08/src/main/java/factoryos/persistence/JdbcHistoryQuery.java#L37-L85) · [原始测量报告](https://github.com/NormanShip/FactoryOS/blob/era-08/reports/E08/query-measurements.json) · [对比 E07 → E08](https://github.com/NormanShip/FactoryOS/compare/era-07...era-08)

## 当前世界与新需求

可靠请求重建工厂时加载全部成功历史；浏览历史也不应该拿全表回内存再切100条。新需求是按动作种类和既有序号读取后续页面，保持原日志字节、顺序与业务事实。

本课先使用真实FactoryOS验证25,000次采购2、收货、生产1消耗2、完工的固定循环，加两条物料命令，共100002成功命令，最终原料0、成品25000。种子42只用于查询顺序交错，业务数据不是随机生成。两张实验表与正常journal/结果表分开。

## 旧方案的具体问题

深OFFSET需要越过前面的匹配行。加复合索引能改变扫描路径，但不保证本机取回100行更快；把缓存或索引先写进代码再补漂亮数字不能形成证据。

`query-experiment.json`实际运行隔离脚本，`query-measurements.json`保存MySQL8.4.11/JDBC9.4.0/JDK21环境、两表逐字数据、SHA256、SQL/参数、12个case的JSON与ANALYZE执行计划、5轮预热与30轮交错样本。四变体在first、middle、late各精确返回相同100行，360个正式样本全保留。

计时从 `executeQuery` 开始，包括取回数据、映射 100 条 `Entry` 和关闭 `ResultSet`。连接、语句准备、参数绑定、数据验证与导入、哈希计算、断言、执行计划和 HTTP 都不计时。预热结束后，每组采集 30 个正式样本。将耗时从小到大排列，按最近秩法（nearest rank）取第 15 个值为 p50，第 29 个值为 p95。表中将原始纳秒值换算成毫秒后，四舍五入保留两位小数。

| 表上可用的索引与分页方式 | first p50/p95 | middle p50/p95 | late p50/p95 |
|---|---|---|---|
| 仅主键，偏移分页（OFFSET） | 0.52 / 2.40 | 12.51 / 17.19 | 22.73 / 34.67 |
| 另有复合索引，偏移分页 | 0.71 / 1.06 | 16.75 / 24.82 | 34.51 / 49.65 |
| 仅主键，游标分页（keyset） | 0.62 / 1.02 | 0.68 / 1.07 | 0.50 / 0.99 |
| 另有复合索引，游标分页 | 0.59 / 1.05 | 0.65 / 0.98 | 0.74 / 1.11 |

## 同一页收货记录，为什么会读 96,400 行或 400 行

翻到 `HistoryQueryExperiment.validatedCommands`。头两条命令登记物料，接着每轮依次创建采购单、收货、创建生产单、完工。因此第一笔收货的日志序号是 4，第二笔是 8，第 24,000 笔恰好是 96,000。这个规律只适用于本次实验数据。

`pagePositions` 把 `late` 定在第 24,000 笔收货之后。无论走哪条路径，读者都应拿到序号 96,004 至 96,400 之间的同一批 100 条收货记录。先算一遍要经过哪些记录，再核对执行计划。

| 实际访问路径 | 从哪里开始，走到哪里 | 扫描节点实际输出行数 |
|---|---|---:|
| 主键、偏移分页 | 从头按序号读，凑齐 24,100 笔收货，再丢掉前 24,000 笔 | 96,400 |
| 复合索引、偏移分页 | 只沿收货记录往后走，仍需越过前 24,000 笔 | 24,100 |
| 主键、游标分页 | 从序号 96,000 之后开始，每读 4 条找到 1 笔收货 | 400 |
| 复合索引、游标分页 | 同时限定收货种类和序号下界，直接取后续 100 笔 | 100 |

游标省掉了反复走过前面各页的工作。复合索引 `(command_kind, sequence_number)` 还能跳过其他动作。两者节省的是不同的工作，所以可以先改变翻页方式，再决定是否值得多维护一棵索引。

### 对照执行计划

在书站选中「中间页」，展开最后两项的执行计划，找出 `using` 后的索引名。再切到「深页」，把扫描行数换成 p50 耗时。扫描行数最少的方案，耗时也最短吗？阅读纯文本时，可以直接查章首的原始测量报告。

<HistoryComparison />

这里还要查清数据库实际选了什么。在 `era-08` 的 `reports/E08/query-measurements.json` 中，找到 `plans` 里 `variant` 为 `composite-index-keyset` 的三条记录，展开各自的 `explainAnalyzeTree`。同一张建有复合索引的表，`first` 和 `middle` 都显示 `using PRIMARY`，到 `late` 才出现 `using ix_kind_sequence`。只凭耗时表的行名，无法把中间页的耗时差异归功于复合索引。

在确实用上复合索引的 `late` 页，扫描节点输出从 400 行降到了 100 行，取回这一页的中位耗时却从 0.50 毫秒变成了 0.74 毫秒。本章据此保留主键和游标，暂不加索引。现有计时没有把各项开销分开，也没有测量 HTTP 请求或库存回放的总耗时。

## 本次最小设计

| 实际位置 | 责任与边界 |
|---|---|
| experiments/history | 两自有表、固定有效数据、四变体、原样本与清理 |
| CommandKind.fromCommand | 唯一动作分类元数据；保留旧合法空白与原命令文本 |
| V3__command_kind | Java Flyway迁移，500行分批回填元数据，不增加复合索引 |
| HistoryQuery/Entry/Page | 输入1..100、排他after、明确序号与nextAfter类型 |
| JdbcHistoryQuery.page | 单短连接SQL keyset，最多取101行、返回最多100，四槽之外拒绝 |
| HistoryController | GET /history参数及错误协议；不回放业务或自己分页 |

V3读取原command_text，经唯一Java分类器回填command_kind，再改为非空；自身字节码CRC32提供非null Flyway校验，已发布迁移类和包须保持。旧V1/V2、命令文本与事实不改。MySQL DDL不是整段可回滚事务，迁移失败要保留并诊断，不自动删Flyway历史。

history只在Boot显式mysql或reliable-mysql有对应Bean；memory/file返回501 UNSUPPORTED。每个JdbcHistoryQuery实例最多四个读取slot，不排无界队列，也不取得业务写锁；失败或关闭均释放slot/连接。SQL按kind及sequence>after、有序LIMIT(limit+1)取回，查询默认50、最大100，用多一条判断nextAfter。序号以十进制字符串传给浏览器，避免BIGINT丢精度。

注意实验和接口相差一条。实验只取 100 条来比较耗时。若接口在同一批数据上从 `after=96000` 开始取 100 条，还会多读到序号 96,404，用它确认有下一页。交给读者的 `nextAfter` 仍是 `"96400"`，否则下一页就跳过了这笔收货。

## 沿代码走一遍

1. 先读 `experiments/history/HistoryQueryExperiment.java#experiment-flow` 和 `measured-query`，从数据验证、隔离表、页面等价到计划、预热、样本及cleanup走一遍；确认性能结论先于生产变化。
2. 看 `CommandKind.fromCommand` 与 `db/migration/V3__command_kind.java#migrate/getChecksum`，观察同一分类器怎样处理旧多空格/TAB，不改原command文本。
3. 读 `HistoryQuery`、`HistoryEntry`、`HistoryPage`，明确after排他、limit范围、严格递增序号、nextAfter及不可变列表。
4. 从 `JdbcHistoryQuery.page` 看slot、只读短连接、参数化SQL、取回上限、去掉探测行和finally释放。它不调用FactoryReplay。
5. 读 `HistoryController.query/history/options`：必需kind、默认after=0/limit=50、未知/重复参数拒绝，400/501/503/405都有明确形状及Allow GET。
6. 读 `JdbcHistoryQueryIT.keysetPagesSkipOtherKindsAndGapsWithoutDuplicatesOrLostRows` 的205条匹配事实，页100/100/5与精确列表相等。再读真正MySQL锁表后PROCESSLIST观测四读者、第五容量拒绝与解锁恢复，以及重命名表导致真实SQL失败后释放slot。
7. 看 `HistoryHttpIT.boundedPagesAreDisjointAndLaterWritesAreNotACrossPageSnapshot` 和memory/file真实网络501，观察新写入后页可见与journal/结果表不因读取改变。最后对照旧 `JdbcRequestService`：业务命令仍重放完整成功历史，不以一段SQL快证明整个业务已经快。

下面是实际页面查询，资源限制和cursor一起可读：

<!-- code: ../../../src/main/java/factoryos/persistence/JdbcHistoryQuery.java#bounded-history-page -->
```java
public HistoryPage page(HistoryQuery query) {
    if (query == null) {
        throw new FactoryException(FactoryException.Code.INVALID_INPUT, "history query is required");
    }
    if (closed) {
        throw new StoreException("history query is closed");
    }
    if (!slots.tryAcquire()) {
        throw new StoreException("history query capacity is four concurrent readers");
    }
    try {
        if (closed) {
            throw new StoreException("history query is closed");
        }
        try (Connection connection = DriverManager.getConnection(
                settings.url(), settings.user(), settings.password())) {
            connection.setReadOnly(true);
            List<HistoryEntry> entries = new ArrayList<>(query.limit() + 1);
            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT sequence_number, command_kind, command_text FROM command_journal "
                            + "WHERE command_kind = ? AND sequence_number > ? "
                            + "ORDER BY sequence_number LIMIT ?")) {
                statement.setQueryTimeout(5);
                statement.setString(1, query.kind().name());
                statement.setLong(2, query.after());
                statement.setInt(3, query.limit() + 1);
                try (ResultSet rows = statement.executeQuery()) {
                    while (rows.next()) {
                        if (entries.size() == query.limit() + 1) {
                            throw new StoreException("history result exceeded its SQL page bound");
                        }
                        entries.add(new HistoryEntry(Long.toString(rows.getLong(1)),
                                CommandKind.valueOf(rows.getString(2)), rows.getString(3)));
                    }
                }
            }
            boolean hasNext = entries.size() > query.limit();
            if (hasNext) {
                entries.removeLast();
            }
            String next = hasNext ? entries.getLast().sequence() : null;
            return new HistoryPage(entries, next);
        } catch (SQLException | IllegalArgumentException failure) {
            throw new StoreException("cannot read database history page", failure);
        }
    } finally {
        slots.release();
    }
}
```
<!-- /code -->

## 运行与失败实验

隔离测量可重新运行但输出使用新路径保护原证据：

```powershell
. ./tools/java-env.ps1 | Out-Null
./mvnw.cmd -q compile dependency:build-classpath '-Dmdep.outputFile=target/classpath.txt'
. ./.tools/mysql-env.ps1
$measurement = 'reports/E08/query-' + [guid]::NewGuid() + '.json'
pwsh -NoProfile -File experiments/history/run-experiment.ps1 -OutputFile $measurement
./mvnw.cmd -B -Pmysql verify
```

实验只在明确教学测试库、两UUID自有表上执行；正常journal/request_result未被批导入。已有输出路径会拒绝，表创建冲突也不会认作自己拥有；cleanup失败记录为FAIL而不是只报查询快。

准备自有合成MySQL世界并启动Boot reliable-mysql后，在另一终端读取已经确认的历史：

```powershell
Invoke-RestMethod 'http://127.0.0.1:8080/history?kind=PURCHASE_RECEIVE&after=0&limit=1'
Invoke-RestMethod 'http://127.0.0.1:8080/history?kind=PRODUCTION_COMPLETE&after=0&limit=100'
```

正常响应为entries和nextAfter；有下一页时将它作为下一次after。`limit=0`、`limit=101`、负cursor、超BIGINT、未知kind、未知参数或重复kind必须400；用POST必须405与Allow GET；旧memory/file即使没有数据也必须501，不返回假空页。存储不可用或容量满为503，不改变事实。

旧数据迁移要先用真实旧编译产物保存合法多空格/TAB日志，再用新版本迁移并逐字查询，最后才运行会清理自有测试库的完整IT。`history-legacy-input.txt/output.txt`及 `tools/verify_history_migration.py`为这条路线保留真实输入与检查。`--seed`须在自有空测试库、已经构建的E07产物上执行，工具检查V2存在且V3不存在；当前E08已构建后会拒绝seed，不能按示例删除V3或Flyway历史。新编译产物运行 `python tools/verify_history_migration.py` 验证真实迁移和恢复；启动相同测试库的Boot Web JAR后，另一终端运行 `python tools/verify_history_http.py --base-url http://127.0.0.1:8080` 逐字检查历史。记录器工作树哈希不能替代被运行旧产物的SHA256。

本轮 `legacy-seed.json`实际在schema2保存六条旧合法日志，`build-for-upgrade.json`仅构建新代码，`legacy-upgrade.json`真实迁移V2→V3恢复80/10与单据，`legacy-http.json`真实Web JAR逐字核对原空白和动作类别，全部PASS。FactoryOS.class本阶段没改，seed/upgrade相同SHA正常；变更的JDBC与新迁移有各自源码证据。

## 练习与参考

[练习](EXERCISES.md)要求从计时范围、执行计划和分页结果解释性能差异，推导游标位置，并核对旧数据迁移。最后一题把收货改成月底集中发生，检验本章的选择在什么条件下值得重做实验。[参考解析](SOLUTIONS.md)给出数据与源码依据。性能实验之外，仍需单独执行接口检查和业务回归。

## Change Design 与下一步

先行范围及实测后选择见 [CHANGE-DESIGN.md](CHANGE-DESIGN.md)，实读见 [REVIEW.md](REVIEW.md)。隔离测量、旧数据迁移与HTTP逐字核对实际PASS；`mysql.json`117单元/37真实MySQL集成均0失败/错误/跳过，含8历史查询与4历史HTTP集成；`cli-workflow.json`14独立JVM、`tooling.json`27工具与`book-final.json/book-release.json`9课/45文档/9区域均PASS，阅读门通过。`clean.json`从Git树`a60b0617626d3390e40a71a80f87ac3d6df8d465`的archive重新构建通过117单元、37MySQL与旧12CLI；发布前出版器使用明确pending工作区，`era-08`真实标签见发布记录。

nextAfter为null只说明本次可见匹配末页，不承诺跨请求快照；后续新事实可能在之后读取出现。keyset避免反复越过先前页面，但筛选稀疏分布仍可能扫描较多，当前数据不能证明所有分布都适合已有PRIMARY。stock/业务写入的完整回放、事件投递和保留策略未在本课解决。E09从事实已提交但外部副作用可能失败/重复的矛盾继续。
