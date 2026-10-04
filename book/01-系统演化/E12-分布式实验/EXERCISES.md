# E12 练习

1. 区分“核心在收件停机时仍可提交”与“收件进程可以独立退出和重启”。哪一项已在E09实现，哪一项需要本课的新进程证据？
2. 画出核心完工/Outbox、receipt和ACK的三个确认时点。若COMMITTED后响应丢失，为什么不能回滚原完工，也不能直接确认Outbox？
3. 为什么必须核对eventId和完整payload？同ID同事实、同ID异事实分别应该产生什么可查询结果？
4. 只有connect timeout和headers timeout时，持续传输的响应body还可能发生什么？有限body大小与整次请求deadline分别解决什么问题？
5. 服务端有限线程/队列与请求字节上限能否证明慢请求读取有时间上限？本课如何准确声明JDK HttpServer的限制？
6. 选择实际故障信号解释协调方式：为什么收到RECEIVED或COMMITTED之后再触发故障，比固定sleep更能证明失败窗口？重启后应同时核对哪些事实？
7. CompletionSink为什么到本课才出现？网络接收者共享MySQL/schema、单producer事件身份又给“分布式”结论留下哪些边界？
