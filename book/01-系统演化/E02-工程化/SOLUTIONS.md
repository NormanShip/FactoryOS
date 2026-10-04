# E02 参考答案：一次成功命令的保证有限

## 检查范围

Maven `test` 阶段会执行其之前的编译与测试生命周期，但不会替代后续打包/verify，也不会自动运行未接入Maven的Python黑盒检查或历史教材校验。单次成功仅说明该命令实际执行的检查通过。

本课统一入口是 `pwsh -NoProfile -File test.ps1`；它依次执行Wrapper verify、12个独立CLI场景与教材检查。可独立执行 `./mvnw.cmd -B verify` 看Java/JUnit/打包结果，再运行可执行JAR的固定输入。没有执行的步骤不能从前一步的成功推断为PASS。

## 局部测试

业务 `Inventory.issue` 本就允许申请量等于余额，不需要改实现。测试构造20件库存、发20、断言0即可；没有理由为测试添加setter或框架。

现有整数边界测试已经检查发出 `Integer.MAX_VALUE` 后余额0，能覆盖同一分支。新增20的具体样例只有在它帮助读者看懂“等于余额允许，大于余额拒绝”时才有教学价值；否则保留已有测试即可。增加测试数量不是正确性目标。

发布后用 `git diff --find-renames era-01 era-02 -- src` 对照变更，并核对源文件内容哈希。业务文件应只移动；JUnit迁移在测试目录中可见，不能混成业务规则升级。

## 历史引用

E00的代码仍在 `era-00` 里；路径正确属于那个版本。把课文改成HEAD路径，会使“单类内存Map”章节读到E01之后的对象实现，掩盖真实演化。

```powershell
git show era-00:src/factoryos/FactoryOS.java
git show era-01:src/factoryos/ProductionTask.java
git show era-02:src/main/java/factoryos/ProductionTask.java
```

这些命令只读已有Git对象，不移动标签，不切当前工作区。需要运行历史版本时导出到新临时目录；教材检查必须按每课绑定的引用读取路径与区域，不能总从当前HEAD取。
