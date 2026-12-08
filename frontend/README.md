# 售后 Agent 前端

Vue 3 页面，依赖使用 npm 锁文件；不要混用旧示例的 Yarn 锁文件。

项目根目录运行 powershell -ExecutionPolicy Bypass -File scripts/build-frontend.ps1，会安装依赖、运行 28 项页面测试、构建并同步到 Java resources。之后重新打包 JAR。

前端开发可在本目录执行 npm ci --ignore-scripts 和 npm run dev，Vite 把 /api 代理到 http://127.0.0.1:9001；自定义后端端口时同时调整 vite.config.ts 的代理地址。最终演示建议使用同一个 JAR 提供页面与接口。

本次构建保留上游页面依赖，存在较大 JS chunk 的提示，尚未进行包体拆分与完整依赖升级。构建成功不代表全仓库 lint/type-check 或依赖安全审计已完成。
