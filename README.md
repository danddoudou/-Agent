# 售后服务工单 Agent

一个可独立打开、构建和演示的 Java 项目：用户登录后咨询售后规则、查询自己的订单、生成工单草稿；用户明确确认后创建工单，客服审核并推进状态。

本项目基于 Spring AI Alibaba 的航班示例改造，来源与改动见 [UPSTREAM.md](UPSTREAM.md)。这是学习演示版本，规则、订单和账户均为模拟数据。

## 从哪里开始

1. 运行项目：按下方步骤配置 Java、MySQL 和模型服务。
2. 理解架构：读 [docs/architecture.md](docs/architecture.md)。
3. 准备展示：读 [docs/demo.md](docs/demo.md)。
4. 准备面试：读 [docs/interview.md](docs/interview.md) 和交付目录的 Word 版。
5. 第 5 步异常处理、运行面板与告警：读 [docs/operations.md](docs/operations.md)。
6. 查看本次验证范围：[docs/verification.md](docs/verification.md)。

## 独立运行

### 1 准备环境

- JDK 17，设置 `JAVA_HOME` 并确保 `java -version` 可用。
- MySQL 8.0。数据库建表和初始数据由 Flyway 自动执行，数据库本身需先建立。
- Maven 3.9 或项目自带 Maven Wrapper。首次构建需要联网下载依赖。
- 可调用聊天模型和 Embedding 模型的百炼账号、API Key 和对应工作空间域名。
- 只运行 JAR 不需要 Node。修改页面时需要 Node.js 20+ 和 npm。

技术版本固定在 `pom.xml`：Spring Boot 3.5.7、Spring AI 1.1.0、DashScope starter 1.1.2.1、MyBatis starter 3.0.5。前端依赖由 `frontend/package-lock.json` 锁定。

### 2 创建专用数据库

使用 MySQL 客户端登录，执行 `scripts/create-databases.sql`。例如：

```powershell
mysql -h 127.0.0.1 -P 3306 -u root -p
```

在 MySQL 客户端中运行以下 SQL，或使用 `SOURCE` 加载脚本：

```sql
CREATE DATABASE IF NOT EXISTS after_sales_agent_delivery
  CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
CREATE DATABASE IF NOT EXISTS after_sales_agent_test_delivery
  CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
```

第一个是演示业务库，第二个仅供自动测试。测试会删除测试库里的业务行，不能把业务库地址填到 `MYSQL_TEST_URL`。

### 3 配置环境变量

在项目根目录执行：

```powershell
Copy-Item .env.example .env
notepad .env
```

替换所有 `REPLACE_WITH...` 占位内容。不要复制示例占位密码登录。三个演示账户密码由你设置，至少 12 个字符，最多 72 个 UTF-8 字节。

| 变量 | 含义 |
| --- | --- |
| AI_DASHSCOPE_API_KEY | 你的百炼 API Key，用于服务鉴权；模型由配置另行选择 |
| AI_DASHSCOPE_BASE_URL | 工作空间服务域名，例如 `https://你的工作空间域名`，不要追加 `/compatible-mode/v1` |
| AI_CHAT_MODEL | 聊天模型，当前已验证配置为 `qwen4-max` |
| AI_EMBEDDING_MODEL | 向量模型，当前已验证配置为 `qwen3.7-text-embedding-flash` |
| MYSQL_HOST / MYSQL_PORT / MYSQL_DATABASE | MySQL 地址、端口和业务库 |
| MYSQL_USERNAME / MYSQL_PASSWORD | 数据库登录凭据 |
| APP_ALICE_PASSWORD / APP_BOB_PASSWORD / APP_SUPPORT_PASSWORD | 首次初始化三个演示账户的密码 |
| SERVER_PORT | 默认 9001，与原示例的 9000 分开 |

当前聊天配置使用 DashScope 原生多模态路径和消息格式；它不同于 OpenAI 兼容接口。若更换模型，应同时核对 `AI_CHAT_PATH`、`AI_CHAT_MULTIMODAL` 和工具调用支持，不能只替换模型名就假定兼容。是否有免费额度、对应地域和有效期以你的控制台为准。

