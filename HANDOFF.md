# FactoryOS 初始交接

## 本次实际交付

完成Codex任务书、工作协议、来源与路线决定、代码品味、教材交付和验收规则、阶段清单及模板。提供一个可运行的Java 21库存风格样例，不依赖第三方库。

样例编译、17个命名测试、Golden Path对照、7个出版检查器测试和一次临时副本变异检查均已执行；细节见 [验证记录](evidence/PACK-VALIDATION.md)。Windows PowerShell入口未执行。

## 尚未开始

未创建完整FactoryOS主线工程，E00—E12均为not_started。没有用户本地仓库状态、真实Git提交或标签；没有将原文导出为文件。不得由样例测试结果推断主线已经完成。

## 下一步

阅读 [START_HERE.md](START_HERE.md)，在用户指定工作区识别已有代码。新项目先实现E00的采购—入库—生产完整链，再持续演化为E01和E02；已有项目先保持现有行为，选代表用例按教材标准整理。不要把风格参照扩成正式主线的替代品。

## 复验入口

```text
python tools/verify_pack.py --run-java
python -m unittest discover -s tools -p "test_*.py" -v
python tools/check_reference_mutation.py
```

每次实际完成后更新progress.json和本文件，记录代码引用、执行命令、证据路径以及真实的阻塞。
