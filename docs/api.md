# FlashMall 接口与核心规则

## 接口约定

- **基础地址**：本地 `http://localhost:18080`；云端通过 `http://47.115.218.199/api/**` 访问（nginx 反代到后端）。
- **响应格式**：统一为 `{ "code": 0, "message": "OK", "data": ... }`；业务错误返回非 0 `code` 与自然语言 `message`（如 40000 参数错误、40100 未登录、40300 无权限、40400 资源不存在、40900 状态冲突、42900 限流）。
- **鉴权**：除公开接口外需 `Authorization: Bearer <accessToken>`；Access Token 默认 30 分钟，Refresh Token 默认 7 天并一次性轮换。
- **角色权限**：`/api/admin/**` 仅 `ADMIN`；`/api/seller/**` 仅 `SELLER`（管理员不再拥有卖家接口权限，返回 403）；`/api/chat/**`、`/api/returns/**`、`/api/uploads/**` 及买家售后写入接口允许 `USER` / `SELLER`（管理员访问买家退货接口返回 403）；`GET /api/returns/reasons` 与 `GET /api/uploads/evidence/**` 公开；其余接口登录后访问。
- **分页参数**：`page` 默认 1，`size` 默认 10（最大 100），返回 `{ records, total, page, size }`。
- **时间格式**：ISO-8601 本地时间（如 `2026-12-25T19:30:46.132`），统一使用 `Asia/Shanghai`。

## 一、认证与用户中心

| 方法 | 路径 | 权限 | 说明 |
|---|---|---|---|
| GET | `/api/health` | 公开 | 健康检查 |
| POST | `/api/auth/sms-code` | 公开 | 发送注册验证码：`{ phone }`；校验 11 位手机号格式与未注册，返回 `{ expiresIn, resendAfter, demoCode }`；当前演示通道不接第三方短信，验证码固定为 `111111`（可通过 `MOCK_SMS_CODE` 配置），Redis 保存 5 分钟、60 秒重发冷却，受认证接口限流 |
| POST | `/api/auth/password-reset/sms-code` | 公开 | 发送找回密码验证码：`{ phone }`；校验手机号格式且已注册（未注册返回 404「该手机号尚未注册，请核对手机号或先注册账号」），返回 `{ expiresIn, resendAfter, demoCode }`；使用独立 Redis 验证码/冷却键，演示环境验证码固定 `111111`，受认证接口限流 |
| POST | `/api/auth/password-reset` | 公开 | 通过手机号验证码重置密码：`{ phone, smsCode, newPassword }`（新密码 6–64 位且不能与原密码相同）；校验通过后更新密码并消耗验证码，旧密码立即失效，使用新密码登录；受认证接口限流 |
| POST | `/api/auth/register` | 公开 | 注册买家账号（默认 `USER`）：`{ username, phone, smsCode, password, nickname? }`；`username` 为 3-30 位字母/数字/下划线账号，`phone` 为 11 位唯一手机号，`smsCode` 必须为已发送且未使用的验证码；账号与手机号不允许互相冲突；昵称选填，默认同账号 |
| POST | `/api/auth/login` | 公开 | 登录：`{ username, password }`，其中 `username` 字段可填**账号或手机号**；返回 access/refresh token 与用户信息（含账号、手机号、角色、`shopId`） |
| POST | `/api/auth/refresh` | 公开 | 轮换刷新令牌（旧 refresh token 立即失效） |
| POST | `/api/auth/logout` | 登录 | access token 加入 Redis 黑名单并吊销 refresh token |
| GET | `/api/auth/me` | 登录 | 当前用户信息（含账号与手机号） |
| GET / PUT | `/api/user/profile` | 登录 | 查看个人资料（账号、手机号、昵称、注册时间）/ 修改昵称（1–50 字符） |
| PUT | `/api/user/password` | 登录 | 修改密码（校验原密码；新密码 6–64 位且不能与原密码相同） |
| GET / POST | `/api/user/addresses` | 登录 | 收货地址列表 / 新增地址（最多 20 个，首个自动默认） |
| PUT / DELETE | `/api/user/addresses/{id}` | 登录（仅本人） | 编辑 / 删除地址（不存在或非本人返回 404） |
| PUT | `/api/user/addresses/{id}/default` | 登录（仅本人） | 设为默认地址（同时取消其它默认） |
| GET | `/api/favorites?page=&size=` | 登录 | 我的收藏分页（含商品当前价格、分类、库存状态、销量 `salesCount`、是否在售） |
| POST / DELETE | `/api/favorites/{productId}` | 登录 | 收藏（需在售，重复收藏幂等）/ 取消收藏（幂等） |
| GET | `/api/favorites/{productId}/status` | 登录 | 查询商品是否已收藏 |
| GET | `/api/seller-applications/me` | 登录 | 当前账号最近一次开店申请（无申请时为空） |
| POST | `/api/seller-applications` | 登录（非管理员） | 提交开店申请（`shopName`、`description`），待管理员审核 |

## 二、商品、分类与评价（公开）

| 方法 | 路径 | 权限 | 说明 |
|---|---|---|---|
| GET | `/api/categories` | 公开 | 分类列表 |
| GET | `/api/products?page=&size=&categoryId=&shopId=&keyword=&sort=&minPrice=&maxPrice=&inStockOnly=` | 公开 | 在售商品分页；`shopId` 仅返回该店铺在售商品；`sort` 支持 `default`/`newest`/`sales_desc`/`price_asc`/`price_desc`；价格为闭区间；`price` 为启用 SKU 最低价，`stock` 为启用 SKU 库存之和，`skus` 为启用规格列表；返回含 `salesCount` |
| GET | `/api/products/recommendations?keywords=&limit=16` | 公开 | 个性化推荐（关键词加权 + 有货优先 + 销量兜底，`limit` 1–24，不落库关键词） |
| GET | `/api/products/{id}` | 公开 | 在售商品详情；`skus[]` 包含 `id`、`specs[{name,value}]`、`specSummary`、`price`、`stock`、`imageUrl`、`enabled`，供详情页规格选择与结算校验 |
| GET | `/api/shops?keyword=` | 公开 | 启用店铺列表（按在售商品数倒序、id 升序）：`{ id, name, description, productCount }`；`keyword` 匹配店铺名称或简介；不返回卖家用户 ID、状态等内部字段 |
| GET | `/api/shops/{id}` | 公开 | 启用店铺公开信息：`{ id, name, description, productCount }`（`productCount` 为在售商品数）；不存在或非启用返回 404「店铺不存在」 |
| GET | `/api/products/{productId}/reviews?page=&size=` | 公开 | 商品评价分页 + 平均分/评价数（只暴露昵称） |
| POST | `/api/orders/{orderId}/items/{itemId}/review` | 登录（仅本人已完成订单） | 评价订单商品（1–5 星 + 文本），每个订单商品仅一次 |

## 三、购物车、订单、支付、优惠券与积分