`.env` 由本项目 PowerShell 脚本加载；Spring Boot、IDEA 和 `java -jar` 本身不会自动读取它。已有进程环境变量优先于 `.env`。IDEA 启动时把相同变量填到 `AgentApplication` 的运行配置中。

### 4 构建和启动

```powershell
powershell -ExecutionPolicy Bypass -File scripts/build.ps1
powershell -ExecutionPolicy Bypass -File scripts/run.ps1
```

构建默认使用随源代码提供的前端静态产物，并跳过需要数据库的后端测试。产物为 `target/after-sales-agent-1.1.0.jar`。请另外执行下面的测试命令。

启动日志出现 `Knowledge index ready` 后，打开 **http://127.0.0.1:9001**。初始化知识索引会调用 Embedding 服务，模型服务不可用时启动可能失败。

如果使用交付目录中已构建的 JAR，可以省去构建步骤：

```powershell
powershell -ExecutionPolicy Bypass -File scripts/run.ps1 -Jar ../release/after-sales-agent-1.1.0.jar
```

停止服务按 `Ctrl+C`。默认只监听本机；对外部署需要自行配置 HTTPS、`SERVER_ADDRESS`、`APP_SECURE_COOKIES=true` 和数据库账号权限。

| 登录名 | 角色 | 演示数据 |
| --- | --- | --- |
| alice | CUSTOMER | U1001，订单 O1001 至 O1006 |
| bob | CUSTOMER | U2002，订单 O2001 |
| support | SUPPORT | 审核与处理工单 |

账户首次创建后，修改 `APP_*_PASSWORD` 不会自动改已有账户密码。订单签收日期以首次初始化为基准，此后不会随重启刷新；退换期限会随真实时间变化。

### 5 测试和修改页面

```powershell
# 无真实模型调用，但需要专用测试数据库
powershell -ExecutionPolicy Bypass -File scripts/test.ps1

# 完整安装前端锁定依赖、运行页面测试、构建页面并复制到 Java resources
powershell -ExecutionPolicy Bypass -File scripts/build.ps1 -Frontend

# 真实 Embedding 检索评测
powershell -ExecutionPolicy Bypass -File scripts/evaluate-ai.ps1
# 额外调用聊天模型，产生 14 个回答的自动检查
powershell -ExecutionPolicy Bypass -File scripts/evaluate-ai.ps1 -Live
```

评测使用独立测试库；真实模型调用消耗相应额度。输出为 `target/ai-evaluation/report.json` 和 `.md`，历史快照在 `docs/ai-evaluation`。普通测试默认不运行真实 AI 评测。

Linux/macOS 可用 `./mvnw -DskipTests package` 和 `java -jar target/after-sales-agent-1.1.0.jar`，前提是自行导出环境变量。本次交付只验证 Windows，不宣称已完成跨平台启动验证。

## 文件夹说明

```text
after-sales-agent/
├── pom.xml                    独立 Maven 工程，不依赖原仓库父 pom
├── src/main/java/...          接口、权限、Agent、业务和数据库访问
├── src/main/resources/
│   ├── application.properties 环境参数绑定
│   ├── db/migration/          Flyway V1 至 V4
│   ├── rag/                  售后规则
│   ├── templates/            页面入口
│   └── static/assets/        已构建的前端 JS 和 CSS
├── src/test/                  业务测试、权限测试、AI 评测集
├── frontend/                  Vue 源码与依赖锁文件
├── scripts/                   构建、启动、测试、评测和建库脚本
└── docs/                      架构、验收、面试和评测证据
```

## 当前边界

订单、账户、会话归属、草稿、正式工单和审核历史持久化到 MySQL；模型对话记忆和 SimpleVectorStore 索引仍在进程内存中。单机 Session 未做多副本共享。未接入真实支付退款、物流或生产订单系统。

1.1.0 已完成第 5 步：统一 JSON 错误、显式 SSE 完成/错误事件、检索/空闲/整轮超时、脱敏查询编号、Micrometer 指标、客服运行面板与应用内阈值告警。登录 support 后即可查看运行情况；无需额外安装监控服务。

外部长期监控和通知仍需自行部署，尚未做生产压测、分布式追踪和多实例 Session。取消回复不代表撤销已提交事务，不能把本交付版本描述为已经过生产验证的企业系统。
