# FlashMall 配置说明

## 一、开发环境要求

| 组件 | 版本要求 | 说明 |
|---|---|---|
| JDK | 21+（当前开发使用 BellSoft Liberica JDK 22） | 后端编译目标为 Java 21；先确认 `mvn -version` 输出 Java 21+ |
| Maven | 3.9+ | 多模块构建与测试 |
| Node.js / pnpm | Node 20+、pnpm | 前端开发与构建 |
| Docker Desktop | 任意较新版本 | 本地运行 MySQL / Redis / RabbitMQ 与 Testcontainers 测试 |

> 若终端里 `java -version` 仍指向旧版 JDK（例如系统 PATH 中旧版本排在前面），请将 `JAVA_HOME` 指向 JDK 21+ 目录并调整 PATH 顺序，或直接使用 `& "$env:JAVA_HOME\bin\java.exe" -jar ...` 启动后端。Maven 会优先使用 `JAVA_HOME`。

## 二、本地默认端口

| 服务 | 端口 | 说明 |
|---|---|---|
| 后端 Spring Boot | `18080` | `SERVER_PORT` 可覆盖；健康检查 `/api/health` |
| 前端 Vite | `5173` | 代理 `/api` 到 `18080`、`/ws` 到 `ws://localhost:18080` |
| MySQL | `3307` | Docker Compose 映射，避免与本机 3306 冲突 |
| Redis | `6381` | Docker Compose 映射，避免与本机 6379/6380 冲突 |
| RabbitMQ | `5672` / `15672` | AMQP / 管理台 |
| Prometheus / Grafana | `9090` / `3000` | `deploy/monitoring/docker-compose.yml` 可选监控栈 |

## 三、连接与基础环境变量

| 变量 | 默认值 | 说明 |
|---|---|---|
| `SERVER_PORT` | `18080` | 后端 HTTP 端口 |
| `TOMCAT_MAX_THREADS` | `200` | Tomcat 最大线程数 |
| `DB_URL` | `jdbc:mysql://localhost:3307/flashmall?...` | MySQL JDBC 连接（UTF-8、Asia/Shanghai 时区） |
| `DB_USERNAME` / `DB_PASSWORD` | `flashmall` / `flashmall` | 数据库账号（部署时必须覆盖密码） |
| `DB_POOL_MAX` | `20` | HikariCP 最大连接数 |
| `REDIS_HOST` / `REDIS_PORT` / `REDIS_PASSWORD` | `localhost` / `6381` / 空 | Redis 连接 |
| `RABBITMQ_HOST` / `RABBITMQ_PORT` | `localhost` / `5672` | RabbitMQ 地址 |
| `RABBITMQ_USERNAME` / `RABBITMQ_PASSWORD` | `flashmall` / `flashmall` | RabbitMQ 账号 |

## 四、鉴权与账号初始化

| 变量 | 默认值（仅本地开发） | 说明 |
|---|---|---|
| `JWT_SECRET` | `flashmall-dev-secret-change-me-0123456789abcdef` | HS256 签名密钥，部署时必须覆盖 |
| `JWT_ACCESS_TTL` | `30m` | Access Token 有效期 |
| `JWT_REFRESH_TTL` | `7d` | Refresh Token 有效期 |
| `MOCK_SMS_CODE` | `111111` | 演示环境注册验证码固定值（不接短信服务商时返回/校验该值，后续接入真实短信可替换 `SmsCodeService` 发送实现） |
| `SMS_CODE_TTL` | `5m` | 注册验证码有效期 |
| `SMS_RESEND_INTERVAL` | `60s` | 同一手机号验证码重发冷却时间 |
| `ADMIN_USERNAME` / `ADMIN_PASSWORD` / `ADMIN_NICKNAME` | `admin` / `admin123` / `管理员` | 启动时若不存在则创建的管理员账号 |
| `SELLER_USERNAME` / `SELLER_PASSWORD` | `seller` / `seller123` | 启动时创建的默认卖家账号（登录账号留空可跳过） |
| `SELLER_NICKNAME` / `SELLER_SHOP_NAME` | `闪电卖家` / `闪电优选店` | 默认卖家昵称与店铺名称 |

## 五、订单与消息队列