| 方法 | 路径 | 权限 | 说明 |
|---|---|---|---|
| GET | `/api/cart` | 登录 | 查看购物车（每条按 SKU 返回 `skuId`、`skuName`、价格、小计、库存状态） |
| POST | `/api/cart/items` | 登录 | 加入购物车：`{ productId, skuId?, quantity }`；未传 `skuId` 时取该商品首个启用规格以兼容旧调用；校验在售、规格归属与库存、自有店铺限制 |
| PUT / DELETE | `/api/cart/items/{skuId}` | 登录 | 修改数量 / 移除规格行（优先按 `skuId` 匹配；兼容旧调用时回退按 `productId` 匹配首行） |
| DELETE | `/api/cart` | 登录 | 清空购物车 |
| POST | `/api/orders` | 登录 | 异步下单受理：`items[{ productId, skuId?, quantity }]` + 收货信息，可选 **`shopCoupons[{ shopId, userCouponIds[] }]`（按店铺选券，每个店铺最多 3 张可叠加券，同一张券不能用于多个店铺）**、`seckillId`、`Idempotency-Key`；兼容旧 `userCouponId`/`userCouponIds` 整单字段（仅单店铺订单可用，多店铺订单需按店铺传 `shopCoupons`；不能与 `shopCoupons` 同时提交）；未传 `skuId` 时取首个启用规格；按 SKU 校验在售/限购/价格并预扣库存，将消息写入 `order_outbox` 后立即尝试投递 RabbitMQ，返回 `{ orderNo, status: "CREATING" }`；发布失败保留 `PENDING` 由定时任务重试，达到最大次数标记 `DEAD` 并释放预扣库存/优惠券/秒杀名额与标记受理失败 |
| GET | `/api/orders/submissions/{orderNo}` | 登录（仅本人） | 查询异步下单结果；完成后返回 `{ id, orderNo, status }`，失败返回业务错误 |
| GET | `/api/orders?page=&size=&status=` | 登录（仅本人） | 我的订单分页（父订单 + `subOrders[]` 店铺发货单：`id`/`subOrderNo`/`shopId`/`shopName`/`status`/`originalAmount`/`discountAmount`/`totalAmount`/`refundedAmount`/`paidAt`/`shippedAt`/`logisticsCompany`/`logisticsNo`/`receivedAt`/`completedAt`/`cancelledAt`/`items`；订单项含 `skuId`/`skuName` 规格快照、是否已评价及 `subOrderId`/`subOrderNo`/`shopName`/`subOrderStatus`/`refundedQuantity`/`returnableQuantity`；订单本身带 `refundedAmount`；优惠券按店铺实收比例分摊到发货单） |
| GET | `/api/orders/active-count` | 登录 | 未处理父订单数量（`PENDING_PAYMENT` / `PAID` / `SHIPPED`），用于头像菜单数字提示 |
| GET | `/api/orders/{id}` | 登录（仅本人） | 订单详情（含规格快照、各店铺 `subOrders[]` 发货单、发货物流 `logisticsCompany/logisticsNo` 与退款字段） |
| POST | `/api/orders/{id}/pay` | 登录（仅本人） | 模拟支付（`MOCK` 渠道），重复支付返回同一支付流水 |
| POST | `/api/orders/{id}/cancel` | 登录（仅本人） | 取消待支付订单，回补库存并释放优惠券/秒杀名额，父订单与全部发货单置为 `CANCELLED`；重复取消幂等 |
| POST | `/api/orders/{orderId}/sub-orders/{subOrderId}/confirm` | 登录（仅本人） | 按店铺对已发货发货单确认收货：仅该子单 `SHIPPED` 可确认，子单变 `COMPLETED` 并记录 `receivedAt/completedAt`；全部子单完成后父订单变 `COMPLETED`；重复确认幂等，非本人订单 404「订单不存在」，子单不存在 404「发货单不存在」 |
| GET | `/api/coupons` | 公开（登录后附带已领状态） | 活动优惠券列表：名称/门槛/优惠金额/有效期/`claimed`/`claimState`/`scopeType`/`scopeId`/`scopeName`/`stackable`/`excludeSeckill`；不返回发行与已领数量 |
| POST | `/api/coupons/{id}/claim` | 登录 | 领取优惠券（领券中心每人每券限 1 张；仅检查 `claim_token='CLAIM'` 的领取记录，Redis Lua 防超发限领 + 数据库唯一索引 `(user_id, coupon_id, claim_token='CLAIM')` 兜底；积分兑换获得的同款券 `claim_token=NULL` 不影响领券中心「未领取」状态与领取资格） |
| GET | `/api/coupons/mine` | 登录 | 我的优惠券（`UNUSED` / `LOCKED` / `USED` / `EXPIRED`，含使用时间、适用范围与叠加属性） |
| GET | `/api/coupons/checkout?amount=` | 登录 | **兼容旧结算接口**：仅按总金额估算；全场券可用，指定分类/商品/店铺券因缺少商品明细返回不可用 |
| POST | `/api/coupons/checkout/preview` | 登录 | 结算按店铺券试算：`{ items[{ productId, skuId?, quantity }], seckillId?, shopCoupons[{ shopId, userCouponIds[] }]? }`（兼容旧 `selectedUserCouponIds`，仅单店铺订单可用）；与下单共用同一套商品可售/SKU/秒杀活动与限购/库存校验（不满足返回与下单一致的 400/404/409 文案）；返回 `shopGroups[]`（每个店铺订单的 `shopId/shopName/originalAmount/discountAmount/payableAmount/coupons[]/appliedCoupons[]/selectedUserCouponIds`，折扣仅在所属店铺内计算，`SHOP` 券不展示到其他店铺）、顶层 `coupons[]`、`appliedCoupons[]`（含 `shopId/shopName`）、`selectedUserCouponIds`、`originalAmount`、`discountAmount`、`payableAmount`、`maxStackable`（3）；每店最多 3 张可叠加券、不可叠加券与其他券同用/范围/门槛不符/同券跨店/多店使用旧整单参数均返回 400 |
| GET | `/api/points/overview` | 登录（`USER` / `SELLER`；管理员 403） | 我的积分概览：`balance`、`totalEarned`、`totalSpent`、`orderPointsPerYuan`、`checkin{checkedToday, streakDays, cycleDay, todayPoints, rewards[]}`、`game{dailyLimit, playedToday, remaining, rewards[]}` |
| GET | `/api/points/ledger?page=&size=` | 登录（`USER` / `SELLER`） | 我的积分流水分页（按时间倒序）：`id`、`changeAmount`、`balanceAfter`、`bizType`（`ORDER_REWARD`/`CHECKIN`/`GAME_SPIN`/`POINTS_EXCHANGE`/`ADMIN_ADJUST`）、`description`、`createdAt` |
| POST | `/api/points/checkin` | 登录（`USER` / `SELLER`） | 每日签到：每天 1 次，按当前签到奖励周期发放（默认 7 日 `5/5/5/5/5/5/20`）；重复签到返回 409「今日已签到，请明天再来」；返回 `points` 与更新后的 `overview` |
| POST | `/api/points/game/spin` | 登录（`USER` / `SELLER`） | 每日幸运转盘：服务端从当前奖池随机抽奖（默认 `1,2,3,4,5,6,8,10`，每日 1 次）；次数用完返回 409「今日抽奖次数已用完，请明天再来」；返回 `rewardPoints`、`rewardIndex`、`overview` |
| GET | `/api/points/rewards` | 登录（`USER` / `SELLER`） | 启用中的兑换奖励列表：`id`、`name`、`rewardType`（`COUPON`/`PRODUCT`）、`description`、`imageUrl`、`pointsCost`、`perUserLimit`（周期内次数）、`limitPeriod`（`NONE` 不限 / `DAILY` 每日 / `WEEKLY` 每周）、`userRedeemedCount`（累计次数）、`periodRedeemedCount`（当前周期已兑次数）、`available`（是否有库存）、`limitReached`（当前周期是否已达上限）；排序规则：未达当前周期上限的奖励在前，已达标（`limitReached=true`）的奖励排在最后，同组保持 `sortOrder`/`id` 顺序；不返回剩余库存数字 |
| POST | `/api/points/redemptions` | 登录（`USER` / `SELLER`） | 兑换奖励：`{ rewardId, addressId? , receiverName?, receiverPhone?, receiverAddress? }`；优惠券奖励自动发放至「我的优惠券」，**允许已拥有同款优惠券时继续兑换并同时持有多张**（每次兑换生成独立用户券）；实物奖励需选择地址簿地址或填写完整收货信息；校验奖励启用、库存、当前周期兑换次数（按 `Asia/Shanghai` 自然日 / 周一 00:00 起的自然周）与积分余额：每日用完返回 409「该奖励今日兑换次数已用完，请明天再来」，每周用完返回 409「该奖励本周兑换次数已用完，请下周再来」；返回 `redemption` 与最新 `overview` |
| GET | `/api/points/redemptions?page=&size=` | 登录（`USER` / `SELLER`） | 我的兑换记录分页（按时间倒序）：`id`、`rewardId`、`rewardName`、`rewardType`、`pointsCost`、`status`（`COMPLETED` 已发放 / `PENDING_SHIPMENT` 待发货 / `SHIPPED` 已发货 / `RECEIVED` 已完成）、收货信息、`shippedAt`、`createdAt` |
| POST | `/api/points/redemptions/{id}/confirm` | 登录（仅本人） | 实物奖励兑换记录确认收货：仅本人 `SHIPPED` 状态可确认一次，成功后状态变为 `RECEIVED`（已完成）；记录不存在或非本人返回 404「兑换记录不存在，请刷新后重试」，状态不满足返回 409「该兑换记录当前不可确认收货，请刷新后重试」 |
| POST | `/api/orders/{orderId}/items/{itemId}/returns` | 登录（仅本人，`USER`/`SELLER`） | 申请售后：`{ quantity, reason, description?, returnType?, evidenceImages? }`（数量不超过可退数量，原因须为启用中的配置原因 ≤100 字，说明 ≤500 字，`evidenceImages` 最多 3 张本地凭证 URL）；`returnType` 缺省 `RETURN_REFUND`：已发货/已完成发货单可申请「退货退款」，`REFUND_ONLY` 仅未发货（子单 `PAID`）可申请「仅退款」；创建 `PENDING_REVIEW` 售后单，按商品实付（商品小计 - 子单优惠按原价比例分摊）预估退款金额，并保存店铺当前退货地址与凭证图片；每订单项可多次部分数量申请，活动/待审核数量占用可退数量 |
| GET | `/api/returns/reasons` | 公开 | 启用中的售后原因列表（按 `sortOrder`/`id` 升序）：`{ id, label, sortOrder, enabled }`；买家申请弹窗使用 |
| GET | `/api/returns?page=&size=&status=` | 登录（仅本人，`USER`/`SELLER`） | 我的售后记录分页（按申请时间倒序）；状态 `PENDING_REVIEW` 待审核 / `APPROVED` 待买家退货（仅退货退款）/ `RETURNING` 待商家收货 / `COMPLETED` 已完成 / `REJECTED` 已拒绝 / `CANCELLED` 已取消；返回退货单快照、`returnType`、`returnAddress`、`autoClosed`、凭证 `evidenceImages`、商品、数量/购买数量、退款金额、原因/说明/拒绝原因、退货物流、扣回积分与各节点时间 |
| GET | `/api/returns/{id}` | 登录（仅本人，`USER`/`SELLER`） | 售后单详情；非本人或不存在 404「退货申请不存在」 |
| POST | `/api/returns/{id}/cancel` | 登录（仅本人，`USER`/`SELLER`） | 撤销待审核或待买家退货的申请（`PENDING_REVIEW`/`APPROVED → CANCELLED`），释放占用可退数量；重复撤销幂等；已寄回/已完成/已拒绝返回 409「当前退货申请状态不可取消」；仅退款不支持填写物流，调用 ship 返回 409「仅退款申请无需填写退货物流」 |
| POST | `/api/returns/{id}/ship` | 登录（仅本人，`USER`/`SELLER`） | 退货退款审核通过后填写退货物流：`{ logisticsCompany, logisticsNo }`，仅 `RETURN_REFUND` 且 `APPROVED → RETURNING` 可提交并记录 `returnedAt`，通知卖家；非 `APPROVED` 返回 409「仅审核通过的退货申请可填写退货物流」 |
| POST | `/api/uploads/returns` | `USER`/`SELLER` | 上传售后凭证图片（`multipart/form-data`，字段 `file`）：仅 JPG/PNG/WEBP/GIF，单张 ≤5MB；随机文件名保存到 `${UPLOAD_DIR}/evidence/`，返回 `{ url }`（`/api/uploads/evidence/{uuid}.{ext}`）；`GET /api/uploads/evidence/**` 公开读取 |

