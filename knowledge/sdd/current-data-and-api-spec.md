# 当前数据与 API 规格摘要

> 完整接口表/字段见 [`docs/api.md`](../../docs/api.md)；这里是后续开发最常用的契约与状态机速查。最新迁移版本：**V23**。

## 1. 核心数据模型（按领域）

| 领域 | 表 | 关键约束/说明 |
|---|---|---|
| 账号 | `users` | `username` 唯一；`phone` 可空唯一（V13）；`nickname`、`password_hash`、`role`（USER/SELLER/ADMIN）；存量手机号为空 |
| 店铺 | `shops`、`seller_applications` | 店铺名唯一，`seller_user_id` 唯一；`shops` 含 `name`、`description`、`return_address`（V21 默认空）、`status`（公开接口仅返回启用店铺 `id/name/description`）；申请状态 PENDING/APPROVED/REJECTED |
| 商品 | `categories`、`products`、`product_skus`、`inventory` | `products.price`=启用 SKU 最低价；`product_skus`（spec_values JSON、spec_summary、price、stock、image_url、enabled）；`inventory.stock`=启用 SKU 汇总 |
| 购物车 | `cart_items` | 唯一 `(user_id, sku_id)`，同一商品不同 SKU 分行 |
| 订单/支付/售后 | `orders`、`order_sub_orders`、`order_items`、`order_coupons`、`order_returns`、`return_reasons`、`order_outbox`、`payments` | V19 淘式父子订单：`order_sub_orders` 每个父订单按店铺拆分（唯一 `(order_id, shop_id)` 与 `sub_order_no`，含 `shop_id/shop_name/status/original_amount/discount_amount/total_amount/paid_at/shipped_at/received_at/completed_at/cancelled_at`）；订单项唯一 `(order_id, sku_id)`，保存 SKU 名称/价格/小计快照与 `sub_order_id`；`order_coupons`（V14）每单多券快照唯一 `(order_id, user_coupon_id)`；订单保留 `original_amount/discount_amount/user_coupon_id/coupon_name(320)/total_amount` 与秒杀快照兼容；支付每单唯一；V20 新增 `order_returns`（退货单号、订单/子单/店铺/买家/订单项/商品快照、`quantity/refund_amount`、状态、原因/说明/拒绝原因、退货物流、`points_deducted` 与节点时间，索引 `(user_id,created_at)`/`(shop_id,status,created_at)`/`(order_id)`/`(order_item_id)`）；V23 `order_sub_orders` 新增 `logistics_company/logistics_no`（默认空字符串）；V21 `order_returns` 增 `return_type`（默认 `RETURN_REFUND`）/`return_address`/`auto_closed`/`evidence_images`，新表 `return_reasons`（`label` 唯一、`sort_order`、`enabled`，6 条默认原因）；V22 新表 `order_outbox`（`order_no` 唯一、`payload`、`status PENDING/SENDING/SENT/DEAD`、`attempts`、`next_retry_at`、`last_error`、`sent_at`）；`orders/order_sub_orders.refunded_amount` 与 `order_items.refunded_quantity` 默认 0 |
| 评价/收藏/地址 | `reviews`、`product_favorites`、`user_addresses` | 评价按 `order_item_id` 唯一并支持商家回复；收藏按 `(user_id, product_id)` 唯一，收藏分页返回 `salesCount` 供销量档位展示；地址每用户最多 20 逻辑 |
| 优惠券 | `coupons`、`user_coupons` | 用户券状态 UNUSED/LOCKED/USED/EXPIRED；V18 唯一键 `(user_id, coupon_id, claim_token)`，领券中心固定 `claim_token='CLAIM'` 仍每人每券限 1 张，积分兑换 `claim_token=NULL` 可持有多张相同优惠券；`coupons` 含 `scope_type/scope_id/stackable/exclude_seckill`（V14 默认 ALL/null/0/0）；订单保存逐张券快照 |
| 积分 | `points_accounts`、`points_ledger`、`points_checkins`、`points_rewards`、`points_redemptions`、`points_rules` | V16 账户每用户一条非负余额/累计；流水只追加唯一 `(user_id,biz_type,biz_id)`；签到唯一 `(user_id,checkin_date)`；V17 `points_rewards`（`COUPON`/`PRODUCT`、`coupon_id`/`product_id` 外键、成本/库存/周期次数 `per_user_limit`/排序/状态）、`points_redemptions` 兑换快照/收货信息/状态、`points_rules` 单行 `id=1`；V18 `points_rewards.limit_period`（`NONE`/`DAILY`/`WEEKLY`，默认 `DAILY`）与 `points_redemptions(user_id,reward_id,created_at)` 索引 |
| 秒杀 | `seckill_activities`、`seckill_user_quotas`、`seckill_orders` | 活动绑定 `product_id + sku_id`；配额活动+用户唯一；秒杀单号唯一，状态 RESERVED/CONFIRMED/RELEASED |
| 聊天/通知/内容 | `chat_conversations`、`chat_messages`、`notifications`、`site_contents` | 会话买家+店铺+商品唯一；消息落库后 WS 推送；通知按用户读/未读；内容分 BANNER/ANNOUNCEMENT/POPUP |

