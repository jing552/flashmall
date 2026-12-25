# FlashMall 接口与核心规则

## 接口一览

| 方法 | 路径 | 权限 | 说明 |
|---|---|---|---|
| GET | `/api/health` | 公开 | 健康检查 |
| POST | `/api/auth/register` | 公开 | 注册普通用户 |
| POST | `/api/auth/login` | 公开 | 登录，返回 access / refresh token |
| POST | `/api/auth/refresh` | 公开 | 轮换刷新令牌（旧 refresh token 立即失效） |
| POST | `/api/auth/logout` | 登录 | access token 拉黑并吊销 refresh token |
| GET | `/api/auth/me` | 登录 | 当前用户信息 |
| GET / PUT | `/api/user/profile` | 登录 | 查看个人资料（含注册时间）/ 修改昵称（1–50 字符） |
| PUT | `/api/user/password` | 登录 | 修改密码（校验原密码，新密码 6–64 位且不能与原密码相同） |
| GET / POST | `/api/user/addresses` | 登录 | 收货地址列表 / 新增收货地址（最多 20 个，首个自动默认） |
| PUT / DELETE | `/api/user/addresses/{id}` | 登录（仅本人） | 编辑 / 删除收货地址（不存在或非本人返回 404 收货地址不存在） |
| PUT | `/api/user/addresses/{id}/default` | 登录（仅本人） | 设为默认收货地址（同时取消其它默认） |
| GET | `/api/favorites?page=&size=` | 登录 | 我的收藏分页（含商品当前价格、分类、库存、是否在售） |
| POST / DELETE | `/api/favorites/{productId}` | 登录 | 收藏（需在售，重复收藏幂等）/ 取消收藏（幂等） |
| GET | `/api/favorites/{productId}/status` | 登录 | 查询商品是否已收藏 |
| GET | `/api/categories` | 公开 | 分类列表 |
| GET | `/api/products?page=&size=&categoryId=&keyword=&sort=&minPrice=&maxPrice=&inStockOnly=` | 公开 | 在售商品分页；`sort` 支持 `default`/`newest`/`sales_desc`/`price_asc`/`price_desc`，价格为闭区间（≥0），`inStockOnly=true` 仅返回有货商品；返回含 `salesCount` |
| GET | `/api/products/recommendations?keywords=&limit=16` | 公开 | 个性化推荐（按关键词匹配度加权 + 有货优先 + 销量兜底，limit 1–24，不保存关键词） |
| GET | `/api/products/{id}` | 公开 | 在售商品详情 |
| GET | `/api/admin/products?page=&size=&categoryId=&keyword=&status=` | 管理员 | 后台商品分页 |
| POST / GET / PUT | `/api/admin/products`、`/api/admin/products/{id}` | 管理员 | 新增 / 查看 / 编辑商品（单规格） |
| PATCH | `/api/admin/products/{id}/status` | 管理员 | 上下架（`ON_SALE` / `OFF_SHELF`） |
| GET / PUT | `/api/admin/products/{id}/inventory` | 管理员 | 查看 / 调整库存 |
| POST / PUT / DELETE | `/api/admin/categories`、`/api/admin/categories/{id}` | 管理员 | 新增 / 编辑 / 删除分类（分类下有商品时禁止删除） |
| GET / POST / DELETE | `/api/cart`、`/api/cart/items` | 登录 | 查看购物车 / 清空购物车 |
| POST / PUT / DELETE | `/api/cart/items`、`/api/cart/items/{productId}` | 登录 | 加入购物车 / 修改数量 / 移除商品 |
| POST | `/api/orders` | 登录 | 异步下单受理（`items` + 收货人姓名/电话/地址，可选 `Idempotency-Key` 请求头）；校验在售并用 Redis Lua 预扣库存后投递 RabbitMQ，立即返回 `{ orderNo, status: "CREATING" }`；同一 Key 重复提交返回同一受理/订单结果 |
| GET | `/api/orders/submissions/{orderNo}` | 登录（仅本人） | 查询异步下单结果；创建完成后返回 `{ id, orderNo, status }`，失败返回业务错误（如库存不足） |
| GET | `/api/orders?page=&size=&status=` | 登录 | 我的订单分页（含明细与是否已评价） |
| GET | `/api/orders/active-count` | 登录 | 我的未处理订单数量（`PENDING_PAYMENT` / `PAID` / `SHIPPED`，用于头像菜单「我的订单」数字提示） |
| GET | `/api/orders/{id}` | 登录（仅本人） | 订单详情 |
| POST | `/api/orders/{id}/pay` | 登录（仅本人） | 模拟支付，生成 `MOCK` 支付流水；重复支付返回同一流水 |
| POST | `/api/orders/{id}/cancel` | 登录（仅本人） | 取消待支付订单并回补库存；重复取消幂等 |
| POST | `/api/orders/{id}/confirm` | 登录（仅本人） | 已发货订单确认收货 |
| POST | `/api/orders/{orderId}/items/{itemId}/review` | 登录（仅本人） | 已完成订单的单个商品评价（1–5 星 + 文字），每项仅一次 |
| GET | `/api/products/{id}/reviews?page=&size=` | 公开 | 在售商品评价分页 + 平均分/评价数 |
| GET | `/api/admin/orders?page=&size=&status=&keyword=` | 管理员 | 后台订单分页（关键字匹配订单号） |
| GET / POST | `/api/admin/orders/{id}`、`/api/admin/orders/{id}/ship` | 管理员 | 后台订单详情 / 发货（仅已支付订单） |
| GET | `/api/admin/reviews?page=&size=&productId=&rating=&keyword=&replied=` | 管理员 | 后台评价分页；可按商品/评分/回复状态（`replied=true/false`）筛选，关键字匹配评价内容或商家回复内容 |
| PUT | `/api/admin/reviews/{id}/reply` | 管理员 | 发布或编辑商家回复（`content` 去除首尾空白后 1–500 字），返回最新评价视图 |
| DELETE | `/api/admin/reviews/{id}/reply` | 管理员 | 删除商家回复（幂等），返回最新评价视图 |
| GET | `/api/admin/dashboard/overview` | 管理员 | 运营看板聚合：用户/商品/订单/销售额/评价回复/近 7 日趋势/热销 Top 5 |
| GET / POST | `/api/admin/sellers` | 管理员 | 卖家/店铺分页（关键字匹配用户名/昵称）/ 直接创建卖家账号与店铺 |
| GET | `/api/seller-applications/me` | 登录 | 当前账号最近一次开店申请（无申请时为空） |
| POST | `/api/seller-applications` | 登录（非管理员） | 提交开店申请（店铺名称、简介），待管理员审核 |
| GET | `/api/admin/seller-applications?page=&size=&status=&keyword=` | 管理员 | 开店申请分页（状态 / 关键字筛选） |
| POST | `/api/admin/seller-applications/{id}/approve` | 管理员 | 通过开店申请：创建店铺并将申请人升级为 `SELLER` |
| POST | `/api/admin/seller-applications/{id}/reject` | 管理员 | 驳回开店申请（`reviewRemark` 必填）并通知申请人 |
| GET / POST | `/api/seller/products` | 卖家或管理员 | 仅本店铺商品分页 / 新增商品（默认下架，归属当前卖家店铺） |
| GET / PUT | `/api/seller/products/{id}` | 卖家或管理员 | 查看 / 编辑自己店铺商品（跨店铺 404「商品不存在」） |
| PATCH | `/api/seller/products/{id}/status` | 卖家或管理员 | 自己店铺商品上下架（卖家上架直接生效） |
| GET / PUT | `/api/seller/products/{id}/inventory` | 卖家或管理员 | 查看 / 调整自己店铺商品库存 |
| GET | `/api/seller/reviews?page=&size=&productId=&rating=&keyword=&replied=` | 卖家或管理员 | 仅自己店铺商品评价分页与筛选 |
| PUT / DELETE | `/api/seller/reviews/{id}/reply` | 卖家或管理员 | 回复/编辑或删除自己店铺评价的商家回复（跨店铺 404「评价不存在」） |
| GET | `/api/chat/conversations?page=&size=` | 买家（`USER` / `SELLER`） | 我的会话分页（含店铺、商品、最后消息、未读数） |
| POST | `/api/chat/conversations` | 买家（`USER` / `SELLER`） | 按 `productId` 发起或复用会话（商品需在售，不能咨询自己店铺） |
| GET | `/api/chat/conversations/{id}/messages?afterId=&limit=` | 买家（仅本人会话） | 最近/增量消息（默认最近 50 条升序返回，limit 1–100） |
| POST | `/api/chat/conversations/{id}/messages` | 买家（仅本人会话） | 发送消息（1–1000 字，落库后 WebSocket 推送双方） |
| POST | `/api/chat/conversations/{id}/read` | 买家（仅本人会话） | 标记会话已读并清零买家未读、更新对方消息已读时间 |
| GET | `/api/chat/unread-count` | 买家（`USER` / `SELLER`） | 买家未读消息总数 |
| GET | `/api/seller/chat/conversations?page=&size=` | 卖家或管理员 | 本店铺会话分页（含买家、商品、未读数） |
| GET / POST | `/api/seller/chat/conversations/{id}/messages` | 卖家或管理员 | 本店铺会话消息 / 回复买家（跨店铺 404「会话不存在」） |
| POST | `/api/seller/chat/conversations/{id}/read` | 卖家或管理员 | 卖家侧标记已读 |
| GET | `/api/seller/chat/unread-count` | 卖家或管理员 | 本店铺未读消息总数 |
| WS | `/ws`（STOMP） | JWT in CONNECT header | 订阅 `/user/queue/chat` 接收 `MESSAGE` / `READ` 实时事件 |
| GET | `/api/notifications?page=&size=&unreadOnly=` | 登录 | 我的通知分页（可按未读筛选，按时间倒序） |
| GET | `/api/notifications/unread-count` | 登录 | 我的未读通知总数 |
| POST | `/api/notifications/{id}/read` | 登录（仅本人通知） | 单条标为已读（幂等；他人通知 404「通知不存在」） |
| POST | `/api/notifications/read-all` | 登录 | 全部标为已读，返回 `updated` 条数 |
| GET | `/api/site-contents?type=BANNER\|ANNOUNCEMENT\|POPUP` | 公开 | 获取启用且在生效期内的 Banner / 公告 / 弹窗内容 |
| GET | `/api/search/hot?limit=8` | 公开 | 热搜关键词列表（Redis ZSET 按搜索次数倒序，仅返回关键词、不返回次数，不足时静态兜底补齐，limit 1–20） |
| POST | `/api/search/records` | 公开 | 记录一次搜索关键词（1–50 字），对应 Redis 热搜计数 +1 |
| GET / POST | `/api/admin/site-contents` | 管理员 | 运营内容分页（类型/启用状态/关键字）/ 新建内容 |
| GET / PUT / DELETE | `/api/admin/site-contents/{id}` | 管理员 | 内容详情 / 编辑 / 删除 |
| PATCH | `/api/admin/site-contents/{id}/status` | 管理员 | 启用 / 停用内容 |
| GET | `/api/coupons` | 公开（登录后附带已领状态） | 年终活动优惠券列表：返回名称、门槛、优惠金额、领取/使用有效期、`claimed`、`claimState`（不返回发行/已领数量等内部数据） |
| POST | `/api/coupons/{id}/claim` | 登录 | 领取优惠券（每人每券限 1 张；Redis Lua 防超发与限领 + 数据库条件更新/唯一索引兜底） |
| GET | `/api/coupons/mine` | 登录 | 我的优惠券（含 `UNUSED/LOCKED/USED/EXPIRED` 状态、使用时间） |
| GET | `/api/coupons/checkout?amount=` | 登录 | 结算页可用券列表与 `usable` 门槛标记（按可用与优惠金额倒序） |
| GET / POST | `/api/admin/coupons` | 管理员 | 优惠券分页（状态/关键字）/ 新建优惠券 |
| PUT | `/api/admin/coupons/{id}` | 管理员 | 编辑优惠券（发行数量不可小于已领数量，更新后重置库存缓存） |
| PATCH | `/api/admin/coupons/{id}/status` | 管理员 | 启用 / 停用优惠券（`ENABLED` / `DISABLED`） |
| GET | `/api/seckill/activities` | 公开 | 进行中/即将开始/已抢光秒杀活动列表（含商品、原价、秒杀价、每人限购、起止时间与展示状态；不返回总数量、已抢数量与库存） |
| GET | `/api/seckill/activities/{id}` | 公开 | 秒杀活动详情（不返回内部数量） |
| GET / POST | `/api/admin/seckill/activities` | 管理员 | 秒杀活动分页（状态/关键字）/ 新建活动 |
| PUT | `/api/admin/seckill/activities/{id}` | 管理员 | 编辑秒杀活动（已有用户参与时不可更换商品，数量不可小于已抢数量） |
| PATCH | `/api/admin/seckill/activities/{id}/status` | 管理员 | 启用 / 停用秒杀活动（`ENABLED` / `DISABLED`） |
| GET | `/actuator/prometheus` | 公开 | Prometheus 指标（自定义 `flashmall_*` 指标 + JVM/HTTP/Redis/RabbitMQ 指标） |
| GET | `/actuator/metrics`、`/actuator/health` | 公开 | Micrometer 指标查询与健康检查 |

