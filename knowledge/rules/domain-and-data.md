# 领域与数据规则

> 接口全量契约见 [`docs/api.md`](../../docs/api.md)；实现以代码与测试为准。本文件记录改功能时最容易踩坑的领域不变量。

## 数据表与迁移（V1–V23）

- 用户与权限：`users`（`username` 唯一、`phone` 可空唯一、`nickname`、`role`、`password_hash`）；V13 新增 `phone`。
- 商品：`categories`、`shops`、`products`（`category_id`、`shop_id`、`price`=启用 SKU 最低价、`status`、`sales_count`）、`product_skus`（V12：`spec_values` JSON 文本、`spec_summary`、`price`、`stock`、`image_url`、`enabled`）、`inventory`（`stock`=启用 SKU 汇总）。
- 交易：`cart_items`（唯一 `(user_id, sku_id)`）、`orders`（保留 `original_amount/discount_amount/user_coupon_id/total_amount` 兼容字段；`coupon_name` 在 V15 扩为 `VARCHAR(320)`，容纳最多 3 个 100 字券名拼接；V20 `refunded_amount` 默认 0）、`order_sub_orders`（V19：每个父订单按店铺拆分的独立发货单，唯一 `(order_id, shop_id)` 与 `sub_order_no`；含 `shop_id/shop_name/status/original_amount/discount_amount/total_amount/refunded_amount/paid_at/shipped_at/received_at/completed_at/cancelled_at`；V23 新增 `logistics_company`、`logistics_no` 默认空字符串）、`order_items`（唯一 `(order_id, sku_id)`，保存 `product_id/sku_id/product_name/sku_name/unit_price/quantity/refunded_quantity/subtotal` 快照与 V19 `sub_order_id` 外键）、`order_coupons`（V14：每单多券快照，唯一 `(order_id, user_coupon_id)`，含 `coupon_id/coupon_name/discount_amount`）、`order_returns`（V20 退货单：`return_no`、订单/子单/店铺/买家/订单项/商品快照、`quantity`、`refund_amount`、状态 `PENDING_REVIEW/APPROVED/RETURNING/COMPLETED/REJECTED/CANCELLED`、`reason/description/reject_reason`、`return_logistics_company/return_logistics_no`、`points_deducted` 与 `reviewed_at/rejected_at/returned_at/completed_at/cancelled_at`，索引 `(user_id,created_at)`/`(shop_id,status,created_at)`/`(order_id)`/`(order_item_id)`；V21 新增 `return_type`（默认 `RETURN_REFUND`，可选 `REFUND_ONLY`）、`return_address`、`auto_closed`、`evidence_images` 换行分隔 URL）、`shops.return_address`（V21）、`return_reasons`（V21：`label` 唯一 ≤100、`sort_order`、`enabled`，初始 6 条）、`order_outbox`（V22：`order_no` 唯一、`payload` LONGTEXT、`status` `PENDING/SENDING/SENT/DEAD`、`attempts`、`next_retry_at`、`last_error`、`sent_at`，索引 `(status,next_retry_at)`）、`payments`、`reviews`（订单项唯一，含商家回复字段）。
- 营销：`coupons`（V14 新增 `scope_type/scope_id/stackable/exclude_seckill`，默认 `ALL/null/0/0`）、`user_coupons`（V18 唯一键 `(user_id, coupon_id, claim_token)`：`claim_token` 可空，领券中心写入 `'CLAIM'` 限领 1 张，积分兑换为 NULL 可持有多张同款；状态 `UNUSED/LOCKED/USED/EXPIRED`）；`seckill_activities`（绑定 `product_id + sku_id`、`seckill_price/total_quantity/claimed_count/per_user_limit`）、`seckill_user_quotas`、`seckill_orders`（`RESERVED/CONFIRMED/RELEASED`）。
- 积分（V16/V17）：`points_accounts`（`user_id` 主键、`balance/total_earned/total_spent` 非负）、`points_ledger`（只追加：`change_amount` 正负、`balance_after`、`biz_type`、`biz_id`、`description`，唯一 `(user_id,biz_type,biz_id)` 幂等）、`points_checkins`（`checkin_date`、`streak_days`、`points`，唯一 `(user_id,checkin_date)`）；V17 新增 `points_rewards`（`reward_type` `COUPON`/`PRODUCT`、`coupon_id`/`product_id` 外键、`points_cost`、`stock`、`exchanged_count`、`per_user_limit`（V18 起为周期内次数）、`limit_period`（V18：`NONE`/`DAILY`/`WEEKLY`，默认 `DAILY`）、`sort_order`、`status`）、`points_redemptions`（用户/奖励快照、状态 `COMPLETED`/`PENDING_SHIPMENT`/`SHIPPED`、收货信息、`shipped_at`；V18 增加 `(user_id, reward_id, created_at)` 索引）、`points_rules`（单行 `id=1` 覆盖规则，`updated_by` 管理员外键）。
- 互动与运营：`product_favorites`、`user_addresses`、`chat_conversations`（买家+店铺+商品唯一）、`chat_messages`、`notifications`、`site_contents`、`seller_applications`。
- 迁移历史摘要：V1 基础表→V2 交易→V3 用户中心→V4 销量→V5 评价回复→V6 店铺/聊天→V7 通知/内容→V8 开店申请→V9 优惠券→V10 年终活动→V11 秒杀→V12 SKU→V13 手机号→V14 优惠券范围/叠加与订单券快照→V15 扩宽 `orders.coupon_name`→V16 积分系统→V17 积分兑换奖励/兑换记录/积分规则→V18 同款券多张（`user_coupons.claim_token`）与兑换周期限次（`points_rewards.limit_period`）→V19 淘式父子订单（`order_sub_orders` 与 `order_items.sub_order_id`，历史订单按商品当前店铺回填子单）→V20 退货退款（`order_returns`、`orders/order_sub_orders.refunded_amount`、`order_items.refunded_quantity`）→V21 售后增强（`order_returns.return_type/return_address/auto_closed/evidence_images`、`shops.return_address`、`return_reasons` 初始化 6 条原因）→V22 下单 Outbox（`order_outbox`）→V23 正向发货物流（`order_sub_orders.logistics_company/logistics_no`）。