## 四、秒杀（公开活动）

| 方法 | 路径 | 权限 | 说明 |
|---|---|---|---|
| GET | `/api/seckill/activities` | 公开 | 进行中/即将开始/已抢光活动列表：商品、绑定规格（`skuId`/`skuName`）、规格原价、秒杀价、每人限购、起止时间、展示状态；不返回总量/已抢/库存 |
| GET | `/api/seckill/activities/{id}` | 公开 | 秒杀活动详情（含绑定规格，不返回内部数量） |

## 五、卖家工作台（仅 `SELLER`）

| 方法 | 路径 | 权限 | 说明 |
|---|---|---|---|
| GET / POST | `/api/seller/products` | 卖家 | 本店铺商品分页 / 新增商品（默认下架，归属当前卖家店铺）；请求体支持 `skus[{ specs, price, stock, imageUrl }]`，省略时按单个默认规格创建 |
| GET | `/api/seller/orders?page=&size=&status=&keyword=` | 卖家 | 本店铺发货单分页（按 `order_sub_orders.shop_id = 当前卖家店铺` 隔离）：每条 `id` 为发货单 ID，返回 `subOrderNo`、`orderId`、`orderNo`、`status`、`originalAmount`、`discountAmount`、`ownAmount`（优惠分摊后本店原实收）、`refundedAmount`、`netAmount`（扣除已退款后的净额）、`ownQuantity`、买家收货人/电话/地址、节点时间、`logisticsCompany/logisticsNo` 与本店商品明细（每项含 `refundedQuantity`、`shippableQuantity`）；`keyword` 匹配发货单号、父订单号或本店商品名称；`status` 非法返回 400 |
| POST | `/api/seller/orders/{id}/ship` | 卖家 | 对本店铺已支付发货单发货：请求体 `{ logisticsCompany, logisticsNo }`（均必填、≤100 字，保存到发货单并在买家订单、卖家/管理员订单中展示；为兼容旧调用请求体可省略，此时物流字段为空）；仅 `PAID` 可发货，跨店铺/不存在返回 404「发货单不存在」，重复发货幂等；已全额退款的发货单返回 409「该发货单已全额退款，无需发货」；发货后该子单 `SHIPPED`、向买家发送含物流信息的通知；当订单所有未取消子单均 `SHIPPED`/`COMPLETED` 时按进度同步父订单；部分仅退款后仍可发出剩余商品 |
| GET | `/api/seller/orders/stats` | 卖家 | 本店铺经营统计：`totalOrders`（发货单数）、各状态数量、`totalSalesAmount`/`todaySalesAmount`（**净销售额**：已支付/已发货/已完成发货单实收减去已退款金额，已全额退款的取消子单不计入销售额，今日按 `Asia/Shanghai` 支付时间统计）、`refundAmount`（累计已退款金额）、`refundRate`（退款金额占含退款前成交额百分比，两位小数） |
| GET / PUT | `/api/seller/shop` | 卖家 | 查看 / 更新本店铺设置：`{ shopId, shopName, returnAddress }`；`returnAddress` ≤255 字，用于买家申请退货退款时快照展示退货寄回地址 |
| GET / PUT | `/api/seller/products/{id}` | 卖家 | 查看 / 编辑自己店铺商品（跨店铺 404）；返回启用 SKU 列表；传入 `skus` 时按规格组合同步增改/停用旧规格；无手机号（账号登录） |
| PATCH | `/api/seller/products/{id}/status` | 卖家 | 自己店铺商品上下架（上架直接生效） |
| GET / PUT | `/api/seller/products/{id}/inventory` | 卖家 | 查看 / 按汇总值调整商品总库存（兼容接口；差额分配到启用规格并同步汇总） |
| PUT | `/api/seller/products/{id}/skus/{skuId}/inventory` | 卖家 | 调整指定启用规格的库存（`{ stock }`），返回该规格库存与商品总库存；跨店铺/已停用规格 404 |
| GET | `/api/seller/reviews?page=&size=&productId=&rating=&keyword=&replied=` | 卖家 | 仅本店铺商品评价分页与筛选 |
| PUT / DELETE | `/api/seller/reviews/{id}/reply` | 卖家 | 回复/编辑或删除本店铺评价的商家回复（跨店铺 404） |
| GET | `/api/seller/chat/conversations?page=&size=` | 卖家 | 本店铺会话分页（含买家、商品、未读数） |
| GET / POST | `/api/seller/chat/conversations/{id}/messages` | 卖家 | 本店铺会话消息 / 回复买家（跨店铺 404） |
| POST | `/api/seller/chat/conversations/{id}/read` | 卖家 | 卖家侧标记已读 |
| GET | `/api/seller/chat/unread-count` | 卖家 | 本店铺未读消息总数 |
| GET | `/api/seller/returns?page=&size=&status=&keyword=` | 卖家 | 本店铺售后申请分页（按店铺隔离，按申请时间倒序）；`status` 支持六种状态，`keyword` 匹配售后单号/订单号/商品名称；返回类型 `returnType`、退货地址、自动关闭标记、凭证图片、买家账号及收货信息、退款金额、原因/说明/退货物流/扣回积分与节点时间 |
| GET | `/api/seller/returns/{id}` | 卖家 | 本店铺售后单详情；跨店铺或不存在 404「退货申请不存在」 |
| POST | `/api/seller/returns/{id}/approve` | 卖家 | 同意售后：`RETURN_REFUND` 仅 `PENDING_REVIEW → APPROVED`（重复同意幂等，其他状态 409「当前退货申请状态不可审核」）并通知买家填写退货物流；`REFUND_ONLY` 仅未发货 `PENDING_REVIEW` 可同意，**直接完成模拟退款**（`COMPLETED`，执行库存/销量/积分联动并通知买家）；若发货单已发货则返回 409「订单已发货，无法继续仅退款，请拒绝后由买家申请退货退款」 |
| POST | `/api/seller/returns/{id}/reject` | 卖家 | 拒绝售后：`{ reason }`（必填 ≤200 字），`PENDING_REVIEW → REJECTED`（重复拒绝幂等），记录拒绝原因并通知买家 |
| POST | `/api/seller/returns/{id}/receive` | 卖家 | 确认收到退货并完成模拟退款：仅 `RETURNING → COMPLETED`（重复确认幂等），按商品实付与尾差校准写入最终 `refundAmount`，回补 SKU 库存/汇总库存/Redis、回退商品销量、按累计退款比例扣回该订单购物积分（不超过已返积分与当前余额，余额不足时扣至 0，记 `ORDER_REFUND` 流水），更新订单/子单 `refundedAmount` 与订单项 `refundedQuantity`，不返还优惠券，通知买家；退货退款完成后订单/子单主状态不变 |

## 六、实时聊天（买家侧）

