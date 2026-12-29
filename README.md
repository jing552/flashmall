# FlashMall

高并发全栈电商系统（学习与作品集项目）：**Java 21 + Spring Boot 3.5 + MySQL 8 + Redis 7 + RabbitMQ + Vue 3 + TypeScript + Element Plus**。

## 项目简介

FlashMall 是一套面向个人用户的轻量级电商系统，覆盖「浏览商品 → 购物车 → 下单支付 → 履约收货 → 评价互动 → 退货退款」完整交易链路，同时支持多卖家店铺经营、统一账号与卖家资格申请、限时秒杀、优惠券活动、实时聊天、站内通知、运营内容配置和平台管理后台。

- **在线演示**：<http://47.115.218.199>（4C8G 阿里云服务器；nginx 80 提供前端静态站点并反代 `/api`、`/ws`、`/actuator`；当前为 HTTP 演示地址）
- **演示数据**：5 个分类、6 个卖家店铺、限时秒杀与年终活动优惠券；本地演示库 22 个在售商品，云端演示库 53 个在售商品（含多规格商品、测试店铺 2 个测试商品，以及 12-27 新增的 10 个在售商品）；商品支持多规格 SKU（如键位、颜色等属性组合，独立价格、库存与图片）；商品图 27 张位于 `frontend/public/demo-products/`（本地与云端共用，见 [docs/demo-images.md](docs/demo-images.md)）；云端另有 10 个积分兑换奖励（优惠券 + 实物）
- **配置安全**：管理员密码、JWT 密钥等敏感配置保存在云端 `/opt/flashmall/flashmall.env`，不提交到仓库

## 核心功能

### 商城前台
- **首页**：动态 Banner 轮播、顶部公告条（支持跳转活动页、当天关闭）、热销榜 Top3、结合本地搜索记录与热搜词的个性化推荐流
- **导购与搜索**：独立商品分类页、搜索结果页、销量榜；搜索框支持最近搜索与双列热搜榜（Redis 热门统计，不暴露搜索次数）
- **限时秒杀** `/seckill`：活动倒计时、秒杀价/原价对比、每人限购说明、立即抢购；不展示库存与内部数量
- **年终好物节** `/campaign/year-end`：满减券与无门槛券领取、活动精选好物、分类与销量榜入口
- **商品详情**：多规格属性选择（如键位/颜色，联动 SKU 价格、库存状态与规格图片）、店铺标签可点击进入店铺主页、秒杀活动卡片、活动优惠券概要、加购/立即购买、收藏、联系卖家、公开评价与商家回复
- **店铺主页** `/shops` / `/shops/:id`：店铺列表支持搜索店铺，店铺主页展示简介与全部在售商品，支持分类筛选、店内搜索、排序与分页；商品详情店铺标签与销量榜店铺名可点击进入
- **积分兑换**：支持优惠券与实物奖励兑换（同款优惠券可持有多张、兑换频率不限制/每日/每周），实物奖励支持后台发货与买家确认收货；个人中心侧边栏与头像菜单均可进入积分页
- **交易闭环**：购物车、结算（地址簿联动、新地址自动保存、按店铺独立选券与实付试算、秒杀结算、预计获得积分）、模拟支付、取消/超时关闭、卖家发货填写物流公司/单号、买家查看物流、按店铺确认收货（发货 7 天自动确认收货）、评价、再次购买、售后（未发货仅退款；已发货/已完成退货退款，支持凭证图片、店铺退货地址、后台配置原因、超时自动关闭/自动确认收货、详情进度时间线，自动回补库存、回退销量、扣回积分）
- **积分系统**：支付成功按实付金额返积分（默认 1 元=1 积分）、每日签到周期奖励、每日幸运转盘抽积分、积分流水分页；积分兑换优惠券或精选实物奖励（实物支持地址簿/手填收货信息与后台发货）；顶部头像菜单与个人中心侧边栏均可进入积分页
- **个人中心**：个人资料（账号、手机号、昵称）与密码、收货地址簿、我的收藏、我的优惠券、我的积分、卖家资格申请
- **AI 客服**：仅登录买家/卖家可见的商城前台悬浮客服窗；支持商品/订单物流/售后/积分/优惠券/收藏/地址查询及平台 FAQ/售后规则/商品说明知识库检索，7 个写操作（购物车变更、领券、收藏、签到、单店铺下单）通过确认卡片按钮确认后执行，下单自动选最优券且仅生成待支付订单；支持会话历史继续/重命名/物理删除、流式回答与站内跳转链接、统一异常兜底与限流
- **顶部导航**：横向三栏布局——左侧品牌与商城浏览导航、中间搜索框、右侧头像菜单；订单、购物车、聊天、通知与未读/数量提醒统一收在头像菜单中

