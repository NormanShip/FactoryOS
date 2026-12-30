# FactoryOS 工厂工作台

[从五次需求变化读前端架构](../book/03-前端演化/README.md) · [在线回放](https://normanship.github.io/FactoryOS/workshop/) · [第一版命令工作单](https://normanship.github.io/FactoryOS/workshop/worksheet.html)

## 在本地操作工厂

在仓库根目录使用 JDK 21、Node.js 22 和 npm。首次构建需要下载依赖。

```bash
npm ci
npm start
```

打开 http://127.0.0.1:8080/ 。同一台 Spring Boot 服务器提供构建好的页面和接口。`npm start` 会构建前端和 Web JAR，并显式启动一个内存工厂。示例来自 [workshop.txt](../src/main/resources/workshop.txt)，每行都要经过真实业务校验。停止 Java 进程后，工厂数据随之清空。

点击右上角工厂名称，可进入命令工作单与单步命令页。选择生产任务 T-104，依次提交预留、领料、质检通过、完工。东仓的木板应从 80 块变为 56 块，木凳从 0 件变为 12 件。

## 分开开发或接入已有数据

使用两个终端，均从仓库根目录执行。第一个启动空白工厂。

```bash
./mvnw -DskipTests package
java -jar target/factoryos-0.1.0-web.jar
```

第二个启动 Vite。打开其打印的本机地址。开发服务器只将三个接口代理到 127.0.0.1 的 8080 端口。

```bash
npm run ui:dev
```

若要保存数据，可以先运行 `npm run ui:build`，再用以下命令替代上面的 Java 启动命令。Windows 可用 `mvnw.cmd` 构建。页面文件位于 `target/ui`，需要与 Web JAR 一起保留。

```bash
java -jar target/factoryos-0.1.0-web.jar --factoryos.store=file --factoryos.file=target/local-factory.txt --spring.web.resources.static-locations=file:./target/ui/
```

`target` 适合临时实验。Maven clean 会删除其中的文件，需要长期保存时请另选日志路径。已有 MySQL 工厂沿用[后端运维指南](../book/02-架构思考与附录/04-治理与隔离实验运维.md)的账户、迁移和启动选项，追加同一条静态资源参数。样例开关仅允许内存模式。真实工厂中的提交会修改数据。

## 模块和协议

| 模块 | 边界 |
|---|---|
| [App.vue](src/App.vue) 和 [useWorkshop.js](src/useWorkshop.js) | 组织五个页面。管理当前快照、当前身份和一次提交的生命周期 |
| [Inventory.vue](src/Inventory.vue) 和 [stock.js](src/stock.js) | 展示、筛选、排序和汇总各仓已有的余额 |
| [Documents.vue](src/Documents.vue)、[Operation.vue](src/Operation.vue)、[operations.js](src/operations.js) | 根据单据状态显示候选动作，生成一条可预览的命令 |
| [http.js](src/http.js) 和 [session.js](src/session.js) | 同源 HTTP、身份头、请求键、拒绝与不确定结果 |
| [History.vue](src/History.vue) 和 [history.js](src/history.js) | 区分页面记录与数据库变更，保留字符串游标 |

- `GET /workbench` 返回存储模式、服务端角色、是否为教学样例和一次重放得到的仓库、物料、余额、采购、生产、调拨快照。未使用的合法仓库与物料组合初始余额为零。页面不会从命令回复推算新余额。
- `POST /commands` 的 JSON 只含 `command`。可靠和治理模式会附加 `Idempotency-Key`。确认成功后刷新快照。业务拒绝允许修改后重新提交。连接中断时，只有支持持久幂等的模式才允许在当前弹窗中使用原键重试。关闭弹窗或刷新页面后，请先核对单据。
- `GET /history?kind=MATERIAL_ADD&after=0&limit=20` 适用于三种 MySQL 模式。内存和文件模式只显示当前页面的最近 100 条提交与响应。工作台读取和历史查询均不追加业务命令。
- 治理模式需要输入服务器预置的 Bearer 令牌。浏览器仅在页面内存中使用，刷新后需重新输入。浏览器按钮只是提示，权限、数量、仓库与状态由 Java 决定。

## 验证

```bash
./mvnw verify
npm run ui:test
npm run ui:build
npm run ui:browser
npm run docs:build
python tools/verify_site.py
```

浏览器测试用已安装的 Chrome 或 Chromium。未自动找到时设置 `CHROME_BIN`。测试启动独立内存服务器，最后关闭它。主要流程走真实请求。角色切换、断线和超大序号在单独的浏览器场景中模拟。Docker 可用时执行 `python tools/verify_stock_mysql.py --workshop`，在临时 MySQL 中验证真实身份、命令、审计与工作台读取。

GitHub Pages 使用 `tour` 构建，只读取 [Java 验证的快照](../fixtures/workshop-tour.json)。如需变更回放，先修改样例或 [WorkshopSnapshotTest](../src/test/java/factoryos/application/WorkshopSnapshotTest.java)，审阅生成的 `target/workshop-tour.json` 后更新夹具，再重跑测试。
