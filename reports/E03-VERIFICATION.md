# E03 持久化验证

2026-10-04，工作目录 `E:\Code\FactoryOs`。Java 21、Maven Wrapper 3.9.16；真实 MySQL 8.4.11 在本机13306端口，集成测试只清理新建的 `factoryos_teaching_test` 库。

## 实际结果

- `mvnw.cmd -B -Pmysql verify`：51项JUnit单元测试、6项真实MySQL集成测试；失败0、错误0、跳过0。见 [mysql.json](E03/mysql.json) 和 [实际日志](E03/mysql.txt)。
- 旧CLI契约12个独立JVM场景继续通过，见 [cli.json](E03/cli.json)。
- 文件保存后用全新JVM恢复80原料与10成品，重复收货与完工拒绝且原文件不变；物理与业务语义损坏明确拒绝。真实文件写入失败保留原字节，构造失败释放锁。
- 内存、文件与MySQL共享同一Golden/拒绝/查询契约；数据库重开会话恢复，第二写者真实等待后拒绝，关闭会话释放锁。
- 教材阅读审查、出版引用与干净Git导出结果见本阶段 `book.json`、`clean.json` 及课程 `REVIEW.md`；发布记录只在这些检查通过后补入真实标签。

## 范围与限制

成功命令日志是当前持久化模型，尚非ERP关系模型。文件采用原子替换，不承诺机器断电后的目录项耐久性。MySQL仍限制单写者；网络响应丢失可能造成提交结果未知，不能盲目重试。本阶段未承诺多人并发、请求幂等或下游投递。

保留的 `baseline-regression` 与 `store-unit-launch-failure` 记录是真实Windows命令启动失败：Python subprocess应使用 `mvnw.cmd` 或绝对路径，不能使用 `./mvnw.cmd`。首次MySQL运行实际通过，但记录器控制台编码失败；已修正记录器UTF-8及先保存后展示，再完整执行并保存本次 `mysql` 结果。没有改变测试断言。

MySQL初始化、真实JDBC回滚探针、下载来源与哈希见 [SETUP](runtime/SETUP.md)。原始 `reference-style/run.ps1` 的签名限制沿用E02记录；本包的Python+Java风格校验此前通过，它只证明局部样例。