### 统一账号与权限边界
- 统一 `/login` 登录入口，字段为「账号 / 手机号」，两者均可配合密码登录；注册需填写账号、手机号（含短信验证码流程，演示环境验证码固定为 `111111`）、选填昵称与密码；支持通过注册手机号验证码找回并重置密码
- 角色分为 `USER`（买家）、`SELLER`（卖家，保留完整买家能力）、`ADMIN`（平台管理员）；账号与手机号互不冲突，存量账号仍可用原账号登录
- 买家可在线申请开店，管理员审核通过后开通卖家后台
- **管理员权限边界**：仅保留平台管理后台与商城浏览页面，无卖家后台/卖家资格；购物车、下单、收藏、聊天等买家操作对管理员隐藏或拦截

### 卖家后台（仅 `SELLER`）
- 按店铺隔离：商品管理（新增默认下架、多规格属性与 SKU 组合生成、规格价格/库存/图片、按规格调整库存、直接上下架）、店铺订单（本店独立发货单、发货填写物流公司/单号、净销售额/退款率统计、退款/已退数量展示）、退货管理（本店仅退款/退货退款审核、拒绝、确认收货退款、退货地址设置）、评价回复、买家聊天、消息通知

### 平台管理后台（仅 `ADMIN`）
- 数据看板（销售趋势、订单状态、热销 Top5、评价概况、售后退货率与近 7 日退款趋势）、订单管理（只读，含各店铺发货进度与退款标记）、退货管理（只读筛选/详情与退货原因配置）、商品/分类管理、评价回复管理、卖家管理与开店审核
- 运营内容：Banner / 公告 / 欢迎弹窗（预留）、优惠券管理、限时秒杀活动管理、积分管理（兑换奖励、兑换记录发货、积分规则、积分调整）

### 实时互动与通知
- WebSocket + STOMP 买卖双方实时聊天，消息先落库后推送，支持未读/已读与离线消息通知
- 站内通知中心：支付、发货、取消、收货、退货申请/审核/寄回/退款完成、评价、回复、聊天离线消息、卖家申请审核等事件通知

## 技术栈

| 层 | 选型 |
|---|---|
| 后端 | Java 21、Spring Boot 3.5.16、Maven 多模块 |
| 数据库 | MySQL 8.0 + Flyway（V1–V27 迁移） |
| 持久层 | MyBatis-Plus 3.5.19 |
| 缓存 / 库存 | Caffeine 本地 L1 + Redis 7 L2 商品/分类缓存；Redis + Lua 库存预扣与数据库条件更新兜底 |
| 消息队列 | RabbitMQ（异步下单削峰、publisher confirm、批量消费、TTL + 死信队列超时取消） |
| 限流 / 幂等 | Redis 滑动窗口限流（ZSET + Lua）；`Idempotency-Key` 下单幂等 |
| 实时通信 | WebSocket + STOMP（JWT 鉴权） |
| AI 客服 | AgentScope Java 2.0.5 + DeepSeek（OpenAI 兼容接口）+ SSE + 阿里云百炼 `text-embedding-v4` RAG（`mock` 假向量仅用于本地 E2E） |
| 监控 | Spring Boot Actuator + Micrometer + Prometheus + Grafana + OpenTelemetry API/Span |
| 鉴权 | Spring Security 6 + JWT Access/Refresh Token + Redis 黑名单 |
| 前端 | Vue 3 + Vite + TypeScript + Element Plus + Vue Router + Pinia + Axios |

## 核心设计

