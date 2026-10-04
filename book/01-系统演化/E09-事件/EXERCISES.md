# E09 练习

1. 画出核心commit、receipt独立提交、Outbox确认三个时点。每个窗口哪些事实已经可见？
2. 从请求key命中、新key重复完工、历史回放三条路径说明为什么不会新增旧事件。
3. 为什么收件台账保存完整ProductionCompleted，且重复主键后还要比payload？INSERT IGNORE会隐藏哪些失败？
4. 设批次前两项确认、第三项receipt成功但ack失败。方法会返回什么？下一次如何恢复，哪些效果不会重复？
5. 解释Outbox event_id外键与receipt无Outbox外键的不同责任。三个时间字段能否当作同一个业务完成时点？
6. 审查“真实进程重启通过，所以任何外部通知都是exactly-once”这句话，用当前代码和未执行边界改写它。
