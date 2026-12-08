# 第 5 步 异常处理和运行指标

本章对应独立工程 1.1.0。运行此工程的 AgentApplication，或使用 release/after-sales-agent-1.1.0.jar；默认页面端口 9001。原 examples 仓库不会自动同步本次改动。

## 现在可以看到什么

用户聊天时会逐步收到回复。模型限流、鉴权失败、无输出、检索超时或中途断开时，页面保留已收到的文字，明确显示失败及查询编号；只有收到完成事件才认为回复正常结束。用户可点击“停止回复”。停止接收不会撤销已经生成的草稿或已经提交的工单。

客服 support 登录后，工单工作台下方显示“服务运行情况”，每 10 秒更新聊天完成量、失败率、超时数、活动回复数、平均耗时、数据库连接池和 JVM 堆内存。采样失败时标记为上次成功数据，不将旧数据展示为当前正常状态。

## 请求错误与流式错误

普通接口错误统一包含 `code`、`message`、`traceId`、`retryable`。响应头 X-Request-Id 与错误中的 traceId 一致，由服务端生成，不接受客户端传入的查询编号。日志用相同编号关联请求失败；它是本机请求关联标识，不是已经接入分布式追踪平台的 trace。

例如，数据服务异常返回 HTTP 503：

```json
{"code":"DATABASE_UNAVAILABLE","message":"数据服务暂不可用。请稍后刷新并核对操作结果，不要连续重复提交。","traceId":"服务端生成的UUID","retryable":false}
```

输入格式错误、权限和会话归属错误在聊天开始前仍使用 HTTP 400、401、403、404 等状态。流开始后响应头已经提交，不能把 HTTP 200 改成 500；后续错误使用 SSE 的 `error` 事件，且不再发送 `done`。

| SSE 事件 | data 内容 | 页面行为 |
| --- | --- | --- |
| start | traceId | 记录本轮查询编号 |
| delta | text | 逐段追加正文，保留换行和空格 |
| done | traceId | 正常结束 |
| error | 统一错误结构 | 显示失败，不把 JSON 当成助手正文 |

网络 EOF 本身不代表成功：没有 done 就关闭连接，前端报告 STREAM_INTERRUPTED。前端按完整事件解析，支持分包、UTF-8 跨字节和多行 data；不使用 EventSource 自动重连，也不自动重发聊天请求。

## 时限和重试边界

| 配置 | 默认值 | 含义 |
| --- | --- | --- |
| CHAT_RETRIEVAL_TIMEOUT | 10s | 本轮规则检索最长等待 |
| CHAT_IDLE_TIMEOUT | 30s | 等待模型首段及两段输出间的最大空闲时间 |
| CHAT_TOTAL_TIMEOUT | 90s | 从检索开始算起的整轮最长等待，包括模型工具调用 |
| spring.http.client.connect-timeout | 5s | 模型 HTTP 客户端建立连接的时限 |
| spring.http.client.read-timeout | 35s | 模型 HTTP 客户端读取响应的时限，具体流式含义由客户端实现决定 |
| MySQL connectTimeout / socketTimeout | 5s / 15s | JDBC 连接与网络读取时限 |

应用等待时限与底层连接时限共同约束资源占用。Reactor 取消会向上游传播，但不能保证已进入阻塞 JDBC/SDK 调用的线程立刻停止，更不能保证取消会回滚已经提交的事务。

Spring AI 重试次数设置为 1，应用层也没有为聊天或写接口添加 retry。模型可能已经执行草稿工具，盲目重放整轮请求会产生含糊结果。网络错误后应先查询工作区或工单详情，再由用户决定是否重试；确认和审批继续依靠原有幂等键处理重复请求。retryable 仅是人工处理提示，不会触发浏览器自动重试。

## 错误分类和降级方式

| 错误码 | 处理 |
| --- | --- |
| RETRIEVAL_TIMEOUT / MODEL_IDLE_TIMEOUT / CHAT_TOTAL_TIMEOUT | 结束等待，提示回复未完成；核对现有草稿 |
| MODEL_RATE_LIMITED | 上游 429；提示检查限流或额度，不展示上游错误正文 |
| MODEL_CONFIGURATION_ERROR | 上游 401/403；由维护人员核对配置，用户不应连续重试 |
| MODEL_EMPTY_RESPONSE | 上游正常结束但没有有效文字；不会用来源页脚伪装回答成功 |
| MODEL_UNAVAILABLE | 其他模型服务异常；不生成假的办理结果 |
| DATABASE_UNAVAILABLE | 数据库异常；不承诺写操作成功或失败，先查状态 |
| INVALID_REQUEST / CSRF_INVALID / FORBIDDEN | 修正请求、刷新令牌或重新确认权限 |
| VERSION_CONFLICT / REQUEST_REUSED / INVALID_TRANSITION | 保留业务错误码，刷新工单后重新核对 |

“降级”在这里指明确结束失败并引导核对或人工处理，不是切换到无依据回答。检索不可用时不绕开证据继续编造政策，应用启动索引失败也不会伪装为完整就绪。

## 指标目录

