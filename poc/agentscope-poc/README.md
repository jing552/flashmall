# AgentScope Java 2.0 最小 PoC

> 分支：`feature/ai-customer-service`（不合并 `main`、不部署云端；纯电商主分支不受影响）。

## 目的

验证 AgentScope Java **2.0.5** 与 FlashMall 现有技术栈（Spring Boot **3.5.16** + Java 21 + MySQL 8 + DeepSeek OpenAI 兼容接口）的兼容性，并跑通后续 AI 客服所需的六个关键机制：

1. Spring Boot 3.5.16 内嵌 AgentScope + `ReActAgent`
2. DeepSeek 模型接入（`OpenAIChatModel` + `DeepSeekFormatter`，`base-url`/`api-key`/`model` 可配置）
3. 工具调用：只读工具 `query_points` 自动执行
4. 写操作权限确认：`add_to_cart` 配置为 `ASK`，先暂停，用户确认/拒绝后恢复执行
5. SSE 事件流：`/api/ai/poc/chat` 与 `/api/ai/poc/confirm` 输出类型化 Agent 事件
6. MySQL 会话持久化：`MysqlAgentStateStore` 保存 `(userId, sessionId)` 会话状态，可由新 Agent 实例恢复
7. 失败兜底：模型异常时只向用户返回通用兜底文案，不暴露底层错误

## 目录

```text
poc/agentscope-poc/
├── pom.xml                         # 独立 Spring Boot 3.5.16 + AgentScope 2.0.5 工程
├── src/main/java/com/flashmall/aipoc/
│   ├── PocApplication.java
│   ├── PocAgentConfig.java         # 模型、工具、权限规则、MySQL StateStore 装配
│   ├── PocAgentService.java        # 对话/确认恢复与安装挂起确认
│   ├── PocController.java          # /api/ai/poc/chat、/confirm、/ping
│   ├── PocTools.java               # query_points（只读）、add_to_cart（写操作，需确认）
│   ├── UserContext.java            # 通过 RuntimeContext 注入工具的用户身份
│   └── *Properties.java
├── src/main/resources/application.yml
└── src/test/java/com/flashmall/aipoc/AgentscopePocIntegrationTest.java
```

## 自动化测试

```powershell
cd D:\ProjectFile\flashmall\poc\agentscope-poc
$env:JAVA_HOME='C:\Program Files\BellSoft\LibericaJDK-22\'
& 'D:\develop\maven\apache-maven-3.9.16\bin\mvn.cmd' -B -ntp test
```

- 需要 Docker Desktop 运行（Testcontainers 启动 MySQL 8）。
- 测试内置一个**本地假 OpenAI 兼容模型服务**（JDK `HttpServer`，`/v1/chat/completions` SSE 流），不需要真实 DeepSeek Key 即可验证完整链路。
- 覆盖用例：
  1. `readToolRunsDirectlyAndSessionStatePersistsInMysql`：只读工具自动执行、SSE 输出工具与文本事件、写入 MySQL 状态表；新建 Agent 实例加载同一 `(userId, sessionId)` 时模型请求包含上一轮对话，证明从 MySQL 恢复。
  2. `writeToolRequiresUserConfirmationAndSupportsApproveAndDeny`：写操作先停在 `REQUIRE_USER_CONFIRM`；确认后工具执行并回答“已为您加入购物车”；拒绝后模型收到拒绝结果且业务工具未执行。
  3. `modelFailureReturnsGenericFallbackWithoutRawError`：模型返回 500 时 SSE 仅输出 `FALLBACK` 与“AI 客服暂时无法处理，请稍后再试”。

## 手动运行（接入真实 DeepSeek）

当前环境未配置 `DEEPSEEK_API_KEY`，因此**真实 DeepSeek 调用尚未执行**；配置 Key 后可直接运行：

```powershell
cd D:\ProjectFile\flashmall\poc\agentscope-poc
$env:JAVA_HOME='C:\Program Files\BellSoft\LibericaJDK-22\'
$env:DEEPSEEK_API_KEY='你的 DeepSeek API Key'
# 可选：$env:DEEPSEEK_MODEL='deepseek-v4-flash'（默认 deepseek-chat）
# 可选：$env:POC_DB_URL / POC_DB_USERNAME / POC_DB_PASSWORD（默认本地 Docker MySQL localhost:3307/flashmall）
& 'D:\develop\maven\apache-maven-3.9.16\bin\mvn.cmd' -B -ntp spring-boot:run
```

服务端口 `18090`，MySQL 会自动创建 PoC 状态表 `agentscope_poc_sessions`（默认位于 `flashmall` 库；不影响主库业务表）。

### SSE 调用示例

```powershell
# 只读工具：查询积分
curl -N -X POST http://127.0.0.1:18090/api/ai/poc/chat `
  -H "Content-Type: application/json" `
  -d '{"userId":"u1","sessionId":"s1","message":"查询我的积分"}'

# 写操作：触发 REQUIRE_USER_CONFIRM（先不执行）
curl -N -X POST http://127.0.0.1:18090/api/ai/poc/chat `
  -H "Content-Type: application/json" `
  -d '{"userId":"u2","sessionId":"s2","message":"帮我把机械键盘加入购物车"}'

# 用户确认后恢复执行（approved=false 表示拒绝）
curl -N -X POST http://127.0.0.1:18090/api/ai/poc/confirm `
  -H "Content-Type: application/json" `
  -d '{"userId":"u2","sessionId":"s2","approved":true}'
```

## PoC 结论（供方案评审）

- **依赖兼容**：AgentScope Java 2.0.5（`agentscope-core` + `agentscope-extensions-model-openai` + `agentscope-extensions-mysql`）与 Spring Boot 3.5.16 / Java 21 编译、启动、测试通过，无依赖冲突。
- **DeepSeek 适配**：OpenAI 兼容扩展 + `DeepSeekFormatter` 可正常完成流式请求/工具调用解析；真实 DeepSeek 需配置 `DEEPSEEK_API_KEY` 后复测。
- **权限与 HITL**：权限规则 `ALLOW`/`ASK` 与 `RequireUserConfirmEvent`/`ConfirmResult` 能满足“写操作先确认再执行”的交互；但业务层仍需自己的待确认动作表、确认令牌、有效期、幂等和重新校验（PoC 只用内存保存挂起工具调用，不具备重启恢复）。
- **状态存储**：`MysqlAgentStateStore` 在 Boot DataSource 下工作正常，能持久化并跨 Agent 实例恢复对话上下文。
- **事件流**：`streamEvents` 的事件可直接序列化为 JSON 经 Spring MVC `SseEmitter` 推送，前端悬浮窗可对接。

## 后续不在 PoC 内的事项

- 未修改 `backend/` 纯电商模块，未新增业务库迁移（状态表由 PoC 自动创建）。
- 未实现真实商品/订单/积分/优惠券/售后工具，也未实现 AI 下单确认流程与业务幂等。
- 未做前端悬浮窗、会话历史页面、限流/成本统计、管理员配置。
- 上述内容将在组件方案逐项确认后，在 `feature/ai-customer-service` 分支正式实现。
