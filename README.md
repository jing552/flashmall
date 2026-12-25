# FlashMall

高并发电商系统（学习与作品集项目）：Java 21 + Spring Boot 3.5 + MySQL 8 + Redis 7 + RabbitMQ + Vue 3 + Element Plus。

> 当前阶段：**M7–M13 已完成并部署到云端**（M7 用户中心、M8 商城展示体验、M9 评价回复与运营看板、M10 多卖家与 WebSocket 实时聊天、M11 站内通知中心与公告/Banner/弹窗内容运营、M12 统一账号与卖家资格申请、M13 首页改版与演示目录扩充）。4C8G 云服务器已完成后端 + 前端 + 数据库/中间件部署并通过云端验证，本地 Prometheus/Grafana 监控抓取云端指标。完整计划与决策见 [docs/decisions.md](docs/decisions.md)，压测结果见 [bench/README.md](bench/README.md)，云部署见 [docs/deployment-4c8g.md](docs/deployment-4c8g.md)，本地监控见 [deploy/monitoring/README.md](deploy/monitoring/README.md)。

## 在线演示

- 前端商城 + 后端 API：<http://47.115.218.199>（4C8G 阿里云服务器，nginx 80 端口提供静态前端并反向代理 `/api`、`/actuator`；HTTP 演示地址，后续可绑定域名并配置 HTTPS）
- 已初始化 5 个分类、6 个卖家店铺、22 个演示商品，并配置 22 张本地静态商品图 `/demo-products/*.jpg`（位于 `frontend/public/demo-products/`，来源与映射见 [docs/demo-images.md](docs/demo-images.md)）；管理员密码保存在云端 `/opt/flashmall/flashmall.env`（不提交到仓库，部署后请按需修改）
- 本地 MySQL 也已整理为 5 个分类、6 个卖家店铺、22 个演示商品，并与云端共用同一套静态图片资源
- 压测基线、限制与后续优化见 [bench/README.md](bench/README.md)；云端实际部署记录见 [docs/deployment-4c8g.md](docs/deployment-4c8g.md)

## 用户中心（M7 扩展）

- **个人资料** `/account/profile`：查看用户名/角色/注册时间，修改昵称（同步顶部显示与评价昵称）；修改密码需校验原密码，新密码 6–64 位且不能与原密码相同，成功后自动退出并用新密码重新登录。
- **收货地址簿** `/account/addresses`：最多保存 20 个地址，支持新增、编辑、删除、设为默认；首个地址自动成为默认地址；地址标签可选（如家/公司/学校）。
- **我的收藏** `/account/favorites`：商品详情页支持「☆ 收藏 / ★ 已收藏」切换；收藏列表分页展示商品当前价格、库存与在售状态，支持查看详情、加入购物车、取消收藏；已下架/缺货商品会禁用加购并提示。
- **结算页联动** `/checkout`：自动加载已保存地址并优先选中默认地址填充收货信息，可切换其他地址或「使用新地址」，提供「管理收货地址」入口。
- **再次购买**：订单列表与订单详情页对已完成/已取消订单提供「再次购买」，逐项加入购物车（自动跳过已下架或库存不足商品并提示），成功后跳转购物车。
- **顶部用户菜单**：新增「个人中心」「我的收藏」入口；数据库新增 Flyway V3 迁移（`user_addresses`、`product_favorites`）。

## 商城展示体验（M8 扩展）

- **首页 Banner 轮播**：3 个渐变专题（数码焕新 / 居家生活 / 午后咖啡）自动轮播，按钮按分类或关键词直达对应商品。
- **热门专题与分类入口**：4 个场景专题卡片（数码焕新、居家好物、穿搭出行、咖啡茶饮）+ 顶部分类筛选条，支持分类/关键词联动。
- **搜索发现**：展示热门搜索词；本地记录最近搜索（`localStorage` 键 `flashmall_search_history`，去重、最多 8 条、可一键清空），点击热词或历史词即可搜索。
- **商品列表筛选**：排序（综合 / 销量优先 / 新品优先 / 价格升序 / 价格降序）、价格区间（最低价/最高价，闭区间）、仅看有货；所有筛选条件同步到 URL query，刷新/分享可还原。后端列表接口新增 `sort`、`minPrice`、`maxPrice`、`inStockOnly` 参数并参与缓存 key。
- **热销推荐**：首页默认状态展示按累计销量排序的 Top 4 在售有货商品（TOP 角标），可一键查看销量榜；进入筛选/搜索/翻页后自动隐藏。
- **商品销量统计**：Flyway V4 为 `products` 增加 `sales_count`（含价格/销量/上架时间组合索引），并从历史已支付/已发货/已完成订单回填；支付成功时按订单明细数量累加，重复支付幂等不重复累计；支付事务提交后统一失效商品缓存，列表/详情实时展示「已售 N 件」。
- **展示交互**：商品卡片图片悬浮轻微放大、卡片抬升动效，热销榜卡片独立视觉；桌面 4 列、平板 3/2 列、窄屏单列响应式适配。
- **数据与缓存注意**：「仅看有货」的命中集合来自数据库库存并进入商品列表缓存；库存降至 0 时仍以实时 Redis 库存合并展示，极端情况下该筛选的商品集合可能短暂滞后至列表缓存过期或版本失效。

