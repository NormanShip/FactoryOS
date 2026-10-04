# E02 独立阅读审查

日期：2026-10-04。审查范围：实际POM、移动后的9个业务Java文件、JUnit对象规则、CLI契约测试、实际Wrapper配置与本课教材。阅读门通过；已读取真实Wrapper构建、JAR场景与隔离变异日志。干净Git导出与发布另由阶段记录核对。

## 不靠长文复述工程入口

Java21与UTF-8编译约定在POM；JUnit是test scope，业务类没有框架依赖。JUnit扫描14个命名对象测试，`assertThrows` 捕获预期业务拒绝后仍检查明确类别，相关库存与状态断言没有减少。JAR清单指定原来的 `FactoryOS`，其命令仍进入原普通对象动作。

对象职责同E01：Factory拥有目录、Inventory拥有余额、单据拥有状态与协作，CLI只解析并格式化。工程化没有替换规则所有者，持久化仍只到当前进程内存。

## 人工审阅表

| 维度 | 结论 | 实际证据 |
|---|---|---|
| 主流程 | 通过 | POM编译/测试/打包约定可定位；业务 `main` → 命令 → 单据 → 库存仍直接可读 |
| 命名 | 通过 | 原业务标识符保持；JUnit名称仍表达14个具体规则 |
| 规则归属 | 通过 | 编译约定归POM，断言归测试，数量与状态归原对象 |
| 抽象成本 | 通过 | 只有当前需要的Maven/JUnit与Wrapper，无新增生产框架或对象转发层 |
| 注释质量 | 通过 | POM说明测试依赖范围；对象的单线程保证说明保持 |
| 测试价值 | 通过 | 原14规则迁移，保留拒绝类别、双方余额、单据状态与共享余额断言；9个新增CLI测试含真实JVM、512边界和I/O失败传播；实际Maven23项全通过且无skip |
| 教材对应 | 通过 | 七个H2与两张地图、真实JUnit区域、固定Wrapper配置、准确CliContractTest符号与分离练习答案 |
| 演化真实性 | 通过（内容比较） | 实际从 `era-01` Git对象逐字比对9个业务文件和4个fixture；E02标签与干净构建待发布 |

## 已执行的内容比较

直接读取 `git show era-01:src/factoryos/<文件>` 的Git字节，与 `src/main/java/factoryos/<文件>` 比较；四个fixtures同样读取真实Git对象。检查退出0，实际输出：

```text
PASS 9 business Java files byte-identical to era-01 after move; 4 fixtures unchanged; 14 original named rules found in JUnit
```

这证明业务文件仅移动、固定样例保持，并确认14个JUnit方法来自原有命名规则；逐项阅读同时核对了关联状态断言。它不替代编译和执行，也不证明尚未运行的JAR或Wrapper。

已读取真实 `.mvn/wrapper/maven-wrapper.properties`：wrapperVersion=3.3.4，distributionType=only-script，Maven3.9.16精确URL与SHA-256配置齐全。`CliContractTest` 的fixture实际启动独立JVM；流级测试补充命令长度、整数格式、空行注释和真实Reader IOException向外传播，避免把系统失败吞成业务拒绝。测试进程等待有10秒上限。

本课5份Markdown与真实JUnit块检查实际退出0，输出 `PASS 5 E02 documents; 1 source block`。

## 已核对的真实执行

`reports/E02/maven-verify.json` 记录Wrapper verify退出0，日志中JUnit23项、Failures0、Errors0、Skipped0并打出JAR；`packaged-cli.json`／`packaged-cli.txt` 记录真实JAR的12个CLI场景通过。`mutation.txt` 记录隔离移除超量保护后，测试因木板-1、成品91及任务错误完成而失败，且主线源码哈希保持；这个单次变异不能当作全量变异覆盖。

`wrapper-generation.txt` 保留首次PowerShell未引用参数导致的失败与修正后成功，实际调用版本为Maven3.9.16；没有把未成功的首次尝试覆盖为PASS。Windows构建证据不代替类UnixWrapper执行，本轮类Unix入口未执行。

## 最终发布检查

统一验证入口现已接入 `verify_book.py`，待发布阶段通过 `-PendingStage E02` 显式核对工作区，默认发布入口读真实标签。从干净Git树导出重跑并记录结果；真实 `era-02` 创建后再更新lesson状态，不移动前两课标签。

最终三课自动核对曾实际发现出版校验器只识别显式public/protected/private方法，因而误报JUnit合法包可见方法不存在。现已修正校验器，补包可见声明与同名调用拒绝回归，没有改测试可见性或删教材符号。`reports/E02/publication-tests-fixed.json` 实际26项通过，`publication-fixed.json` 实际三课源码块与引用通过，失败记录保留。

发布执行者补记：`reports/E02/clean.json` 已从真实Git树导出完成23项JUnit、JAR构建及12CLI场景，退出0；`unified-verify.json` 已完成构建、CLI与教材统一入口复验。发布标签创建后再由清单记录真实Git SHA，不回填虚构自引用SHA。
