# E08：先测历史页，保留真正有收益的变化

阶段：E08。前置：[E07 可靠性](../E07-可靠性/README.md)。代码引用：`era-08`；发布前按明确pending工作区核对，发布后查询真实标签。本课先隔离测量，再实现有界历史读取，没有把一个查询的收益扩写成整个工厂的性能。

## 当前世界与新需求

可靠请求重建工厂时加载全部成功历史；浏览历史也不应该拿全表回内存再切100条。新需求是按动作种类和既有序号读取后续页面，保持原日志字节、顺序与业务事实。

本课先使用真实FactoryOS验证25,000次采购2、收货、生产1消耗2、完工的固定循环，加两条物料命令，共100002成功命令，最终原料0、成品25000。种子42只用于查询顺序交错，业务数据不是随机生成。两张实验表与正常journal/结果表分开。

## 旧方案的具体问题

深OFFSET需要越过前面的匹配行。加复合索引能改变扫描路径，但不保证本机取回100行更快；把缓存或索引先写进代码再补漂亮数字不能形成证据。

`query-experiment.json`实际运行隔离脚本，`query-measurements.json`保存MySQL8.4.11/JDBC9.4.0/JDK21环境、两表逐字数据、SHA256、SQL/参数、12个case的JSON与ANALYZE执行计划、5轮预热与30轮交错样本。四变体在first、middle、late各精确返回相同100行，360个正式样本全保留。

计时包括executeQuery、ResultSet取回、100条Entry映射与ResultSet关闭；不包括连接、prepare/bind、数据验证/导入、哈希、断言、EXPLAIN或HTTP。p50/p95为nearest rank，以下单位为毫秒、四舍五入到两位，原始纳秒在报告中：

| 变体 | first p50/p95 | middle p50/p95 | late p50/p95 |
|---|---|---|---|
| PRIMARY + OFFSET | 0.52 / 2.40 | 12.51 / 17.19 | 22.73 / 34.67 |
| 复合索引 + OFFSET | 0.71 / 1.06 | 16.75 / 24.82 | 34.51 / 49.65 |
| PRIMARY + keyset | 0.62 / 1.02 | 0.68 / 1.06 | 0.50 / 0.99 |
| 复合索引 + keyset | 0.59 / 1.05 | 0.65 / 0.98 | 0.74 / 1.11 |

late的ANALYZE显示PRIMARY扫描96400行对比keyset范围扫描400行；复合keyset扫描100行但该样本耗时没有更低。真实选择是保留已有PRIMARY、使用keyset，不新增未证明必要的复合索引。这个热数据SQL样本没有证明HTTP端到端倍数、其他硬件结果或stock/业务写入已经加速。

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

[EXERCISES.md](EXERCISES.md)要求复述计时边界、解释更少扫描行却未更快、推导101/100/cursor和迁移责任。[SOLUTIONS.md](SOLUTIONS.md)按实际数据与符号给出依据。检查器和业务回归仍需实际执行，性能表不是默认业务入口。

## Change Design 与下一步

先行范围及实测后选择见 [CHANGE-DESIGN.md](CHANGE-DESIGN.md)，实读见 [REVIEW.md](REVIEW.md)。隔离测量、旧数据迁移与HTTP逐字核对实际PASS；`mysql.json`117单元/37真实MySQL集成均0失败/错误/跳过，含8历史查询与4历史HTTP集成；`cli-workflow.json`14独立JVM、`tooling.json`27工具与`book-final.json/book-release.json`9课/45文档/9区域均PASS，阅读门通过。`clean.json`从Git树`a60b0617626d3390e40a71a80f87ac3d6df8d465`的archive重新构建通过117单元、37MySQL与旧12CLI；发布前出版器使用明确pending工作区，`era-08`真实标签见发布记录。

nextAfter为null只说明本次可见匹配末页，不承诺跨请求快照；后续新事实可能在之后读取出现。keyset避免反复越过先前页面，但筛选稀疏分布仍可能扫描较多，当前数据不能证明所有分布都适合已有PRIMARY。stock/业务写入的完整回放、事件投递和保留策略未在本课解决。E09从事实已提交但外部副作用可能失败/重复的矛盾继续。