## 2. API 分组速查

| 分组 | 主要路径 | 权限/备注 |
|---|---|---|
| 认证 | `POST /api/auth/sms-code`、`POST /api/auth/password-reset/sms-code`、`POST /api/auth/password-reset`、`POST /api/auth/register`、`POST /api/auth/login`、`POST /api/auth/refresh`、`POST /api/auth/logout`、`GET /api/auth/me` | 前六个公开（认证接口共用按 IP 限流）；注册 `{username, phone, smsCode, password, nickname?}`；登录 `{username: 账号或手机号, password}`；找回密码验证码仅向已注册手机号发送（未注册 404），重置 `{phone, smsCode, newPassword}` 校验新密码 6–64 位且不能与原密码相同 |
| 用户中心 | `GET/PUT /api/user/profile`、`PUT /api/user/password`、`/api/user/addresses/**`、`/api/favorites/**`、`/api/seller-applications/**` | 登录本人；资料返回账号、手机号、昵称、角色、注册时间；收藏分页返回商品 `stock/onSale/salesCount` 供销量档位展示 |
| 公开商品与店铺 | `GET /api/categories`、`GET /api/products`（支持 `categoryId`/`shopId`/`keyword`/`sort`/价格区间/`inStockOnly`）、`GET /api/products/recommendations`、`GET /api/products/{id}`、`GET /api/products/{id}/reviews`、`GET /api/shops?keyword=`、`GET /api/shops/{id}` | 仅返回 ON_SALE 商品与启用 SKU；`shopId` 只返回该店铺在售商品且列表缓存 key 含 `shopId`；`/api/shops` 与 `/api/shops/{id}` 返回启用店铺 `id/name/description/productCount`（列表按在售数倒序，keyword 匹配名称/简介），不存在/非启用 404「店铺不存在」；不泄露内部运营数字 |
| 购物车 | `GET /api/cart`、`POST /api/cart/items`、`PUT/DELETE /api/cart/items/{skuId}`、`DELETE /api/cart` | 加购 `{productId, skuId?, quantity}`；旧路径按 productId 回退兼容 |
| 订单与支付 | `POST /api/orders`、`GET /api/orders/submissions/{orderNo}`、`GET /api/orders`、`GET /api/orders/active-count`、`GET /api/orders/{id}`、`POST /api/orders/{id}/pay`、`POST /api/orders/{id}/cancel`、`POST /api/orders/{orderId}/sub-orders/{subOrderId}/confirm`、`POST /api/orders/{id}/items/{itemId}/review` | 仅本人；下单可带 `Idempotency-Key`、`shopCoupons[{shopId, userCouponIds[]}]`（按店铺选券，每店≤3 张，同券不可跨店；旧 `userCouponId/userCouponIds` 仅兼容单店铺订单）、`seckillId`；items 支持 `skuId`；订单返回 `coupons[]` 逐张券快照与 `subOrders[]` 店铺发货单（订单项含 `subOrderId/subOrderNo/shopName/subOrderStatus`）；每店优惠直接写入对应子单（旧消息回退按原价比例最大余数法）；买家按子单确认收货，全部子单完成后父订单完成；评价按商品所属子单完成判断 |
| 退货/售后 | `POST /api/orders/{orderId}/items/{itemId}/returns`、`GET /api/returns/reasons`（公开）、`GET /api/returns`、`GET /api/returns/{id}`、`POST /api/returns/{id}/cancel`、`POST /api/returns/{id}/ship`、`POST /api/uploads/returns`、`GET /api/uploads/evidence/**`（公开） | 买家接口仅 `USER/SELLER` 本人（管理员 403），跨买家 404；`returnType` 缺省 `RETURN_REFUND`（子单 `SHIPPED/COMPLETED` 申请，按数量部分退，`PENDING_REVIEW` 占用可退数量；审核→`APPROVED`→买家填物流 `RETURNING`→卖家确认 `COMPLETED`）或 `REFUND_ONLY`（仅未发货子单 `PAID`，卖家同意即直接退款并 `COMPLETED`，无需物流，已发货同意 409）；原因须为启用中的 `return_reasons`，`evidenceImages` ≤3 张本地凭证 URL；退货退款申请快照店铺 `return_address`；退款按商品实付（订单项小计-子单优惠按原价比例最大余数分摊）计算并尾差校准；`PENDING_REVIEW`/`APPROVED` 可撤销；仅退款退完子单全部商品数量则子单 `CANCELLED`（父订单全部子单取消则 `CANCELLED`）；上传 `multipart file` JPG/PNG/WEBP/GIF ≤5MB 存 `${UPLOAD_DIR}/evidence/` |
| 优惠券 | `GET /api/coupons`、`POST /api/coupons/{id}/claim`、`GET /api/coupons/mine`、`GET /api/coupons/checkout?amount=`、`POST /api/coupons/checkout/preview` | 领券中心每人每券限领 1 张（仅检查 `claim_token='CLAIM'`，积分兑换的同款券不影响领券列表已领取状态与领取资格，但我的优惠券可同时存在多张同款）；公开不返回发行/已领数字；公开/用户券返回 `scopeType/scopeId/scopeName/stackable/excludeSeckill`；预览与下单共用商品/SKU/秒杀/配额/库存校验，按 `shopCoupons` 每店独立评估/叠加/封顶并返回 `shopGroups[]`（每店 `originalAmount/discountAmount/payableAmount/coupons[]/appliedCoupons[]/selectedUserCouponIds`，`SHOP` 券仅展示到所属店；旧 `selectedUserCouponIds` 仅兼容单店；同券跨店/多店旧整单参数 400）；`appliedCoupons[]` 含 `shopId/shopName`；管理端 `PUT /api/admin/coupons/{id}` 对已领取券锁定范围/叠加/排除秒杀字段 |
| 积分 | `GET /api/points/overview`、`GET /api/points/ledger?page=&size=`、`POST /api/points/checkin`、`POST /api/points/game/spin`、`GET /api/points/rewards`、`POST /api/points/redemptions`、`GET /api/points/redemptions?page=&size=`、`POST /api/points/redemptions/{id}/confirm` | 仅 USER/SELLER（管理员 403）；概览含余额/累计/返分比例/签到周期/转盘次数与奖池（规则来自 DB 覆盖或 `POINTS_*`）；奖励返回 `limitPeriod`、`periodRedeemedCount`、`limitReached`（按 `Asia/Shanghai` 自然日/周一起算自然周），列表将 `limitReached=true` 的奖励排在最后（同组保持 `sortOrder`/`id`）；签到/抽奖/兑换返回奖励与最新 overview；重复签到/次数用完/积分不足/周期限次用完/库存不足返回 409；兑换同款券不检查是否已拥有，可持有多张；实物兑换需地址簿地址或完整收货信息；确认收货仅本人 `SHIPPED` 可转 `RECEIVED` 一次，非本人 404、状态不符/重复 409 |
| 秒杀 | `GET /api/seckill/activities`、`GET /api/seckill/activities/{id}` | 公开视图含 skuId/skuName、秒杀价、原价、限购、时间、状态；不含总量/已抢/库存 |
| 聊天 | `/api/chat/conversations/**`、`/api/chat/unread-count`、WS `/ws` | USER/SELLER；STOMP JWT 放在 CONNECT header；买家/卖家按会话归属隔离 |
| 通知/内容/搜索 | `/api/notifications/**`、`GET /api/site-contents?type=`、`/api/search/hot`、`POST /api/search/records` | 通知仅本人；内容/热搜公开；热搜不返回次数 |
| 卖家 | `/api/seller/products/**`、`/api/seller/orders`、`POST /api/seller/orders/{id}/ship`（可选请求体 `{logisticsCompany, logisticsNo}`，提供时均必填 ≤100 字并保存展示；省略兼容旧调用）、`/api/seller/orders/stats`、`GET/PUT /api/seller/shop`、`/api/seller/returns`、`/api/seller/returns/{id}`、`POST /api/seller/returns/{id}/approve|reject|receive`、`/api/seller/reviews/**`、`/api/seller/chat/**`、`GET /api/seller/chat/unread-count` | 仅 SELLER；按当前卖家店铺隔离；商品支持 `skus[]` 与 `PUT .../skus/{skuId}/inventory`；订单为 `order_sub_orders` 发货单分页（`id` 为子单 ID，返回 `subOrderNo/orderId/orderNo/status/originalAmount/discountAmount/ownAmount/refundedAmount/netAmount/ownQuantity/`商品项 `refundedQuantity/shippableQuantity`/买家收货人电话地址/节点时间/本店 items；`keyword` 匹配发货单号、父订单号或本店商品名称）；`POST /{id}/ship` 仅本店 `PAID` 且有剩余可发数量子单可发（已全额退款 409「该发货单已全额退款，无需发货」），跨店/不存在 404「发货单不存在」；统计返回发货单状态计数、净销售额（累计/今日实收扣除已退款，已全额退款取消子单不计入）、`refundAmount` 与 `refundRate`；`/api/seller/shop` 查看/更新 `returnAddress`（≤255）；售后仅本店（跨店 404），`approve` 对退货退款 `PENDING_REVIEW → APPROVED`、对仅退款直接完成退款 `COMPLETED`（已发货 409），`receive` `RETURNING → COMPLETED`（重复幂等，非法状态 409），完成退款回补库存、回退销量、扣回积分 |
| 平台管理 | `/api/admin/products/**`、`/api/admin/categories/**`、`/api/admin/orders/**`、`/api/admin/returns`、`/api/admin/returns/{id}`、`/api/admin/return-reasons`、`PUT /api/admin/return-reasons/{id}`、`/api/admin/reviews/**`、`/api/admin/sellers/**`、`/api/admin/seller-applications/**`、`/api/admin/site-contents/**`、`/api/admin/coupons/**`、`/api/admin/seckill/activities/**`、`/api/admin/points/**`、`/api/admin/dashboard/overview` | 仅 ADMIN；`/api/admin/products` 新建商品归入平台默认卖家店铺；订单接口只读（返回 `subOrders[]` 店铺发货进度；`POST /api/admin/orders/{id}/ship` 固定 403「商城订单由卖家负责发货，管理员仅管理积分兑换奖品发货」）；售后接口只读分页（支持 `shopId`/状态/关键字筛选）/详情（含 `returnType/returnAddress/autoClosed/evidenceImages`），无处理操作；`/api/admin/return-reasons` 维护原因 `label/sortOrder/enabled`；积分管理含规则 GET/PUT、奖励分页/新建/编辑/启停、兑换记录分页/奖品发货、手动调账；含商品 SKU/库存/秒杀活动管理与看板（看板含退货/退款/退货率/近 7 日退款趋势） |
| 健康/监控 | `/api/health`、`/actuator/health`、`/actuator/metrics`、`/actuator/prometheus` | 公开 |

