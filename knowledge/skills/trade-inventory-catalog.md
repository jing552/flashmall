# 技能：商品 / SKU / 购物车 / 订单 / 库存 / 优惠券 / 秒杀

适用：修改交易链路、库存、促销玩法或排查相关 Bug。先读 [`rules/domain-and-data.md`](../rules/domain-and-data.md) 与 [`rules/architecture-and-tech.md`](../rules/architecture-and-tech.md)。

## 核心链路

```text
商品(product) ─┬─ 启用SKU(product_skus.stock) ── 汇总到 inventory.stock / products.price(最低价)
               └─ 购物车 cart_items (user_id + sku_id)
                      │
下单 POST /api/orders (items[{productId, skuId?, quantity}], 可选 userCouponId / seckillId / Idempotency-Key)
  ├─ 校验商品ON_SALE、SKU归属/启用、不能买自己店铺商品、服务端价格快照
  ├─ 秒杀：校验活动/规格/限购，Redis Lua 预占名额 + DB配额
  ├─ 优惠券：校验归属/状态/有效期/门槛，锁定用户券 LOCKED
  ├─ StockService.reserve：Redis Lua 按 skuId 升序原子预扣 flashmall:sku:stock:{skuId}
  └─ 发布 RabbitMQ OrderCreateMessage → 立即返回 CREATING
           │
OrderPersistenceService（消费者，事务）
  ├─ 插入 orders / order_sub_orders（按店铺拆分 + 优惠最大余数法分摊）/ order_items（sku快照 + sub_order_id）
  ├─ 扣减 product_skus.stock（条件更新，防超卖最终兜底）+ 同步 inventory 汇总
  ├─ 关联 coupon LOCKED / seckill CONFIRMED
  ├─ 删除已购 SKU 的购物车行（秒杀单不清空）
  └─ 发布 30 分钟超时取消延迟消息
           │
支付：父订单+全部子单 PENDING_PAYMENT→PAID，券 USED，商品 sales_count 累加，通知买家+各店铺卖家，缓存版本 bump
卖家发货：POST /api/seller/orders/{subOrderId}/ship（仅本店 PAID 子单），全部子单 SHIPPED/COMPLETED 时父订单 SHIPPED
买家确认收货：POST /api/orders/{orderId}/sub-orders/{subOrderId}/confirm（仅 SHIPPED 子单），全部子单 COMPLETED 时父订单 COMPLETED
取消/超时：父订单+全部子单 CANCELLED，回补 SKU DB + Redis + inventory 汇总，释放券/秒杀名额，通知
```

## 修改前检查

