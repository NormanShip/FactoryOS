# 外部参考与项目自定规则

## 一、参考边界

以下只采用官方文档或规则维护方材料，核对日期为2026-10-04。它们帮助确定工具行为和语法事实，不替 FactoryOS 决定业务模型。访问日期不代表本包要求使用当日最新依赖。

本包没有复制某本商业教材的成套源码，也没有把外部工程整体改名为 FactoryOS。库存样例是为这次交付独立编写的局部示范。

## 二、AGENTS.md 的使用

OpenAI 的 AGENTS.md 指南说明了项目指令的发现与层叠方式。因此本包将稳定短规则放在根 `AGENTS.md`，将长规范放在普通 Markdown 文件，并在启动指令中明确要求读取。不要假设放了一个文件就能保证任何执行者百分之百遵守；还需要任务范围与验证。

官方入口：https://developers.openai.com/codex/guides/agents-md/

本次访问重定向页面：https://learn.chatgpt.com/docs/agent-configuration/agents-md

不修改用户全局 Codex 配置，不启用绕过审批的参数，也不依赖特定模型名。

## 三、Java 排版

Google Java Style Guide 提供UTF-8、源文件组织、命名和注释等参考。本包自行选择 Java 四空格缩进，不宣称完整符合 Google Style；格式化工具以后引入时必须匹配所选风格，不产生每次运行都改回另一套格式的冲突。

维护方原文：https://google.github.io/styleguide/javaguide.html

## 四、整数溢出的精确行为

JDK21 的 `Math.addExact(int, int)` 对超出int范围的结果抛出 `ArithmeticException`。库存样例用它避免将溢出结果写进状态；测试验证异常发生后原余额保持不变。这是局部顺序执行行为，不提供多线程或数据库事务保证。

官方API：https://docs.oracle.com/en/java/javase/21/docs/api/java.base/java/lang/Math.html#addExact(int,int)

## 五、Maven Wrapper

Apache Maven Wrapper 提供项目级 Maven 启动入口。E02 实施时从官方工具生成并验证，不手写伪 `mvnw`，也不把调用系统 Maven 的简单脚本假称为已锁定分发版本的 Wrapper。

官方文档：https://maven.apache.org/tools/wrapper/

Java／JUnit／Spring／数据库驱动等具体版本，由执行时官方兼容性资料和实际构建共同决定，再记录和固定；不存在的版本或未经运行的环境不能写成已验证。