## 3. 请求/响应通用约定

- 请求/响应 JSON；时间 ISO-8601 本地时间（`Asia/Shanghai`）；金额 `BigDecimal` 两位小数；分页 `{records,total,page,size}`，`page≥1, size 1..100`。
- 统一响应 `{code,message,data}`；错误码：`40000` 参数/校验、`40100` 未登录/凭证错误、`40300` 无权限、`40400` 不存在、`40900` 冲突、`42900` 限流、`50000` 内部、`50300` 依赖不可用。
- 校验错误由 Bean Validation 返回具体中文 `message`；业务异常用自然中文与“请”；前端用 `getErrorMessage(error, fallback)` 展示。
- 新增字段优先追加且可选，保证旧客户端/旧测试/缓存反序列化兼容；旧字段保持语义（如登录 `username` 现在可传手机号）。

## 4. 关键状态机

```text
父订单：PENDING_PAYMENT ─支付→ PAID ─全部子单已发货/已完成→ SHIPPED ─全部子单已完成→ COMPLETED
                      └─用户取消/30分钟超时→ CANCELLED（全部子单同步 CANCELLED）
子订单：PENDING_PAYMENT ─支付→ PAID ─卖家发货→ SHIPPED ─买家按店铺确认收货→ COMPLETED

用户券：UNUSED ─下单锁定→ LOCKED ─支付→ USED
                 └─取消/超时/落库失败→ UNUSED（过期展示 EXPIRED）

秒杀购买记录：RESERVED ─订单落库关联→ CONFIRMED
                      └─提交/落库失败/取消/超时→ RELEASED

卖家申请：PENDING ─通过→ APPROVED / ─驳回→ REJECTED

积分兑换：COUPON ─兑换成功→ COMPLETED（用户券 UNUSED）
          PRODUCT ─兑换成功→ PENDING_SHIPMENT ─后台发货→ SHIPPED ─买家确认收货→ RECEIVED（已完成）

退货退款（RETURN_REFUND）：
  PENDING_REVIEW ─卖家同意→ APPROVED ─买家填退货物流→ RETURNING ─卖家确认收货退款→ COMPLETED
                 ├─卖家拒绝→ REJECTED        └─买家撤销→ CANCELLED
                 ├─买家撤销→ CANCELLED
                 └─超时自动关闭(autoClosed=true)→ CANCELLED
  RETURNING ─超过收货超时自动确认→ COMPLETED
仅退款（REFUND_ONLY，仅未发货 PAID 子单）：
  PENDING_REVIEW ─卖家同意→ COMPLETED（直接退款，子单全退则子单/父订单 CANCELLED）
                 ├─卖家拒绝→ REJECTED
                 ├─买家撤销/超时自动关闭→ CANCELLED

下单 Outbox：PENDING ─投递成功→ SENT；PENDING ─失败→ PENDING（指数退避重试）；达到最大次数 → DEAD（补偿库存/券/秒杀并标记失败）
```