| 方法 | 路径 | 权限 | 说明 |
|---|---|---|---|
| GET | `/api/chat/conversations?page=&size=` | `USER` / `SELLER` | 我的会话分页（店铺、商品、最后消息、未读数） |
| POST | `/api/chat/conversations` | `USER` / `SELLER` | 按 `productId` 发起或复用会话（不能咨询自己店铺） |
| GET | `/api/chat/conversations/{id}/messages?afterId=&limit=` | 买家（仅本人会话） | 最近/增量消息（默认 50 条升序，limit 1–100） |
| POST | `/api/chat/conversations/{id}/messages` | 买家（仅本人会话） | 发送消息（1–1000 字，落库后 WebSocket 推送双方） |
| POST | `/api/chat/conversations/{id}/read` | 买家（仅本人会话） | 标记已读并清零买家未读、更新对方消息已读时间 |
| GET | `/api/chat/unread-count` | `USER` / `SELLER` | 买家未读消息总数 |
| WS | `/ws`（STOMP） | JWT in CONNECT header | 订阅 `/user/queue/chat` 接收 `MESSAGE` / `READ` 实时事件 |

## 七、通知、运营内容与搜索

| 方法 | 路径 | 权限 | 说明 |
|---|---|---|---|
| GET | `/api/notifications?page=&size=&unreadOnly=` | 登录 | 我的通知分页（可按未读筛选，按时间倒序） |
| GET | `/api/notifications/unread-count` | 登录 | 我的未读通知总数 |
| POST | `/api/notifications/{id}/read` | 登录（仅本人通知） | 单条标为已读（幂等；他人通知 404） |
| POST | `/api/notifications/read-all` | 登录 | 全部标为已读，返回 `updated` 条数 |
| GET | `/api/site-contents?type=BANNER\|ANNOUNCEMENT\|POPUP` | 公开 | 获取启用且在生效期内的 Banner / 公告 / 弹窗 |
| GET | `/api/search/hot?limit=8` | 公开 | 热搜关键词列表（Redis ZSET 按搜索次数倒序，仅返回关键词，不足时静态兜底，limit 1–20） |
| POST | `/api/search/records` | 公开 | 记录一次搜索关键词（1–50 字），对应 Redis 热搜计数 +1 |

## 八、平台管理后台（仅 `ADMIN`）

| 方法 | 路径 | 说明 |
|---|---|---|
| GET / POST | `/api/admin/products` | 全部店铺商品分页（筛选/关键字/状态）/ 新增商品（支持 `skus` 多规格，省略时单个默认规格；新商品归入平台默认卖家店铺，由该店铺卖家负责发货） |
| GET / PUT | `/api/admin/products/{id}` | 商品详情（含启用 SKU）/ 编辑（传入 `skus` 时同步规格组合，省略时兼容更新单规格价格） |
| PATCH | `/api/admin/products/{id}/status` | 商品上下架 |
| GET / PUT | `/api/admin/products/{id}/inventory` | 查看 / 按汇总值调整库存（兼容接口） |
| PUT | `/api/admin/products/{id}/skus/{skuId}/inventory` | 调整指定启用规格的库存（`{ stock }`） |
| POST / PUT / DELETE | `/api/admin/categories`、`/api/admin/categories/{id}` | 新增 / 编辑 / 删除分类（分类下有商品禁止删除） |
| GET | `/api/admin/orders?page=&size=&status=&keyword=` | 订单分页（关键字匹配订单号；返回父订单与 `subOrders[]` 店铺发货进度） |
| GET | `/api/admin/orders/{id}` | 订单详情（含各店铺发货单、金额与节点时间） |
| POST | `/api/admin/orders/{id}/ship` | 固定返回 403「商城订单由卖家负责发货，管理员仅管理积分兑换奖品发货」（管理员仅保留 `POST /api/admin/points/redemptions/{id}/ship`） |
| GET | `/api/admin/reviews?page=&size=&productId=&rating=&keyword=&replied=` | 评价分页（按商品/评分/回复状态/关键字） |
| PUT / DELETE | `/api/admin/reviews/{id}/reply` | 发布/编辑 / 删除商家回复（内容 1–500 字） |
| GET | `/api/admin/dashboard/overview` | 运营看板聚合（用户/商品/订单/销售额/评价/近 7 日销售趋势/热销 Top5 + 售后字段 `todayReturnApplications`、`pendingReturns`、`completedReturns`、`totalRefundAmount`、`todayRefundAmount`、`returnRate`、`refundTrend[]` 近 7 日退款趋势） |
| GET / POST | `/api/admin/sellers` | 卖家/店铺分页 / 直接创建卖家账号与店铺 |
| GET | `/api/admin/seller-applications?page=&size=&status=&keyword=` | 开店申请分页与筛选 |
| POST | `/api/admin/seller-applications/{id}/approve` | 通过申请：创建店铺并升级申请人为 `SELLER` |
| POST | `/api/admin/seller-applications/{id}/reject` | 驳回申请（`reviewRemark` 必填）并通知申请人 |
| GET / POST | `/api/admin/site-contents` | 运营内容分页 / 新建 |
| GET / PUT / DELETE | `/api/admin/site-contents/{id}` | 内容详情 / 编辑 / 删除 |
| PATCH | `/api/admin/site-contents/{id}/status` | 启用 / 停用内容 |
| GET / POST | `/api/admin/coupons` | 优惠券分页（状态/关键字/`scopeType=ALL\|CATEGORY\|PRODUCT\|SHOP`/`stackable=true\|false` 筛选，返回 `scopeType/scopeId/scopeName/stackable/excludeSeckill`）/ 新建优惠券（支持全场 `ALL`、指定分类 `CATEGORY`、指定商品 `PRODUCT`、指定店铺 `SHOP` 单范围 + `scopeId`，`stackable` 可叠加开关、`excludeSeckill` 排除秒杀） |
| PUT | `/api/admin/coupons/{id}` | 编辑优惠券（发行数量不可小于已领数量；已被领取的券锁定 `scopeType/scopeId/stackable/excludeSeckill`，尝试修改返回 400 并提示新建优惠券；更新后重置库存缓存） |
| PATCH | `/api/admin/coupons/{id}/status` | 启用 / 停用优惠券 |
| GET / POST | `/api/admin/seckill/activities` | 秒杀活动分页（状态/关键字）/ 新建活动（绑定 `productId` 与 `skuId`，省略 `skuId` 时取首个启用规格） |
| PUT | `/api/admin/seckill/activities/{id}` | 编辑秒杀活动（已有用户参与时不可更换商品或规格，数量不可小于已抢数量；秒杀价需低于所选 SKU 价格且数量不超过该 SKU 库存） |
| PATCH | `/api/admin/seckill/activities/{id}/status` | 启用 / 停用秒杀活动 |
| GET / PUT | `/api/admin/points/rules` | 查看 / 更新积分规则（`orderPointsPerYuan`、`checkinRewards[]`、`gameRewards[]`、`gameDailyLimit`）；保存后写入 `points_rules` 并立即覆盖 `POINTS_*` 默认值 |
| GET / POST | `/api/admin/points/rewards` | 兑换奖励分页（状态/类型/关键字筛选，含库存、已兑、周期次数、兑换频率 `limitPeriod`、排序与兑换目标名称）/ 新建奖励（选择优惠券或指定商品，校验目标存在；`limitPeriod` 支持 `NONE`/`DAILY`/`WEEKLY`，省略默认 `DAILY`） |
| PUT | `/api/admin/points/rewards/{id}` | 编辑兑换奖励（已有兑换记录时不可更换奖励类型或兑换目标；可修改 `limitPeriod` 与周期次数）；`PATCH /rewards/{id}/status` 启用/停用 |
| GET | `/api/admin/points/redemptions?page=&size=&status=&keyword=` | 兑换记录分页（状态筛选支持 `COMPLETED`/`PENDING_SHIPMENT`/`SHIPPED`/`RECEIVED`；关键字匹配奖励名、收货人、电话），返回用户账号、奖励快照、收货信息与状态 |
| POST | `/api/admin/points/redemptions/{id}/ship` | 实物奖励兑换记录标记已发货（仅 `PENDING_SHIPMENT` 可发货，重复发货返回 409） |
| POST | `/api/admin/points/adjust` | 管理员手动调整用户积分：`{ username, points, reason }`，`points` 不可为 0、扣减不可超过余额，写入 `ADMIN_ADJUST` 流水并返回调整后余额 |
| GET | `/api/admin/returns?page=&size=&status=&shopId=&keyword=` | 只读查看全部店铺售后申请分页（可筛选状态/店铺，`keyword` 匹配售后单号/订单号/商品名称/店铺名称）；管理员无处理操作 |
| GET | `/api/admin/returns/{id}` | 只读查看售后详情（含类型、店铺、买家、收货信息、商品、金额、凭证、退货地址、物流与节点时间） |
| GET / POST | `/api/admin/return-reasons` | 查看全部退货原因（含停用）/ 新增原因：`{ label, sortOrder?, enabled? }`（label 唯一 ≤100 字） |
| PUT | `/api/admin/return-reasons/{id}` | 编辑原因名称、排序与启用状态（停用后买家申请不可再选，历史申请保留原文字） |