## 评价回复与运营后台（M9 扩展）

- **评价回复**：
  - Flyway V5 为 `reviews` 增加 `reply_content`（≤500 字）、`replied_at`、`replied_by`（关联回复管理员）。
  - 管理员可对评价发布、编辑、删除商家回复；删除后再删除幂等。回复内容去除首尾空白后需为 1–500 字。
  - 商品详情公开评价返回 `replyContent` / `repliedAt`，在评价下方展示「商家回复」标签、回复时间与内容；未回复评价不展示。
  - 后台 `/admin/reviews` 支持按回复状态（全部 / 待回复 / 已回复）筛选，关键字同时匹配评价内容与商家回复内容；表格展示回复内容/时间，提供回复、编辑回复（弹窗回填原文）、删除回复（确认框）操作。
  - 支持深链 `/admin/reviews?replied=false` 或 `?replied=true` 自动带入回复状态筛选。
- **运营数据看板** `/admin/dashboard`：
  - 后台默认首页；`/admin` 与管理员登录后自动跳转数据看板。
  - 顶部 4 个指标卡：今日销售额（累计销售额）、今日订单（累计/待发货）、用户总数（今日新增）、评价总数（待回复/平均评分）。
  - 待处理事项横幅：有待发货已支付订单或待回复评价时高亮，提供「去发货」「去回复」快捷入口。
  - 近 7 日销售趋势：按支付日期统计已支付 / 已发货 / 已完成订单的销售额与订单数（无数据日期补 0），纯 CSS 柱状图展示，不引入额外图表库。
  - 订单状态分布：待支付 / 已支付 / 已发货 / 已完成 / 已取消的数量、占比与进度条，点击任意状态跳转订单管理并自动按该状态筛选（`/admin/orders?status=...`）。
  - 热销商品 Top 5：按累计销量排序，展示价格、库存、在售状态；商品与评价概况：在售/下架、缺货、低库存（≤10 件）、评价回复率、已回复/待回复与平均评分。
  - 后端聚合接口 `GET /api/admin/dashboard/overview` 单次返回全部看板数据，仅 `ADMIN` 可访问，不做缓存以保证后台读到的运营数据尽量实时。
- **权限与错误处理**：新增 `/api/admin/dashboard/**` 与评价回复写接口均受 `/api/admin/**` 管理员权限保护；未登录 401、普通用户 403、评价不存在 404「评价不存在」；看板与回复弹窗均包含加载、空态/错误重试与提交中禁用。

## 多卖家与实时聊天（M10 扩展）

- **角色与登录入口（M12 已升级为统一账号）**：
  - 角色：`USER` 买家、`SELLER` 卖家（同时保留完整买家能力）、`ADMIN` 平台管理员（可访问平台管理后台与卖家后台）；M10 原有的买家/卖家双登录入口已在 M12 合并为统一登录 `/login`，旧路径 `/login/buyer`、`/login/seller` 仅保留兼容重定向。
  - 登录后普通买家与卖家默认进入商城 `/` 或原跳转页，卖家可在商城顶部用户菜单进入「卖家后台」；管理员登录后默认进入 `/admin/dashboard`。
  - 卖家资格来源：买家在个人中心 `/account/seller-application` 提交开店申请，平台管理员审核通过后自动创建店铺并获得卖家后台入口；平台管理员仍可直接在后台「卖家管理」创建卖家账号（同时支持启动时按环境变量预置默认卖家：本地演示 `seller / seller123`，店铺「闪电优选店」）。
- **多卖家多店铺与商品归属（Flyway V6）**：
  - 新增 `shops` 表（`seller_user_id` 唯一、店铺名称唯一、简介、状态）；`products` 新增非空 `shop_id` 外键与 `(shop_id, status)` 索引；历史商品自动归属平台管理员默认店铺。
  - 管理后台 `/admin/sellers`：分页/关键字查询卖家、创建卖家（同时创建 `SELLER` 账号与店铺，用户名/店铺名重复返回 409）。
  - 卖家后台 `/seller/**` 与接口 `/api/seller/**`（仅 `SELLER` / `ADMIN`）：
    - 商品管理 `/seller/products`：仅能查看/新增/编辑/上下架/调整库存自己店铺的商品；跨店铺访问统一返回 404「商品不存在」；卖家上架无需审核，可直接 `ON_SALE` 展示到商城。
    - 评价回复 `/seller/reviews`：仅能查看/回复/删除自己店铺商品收到的评价，跨店铺返回 404「评价不存在」；平台管理员仍可在 `/admin/reviews` 管理处全部评价。
    - 聊天消息 `/seller/chat`：实时接收并回复买家咨询。
  - 商品公开接口（列表/详情）新增 `shopId`、`shopName`；商品详情展示店铺标签与「💬 联系卖家」入口。
