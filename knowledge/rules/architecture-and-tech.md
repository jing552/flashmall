# 架构与技术规则

## 技术栈（当前既定，不随意替换）

| 层 | 技术 |
|---|---|
| 后端 | Java 21 语法；本机用 BellSoft Liberica JDK 22 编译运行；Spring Boot 3.5.16；Maven 多模块（`flashmall-common`、`flashmall-app`） |
| 数据 | MySQL 8 + Flyway（V1–V18 已应用；下一版 V19）；MyBatis-Plus 3.5.19 |
| 缓存/库存 | Redis 7（StringRedisTemplate + Lua）；Caffeine 本地 L1 |
| 消息 | RabbitMQ（异步下单、publisher confirm + mandatory return、TTL + 死信队列超时取消、批量并发消费） |
| 安全 | Spring Security 6 + JWT Access/Refresh；Redis 黑名单/刷新令牌/限流/验证码/幂等状态 |
| 前端 | Vue 3 + Vite + TypeScript + Element Plus + Vue Router + Pinia + Axios |
| 实时 | WebSocket + STOMP（`/ws`，JWT 放在 CONNECT header） |
| 观测 | Actuator + Micrometer + Prometheus + Grafana；k6 压测脚本在 `bench/` |

## 总体结构

- **模块化单体**：`backend/flashmall-app` 按业务包分模块：`user`、`shop`、`product`、`cart`、`order`、`payment`、`review`、`favorite`、`coupon`、`seckill`、`points`、`chat`、`notification`、`content`、`search`、`admin`、`health`、`config`、`common`。
- 分层：`controller`（校验/鉴权/统一响应）→ `service`（业务与事务）→ `mapper`（MyBatis-Plus/注解 SQL）→ `entity`；出入参用 `dto`/`vo` record。
- 统一响应 `ApiResponse<T>`：`{ code, message, data }`，成功 `code=0,message=OK`；业务异常 `BusinessException(ErrorCode, message)` 由全局异常处理器转 HTTP 状态与业务码（400/401/403/404/409/429/500/503）。
- 前端 `src/api/*` 封装请求，`src/stores/*` 管理登录/购物车/聊天/通知状态，`src/views/*` 页面，`src/components/*` 复用组件，`src/utils/*` 格式化/会话/弹窗工具。
- 生产环境 nginx 同源托管前端并反代 `/api`、`/ws`、`/actuator`；前端 API 用相对路径 `/api`，WebSocket 用 `window.location.host/ws` 并自动切 `ws/wss`，因此换域名/HTTPS 不需要改前端业务代码。

## 架构不变量（改代码时必须保持）

1. **库存最终一致性**：Redis 是先预扣/快速校验层；数据库条件更新是防超卖最终兜底。不得只扣 Redis 不扣数据库，或绕开 `StockService`/条件 SQL。
2. **SKU 是库存权威**：`product_skus.stock` 为权威库存；`inventory.stock` 是启用 SKU 库存汇总，`products.price` 是启用 SKU 最低价。SKU 增改/下单/取消/调库存后必须同步汇总与 Redis。
3. **缓存不存实时库存**：商品详情/列表缓存条目中 SKU 库存以 0 占位，读取时用 Redis 库存合并；库存变化无需全量清缓存，SKU 结构/价格/状态变化必须递增商品缓存版本。
4. **异步下单**：`POST /api/orders` 只做校验、优惠券/秒杀预占、Redis 库存预扣、发 MQ，立即返回 `CREATING`；落库由 RabbitMQ 消费者事务完成。失败/补偿分支不能漏释放 Res/优惠券/秒杀名额。商品/SKU/秒杀/配额/库存校验与秒杀价、行小计统一由 `CheckoutLineResolver` 提供，结算试算与下单共用，避免两处规则漂移。
5. **幂等**：下单支持 `Idempotency-Key`（Redis 状态机：处理中/完成/失败）；取消/支付/取消超时等状态迁移用条件更新防重复。
6. **鉴权**：默认拒绝，公开接口显式放行；`/api/admin/**` 仅 `ADMIN`，`/api/seller/**` 仅 `SELLER`，`/api/chat/**` 允许 `USER/SELLER`；其余需登录。JWT 只存 `username/role/userId`，手机号变更不影响存量令牌。
7. **缓存模式**：商品/分类 Caffeine L1 + Redis L2 Cache-Aside；全局版本键失效 + 本地版本缓存（默认 200ms 感知）；TTL 抖动、空值短缓存、JVM 分段锁防击穿；Redis 异常降级数据库。商品列表缓存 key 必须包含 `categoryId`、`shopId`、`keyword`、`sort`、价格区间与 `inStockOnly` 全部筛选维度，新增筛选参数时同步修改 `ProductCacheService.listKey` 防止串缓存。
8. **限流**：认证接口（login/register/refresh/sms-code）按 IP；下单按登录用户；Redis ZSET 滑动窗口 + Lua；超限 429 + `Retry-After`；Redis 异常 fail-open（验证码/令牌等强依赖除外）。
9. **一致性/事务**：跨表写操作放在 `@Transactional` 服务方法；Redis 写入/补偿放事务提交后（`TransactionSynchronization` 或 afterCommit 辅助），避免事务回滚后 Redis 已生效。进程崩溃遗留的孤儿预占由 `StaleReservationReconciler` 定时对账兜底（`@EnableScheduling`）：仅释放超过 `stale-after`（默认 30m）且查无持久化订单的 `LOCKED` 券和 `RESERVED` 秒杀单，标记 `QUEUED` 提交失败并释放幂等键；正常待支付订单不处理。
10. **接口兼容**：新增字段优先可选；旧客户端兼容路径要保留（例如无 SKU 参数自动取首个启用 SKU、旧购物车按商品回退、旧整体库存接口）；废弃数据优先停用而非物理删除。
11. **数据库迁移只能向前**：不修改已应用的 Flyway 迁移；新变更追加新版本号（下一版 `V19__*.sql`）；生产/本地/测试都依赖自动迁移。
12. **配置与密钥**：环境相关放环境变量并给本地默认值；真实密码、密钥、云凭据不写进仓库/文档/知识库。
