# E06 参考答案：规则、兼容与证明边界

1. issue后80/0、ISSUED；FAIL后80/0、QUALITY_FAILED；rework后80/0、ISSUED；PASS后80/0、QUALITY_PASSED；complete后80/10、COMPLETED。`ProductionTask.rework`只改变状态，`issue`仅允许APPROVED，所以返工不能再次扣20。`repeatedReworkDoesNotTakeMaterialTwice`循环三次核对原料仍80，再完工。
2. approve仅DRAFT；receive为兼容OPEN或受控APPROVED；cancel仅DRAFT/APPROVED。三个采购矩阵测试逐项枚举状态，`rejectPurchase`同时比较目标原料、非目标库存和采购状态。如果先增加库存再抛异常，仅异常断言仍会绿，事实比较会检出错误。
3. 审批时100/MAX、APPROVED；领料后80/MAX、ISSUED；PASS后80/MAX、QUALITY_PASSED；complete因QUANTITY_OVERFLOW拒绝，仍80/MAX、QUALITY_PASSED。`overflowingCompletionPreservesPassedQualityAndPriorMaterialIssue`核对这些事实。领料是以前成功的独立动作，自动退料没有对应业务命令与规则，本阶段不支持；拒绝只保证本次完工没有局部变化。
4. 旧日志存在create→receive或create→complete，没有新增approve、issue、quality。`FactoryOS.controlledCreation`保留无尾词OPEN，显式controlled建DRAFT；对象的旧构造器与新static controlled对应这个选择。旧OPEN采购和生产仍保证数量与重复动作，不能由“最后成功”反推出曾审批或质检。兼容无需伪造历史动作。
5. 旧Golden先得80/10。TC-5在DRAFT时不能complete、issue、quality或rework；approve后仍不能complete；issue扣10成为70/10，重复issue、未通过完工和领料后cancel拒绝。FAIL后complete拒绝，rework成功后重复rework拒绝；PASS后complete增加5成为70/15，重复complete拒绝。每次拒绝保持当时事实，批处理中此前成功动作仍成立。`rejectedWorkflowFixtureContinuesAndPreservesFacts`与共享存储fixture保留这个区别。
6. 对象矩阵证明单线程具体规则；独立CLI文件进程证明保存与另一进程恢复；MySQL新会话证明真实JDBC日志契约；实际HTTP对照证明入口执行相同规则和拒绝协议。它们都没有独立并发事务，不能证明INV-10。E07需要真实MySQL、独立连接与事务、latch/barrier协调、全部等待有限超时，核对恰好一笔领料成功、余额2或3与成功领料总量不超过10；合法余额本身不足以排除丢更新。
