# E01 验收记录

日期：2026-10-04（Asia/Shanghai）。前置真实标签 `era-00` 为 `49a10d8a7392968d23dba662dce22dd7f718b92c`。本课发布引用 `era-01`；各执行记录保存工作树源码SHA-256，不冒充已发布提交。

已实际执行 `pwsh -NoProfile -File test.ps1`：Java21严格编译、14个对象规则测试、12个独立 JVM CLI场景全部通过（`E01/object-and-cli.json`）。fixtures相对E00无diff；重构减少CLI中的业务判断，增加具体库存、物料和单据对象，没有框架或生产依赖。

`E01/mutation.json` 在临时副本移除 Inventory 的唯一不足库存检查，原版12场景通过、坏版编译通过但拒绝场景检测到木板-1／成品91／错误已完工；原源码哈希不变。`E01/all-publishing-tests.json` 为22个出版/验收器测试通过。

`E01/history-fixed.json` 核对E00教材与源码来自真实标签、本课教材与当前源码对应；`E01/clean.json` 从真实暂存Git树导出，只依赖树内文件完成14对象+12CLI复验。初始 `teaching-history.json` 在本课lesson尚未写入时执行失败，保留该记录，不作为通过证据。

阅读门见 `book/01-系统演化/E01-对象职责/REVIEW.md`。Factory拥有目录与ID规则，Inventory拥有余额规则，单据拥有有限状态，ProductionTask负责单线程内存协作。两库存预检查不是数据库事务、并发锁或崩溃恢复；后续仍未提供持久化。
