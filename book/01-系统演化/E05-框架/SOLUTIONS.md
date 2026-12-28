# E05 参考答案：装配与领域有不同证据

## 构造关系明确

`WebConfiguration.factoryApplication`选择具体store，再创建普通 `FactoryApplication` Bean。应用拥有store，Context的 `destroyMethod=close`只关闭应用一次；store不是另一个会重复关闭同一锁的Bean。Controller通过构造器取得应用，不从Context动态查找协作者。

重复收货仍由 `PurchaseOrder.receive` 的状态规则拒绝；Spring不替代这个规则。原对象JUnit直接创建真实物料、库存与单据即可测试，领域类不需要注解。容器测试则证明Bean装配、协议映射与资源关闭，不是同一类证据。

## 配置拒绝和两个JAR

文件模式缺少非空路径明确启动失败，其他模式夹带 `factoryos.file`也失败；不能悄悄退回内存。正常CLI JAR保留 `FactoryOS` 主类； `factoryos-0.1.0-web.jar`包含Boot启动器和依赖，主线Web入口为 `FactoryWeb`。

启动classpath版本只能证明该运行方式。验证web classifier必须实际 `java -jar`启动该文件，通过真实HTTP查询并结束自己创建的进程；只检查文件存在或Manifest不够。普通CLI契约还要继续运行，不能为了Web包改掉原入口。

## 协议也需要比较

默认绑定可能容忍未知字段或宽松类型；框架媒体类型过滤通常会先产生415，默认405响应也可能不同于E04的三个JSON字段。这里选择有限InputStream与共享 `HttpPayload`，保留原400、严格UTF-8/JSON、错误类别与响应形状，显式处理默认OPTIONS。

Golden只有成功输入。还需要错误媒体类型、重复/未知字段、尾随值、非法字节、超限、未知引用、状态冲突、真实存储503、非POST以及拒绝后状态，才能比较新旧边界。框架Context启动成功不能替代这些行为断言。

## 沿着成功命令找回物料

两种实现第一次执行 `material add WOOD RAW` 都会返回 `OK material WOOD RAW`。差别出现在第二次执行 `stock WOOD` 时。

第一种实现仍然使用原应用，`MemoryCommandStore.load` 能读到登记命令，结果为 `STOCK WOOD 0`。第二种实现换了存储，回放从空列表开始，结果为 `404 NOT_FOUND`。即使把控制器固定成一个实例，第二种故障也会保留。

审查这类改动时，沿着第一次的 `store.append` 和第二次的 `store.load` 各走一遍。内存模式要追到同一份命令列表，文件模式则要追到同一份已写入的文件，并核对写锁何时交接。