## 5. 关键实现契约（改代码前核对）

- **库存 Redis 键**：SKU 库存 `flashmall:sku:stock:{skuId}`；秒杀名额 `flashmall:seckill:stock:{activityId}`、`flashmall:seckill:users:{activityId}`；券库存 `flashmall:coupon:stock:{couponId}` / 已领集合。键名属于内部契约，改前缀需同步清理/迁移策略与测试。
- **数据库兜底 SQL**：SKU 扣减 `UPDATE product_skus SET stock=stock-? WHERE id=? AND enabled=1 AND stock>=?`；汇总同步 `inventory.stock = SUM(enabled SKU stock)`；秒杀配额条件更新与用户配额条件更新；券发放/锁定/释放/核销条件更新 + 唯一索引。
- **异步下单消息**：`OrderCreateMessage` 携带订单号、用户、SKU 明细快照（productId/skuId/productName/skuName/imageUrl/unitPrice/quantity/subtotal/shopId/shopName）、金额、券快照（`couponName`/`userCouponId` 兼容汇总 + `coupons[]` 逐张明细）、秒杀信息、收货信息、幂等键；`OrderPersistenceService` 按店铺拆出 `order_sub_orders` 并用最大余数法分摊订单优惠，回写 `order_items.sub_order_id`（旧消息缺店铺字段时回查商品/店铺兜底）；失败消费需补偿 Redis 库存并释放所有券/秒杀名额。
- **积分契约**：`PointsService` 所有写操作先 `INSERT ... ON DUPLICATE KEY UPDATE user_id=user_id` 确保账户行存在，再 `SELECT ... FOR UPDATE` 锁账户行；流水 `change_amount` 正为赚取/负为消耗、`balance_after` 记录变动后余额，唯一 `(user_id,biz_type,biz_id)` 幂等；支付返分由 `PaymentService` 支付事务内调用 `awardOrderPaid`（`biz_type=ORDER_REWARD`，`biz_id=orderId`，实付×每元积分向下取整）；签到 `biz_type=CHECKIN`、`biz_id=yyyy-MM-dd`（周期列表循环）；转盘 `biz_type=GAME_SPIN`、`biz_id=yyyy-MM-dd-序号`（锁读取当日流水 + 唯一键防并发超抽）；`PointsRuleService` 读取 `points_rules(id=1)`，有效时覆盖 `PointsProperties` 默认值，保存即生效。`PointsMallService.redeem` 同事务内锁账户 → 校验启用/当前周期兑换次数（`NONE`/`DAILY`/`WEEKLY`，`perUserLimit` 为周期次数，按 `Asia/Shanghai` 当天 00:00 或周一 00:00 起计数）/余额/目标（券有效即可，不校验是否已拥有；实物地址属于本人或完整收货信息与电话格式）→ `PointsRewardMapper.consumeStock` 条件原子扣减库存 → 写 `points_redemptions` → 券奖励 `incrementClaimed` + 创建 `UNUSED` 用户券（`claim_token=NULL`，可多张同款）+ 提交后删除券库存 Redis 键，实物默认 `PENDING_SHIPMENT` → 扣积分写 `POINTS_EXCHANGE` 流水（`biz_id=redemptionId`）。`PointsMallService` 另提供 `confirmReceipt`（仅本人 `SHIPPED` 条件更新为 `RECEIVED` 并记录 `updated_at`）与 `rewards` 排序（`limitReached=true` 稳定排最后）；`PointsAdminService` 负责奖励/记录/发货（`PENDING_SHIPMENT → SHIPPED` 条件更新）与调账，`PointsService.adjustByAdmin` 写 `ADMIN_ADJUST` 流水（`biz_id=UUID`）。
- **孤儿预留对账**：`StaleReservationReconciler`（`flashmall.reconcile` 配置：`enabled`/`staleAfter=30m`/`batchSize=100`/`fixedDelayMs=300000`/`initialDelayMs=60000`）定时扫描 `user_coupons(LOCKED, order_id NULL, updated_at < cutoff)` 与 `seckill_orders(RESERVED, order_id NULL, updated_at < cutoff)`；仅当 `locked_order_no`/`order_no` 在 `orders` 查询不到时释放，并检查 Redis `CreateOrderState`（`QUEUED` 标记失败「订单创建超时，请重新下单」并释放 `idempotencyKey/idempotencyToken` 对应幂等键）；`OrderSubmissionService` 在入口提前 `initSubmission` 保存幂等键/token。指标 `flashmall.reconcile.runs{result}`、`flashmall.reconcile.released{type}`。
- **优惠券评估契约与状态隔离**：`CheckoutLineResolver` 统一校验商品存在/在售、SKU 归属与启用、自有店铺禁购、秒杀活动/规格/每人限购/用户剩余配额（`SeckillService.assertUserQuota`）、SKU 当前库存与数量，并统一秒杀价与行小计；`CouponService.previewCheckout` 与 `OrderSubmissionService` 共用它，试算不预占；随后 `CouponService` 用 `OrderItemContext(productId, categoryId, shopId, amount)` 计算每张券 `eligibleAmount` 与 `estimatedDiscount=min(discountAmount, eligibleAmount)`（秒杀单按秒杀价；`excludeSeckill` 券在秒杀单不可用）；各券独立门槛、不扣其他券；多券按用户券 ID 升序依次受剩余商品金额封顶；`stackable=false` 不可与其他券同用，可叠加券最多 3 张；V14 增加 `order_coupons` 存储逐张抵扣，V15 将 `orders.coupon_name` 扩为 320 兼容 3 个长券名；已领取券（`claimed_count > 0`）锁定范围/叠加/排除秒杀字段；V18 起领券中心 `listCampaign` 与 `claim` 只统计 `claim_token='CLAIM'` 的记录，积分兑换同款券不阻止活动券领取；`user_coupons` 唯一键 `(user_id,coupon_id,claim_token)` 允许同款多张（积分兑换 NULL）。
- **退货退款契约（V20）**：`com.flashmall.aftersale` 模块；`OrderReturnService` 申请/确认收货按 `orders → order_items → order_returns` 顺序 `SELECT ... FOR UPDATE` 串行化同一订单的并发申请与退款，退货查询使用当前读防 MySQL REPEATABLE READ 快照导致超退或重复扣分；`PENDING_REVIEW/APPROVED/RETURNING/COMPLETED` 占用可退数量、`REJECTED/CANCELLED` 释放；退款金额=`订单项小计 - 子单优惠按原价比例最大余数分摊（分到分）`，部分数量=`实付×数量/购买数量` HALF_UP 到分，退完全部数量时最后一次取剩余未退实付校准尾差；完成退款时累计 `orders/order_sub_orders.refunded_amount` 与 `order_items.refunded_quantity`，回补 SKU 库存 + `inventory` 汇总 + Redis、`products.sales_count` 回退不低于 0、刷新商品缓存版本；积分按订单原 `ORDER_REWARD` 返分 × 累计退款金额 / 订单实付 向下取整（不超过已返积分）计算目标扣回，减去该订单已记录的 `points_deducted`，余额不足时扣至 0，写 `ORDER_REFUND` 流水（`biz_id=退货单 ID`，每退货单最多一条）；优惠券不返还；退货退款不改变订单/子单主状态，仅退款退完子单全部商品数量时子单 `CANCELLED` 并在全部子单取消时父订单 `CANCELLED`（`cancelReason=订单商品已全部退款`）。列表查询 `OrderQueryService` 返回 `refundedAmount/refundedQuantity/returnableQuantity`。
- **正向物流与自动确认收货契约（V23）**：`SellerOrderController.ship` 接受可选 `@Valid ShipOrderRequest`（`logisticsCompany/logisticsNo` 均 `@NotBlank`、≤100 字；无 body 兼容旧调用），`SellerOrderService.ship` 写入子单物流字段，发货通知携带物流信息；`OrderQueryService`/`SellerOrderService` 视图均返回 `logisticsCompany/logisticsNo`。`OrderAutoConfirmService.autoConfirmOverdueSubOrders(cutoff)` 查询 `SHIPPED` 且 `shipped_at <= cutoff` 的子单并逐单调用 `OrderService.autoConfirmSubOrder`（条件更新 `COMPLETED` + `receivedAt/completedAt`，同步父订单，父订单完成通知 `ORDER_COMPLETED`）；`OrderAutoConfirmScheduler` 按 `flashmall.order.auto-confirm-*` 定时执行（默认 7 天/10 分钟，E2E Profile 关闭）。
- **找回密码契约（V23）**：`SmsCodeService` 增加独立找回验证码键 `flashmall:auth:sms:reset:code:{phone}`/冷却键（60 秒），`sendPasswordResetCode` 仅允许已注册手机号（404「该手机号尚未注册，请核对手机号或先注册账号」）；`AuthService.resetPassword` 先校验用户存在与新密码不等于原密码（BCrypt matches），再校验并消耗验证码，更新密码哈希与 `updated_at`；两个接口加入 `SecurityConfig` permitAll 与 `RateLimitFilter` 认证限流桶。
- **售后增强契约（V21）**：`OrderReturnService` 增加 `returnType`（`RETURN_REFUND`/`REFUND_ONLY`）、`evidenceImages`（≤3，匹配 `/api/uploads/evidence/{uuid}.{ext}`）、`returnAddress` 快照（取 `shops.return_address`）；`return_reasons` 启用原因校验并快照 `reason` 文字；`REFUND_ONLY` 仅 `PAID` 子单可申请，`approve` 校验子单仍为 `PAID` 否则 409 并在同事务调用退款完成逻辑；完成退款后若子单所有订单项 `refunded_quantity >= quantity` 则子单置 `CANCELLED` 并尝试同步父订单取消；`SellerOrderService.ship` 拒绝已无剩余可发数量的发货单（409「该发货单已全额退款，无需发货」）；超时方法 `closeExpiredPendingReviews()` 与 `autoReceiveOverdueReturns()` 由 `ReturnTimeoutScheduler` 定时调用（`flashmall.returns.*`：`enabled/reviewTimeout/receiveTimeout/fixedDelayMs/initialDelayMs`）；指标 `flashmall.returns.events{action,type}`、`flashmall.returns.refunded_amount{type}`。
- **上传与存储（V21）**：`UploadController` + `EvidenceStorageService`（`flashmall.upload.dir`/`max-size-bytes`，multer 校验 JPG/PNG/WEBP/GIF 与实际类型，随机 UUID 文件名）+ `WebMvcConfig` 将 `/api/uploads/evidence/**` 映射到 `${dir}/evidence/` 且公开 GET；`POST /api/uploads/returns` 仅 `USER/SELLER`。
- **下单 Outbox（V22）**：`OrderOutboxService` 在同一事务/受理阶段写入 `order_outbox(PENDING)`，提交后立即 `dispatchNow`（`SENDING → SENT`，失败更新 `attempts/last_error/next_retry_at`）；`OrderOutboxDispatcher` 定时扫描到期 `PENDING` 与超时 `SENDING`（恢复 `PENDING`），指数退避（`base × 2^(attempts-1)`，封顶 300 秒）；达到 `outboxMaxAttempts` 置 `DEAD` 并补偿 Redis 库存、释放券/秒杀名额、标记提交失败「下单服务繁忙，请稍后重新下单」与释放幂等键；指标 `flashmall.order.outbox{result}`；`StaleReservationReconciler` 跳过存在 `PENDING/SENDING` outbox 的订单号。
- **看板与统计（V21）**：`AdminDashboardService` 新增 `todayReturnApplications/pendingReturns/completedReturns/totalRefundAmount/todayRefundAmount/returnRate/refundTrend[]`（退货率=有已完成售后的订单数/已支付订单数）；`SellerOrderService.stats` 改为净销售额并新增 `refundAmount/refundRate`；管理员订单/售后视图含退款与售后字段。
- **测试与 E2E Profile**：`application-e2e.yml` 将认证/下单限流提至 1000/分钟并关闭 `flashmall.reconcile.enabled` 与 `flashmall.returns.enabled`；Surefire `forkCount=4`（父 POM `test.forkCount`）并行测试类。
- **缓存键与失效**：商品缓存通过全局版本键一次性失效；SKU 结构/价格/状态/上下架改动必须 bump 版本；库存变化只更新 Redis 供读取时合并；缓存反序列化兼容旧格式（缺 `skus` 视为未命中）。
- **幂等与并发**：`Idempotency-Key` Redis 状态机；取消/支付等状态迁移用条件 SQL 抢占；MQ 消费者按批并发但每单事务独立；重复消息/重复支付/重复取消幂等。
- **验证码与令牌**：注册验证码 Redis 键 `flashmall:auth:sms:register:code:{phone}`（5 分钟）、冷却 `...:cooldown:{phone}`（60 秒）；refresh token 一次性轮换，access 黑名单；这些键无持久化要求，Redis 重启后需重新获取/登录。