## 账号、手机号与权限

- 注册必填：账号 `username`（3-30 位字母/数字/下划线）、手机号（`1[3-9]\d{9}`）、6 位验证码、密码（6-64）；昵称选填（默认同账号）。
- 验证码：`POST /api/auth/sms-code`，Redis 存 5 分钟、60 秒重发冷却、注册成功一次性消耗；**当前演示环境固定为 `111111`**（`MOCK_SMS_CODE`，不接真实短信）。
- 账号/手机号交叉唯一：账号不得等于任何已有手机号，手机号不得等于任何已有账号；管理员新建卖家账号同样检查。登录时先按账号查找、未命中再按手机号查找，再校验密码。
- 存量账号 `phone=NULL`，仍可账号登录；目前未提供老账号绑定手机号功能。
- 登录返回 Access Token（30m）+ Refresh Token（7d，一次性轮换，Redis 存储）；退出登录拉黑 access token 并吊销 refresh token。
- 密码修改需校验原密码，新密码不能与原密码相同；成功后强制重新登录。
- 找回密码：`POST /api/auth/password-reset/sms-code` 仅对已注册手机号发送独立验证码（Redis 键 `flashmall:auth:sms:reset:code:{phone}`、独立冷却键；未注册 404「该手机号尚未注册，请核对手机号或先注册账号」）；`POST /api/auth/password-reset` 校验 `{ phone, smsCode, newPassword }`，新密码 6–64 位且不能与原密码相同，成功后消耗验证码并更新密码哈希；找回接口与登录/注册共用按 IP 认证限流桶，验证码固定演示码 `111111`。

## 商品与多规格 SKU