- **高并发读**：商品详情/列表/分类采用 Caffeine L1 + Redis L2 两级缓存，全局版本键失效 + TTL 抖动 + 空值缓存 + JVM 分段锁防击穿
- **库存与下单**：按 SKU 独立管理价格与库存，Redis + Lua 按 SKU 原子预扣库存，RabbitMQ 批量异步落库，数据库 SKU 条件更新作为防超卖最终兜底；取消/超时取消幂等回补库存并同步商品聚合库存
- **多规格 SKU**：商品可配置多个规格属性并组合为 SKU（每个 SKU 独立价格、库存和图片），老商品自动迁移为默认单规格；购物车、订单、秒杀均精确到 SKU，商品列表价格取启用规格最低价、库存为启用规格库存之和
- **幂等与限流**：下单支持 `Idempotency-Key`；认证与下单接口使用 Redis 滑动窗口限流，超限返回 429
- **优惠券**：支持单适用范围（全场 / 指定分类 / 指定商品 / 指定店铺，可排除秒杀）与可叠加开关；多店铺订单按店铺分组独立选券（每店最多 3 张可叠加券、不可叠加券店内独占、同券不可跨店），每张券按适用商品金额独立判断门槛并封顶，Redis Lua 防超发与限领 + 数据库条件更新/唯一索引兜底；状态机 `UNUSED → LOCKED → USED`，取消/超时/失败自动释放；订单逐张保存券名称与抵扣金额快照，优惠直接计入对应店铺发货单
- **正向发货与自动确认**：卖家发货必须填写物流公司/物流单号（旧接口调用可省略保持兼容），买家在订单列表/详情查看物流并收到含物流通知；发货超过 7 天未确认收货自动确认完成（可配置/可关闭）
- **找回密码**：`POST /api/auth/password-reset/sms-code` 向已注册手机号发送独立验证码，`POST /api/auth/password-reset` 校验验证码后重置密码；登录页提供「忘记密码？」入口
- **售后退货**：未发货订单可申请仅退款（卖家同意后直接退款并取消全额退款子单）；已发货/已完成订单走退货退款（审核 → 寄回 → 确认收货退款）；退款按商品实付（扣除按原价比例分摊的店铺优惠）计算并校准尾差，完成后回补 SKU 库存/Redis、回退销量、按累计退款比例扣回购物积分（`ORDER_REFUND` 流水），优惠券不返还；支持后台配置原因、店铺退货地址快照、最多 3 张凭证图片（本地 `${UPLOAD_DIR}/evidence`）、超时自动关闭/自动确认收货；管理员后台只读查看并配置原因
- **下单可靠性**：`order_outbox` 持久化待投递下单消息，发布失败指数退避重试，超限转 `DEAD` 并释放预扣库存/券/秒杀名额与标记失败；孤儿预留对账跳过仍在重试的 outbox 订单
- **限时秒杀**：Redis Lua 原子校验名额与每人限购 + 数据库配额表兜底；下单预占、落库确认、取消/超时/失败释放，与普通订单共享真实商品库存
- **AI 客服、知识库与画像**：AgentScope Java 2.0.5 `ReActAgent` + 工具权限 `ASK`/`ALLOW`；只读工具按当前用户查询并脱敏，写操作需确认卡片按钮确认（TTL 5 分钟、事务 + 幂等、批量全确认/全取消、过期扫描）；会话按用户隔离，删除物理级联清理全部 AI 表与 `agentscope_sessions` 状态；上下文按 token 阈值先压缩历史工具结果再调用 DeepSeek 生成摘要，完整历史保留在 `ai_messages`；`search_knowledge_base` 只读工具检索平台 FAQ、多份售后规则模板与商品说明（SQL 维护、分块 + mock/阿里云百炼 `text-embedding-v4` 向量，返回片段与来源链接，下架商品隐藏，预留店铺选择规则模板）；`ai_user_profiles` 结构化用户画像方案 A（画像保存在服务端，包含偏好分类/预算/品牌规格/沟通风格/售后偏好/脱敏地址，不在个人中心提供修改入口，AI 通过 `get_user_profile` 只读工具读取）；统一兜底不暴露模型/供应商异常
- **可观测性**：暴露 Prometheus 指标（HTTP、JVM、缓存、库存预扣、下单受理/落库、限流拒绝、AI 调用/限流/确认等），支持 Grafana 看板
- **权限隔离**：多卖家商品/评价/聊天按店铺隔离；统一账号按角色收敛入口与接口权限

## 目录结构

