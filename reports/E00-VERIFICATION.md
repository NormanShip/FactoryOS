# E00 验收记录

日期：2026-10-04（Asia/Shanghai）。源码以本课 `era-00` 发布标签为准；运行时尚未发布的工作树内容由各 `.json` 中真实 SHA-256 绑定。工具版本与官方来源见 `toolchain/ENVIRONMENT.md`。

已实际通过：Java 21 `--release 21 -Xlint:all -Werror` 编译；12个独立 JVM CLI场景（INV-01—08）；Golden Path逐字输出对照；11个CLI检查器测试；修复 Windows换行夹具后7个出版测试；执行包校验及17个独立风格参照测试。证据为 `E00/cli.json`、`golden-run.json`、`cli-verifier-tests.json`、`publishing-tests-fixed.json`、`pack.json` 及各自同名 `.txt`。

隔离变异实验 `E00/mutation.json`：移除不足库存保护后仍可编译，但同一场景检测到木板-1、成品91和错误完成状态；原源码哈希不变。本结论仅限该变异。

阅读门见 `book/01-系统演化/E00-命令行工厂/REVIEW.md`。主流程、规则、命名、边界、教材对应已审查；Git发布与干净目录复验由实际 `E00/clean.json` 和后续发布清单核对，不写虚构SHA。

保留失败记录：`E00/publishing-tests.json` 为原包测试在Windows自动写CRLF造成的失败；修复只调整临时夹具写入换行，没有放宽断言。`E00/reference-windows.json` 和 `reference-pwsh.json` 因原包脚本签名策略被阻止（BLOCKED）；同源码的显式编译运行已通过，不修改系统策略。Linux脚本与跨系统可移植性未执行（NOT_RUN）。

未支持：持久化、崩溃恢复、并发与网络事务。收货和完工只承诺单线程内存中的可预期拒绝不留下半更新。