- **实时聊天（WebSocket + STOMP）**：
  - 新增依赖 `spring-boot-starter-websocket`；STOMP 端点 `/ws`，简单 broker `/queue`、`/topic`，用户目的地 `/user/queue/chat`。
  - 鉴权：STOMP `CONNECT` 帧 `Authorization: Bearer <accessToken>`，由 `StompAuthChannelInterceptor` 复用 JWT 校验与 Redis 黑名单；连接 Principal 名称为用户 ID，消息按当前用户定向推送。
  - **消息先落库再推送**：REST 发送/已读签收在事务提交后（after-commit）通过 `SimpMessagingTemplate` 推送 `MESSAGE` / `READ` 事件到买卖双方；前端 STOMP 客户端带自动重连（每 3 秒）与最新 token。
  - 新增表：`chat_conversations`（买家、店铺、商品唯一会话，最后消息、双方未读数）、`chat_messages`（会话、发送人、发送角色、内容、已读时间）。
  - 买家接口 `/api/chat/**`（`USER` / `SELLER`，M12 起卖家同样可用）：会话列表、按商品发起/复用会话、历史消息分页/增量（`afterId`、`limit`）、发送消息、已读、未读总数。
  - 卖家接口 `/api/seller/chat/**`（`SELLER` / `ADMIN`，按店铺隔离）：会话列表、消息、发送、已读、未读总数；跨店铺会话返回 404「会话不存在」。
  - 前台 `/messages`：顶部导航新增「消息」与未读数角标；双栏聊天工作台支持会话列表、实时消息气泡、500/1000 字计数、Enter 发送、Shift+Enter 换行、自动滚动与连接状态提示。
  - 卖家后台 `/seller/chat`：会话列表（买家、商品、最后消息、未读角标），后台菜单显示聊天未读总数，同样支持实时收发。
  - 消息校验：去除首尾空白后 1–1000 字；只有会话参与者可读写；文本使用 Vue 插值展示防 XSS。
- **本地多角色联调提示**：登录态保存在浏览器 `localStorage`，同一浏览器窗口/普通标签页共享登录态。若需同时测试买家与卖家聊天，请使用「普通窗口 + 无痕窗口（或另一个浏览器）」分别登录；前端已监听 `storage` 事件同步跨标签登录态，切换账号后旧标签页会自动刷新角色并跳转到对应首页（不会停留在买家聊天页使用卖家身份而报 403）。
- **范围说明**：本期多卖家聚焦店铺/商品/评价/聊天的归属隔离与商品上架；下单与履约仍沿用平台统一订单（一次结算生成一个订单，平台管理员统一发货），尚未按店铺拆单或提供卖家订单/结算面板，后续可继续扩展。
- **启动/部署变化**：`V7__create_notifications_and_site_contents.sql` 创建通知与运营内容表并预置 3 个 Banner、1 条顶部公告、1 个欢迎弹窗；Vite 代理新增 `/ws`，云端 nginx 新增 `/ws` WebSocket 反代；本地 5 个开发测试数据已整理为完整演示商品（数码 / 影音数码 / 运动户外 / 箱包服饰；机械键盘 Pro / 无线降噪耳机 / 便携充电宝 / 轻量运动跑鞋 / 简约双肩包；真实描述、价格与评价文案）。

## 消息通知与运营内容（M11 扩展）

- **站内通知中心（Flyway V7 新增 `notifications`）**：
  - 通知类型：订单支付 `ORDER_PAID`、订单发货 `ORDER_SHIPPED`、订单取消 `ORDER_CANCELLED`（用户取消 / 超时自动取消区分文案）、订单完成 `ORDER_COMPLETED`、新评价 `REVIEW_RECEIVED`（通知卖家）、评价回复 `REVIEW_REPLY`（通知买家，仅首次回复生成，编辑回复不重复打扰）、聊天离线消息 `CHAT_MESSAGE`。
  - 触发时机：`PaymentService` 支付成功、`OrderService` 发货/确认收货、`OrderCancellationService` 取消订单、`ReviewService` 创建评价/首次回复评价、`ChatService` 发送消息时若接收方当前没有 WebSocket 会话在线则生成离线提醒；同一会话的未读聊天提醒合并为一条并更新为最新消息；买家/卖家调用会话已读接口时自动将该会话对应的聊天通知标为已读。
  - 接口（任意已登录用户，仅能操作自己的通知）：
    - `GET /api/notifications?page=&size=&unreadOnly=`：分页（按创建时间倒序，可选仅未读）
    - `GET /api/notifications/unread-count`：未读总数
    - `POST /api/notifications/{id}/read`：单条标已读（幂等；他人/不存在返回 404「通知不存在」）
    - `POST /api/notifications/read-all`：全部标已读并返回更新条数
  - 前端页面：
    - 商城顶部导航新增「通知」与未读角标，用户菜单新增「消息通知」；买家聊天入口文案改为「聊天」，避免与通知混淆。
    - 买家 `/notifications`、卖家 `/seller/notifications`、管理员 `/admin/notifications` 共用 `NotificationsView`：全部/未读标签切换、全部标为已读、分页、空态/错误重试、点击通知自动标已读并按 `link` 跳转（内部路径用 router，外链新窗口打开）。
    - 卖家后台菜单新增「消息通知」并显示未读数；卖家/管理员后台顶栏新增 🔔 通知入口与角标；头部徽标每 15 秒刷新并在路由切换、角色变化时刷新。