- **SKU 结构/价格/图片**：`ProductSkuService.replaceSkus` 负责校验、按规范化组合 key 复用/新增/停用、重算最低价、同步汇总、Redis afterCommit。不要绕过它直接改 `inventory`。
- **SKU 库存调整**：规格接口 `PUT .../skus/{skuId}/inventory` 直接改 SKU 库存 + 汇总 + Redis；旧整体接口按差额分配到启用 SKU 兼容。
- **加购**：校验 SKU 启用/归属/库存；车行唯一键 `(user_id, sku_id)`；同一商品不同 SKU 分行。
- **下单**：新增字段需同时改 `OrderItemRequest` → `OrderSubmissionService`（resolveLines/buildSnapshot）→ `OrderCreateItem`/`OrderCreateMessage` → `OrderPersistenceService` → `OrderItem`/`OrderItemView` → 前端 Checkout/订单展示/测试。任何一步漏改会导致消息反序列化字段缺失或订单快照丢失。
- **失败补偿**：提交阶段失败释放券/秒杀；发布失败补偿 Redis；消费失败 `OrderCreateConsumer.fail` 补偿 Redis + 释放券/名额 + 标记失败 + 释放幂等键。数据库事务回滚兜底 DB 库存。
- **缓存**：公众商品视图读取 SKU 列表后从 Redis 合并实时库存；`withSkuStocks` 重算总库存；旧缓存缺 `skus` 视为未命中。改 `ProductView` 字段需兼容反序列化。
- **优惠券**：范围/门槛评估走 `CouponService.evaluateCoupon`（按 `OrderItemContext(productId, categoryId, shopId, amount)` 汇总 `eligibleAmount`）；结算预览 `POST /api/coupons/checkout/preview` 与下单 `OrderSubmissionService` 都先经 `CheckoutLineResolver.resolve` 校验商品在售/SKU/自有店铺/秒杀活动+每人限购+用户剩余配额/当前库存并统一秒杀价与小计（`SeckillService.assertUserQuota` 只读校验），再共用同一套**按店铺分组**的平行门槛 + 逐张封顶算法：请求 `shopCoupons[{shopId, userCouponIds[]}]`，每店独立筛选/叠加/封顶（每店最多 3 张可叠加券、不可叠加券店内独占；`SHOP` 券只展示/作用于所属店；同一张用户券不能跨店使用；旧整单字段仅兼容单店铺订单）；预览返回 `shopGroups[]` 与带 `shopId/shopName` 的 `appliedCoupons`，下单锁定券后 `OrderCreateMessage.shopDiscounts[]` 传递每店优惠，`OrderPersistenceService` 写入子单 `discount_amount`；锁券/核销/释放仍按订单/订单号批量条件更新，订单快照写 `order_coupons`（`orders.coupon_name` V15 扩为 320 兼容 3 个长券名）。
- **积分**：`PointsService` 负责账户/流水/签到/转盘/管理员调账；`PointsRuleService` 读取 `points_rules(id=1)` 有效规则覆盖 `PointsProperties` 默认值，后台保存即生效；支付成功在 `PaymentService` 事务内调用 `awardOrderPaid`（实付×当前每元积分向下取整，`biz_id=orderId` 幂等）；写操作统一先 `INSERT ... ON DUPLICATE KEY UPDATE user_id=user_id` 确保账户行 + `SELECT ... FOR UPDATE` 锁账户，再更新余额与追加 `points_ledger`；签到唯一 `(user_id,checkin_date)`、周期奖励循环；转盘锁读取当日流水 + 唯一业务键防并发超抽；`PointsMallService` 负责兑换（锁账户 → 校验启用/当前周期次数（`limitPeriod`：`NONE`/`DAILY`/`WEEKLY`，按 `Asia/Shanghai` 自然日/周一自然周；`perUserLimit` 为周期次数）/余额/目标（同款券不拦截重复拥有；实物需地址或手填收货信息）→ `PointsRewardMapper.consumeStock` 条件扣库存 → 写兑换记录 → 优惠券创建用户券 `claim_token=NULL`（V18 唯一键 `(user_id,coupon_id,claim_token)`，领券中心 `CLAIM` 仍限领 1 张）/实物待发货 → 扣分写 `POINTS_EXCHANGE`，券库存缓存提交后删除）；`PointsMallService` 另提供 `confirmReceipt`（仅本人 `SHIPPED` 条件更新为 `RECEIVED` 并记录 `updated_at`）与 `rewards` 排序（`limitReached=true` 稳定排最后）；`PointsAdminService` 负责奖励 CRUD/启停（已有兑换锁定类型与目标；`limitPeriod` 支持 `NONE/DAILY/WEEKLY`）、兑换记录分页（状态含 `RECEIVED`）与发货（`PENDING_SHIPMENT → SHIPPED` 条件更新）、调账（`ADMIN_ADJUST`）；积分不过期。
- **店铺与卖家订单**：`ShopService` 提供公开 `publicList(keyword)`（启用店铺 + `productCount` 在售数，按在售数倒序）与 `publicView`、`requireDefaultSellerShop()`（管理员新建商品归属的平台默认卖家店铺）；`SellerOrderService`/`SellerOrderController` 按 `order_sub_orders.shop_id` 提供 `/api/seller/orders` 发货单分页（`id` 为子单 ID，含买家收货信息、子单金额/优惠/实收、节点时间、本店 items；`keyword` 匹配发货单号/父订单/本店商品名）、`POST /api/seller/orders/{id}/ship`（`PAID → SHIPPED`，跨店/不存在 404「发货单不存在」，同步父订单并在全部子单发完时变 `SHIPPED`，通知买家）与 `/api/seller/orders/stats`（发货单状态数、累计/今日实收）。`OrderService.confirmSubOrder` 按子单确认收货并 `syncParentStatus`（全完成→父订单 `COMPLETED`）；`AdminOrderController.ship` 固定 403；`ReviewService` 允许商品所属子单完成即评价；`PaymentService` 通知各店铺卖家 `SELLER_ORDER_PAID`。
- **店铺主页**：`ShopService.publicView` / `GET /api/shops/{id}` 仅返回启用店铺 `id/name/description`，不存在或非启用 404「店铺不存在」；`GET /api/products?shopId=` 只返回该店铺在售商品，列表缓存 key 含 `shopId`；商品详情店铺标签链接 `/shops/:shopId`，店铺主页为公开页，展示店铺简介、在售商品数、排序（综合/销量/新品/价格升降序）与每页 12 件分页。
- **商品卡片销量档位**：`salesTierLabel(salesCount)`（`frontend/src/utils/format.ts`）将销量转为「已售 N+」文案：0 销量「新品」，1–19→「已售 10+」，之后每满 10 件升一档；用于 `ProductCard`（首页/分类/搜索/店铺主页）、销量榜卡片、收藏卡片；缺货仍显示「暂时缺货」并进行售罄遮罩/按钮禁用；详情页库存与已售件数不变；收藏接口 `FavoriteView` 需返回 `salesCount`。
- **券后台与结构**：后台 CRUD/启停/锁定校验在 `CouponAdminService`，范围解析与名称解析/范围校验在 `CouponScopeSupport`，`CouponService` 专注领券/试算/预占/释放/核销；`GET /api/admin/coupons` 支持 `scopeType`/`stackable` 筛选。
- **优惠券规则锁定**：`CouponAdminService.adminUpdate` 在 `claimed_count > 0` 时禁止修改 `scopeType/scopeId/stackable/excludeSeckill`（400「优惠券已被领取，适用范围、叠加与秒杀设置不可修改，请新建优惠券」），其他字段仍可改；前端 `AdminCouponsView` 同步禁用控件并提示。
- **孤儿预留对账**：`StaleReservationReconciler` 定时释放无持久化订单且超过 `stale-after` 的 `LOCKED` 券与 `RESERVED` 秒杀单（`CouponService.releaseByOrderNo` / `SeckillService.releaseByOrderNo`），并把对应 `QUEUED` 提交状态标记失败及释放幂等键（`CreateOrderState` 保存 `idempotencyKey/idempotencyToken`）；指标 `flashmall.reconcile.runs/released`。不要在对账中提前释放有正常订单/待支付流程的预留。
- **新增券范围/叠加改动清单**：`CouponScopeType` → `CouponSaveRequest`/`Coupon`/`V14` → `CouponService`（评估/试算/预占）→ `CreateOrderRequest.userCouponIds` → `CheckoutLineResolver` → `OrderSubmissionService` → `OrderCreateMessage.coupons` → `OrderPersistenceService`（`order_coupons` + 旧汇总字段）→ `PaymentService.markUsedByOrder` / `OrderCancellationService.releaseByOrderId` / `OrderCreateConsumer` → `OrderQueryService`/`OrderView.coupons` → 前端 Checkout composable/Panel、AdminCoupons、OrderDetail、OrderList。
- **秒杀**：活动绑定 `skuId`；`SeckillService.requireActiveForSubmit` 校验商品+规格+限购；`reserveForOrder` 预占名额；`releaseByOrderNo` 释放；旧规格停用后相关活动公开不可见，需在后台改绑（已有用户参与时不允许改绑，需新建活动）。

