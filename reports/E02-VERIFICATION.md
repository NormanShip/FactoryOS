# E02 验收记录

日期：2026-10-04（Asia/Shanghai）。前置真实提交：E00 `49a10d8a7392968d23dba662dce22dd7f718b92c`，E01 `520648bb9cde1644e95f38caeee6e08db5a46e6c`。本课以 `era-02` 发布，具体Git解析结果在发布后清单中记录，避免自身SHA循环。

## 真实执行

- `E02/maven-verify.json`：官方生成的Wrapper实际执行 `mvnw.cmd -B verify`，Java21严格编译、23项JUnit（14对象+9CLI）、JAR构建通过；没有失败、错误或跳过。`surefire-summary.json` 从真实XML提取方法名/数量并记录原报告SHA-256。
- `E02/packaged-cli.json`：实际 `java -jar` 入口的12个独立JVM场景全通过，含正常/拒绝/状态保护/整数边界；JAR为 `target/factoryos-0.1.0.jar`。
- `E02/source-migration.json`：9个业务文件逐字等于E01，仅布局移动；4个fixtures逐字等于E00。
- `E02/mutation.json`：默认源码无改动，临时副本坏版能编译且被不足库存场景检出；不声称全量变异覆盖。
- `E02/publication-tests-fixed.json`：26个出版及CLI检查器回归通过，包括JUnit包可见方法识别及“同名调用不是声明”。
- `E02/publication-fixed.json` 与 `unified-verify.json`：历史两课按真实标签取源码，本课按待发布源码校对；统一入口同时验证构建、业务与教材引用。
- `E02/clean.json`：真实暂存Git树导出到全新临时目录，使用Wrapper重新编译、执行23项JUnit、构建，并复验12CLI场景；只使用Git树内工程文件及已说明的JDK/标准Maven依赖缓存。

## 阅读与版本

独立阅读门在 `book/01-系统演化/E02-工程化/REVIEW.md`。Maven布局、依赖、测试发现、CLI退出码、历史源码块和未支持保证均已核对。唯一新增项目依赖JUnit5.14.4为test scope；主程序仍只依赖JDK，没有Spring、数据库或其他生产依赖。

Wrapper3.3.4生成过程与版本检查见 `E02/wrapper-generation.json/txt`：Maven3.9.16、Temurin21.0.12.1，固定发行URL与SHA256。首次作者命令的PowerShell参数引用错误已保留，改为字符串参数后生成成功，没有将失败记PASS。精确构建依赖通过真实Maven Central解析；版本来源见 `toolchain/ENVIRONMENT.md`。

## 已修复与未执行

`publication-before-fix.json` 保留出版校验器漏识别包可见JUnit方法的失败；修复检测逻辑并增加回归，没有改变测试可见性或降低业务断言。原始风格脚本的签名策略阻塞保留在E00报告，显式Java验证同源码已通过。

Linux/macOS Wrapper执行、不同JDK发行版、Java以外运行平台未执行（NOT_RUN）。数据库、持久化、并发、网络和终态ERP能力尚未实现；E03—E12不由本阶段结果推断完成。