## 九、监控与健康检查

| 方法 | 路径 | 权限 | 说明 |
|---|---|---|---|
| GET | `/api/health` | 公开 | 服务健康检查 |
| GET | `/actuator/health`、`/actuator/metrics` | 公开 | Spring Boot 健康与指标 |
| GET | `/actuator/prometheus` | 公开 | Prometheus 抓取指标（HTTP/JVM/Redis/RabbitMQ + `flashmall_*` 自定义指标） |

## 订单状态、库存与核心规则

### 账号、手机号与验证码规则（M17）

- 用户表新增 `phone` 唯一字段；存量账号手机号为空，仍可使用原账号登录；新注册账号要求「账号 + 手机号」都必填，昵称选填（默认同账号）。
- 账号与手机号互斥占用：账号不能与任何已有用户的手机号相同，手机号也不能与任何已有用户的账号相同，避免登录标识歧义；登录时先按账号查找，未命中再按手机号查找，并校验密码。
- 注册验证码：`POST /api/auth/sms-code` 校验手机号格式为 `1[3-9]` 开头 11 位且未注册；同一手机号 60 秒内不可重复发送，验证码有效期 5 分钟，验证成功后立即从 Redis 消耗；演示环境不接短信服务商，固定返回/提示 `111111`，通过 `MOCK_SMS_CODE` 可配置（接入真实短信时替换 `SmsCodeService.sendRegisterCode` 的发送实现即可）。
- 验证码接口与登录/注册/刷新共用按 IP 的认证限流桶；验证码错误返回 400「验证码不正确，请重新输入」，未发送或过期返回 400「验证码已失效，请重新获取」，频繁发送返回 429。
- 找回密码：`POST /api/auth/password-reset/sms-code` 仅向已注册手机号发送独立验证码（Redis 键 `flashmall:auth:sms:reset:code:{phone}` 与独立冷却键，不与注册验证码混用）；`POST /api/auth/password-reset` 校验手机号、6 位验证码、新密码 6–64 位且不能与原密码相同，成功后立即消耗验证码并更新 BCrypt 密码哈希；旧密码登录返回 401，新密码可正常登录，验证码复用返回「验证码已失效，请重新获取」。

### 积分系统规则（V16–V18 / M19–M20）

- **账户与流水**：`points_accounts` 每用户一条（`balance/total_earned/total_spent`），`points_ledger` 只追加（`change_amount` 正为获得、负为消耗，记录 `balance_after`、`biz_type`、`biz_id`、`description`），唯一约束 `(user_id, biz_type, biz_id)` 保证幂等；所有写操作在同一事务内先 `INSERT ... ON DUPLICATE KEY UPDATE` 保证账户存在并 `SELECT ... FOR UPDATE` 锁账户行，再更新余额与插入流水，防止并发丢失更新。`biz_type` 包含 `ORDER_REWARD`、`CHECKIN`、`GAME_SPIN`、`POINTS_EXCHANGE`、`ADMIN_ADJUST`。
- **购物返积分（B1）**：支付成功时在支付事务内按订单实付金额 `totalAmount` 计算 `floor(totalAmount × 当前每元积分规则)`（默认每 ¥1 = 1 积分，不足 1 元向下取整），秒杀订单同样按实付金额计算；`biz_type=ORDER_REWARD`，`biz_id=orderId`，重复支付/重复回调不会重复发放；订单实付为 0 时不产生流水。
- **每日签到（C1）**：每日 0 点按 `Asia/Shanghai` 切换；每天 1 次，唯一 `(user_id, checkin_date)` 兜底；默认 7 天周期奖励 `5,5,5,5,5,5,20`（连续第 7 天 20 分，之后进入下一周期第 1 天；断签或漏签一天后从第 1 天重新计算）；`points_checkins` 保存连续天数与本次积分，`biz_type=CHECKIN`，`biz_id=yyyy-MM-dd`。
- **每日幸运转盘（D1）**：服务端从当前奖池等概率抽取，默认奖励 `1,2,3,4,5,6,8,10`、每日 1 次；用账户锁 + 当日流水数 + 唯一业务键防并发超抽；`biz_type=GAME_SPIN`，`biz_id=yyyy-MM-dd-序号`。
- **规则配置（E1 → 后台可编辑，V17）**：默认值来自 `POINTS_PER_YUAN`、`POINTS_CHECKIN_REWARDS`、`POINTS_GAME_REWARDS`、`POINTS_GAME_DAILY_LIMIT`；`points_rules` 单行（`id=1`）保存管理员在 `/admin/points` 修改的规则，存在且有效时立即覆盖环境变量默认值，无需重启。
- **积分兑换（M20，V17–V18）**：`points_rewards` 定义兑换奖励（类型 `COUPON` 绑定 `coupon_id` 或 `PRODUCT` 绑定 `product_id`，所需积分、库存、`per_user_limit` 与 `limit_period`（`NONE` 不限 / `DAILY` 每日 / `WEEKLY` 每周，默认每日）、排序、启停）；`points_redemptions` 保存兑换快照与状态，并按 `(user_id, reward_id, created_at)` 建索引支持周期计数。兑换在同一事务内锁积分账户、校验奖励启用/当前周期次数/余额、原子扣减奖励库存（`stock >= 1` 条件更新，防超兑），扣减积分并写 `POINTS_EXCHANGE` 流水。优惠券奖励自动核销券模板库存并创建 `UNUSED` 用户券：**不校验是否已拥有同款、允许同时持有多张相同优惠券**（`user_coupons` 的旧唯一索引 `(user_id, coupon_id)` 已在 V18 调整为 `(user_id, coupon_id, claim_token)`；领券中心使用 `claim_token='CLAIM'` 仍保持每人每券限领 1 张，积分兑换 `claim_token=NULL` 可多次生成独立券记录；事务提交后清除券库存缓存）；实物奖励需地址簿地址或完整收货人/电话/地址，初始状态 `PENDING_SHIPMENT`，后台发货后变 `SHIPPED` 并记录 `shippedAt`。周期计数以 `Asia/Shanghai` 为准：`DAILY` 为当天 00:00 起，`WEEKLY` 为本周一 00:00 起；次数用完分别返回 409「该奖励今日兑换次数已用完，请明天再来」「该奖励本周兑换次数已用完，请下周再来」。
- **管理员调账（M20）**：`POST /api/admin/points/adjust` 按账号调整正负积分，原因必填，扣减不可超过余额；写入 `ADMIN_ADJUST` 流水并同步账户累计获得/累计使用与余额。
- **权限与页面**：`/api/points/**` 仅 `USER/SELLER`（管理员 403）；`/api/admin/points/**` 仅管理员；个人中心侧边栏已按用户要求加入「我的积分」入口，同时保留顶部头像菜单入口；`/account/points` 含「赚积分」（7 日签到 + 幸运转盘 + 流水）与「积分兑换」（奖励卡片、兑换弹窗、我的兑换）两个标签页；管理员页 `/admin/points` 含兑换奖励、兑换记录、积分规则、积分调整四个标签页；结算页摘要展示「预计获得积分」，签到/抽奖/兑换后原地更新余额、状态与流水，不切整块骨架屏。
- **兼容与验证**：`PaymentService` 同一事务内调用积分发放，不改变旧支付接口返回结构；`PointsIntegrationTest` 7 个用例覆盖支付返分幂等、签到周期/断签/重复、转盘限次与并发、优惠券兑换/周期限次/余额/启停校验、同款优惠券多张持有（含先领券再兑换）、每日/每周限次与跨周期恢复、实物兑换/地址/库存与后台发货、后台规则覆盖与手动调账。

### 售后退货与仅退款规则（V20–V22）

