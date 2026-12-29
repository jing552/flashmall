# FlashMall 项目知识库

> 更新时间：2026-12-29（售后与工程优化 V21–V22 完成后）
> 用途：新对话快速建立上下文；长期约束与目标看本页与 `rules/`、`sdd/roadmap`，具体操作看 `skills/`。  
> 详细历史与接口手册仍在 [`docs/`](../docs/README.md)，知识库负责**提炼、导航与执行规范**，不替代原始文档。

## 1. 一分钟速览

- **项目**：FlashMall，全栈高并发电商学习/作品集项目，目标是做出可演示、可扩展、接近真实业务的完整商城系统。
- **用户画像**：技术用户、正在学习全栈开发过程中；可直接使用准确技术术语交流，不需要刻意简化，重要技术取舍仍先给 2–3 个方案与利弊分析（详见 `rules/collaboration-and-coding.md`）。
- **技术栈**：Java 21（本机 JDK 22 编译）+ Spring Boot 3.5.16 + MySQL 8 + Flyway（当前 V22）+ Redis 7 + RabbitMQ + MyBatis-Plus；Vue 3 + Vite + TypeScript + Element Plus + Pinia；WebSocket/STOMP；Prometheus + Grafana。
- **云端演示**：<http://47.115.218.199>（阿里云 4C8G，nginx 80 反代 `/api`、`/ws`、`/actuator`；**用户已明确决定继续使用 IP + HTTP，不购买域名/不做 HTTPS**）。
- **本地运行**：后端 `http://localhost:18080`、前端 `http://localhost:5173`、Docker 基础设施 MySQL `3307` / Redis `6381` / RabbitMQ `5672`。
- **当前完成范围**：M1–M20 + 售后与工程优化（V21–V22）。包括商品与多规格 SKU、购物车/订单/模拟支付/评价、**售后（未发货仅退款 / 已发货退货退款、凭证图片、店铺退货地址、后台原因配置、超时自动关闭/自动确认、详情时间线、卖家本店审核/拒绝/确认收货模拟退款、管理员只读与原因配置、退款按商品实付并联动库存/销量/积分）**、优惠券（单适用范围、可叠加与订单逐张券快照、按店铺选券）与年终活动、限时秒杀、下单 Outbox 重试与死信补偿、统一账号与角色权限、手机号注册与模拟验证码、多卖家店铺与实时聊天、通知中心、运营内容、搜索热榜、卖家/平台后台、监控与压测基线、积分系统一期与二期（账户流水、购物返分、签到、幸运转盘、优惠券/实物奖励兑换、后台积分管理）。
- **当前数据规模**：本地 5 分类 / 6 店铺 / 22 在售商品；云端 53 个在售商品（含原有 43 个商品及 12-27 新增 10 个商品 ID 44–53，覆盖潮流数码二店/居家生活馆/咖啡文创馆/运动出行馆/慢生活杂货铺各 2 个）；云端公开秒杀 3 场、活动优惠券 6 张（3 张原有全场不可叠券 + 3 张 M18 演示可叠券：全场满100减10、图书文创分类满80减8不含秒杀、咖啡文创馆满120减20）；演示商品图 27 张（`frontend/public/demo-products/`，新商品复用已有图片）；「机械键盘 Pro」以及云端新增 5 个商品配置多规格 SKU（4+4+6+4+6 个 SKU）；云端积分兑换奖励 10 个：id=1 优惠券「积分兑换·满100减10全场券」（60 积分/每日 1 次/库存余 17）、id=2 实物「积分兑换·桌面灵感便签盒」（120 积分/每日 1 次/库存余 1），以及 12-27 新增 id=3「满80减8图书文创券」（50 积分/每日/库存 20）、id=4「满120减20咖啡文创馆券」（90 积分/每周/库存 14）、id=5「复古牛皮手账本」（150 积分/每日/库存 8）、id=6「冷萃浓缩咖啡液 10 杯装」（200 积分/每日/库存 6）、id=7「316 不锈钢保温杯 500ml」（280 积分/每日/库存 5）、id=8「原木风桌面收纳盒」（180 积分/每周/库存 6）、id=9「无火藤条香薰 120ml」（220 积分/每日/库存 5）、id=10「《手绘旅行手账》」（140 积分/不限次数/库存 9）。
- **质量基线**：后端 **58 个**集成测试全绿（`mvn -B -ntp test`，Surefire 4 fork 并行约 4 分钟；含 V21 售后仅退款/凭证/超时/并发、V22 Outbox 重试/死信补偿、V20 退货生命周期与并发、V19 父子订单/卖家发货/按店收货/按店选券）；前端 `pnpm build` 通过（入口 `index-408N593r.js`）；Playwright（Edge 通道）**14 个**冒烟用例通过（`pnpm test:e2e`，需本地后端 18080 以 `--spring.profiles.active=e2e` 启动 + Vite 5173，含原 13 条与仅退款/凭证上传/退货地址/时间线/原因配置/390px 窄屏检查）；E2E 通过临时文件跨进程缓存管理员会话与 `e2e` Profile 限流解耦；GitHub Actions CI 自动跑后端测试与前端构建（`.github/workflows/ci.yml`，首跑 run `52087505893` 成功）；Edge CDP 全站巡检与 390px 无页面级横向溢出检查通过。
- **最近变更**：2026-12-27 M20 积分系统二期：新增 Flyway V17（`points_rewards`、`points_redemptions`、`points_rules`）；个人积分页增加「积分兑换」标签（优惠券与实物奖励、收货信息、我的兑换），并把「我的积分」加入个人中心侧边栏（用户反转 M19 要求，同时保留头像菜单入口）；积分兑换后端校验奖励启用/库存/每人限兑/余额并原子扣减，优惠券自动发放至我的优惠券、实物记录待发货；管理员 `/admin/points` 支持兑换奖励 CRUD/启停、远程搜索优惠券或商品、兑换记录筛选与发货、积分规则保存（覆盖 `POINTS_*` 默认值）、按账号手动调整积分（`ADMIN_ADJUST` 流水）。2026-12-27 已部署云端（提交 `2bb41d1`/`fc3c99b`，旧 jar 备份 `flashmall-app.jar.bak-20261227183300`，Flyway V17、健康 `UP`、入口 `index-D42YZs2q.js`）；云端冒烟验证创建演示奖励 id=1（优惠券 60 积分/库存 20）与 id=2（实物便签盒 120 积分/库存 5）、新买家调账兑换发券/实物待发货与后台发货、库存 19/1 与 4/1、流水与负向调账、规则覆盖/恢复、权限 403、静态资源与 SPA 路由 200、对账指标成功 1.0；43 商品与 6 活动券不变（详见 `docs/progress.md`）。随后按用户反馈在「我的订单」页新增「积分兑换」分区展示兑换记录（不改后端/数据库，复用兑换记录接口），E2E 7 用例保持通过；云端仅更新前端静态资源（入口 `index-bNZiqN5M.js`，`/orders` 等 SPA 路由 200，后端健康 `UP`、Flyway v17）。再按用户需求新增独立**店铺主页** `/shops/:id`：公开 `GET /api/shops/{id}`（仅启用店铺 `id/name/description`）与 `GET /api/products?shopId=` 过滤在售商品（列表缓存 key 加入 `shopId`），商品详情店铺标签可点击进入，店铺主页展示简介/在售商品数与排序分页商品网格；后端 49 测试、Playwright 8 用例通过。2026-12-27 19:02 已部署云端（旧 jar 备份 `flashmall-app.jar.bak-20261227190237`，无新迁移、Flyway v17、健康 `UP`、入口 `index-YOIXRN5e.js`），冒烟验证 43 商品/6 活动券不变、店铺 5 公开信息（隐藏内部字段）、404 店铺提示、`shopId=5` 返回 10 件本店在售商品及缓存隔离、静态资源与 `/shops/5`、`/products/43` 均 200。最新：商品展示卡「有货」改为销量档位（每 10 件一档：已售 10+/20+…，0 销量「新品」，缺货「暂时缺货」），覆盖通用商品卡/销量榜/我的收藏（`FavoriteView` 增加 `salesCount`），详情页库存与已售数不变；定向收藏测试通过、E2E 8 用例通过。2026-12-27 20:55 已部署云端（旧 jar 备份 `flashmall-app.jar.bak-20261227205540`，无新迁移、Flyway v17、健康 `UP`、入口 `index-DAEW6mP8.js`），冒烟验证商品 43（最高销量 44、0 销量 20）、活动券 6、店铺接口正常，`buyer_demo` 收藏列表返回 `salesCount=44`，静态资源与 SPA 路由 200。最新缺陷修复：积分兑换不再因已拥有同款优惠券被拦截（V18 `user_coupons` 唯一键改为 `(user_id, coupon_id, claim_token)`，领券中心 `CLAIM` 仍限领 1 张，积分兑换 `claim_token=NULL` 可持有多张同款）；`points_rewards` 新增 `limit_period`（`NONE`/`DAILY`/`WEEKLY`，默认每日）与周期次数，`PointsMallService` 按 `Asia/Shanghai` 自然日/周一自然周计数，前端奖励卡片显示限兑频率与当前周期已兑，后台奖励表单配置兑换频率与周期次数；`PointsIntegrationTest` 7 用例、后端全量 50 测试、E2E 8 用例通过。2026-12-27 22:33 已部署云端（旧 jar 备份 `flashmall-app.jar.bak-20261227223326`，Flyway V18 于 22:33:32–33 执行成功、健康 `UP`、入口 `index-BCcUvpiH.js`），冒烟验证现有奖励迁移 `DAILY`、新买家 `m20_fix_20264146` 调账 +200 后先领券再积分兑换同款券成功（持有 2 张同款 `UNUSED`，余额 140），当天第二次兑换 409「该奖励今日兑换次数已用完，请明天再来」且奖励周期计数/`limitReached` 正确、不返回库存，非法 `MONTHLY` 400、买家后台接口 403、43 商品/6 活动券不变、静态资源与 SPA 路由 200。随后通过现有卖家/管理员接口补充云端演示数据（无代码/迁移改动）：新增 10 个在售商品（ID 44–53，5 个店铺各 2 个，云端在售 43→53）与 8 个积分奖励（ID 3–10：2 个优惠券 + 6 个实物，覆盖每日/每周/不限次数，云端奖励 2→10）；新商品复用已有演示图片并已上架，所有新商品详情/图片 200，公开与后台奖励各 10 条，35 个新商品/奖励字段校验通过。随后优化积分兑换列表排序：`PointsMallService.rewards` 按 `limitReached` 稳定排序，将当前周期已达上限的奖励放到最后（同组保持原 `sortOrder`/`id`）；`PointsIntegrationTest` 7 用例通过（含排序断言），2026-12-27 22:43 仅更新后端 jar 部署云端（旧 jar 备份 `flashmall-app.jar.bak-20261227224317`，Flyway v18 健康 `UP`，入口不变），云端冒烟用当天已兑奖励 id=1 的买家验证 10 个奖励中 id=1 排在最后、其余维持原顺序。2026-12-28 完成四项体验/权限优化：①领券中心领取状态与领券校验仅检查 `claim_token='CLAIM'`，积分兑换同款券不再阻塞活动券领取；②积分实物兑换新增 `POST /api/points/redemptions/{id}/confirm`（本人 `SHIPPED → RECEIVED` 已完成），积分页/订单页可确认收货，后台支持 `RECEIVED` 筛选；③新增 `/shops` 店铺列表页（顶部导航「店铺」，`ShopPublicView` 增加 `productCount`，`GET /api/shops?keyword=` 搜索/按在售数排序）与店铺主页分类/关键词筛选，销量榜店铺名可点击进店；④新增 `/seller/orders` 店铺订单只读面板与 `/api/seller/orders`、`/api/seller/orders/stats`（仅本店商品/本店金额与经营统计，不暴露买家收货信息）。后端全量 51 测试与 E2E 10 用例已通过。2026-12-28 21:04 已部署云端（旧 jar 备份 `flashmall-app.jar.bak-20261228210355`、无新迁移/Flyway v18、健康 `UP`、入口 `index-HLcCl6JL.js`），云端冒烟验证先积分兑换券再领券中心仍可领取并持有 2 张同款券、实物确认收货 `RECEIVED` 与重复 409、店铺列表/搜索/店内筛选、卖家订单按店铺隔离且无买家隐私字段、权限 403、53 商品/6 活动券不变与静态资源 200。2026-12-28 完成并部署卖家发货/淘式父子订单/按店铺选券（提交见 git log）：Flyway V19 新增 `order_sub_orders` 与 `order_items.sub_order_id` 并回填历史订单；一次结算生成父订单+按店铺拆分子单，卖家仅发本店子单（`POST /api/seller/orders/{id}/ship`）、买家按店确认收货（`POST /api/orders/{orderId}/sub-orders/{subOrderId}/confirm`）与评价，全部子单完成后父订单完成；管理员订单页只读（`POST /api/admin/orders/{id}/ship` 403，仅保留积分兑换奖品发货），管理员新建商品归入平台默认卖家店铺，顶部导航移除「店铺」入口；结算与试算支持 `shopCoupons[{shopId, userCouponIds[]}]`，按店铺分组独立评估/叠加/封顶（每店≤3 张、同券不可跨店、`SHOP` 券仅属店可见），返回 `shopGroups[]`，订单子单直接记录本店优惠，前端每店独立优惠券面板；后端 52 测试、Playwright 12 用例通过。2026-12-28 23:27 已部署云端（旧 jar 备份 `flashmall-app.jar.bak-20261228232718`，Flyway V19 于 23:27:25–26 执行成功、健康 `UP`、入口 `index-CRup7Zju.js`），云端冒烟验证按店选券（id=4 券仅作用于数码二店，父订单优惠 10/实付 418，子单实收 119/299）、同券跨店 400、跨店发货 404、管理员发货 403、部分发货→按店确认→父订单 `SHIPPED`/`COMPLETED`、积分奖励发货→买家确认 `RECEIVED`（重复 409）、历史订单回填 `missingSubOrders=0`、53 商品/6 活动券/8 店铺不变、关键分包与 SPA 路由 200。2026-12-28 完成并部署退货退款模块（V20）：Flyway V20 新增 `order_returns`、`orders/order_sub_orders.refunded_amount`、`order_items.refunded_quantity`；买家对已发货/已完成商品按数量申请退货（预设原因+说明）、待审核/待退货可撤销、审核通过后填写退货物流，订单页新增「退货记录」分区与详情页退款/申请入口；卖家后台新增 `/seller/returns` 仅本店审核/拒绝（必填原因）/确认收货退款；管理员后台新增 `/admin/returns` 只读查看；退款按商品实付（子单优惠按原价比例最大余数分摊、部分数量四舍五入、退完校准尾差），完成退款联动回补 SKU/汇总/Redis 库存、回退销量、按累计退款比例扣回购物积分（`ORDER_REFUND`，不超过已返积分且余额不足扣至 0），优惠券不返还；申请/确认收货按 `orders→order_items→order_returns` 行锁串行化并使用当前读防并发超退/重复扣分；新增 5 类退货通知。`OrderReturnIntegrationTest` 3 用例（全量 55 测试）与 Playwright 13 用例通过；2026-12-28 23:57:05 部署云端（旧 jar 备份 `flashmall-app.jar.bak-20261228235705`，Flyway V20 于 23:57:12 执行成功、健康 `UP`、入口 `index-BEd7SnpK.js`），云端冒烟新买家 `v20_smoke_my7gni4b` 用券 id=4 购商品 45 ×2 实付 248，完成撤销/拒绝/两次部分数量退款（各 ¥124、扣 124 积分，库存 88→86→88、销量 2→4→2、优惠券不返还），跨店/越权 403/404、管理员只读、通知、53 商品/6 活动券/8 店铺及关键分包/SPA 路由 200 全部通过。2026-12-29 完成售后与工程优化包（V21–V22）：①未发货 `REFUND_ONLY` 仅退款（卖家同意直接退款，全退子单/父订单自动取消，部分仍可发货）、店铺退货地址、后台可配置原因、卖家净销售额/退款率、管理员店铺筛选；②待审核/寄回超时任务、买家售后详情时间线、凭证本地图片上传、390px 窄屏校验；③Surefire 4 fork 并行、`e2e` Profile 限流解耦、看板退货率与近 7 日退款趋势、`order_outbox` 重试/死信补偿；④买家售后/上传接口仅 `USER/SELLER`、买家售后通知跳转 `/orders?section=returns`。后端全量 58 测试通过（3:59）、`pnpm build` 通过（入口 `index-408N593r.js`）、Playwright 14 用例通过（47.3s）。2026-12-29 11:42:18 部署云端（旧 jar 备份 `flashmall-app.jar.bak-20261229114218`，创建 `/opt/flashmall/uploads/evidence` 并在 env 配置 `UPLOAD_DIR=/opt/flashmall/uploads`，Flyway V21/V22 于 11:42:24–25 执行成功、当前 v22，健康 `UP`，入口 `index-408N593r.js`）；云端冒烟新买家 `v22_smoke_my85ud99` 验证原因新增/停用隐藏、店铺退货地址保存、凭证上传与公开读取、未发货仅退款全链路（订单 15、退款 ¥129、扣回 129 积分、子单/父订单 `CANCELLED`、库存 88/销量 2 复原、全额退款子单发货 409）、已发货退货地址快照与拒绝、卖家统计 `refundAmount/refundRate`、管理员 `shopId` 筛选与只读 403/404、看板 `totalRefundAmount=377/todayRefundAmount=129/completedReturns=3/returnRate=13.33/refundTrend=7`、通知链接、Prometheus `flashmall_order_outbox_total{result="sent"}>0` 与 `flashmall_returns_events_total`、53 商品/6 活动券/8 店铺及入口脚本/SPA 路由 200 全部通过。详情见 `docs/progress.md`。
- **短期状态**：当前没有未完成的功能任务；下一步工作以用户新需求为准，完成后更新本页快照与 `sdd/product-and-roadmap.md`。