## 高频排查

| 症状 | 先查 |
|---|---|
| 商品列表/详情库存不对 | SKU 库存/Redis 键 `flashmall:sku:stock:{skuId}` 是否被正确 set/incr；`inventory` 汇总是否同步；缓存是否命中了旧版本 |
| 下单提示库存不足但 DB 有库存 | Redis 预扣值是否过期/未初始化（懒加载 DB）；是否有未补偿的预扣；SKU 是否启用 |
| 订单创建失败后名额/券未释放 | `OrderCreateConsumer.fail`/`OrderSubmissionService` catch/`OrderCancellationService` 补偿路径 |
| 秒杀看不到/价格不对 | 活动绑定 `skuId` 是否启用、商品是否 ON_SALE、`seckillPrice < sku.price`、活动状态/时间窗口 |
| 旧接口兼容失效 | 无 `skuId` 是否回退首个启用 SKU；`PUT/DELETE /api/cart/items/{productId}` 是否按 productId 回退；旧无 `skus` 编辑是否只改单 SKU 价格 |
| 修改商品后前台没变化 | 是否 `cacheService.bumpProductVersion()`；SKU 结构改变必须 bump |

## 必跑验证

- `MultiSkuIntegrationTest`（SKU/购物车/订单/库存/秒杀）、`TradeApiIntegrationTest`、`SeckillIntegrationTest`、`CouponIntegrationTest` 定向或全量。
- 手动/自动 API 冒烟：加购不同 SKU → 下单 → 查商品库存/规格库存 → 取消回补；秒杀错误规格拒绝 → 正确规格下单 → 取消返还。
