# FlashMall

高并发电商系统（学习与作品集项目）：Java 21 + Spring Boot 3.5 + MySQL 8 + Redis 7 + RabbitMQ + Vue 3 + Element Plus。

## 项目简介

FlashMall 是一套面向个人用户的轻量级电商系统，覆盖「浏览商品 → 购物车 → 下单支付 → 履约收货 → 评价互动」完整交易链路，同时支持多卖家店铺经营、统一账号与卖家资格申请、实时聊天、站内通知、运营内容配置和平台管理后台。

- 在线演示：<http://47.115.218.199>（4C8G 阿里云服务器，nginx 80 提供前端静态站点并反代 `/api`、`/actuator`；HTTP 演示地址，后续可绑定域名并配置 HTTPS）
- 演示数据：5 个分类、6 个卖家店铺、22 个在售商品，商品图位于 `frontend/public/demo-products/`（本地与云端共用，见 [docs/demo-images.md](docs/demo-images.md)）
- 管理员密码等敏感配置保存在云端 `/opt/flashmall/flashmall.env`，不提交到仓库

## 核心功能

- **商城前台**：首页 Banner 运营位、热销榜 Top3、结合最近搜索与热搜词的个性化推荐流；独立商品分类页、搜索结果页、销量榜页；商品详情、购物车、结算、订单、评价、收藏与收货地址簿
- **统一账号与卖家资格**：统一 `/login` 登录入口；所有账号均可购物，卖家保留完整买家能力；买家可在线提交开店申请，管理员审核通过后开通卖家后台
- **多卖家经营后台**：`/seller` 下按店铺隔离商品管理、库存调整、评价回复、买家聊天与消息通知
- **实时聊天与通知**：WebSocket + STOMP 实时聊天、离线消息合并提醒、订单/评价/聊天/开店申请站内通知中心
- **运营内容**：后台配置首页 Banner、顶部公告与欢迎弹窗，支持生效时间、排序与启停
- **平台管理后台**：数据看板、订单发货、商品/分类管理、评价管理、卖家与开店申请审核、内容运营

## 技术栈

| 层 | 选型 |
|---|---|
| 后端 | Java 21、Spring Boot 3.5.16、Maven 多模块 |
| 数据库 | MySQL 8.0 + Flyway |
| 持久层 | MyBatis-Plus 3.5.19 |
| 缓存 / 库存 | Caffeine 本地 L1 + Redis 7 L2 商品/分类缓存；Lua 原子预扣库存，数据库条件更新兜底 |
| 消息队列 | RabbitMQ（异步下单削峰、publisher confirm、批量消费、30 分钟超时取消） |
| 限流 / 幂等 | Redis 滑动窗口限流（ZSET + Lua）；`Idempotency-Key` 下单幂等 |
| 实时通信 | WebSocket + STOMP |
| 监控 | Spring Boot Actuator + Micrometer + Prometheus |
| 鉴权 | Spring Security 6 + JWT + Redis |
| 前端 | Vue 3 + Vite + TypeScript + Element Plus + Vue Router + Pinia + Axios |

## 核心设计

- **高并发读**：商品详情/列表/分类采用 Caffeine L1 + Redis L2 两级缓存，全局版本键失效 + TTL 抖动 + 空值缓存 + 分段锁防击穿
- **库存与下单**：Redis + Lua 原子预扣库存，RabbitMQ 批量异步落库，数据库条件更新作为防超卖最终兜底；取消订单与超时取消幂等回补库存
- **幂等与限流**：下单支持 `Idempotency-Key`；认证与下单接口使用 Redis 滑动窗口限流
- **可观测性**：暴露 Prometheus 指标（HTTP、JVM、缓存、库存预扣、下单受理/落库、限流拒绝等），支持 Grafana 看板
- **卖家与权限隔离**：商品、评价、聊天按店铺归属隔离；统一账号支持买家/卖家/管理员权限与卖家资格审核

## 目录结构

```text
flashmall/
├── backend/
│   ├── flashmall-common/        # 通用返回体、错误码、业务异常
│   └── flashmall-app/           # Spring Boot 启动与业务模块（按包分模块）
├── frontend/                    # Vue 3 + Vite + TypeScript
├── deploy/                      # 基础设施 Compose（MySQL/Redis/RabbitMQ）与 monitoring/ 本地 Prometheus+Grafana
├── bench/                       # k6 压测脚本与本机基线结果
├── docs/                        # 功能、配置、接口、推进记录、部署与决策文档
└── README.md
```

## 本地启动

### 1. 基础设施（Docker）

宿主机默认使用 `3307`（MySQL）、`6381`（Redis）、`5672/15672`（RabbitMQ），避免与本机已有服务冲突。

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
# 本机 PATH 默认 java 不是 21+ 时，直接调用 JAVA_HOME 下的 JDK
& "$env:JAVA_HOME\bin\java.exe" -jar flashmall-app\target\flashmall-app-0.1.0-SNAPSHOT.jar
```

Linux / macOS 或 PATH 已指向 JDK 21+ 时：`java -jar flashmall-app/target/flashmall-app-0.1.0-SNAPSHOT.jar`。

- 后端默认端口：`18080`（可用 `SERVER_PORT` 修改）
- 健康接口：<http://localhost:18080/api/health>
- Actuator：<http://localhost:18080/actuator/health>

数据库连接、JWT、订单、缓存、限流等环境变量见 [docs/configuration.md](docs/configuration.md)。

### 3. 前端

```bash
cd frontend
pnpm install
pnpm dev
```

打开 <http://localhost:5173> 即可使用商城前台。开发服务器已配置 `/api` 代理到 `http://localhost:18080`、`/ws` WebSocket 代理到 `ws://localhost:18080`，需先启动后端和 Docker 基础设施。

## 演示账号

本地默认账号（统一登录入口 `/login`）：

| 角色 | 账号 | 密码 |
|---|---|---|
| 平台管理员 | `admin` | `admin123` |
| 默认卖家 | `seller` | `seller123` |
| 其他演示卖家 | `seller2` / `seller_lifestyle` / `seller_home` / `seller_style` / `seller_book` | `seller123` |
| 示例买家 | `chatbuyer_2ft517` | `pass1234` |

买家可在 `/register` 自行注册，并在个人中心 `/account/seller-application` 提交开店申请；卖家账号同样可在商城购物。

## 文档导航

- [docs/features.md](docs/features.md)：页面与功能清单
- [docs/configuration.md](docs/configuration.md)：环境变量与 Flyway 迁移说明
- [docs/api.md](docs/api.md)：接口一览、订单状态与库存/缓存/限流规则
- [docs/progress.md](docs/progress.md)：项目推进记录、验证与运行状态
- [docs/decisions.md](docs/decisions.md)：技术决策与问题复盘
- [docs/demo-images.md](docs/demo-images.md)：演示图片说明与来源
- [docs/deployment-4c8g.md](docs/deployment-4c8g.md) / [docs/deployment-2c4g.md](docs/deployment-2c4g.md)：云服务器部署说明
- [bench/README.md](bench/README.md)：压测基线与优化记录
- [deploy/monitoring/README.md](deploy/monitoring/README.md)：Prometheus/Grafana 本地监控