- 商品状态：`OFF_SHELF`（新建默认）→ `ON_SALE`；只有 `ON_SALE` 商品对公开接口/前台可见可买。
- 每个商品至少 1 个启用 SKU；最多 5 个规格属性、50 个 SKU 组合；属性名 ≤20 字符，属性值 ≤40 字符；同一 SKU 内属性名唯一，组合唯一（规范化为属性名排序后的 key）。
- 规格摘要格式：例如 `键位：86键 / 颜色：黑色`；单规格默认 SKU 摘要为 `默认规格`。
- 编辑提交 `skus[]` 时：相同组合复用原 SKU id；新组合插入；未提交的旧启用 SKU 置 `enabled=false` 停用（不物理删除）；默认单规格升级多规格时旧默认 SKU 复用给首个未匹配的新组合，保护旧秒杀/购物车引用。
- 不传 `skus` 的旧商品创建/编辑请求保持单默认规格/单 SKU 改价兼容；不传 `skuId` 的加购/下单自动用首个启用 SKU。
- 商品列表/详情：`price` 取启用 SKU 最低价，`stock` 取启用 SKU 库存之和，`skus[]` 只返回启用规格。
- 演示商品「机械键盘 Pro」4 个 SKU：86键/68键 × 黑色/白色，价格 299/309/279/289，库存 30/24/28/20；其余商品目前是默认单规格。
- **店铺主页与公开店铺接口**：`GET /api/shops/{id}` 仅返回启用（`status=ACTIVE`）店铺的 `id/name/description/productCount`（`productCount` 为在售商品数），不存在或非启用返回 404「店铺不存在」，不泄露 `sellerUserId/status`；`GET /api/shops?keyword=` 返回启用店铺公开列表（按在售商品数倒序、id 升序，`keyword` 匹配名称/简介）；`GET /api/products` 支持 `shopId`+`categoryId`+`keyword` 过滤，仅返回该店铺 `ON_SALE` 商品（列表缓存 key 含这些筛选维度）；买家端 `/shops` 店铺列表页与 `/shops/:id` 店铺主页（分类筛选、店内搜索、排序分页）保留；顶部导航不再展示「店铺」链接，商品详情店铺标签与销量榜店铺名仍可点击进入 `/shops/:id`。
- **后台新建商品归属**：管理员通过 `/api/admin/products` 新建商品时归入 `flashmall.seller.username` 对应的平台默认卖家店铺（`ShopService.requireDefaultSellerShop()`），使商品订单可由卖家履约发货；管理员仍可查看/编辑全部店铺商品。
- **销量档位展示**：商品展示卡不直接显示 `salesCount`，统一通过前端 `salesTierLabel` 转成「已售 N+」（每 10 件一档，1–19→10+，20–29→20+；0 销量「新品」；缺货「暂时缺货」）；`FavoriteView` 也返回 `salesCount` 供收藏卡片使用；商品详情仍展示库存状态与已售件数。

## 购物车与订单

