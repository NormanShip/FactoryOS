# E04：从HTTP客户端进入同一个工厂

两个请求都没能完成生产。一个传来了损坏的 JSON，另一个引用了不存在的生产单。客户端怎么知道该改哪里？

[版本 era-04](https://github.com/NormanShip/FactoryOS/tree/era-04) · [CommandServlet.java](https://github.com/NormanShip/FactoryOS/blob/era-04/src/main/java/factoryos/http/CommandServlet.java#L34-L46) · [HTTP 测试](https://github.com/NormanShip/FactoryOS/blob/era-04/src/test/java/factoryos/http/ServletContractTest.java) · [对比 E03 → E04](https://github.com/NormanShip/FactoryOS/compare/era-03...era-04)

## 当前世界与新需求

E03保存工厂事实，但交互入口仍是标准输入。本课让一个HTTP客户端用JSON送来命令，继续获得同样的业务结果。采购100块木板、生产10件货架后，仍是木板80、货架10；网络协议不能改变数量和状态规则。

| 客户端动作 | 工厂动作 | 结果 |
|---|---|---|
| POST登记原料和成品 | 原物料目录建立库存 | 两份余额0 |
| POST采购创建与收货 | 原采购单与库存协作 | 木板100、采购 `RECEIVED` |
| POST生产创建与完工 | 原生产任务检查和变化 | 木板80、货架10、任务 `COMPLETED` |
| POST重复动作或非法输入 | 原规则或HTTP边界拒绝 | 明确错误，随后查询核对状态 |

只有传输方式新增。命令字符串仍由原 `FactoryOS` 解释；`FactoryApplication` 仍协调候选与保存。默认 `ServletServer.main` 使用内存存储，停止进程即丢失该演示工厂；构造器接受已有应用供测试选择其他存储，不把默认入口误写成数据库服务。

## 旧方案的具体问题

客户端不能直接通过标准输入远程请求正在运行的工厂进程。把业务复制到网络入口又会让HTTP与CLI两处决定“能否收货、能否完工”，后续修改会发生分歧。

因此只把HTTP字节转换为一个已存在的用例输入，并把结果或拒绝转换回JSON。Servlet、Tomcat和JSON库都位于边界。新增网络资源、消息格式和错误映射是这课的成本；它们没有自动提供请求重试安全或数据库并发正确性。

## 本次最小设计

| 实际位置 | 责任 | 本课不替它做什么 |
|---|---|---|
| `ServletServer` | 手工装配Tomcat、回环绑定、临时目录和服务生命周期 | 不保存领域规则 |
| `CommandServlet` | POST入口、有限读取、响应状态与JSON输出 | 不决定库存和单据状态 |
| `HttpPayload.command` | 媒体类型、严格UTF-8、JSON结构与长度校验 | 不复制命令语法和数量规则 |
| `HttpPayload.execute` | 已知拒绝到HTTP结果的映射 | 不把未知故障伪装成成功 |
| `FactoryApplication.execute` | 同一存储与业务协调入口 | 不知道Servlet或HTTP状态码 |
| 原单据与库存对象 | 数量、状态、失败保护 | 不知道Tomcat或Jackson |

直接依赖固定Tomcat 10.1.48和Jackson 2.19.1。请求体最多2048字节，JSON必须只有一个 `command` 字符串，命令最多512字符且为非空单行。重复字段、尾随JSON值、未知字段、数值代替字符串、非法UTF-8或超限都在执行业务之前拒绝。JSON的 `{ "command": 100 }` 不会被宽松转换为命令文本。

200表示动作或查询成功；400表示媒体类型、JSON、命令输入及物料类别错误；404表示业务引用不存在；409表示重复ID、状态冲突、库存不足或表示范围冲突；503表示存储无法确认。非POST返回405并声明 `Allow: POST`。存储错误响应使用稳定可用性说明，不暴露连接信息和本机路径。响应带 `Cache-Control: no-store`，不会把缓存输出变成工厂事实。

## 沿代码走一遍

1. 从 `src/main/java/factoryos/http/ServletServer.java#main` 进入，看到普通 `FactoryApplication` 和 `MemoryCommandStore` 的手工装配，再读构造器如何把 `/commands` 映射到实际Servlet。
2. 看 `CommandServlet.service` 拒绝非POST，再进入 `doPost`。这里只读取至最大值加1字节，用来判断超限；请求通过后才调用已有应用。
3. 看 `HttpPayload.command` 的UTF-8 decoder、严格重复字段及尾随值检测，最后确认唯一字符串字段、长度与单行限制。
4. 看 `HttpPayload.execute` 与 `refusal` 的结果映射，再沿 `FactoryApplication.execute` 到采购或生产对象。协议错误不需要领域对象知道HTTP；领域拒绝也不需要Servlet重新实现规则。
5. 看 `tools/verify_http.py`：它把原 `fixtures/golden-input.txt` 的每条业务命令包装为真实HTTP请求，逐条核对原输出，再验证重复动作409与最终80/10。测试服务器必须是新启动的空合成工厂。
6. 看 `ServletContractTest.goldenFixtureUsesExactlyTheCliResultsOverRealHttp`、`rejectsMalformedSchemasBeforeChangingTheFactory` 与 `realFilesystemAppendFailureBecomes503WithoutSuccessOrPartialState`。每个协议测试都实际启动Tomcat并用JDK HTTP客户端请求；503实验使用真实文件系统故障，并检查文件字节、库存与采购状态。

实际Servlet主流程很短，因为它没有接管业务：

<!-- code: ../../../src/main/java/factoryos/http/CommandServlet.java#servlet-command -->
```java
@Override
protected void doPost(HttpServletRequest request, HttpServletResponse response)
        throws IOException {
    HttpPayload.Outcome outcome;
    try {
        byte[] body = request.getInputStream().readNBytes(HttpPayload.MAX_BODY_BYTES + 1);
        String command = HttpPayload.command(body, request.getContentType());
        outcome = HttpPayload.execute(application, command);
    } catch (FactoryException invalidRequest) {
        outcome = HttpPayload.refusal(invalidRequest);
    }
    write(response, outcome);
}
```
<!-- /code -->

## 运行与失败实验

先在根目录回归构建，再用一个终端运行回环服务。8080被占用时选择另一个明确端口，不停止无关进程：

```powershell
. ./tools/java-env.ps1 | Out-Null
./mvnw.cmd -B verify
pwsh -NoProfile -File serve.ps1 -Port 8080
```

在第二个终端、同一仓库目录运行真实HTTP Golden Path：

```powershell
python tools/verify_http.py --base-url http://127.0.0.1:8080
```

检查器预期逐条200、重复收货与完工409、最终库存80/10，全部断言通过后退出0。它使用10秒客户端超时，不能对已经初始化过的服务器再假称“新工厂”重复运行；重新启动默认内存服务器才能重新初始化。Ctrl+C结束演示，下一次运行没有恢复这些内存事实。

自动进程验证入口会自行启动一个全新JVM，等待回环端口就绪，运行同样的HTTP检查，并只终止这个由工具创建的进程：

```powershell
./mvnw.cmd -q compile dependency:build-classpath '-Dmdep.outputFile=target/classpath.txt'
python tools/verify_server_process.py
```

准备等待有30秒上限，HTTP子检查有60秒上限；工具中的短轮询只等待启动，不能作为并发交错或性能数据。

在完成Golden Path的同一个服务上检查协议和业务失败，并随后查询：

```powershell
$uri = 'http://127.0.0.1:8080/commands'
$invalid = Invoke-WebRequest -Uri $uri -Method Post -ContentType 'application/json' -Body '{"command":4}' -SkipHttpErrorCheck
$invalid.StatusCode
$invalid.Content
$missing = Invoke-WebRequest -Uri $uri -Method Post -ContentType 'application/json' -Body '{"command":"stock MISSING"}' -SkipHttpErrorCheck
$missing.StatusCode
$repeat = Invoke-WebRequest -Uri $uri -Method Post -ContentType 'application/json' -Body '{"command":"purchase receive P-100"}' -SkipHttpErrorCheck
$repeat.StatusCode
$repeat.Content
Invoke-RestMethod -Uri $uri -Method Post -ContentType 'application/json' -Body '{"command":"stock WOOD-BOARD"}'
```

预期分别400、404、409，最后结果仍 `STOCK WOOD-BOARD 80`。正常JSON请求见 [normal-request.json](examples/normal-request.json)，重复动作请求见 [failure-request.json](examples/failure-request.json)。503需要实际存储边界失败场景，在自动测试中隔离验证；不能通过把领域逻辑mock掉宣称完整工厂故障恢复。

本机数据库完整回归仍显式执行 `. ./.tools/mysql-env.ps1` 后 `./mvnw.cmd -B -Pmysql verify`；默认HTTP演示并不要求这个数据库。服务默认回环地址，连接等待有限，Tomcat工作线程和等待队列设有上限；这些资源设置不是E08压测结论。

## 练习与参考

[EXERCISES.md](EXERCISES.md) 要求区分协议和业务拒绝，追踪HTTP到领域的规则权威，预测服务器重启后的事实寿命，并找出手工装配成本。[SOLUTIONS.md](SOLUTIONS.md) 给出实际边界和命令，不以“用框架即可”替代机制说明。

HTTP请求来自外部，边界验证在进入应用前完成；库存和单据的业务验证仍在普通对象。两个层次处理的是不同保证，不应在Controller再复制一份库存判断。

## Change Design 与下一步

范围见 [CHANGE-DESIGN.md](CHANGE-DESIGN.md)，独立实读见 [REVIEW.md](REVIEW.md)。执行、真实HTTP进程、教材、工具及干净发布结果保存在 `reports/E04/`，只有实际运行通过才在其中记PASS。本课源码与章节绑定实际发布 `era-04`，不存在标签前只能明确用pending工作区核对。

实际 `mvnw.cmd -B -Pmysql verify` 已通过60项单元测试（含9项真实Servlet协议测试）和6项MySQL集成，Failures、Errors、Skipped均为0，见 `mysql.json`／`mysql.txt`。`http-process.json`／`http-process.txt` 记录全新Servlet JVM和真实HTTP Golden、重复拒绝及最终80/10；旧12个CLI场景和26个出版工具测试也已实际通过。出版与干净Git导出另核对相应报告，不用一次本机构建替代发布检查。

下一课E05比较这里的手工服务装配、Servlet映射、参数转换和结果输出，逐步把框架放在边界。当前E04没有Spring、权限治理、数据库多写者并发、请求幂等或公网部署能力。