## 2. 新对话阅读路径

| 你要做什么 | 最少阅读 |
|---|---|
| 任何任务开始前 | 本页 → [`rules/collaboration-and-coding.md`](rules/collaboration-and-coding.md) → [`sdd/product-and-roadmap.md`](sdd/product-and-roadmap.md) |
| 新增/修改功能 | [`sdd/README.md`](sdd/README.md) → [`sdd/current-product-spec.md`](sdd/current-product-spec.md) → [`skills/feature-delivery.md`](skills/feature-delivery.md) |
| 改后端/接口/数据库 | [`rules/architecture-and-tech.md`](rules/architecture-and-tech.md) → [`rules/domain-and-data.md`](rules/domain-and-data.md) → [`skills/backend-change.md`](skills/backend-change.md) → [`skills/database-migration.md`](skills/database-migration.md) |
| 改前端/交互/样式 | [`rules/product-and-ux.md`](rules/product-and-ux.md) → [`skills/frontend-change.md`](skills/frontend-change.md) |
| 改库存/购物车/订单/秒杀/优惠券 | [`rules/domain-and-data.md`](rules/domain-and-data.md) → [`skills/trade-inventory-catalog.md`](skills/trade-inventory-catalog.md) → [`skills/verification-and-qa.md`](skills/verification-and-qa.md) |
| 本地启动/调试 | [`skills/local-run-and-debug.md`](skills/local-run-and-debug.md) |
| 部署云端 | [`rules/delivery-and-operations.md`](rules/delivery-and-operations.md) → [`skills/cloud-deploy.md`](skills/cloud-deploy.md) |
| 收尾（测试/文档/提交） | [`skills/verification-and-qa.md`](skills/verification-and-qa.md) → [`skills/docs-and-knowledge-sync.md`](skills/docs-and-knowledge-sync.md) |

