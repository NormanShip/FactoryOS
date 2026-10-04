# E10 练习

1. 分别解释无token、viewer物料建立、operator采购审批、operator已批准任务超量领料的拒绝。哪层负责，哪些请求有可信actor？
2. operator保存一个key后，manager以相同command重试为什么仍403？同actor角色变化后为什么先授权再读旧结果？
3. 完工journal、Outbox和ledger已经写入但audit INSERT失败，应观察哪些事实？已确认403的audit能否被当作业务ledger？
4. 为什么所有governed角色创建都强制controlled？保留legacy OPEN需要放在哪个明确入口？
5. Flyway validate成功却没有current，或者仍有pending时，runtime能否自动migrate？列出迁移账号、运行账号和备份账号的不同责任。
6. 为什么恢复必须包含六张表？如何区分dump成功、canonical逐表一致、恢复后原key重试、远程CI通过这四个证据？
