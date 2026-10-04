# E04 网络验证

2026-10-04，Java21 / Maven3.9.16 / Tomcat10.1.48 / Jackson2.19.1。命令记录包括源码及工具哈希，存储集成继续使用真实MySQL8.4.11隔离教学测试库。

## 已执行

- `mvnw.cmd -B -Pmysql verify`：60项单元测试（其中9项真实Tomcat/JDK HttpClient测试）、6项MySQL集成测试；失败0、错误0、跳过0。见 [mysql.json](E04/mysql.json)。
- 独立新JVM启动Servlet，实际HTTP跑通原Golden Path，重复收货/完工返回409，查询保持80/10。见 [http-process.json](E04/http-process.json)。
- 原12个CLI场景全部通过，见 [cli.json](E04/cli.json)。26项教材/CLI/包校验器回归通过，见 [tooling.json](E04/tooling.json)。
- HTTP拒绝覆盖重复字段、尾随JSON、未知字段、类型错误、损坏UTF-8、尺寸/媒体类型、不存在引用、状态冲突及真实文件写失败；失败后查询原状态，保存字节不变，并实际解除故障恢复。
- `book.json`核对真实历史标签与本阶段待发布源码；`clean.json`从真实Git树导出全新目录重新构建、跑HTTP单元/MySQL集成及CLI契约。课程 `REVIEW.md`记录独立阅读审查。

## 修复与边界

保留 `mysql-compile-serial-failure`：严格编译发现HttpServlet序列化字段边界，已把容器注入应用声明为transient并说明不支持序列化Servlet迁移业务。保留 `tooling-archive-newline-failure`：优化历史Git快照时发现Windows自动换行转换；用仅此Git命令的 `core.autocrlf=false` 保持真实LF，不改全局配置，26项测试重跑通过。

默认HTTP入口仍使用内存，退出丢失状态。构造注入同一FactoryApplication可使用文件或MySQL；主线不增加公开重置接口。本阶段没有Spring，也未承诺多人数据库并发、身份治理或公网部署。Tomcat报告的JVM模块开放建议仅涉及其内存泄露检测，本次不修改全局Java选项，不能由功能测试宣称无资源泄漏。