- 购物车按 SKU 分行，上限数量 9999；加购校验商品在售、SKU 归属并启用、库存足够、不能购买自己店铺商品（按用户所属店铺判断）。
- 下单请求 `items[{productId, skuId?, quantity}]`：同一商品不同 SKU 可同时下单；重复 SKU 需合并；一次最多 50 行。
- 下单只接受服务端价格快照（绝不信任前端价格）；订单项保存规格名/图片/单价/小计快照与 `sub_order_id`。
- **淘式父子订单（V19）**：一次结算生成一个父订单 + 按店铺拆分的 `order_sub_orders` 发货单；父订单优惠按店铺商品原价比例分摊到子单（分到分、最大余数法，子单优惠合计=父订单优惠、子单实收合计=父订单实付）；MQ 消息项携带 `shopId/shopName` 快照。
- 父订单状态机：`PENDING_PAYMENT → PAID → SHIPPED（全部未取消子单 SHIPPED/COMPLETED）→ COMPLETED（全部子单 COMPLETED）`；`PENDING_PAYMENT → CANCELLED`（用户取消或 30 分钟超时，全部子单同步 CANCELLED）；V21 起未发货子单经仅退款将全部商品退完时子单置 `CANCELLED`，全部子单取消时父订单自动 `CANCELLED`（`cancelReason="订单商品已全部退款"`，同步逻辑忽略已取消子单）。已支付订单不支持直接取消（模拟支付）。
- 子单状态机：`PENDING_PAYMENT → PAID → SHIPPED → COMPLETED`；`PENDING_PAYMENT → CANCELLED`。卖家仅能发自己店铺的子单（`PAID → SHIPPED`），部分发货时父订单保持 `PAID`；买家按子单确认收货（`SHIPPED → COMPLETED`），全部子单完成后父订单 `COMPLETED`。
- **正向发货物流与自动确认收货（V23）**：`POST /api/seller/orders/{id}/ship` 请求体 `{ logisticsCompany, logisticsNo }`（提供时均必填 ≤100 字并保存到 `order_sub_orders.logistics_company/logistics_no`；请求体可省略兼容旧调用，此时物流字段为空）；发货通知带物流信息，买家订单列表/详情、卖家订单、管理员订单均返回 `logisticsCompany/logisticsNo`。`OrderAutoConfirmScheduler` 默认启动 60 秒后每 10 分钟扫描 `SHIPPED` 且 `shipped_at <= now - 7d` 的子单，`OrderAutoConfirmService` 逐单调 `OrderService.autoConfirmSubOrder` 事务置 `COMPLETED`（写 `receivedAt/completedAt`，同步父订单，父订单完成时通知 `ORDER_COMPLETED`）；配置 `flashmall.order.auto-confirm-enabled/auto-confirm-timeout/auto-confirm-fixed-delay-ms/auto-confirm-initial-delay-ms`（`ORDER_AUTO_CONFIRM_*`），E2E Profile 关闭。
- 支付成功：父订单与全部子单转 `PAID`（记录 `paid_at`）→ 写模拟流水、优惠券 `LOCKED → USED`、按父订单实付发放购物积分（幂等）、累计商品 `sales_count`、通知买家并通知各店铺卖家新订单；重复支付幂等返回原流水。
- 取消/超时取消：条件更新抢父订单取消权 → 同步子单 `CANCELLED` → 回补 SKU 库存 + 同步商品汇总库存 + Redis → 释放优惠券 `LOCKED → UNUSED` → 释放秒杀名额 → 通知；重复取消幂等。
- 售后评价按订单项所属子单判断：子单 `COMPLETED`（或父订单 `COMPLETED`）可评价，每订单项一次，1–5 星 + 文本（≤500 字）；公开评价只展示昵称与商家回复。
- **售后服务（V20–V21 / 2026-12-28–29）**：两类售后单 `returnType` 缺省 `RETURN_REFUND`（仅子单 `SHIPPED`/`COMPLETED` 可申请：`PENDING_REVIEW` → 卖家同意 `APPROVED` → 买家填退货物流 `RETURNING`（物流公司+单号+`returnedAt`）→ 卖家确认收货 `COMPLETED`；不同意 `REJECTED`）与 `REFUND_ONLY`（仅未发货子单 `PAID` 可申请：卖家同意即在同事务内直接退款并置 `COMPLETED`，无需退货物流；已发货时同意返回 409，仅退款调用 ship 返回 409）。拒绝必须填原因（≤200 字）；买家可在 `PENDING_REVIEW`/`APPROVED` 撤销 `CANCELLED`，已寄回/完成/拒绝不可撤销。申请因素必须为 `return_reasons` 启用原因并快照文字（≤100 字），说明 ≤500 字，`evidenceImages` 最多 3 张且必须是 `/api/uploads/evidence/{uuid}.{jpg|png|webp|gif}`；退货退款申请时快照店铺 `return_address`（同意时若为空再刷新），仅退款无退货地址。超时任务：`PENDING_REVIEW` 超过 `reviewTimeout`（默认 7 天）自动 `CANCELLED` 且 `autoClosed=true` 通知 `RETURN_AUTO_CLOSED`；`RETURNING` 超过 `receiveTimeout`（默认 7 天）自动确认收货并完成退款。同一订单项可多次部分数量申请：`PENDING_REVIEW/APPROVED/RETURNING/COMPLETED` 占用可退数量，申请/确认收货按 `orders → order_items → order_returns` 顺序 `FOR UPDATE` 串行化并用当前读避免快照超退/重复扣分；超可退数量 409；跨店铺/非本人返回 404/403。
- **退款金额与联动**：商品实付=订单项小计-子单优惠按原价比例分摊（分到分、最大余数法）；部分退款=`实付×退货数量/购买数量`（HALF_UP 2 位），同一商品最后一次退完剩余数量时取剩余未退实付校准尾差（全部退完累计=商品实付，子单全部退完累计=子单实收）；优惠券不返还。完成退款时：`orders.refunded_amount`/`order_sub_orders.refunded_amount` 与 `order_items.refunded_quantity` 累计；回补 SKU 库存并同步汇总/Redis；`products.sales_count` 回退且不低于 0 并刷新商品缓存版本；按累计退款比例从原 `ORDER_REWARD` 返分中计算应扣回积分（不超过已返积分），按用户余额封顶（余额不足扣至 0），写 `ORDER_REFUND` 流水（`biz_id=退货单 ID` 幂等，`points_deducted` 记录实际扣回）。退货退款不改变订单/子单主状态，通过 `refundedAmount`/`refundedQuantity`/`returnableQuantity` 展示；仅退款将子单全部商品数量退完时子单 `CANCELLED`（部分仅退款后仍可发剩余数量，卖家发货拒绝已全额退款子单 409「该发货单已全额退款，无需发货」）。卖家统计 `totalSalesAmount/todaySalesAmount` 为扣除已退款后的净销售额并新增 `refundAmount/refundRate`；管理员看板含退货申请/待审核/完成数、累计/今日退款金额、退货率（有已完成退款订单数/已支付订单数）与近 7 日退款趋势。通知：申请通知卖家、同意/拒绝/完成/自动关闭通知买家（链接 `/orders?section=returns`）、买家寄回通知卖家；管理员 `/api/admin/returns` 只读。
- **售后上传与原因配置**：`POST /api/uploads/returns`（`USER`/`SELLER`，字段 `file`，JPG/PNG/WEBP/GIF ≤5MB）保存到 `${UPLOAD_DIR}/evidence/{uuid}.{ext}`，返回 `/api/uploads/evidence/{uuid}.{ext}`；`GET /api/uploads/evidence/**` 公开读取；`GET /api/returns/reasons` 公开返回启用原因；`GET/POST /api/admin/return-reasons` 与 `PUT /api/admin/return-reasons/{id}` 由管理员维护 label（唯一 ≤100）/排序/启停（停用不影响历史单）。
- **下单 Outbox（V22）与孤儿对账**：`OrderSubmissionService` 在预扣 Redis/DB 库存、锁券、占秒杀名额后先把 `OrderCreateMessage` 写入 `order_outbox(PENDING)`，提交后立即尝试发布（`SENDING → SENT`）；失败保留 `PENDING` 由 `OrderOutboxDispatcher` 每 5 秒扫描按指数退避重试（`outboxBaseBackoffSeconds×2^(attempts-1)`，单次最多 300 秒），超过 `outboxTimeoutSeconds` 的 `SENDING` 恢复 `PENDING`；达到 `ORDER_OUTBOX_MAX_ATTEMPTS` 置 `DEAD` 并补偿 Redis 库存、释放券/秒杀名额、把提交状态标记失败（「下单服务繁忙，请稍后重新下单」）并释放幂等键；指标 `flashmall.order.outbox{result=sent|retry|dead}`。`StaleReservationReconciler` 跳过仍有 `PENDING/SENDING` outbox 的订单号。指标另含 `flashmall.returns.events{action,type}`、`flashmall.returns.refunded_amount{type}`。

