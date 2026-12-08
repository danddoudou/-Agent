# 开源来源与交付改动

本项目基于 Spring AI Alibaba examples 的 playground-flight-booking 示例进行学习与业务改造。

- 上游：https://github.com/spring-ai-alibaba/examples
- 基线提交：1198f16c1619928b8d9d937241c56c25dcbc07bc
- 原模块：spring-ai-alibaba-agent-example/playground-flight-booking
- 许可：Apache License 2.0，见 LICENSE；保留源码中的原作者版权声明。
- 第三方 Maven/npm 依赖各自遵循其许可证，可通过 dependency:tree 和 package-lock.json 查看版本。

2026-11-30 交付版本将示例改造成售后服务工单 Agent：售后规则与订单、草稿及确认、MySQL/Flyway、Session 登录和数据权限、工单审核与状态流转、规则检索与评测。整理过程中有 AI 辅助开发，应按本人真实参与和掌握程度描述贡献。

本次独立交付另行调整 Maven 父工程、参数化配置、启动及测试脚本、前端锁文件和文档。1.1.0 增加统一错误、SSE 事件协议、超时取消、Micrometer/Prometheus、客服运行面板和阈值日志告警；不改写原业务包名，仍保留 ai.spring.demo.ai.playground 便于对照。

原示例提供 Spring AI 模型调用、基础页面、工具调用及向量检索的起点。不能把这些框架能力或整套示例宣称为本人从零原创。交付版为学习演示项目，没有上线用户或生产性能数据。
