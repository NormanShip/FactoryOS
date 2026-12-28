# E05 练习：框架到底负责什么

## 追踪装配与规则

指出谁创建CommandStore、谁创建普通应用、谁关闭它、Controller如何取得应用。再指出谁拒绝重复收货。解释为什么不需要在库存类上加Spring注解。

## 预测配置与产物

预测 `factoryos.store=file` 没有路径，以及内存模式却带文件路径的启动结果。说明普通CLI JAR与web classifier JAR有什么差别，怎样证明fat JAR能独立启动而不是只在IDE或classpath入口可用。

## 诊断协议变化

如果Controller直接使用默认对象绑定并声明 `consumes=application/json`，原本严格JSON与媒体类型拒绝可能发生什么变化？为什么仅重复跑Golden不能证明E04所有HTTP契约保持？

## 定位消失的物料

同一个服务进程中，登记 `WOOD` 返回成功，紧接着查询却得到 `404 NOT_FOUND`。有人怀疑每次请求都新建了对象。比较两种改动，哪一种能解释这个故障？

1. 每次都新建控制器，构造器接收同一个 `FactoryApplication`。
2. 控制器始终只有一个，但每次处理请求都创建一个带全新 `MemoryCommandStore` 的应用。

只发两次请求就能区分这两种实现。写出命令和预期结果，再解释为什么只统计控制器实例数会误判。

答案在 [SOLUTIONS.md](SOLUTIONS.md)。文件示例只使用自己新建的临时路径，数据库示例只用隔离合成库。