| 变量 | 默认值 | 说明 |
|---|---|---|
| `ORDER_PAYMENT_TIMEOUT` | `30m` | 待支付订单超时自动取消时长（RabbitMQ TTL + DLX） |
| `ORDER_IDEMPOTENCY_TTL` | `24h` | `Idempotency-Key` 幂等记录保存时长 |
| `ORDER_SUBMISSION_TTL` | `30m` | 异步下单受理状态（`QUEUED/CREATED/FAILED`）保存时长 |
| `ORDER_CREATE_CONCURRENCY` | `8` | 异步下单 RabbitMQ 消费者并发数（2C4G 可降到 4） |
| `ORDER_CREATE_BATCH_SIZE` | `20` | 批量消费每批消息数 |
| `ORDER_CREATE_BATCH_TIMEOUT` | `50ms` | 批量消费等待凑批的最长时间 |
| `ORDER_PUBLISH_CONFIRM_TIMEOUT` | `3s` | 等待 RabbitMQ publisher confirm 的超时时间 |
| `RECONCILE_ENABLED` | `true` | 是否启用孤儿预留定时对账任务 |
| `RECONCILE_STALE_AFTER` | `30m` | `LOCKED` 券/`RESERVED` 秒杀单无订单且超过该时长才视为孤儿释放 |
| `RECONCILE_BATCH_SIZE` | `100` | 每轮每类最多扫描的孤儿记录数 |
| `RECONCILE_FIXED_DELAY_MS` | `300000` | 两轮对账间隔（毫秒） |
| `RECONCILE_INITIAL_DELAY_MS` | `60000` | 启动后首轮对账延迟（毫秒） |

## 六、缓存、限流与监控

| 变量 | 默认值 | 说明 |
|---|---|---|
| `CACHE_PRODUCT_DETAIL_TTL` | `10m` | 商品详情缓存 TTL |
| `CACHE_PRODUCT_LIST_TTL` | `5m` | 商品列表缓存 TTL |
| `CACHE_CATEGORY_TTL` | `10m` | 分类列表缓存 TTL |
| `CACHE_NULL_TTL` | `10s` | 不存在/下架商品空值缓存 TTL |
| `CACHE_TTL_JITTER` | `30s` | 缓存 TTL 随机抖动上限 |
| `CACHE_LOCAL_ENABLED` | `true` | 是否启用 Caffeine 本地 L1 缓存 |
| `CACHE_LOCAL_TTL` / `CACHE_LOCAL_MAX_SIZE` | `60s` / `10000` | 本地缓存 TTL 与最大条目数 |
| `CACHE_VERSION_LOCAL_TTL` | `200ms` | 本地缓存版本号刷新间隔（跨实例失效感知延迟） |
| `RATE_LIMIT_ENABLED` | `true` | 是否启用 Redis 滑动窗口限流 |
| `RATE_LIMIT_AUTH_PER_MINUTE` | `60` | 登录/注册/刷新令牌每 IP 每窗口上限 |
| `RATE_LIMIT_ORDER_PER_MINUTE` | `60` | 下单接口每用户每窗口上限 |
| `RATE_LIMIT_WINDOW` | `1m` | 限流滑动窗口时长 |

## 七、积分规则配置（V16–V18）

| 变量 | 默认值 | 说明 |
|---|---|---|
| `POINTS_PER_YUAN` | `1` | 购物返积分比例：每实付 1 元获得积分数（支付成功按实付金额向下取整） |
| `POINTS_CHECKIN_REWARDS` | `5,5,5,5,5,5,20` | 连续签到周期每日奖励，第 7 天额外奖励；断签后从第 1 天重新计算 |
| `POINTS_GAME_REWARDS` | `1,2,3,4,5,6,8,10` | 每日幸运转盘奖池（服务端等概率抽取，也用于前端转盘扇区展示） |
| `POINTS_GAME_DAILY_LIMIT` | `1` | 每日幸运转盘可抽奖次数 |

> 对应后端 `PointsProperties`（前缀 `flashmall.points`），仅作为默认值；M20 起管理员可在 `/admin/points`「积分规则」标签页修改并保存到 `points_rules` 单行表（`id=1`），保存后立即覆盖上述环境变量默认值，无需重启服务；未保存/无有效行时回退到环境变量默认值。积分兑换奖励的限兑频率（`NONE` 不限制 / `DAILY` 每日 / `WEEKLY` 每周）与周期次数由 `/admin/points` 奖励配置维护，不通过环境变量配置。