- **运营内容管理（Flyway V7 新增 `site_contents`）**：
  - 内容类型：`BANNER`（首页轮播）、`ANNOUNCEMENT`（顶部公告）、`POPUP`（欢迎弹窗）；字段包含标题（≤100）、副标题（≤150）、正文（≤2000）、图片地址、链接地址/文字、排序值（0–9999）、启用状态、生效开始/结束时间。
  - 校验：类型白名单；标题必填；公告/弹窗正文必填；链接/图片需以 `/`、`http://` 或 `https://` 开头；开始时间不能晚于结束时间；不存在返回 404「内容不存在」。
  - 公开接口（无需登录）：`GET /api/site-contents?type=BANNER|ANNOUNCEMENT|POPUP`，仅返回启用且在生效时间窗口内的内容，按 `sortOrder` 升序、`id` 倒序。
  - 管理接口（仅 `ADMIN`）：`GET/POST /api/admin/site-contents`、`GET/PUT/DELETE /api/admin/site-contents/{id}`、`PATCH /api/admin/site-contents/{id}/status`，支持类型/启用状态/关键字分页筛选。
  - 后台页面 `/admin/contents`（菜单「内容运营」）：内容列表、图片缩略图、链接、生效时间、状态与排序展示；新建/编辑弹窗含类型切换、图片预览、日期范围选择与校验；支持启用/停用与删除确认。
  - 前台联动：
    - 首页 Banner 优先读取后台启用的 `BANNER` 内容（图片背景 + 渐变遮罩 + 标题/副标题/按钮文字），接口无数据或失败时自动回退到原有内置静态专题轮播。
    - 商城顶部新增公告条，展示首条公告标题与公告数量，点击弹窗查看所有公告正文及可选跳转链接。
    - 买家进入商城后按 `POPUP` 内容弹出欢迎弹窗（标题、正文、可选图片与按钮），同一浏览器每天只展示一次（`localStorage` 按弹窗 ID + 日期记录）。
  - V7 预置内容：3 个 Banner（机械键盘 / 无线降噪耳机 / 便携充电宝，使用本地商品图并链接到对应商品详情）、1 条顶部公告、1 个欢迎弹窗。
- **买家端提示语与库存展示**：购物车/下单报错改为自然语言并隐藏库存与购物车数量（如「『商品名』库存不足，请减少购买数量后再试」）；前台商品卡、详情、购物车、结算和收藏页只展示「有货 / 暂时缺货 / 已售罄」，不再显示精确库存数字；卖家与平台后台保留库存数字用于运营。

## 统一账号与卖家资格（M12 扩展）

- **统一账号体系（Flyway V8 新增 `seller_applications`）**：
  - 所有账号统一使用 `/login` 登录、`/register` 注册；注册默认 `USER` 买家，注册后即可购物。旧登录路径 `/login/buyer`、`/login/seller` 自动重定向到 `/login` 并保留 `redirect` 参数。
  - `SELLER` 角色同时具备完整买家能力：购物车、结算、订单、收藏、联系卖家、买家聊天均对 `SELLER` 开放；前端 `isBuyer` 判断包含 `USER` 与 `SELLER`，`/api/chat/**` 允许 `USER` / `SELLER` 访问。
  - 登录信息返回 `shopId`；卖家申请审核通过后前端自动刷新资料并轮换登录令牌，无需手动退出即可进入卖家后台。
- **在线开店申请与审核**：
  - 买家在个人中心「卖家资格」页面（`/account/seller-application`）查看状态并提交店铺名称与简介；提交后状态为 `PENDING`，页面展示「审核中」与申请详情，支持刷新审核状态。
  - 申请校验：每个账号仅允许一个待审核申请；店铺名称不能与现有店铺或待审核申请重复；管理员账号无需申请；已开通卖家资格不可重复申请。
  - 平台管理员在 `/admin/sellers` 的「开店申请」标签页按待审核 / 已通过 / 已驳回 / 全部筛选并关键字搜索；可通过或填写原因驳回。通过后在事务内创建 `ACTIVE` 店铺、将申请人角色升级为 `SELLER`；驳回后买家可修改资料重新提交。
  - 审核结果写入站内通知（类型 `SELLER_APPLICATION`）：通过通知链接 `/seller/products`，驳回通知链接 `/account/seller-application` 并附带驳回原因。
