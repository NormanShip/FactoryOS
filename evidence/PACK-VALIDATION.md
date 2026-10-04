# 执行包验证记录

## 一、验证对象与环境

本记录针对本次交付的 Codex 指令包、出版检查器和 `reference-style/`。**没有执行完整 FactoryOS 的 E00—E12 实现，也没有对你的本地仓库做构建。** `progress.json` 保持全部主线阶段 `not_started`。

实际执行环境为 Linux，OpenJDK与javac均为21.0.11。具体版本输出见 [环境记录](JAVA-ENVIRONMENT.txt)。没有借用模拟输出，下面结果均来自本次实际运行。

## 二、已经执行的检查

| 检查 | 实际结果 | 证据 |
|---|---|---|
| 执行包结构、UTF-8、Markdown标题与相对链接 | 21个Markdown文件检查通过 | [完整输出](PACK-CHECK.txt) |
| 正文与实际Java区域逐字对照（忽略区域共同缩进） | 3个源码块一致 | [完整输出](PACK-CHECK.txt) |
| 课程与进度清单 | E00—E12共13阶段，顺序及依赖通过 | [完整输出](PACK-CHECK.txt) |
| JDK编译 | `--release 21 -encoding UTF-8 -Xlint:all -Werror` 通过 | [运行记录](PACK-CHECK.txt) |
| 库存对象业务测试 | 17个命名测试通过，含525组小状态空间组合 | [运行记录](PACK-CHECK.txt) |
| 演示输出 | 与独立期望文件一致 | [运行记录](PACK-CHECK.txt) |
| Bash入口 | 独立编译、运行测试和样例成功 | [Bash记录](BASH-CHECK.txt) |
| 出版检查器自身测试 | 7个测试通过，包括拒绝错误源码块和失效链接 | [检查器测试](VALIDATOR-TESTS.txt) |
| 临时副本变异实验 | 编译成功，变异测试退出1，正确检出失败后状态损坏 | [变异记录](MUTATION-CHECK.txt) |

结构检查是必要门槛，不是对“优美”的自动评分；它不会判断抽象是否值得，也不会证明所有业务行为正确。

## 三、变异实验究竟证明了什么

实验只在专用临时目录复制源码，把领取操作改成先减库存、再检查是否超额。抛出的异常仍携带原数量，因此检查异常类型和业务字段本身不足以识别这次错误。

`rejectedIssuePreservesState` 的最终状态断言报告 `Expected 80 but was -1`。这证明现有测试确实能够检出这一个状态损坏缺陷，不证明不存在其他缺陷。

实验程序核对了变异代码可编译、测试非零退出以及特定断言失败。原始源码没有改动，临时副本自动清理；默认测试仍然通过。

## 四、未执行与不在范围内

Windows PowerShell入口：`NOT_RUN`。已经提供脚本，检查原生命令退出码并在finally中只清理自己创建的临时目录，但本次没有Windows/PowerShell运行环境，不能把文本审阅说成执行通过。

Maven/JUnit、MySQL、Servlet/Spring、Redis、MQ、完整生产流程、数据库事务与并发、权限部署和分布式：均不在此风格样例的实现或验证范围内。主线由Codex按课程阶段继续完成。

原始FactoryOS文档只取得检索文本，原始文件字节导出未成功。本包提供来源提炼和编排决定，不提供伪原文副本。

## 五、复验命令

在包根目录执行：

```text
python tools/verify_pack.py --run-java
python -m unittest discover -s tools -p "test_*.py" -v
python tools/check_reference_mutation.py
```

具有Bash与JDK的环境还可以执行：

```bash
bash reference-style/run.sh
```

Windows入口如下，须在目标电脑上验证：

```powershell
powershell -NoProfile -File .\reference-style\run.ps1
```

不要因执行策略阻拦自动降低全局安全策略，不要把本记录复制成后续阶段的验收证据。后续代码一旦变化，应重新运行并记录对应代码引用。