- **两种售后类型**：`RETURN_REFUND`（退货退款）：对子单 `SHIPPED`/`COMPLETED` 的商品按数量申请 → `PENDING_REVIEW` 待审核 → 卖家同意 `APPROVED`（或拒绝 `REJECTED`，拒绝原因必填）→ 买家填写退货物流 `RETURNING`（物流公司+单号+`returnedAt`）→ 卖家确认收货 `COMPLETED`；`REFUND_ONLY`（仅退款）：仅子单 `PAID`（未发货）可申请，卖家同意后直接 `COMPLETED` 完成模拟退款（无需退货物流，若此时已发货返回 409），卖家拒绝 `REJECTED`。买家可在 `PENDING_REVIEW`/`APPROVED` 撤销 `CANCELLED`，已寄回/已完成/已拒绝不可撤销；仅退款不支持填写退货物流。
- **原因、凭证与退货地址**：`return_reasons` 初始化 6 个默认原因，管理员可通过 `/api/admin/return-reasons` 增改/启停；买家申请只能选择启用中的原因，快照保存原因文字便于历史与统计。申请可上传最多 3 张凭证图片（`POST /api/uploads/returns`，本地磁盘 `${UPLOAD_DIR}/evidence/`，随机文件名、JPG/PNG/WEBP/GIF/≤5MB，`order_returns.evidence_images` 以换行保存 URL）。`shops.return_address` 由卖家 `/api/seller/shop` 配置，退货退款申请时快照至 `order_returns.return_address` 并在订单退货记录展示。
- **数量与并发**：同一订单商品可多次部分数量申请；`PENDING_REVIEW`/`APPROVED`/`RETURNING`/`COMPLETED` 占用可退数量，`REJECTED`/`CANCELLED` 释放；申请与确认收货按 `orders → order_items → order_returns` 顺序加行锁串行化同一订单的写入，并使用当前读避免并发超退、尾差重复或积分重复扣减；超过可退数量 409。
- **退款金额**：按商品实付退款——先把子单优惠按子单内商品原价比例分摊到订单项（分到分、最大余数法），商品实付=订单项小计-分摊优惠；部分数量退款按 `实付 × 退货数量 / 购买数量` 四舍五入到分，退完全部数量时最后一次取剩余未退实付金额校准尾差，保证全部退完累计退款=商品实付、同一子单全部退完累计退款=子单实收；优惠券不返还。
- **完成退款联动**：`orders.refunded_amount`、`order_sub_orders.refunded_amount` 累加最终退款，`order_items.refunded_quantity` 累加退货数量；回补对应 SKU 库存并同步 `inventory`/Redis、回退商品 `sales_count`（不低于 0）并刷新商品缓存版本；按订单原始购物返分与累计退款金额比例计算应扣回积分（不超过已返积分；余额不足时扣至 0），以 `ORDER_REFUND` 流水记录（`biz_id=退货单 ID`，每张最多一条）；退货退款不改变订单/子单主状态；仅退款使子单全部商品数量退完时子单置为 `CANCELLED`，若父订单全部子单取消则父订单自动 `CANCELLED`（`cancelReason=订单商品已全部退款`），部分退款后仍可发货剩余数量。
- **超时任务**：`ReturnTimeoutScheduler` 定时执行：`PENDING_REVIEW` 超过 `RETURN_REVIEW_TIMEOUT`（默认 7 天）自动 `CANCELLED` 且 `autoClosed=true`，通知买家 `RETURN_AUTO_CLOSED`；`RETURNING` 买家寄回超过 `RETURN_RECEIVE_TIMEOUT`（默认 7 天）自动确认收货并完成退款（记 `RETURN_COMPLETED`）。可通过环境变量调整超时/周期，E2E Profile 关闭。
- **通知与指标**：站内通知新增 `RETURN_APPLIED`（申请通知卖家，文案区分仅退款/退货退款）、`RETURN_APPROVED`、`RETURN_REJECTED`、`RETURN_SHIPPED`、`RETURN_COMPLETED`、`RETURN_AUTO_CLOSED`，买家售后通知跳转 `/orders?section=returns`；Micrometer 指标 `flashmall.returns.events{action,type}` 记录申请/同意/拒绝/寄回/完成/取消/自动关闭，`flashmall.returns.refunded_amount{type}` 累计退款金额。
- **权限**：买家/上传/原因读取与买家售后接口仅 `USER`/`SELLER` 本人（管理员访问 `/api/returns/**` 返回 403）；卖家接口仅当前店铺退货单，跨店铺 404；管理员 `/api/admin/returns` 只读分页/详情（支持 `shopId` 筛选），不提供审核/退款操作；`GET /api/returns/reasons` 与 `GET /api/uploads/evidence/**` 公开。

### 订单状态机与淘式父子订单（V19）

```text
父订单：
待支付 PENDING_PAYMENT ──支付──▶ 已支付 PAID ──全部子单已发货/已完成──▶ 已发货 SHIPPED ──全部子单已完成──▶ 已完成 COMPLETED
        │
        └── 用户取消 / 30 分钟超时未支付（RabbitMQ TTL + 死信队列）──▶ 已取消 CANCELLED
子订单（order_sub_orders，每个店铺一张）：
待支付 PENDING_PAYMENT ──支付──▶ 已支付 PAID ──卖家发货──▶ 已发货 SHIPPED ──买家按店铺确认收货──▶ 已完成 COMPLETED
        │
        └── 父订单取消 ──▶ 已取消 CANCELLED
```

- **下单拆单**：一次结算仍生成一个父订单与一次合并支付；落库时按商品所属店铺拆出 `order_sub_orders`（`sub_order_no`、`shop_id/shop_name` 快照、`original_amount`、`discount_amount`、`total_amount`、`paid_at/shipped_at/received_at/completed_at/cancelled_at`），`order_items.sub_order_id` 关联所属发货单。按店铺选券后，各店铺优惠直接写入对应子单 `discount_amount`（MQ 消息携带 `shopDiscounts` 快照）；历史/旧消息无 `shopDiscounts` 时按各店原价比例最大余数法兜底分摊，保证子单 `discount_amount` 之和等于父订单优惠、子单 `total_amount` 之和等于父订单实付。
- **支付与取消**：支付成功父订单 `PENDING_PAYMENT → PAID`，全部子单同步 `PAID` 并记录 `paid_at`；取消/超时仅允许父订单 `PENDING_PAYMENT`，父订单与全部子单同步 `CANCELLED` 并回补库存/释放优惠券/秒杀名额。
- **发货与收货**：卖家在 `/seller/orders` 仅能操作自己店铺的子单（`POST /api/seller/orders/{id}/ship`，`PAID → SHIPPED`），发货时填写物流公司+物流单号（`order_sub_orders.logistics_company/logistics_no`，V23），买家在订单列表/详情可见物流信息并收到含物流的发货通知；同一父订单可包含多个店铺包裹，部分发货时父订单保持 `PAID`（前端显示「部分发货」），全部子单 `SHIPPED`/`COMPLETED` 后父订单变 `SHIPPED`；买家在订单页/详情页按店铺逐个确认收货（`POST /api/orders/{orderId}/sub-orders/{subOrderId}/confirm`，`SHIPPED → COMPLETED`），全部子单 `COMPLETED` 后父订单变 `COMPLETED`；管理员订单页只读，`POST /api/admin/orders/{id}/ship` 返回 403。
- **发货后自动确认收货**：`OrderAutoConfirmScheduler` 默认启动 60 秒后首跑、每 10 分钟扫描 `SHIPPED` 且 `shipped_at` 早于 `now - autoConfirmTimeout`（默认 7 天）的子单，自动置为 `COMPLETED`（记录 `receivedAt/completedAt`）并按进度同步父订单状态、全部完成时通知买家 `ORDER_COMPLETED`；`ORDER_AUTO_CONFIRM_ENABLED=false` 可关闭，`ORDER_AUTO_CONFIRM_TIMEOUT` / `ORDER_AUTO_CONFIRM_FIXED_DELAY_MS` / `ORDER_AUTO_CONFIRM_INITIAL_DELAY_MS` 可调，E2E Profile 关闭。
- 已支付订单不支持取消/退款；取消仅限待支付订单。
- 支付流水、订单商品名称与价格、每张优惠券名称与抵扣金额（`order_coupons` 快照）、秒杀信息均为下单/支付时快照，后续改价不影响历史订单。
- 评价按订单商品所属发货单判断：该子单 `COMPLETED`（或父订单 `COMPLETED`）即可评价，`order_item_id` 唯一约束保证每个订单商品只能评价一次。
- 历史订单（V19 前）在迁移时按当前商品所属店铺回填 `order_sub_orders` 与 `order_items.sub_order_id`（父订单已完成则子单已完成，已发货则子单已发货），旧数据可直接按新结构展示与履约。

### 多规格 SKU 规则（M16）

- 数据模型：`product_skus` 每个 SKU 保存规格 JSON（如 `键位：86键 / 颜色：黑色`）、规格摘要、独立 `price`、`stock`、`imageUrl` 与启用状态；`inventory.stock` 保留为启用 SKU 库存汇总（商品总库存），`products.price` 为启用 SKU 最低价。
- 管理端：商品新增/编辑可提交最多 50 个 SKU、每个 SKU 最多 5 个规格属性；按属性组合唯一性校验，重复组合/空属性/非法价格或库存返回 400；编辑时相同组合复用原 SKU，新组合新增，未提交的旧组合置为停用（不物理删除，已停用规格不再对外展示与售卖）；商品从默认单规格升级为多规格时复用旧默认 SKU 记录承载首个新组合，避免在途秒杀/购物车引用失效。
- 买家端：商品详情返回启用 SKU；加购、下单精确到 `skuId`，同一商品不同规格可分别加购与同一订单购买；订单项保存 `productId/skuId/productName/skuName` 快照；按规格售罄不影响同商品其他规格。未传 `skuId` 的旧调用自动使用该商品首个启用 SKU。
- 库存与秒杀：Redis 库存键改为 `flashmall:sku:stock:{skuId}`；`StockService` 按 SKU 升序原子预扣；数据库兜底为 `UPDATE product_skus SET stock = stock - ? WHERE id = ? AND enabled = 1 AND stock >= ?`；落库/取消后同步 `inventory.stock = SUM(启用 SKU stock)`。秒杀活动绑定具体 `skuId`，只能按对应商品+规格下单，并扣减/返还该 SKU 库存。

