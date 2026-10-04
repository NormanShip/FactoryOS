# 风格参照：让一次库存领取自己讲清楚

## 一、当前世界与问题

这是独立的局部风格样例，不是某个已经完成的 FactoryOS 时代。系统只记住一种物料的整件库存。入库100件、领取20件后，库存为80；随后请求81件，必须拒绝，而且原来的80件不能改变。

业务图只有“物料—库存—入库/领取”。实现图只有“演示入口—库存对象—明确的异常”。这里没有采购单、仓库维度、事务或网络，不能据此宣称整个工厂业务正确。

## 二、短代码也可能不精确

下面是仅供分析的反例，不是项目运行源码：

```java
availablePieces -= requestedPieces;
if (availablePieces < 0) {
    throw new IllegalStateException("insufficient stock");
}
```

它看起来很简洁，却先改变了状态。库存80领取81时，异常抛出后对象中会留下-1。若没有另外检查负数，请求-1还会反向增加库存。错误不是“代码行数不够”，而是行为契约被破坏。

## 三、让规则归属到状态拥有者

`Inventory` 拥有数量，只公开查询和具有业务含义的动作。没有 `setQuantity` 让外部随意改账，也没有一个 `InventoryServiceImpl` 仅仅转发这些方法。

<!-- code: ../reference-style/src/factoryos/example/Inventory.java#inventory-issue -->
```java
/** 领取库存；数量非法或库存不足时，原库存保持不变。 */
public void issue(int requestedPieces) {
    requirePositive(requestedPieces, "requestedPieces");
    if (requestedPieces > availablePieces) {
        throw new InsufficientStockException(
                materialCode, availablePieces, requestedPieces);
    }
    availablePieces -= requestedPieces;
}
```
<!-- /code -->

按顺序读即可复述：先拒绝无意义的数量，再拒绝超过现有库存的请求，最后改变状态。这一段没有把核心判断藏到回调、泛型处理器或几层包装中。

异常携带物料编码、现有数量和申请数量。调用者不必解析异常字符串才能了解失败事实。字符串仍供人阅读；是否映射为HTTP状态码是未来入口的责任。

## 四、精确也包括溢出与保证范围

<!-- code: ../reference-style/src/factoryos/example/Inventory.java#inventory-receive -->
```java
/** 增加库存；数量非法或整数溢出时，原库存保持不变。 */
public void receive(int receivedPieces) {
    requirePositive(receivedPieces, "receivedPieces");
    int afterReceipt = Math.addExact(availablePieces, receivedPieces);
    availablePieces = afterReceipt;
}
```
<!-- /code -->

`Math.addExact` 在整数溢出时抛出 `ArithmeticException`，本例先得到新值，再写入字段，因此该拒绝路径不会改变原数量。API依据见 [官方参考](08-REFERENCES.md)。

这里的“失败后不变”只涵盖声明的单线程单对象操作及其预期异常。一次入库可能在完整系统中改变采购单、库存和审计记录；本例不能自动使多个对象或SQL变化一起提交。教学上的准确包括说清没有保证什么。

## 五、测试把保证变成可以核对的事实

<!-- code: ../reference-style/test/factoryos/example/InventoryTest.java#rejected-issue-test -->
```java
private static void rejectedIssuePreservesState() {
    Inventory inventory = new Inventory("WOOD-BOARD", 80);

    InsufficientStockException exception = expectThrows(
            InsufficientStockException.class, () -> inventory.issue(81));

    equal("WOOD-BOARD", exception.materialCode());
    equal(80, exception.availablePieces());
    equal(81, exception.requestedPieces());
    equal(80, inventory.availablePieces());
}
```
<!-- /code -->

这不是只验证“抛了异常”，而是同时验证失败原因和失败后的业务状态。其余测试覆盖零数量、负数量、库存归零、整数上界、对象隔离，以及525组小范围组合。

测试入口没有第三方库，是为了让这个风格参照只靠JDK运行；正式 FactoryOS 在工程时代使用JUnit，不继续扩充这个小断言器。

## 六、沿入口运行与调试

从 [InventoryDemo.main](../reference-style/src/factoryos/example/InventoryDemo.java) 进入，依次在 `receive` 的赋值、`issue` 的判断以及测试最终断言处设置断点。

在包根目录执行：

```text
python tools/verify_pack.py --run-java
```

或者使用 [样例说明](../reference-style/README.md) 中不需要Python的脚本。期望输出有独立文件 [expected-output.txt](../reference-style/expected-output.txt)，不依靠人工目测认定成功。

```text
material=WOOD-BOARD
after receipt=100
after issue=80
rejected: available=80, requested=81
after rejected issue=80
```

## 七、练习、代价与下一步

先做 [练习](../reference-style/EXERCISES.md)，再看 [参考分析](../reference-style/SOLUTIONS.md)。本例新增的复杂度只有一个状态对象、一个业务异常及验证代码；承担的限制包括整件计量、单线程和不持久化。

下一步可能需要采购单身份来防止重复入库，或者需要将库存保存到进程之外。要由对应的真实需求触发，不把这些功能预先塞进一个本来只讲清局部规则的样例。

本例没有前版Git提交，不会提供虚构diff。故障反例和临时变异实验只是明确标注的教学对照；正式时代的Change Design应引用真实代码版本。