## 积分系统（M19/M20 / V16–V18）

- 范围：账户与流水 + 购物返分 + 每日签到 + 每日幸运转盘 + 积分兑换（优惠券/指定商品实物奖励）+ 管理员积分管理（奖励 CRUD/启停、兑换记录发货、规则保存、手动调账）+ `/account/points` 与 `/admin/points` 页面 + 结算页预计积分。
- 购物返分：支付成功事务内按实付 `totalAmount × 当前每元积分规则`（默认 1 元=1 分）向下取整发放，秒杀订单按实付计入；`biz_type=ORDER_REWARD`、`biz_id=orderId` 幂等，重复支付不重复发放；0 分不发流水。积分发放失败会让支付事务回滚。
- 签到：按 `Asia/Shanghai` 自然日每天 1 次，默认周期奖励 `5,5,5,5,5,5,20` 循环；连续签到第 7 天 20 分、下一周期第 1 天重新 5 分；断签/漏签重置为第 1 天；重复签到 409「今日已签到，请明天再来」。
- 游戏：每日幸运转盘默认 1 次，服务端从奖池（默认 `1,2,3,4,5,6,8,10`）等概率抽取并返回 `rewardPoints/rewardIndex`；次数用完 409「今日抽奖次数已用完，请明天再来」；账户锁 + 当日流水锁定读取 + 唯一业务键防并发超抽。
- 规则：`points_rules` 单行（`id=1`）保存管理员可编辑规则（每元积分、签到周期列表、转盘奖池、每日抽奖次数），存在且有效时覆盖 `PointsProperties`（`POINTS_*`）默认值；签到最多 14 天、奖池最多 12 项；每元积分允许 0（关闭购物返分）。
- 兑换（M20/V18）：`PointsMallService.redeem` 锁用户积分账户 → 校验奖励启用/当前周期次数（`limit_period`：`NONE` 不限、`DAILY` 当天 00:00 起、`WEEKLY` 周一 00:00 起，按 `Asia/Shanghai`）/余额 → 校验目标（优惠券存在启用未过期，**允许用户已拥有同款、不拦截重复拥有；每次兑换创建独立用户券**；实物需 `addressId` 属于本人或完整收货人/电话/地址，电话 6–20 位数字 `+ - 空格`）→ 原子扣减奖励库存（`status='ENABLED' AND stock >= 1`）→ 写兑换记录 → 优惠券奖励核销券模板库存并创建 `UNUSED` 用户券（`claim_token=NULL`，事务提交后删除 `flashmall:coupon:stock:{couponId}` 缓存），实物默认 `PENDING_SHIPMENT` → 扣积分并写 `POINTS_EXCHANGE` 流水（`biz_id=redemptionId`）。库存不足/积分不足/周期次数用完返回 409 中文提示（每日「该奖励今日兑换次数已用完，请明天再来」，每周「该奖励本周兑换次数已用完，请下周再来」）。
- 实物确认收货：`POST /api/points/redemptions/{id}/confirm` 仅本人可操作，仅 `SHIPPED` 条件更新为 `RECEIVED`（已完成）并更新 `updated_at`；非本人/不存在 404「兑换记录不存在，请刷新后重试」，非已发货或重复确认 409「该兑换记录当前不可确认收货，请刷新后重试」；优惠券兑换保持 `COMPLETED`；后台兑换记录筛选支持 `RECEIVED`。
- 优惠券领取与积分兑换状态隔离：`CouponService.listCampaign` / `claim` 仅按 `claim_token='CLAIM'` 判断活动券已领取/重复领取；积分兑换的同款券（`claim_token=NULL`）不改变领券中心「未领取/可领取」状态、也不阻止领券中心再领 1 张；`user_coupons` 可存在多张同款记录（不同 id 独立核销）。
- 卖家订单与发货：`SellerOrderService`/`SellerOrderController` 按当前卖家店铺的 `order_sub_orders` 提供 `/api/seller/orders`（发货单分页：`id` 为子单 ID，`subOrderNo/orderId/orderNo/status/originalAmount/discountAmount/ownAmount/ownQuantity/receiverName/receiverPhone/receiverAddress/节点时间/本店 items`；`keyword` 匹配发货单号、父订单号或本店商品名称）、`POST /api/seller/orders/{id}/ship`（仅本店 `PAID` 子单可发货，可带 `{logisticsCompany, logisticsNo}` 保存发货物流，跨店/不存在 404「发货单不存在」，重复发货幂等，发货后同步父订单并在全部子单发完时变 `SHIPPED`，通知买家）与 `/api/seller/orders/stats`（发货单状态数、累计/今日净销售额=未取消子单实收减已退款、`refundAmount` 累计退款、`refundRate` 退款金额占含退款前成交额百分比；列表返回 `refundedAmount/netAmount` 与商品项 `refundedQuantity/shippableQuantity`，今日按 `Asia/Shanghai` 支付日期）；`GET/PUT /api/seller/shop` 维护店铺 `returnAddress`（≤255 字）。管理员仅保留积分兑换奖品发货（`POST /api/admin/points/redemptions/{id}/ship`）；`POST /api/admin/orders/{id}/ship` 固定返回 403。
- 后台管理：`/api/admin/points/**` 仅 `ADMIN`。奖励已有兑换（`exchangedCount > 0`）后不可更换奖励类型或兑换目标；`limitPeriod` 支持 `NONE/DAILY/WEEKLY`（缺省 `DAILY`，非法 400「请选择正确的兑换频率（不限制、每日或每周）」），`perUserLimit` 为每周期次数；实物兑换记录 `PENDING_SHIPMENT → SHIPPED` 条件更新防重复发货；手动调账写入 `ADMIN_ADJUST` 流水（`biz_id=UUID`），`points` 不可为 0、原因必填、扣减不可超过余额。
- 并发/一致性：所有积分账户写操作同一事务内 `INSERT ... ON DUPLICATE KEY UPDATE user_id=user_id` 确保账户存在 + `SELECT ... FOR UPDATE` 锁账户行，再更新账户余额/累计与插入流水；`points_ledger` 只追加不改，积分整数且不过期；发放/兑换的 `biz_id` 唯一键兜底幂等。
- 权限/页面：`/api/points/**` 仅 `USER/SELLER`（管理员 403）；顶部头像菜单与个人中心侧边栏均有「我的积分」入口（M20 按用户要求把入口加回侧边栏）；`/account/points` 含「赚积分」与「积分兑换」标签；`GET /api/points/rewards` 返回顺序为未达当前周期上限奖励在前、`limitReached=true` 已达上限奖励在后（稳定排序，同组保持 `sortOrder`/`id`）；`/admin/points` 含兑换奖励、兑换记录、积分规则、积分调整四个标签；签到/抽奖/兑换后原地更新概览与流水，不切整块骨架屏。
- 配置：`flashmall.points` 默认值 ← `POINTS_PER_YUAN`（1）、`POINTS_CHECKIN_REWARDS`（5,5,5,5,5,5,20）、`POINTS_GAME_REWARDS`（1,2,3,4,5,6,8,10）、`POINTS_GAME_DAILY_LIMIT`（1）；后台保存后以数据库规则为准。

