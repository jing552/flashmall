# FlashMall 配置说明

如需修改连接信息，可设置环境变量：`DB_URL`、`DB_USERNAME`、`DB_PASSWORD`、`REDIS_HOST`、`REDIS_PORT`、`RABBITMQ_HOST`、`RABBITMQ_PORT`、`RABBITMQ_USERNAME`、`RABBITMQ_PASSWORD`。

鉴权与管理后台相关变量：

| 变量 | 默认值（仅本地开发） | 说明 |
|---|---|---|
| `JWT_SECRET` | `flashmall-dev-secret-change-me-0123456789abcdef` | HS256 签名密钥，部署时必须覆盖 |
| `JWT_ACCESS_TTL` | `30m` | Access Token 有效期 |
| `JWT_REFRESH_TTL` | `7d` | Refresh Token 有效期 |
| `ADMIN_USERNAME` | `admin` | 启动时若不存在则创建的管理员账号 |
| `ADMIN_PASSWORD` | `admin123` | 初始管理员密码，部署时必须覆盖 |
| `ADMIN_NICKNAME` | `管理员` | 初始管理员昵称 |
| `SELLER_USERNAME` | `seller` | 启动时若不存在则创建的默认卖家账号（设为空可跳过预置） |
| `SELLER_PASSWORD` | `seller123` | 默认卖家初始密码，部署时必须覆盖 |
| `SELLER_NICKNAME` | `闪电卖家` | 默认卖家昵称 |
| `SELLER_SHOP_NAME` | `闪电优选店` | 默认卖家店铺名称 |
| `ORDER_PAYMENT_TIMEOUT` | `30m` | 待支付订单超时自动取消时长（RabbitMQ 延迟消息） |
| `ORDER_IDEMPOTENCY_TTL` | `24h` | `Idempotency-Key` 幂等记录保存时长 |
| `ORDER_SUBMISSION_TTL` | `30m` | 异步下单受理状态（`QUEUED/CREATED/FAILED`）保存时长 |
| `ORDER_CREATE_CONCURRENCY` | `8` | 异步下单 RabbitMQ 消费者并发数（2C4G 可降到 4） |
| `ORDER_CREATE_BATCH_SIZE` | `20` | 批量消费每批消息数 |
| `ORDER_CREATE_BATCH_TIMEOUT` | `50ms` | 批量消费等待凑批的最长时间 |
| `ORDER_PUBLISH_CONFIRM_TIMEOUT` | `3s` | 等待 RabbitMQ publisher confirm 的超时时间 |
| `CACHE_PRODUCT_DETAIL_TTL` | `10m` | 商品详情缓存 TTL（列表 5m、分类 10m，变量 `CACHE_PRODUCT_LIST_TTL`、`CACHE_CATEGORY_TTL`） |
| `CACHE_NULL_TTL` | `10s` | 不存在/下架商品空值缓存 TTL；`CACHE_TTL_JITTER` 默认 30s 随机抖动 |
| `CACHE_LOCAL_ENABLED` | `true` | 是否启用 Caffeine 本地 L1 缓存（`CACHE_LOCAL_TTL` 默认 60s、`CACHE_LOCAL_MAX_SIZE` 默认 10000） |
| `CACHE_VERSION_LOCAL_TTL` | `200ms` | 本机缓存版本号刷新间隔；多实例下跨实例失效感知延迟上限 |
| `RATE_LIMIT_ENABLED` | `true` | 是否启用 Redis 滑动窗口限流 |
| `RATE_LIMIT_AUTH_PER_MINUTE` | `60` | 登录/注册/刷新令牌每 IP 每窗口（默认 1 分钟）上限 |
| `RATE_LIMIT_ORDER_PER_MINUTE` | `60` | 下单接口每用户每窗口（默认 1 分钟）上限 |
| `RATE_LIMIT_WINDOW` | `1m` | 限流滑动窗口时长 |

Flyway 启动时自动执行 `flashmall-app/src/main/resources/db/migration` 下的迁移脚本（V1 用户/商品/库存，V2 购物车/订单/支付/评价，V3 用户中心收货地址/商品收藏，V4 商品销量与列表筛选索引，V5 评价商家回复，V6 多卖家店铺、商品归属与聊天表，V7 站内通知与运营内容表，V8 卖家开店申请表，V9 优惠券与订单优惠字段，V10 年终好物节公告链接与演示优惠券，V11 秒杀活动/用户配额/秒杀订单表与订单秒杀字段）。
