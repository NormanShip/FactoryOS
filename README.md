# FactoryOS：软件系统的十三次演化

[![Java 21](https://img.shields.io/badge/Java-21-ED8B00?logo=openjdk&logoColor=white)](https://openjdk.org/projects/jdk/21/)
[![CI Verification](https://github.com/NormanShip/FactoryOS/actions/workflows/ci.yml/badge.svg)](https://github.com/NormanShip/FactoryOS/actions/workflows/ci.yml)
[![Deploy Book](https://github.com/NormanShip/FactoryOS/actions/workflows/pages.yml/badge.svg)](https://github.com/NormanShip/FactoryOS/actions/workflows/pages.yml)
[![Code License: MIT](https://img.shields.io/badge/Code_License-MIT-blue.svg)](LICENSE)
[![Docs License: CC BY 4.0](https://img.shields.io/badge/Docs_License-CC_BY_4.0-lightgrey.svg)](LICENSE-DOCS)

> **在 AI 时代重审 Java 与软件架构**——以同一份业务代码的 13 个真实 Git 演进阶段（`era-00` ~ `era-12`），回答“技术为何被复杂度逼出”。
>
> 在线阅读站点（GitHub Pages）：**[https://normanship.github.io/FactoryOS/](https://normanship.github.io/FactoryOS/)**

---

## 缘起

在 AI 可以在几秒钟内生成整套微服务脚手架的今天，代码的供给不再稀缺，稀缺的是**软件设计与架构权衡的判断力**：

- 为什么一段没有 `BaseService` 和 `ServiceImpl` 的普通 Java 对象代码，往往比套满泛型的分层模板更准确、更好读？
- 对象内部的 `if` 校验守住了什么，为什么面对数据库并发时它又完全不够？
- 什么时候该引入框架、事务锁、游标分页、Outbox 事件、权限治理与编译期模块护栏？
- 为什么绝大多数系统应当停在边界清晰的**模块化单体**，而盲目拆成跨网络服务是一笔昂贵的复杂度交易？

受周志明老师《凤凰架构》“文码合一、演进式叙事”的启发，我将自己作为一名 Java 架构师的学习笔记与架构思考结合 AI 协作打磨，沉淀为 **FactoryOS** 这个开源项目。它不是功能庞杂的工厂 ERP，而是一本**可运行、可检出历史对照、可证伪边界**的软件演化读本。

## 前端演化与工厂工作台

[在线回放](https://normanship.github.io/FactoryOS/workshop/) · [五节前端演化课](book/03-前端演化/README.md) · [前端源码和本地运行说明](frontend/README.md)

从能导出 CLI 工作单的原生表单开始。需要实时确认一张单据时接入 HTTP。库存、采购、生产、调拨和操作记录需要共享状态时，引入 Vue 3。每个阶段保留独立提交、架构决策、实验和验证依据。

在仓库根目录使用 JDK 21 与 Node.js 22，执行 `npm ci` 和 `npm start`，打开 `http://127.0.0.1:8080/`。本地版本连接真实 Java 内存工厂，可写入、可重置。GitHub Pages 提供静态回放，不会向本机或外部工厂发出业务请求。

![FactoryOS 库存总览](book/03-前端演化/workshop.png)

## 从一个问题开始

每章开头都能直接打开当时的源码片段和测试或实验记录。从 E01 起，还可以查看与上一版的完整差异。

- **库存只有 10 块，两次领料 8 块和 7 块为什么各自都能成功？** 在 [E07 练习](book/01-系统演化/E07-可靠性/EXERCISES.md) 合并两段记录，用 JUnit 检查这段历史能否回放。
- **少扫 300 行，查询为什么反而更慢？** 在 [E08 在线对照图](https://normanship.github.io/FactoryOS/01-系统演化/E08-性能/README.html#对照执行计划) 切换页码、扫描行数和耗时，展开 MySQL 实际选择的索引。
- **收件方没回话，应该再生产一次吗？** 先查 [E09 收件台账](book/01-系统演化/E09-事件/README.md)，再对照 [E12 进程日志](book/01-系统演化/E12-分布式实验/README.md)，区分提交前超时和提交后丢响应。
- **成品仓满了，完工失败要退料吗？** 在 [库存模块边界实战](book/02-架构思考与附录/05-库存模块边界实战.md) 中对照两种流程，沿三次真实提交追踪库存写入权的变化。[在线预测库存](https://normanship.github.io/FactoryOS/02-架构思考与附录/05-库存模块边界实战.html)
- **仓库还有 10 块，为什么领不出 4 块？** [在线分配两张任务单的库存](https://normanship.github.io/FactoryOS/02-架构思考与附录/06-安全库存与预留.html)，把操作记录复制到 CLI 重放。
- **只改回复文字也会丢数据吗？** [对照两版命令日志](book/02-架构思考与附录/07-查询与变更.md)，评审展示、持久化和事件通知之间的关系。
- **调拨和预留都要这批木板，谁先拿到？** [交换两笔请求的顺序](https://normanship.github.io/FactoryOS/02-架构思考与附录/08-多仓库与调拨.html)，检查两仓的余额与承诺。
- **采购单需要认识调拨单吗？** [探索业务模块依赖图](https://normanship.github.io/FactoryOS/02-架构思考与附录/09-业务模块依赖图.html)，按失败后果评审自动补货方案。

## 全书演进目录（E00 — E12）

全书围绕同一条可心算的黄金业务闭环展开：**采购 `100` 块 `WOOD-BOARD` 原木板入库 → 生产 `10` 件 `SHELF` 货架（每件消耗 `2` 块木板）→ 完工后确定性剩余 `80` 块木板与 `10` 件货架**。同一份源码从单文件命令行起步，历经十三次演化：

- **序言与导读**：[00-序言与阅读指南](book/00-阅读指南.md)

| 演进篇章 | 章节导读 | 设计与练习 | 历史标签 | 核心架构命题 |
|---|---|---|---|---|
| **第一幕**<br/>从过程到工程基线 | [E00 命令行工厂](book/01-系统演化/E00-命令行工厂/README.md) | [设计](book/01-系统演化/E00-命令行工厂/CHANGE-DESIGN.md) · [练习](book/01-系统演化/E00-命令行工厂/EXERCISES.md) · [解析](book/01-系统演化/E00-命令行工厂/SOLUTIONS.md) | `era-00` | 单类内存闭环、命令契约与“失败不半更新” |
| | [E01 对象职责](book/01-系统演化/E01-对象职责/README.md) | [设计](book/01-系统演化/E01-对象职责/CHANGE-DESIGN.md) · [练习](book/01-系统演化/E01-对象职责/EXERCISES.md) · [解析](book/01-系统演化/E01-对象职责/SOLUTIONS.md) | `era-01` | 状态与规则收归领域对象，拒绝贫血 Setter |
| | [E02 工程化](book/01-系统演化/E02-工程化/README.md) | [设计](book/01-系统演化/E02-工程化/CHANGE-DESIGN.md) · [练习](book/01-系统演化/E02-工程化/EXERCISES.md) · [解析](book/01-系统演化/E02-工程化/SOLUTIONS.md) | `era-02` | 标准 Maven Wrapper、JUnit 5 与可执行制品 |
| **第二幕**<br/>跨越进程与网络 | [E03 持久化](book/01-系统演化/E03-持久化/README.md) | [设计](book/01-系统演化/E03-持久化/CHANGE-DESIGN.md) · [练习](book/01-系统演化/E03-持久化/EXERCISES.md) · [解析](book/01-系统演化/E03-持久化/SOLUTIONS.md) | `era-03` | 文件日志损坏边界 vs 真实 MySQL / Flyway 存储 |
| | [E04 网络](book/01-系统演化/E04-网络/README.md) | [设计](book/01-系统演化/E04-网络/CHANGE-DESIGN.md) · [练习](book/01-系统演化/E04-网络/EXERCISES.md) · [解析](book/01-系统演化/E04-网络/SOLUTIONS.md) | `era-04` | 原生 Servlet、有界 UTF-8 JSON 与错误语义分层 |
| | [E05 框架](book/01-系统演化/E05-框架/README.md) | [设计](book/01-系统演化/E05-框架/CHANGE-DESIGN.md) · [练习](book/01-系统演化/E05-框架/EXERCISES.md) · [解析](book/01-系统演化/E05-框架/SOLUTIONS.md) | `era-05` | Spring Boot 退居装配边界，领域模型零框架依赖 |
| **第三幕**<br/>业务、可靠与性能 | [E06 业务模型](book/01-系统演化/E06-业务模型/README.md) | [设计](book/01-系统演化/E06-业务模型/CHANGE-DESIGN.md) · [练习](book/01-系统演化/E06-业务模型/EXERCISES.md) · [解析](book/01-系统演化/E06-业务模型/SOLUTIONS.md) | `era-06` | 受控审批、领料、质检、返工状态机与历史兼容 |
| | [E07 可靠性](book/01-系统演化/E07-可靠性/README.md) | [设计](book/01-系统演化/E07-可靠性/CHANGE-DESIGN.md) · [练习](book/01-系统演化/E07-可靠性/EXERCISES.md) · [解析](book/01-系统演化/E07-可靠性/SOLUTIONS.md) | `era-07` | 数据库事务、并发防超发与持久请求 Key 幂等 |
| | [E08 性能](book/01-系统演化/E08-性能/README.md) | [设计](book/01-系统演化/E08-性能/CHANGE-DESIGN.md) · [练习](book/01-系统演化/E08-性能/EXERCISES.md) · [解析](book/01-系统演化/E08-性能/SOLUTIONS.md) | `era-08` | 基准实测与执行计划驱动的有界 Keyset 游标分页 |
| **第四幕**<br/>解耦、治理与边界 | [E09 事件](book/01-系统演化/E09-事件/README.md) | [设计](book/01-系统演化/E09-事件/CHANGE-DESIGN.md) · [练习](book/01-系统演化/E09-事件/EXERCISES.md) · [解析](book/01-系统演化/E09-事件/SOLUTIONS.md) | `era-09` | 同事务 Outbox 完工事实落库与可恢复幂等收件 |
| | [E10 治理](book/01-系统演化/E10-治理/README.md) | [设计](book/01-系统演化/E10-治理/CHANGE-DESIGN.md) · [练习](book/01-系统演化/E10-治理/EXERCISES.md) · [解析](book/01-系统演化/E10-治理/SOLUTIONS.md) | `era-10` | 角色认证、同事务审计、最小权限与备份恢复 |
| | [E11 模块化](book/01-系统演化/E11-模块化/README.md) | [设计](book/01-系统演化/E11-模块化/CHANGE-DESIGN.md) · [练习](book/01-系统演化/E11-模块化/EXERCISES.md) · [解析](book/01-系统演化/E11-模块化/SOLUTIONS.md) | `era-11` | 单向模块边界、`jdeps` 编译依赖护栏与 SQL 归属 |
| | [E12 分布式实验](book/01-系统演化/E12-分布式实验/README.md) | [设计](book/01-系统演化/E12-分布式实验/CHANGE-DESIGN.md) · [练习](book/01-系统演化/E12-分布式实验/EXERCISES.md) · [解析](book/01-系统演化/E12-分布式实验/SOLUTIONS.md) | `era-12` | 独立收件 JVM、超时与“提交后响应丢失”重投收敛 |

### 架构思考与专题附录

- [01-代码品味与建模原则](book/02-架构思考与附录/01-代码品味与建模原则.md)
- [02-十三时代演进全景与技术准入](book/02-架构思考与附录/02-十三时代演进全景与技术准入.md)
- [03-版本演进与验证基线](book/02-架构思考与附录/03-版本演进与验证基线.md)
- [04-治理与隔离实验运维指南](book/02-架构思考与附录/04-治理与隔离实验运维.md)
- [05-库存模块边界实战](book/02-架构思考与附录/05-库存模块边界实战.md)（E12 后的主线演练，含架构决策与代码审查练习）
- [06-安全库存与预留](book/02-架构思考与附录/06-安全库存与预留.md)（操作推演、旧日志兼容、并发与重试）
- [07-查询与变更](book/02-架构思考与附录/07-查询与变更.md)（跨版本故障实验和五行架构决策记录）
- [08-多仓库与调拨](book/02-架构思考与附录/08-多仓库与调拨.md)（单据绑定、跨仓一致性和并发冲突）
- [09-业务模块依赖图](book/02-架构思考与附录/09-业务模块依赖图.md)（按业务职责核对编译依赖与循环）

---

## 快速上手

### 1. 用 JDK 21 运行核心业务

在仓库根目录构建并运行黄金样例。首次运行 Maven Wrapper 需要联网下载依赖，默认测试使用本地环境，无需 MySQL。

```bash
# Linux / macOS / Git Bash
./mvnw -B verify
java -jar target/factoryos-0.1.0.jar < fixtures/golden-input.txt
```

最后两行应为 `STOCK WOOD-BOARD 80` 和 `STOCK SHELF 10`。在 Windows PowerShell 7 下可用下列入口。完整检查还需要 Git、全部时代标签和 Python（CI 使用 3.12）。浅克隆缺少标签时先执行 `git fetch --tags`。

```powershell
# 运行原版 Golden Path 与 E06 受控状态机工作流
pwsh -NoProfile -File run.ps1 -InputFile fixtures/golden-input.txt
pwsh -NoProfile -File run.ps1 -InputFile fixtures/workflow-input.txt

# 本地检查包括 Java 测试、架构正反例、18 个 CLI 场景、教材、标签及 Python 工具测试
pwsh -NoProfile -File tools/ci-verify.ps1
```

练习架构决策时，可以先运行下面两个实验。版本对照需要完整 Git 历史，数据库实验需要本机 Docker，将自动创建和停止独立的 MySQL 8.4 测试容器。

```bash
python3 tools/verify_journal_boundary.py --compare
python3 tools/verify_stock_mysql.py
```

启动本地回环 Web 服务（默认内存存储，支持切换 `file` / `mysql` / `reliable-mysql` / `governed-mysql`）：

```bash
java -jar target/factoryos-0.1.0-web.jar --server.port=8080
```

### 2. 对照任意历史时代标签阅读

全书所有历史节点均保存在 Git 标签中，随时查看任意时代的代码形态或演化差异：

```bash
# 查看 E00 最初的单文件实现
git show era-00:src/factoryos/FactoryOS.java

# 对照 E00 -> E01 提取领域对象职责的重构 Diff
git diff era-00 era-01 -- src/

# 校验本地所有 era-00 ~ era-12 标签完整性
python tools/verify_releases.py
```

### 3. 本地启动 VitePress 在线书籍站点

使用 Node.js 20+ 在本地预览。E08 对照图在构建时读取 `era-08` 标签中的实测报告，无需启动 MySQL。直接下载 ZIP 时仍可阅读静态表格。

```bash
npm ci
npm run docs:dev
```

发布前运行 `npm run docs:build` 和 `python tools/verify_site.py`，检查默认 `/FactoryOS/` 路径下的页面、锚点和示例下载链接。

---

## 仓库结构

```text
FactoryOS/
├── book/                        # 《FactoryOS：软件系统的十三次演化》全书文稿与 VitePress 站点
│   ├── .vitepress/              # VitePress 站点导航、主题与 Mermaid 渲染配置
│   ├── index.md                 # 在线书站首页
│   ├── 00-阅读指南.md           # 序言、阅读方法与历史标签导出指南
│   ├── 01-系统演化/             # E00 — E12 十三章正文、Change Design、练习、解析与阅读审查
│   ├── 02-架构思考与附录/       # 架构实战、代码品味、演进全景、验证基线与隔离运维指南
│   └── 03-前端演化/             # 从原生命令工作单到真实工厂工作台
├── frontend/                    # 原生工作单、单步命令、Vue 工作台、浏览器联调
├── src/
│   ├── main/java/factoryos/     # 持续演进的唯一主线源码（domain / application / persistence / web 等）
│   ├── main/resources/          # 应用配置与 Flyway SQL 版本迁移脚本
│   └── test/java/factoryos/     # 单元测试与真实 MySQL 集成测试（-Pmysql）
├── experiments/
│   ├── history/                 # E08 历史查询分页基准测量实验
│   └── distributed/             # E12 隔离的独立收件 JVM 与真实网络故障注入实验
├── fixtures/                    # 跨时代共享的确定性输入输出测试夹具（Golden Path / 失败与受控流程）
├── tools/                       # 编译期 jdeps 架构校验、CLI 契约测试、教材代码同步校验与治理运维脚本
├── pom.xml                      # Maven 构建定义（Java 21 基线，生成 CLI 与 Web 双制品）
├── LICENSE                      # 源码开源协议（MIT License）
└── LICENSE-DOCS                 # 书籍文稿开源协议（CC BY 4.0）
```

## 开源协议

本项目参照《凤凰架构》采用代码与文稿分离的双协议授权：

- **工程源码、测试与构建校验脚本**：采用 [MIT License](LICENSE) 开源许可。
- **`book/` 目录下的全部书籍章节、架构思考与图表**：采用 [知识共享 署名 4.0 国际许可协议（CC BY 4.0）](LICENSE-DOCS) 许可。转载请保留署名与仓库链接。