- **交易与聊天边界**：
  - 卖家不能购买自己店铺的商品：加购、修改购物车数量、下单提交均校验商品所属店铺并返回友好提示；商品详情页对自有店铺商品禁用加购/立即购买并隐藏「联系卖家」。
  - 卖家不能与自己店铺发起买家会话（返回 400 提示），但可作为买家咨询其他店铺。
  - 卖家后台继续保留 `/seller/products`、`/seller/reviews`、`/seller/chat`、`/seller/notifications`，顶栏「返回商城」可随时回到商城继续购物；平台管理员仍可创建卖家账号、管理全部商品与审核申请。
- **接口**：
  - `GET /api/seller-applications/me`：当前账号最近一次开店申请（无申请时返回空数据）
  - `POST /api/seller-applications`：提交开店申请（`shopName`、`description`）
  - `GET /api/admin/seller-applications?page=&size=&status=&keyword=`：管理员申请分页与筛选
  - `POST /api/admin/seller-applications/{id}/approve`：通过申请并开通店铺
  - `POST /api/admin/seller-applications/{id}/reject`：驳回申请（`reviewRemark` 必填）

## 首页改版与演示目录扩充（M13 扩展）

- **首页与分类页改版（方案 B：首页发现页 + 分类中心）**：
  - 默认首页顺序：紧凑 Banner 轮播（200px）→ 「热销榜」Top3 横排紧凑卡片 → 「为你推荐」个性化推荐流；移除首页分类条、筛选工具栏和全部商品网格。
  - 「为你推荐」由前端读取本地最近搜索记录（最多 8 条）并合并热搜关键词，请求后端推荐接口按关键词匹配度加权排序；无搜索历史时使用热搜词与热销商品兜底；初始展示 8 件，点击「加载更多好物」每次追加 4 件、最多 16 件，加载完后引导前往分类页或展示「查看全部分类」。不展示销量、库存等内部数字，搜索关键词只在请求中传递、不落库。
  - 新增商品分类页 `/categories`：左侧分类导航（全部 + 5 个分类，窄屏变为横向滚动），右侧筛选工具栏（排序 / 价格区间 / 仅看有货）与商品网格；每页 12 件，支持点击「加载更多」与滚动接近底部自动加载；支持深链 `/categories?categoryId=...`，旧链接 `/?categoryId=...` 自动重定向到分类页。
  - 顶部「商品分类」由下拉菜单改为页面链接，导航包含「商品分类」「销量榜」；搜索结果页、销量榜、商品详情页保持独立。
  - 新增独立搜索结果页 `/search?keyword=...`：顶部搜索框提交、点击热搜或历史词条均进入该页面，不再复用首页下方商品区；页面包含结果标题、排序 / 价格区间 / 仅看有货筛选、分页商品网格（每页 12 件，不展示销量数字）与无结果引导；旧链接 `/?keyword=...` 自动重定向到 `/search`，清空搜索框返回首页。
  - 热门搜索与最近搜索从首页独立区块移入顶部搜索框：点击/聚焦搜索框弹出下拉菜单，包含「最近搜索」历史标签（可清空）与「热搜榜」排行榜（前 3 名高亮 +「热」标记、双列展示）；提交搜索或点击词条自动写入历史；搜索/分类筛选状态下隐藏 Banner 与热销区，结果直接展示。
  - **热搜榜真实统计（方案 3：动态统计 + 静态兜底）**：后端用 Redis ZSET（`flashmall:search:hot`）统计搜索次数，`POST /api/search/records` 对关键词执行 `ZINCRBY +1`，`GET /api/search/hot?limit=8` 仅按搜索次数倒序返回关键词列表（不向客户端暴露搜索次数）；动态数据不足时用内置兜底词补齐，Redis 异常时前端继续显示静态兜底词。已写入模拟搜索数据用于演示：机械键盘 68、耳机 54、咖啡 46、鼠标 39、香薰蜡烛 32、台灯 27、双肩包 25、跑鞋 18（次数仅保存在 Redis 用于排序）。
  - 热销榜由 4 个大卡缩为 Top3 横排小卡（销量前三、仅在有货商品中取），商品列表每页由 10 个提升为 12 个，首页可展示更多商品。
  - 新增独立销量榜页面 `/sales-ranking`：按累计销量展示前 10 个在售商品，采用排行列表样式（前 3 名特殊配色徽章），展示分类、店铺、价格与有货状态，不额外展示销量/库存等内部数字；支持加入购物车，点击整行或「查看详情」进入对应商品详情页继续购买；首页「查看销量榜」与顶部导航「销量榜」均可进入。
  - 响应式：≤1080px 商品 3 列，≤820px 热销 1 列、商品 2 列，≤520px 热销/商品单列。
