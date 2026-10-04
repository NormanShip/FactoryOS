# FactoryOS 本地工具链与来源证据

核对日期：2026-10-04（Asia/Shanghai）。本文件记录执行环境与下载完整性，不代表任何业务阶段已经通过验收。

## 实际环境

最初可见 `java` 与 `javac` 来自 `C:\ProgramData\scoop\apps\temurin17-jdk\current\bin`；`C:\ProgramData\scoop\apps` 中没有 Temurin 21，`Get-Command mvn` 未找到 Maven。Java 17 无法满足本包 Java 21 编译约束，因此采用项目内解压版。没有改系统 PATH、用户环境变量、全局 Git 配置或系统软件安装。

现已真实执行并通过：

- `E:\Code\FactoryOs\.tools\jdk21\jdk-21.0.12.1+1\bin\java.exe -version`：Temurin 21.0.12.1+1-LTS。
- 同目录 `javac.exe -version`：javac 21.0.12.1。
- 在单次进程中设置 JAVA_HOME 后执行 `.tools\apache-maven-3.9.16\bin\mvn.cmd -version`：Apache Maven 3.9.16；实际使用 Eclipse Adoptium Java 21.0.12.1。

原始输出分别在 `java-version.txt`、`javac-version.txt`、`maven-version.txt`。压缩包及解压目录位于 `.tools/`，不属于业务源码。

## JDK 下载与校验

[Adoptium 官方 Java 21 Windows 发行页](https://adoptium.net/temurin/releases/?arch=x64&os=windows&version=21) 与 [官方 API](https://api.adoptium.net/v3/assets/latest/21/hotspot?architecture=x64&heap_size=normal&image_type=jdk&jvm_impl=hotspot&os=windows&vendor=eclipse) 提供 Windows x64 HotSpot JDK 21 GA 资产。API 响应原样保存在 `adoptium-assets.json`。

下载地址：[Temurin 21.0.12.1+1 ZIP](https://github.com/adoptium/temurin21-binaries/releases/download/jdk-21.0.12.1%2B1/OpenJDK21U-jdk_x64_windows_hotspot_21.0.12.1_1.zip)。实际大小 205073461 字节；SHA-256 与官方 API 提供值一致：

```text
f9d6e191ab098c0d416e7d588a24420a8621cd2f4720dab2459b8b7b2d2d8b4e
```

机器可读记录：`jdk-install.json`。本轮完成哈希完整性验证，没有进行 GPG 签名验证。

## Maven 下载与校验

[Apache Maven 官方下载页](https://maven.apache.org/download.cgi) 当前将 3.9.16 列为仍维护的稳定 3.9.x 分支。为保持本轮 3.9.x 工具链，采用 3.9.16；没有使用 Maven 4 preview。

下载地址：[Apache Maven 3.9.16 ZIP](https://dlcdn.apache.org/maven/maven-3/3.9.16/binaries/apache-maven-3.9.16-bin.zip)，对照 [官方 SHA-512](https://downloads.apache.org/maven/maven-3/3.9.16/binaries/apache-maven-3.9.16-bin.zip.sha512)。实际大小 9395475 字节；SHA-512 校验一致：

```text
ed41650d42485cfc243fad22158caf9cbb5dc408ce7a09ddb94dd42a019de929ca43065bfa450612cf12bf78b5cafa3884b96c090de326ff590448c933454af3
```

额外计算 SHA-256：`5af3b743dd8b876b5c45da33b676251e5f1687712644abb4ee519ca56e1d89ce`。机器可读记录：`maven-install.json`。本轮完成哈希完整性验证，没有进行 GPG 签名验证。

## E02 精确版本候选与解析证据

这些是已存在的稳定精确版本。它们尚未由本环境准备工作写入业务 POM。是否适合最终工程，还必须由真实 `verify` 执行判断。

| 用途 | 精确版本 | 官方依据 |
| --- | --- | --- |
| JUnit Jupiter | 5.14.4 | [JUnit 官方版本说明](https://docs.junit.org/5.14.4/overview.html)、[官方发行](https://github.com/junit-team/junit-framework/releases/tag/r5.14.4) |
| Compiler Plugin | 3.14.1 | [Apache 精确版本 summary](https://maven.apache.org/plugins-archives/maven-compiler-plugin-3.14.1/summary.html) |
| Surefire Plugin | 3.5.4 | [Apache 精确版本 summary](https://maven.apache.org/surefire-archives/surefire-3.5.4/maven-surefire-plugin/summary.html) |
| JAR Plugin | 3.4.2 | [Apache 精确版本 summary](https://maven.apache.org/plugins-archives/maven-jar-plugin-3.4.2/summary.html) |
| Maven Wrapper Plugin | 3.3.4 | [Apache Wrapper 稳定发行页](https://maven.apache.org/tools/wrapper/download.cgi)、[生成用法](https://maven.apache.org/tools/wrapper/maven-wrapper-plugin/usage.html) |

已通过 `Invoke-WebRequest` 从 `https://repo.maven.apache.org/maven2/` 请求上述 5 个精确版本 POM，HTTP 状态均为 200。URL、状态与保存路径见 `artifact-resolution.json`；实际 POM 已保存在同目录。这只证明对应 POM 可解析，不等于其传递依赖已全部下载，也不等于 Maven 工程测试通过。

## 调用与 Wrapper 生成

从项目根目录执行，JAVA_HOME 只在当前 PowerShell 进程生效：

```powershell
$env:JAVA_HOME = (Resolve-Path '.tools\jdk21\jdk-21.0.12.1+1').Path
& '.\.tools\apache-maven-3.9.16\bin\mvn.cmd' -version
```

E02 有实际 `pom.xml` 后，可用原版插件生成 Wrapper（本准备工作未执行此命令）：

```powershell
& '.\.tools\apache-maven-3.9.16\bin\mvn.cmd' -B '-Dmaven.repo.local=E:\Code\FactoryOs\.tools\m2' org.apache.maven.plugins:maven-wrapper-plugin:3.3.4:wrapper -Dmaven=3.9.16 -Dtype=only-script
```

`only-script` 是官方支持的默认轻量 Wrapper 类型，Windows 通过 PowerShell 获取固定 Maven 分发包。生成后仍应写入 `distributionSha256Sum`，真实运行 `mvnw.cmd -version` 与 `mvnw.cmd verify`，并保存执行日志。项目内 Maven 分发 ZIP 的 SHA-256 已列在上述记录中。

## 限制与状态

- 默认受限 shell 网络请求 Adoptium API 失败，随后通过获准的 `require_escalated` 从相同官方源完成下载和校验。
- 默认 shell 在工具准备后出现 helper setup refresh errors；获准的 `require_escalated` 正常完成版本调用。此现象不改变业务验证是否执行的判断。
- Wrapper 生成与业务 `verify`：本工具链准备任务中 `NOT_RUN`，由主阶段实现负责执行并记录。
- 没有新增生产依赖，没有编辑业务源码或业务 `pom.xml`，没有提交 Git。