### 异步下单与防超卖

- `POST /api/orders` 校验商品存在/在售/规格归属/自有店铺限制并生成服务端 SKU 价格快照，随后用 Redis + Lua 按 `skuId` 升序一次性预扣全部规格库存（任一不足整单失败，无部分预扣），再投递持久化消息到 `flashmall.order.create.queue`（correlated publisher confirm + mandatory return），确认后返回 `CREATING`。
- 消费者默认 8 并发、批量拉取（batch-size=20，最长等待 50ms）后逐条事务落库、写入订单明细（含规格快照）、扣减数据库 SKU 库存、同步商品汇总库存并清理已购 SKU 对应的购物车行（秒杀订单不清空购物车）。
- 防超卖兜底：`UPDATE product_skus SET stock = stock - ? WHERE id = ? AND enabled = 1 AND stock >= ?`，任一失败整单回滚；落库/消费失败补偿 Redis 预扣、释放优惠券与秒杀名额、释放幂等键。
- 取消/超时取消通过状态条件更新抢占唯一取消权，事务内回补 MySQL SKU 库存并同步商品汇总库存，after-commit 回补 Redis SKU 库存；重复取消/重复消息幂等。
- 下单幂等：`Idempotency-Key`（≤64 位字母/数字/下划线/连字符）；Redis 状态机记录处理中/完成/失败；提交状态额外保存 `idempotencyKey/idempotencyToken`，孤儿对账标记失败时可释放幂等键；失败后可重试。
- **下单 Outbox（V22）**：`POST /api/orders` 在预扣库存/锁定券/秒杀名额后先将 `OrderCreateMessage` 写入 `order_outbox(PENDING)`，再立即尝试投递（`SENDING → SENT`）；发布失败保留 `PENDING`，由每 5 秒扫描的 `OrderOutboxDispatcher` 按指数退避重试（单次最多 300 秒）；达到 `ORDER_OUTBOX_MAX_ATTEMPTS` 后标记 `DEAD`，补偿 Redis 库存、释放券与秒杀名额、将提交状态标为失败并释放幂等键；`SENDING` 超过 `ORDER_OUTBOX_TIMEOUT_SECONDS` 自动恢复为 `PENDING`；指标 `flashmall.order.outbox{result=sent|retry|dead}`。孤儿预留对账跳过仍有 `PENDING/SENDING` outbox 消息的订单号。
- **孤儿预留对账（`StaleReservationReconciler`）**：`@EnableScheduling` 定时任务默认启动 60 秒后首跑、之后每 5 分钟扫描一次；`orders.coupon_name` 等正常异常路径由业务补偿，任务仅兜底进程崩溃等导致的无订单遗留：`user_coupons.status=LOCKED` 且 `order_id IS NULL`、`locked_order_no` 对应订单不存在且 `updated_at` 超过 `stale-after`（默认 30m）时按订单号释放全部券；`seckill_orders.status=RESERVED` 且 `order_id IS NULL` 同条件释放名额与 Redis；若关联提交状态仍为 `QUEUED`，标记失败为「订单创建超时，请重新下单」并释放对应幂等键；有持久化订单的锁定券/秒杀单不处理（交支付/取消/超时链路）；指标 `flashmall.reconcile.runs{result}` 与 `flashmall.reconcile.released{type=coupon|seckill}`；存在待重试 outbox 消息的订单号由 outbox 自行重试/补偿，不由对账任务提前释放。

### 优惠券规则（M14 基础 + M18 范围与叠加）

- **适用范围（单范围 S1）**：每张券配置一个 `scopeType` 与对应 `scopeId`：`ALL` 全场（`scopeId=null`）、`CATEGORY` 指定分类、`PRODUCT` 指定商品、`SHOP` 指定店铺；另可勾选 `excludeSeckill` 排除秒杀订单。默认值保持旧行为：`ALL` + `stackable=false` + `excludeSeckill=false`。
- **叠加规则（方案 A）**：`stackable=false` 为不可叠加券，只能单独使用；`stackable=true` 为可叠加券，允许单独使用，也可与其它可叠加券同单使用，每单最多 **3 张**。可叠加券与不可叠加券不能混用。
- **每单限领**：每人每券限领 1 张；`threshold_amount = 0` 即无门槛券；精确库存/发行/已领数量仅管理端可见。
- **按店铺选券（淘宝式）**：结算页与试算接口按商品所属店铺分组，每个店铺订单独立选券（每店最多 3 张可叠加券、不可叠加券与可叠加券不混用）；券的适用范围/门槛/抵扣/封顶只在该店铺商品内计算，`SHOP` 券只展示并作用于所属店铺，`ALL`/`CATEGORY`/`PRODUCT` 券可在任意适用店铺选用但同一张用户券在一次结算中只能用于一个店铺；不同店铺可使用不同券（例如 A 店用独占券、B 店用可叠加券）；各店铺优惠直接写入对应子单 `discount_amount`，订单总优惠=各店优惠之和。旧的整单 `selectedUserCouponIds`/`userCouponIds` 仅兼容单店铺订单。
- **金额计算（平行门槛 + 封顶）**：每张券按各自适用范围累计所在店铺订单内适用商品原价（秒杀订单按秒杀价）得到 `eligibleAmount`，独立判断 `eligibleAmount ≥ thresholdAmount`（不扣其他券）；`estimatedDiscount = min(discountAmount, eligibleAmount)`；同一店铺内多券按用户券 ID 升序依次抵扣，每张实际抵扣不超过该店铺剩余应付商品金额，总优惠不超过该店铺商品总额。
- **状态机**：`UNUSED → LOCKED（下单锁定并绑定订单号/订单ID）→ USED（支付成功核销）`；取消/超时/落库失败释放所有 `LOCKED` 券回 `UNUSED`；未使用且超过有效期展示为 `EXPIRED`。
- **领券**：Redis Lua 原子校验库存与限领（库存键按数据库剩余量懒初始化）+ 数据库 `claimed_count < total_quantity` 条件更新与唯一索引兜底；失败释放 Redis 占位。
- **订单快照**：新表 `order_coupons(order_id, user_coupon_id, coupon_id, coupon_name, discount_amount, created_at)` 每单可存多张券明细；`orders.coupon_name`（VARCHAR(320)）存券名拼接（顿号分隔，最多 302 字符）、`orders.user_coupon_id` 保存首张券 ID 以兼容旧字段，`orders.discount_amount` 为总优惠；订单接口返回 `coupons[]`（每张券名称与抵扣金额），旧订单经 V14 从单券字段回填后同样可展示。
- **校验一致性**：试算与下单共用 `CheckoutLineResolver` 解析商品行（商品存在/在售、SKU 归属与启用、不能购买自己店铺商品、秒杀活动状态/规格/每人限购/用户剩余额度、SKU 当前库存与数量），并共用秒杀价与行小计计算；试算不预占库存/名额/优惠券。
- **规则修改锁定**：优惠券一旦被领取（`claimed_count > 0`），不可再修改适用范围、可叠加开关或排除秒杀设置，只能修改名称/门槛/优惠金额/时间/说明/发行数量；如需调整规则请新建优惠券。未被领取的券仍可自由修改。
- **兼容**：`POST /api/orders` 继续支持 `userCouponId` 单券字段，并新增 `userCouponIds`；同时传时合并去重，超过 3 张返回 400；旧 `GET /api/coupons/checkout?amount=` 继续可用（仅全场券可按总金额估算）；旧券默认全场不可叠加，行为与 M14 一致。
- 校验失败文案示例：「所选优惠券不可叠加，请仅保留一张优惠券」「每单最多叠加使用 3 张可叠加优惠券，请减少选择」「所选优惠券不适用于当前订单商品，请重新选择」「该优惠券不适用于秒杀订单，请重新选择」。

### 秒杀规则（M15）

- 活动需启用且处于开始/结束时间窗口内，并绑定具体商品规格 `skuId`；秒杀价需低于该 SKU 原价；总量不超过该 SKU 当前可售库存；每人限购不超过总量。
- `POST /api/orders` 可选 `seckillId`，一次秒杀订单仅允许对应商品+规格且数量不超过每人限购；按秒杀价生成订单项快照（`originalAmount` 为秒杀价合计，可继续使用优惠券）。
- 名额预占：Redis Lua 原子扣减 `flashmall:seckill:stock:{activityId}` 并校验 `flashmall:seckill:users:{activityId}` 每人已占数量；数据库 `seckill_activities.claimed_count`、`seckill_user_quotas` 条件递增与 `seckill_orders`（记录 `skuId`）兜底，失败补偿 Redis 并回滚。
- 异步落库成功关联订单并置 `CONFIRMED`；提交失败、落库失败、用户取消或超时取消时置 `RELEASED` 并返还名额（事务提交后释放 Redis）；支付成功名额保持占用；秒杀订单与普通订单共享对应 SKU 真实库存且不清空购物车。

