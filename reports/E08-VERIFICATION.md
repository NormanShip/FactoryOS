# E08 查询、分页与资源边界验证

2026-10-04，Java 21 / Maven 3.9.16 / MySQL 8.4.11；生产依赖版本未改变。

## 真实测量与决定

`query-experiment.json` 与 `query-measurements.json` 保存同一 100002 条合法命令、相同数据库环境下的四个对照：PRIMARY/复合索引 × OFFSET/keyset。五轮预热、三位置、每种三十次，seed 42 仅打乱测量顺序，共 360 个真实样本。测量覆盖执行、读取、映射和关闭结果集，不含连接、导入、哈希、EXPLAIN、HTTP 或完整业务历史重放。

深页 p50：PRIMARY+OFFSET 22.7284 ms、复合+OFFSET 34.5124 ms、PRIMARY+keyset 0.4966 ms、复合+keyset 0.7367 ms。EXPLAIN ANALYZE 中 PRIMARY 的扫描行数从 96400 降到 400。当前数据没有证明复合索引的耗时收益，生产只采用现有主键与游标分页；不宣称这是普遍性能规律，也不宣称业务写入全重放已优化。实验两个 UUID 自有表已实际清理。

## 真实升级与回归

- `legacy-seed.json`：编译好的 E07 产物在真实 schema 2 写入六条旧命令，包含多空格及 Tab，最终库存 80/10。
- `build-for-upgrade.json`：E08 编译和两个 JAR 构建成功；该命令明确跳过测试，仅用于迁移前准备。
- `legacy-upgrade.json`：真实 Flyway V2→V3，CLI 恢复 80/10、采购 RECEIVED、生产 COMPLETED。FactoryOS.class 自身没有变化，迁移及 JDBC 类变化由源码哈希记录。
- `legacy-http.json`：真正 Boot JAR 的 GET /history 逐条核对旧命令文本原样、六条序号和分类。不是重新生成旧数据后冒充升级。
- `mysql.json`：实际 Wrapper `-Pmysql verify`，117 项单元与 37 项真实 MySQL 集成测试，失败、错误、跳过均 0。新增 8 项数据库历史测试与 4 项真实 HTTP 测试。
- `cli-workflow.json`：14 个独立 JVM 场景通过，包括原 Golden Path 和受控流程。`tooling.json`：27 项校验工具测试通过。

205 条匹配记录分页为 100/100/5，逐条比对；两种写入路径核对全部 12 类命令。四个真正被 LOCK TABLES 阻塞的 SELECT 经 PROCESSLIST 观察后，第五个查询明确拒绝；解锁后恢复。真实 SQL 失败六次后资源仍可用。HTTP 验证未知/重复参数 400、非 GET 405、无历史能力的模式 501、失败安全 503，以及不修改事实。

阅读门见本课 REVIEW；教材和干净 Git 树独立运行结果分别见 book-final/clean。历史序号以字符串输出，JavaScript 不丢 BIGINT 精度。

## 边界与未执行

单次最多读 101 条、返回 100 条；每个查询实例最多四个在途查询，SQL 5 秒及连接/socket 有界。跨页不是数据库一致快照；末页 nextAfter=null 只说明当次可见的记录结束。没有缓存、后台任务、Redis 或线程池。

V3 对原日志只补分类，不重写文本；MySQL DDL 失败不承诺整体事务回滚。真实迁移失败中断后的人工恢复实验为 NOT_RUN。上述查询实验不代替未来生产负载评估。