首期建模：每个商品单规格（一个价格、一个库存）；商品图片存 URL 字段，后续可替换为阿里云 OSS；商品新建后默认下架，需要上架后才会出现在公开接口。

## 订单状态与库存规则

```text
待支付 PENDING_PAYMENT ──支付──▶ 已支付 PAID ──后台发货──▶ 已发货 SHIPPED ──确认收货──▶ 已完成 COMPLETED
        │
        ├── 用户取消 / 30 分钟超时未支付（RabbitMQ TTL + 死信队列）──▶ 已取消 CANCELLED
```

- **异步下单（M5）**：`POST /api/orders` 先校验商品存在/在售并按服务端当前价生成快照，随后用 Redis + Lua 按 `productId` 升序一次性预扣全部商品库存（任一不足则整单失败，无部分预扣），再投递持久化消息到 `flashmall.order.create.queue`（开启 correlated publisher confirm + mandatory return，确认 broker 接收与路由后才返回成功）并立即返回 `CREATING`；消费者默认 8 并发、批量拉取消息（`batch-size=20`，最长等待 50ms 凑批）后逐条事务落库、插入订单明细并清理购物车。
- **防超卖兜底**：消费者落库时仍执行数据库条件更新 `UPDATE inventory SET stock = stock - ? WHERE product_id = ? AND stock >= ?`，任一失败整单回滚；落库/消费失败会补偿 Redis 预扣并标记下单失败（释放幂等键），数据库条件更新是最终防超卖底线。
- **取消与回补**：取消时用状态条件更新 `PENDING_PAYMENT -> CANCELLED` 抢占唯一一次取消权，事务内回补 MySQL 库存，提交后（after-commit）再回补 Redis 库存；重复取消、重复超时消息都不会重复回补。
- **下单幂等**：支持 `Idempotency-Key` 请求头（≤64 位字母/数字/下划线/连字符）；首次提交用 Redis `SET NX EX` 占锁并绑定 `orderNo`，处理中重复提交返回同一 `orderNo`，完成后重复提交直接返回原订单；失败会释放幂等键允许重试。
- **读缓存**：商品详情、商品列表、分类列表采用两级 Cache-Aside（Caffeine 本地 L1 + Redis L2）；商品缓存使用全局版本键一次性失效（本机写入立即清本地缓存并更新版本，跨实例通过 200ms 本地版本缓存 TTL 感知），缓存中不存库存（库存每次从 Redis 库存计数读取）；带 TTL 随机抖动、空值短缓存、JVM 内分段锁防击穿；Redis 读异常时降级数据库。后台商品/分类/库存变更同步失效缓存或库存键。
- **限流**：认证接口按客户端 IP、下单接口按登录用户做 Redis 滑动窗口限流（ZSET + Lua，精确统计窗口内请求，避免固定窗口边界突刺），默认 60 次/分钟，超限返回 `429`（`code=42900`）与 `Retry-After`；Redis 异常时限流 fail-open。
- **可观测性**：`/actuator/prometheus` 暴露 HTTP/JVM/Redis/RabbitMQ 指标与自定义指标 `flashmall.cache.requests`、`flashmall.stock.reserve`、`flashmall.orders.submitted`、`flashmall.orders.created`（Prometheus 中为 `flashmall_orders_total`）、`flashmall.ratelimit.rejected` 等。
- 已支付订单首期不支持取消 / 退款；取消仅限待支付订单。
- 支付流水、订单商品名称与价格均为下单/支付时快照，后续商品改价不影响历史订单。
- 评价仅已完成订单可提交，`order_item_id` 唯一约束保证每个订单商品只能评价一次。
- **优惠券（M14）**：全场通用、一单限用一张、每人每券限领一张；状态机 `UNUSED → LOCKED（下单锁定并绑定订单号）→ USED（支付成功核销）`，`LOCKED` 在取消/超时取消或异步落库失败时释放回 `UNUSED`；未使用且超过有效期的券对外展示为 `EXPIRED`。`POST /api/orders` 可选 `userCouponId`，服务端校验归属、状态、有效期与使用门槛（商品金额，不含运费），优惠金额不超过商品金额，订单保存 `originalAmount / discountAmount / totalAmount / couponName` 快照，支付金额为实付金额。
- **秒杀（M15）**：`POST /api/orders` 可选 `seckillId`，一次秒杀订单仅允许对应商品（数量须在每人限购内）；服务端校验活动启停与时间窗，按秒杀价生成订单项快照（`originalAmount` 为秒杀价合计，可继续使用优惠券）。名额预占：Redis Lua 原子扣减 `flashmall:seckill:stock:{activityId}` 并校验 `flashmall:seckill:users:{activityId}` 每人已占数量；数据库 `seckill_activities.claimed_count` 条件递增、`seckill_user_quotas` 条件递增与 `seckill_orders` 记录兜底，失败补偿 Redis 并回滚。异步落库成功关联订单并置 `CONFIRMED`；提交失败、落库失败、用户取消或超时取消时置 `RELEASED` 并返还名额（事务提交后释放 Redis），支付成功名额保持占用；秒杀订单与普通订单共享商品真实库存且不清空购物车。