### 缓存、限流与可观测性

- **读缓存**：商品详情/列表/分类使用 Caffeine L1 + Redis L2 两级 Cache-Aside；全局版本键一次性失效，跨实例 200ms 本地版本感知；缓存不存库存（实时合并 Redis 库存计数）；支持 TTL 抖动、空值短缓存、JVM 分段锁防击穿、Redis 异常降级数据库。
- **限流**：认证接口按客户端 IP、下单接口按登录用户使用 Redis 滑动窗口（ZSET + Lua），默认 60 次/分钟；超限返回 429（`code=42900`）与 `Retry-After`；Redis 异常 fail-open。
- **可观测性**：暴露 HTTP/JVM/Redis/RabbitMQ 指标及自定义 `flashmall.cache.requests`、`flashmall.stock.reserve`、`flashmall.orders.submitted`、`flashmall.orders.created`、`flashmall.ratelimit.rejected`、`flashmall.reconcile.runs`、`flashmall.reconcile.released` 等指标。

## 十、AI 客服接口

> 仅登录的 `USER` / `SELLER` 可访问；`ADMIN` 返回 403，游客返回 401。所有查询与写操作仅作用于当前登录用户本人数据。密钥只通过环境变量注入，不入库、不返回前端。

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/api/ai/config` | 返回 `{ enabled, welcome }`；关闭总开关时 `enabled=false` |
| POST | `/api/ai/chat` | 发送消息并返回 SSE 流（`conversationNo` 可选；新会话自动创建）；正文上限 1000 字符 |
| POST | `/api/ai/actions/{actionNo}/confirm` | 确认卡片按钮：`{ approved: true/false }`，返回 SSE 流；重复确认幂等 |
| GET | `/api/ai/actions/{actionNo}` | 查询确认动作状态与卡片/结果（仅本人） |
| GET | `/api/ai/conversations?page=&size=` | 当前用户会话列表 |
| GET | `/api/ai/conversations/{conversationNo}/messages?page=&size=` | 会话消息（含 `ACTION_CARD` 与动作状态） |
| PUT | `/api/ai/conversations/{conversationNo}` | 重命名会话，`{ title }` |
| DELETE | `/api/ai/conversations/{conversationNo}` | 物理删除会话，并级联删除 `ai_messages`、`ai_pending_actions`、`ai_tool_calls`、`ai_model_calls` 与 `agentscope_sessions` 中对应状态 |
| GET | `/api/ai/profile` | 查询当前用户服务端 AI 偏好画像（未设置返回默认空画像，`configured=false`；不在个人中心展示修改页面） |
| PUT | `/api/ai/profile` | 服务端维护/更新 AI 偏好画像：`preferredCategories[]`、`budgetMin/budgetMax`、`preferredBrands[]`、`preferredSpecs`、`communicationStyle`（CONCISE/BALANCED/DETAILED）、`afterSalesPreference`、`preferredAddressId`；校验预算与地址归属 |
| DELETE | `/api/ai/profile` | 清除当前用户 AI 偏好画像（服务端接口，无前端页面入口） |
| GET/POST | `/api/admin/ai/knowledge/docs` | 管理员分页查询（`docType/status/keyword` 筛选）/新建知识文档（`PLATFORM_FAQ`/`AFTER_SALES_RULE`/`PRODUCT_DESCRIPTION`，商品说明必须关联商品），保存后自动增量索引（仅 ADMIN） |
| GET/PUT/DELETE | `/api/admin/ai/knowledge/docs/{id}` | 管理员查看/更新（`version+1` 触发重建索引）/删除知识文档 |
| PATCH | `/api/admin/ai/knowledge/docs/{id}/status` | 启用/停用文档，`{ status: "ENABLED" | "DISABLED" }` |
| POST | `/api/admin/ai/knowledge/reindex` | 重建全部启用文档的向量索引，返回 `{ indexed }` |
| GET | `/api/admin/ai/knowledge/logs?limit=50` | 最近知识检索日志（查询词、改写后查询、命中数、最高分、耗时等） |
| GET | `/api/admin/ai/knowledge/eval` | 运行内置检索评估集，返回通过数、通过率与逐条命中标题/耗时 |
| GET/PUT | `/api/seller/ai/knowledge/rule` | 卖家查询/保存本店优先使用的售后规则模板（`{ ruleDocId }`，`null` 清除选择；仅本店模板可选，仅 SELLER） |
| GET | `/api/admin/ai/stats?days=7` | 管理员查看 AI 运行统计：今日会话/提问、模型调用与 Token/平均耗时、工具调用、确认动作状态、知识检索次数，近 N 日趋势与热门工具 Top 8（仅 ADMIN） |

**SSE 事件**：`session`（会话号）、`text_delta`（流式文本）、`tool_status`（工具调用状态提示）、`action_required`（写操作确认卡片）、`action_result`（确认执行结果状态）、`fallback`（统一兜底文案，不暴露模型/供应商/HTTP 异常）、`message_end`（`status`、`links`、`traceId`、`elapsedMs`）；流式期间每 15 秒发送 `:keepalive` 注释心跳，模型/空闲超时 45 秒后统一兜底收尾。

**只读工具**：商品/分类/店铺查询、订单与物流、售后记录与进度、积分（余额/流水/兑换记录/签到状态）、优惠券（可领取/我的）、收藏、收货地址、知识库检索、用户偏好画像、按画像推荐商品（`recommend_products`，自动应用偏好分类/品牌/预算并返回 `recommendReason`，画像为空按销量推荐）；手机号与地址脱敏，库存仅返回有货/缺货，不返回销量等内部数字；模型生成回答后由后端附带站内跳转链接（去重，最多 5 个）。其中 `get_user_profile` 只读取当前用户主动设置的偏好（偏好分类、预算、品牌/规格、沟通风格、售后偏好、常用地址脱敏标签），未设置返回空画像；不自动推断或记录敏感信息。同一轮内 `list_categories`/`get_user_profile` 使用读缓存，工具调用记录 `flashmall.ai.tool.calls`/`latency` 指标。

**知识库检索（`search_knowledge_base`）**：只读工具，查询平台 FAQ、售后规则模板（`AFTER_SALES_RULE`，`is_template=1`）和商品说明（`PRODUCT_DESCRIPTION`，仅返回在售商品文档）；支持 `docType`、`productId`、`shopId` 过滤，若店铺已在 `ai_shop_rule_selections` 选择售后规则模板则只返回所选模板。返回 `total` 与 `results[]`（`docId/docType/title/snippet/sourceUrl/score`），来源链接由后端加入回答跳转链接。检索采用向量 + 关键词混合分数（0.7 / 0.3）并按标题覆盖度/短语命中 Rerank，查询先经规则化改写；Embedding 异常自动降级关键词检索；文档通过 SQL 或管理员 `/admin/ai-knowledge` 页面维护，向量由 `EmbeddingProvider` 生成（本地/E2E 默认 `mock`，真实环境可切换百炼 `text-embedding-v4`）；检索日志与评估见 `docs/configuration.md` V28。

**写操作（9 个，全部需按钮确认）**：`add_to_cart`、`update_cart_item`、`remove_cart_item`、`claim_coupon`、`set_favorite`、`checkin_points`、`create_order`、`cancel_order`（取消待支付订单）、`confirm_receipt`（按 `orderId + subOrderId` 确认已发货店铺子单收货，`subOrderId` 来自 `get_order_detail`）。基于 AgentScope Permission `ASK` + `ConfirmResult` 恢复；批量动作全部确认/全部取消；确认 TTL 默认 5 分钟，过期由定时任务每 30 秒扫描；每次确认重新校验，事务 + 幂等键防重复执行。`create_order` 首版仅支持单店铺订单，自动选择最优可用优惠券，只创建 `PENDING_PAYMENT` 订单，支付必须用户手动完成。

**限制与上下文**：默认限流 10 次/分钟、200 次/天、每用户每日模型 Token 配额 300000（超出返回 429 JSON 提示）；模型输出上限 800 token、最多 6 轮工具；上下文压缩在达到轮次阈值且估算 token 达到窗口 1/2 时先将最早工具结果替换为占位符，仍超过目标阈值再调用 DeepSeek 生成摘要，保留最近轮次与待确认动作；完整消息历史仍保存在 `ai_messages`。`traceId` 与 OpenTelemetry Span 用于请求观测（导出器/Langfuse 暂未接入）。