- **演示卖家和商品扩充（本地 + 云端一致）**：
  - 新增 6 张 Pexels 演示图：鼠标、蓝牙音箱、智能手表、香薰蜡烛、保温随行杯、帆布托特包（详见 [docs/demo-images.md](docs/demo-images.md)）。
  - 新增 2 个卖家账号：`seller2 / seller123`（潮流数码二店：无线静音鼠标、桌面蓝牙音箱、轻智能运动手表）与 `seller_lifestyle / seller123`（慢生活杂货铺：香薰蜡烛、不锈钢保温随行杯、简约帆布托特包）。
  - 本地补齐居家生活馆 3 个商品、咖啡文创馆 4 个商品，并将本地分类统一为 5 个（数码 / 家居生活 / 服饰鞋包 / 食品饮料 / 图书文创）；本地与云端共 6 个卖家店铺，后续又新增 4 个商品（真无线蓝牙耳机、陶瓷马克杯、原木桌面台灯、防滑瑜伽垫）扩充至 22 个在售商品，演示销量也已补齐，热销榜可展示多店铺商品。
- **验证**：前端 `pnpm build` 通过；本地浏览器验证首页为 Banner → 热销榜 → 为你推荐（初始 8 件、加载更多追加）、无首页分类条和全部商品区；分类页 `/categories` 左右布局、分类切换、筛选、加载更多与滚动加载正常；搜索页、热搜下拉、销量榜正常；后端全量 27 个测试通过；云端同步部署并核对商品/卖家数据。

## 首期 MVP 范围

- 用户：注册 / 登录、商品分类与列表、商品详情、购物车
- 交易：下单、模拟支付、取消订单（待支付可取消，30 分钟超时自动取消）、订单查询
- 履约：后台商品上下架、库存查看/调整、订单发货；用户确认收货
- 评价：已完成订单可对每个商品评价一次（1–5 星 + 文字），商品详情展示评价
- 暂不做：真实支付/退款、物流跟踪、优惠券、秒杀活动页、搜索推荐、多商户/多仓库

## 高并发验收口径（草案）

| 指标 | 目标 |
|---|---|
| 商品读接口 | 10,000 QPS，P99 < 200ms，错误率 < 0.1%，缓存命中率 ≥ 95% |
| 下单写接口 | 2,000 TPS，P99 < 500ms，0 超卖，重复请求不生成重复订单 |
| 验证方式 | 先本机拿基线，最终在云服务器复测 |

## 技术栈

| 层 | 选型 |
|---|---|
| 后端 | Java 21、Spring Boot 3.5.16、Maven 多模块 |
| 数据库 | MySQL 8.0 + Flyway |
| 持久层 | MyBatis-Plus 3.5.19 |
| 缓存 / 库存 | Caffeine 本地 L1 + Redis 7 L2 商品/分类缓存；Lua 原子预扣库存，数据库条件更新兜底 |
| 消息队列 | RabbitMQ（异步下单削峰、publisher confirm、批量消费、30 分钟超时取消） |
| 限流 / 幂等 | Redis 滑动窗口限流（ZSET + Lua）；`Idempotency-Key` 下单幂等 |
| 监控 | Spring Boot Actuator + Micrometer + Prometheus |
| 鉴权 | Spring Security 6 + JWT + Redis |
| 前端 | Vue 3 + Vite + TypeScript + Element Plus + Vue Router + Pinia + Axios |

## 目录结构

```text
flashmall/
├── backend/
│   ├── flashmall-common/        # 通用返回体、错误码、业务异常
│   └── flashmall-app/           # Spring Boot 启动与业务模块（按包分模块）
├── frontend/                    # Vue 3 + Vite + TypeScript
├── deploy/                      # 基础设施 Compose（MySQL/Redis/RabbitMQ）与 monitoring/ 本地 Prometheus+Grafana
├── bench/                       # k6 压测脚本与本机基线结果
├── docs/                        # 决策记录、架构说明与云服务器部署建议（4C8G / 2C4G）
└── README.md
```

## 本地启动

### 1. 基础设施（Docker）

宿主机默认使用 `3307`（MySQL）、`6381`（Redis）、`5672/15672`（RabbitMQ），避免和本机已有的 MySQL 3306、Redis 6379 以及 WSL 中继占用的 6380 冲突。

```bash
cd deploy
cp .env.example .env   # 可选，按需改端口或密码
docker compose up -d
docker compose ps      # 三个服务均为 healthy 后继续
```

### 2. 后端

```powershell
cd backend
mvn -B -DskipTests package
# 本机 PATH 默认 java 是 8，直接调用 JAVA_HOME 下的 JDK（21+）
& "$env:JAVA_HOME\bin\java.exe" -jar flashmall-app\target\flashmall-app-0.1.0-SNAPSHOT.jar
```

Linux / macOS 或 PATH 已指向 JDK 21+ 时：`java -jar flashmall-app/target/flashmall-app-0.1.0-SNAPSHOT.jar`。

- 健康接口：<http://localhost:18080/api/health>
- Actuator：<http://localhost:18080/actuator/health>

> 后端默认端口用 `18080`，因为本机 Docker 中已有其他项目的容器占用了 `8080`。需要改端口可设置 `SERVER_PORT`。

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

Flyway 启动时自动执行 `flashmall-app/src/main/resources/db/migration` 下的迁移脚本（V1 用户/商品/库存，V2 购物车/订单/支付/评价，V3 用户中心收货地址/商品收藏，V4 商品销量与列表筛选索引，V5 评价商家回复，V6 多卖家店铺、商品归属与聊天表，V7 站内通知与运营内容表，V8 卖家开店申请表）。

