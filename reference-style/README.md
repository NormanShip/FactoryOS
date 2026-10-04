# Java 21 库存风格参照

## 这个小例子教什么

它示范业务命名、状态封装、前置验证、失败状态检查，以及可手算的运行样例。它不是完整的采购、生产或仓储系统，也不代表任何一个 FactoryOS 时代已经实现。

`Inventory` 只代表一种物料的可用数量，单位固定为“件”。同一物料不同仓库、批次、预留、取消领料及物料清单都不在本例范围内。整件的 `int` 不是所有真实库存业务都应该采用的度量模型。

## 阅读路线

先读 [库存对象](src/factoryos/example/Inventory.java)，看状态由谁拥有以及操作前检查。再读 [失败测试](test/factoryos/example/InventoryTest.java)，最后运行 [演示程序](src/factoryos/example/InventoryDemo.java)，对照 [期望输出](expected-output.txt)。完整讲解在 [样例导读](../docs/07-REFERENCE-STYLE-REVIEW.md)。

17个命名测试中，最后一个还穷举了525组小范围初始库存与请求数量。它们检验的是本例声明的规则，不等于穷尽所有 Java 状态或完成并发证明。

## 运行

需要 JDK 21 或更高版本；无网络和第三方依赖。主类全限定名固定，没有 IDE 插件要求。

```powershell
powershell -NoProfile -File .\reference-style\run.ps1
```

```bash
bash reference-style/run.sh
```

在包根目录，有 Python 3.10+ 时也可以：

```text
python tools/verify_pack.py --run-java
```

运行器将编译产物写到专用临时目录，测试后自动清理。PowerShell 脚本需在你的 Windows 环境执行验证，本次环境的结果见 [记录](../evidence/PACK-VALIDATION.md)。

不运行脚本时，可在审阅并选定一个新的输出目录后使用下面的命令。`STYLE_OUT` 是需自行替换的目录占位符，不是现成路径。

```text
javac --release 21 -encoding UTF-8 -Xlint:all -Werror -d STYLE_OUT reference-style/src/factoryos/example/Inventory.java reference-style/src/factoryos/example/InsufficientStockException.java reference-style/src/factoryos/example/InventoryDemo.java reference-style/test/factoryos/example/InventoryTest.java
java -cp STYLE_OUT factoryos.example.InventoryTest
java -cp STYLE_OUT factoryos.example.InventoryDemo
```

## 故意没有增加什么

本例没有 Service、Repository、泛型CRUD、框架注入或数据库。理由不是这些东西不好，而是当前责任只有一个小对象及其数量规则。正式 FactoryOS 需要采购单状态、用例协调、存储和事务时再引入对应责任。

无依赖测试入口仅用于方便首次校准品味，不能扩成自制JUnit。正式项目在 E02 使用 JUnit 和 Maven；更早阶段的编译、固定样例和轻量断言不是禁止验证的理由。

## 正确性边界

同一个对象在单线程中完成一次方法调用，可以在所有预期拒绝路径上保持原数量。本例没有保护两个线程的竞争；没有将两个对象变化作为一笔事务；没有保证进程崩溃后仍有库存。

`receive(5)` 调用两次意味着两次增加，并不违反这个对象的契约。采购单只能入库一次是上层业务规则，需由采购单状态、用例和相应持久化约束共同表达，不能误认为本例提供了业务幂等。

## 练习

题目在 [EXERCISES.md](EXERCISES.md)，分析在 [SOLUTIONS.md](SOLUTIONS.md)。先预测状态，再看答案。不要为了完成练习扩大成一个新框架。