## 八、Flyway 迁移（V1–V20）

启动时自动执行 `backend/flashmall-app/src/main/resources/db/migration` 下的迁移脚本：

| 版本 | 内容 |
|---|---|
| V1 | 用户、商品、库存等基础表 |
| V2 | 购物车、订单、支付、评价表 |
| V3 | 用户收货地址、商品收藏表 |
| V4 | 商品销量字段与列表筛选索引 |
| V5 | 评价商家回复字段 |
| V6 | 多卖家店铺、商品归属、聊天表 |
| V7 | 站内通知与运营内容表 |
| V8 | 卖家开店申请表 |
| V9 | 优惠券、用户优惠券与订单优惠快照字段 |
| V10 | 年终好物节公告链接与演示优惠券 |
| V11 | 秒杀活动、用户配额、秒杀订单表与订单秒杀字段 |
| V12 | 多规格 SKU 表；老商品回填默认 SKU；购物车/订单/秒杀绑定 `sku_id` 并回填历史记录；库存按启用 SKU 汇总 |
| V13 | 用户表新增 `phone` 字段与唯一索引（存量账号可为空，新注册账号必填手机号） |
| V14 | 优惠券新增 `scope_type`/`scope_id`/`stackable`/`exclude_seckill`（默认 `ALL`/空/0/0，存量券保持全场不可叠加）；新增订单券快照表 `order_coupons` 并从存量单券订单回填 |
| V15 | 将 `orders.coupon_name` 从 `VARCHAR(100)` 扩为 `VARCHAR(320)`，容纳 3 张 100 字上限优惠券拼接后的兼容摘要（逐张券名仍以 `order_coupons` 为准） |
| V16 | 新增积分系统表：`points_accounts`（用户积分账户）、`points_ledger`（只追加积分流水，唯一 `(user_id, biz_type, biz_id)`）、`points_checkins`（每日签到，唯一 `(user_id, checkin_date)`） |
| V17 | 新增积分兑换与规则表：`points_rewards`（兑换奖励，优惠券/实物奖励、所需积分、库存、每人限兑、排序、启停）、`points_redemptions`（兑换记录快照与收货信息、状态）、`points_rules`（单行 `id=1` 规则覆盖默认值） |
| V18 | `user_coupons` 删除旧唯一索引 `(user_id, coupon_id)`，新增 `claim_token` 并建唯一索引 `(user_id, coupon_id, claim_token)`（历史行回填 `'CLAIM'`；领券中心固定 `CLAIM` 仍限领 1 张，积分兑换为 NULL 可持有多张同款券）；`points_rewards` 新增 `limit_period`（`NONE`/`DAILY`/`WEEKLY`，默认 `DAILY`）与 CHECK 约束；`points_redemptions` 新增 `(user_id, reward_id, created_at)` 索引 |
| V19 | 淘式父子订单：新增 `order_sub_orders`（`order_id`、`sub_order_no`、`shop_id/shop_name` 快照、状态、原价/优惠/实收、`paid_at/shipped_at/received_at/completed_at/cancelled_at`，唯一 `(order_id, shop_id)` 与 `sub_order_no`）；`order_items` 新增可空 `sub_order_id` 外键及索引；历史订单按商品所属店铺回填子单（父状态映射到子单，优惠按店铺金额比例回填）并回填订单项 `sub_order_id` |
| V20 | 退货退款：新增 `order_returns`（退货单号、订单/子单/店铺/买家/订单项/商品快照、退货数量、退款金额、状态 `PENDING_REVIEW/APPROVED/RETURNING/COMPLETED/REJECTED/CANCELLED`、原因/说明/拒绝原因、退货物流、扣回积分与各节点时间，索引 `(user_id,created_at)`/`(shop_id,status,created_at)`/`(order_id)`/`(order_item_id)`）；`orders`/`order_sub_orders` 新增 `refunded_amount`（默认 0），`order_items` 新增 `refunded_quantity`（默认 0） |
