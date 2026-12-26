# 技能：后端改动

## 目录与模式

- 业务代码：`backend/flashmall-app/src/main/java/com/flashmall/<module>/`
  - `controller`：`@RestController`、`@Valid`、`@AuthenticationPrincipal AuthenticatedUser`；返回 `ApiResponse.ok(data)`。
  - `service`：事务 `@Transactional`、校验与业务规则、Redis/MQ 协调。
  - `mapper`：继承 `BaseMapper<T>`；复杂用 `@Select/@Update` 注解 SQL。
  - `entity`：`@TableName` + 字段 getter/setter；`dto`/`vo` 用 record。
- 测试：`backend/flashmall-app/src/test/java/com/flashmall/`，继承 `ApiTestSupport`；`expectOk/okData/expectError/perform/createOrderAndAwait` 等 helper；Testcontainers MySQL/Redis/RabbitMQ。
- 通用异常：`BusinessException(ErrorCode.X, "中文提示，请...")`；`ErrorCode` 决定 HTTP 状态与业务码。

## 开发步骤

1. 找同模块类似接口/服务/测试，沿用命名、校验消息、权限与返回结构。
2. 修改/新增 DTO 校验（`@NotBlank/@Size/@Pattern/@Min/@Max/@Valid` 等）；错误消息使用中文自然表达。
3. 编写服务逻辑：
   - 写操作加事务；跨表/Redis/消息失败路径明确补偿。
   - 状态迁移用条件更新（`eq(status)`）防并发重复。
   - 权限与归属在服务端校验（不能只靠前端隐藏按钮）。
   - 旧字段/旧接口行为不破坏；必要时提供回退/默认。
4. 控制器添加路由并确认 `SecurityConfig` 白名单/角色匹配；公开接口加入限流桶时同步 `RateLimitFilter`。
5. 更新/新增 `ApiTestSupport` 风格集成测试：正常、校验失败、权限/越权、冲突、幂等/兼容；若修改公共 helper（如注册）跑全量测试。
6. 编译+定向测试：`mvn -B -ntp -DskipTests test-compile` → `mvn -B -ntp '-Dtest=类名' '-Dsurefire.failIfNoSpecifiedTests=false' test`。

## 命令环境（Windows）

```powershell
$env:JAVA_HOME='C:\Program Files\BellSoft\LibericaJDK-22\'
& 'D:\develop\maven\apache-maven-3.9.16\bin\mvn.cmd' -B -ntp test
```

## 后端检查清单

- [ ] 入参校验与错误文案符合规范且包含“请”
- [ ] 权限/归属/自操作限制正确（管理员/卖家/买家）
- [ ] 公开接口不泄露内部计数、密码哈希等
- [ ] 旧客户端/旧数据兼容
- [ ] 事务、并发、失败补偿与幂等
- [ ] 缓存/Redis 键更新或失效正确
- [ ] 定向测试 + 大改动全量测试通过