## 优惠券

- **适用范围（单范围 S1）**：`scope_type` 取 `ALL/CATEGORY/PRODUCT/SHOP`；非 `ALL` 时 `scope_id` 必填且目标分类/商品/店铺存在；`exclude_seckill=true` 的券在秒杀订单不可用；每张券默认全场、不可叠加、不排除秒杀。
- **叠加（方案 A）**：`stackable=false` 只能单独使用（与任何其他券互斥）；`stackable=true` 可与其他可叠加券同单使用，最多 3 张，也可单独使用；不允许可叠加券与不可叠加券混用。
- **金额**：每张券适用商品金额 `eligibleAmount` 为其范围内商品小计之和（秒杀单按秒杀价），独立判断 `eligibleAmount >= threshold_amount`（不扣其他券）；`estimatedDiscount = min(discount_amount, eligibleAmount)`；多券按用户券 ID 升序依次受剩余商品金额封顶，总优惠不超过商品金额，实付不小于 0；`threshold_amount=0` 即无门槛。
- **并发与状态**：每人每券限领 1 张；Redis Lua 原子校验库存/限领 + DB `claimed_count < total_quantity` 条件更新 + 唯一索引兜底；下单锁定 `UNUSED → LOCKED` 并绑定订单号/订单 ID；落库失败/取消/超时释放所有锁定券回 `UNUSED`；支付成功全部转 `USED`；过期展示 `EXPIRED`。
- **订单快照与兼容**：`order_coupons` 逐张保存 `user_coupon_id/coupon_id/coupon_name/discount_amount`；订单接口返回 `coupons[]`；`orders.coupon_name`（V15 扩为 `VARCHAR(320)`）为券名顿号拼接、`user_coupon_id` 为首张券 ID、`discount_amount` 为总优惠；旧请求 `userCouponId` 与新 `userCouponIds`（≤3，合并去重）并存；旧结算接口 `GET /api/coupons/checkout?amount=` 仅全场券按总额估算。
- **按店铺选券（Checkout 2026-12-28）**：`POST /api/coupons/checkout/preview` 与 `POST /api/orders` 支持 `shopCoupons[{shopId, userCouponIds[]}]`，按商品所属店铺分组独立评估/叠加/封顶（每店最多 3 张可叠加券；不可叠加券在店内独占；`SHOP` 券仅作用于所属店铺且不展示到其他店；同券不能跨店使用；旧 `selectedUserCouponIds`/`userCouponId(s)` 仅兼容单店铺订单）；`CheckoutCouponPreviewView.shopGroups[]` 返回每店 `originalAmount/discountAmount/payableAmount/coupons/appliedCoupons/selectedUserCouponIds`；`OrderCreateMessage.shopDiscounts[]` 传递每店优惠，`OrderPersistenceService` 直接写入子单 `discount_amount`（旧消息回退比例分摊）；`CartItemView` 返回 `shopId/shopName` 供结算分组。
- **试算/下单一致性与规则锁定**：`CheckoutLineResolver` 统一校验商品在售/SKU/自有店铺/秒杀活动与限购/用户剩余配额/SKU 库存并统一秒杀价与行小计，`previewCheckout` 与 `OrderSubmissionService` 共用；优惠券一旦被领取（`claimed_count > 0`），`scopeType/scopeId/stackable/excludeSeckill` 不可再修改（400 提示新建优惠券），未领取券可自由修改。
- **后台筛选与结构**：`CouponAdminService` 负责后台分页/新建/编辑/启停/锁定校验，`CouponScopeSupport` 负责范围解析、名称解析与请求校验；`GET /api/admin/coupons` 支持 `scopeType`（ALL/CATEGORY/PRODUCT/SHOP）与 `stackable`（true/false）筛选，非法范围返回 400「不支持的优惠券适用范围，请刷新后重试」；公开接口不返回发行/已领数字。
- **孤儿预留对账**：`StaleReservationReconciler` 默认每 5 分钟（启动后延迟 60 秒）扫描超过 `staleAfter=30m` 且无订单的 `LOCKED` 券（`order_id IS NULL`、`locked_order_no` 查无订单）与 `RESERVED` 秒杀单（`order_id IS NULL`），按订单号释放并记录 `flashmall.reconcile.runs/released` 指标；若提交状态为 `QUEUED` 则标记失败「订单创建超时，请重新下单」并释放 `CreateOrderState` 中保存的幂等键；正常待支付订单/已支付订单不处理。配置前缀 `flashmall.reconcile`（`RECONCILE_*` 环境变量）。
- 公开接口绝不返回发行量/已领数量；管理端才可看 `totalQuantity/claimedCount/usedCount` 与 `scopeName/stackable/excludeSeckill`。