```text
flashmall/
├── backend/
│   ├── flashmall-common/          # 通用返回体、错误码、业务异常
│   └── flashmall-app/             # Spring Boot 启动与业务模块（按包分模块）
├── frontend/                      # Vue 3 + Vite + TypeScript 前端
├── deploy/                        # 基础设施 Compose（MySQL/Redis/RabbitMQ）与 monitoring/ 本地监控
├── bench/                         # k6 压测脚本与本机/云端基线结果
├── docs/                          # 项目文档（入口：docs/README.md）
└── README.md
```

## 本地启动

### 环境要求
- JDK 21+（当前开发使用 **BellSoft Liberica JDK 22**）
- Maven 3.9+
- Node.js 20+ 与 pnpm
- Docker Desktop（用于 MySQL / Redis / RabbitMQ）

### 1. 基础设施（Docker）

宿主机默认端口：`3307`（MySQL）、`6381`（Redis）、`5672/15672`（RabbitMQ），避免与本机已有服务冲突。

```bash
cd deploy
cp .env.example .env   # 可选，按需修改端口或密码
docker compose up -d
docker compose ps      # 三个服务均为 healthy 后继续
```

### 2. 后端

```powershell
cd backend
mvn -B -DskipTests package
# 如终端默认 java 不是 21+，显式使用 JAVA_HOME 下的 JDK 22
& "$env:JAVA_HOME\bin\java.exe" -jar flashmall-app\target\flashmall-app-0.1.0-SNAPSHOT.jar
```

Linux / macOS 或 PATH 已指向 JDK 21+：`java -jar flashmall-app/target/flashmall-app-0.1.0-SNAPSHOT.jar`。

- 后端默认端口：`18080`（`SERVER_PORT` 可覆盖）
- 健康检查：<http://localhost:18080/api/health>
- Actuator：<http://localhost:18080/actuator/health>
- 环境变量与 Flyway 迁移见 [docs/configuration.md](docs/configuration.md)

### 3. 前端

```bash
cd frontend
pnpm install
pnpm dev
```

打开 <http://localhost:5173>。Vite 已配置 `/api` 代理到 `http://localhost:18080`、`/ws` 代理到 `ws://localhost:18080`，请先启动基础设施与后端。

可选冒烟测试（需本地后端与前端运行中，使用本机 Edge）：`pnpm test:e2e`。

## 演示账号

本地默认账号（统一登录入口 `/login`）：

| 角色 | 账号 | 密码 |
|---|---|---|
| 平台管理员 | `admin` | `admin123` |
| 默认卖家 | `seller` / `seller2` / `seller_lifestyle` / `seller_home` / `seller_style` / `seller_book` | `seller123` |
| 示例买家 | `chatbuyer_2ft517` | `pass1234` |

买家可在 `/register` 自行注册，并在个人中心 `/account/seller-application` 提交开店申请；卖家账号同样可在商城购物。管理员账号仅用于管理后台与商城浏览。

## 文档导航

- [knowledge/README.md](knowledge/README.md)：项目知识库入口（新对话必读：规则 / SDD 规范 / 项目技能、长期目标与当前短期状态）
- [docs/README.md](docs/README.md)：文档总览、阅读路径与维护约定
- [docs/features.md](docs/features.md)：页面清单、角色权限矩阵与功能说明
- [docs/api.md](docs/api.md)：接口约定、分模块接口一览与订单/缓存/限流规则
- [docs/configuration.md](docs/configuration.md)：环境变量、端口与 Flyway 迁移说明
- [docs/progress.md](docs/progress.md)：里程碑推进、验证与当前运行状态
- [docs/decisions.md](docs/decisions.md)：技术决策与问题复盘
- [docs/demo-images.md](docs/demo-images.md)：演示图片说明与来源
- [.github/workflows/ci.yml](.github/workflows/ci.yml)：GitHub Actions CI（后端测试 + 前端构建）
- [docs/deployment-4c8g.md](docs/deployment-4c8g.md) / [docs/deployment-2c4g.md](docs/deployment-2c4g.md)：云服务器部署说明
- [bench/README.md](bench/README.md)：压测基线与优化记录
- [deploy/monitoring/README.md](deploy/monitoring/README.md)：Prometheus / Grafana 本地监控