### 接口一览（M3–M12）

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
| GET | `/actuator/prometheus` | 公开 | Prometheus 指标（自定义 `flashmall_*` 指标 + JVM/HTTP/Redis/RabbitMQ 指标） |
| GET | `/actuator/metrics`、`/actuator/health` | 公开 | Micrometer 指标查询与健康检查 |

首期建模：每个商品单规格（一个价格、一个库存）；商品图片存 URL 字段，后续可替换为阿里云 OSS；商品新建后默认下架，需要上架后才会出现在公开接口。

### 订单状态与库存规则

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

### 3. 前端

```bash
cd frontend
pnpm install
pnpm dev
```

打开 <http://localhost:5173> 即可使用商城前台。开发服务器已配置 `/api` 代理到 `http://localhost:18080`、`/ws` WebSocket 代理到 `ws://localhost:18080`，需先启动后端和 Docker 基础设施。统一登录入口为 `/login`（旧路径 `/login/buyer`、`/login/seller` 自动重定向）。

前端页面包含（M4 基础 + M7 用户中心 + M8 展示体验 + M9 评价回复与运营后台 + M10 多卖家与实时聊天 + M11 通知与内容运营 + M12 统一账号与卖家资格 + M13 场景导购首页）：

- **商城前台**（暖橙红主题，桌面优先并支持基础窄屏布局）
  - 首页 `/`：后台动态 Banner 专题轮播（紧凑 200px，无配置时回退内置专题）、顶部公告条与公告弹窗、每日一次的欢迎弹窗、热销榜 Top3 横排小卡、「为你推荐」个性化推荐（本地搜索记录 + 热搜词，初始 8 件、每次加载更多 +4、最多 16 件，之后引导前往分类页）；不再展示全部分类和全部商品列表；点击搜索框弹出最近搜索与热搜榜下拉菜单（热搜仅展示排名与关键词，点击自动填入搜索框并搜索）；未登录点击「加入购物车」会跳转登录并在登录后回到原页面
  - 商品详情 `/products/:id`：店铺标签、商品信息、已售件数、加购、立即购买、收藏/取消收藏、💬 联系卖家（发起/复用会话）、公开评价列表（含商家回复）
  - 销量榜 `/sales-ranking`：累计销量前 10 商品排行列表，支持跳转商品详情与加入购物车
  - 搜索结果 `/search?keyword=...`：独立搜索结果页，支持排序、价格区间、仅看有货筛选、分页与加入购物车
  - 商品分类 `/categories`：左侧分类导航 + 右侧筛选与商品网格，支持加载更多、滚动自动加载与分类深链
  - 统一登录 `/login`：一个入口登录全部账号；商家/买家身份自动识别，管理员进入平台管理后台，其余账号进入商城；登录状态保持 7 天
  - 注册 `/register`：注册默认买家账号，可随时在个人中心申请卖家资格；卖家后台入口按账号是否具备卖家资格显示
  - 我的消息 `/messages`：买家与卖家双栏实时聊天（会话列表、STOMP 实时消息、未读/已读、历史消息、Enter 发送）
  - 消息通知 `/notifications`：全部/未读筛选、未读角标、全部标为已读、点击通知自动标已读并跳转订单/商品/聊天等关联页面
  - 购物车 `/cart`：勾选、改数量、删除、清空
  - 结算 `/checkout`：支持购物车选中项结算（`?productIds=1,2`）与立即购买（`?productId=..&quantity=..`）；自动加载常用收货地址并可切换
  - 我的订单 `/orders`：按状态筛选与分页，支持模拟支付、取消订单、确认收货、评价已完成的订单商品、再次购买
  - 订单详情 `/orders/:id`：状态进度、收货信息、商品明细、支付/取消/确认收货/评价、再次购买
  - 个人中心 `/account/profile`、`/account/addresses`、`/account/favorites`、`/account/seller-application`：个人资料与修改密码、收货地址簿、我的收藏、卖家资格申请与审核状态
- **卖家后台** `/seller`（`SELLER` 与 `ADMIN` 可访问；普通买家访问时提示并引导到开店申请页）
  - `/seller/products`：本店铺商品列表、新增（默认下架）、编辑、调整库存、直接上架/下架
  - `/seller/reviews`：本店铺商品评价与回复状态筛选、发布/编辑/删除商家回复
  - `/seller/chat`：本店铺买家会话列表、未读角标、实时聊天回复
  - `/seller/notifications`：卖家消息通知中心（新评价、离线买家咨询、会话已读联动）
  - 顶栏 🔔 通知入口与未读角标；菜单「聊天消息」「消息通知」分别展示未读数
