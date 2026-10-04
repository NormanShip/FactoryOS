# E11 练习

1. 从真实baseline-jdeps逐条找出FactoryOS、FactoryApplication、FactoryReplay循环。它为什么是依赖问题，而不是库存错误证据？
2. 比较“把CommandStore放在SQL包”与“由应用port表达其当下需要”。能否为每个领域类添加接口解决相同问题？
3. 为什么只保留FactoryOS兼容入口？列出已发布脚本、manifest和直接调用契约，解释其他类不生成转发包装的代价选择。
4. 把四张核心确认表分给四个自行开连接的Repository，会如何改变真实失败回滚？分别定位核心、consumer、dispatcher、migration与snapshot的SQL owner。
5. 为什么V3和CommandKind不能随统一包命名移动？用真实CRC/checksum解释“源码看起来等价”仍不足以保持历史迁移。
6. 自动架构检查如何验证自己确实会拒绝禁止边、循环和越界SQL？它未覆盖动态加载/拼接时，如何准确描述结论？