## 3. 三类知识目录

| 类别 | 目录 | 作用 |
|---|---|---|
| **规则 Rules** | [`rules/`](rules/README.md) | 不可随意违反的长期约束：协作与编码习惯、产品/UX 边界、架构不变量、领域规则、交付与运维纪律 |
| **SDD 规范** | [`sdd/`](sdd/README.md) | Spec-Driven Development 工作流、当前产品/数据/API 规格、长期路线与短期需求、功能与改动模板 |
| **项目技能 Skills** | [`skills/`](skills/README.md) | 可复用的操作手册：后端/前端/迁移/交易库存/验证/本地运行/云端部署/文档同步 |

## 4. 长期目标与短期需求（摘要）

**长期目标**：持续完善一个架构清晰、可压测、可演示的全栈电商项目——真实还原电商核心链路（浏览 → 规格选择 → 购物车 → 下单支付 → 履约评价），具备营销玩法、多角色协作、实时沟通与可观测性；代码简洁、文档与实现同步，能作为个人作品集长期迭代。

**当前短期重点**：

1. 保持本地与云端可运行、测试全绿、文档/知识库同步。
2. 后续需求默认走 SDD：先明确验收标准与方案选项，再最小实现并验证。
3. 维持 IP 演示地址，不引入域名/HTTPS/真实短信/真实支付等外部依赖，除非用户明确要求。
4. 可选扩展池（非承诺）：为更多演示商品配置多 SKU、接入真实短信/OSS/支付、补充域名 HTTPS、继续性能优化与压测目标——动手前必须先问用户。

## 5. 信息优先级与维护

1. **用户最新明确指令** > 本知识库 > `docs/` 历史文档 > 旧代码注释。
2. 代码与文档不一致时：以实际运行/测试结果为准，发现后在本轮修复或明确告知，不默默沿用错误信息。
3. 任何功能、技术决策、部署、迁移完成后，同步更新：`docs/progress.md`、`docs/decisions.md`（重大决策）、`docs/api.md` / `features.md` / `configuration.md`（涉及时）、本页快照与 `sdd/product-and-roadmap.md`。
4. 知识库只记录规则、规格、路径与演示账号约定；**真实密钥、云服务器密码、私钥内容一律不入库**。
5. 每次任务结束前运行 `git diff --check`，确认链接/路径/文档同步后提交推送 `main`；运行时功能改动按规则部署云端。