- **平台管理后台** `/admin`（仅 `ADMIN` 角色可访问，卖家与普通用户会被拦回各自首页）
  - `/admin/dashboard`：后台默认首页；销售/订单/用户/评价指标卡、待处理事项、近 7 日销售趋势柱状图、可点击的订单状态分布、热销商品 Top 5、商品与评价概况
  - `/admin/orders`：订单筛选（支持 `?status=...` 深链带入）、详情抽屉、为已支付订单发货
  - `/admin/products`：平台全部店铺商品筛选（展示所属店铺）、新增（归属管理员店铺）、编辑、单独调整库存、上下架
  - `/admin/categories`：分类新增 / 编辑 / 删除（分类下有商品时展示后端 409 提示）
  - `/admin/reviews`：按商品、评分、回复状态（支持 `?replied=false/true`）、关键字筛选；发布/编辑/删除商家回复
  - `/admin/sellers`：开店申请审核（通过 / 填写原因驳回）与卖家/店铺列表、关键字查询、直接新建卖家账号与店铺
  - `/admin/contents`：运营内容管理（Banner / 顶部公告 / 欢迎弹窗的新增、编辑、启停、排序、生效时间与删除）
  - `/admin/notifications`：管理员消息通知中心（顶栏 🔔 入口）

本地演示账号：统一登录入口 `/login`。管理员 `admin / admin123` 登录后进入 `/admin/dashboard`；默认卖家 `seller / seller123`、`seller2 / seller123`、`seller_lifestyle / seller123` 等卖家账号登录后进入商城 `/`，可从顶部用户菜单进入「卖家后台」；买家可在 `/register` 注册后购物，也可在个人中心 `/account/seller-application` 提交开店申请。商品图片为空或加载失败时统一显示暖色占位图。结算提交订单会自动附带 `Idempotency-Key` 并轮询异步创建结果，创建完成后跳转订单详情。

## 验证

```bash
# 后端编译 + 单元测试 + Testcontainers 集成测试（需 Docker 运行中）
cd backend && mvn -B test

# 前端类型检查 + 构建
cd frontend && pnpm build

# Compose 配置校验
cd deploy && docker compose config

# k6 压测（Docker 版 k6，详见 bench/README.md）
docker run --rm -v "${PWD}\bench\k6:/scripts" grafana/k6 run -e RATE=10000 /scripts/product-read.js
docker run --rm -v "${PWD}\bench\k6:/scripts" grafana/k6 run -e RATE=2000 /scripts/order-submit.js
```

当前自动化测试：后端 `mvn -B -ntp test` 共 27 个测试（权限/目录、商品排序筛选与销量累计、交易生命周期、超时取消、并发不超卖、幂等、缓存一致性、滑动窗口限流、Prometheus 抓取、用户中心资料/密码/地址簿/收藏、评价回复与看板聚合、多卖家创建与商品/评价隔离、买卖聊天与 STOMP 鉴权、运营内容 CRUD 与公开生效窗口、通知中心订单/评价/离线聊天与已读联动、统一账号与开店申请审核/驳回重提、热搜榜 Redis 统计与静态兜底、个性化商品推荐关键词加权），全部通过。

## 云服务器部署（当前 4C8G）与本地监控

- **云服务器部署**：推荐把后端 + MySQL + Redis + RabbitMQ 全部放在 4C8G 云服务器上，按 [docs/deployment-4c8g.md](docs/deployment-4c8g.md) 分配内存与 JVM 参数；本地电脑只运行 k6 压测和监控，避免占用云端资源。2C4G 最低配建议保留在 [docs/deployment-2c4g.md](docs/deployment-2c4g.md)。
- **本地监控栈**：
  ```powershell
  docker compose -f deploy/monitoring/docker-compose.yml up -d
  ```
  - Prometheus：<http://localhost:9090>（默认抓取本机后端；抓取云服务器时修改 `deploy/monitoring/prometheus.yml` 的 target，推荐走 SSH 隧道）
  - Grafana：<http://localhost:3000>（`admin / admin123`），已预置 **FlashMall 高并发总览** 仪表盘（QPS、P95/P99、5xx 错误率、缓存命中率、受理/落库、库存预扣、限流拒绝、JVM 堆等）
  - 已在本机实际启动验证：Prometheus 目标 UP，Grafana 数据源与 10 个面板的仪表盘自动加载；国内网络拉取镜像可用 `$env:MONITORING_REGISTRY='docker.m.daocloud.io'`（见 [deploy/monitoring/README.md](deploy/monitoring/README.md)）。
- **当前本机运行服务**：Docker Desktop 中 `flashmall-mysql/redis/rabbitmq`（基础设施）、`flashmall-prometheus`、`flashmall-grafana` 运行中；本地后端（`http://localhost:18080`）与 Vite 开发服务器（`http://localhost:5173`）保持运行供试用。统一登录入口 `/login`，本地演示账号：管理员 `admin / admin123`、卖家 `seller / seller123`、`seller2 / seller123`、`seller_lifestyle / seller123`、示例买家 `chatbuyer_2ft517 / pass1234`（也可自行注册买家并在个人中心申请开店）；本地 5 个分类、6 个卖家店铺、22 个演示商品已整理完毕，便于调试首页推荐、分类加载更多与交易流程。
