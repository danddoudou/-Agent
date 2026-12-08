# 架构与代码导读

下列 Java 路径均相对 `src/main/java/ai/spring/demo/ai/playground/`。保留旧包名是为了便于对照来源，独立 Maven 构建不依赖上游工程。

## 一次请求如何流动

```mermaid
flowchart TD
  UI[Vue 用户页面] --> SEC[Spring Security Session 与 CSRF]
  SEC --> CHAT[AssistantController 校验会话归属]
  CHAT --> EXEC[ChatExecution 时限与结果统计]
  EXEC --> RAG[规则检索与证据组装]
  RAG --> AI[ChatClient 与 DashScope]
  AI --> TOOL[只读订单工具和草稿工具]
  TOOL --> SERVICE[OrderService 与 TicketService]
  SERVICE --> DB[(MySQL / MyBatis)]
  AI --> GUARD[引用编号检查与 SSE 输出]
  GUARD --> UI
  UI --> CONFIRM[用户明确点击确认]
  CONFIRM --> SEC
  SEC --> TICKET[TicketController 确认接口]
  TICKET --> SERVICE
  STAFF[客服页面] --> SEC
  SEC --> REVIEW[TicketWorkflowService 状态校验]
  REVIEW --> DB
```

RAG 回答“业务规则是什么”，工具查询“这个用户的订单事实是什么”，Java 服务决定“哪些状态变化允许发生”。模型不持有确认创建工单或审批的工具；提示词用于引导行为，权限与写入约束由后端代码执行。

## 各层职责

| 目录或文件 | 职责 | 阅读重点 |
| --- | --- | --- |
| AgentApplication.java | 应用入口、聊天记忆、向量索引及规则初始化 | 哪些状态在内存，哪些在 MySQL |
| client/ | HTTP 接口和 SSE 响应 | Principal 身份与 chatId 归属校验 |
| security/ | 登录、Session、CSRF、角色路由、账户初始化 | CUSTOMER / SUPPORT 分权 |
| operations/ | 统一错误、超时、指标和告警 | ChatExecution、ApiErrors、BusinessMetrics、OperationsMonitor |
| services/CustomerSupportAssistant.java | ChatClient、系统提示词、工具和检索证据 | ToolContext、会话记忆隔离、流式输出 |
| services/OrderTools.java | 模型可调用的订单查询 | customerId 从可信上下文取，不能由模型指定 |
| services/TicketTools.java | 草稿创建和工作区查询 | 没有正式确认和审核工具 |
| services/TicketService.java | 草稿、确认、事务和幂等 | 会话行锁、draft_id 唯一约束、过期处理 |
| services/TicketWorkflowService.java | 客服审核和状态推进 | requestId、expectedVersion、状态转移及审计 |
| rag/ | 规则切分、混合检索和引用检查 | topK、阈值、知识版本及引用边界 |
| persistence/ | MyBatis SQL 和类型处理 | 所有者条件、锁定读取和更新版本条件 |
| data/ | 订单、工单、动作和响应结构 | 草稿状态与工单状态分开 |
| frontend/src/views/home/ | 用户交互、工单面板、客服操作 | 显式确认、CSRF、流式读取和请求取消 |

## 数据如何保存

| 表 | 保存什么 | 关键约束或关系 |
| --- | --- | --- |
| as_users | 登录身份与 BCrypt 密码散列 | 角色与启用状态 |
| as_orders | 模拟订单 | customer_id 限定归属 |
| as_chat_sessions | 服务端分配的会话及所有者 | 不持久化聊天消息正文 |
| as_conversation_state | 会话工作区状态 | 作为同会话写入的锁定点 |
| as_ticket_drafts | 用户确认前的草稿 | 30 分钟有效期，变更会替换旧草稿 |
| as_tickets | 正式工单及版本 | draft_id 唯一，一份草稿最多一张工单 |
| as_ticket_events | 草稿和提交事件 | 与业务变更同事务 |
| as_ticket_actions | 审核及处理历史 | ticket_id + request_id、ticket_id + expected_version 唯一 |

Flyway V1 建立业务表，V2 首次注入七条订单，V3 增加账户和会话归属，V4 增加工单版本与审核审计。迁移执行过后不重复插入演示订单。

## 确认与审核