| Micrometer 名称 | 标签或意义 |
| --- | --- |
| http.server.requests | Boot 提供的 HTTP 耗时与状态，使用路由模板 |
| after_sales.ai.duration | stage=chat/retrieval/model；outcome=success/error/timeout/cancelled |
| after_sales.chat.active | 正在订阅执行的聊天数量，不等于底层所有阻塞线程数量 |
| after_sales.chat.first_token | 模型第一段非空输出的等待时间，不是逐 token 计费统计 |
| after_sales.business.duration | operation 为固定业务方法；outcome=success/rejected/conflict/error |
| after_sales.http.errors | 全局异常处理器处理的 HTTP 错误数量；不是所有 4xx 的总量 |
| hikaricp.connections.* | 连接池活跃、上限、等待等状态 |
| jvm.memory.*、jvm.gc.* | JVM 内存与 GC 等运行数据 |

业务方法指标统计调用，包括幂等重试；不能拿“确认方法成功次数”当作新建工单数量。model 阶段耗时包含生成链中的工具调用。阶段因整轮截止或客户端断开而被取消时，阶段记 cancelled；整轮自己的超时仍记 timeout。

用户主动取消不进入聊天失败率分母。SSE 内发生失败时 HTTP 仍可能是 200，因此必须结合自定义聊天 outcome，不能只看 HTTP 5xx。

所有自定义指标标签只使用代码定义的阶段、结果和方法名称，不把 userId、chatId、订单号、查询编号、问题文本或异常正文作为标签。指标是内存累计值，服务重启会重置；外部 Prometheus 可负责长期保存。

## 健康检查与权限

- GET `/actuator/health` 与 `/actuator/health/readiness` 可匿名访问，仅返回状态；readiness 包含数据库检查。它不会主动调用付费模型检测模型可用性。
- GET `/actuator/metrics` 及明细仅 SUPPORT 可访问。
- GET `/api/support/operations` 仅 SUPPORT 可访问，提供运行面板所需的聚合数据。
- `/actuator/prometheus` 使用独立 HTTP Basic 凭据：用户名固定 metrics，密码为 METRICS_TOKEN，至少 32 字符。未配置时无法抓取。它不接受业务 Session，也不能用此凭据访问业务 API。
- 不开放 env、configprops、heapdump、logfile 等端点。默认只监听本机；如需对外部署，配置 TLS 和网络访问边界。

Actuator 的暴露范围与自定义安全链分别控制可用端点及访问权限；不能把启用 Actuator 当作已自动保护全部接口。参考 [Spring Boot 3.5 Actuator 端点说明](https://docs.spring.io/spring-boot/3.5/reference/actuator/endpoints.html)。

## 告警和日志

应用内每 30 秒检查一次阈值，进入告警状态记录 OPEN，恢复记录 RESOLVED，避免相同状态每次重复刷屏；客服面板显示当前阈值判断。

1. 近五个一分钟桶内，已结束的非取消聊天不少于 5 次，失败率达到 20%。
2. 同一窗口内超时达到 3 次。
3. 数据库连接池使用达到上限的 80%，且已有等待请求。

五个桶覆盖当前分钟和前四分钟，窗口宽度约四至五分钟，不能解释成精确逐秒滑动窗口。阈值是演示初值，应依据真实流量调整。内置告警会显示在页面并写日志，不会发邮件或消息到外部账号。

日志默认写入 `logs/after-sales-agent.log`，单文件 10MB，保留 7 天、总量上限 100MB，可通过 APP_LOG_FILE 改位置。应用自己的故障日志记录查询编号、固定错误码和异常类型，不输出上游错误正文、密码、Cookie、聊天正文或 SQL 参数。移除 SimpleLoggerAdvisor，不建议在实际数据环境开启第三方 HTTP wiretap 或 SQL 参数调试。

`monitoring/prometheus.yml` 和 `monitoring/alerts.yml` 提供外部采集与告警模板。可在本地 `monitoring/secrets/metrics-token.txt` 写入与应用相同的独立令牌，再从 monitoring 目录启动自行安装的 Prometheus。需要更改地址时同步调整 targets。模板未在本次部署为外部长期监控平台；内置看板与日志告警已经运行验证，外部通知渠道仍需自行接入。

## 故障验收与面试解释

自动测试覆盖正常结束、空输出、首段/段间超时、持续输出的总时限、检索超时、主动取消、错误脱敏、CSRF、跨用户权限和指标访问控制。前端测试检查跨包解析、error、缺失 done、坏 JSON、网络读取失败和面板旧数据提示。

JAR 验收另外使用本机模拟提供方，实际通过 DashScope SDK 注入 429 和挂起响应，检查每个请求没有被自动重放、SSE 错误正确、失败率告警触发、定时日志告警产生、Prometheus 标签不含身份数据。模拟故障不消耗真实模型额度。真实模型端到端演示仍单独验证，不能把故障模拟计入 AI 答案质量评测。

面试时可以概括为：“我把 HTTP 错误和流式中途失败分开处理，用显式完成事件避免半截回答被当作成功；为检索、模型空闲和整轮回复分别设置时限，取消不等于回滚，所以不自动重放写入链路；用 Micrometer 统计结果与耗时，并给客服提供运行面板和阈值告警。”

仍未宣称完成生产压测、分布式追踪平台、多实例会话共享、自动模型切换、外部通知或完整依赖安全审计。具体测试数量和结果以 verification.md 为准。