## 限时秒杀

- 活动绑定具体 `skuId`；`seckillPrice` 必须低于该 SKU 原价；`totalQuantity` 新增部分不能超过该 SKU 当前库存；每人限购 ≤ 总量；已有用户参与（`claimed_count > 0`）后不允许更换商品或规格；数量不能小于已抢数量；结束时间必须晚于当前和开始时间。
- 名额：Redis Lua 键 `flashmall:seckill:stock:{activityId}` 与 `flashmall:seckill:users:{activityId}`；数据库 `seckill_activities.claimed_count`、`seckill_user_quotas`、`seckill_orders` 兜底；取消/超时/失败释放名额并清 Redis。
- 下单 `seckillId` 一次只能买 1 个 SKU 且数量 ≤ 每人限购；校验 `productId + skuId` 与活动一致；按秒杀价作为单价快照（`originalAmount` 秒杀价合计，可叠加优惠券）；同时扣减该 SKU 真实库存；秒杀订单不清空购物车。
- 公开接口只返回 `skuId/skuName/productPrice/seckillPrice/perUserLimit/时间/状态`，不返回 `totalQuantity/claimedCount/stock`。

## 聊天、通知、内容、搜索

- 聊天：买家按商品向店铺发起/复用会话（不能咨询自己店铺），消息先落库再 WebSocket 推送；支持增量消息、已读、双方未读数；卖家按店铺隔离。
- 通知：支付、发货、取消、完成、新评价、商家回复、离线聊天消息、卖家申请审核等写入 `notifications`，用户只能操作自己的通知。
- 运营内容：`site_contents` 类型 `BANNER/ANNOUNCEMENT/POPUP`；前台只展示启用且在生效期内容；`POPUP` 保留但前台不展示。
- 搜索：`POST /api/search/records` 记录关键词到 Redis ZSET；热搜无数据用静态词兜底；公开只返回关键词列表，不返回搜索次数；最近搜索存浏览器 `localStorage`（最多 8 条）。
- 评价/卖家申请/店铺：店铺名唯一、卖家账号唯一；开店申请 `PENDING → APPROVED/REJECTED`，通过后建店并将用户角色升为 `SELLER`，驳回必须填原因并通知。