```mermaid
stateDiagram-v2
  [*] --> PENDING_REVIEW: 用户确认草稿
  PENDING_REVIEW --> APPROVED: APPROVE
  PENDING_REVIEW --> REJECTED: REJECT
  APPROVED --> PROCESSING: START_PROCESSING
  PROCESSING --> COMPLETED: COMPLETE
  REJECTED --> [*]
  COMPLETED --> [*]
```

用户确认时，服务端验证身份、会话归属、草稿和订单，锁定相关记录；业务写入与事件记录在同一个事务中完成。唯一约束兜底阻止同一草稿重复创建，重复确认返回已创建的工单。

客服提交 action、expectedVersion、requestId 和处理说明。服务端只接受指定动作；先锁定工单并检查历史幂等键，再校验版本和状态。相同请求重试返回当前详情；同一 requestId 携带不同内容、陈旧版本或非法状态转换返回冲突。状态修改和审计写入同事务，审计失败时不能留下半完成变更。

## API 入口

| 方法与路径 | 权限 | 用途 |
| --- | --- | --- |
| GET /api/auth/csrf | 可匿名 | 获取后续写请求所需的 CSRF 令牌 |
| POST /api/auth/login | 可匿名但需 CSRF | 表单登录，建立 Session |
| GET /api/auth/me | 已登录 | 当前身份 |
| POST /api/auth/logout | 已登录且需 CSRF | 退出并使 Session 失效 |
| POST /api/chat-sessions | CUSTOMER | 创建归属当前用户的新会话 |
| GET /api/orders | CUSTOMER | 当前用户订单 |
| POST /api/assistant/chat | CUSTOMER | 校验归属后调用 Agent，返回流式文本 |
| GET /api/tickets/workspace?chatId=... | CUSTOMER | 草稿及本会话工单工作区 |
| POST /api/tickets/drafts/{draftId}/confirm | CUSTOMER | 显式确认创建工单 |
| POST /api/tickets/drafts/{draftId}/cancel | CUSTOMER | 取消草稿 |
| GET /api/tickets/{ticketId} | CUSTOMER 且为所有者 | 工单详情和历史 |
| GET /api/support/operations | SUPPORT | 运行指标与阈值告警 |
| GET /actuator/health | 匿名，仅状态 | 健康检查；readiness 还包括数据库 |
| GET /actuator/metrics | SUPPORT | 指标明细 |
| GET /actuator/prometheus | 独立 metrics 凭据 | 外部指标抓取 |
| GET /api/support/tickets | SUPPORT | 最近 100 条工单 |
| GET /api/support/tickets/{ticketId} | SUPPORT | 审核详情 |
| POST /api/support/tickets/{ticketId}/actions | SUPPORT | 受控状态转换 |

所有写请求需要 CSRF。会话身份由 Principal/ToolContext 传递，不能信任请求体中“我是 alice”这类文字。权限失败应在调用模型或写库之前处理。

## RAG 的实际实现

五条模拟规则按 R1 至 R5 独立入库，每条带规则编号、来源和内容版本。检索按来源及版本过滤，向量候选阈值默认 0.65；加入售后领域词汇匹配，按 0.7 × 向量得分 + 0.3 × 词汇得分排序，默认取三条。小知识库采用 SimpleVectorStore，启动时重建索引。

匹配到的证据进入系统消息，回答显示规则编号和检索依据。CitationGuard 检查流式输出中的编号是否在本轮允许集合内，即使编号跨流式分片也能检查。它不证明每一句话都被证据支持，因此还需要人工抽查答案。

21 个正向检索案例、3 个无答案案例、2 个纯工具案例组成 26 条小型评测集，另选 14 条真实回答进行自动规则检查。历史报告见 ai-evaluation/latest.json；不把小样本结果外推为真实用户准确率。

## 为什么 WebFlux 里还有 JDBC

聊天需要逐步输出，使用 WebFlux/Flux；MyBatis/JDBC 仍是阻塞式访问，所以数据库工作安排到 boundedElastic，避免直接占用 Netty 事件循环。这不是全链路非阻塞，也不代表高并发能力已验证。普通事务在执行 JDBC 的线程中完成。

## 失败如何结束

AssistantController 在会话归属校验通过后发出 start，ChatExecution 对检索、模型空闲和整轮执行计时。正文为 delta，正常完成发送 done；失败发送 error，保留查询编号。前端没有收到 done 就断开时提示回复未完成。具体错误码、指标含义和告警权限见 [operations.md](operations.md)。
