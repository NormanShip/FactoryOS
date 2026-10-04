# E03 参考答案：区分事实、候选与确认

## 六条成功变更

两条物料创建、采购创建与收货、生产创建与完工，合计6条。库存和单据查询只返回事实，不产生事实。重复收货被 `STATE_CONFLICT` 拒绝，木板仍80，采购仍 `RECEIVED`，日志仍6条；被拒绝命令不会进入 `FactoryApplication.execute` 的追加分支。直接核对 `StoreContractTest.assertGoldenFixture` 与共享fixture断言。

失败fixture还创建了一个库存不足的生产任务，但拒绝其完工，因此成功命令共7条，任务保留 `OPEN`。不能把所有失败场景错误地预测为6条；“创建任务”和“完工任务”是两个不同动作。

## 候选不是已提交事实

`FactoryApplication.execute` 从已经提交的命令恢复一个候选，领域动作在候选中执行，然后才保存；失败没有把这个候选变成持久事实。下一次查询重新读取旧日志，因此仍是木板0与采购 `OPEN`。

`StoreContractTest.actualFileWriteFailureDoesNotChangeApplicationOrCommittedBytes` 同时检查原文件字节、余额与单据状态，再移除测试自己创建的目录并证明收货可以成功。`FileCommandStoreTest.genuineFilesystemWriteFailurePreservesCommittedFile` 进一步核对残留目录没有被错误清除。这是实际文件系统故障，不是把领域对象mock掉。

## 损坏必须有明确出口

损坏文件不是没有文件。把读取失败替换为空列表会让已确认事实消失，违反INV-09，也可能让重复业务动作重新执行。`FileCommandStore.load` 严格检查版本、UTF-8、末行、长度与大小；`FactoryApplication` 还拒绝业务上无效的历史。检查 `semanticCorruptionFailsExplicitlyWithoutRewritingHistory`，它保留非法历史作为诊断证据。

E03通过文件锁或MySQL会话锁限制一个写者，并没有接受两个独立并发业务事务再证明总领料不超过10。那个结论需要E07的真实MySQL、独立连接、协调交错、超时和业务总量断言。会话锁不等于条件更新、事务回滚或请求幂等。

数据库INSERT的响应丢失可能造成未知提交，既不能宣称成功，也不能笼统宣称毫无效果。重开查询是E03的诊断边界，安全重试由后续幂等机制深化。
