# FlashMall

高并发电商系统（学习与作品集项目）：Java 21 + Spring Boot 3.5 + MySQL 8 + Redis 7 + RabbitMQ + Vue 3 + Element Plus。

> 当前阶段：**M3a 账户与商品已完成**，下一步进入 **M3b 交易链路**。完整计划见 [docs/decisions.md](docs/decisions.md)。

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
| 缓存 / 库存 | Redis 7 + Lua 原子预扣，数据库条件更新兜底 |
| 消息队列 | RabbitMQ（异步下单、30 分钟超时取消、库存回补） |
| 鉴权 | Spring Security 6 + JWT + Redis |
| 前端 | Vue 3 + Vite + TypeScript + Element Plus + Vue Router + Pinia + Axios |

## 目录结构

```text
flashmall/
├── backend/
│   ├── flashmall-common/        # 通用返回体、错误码、业务异常
│   └── flashmall-app/           # Spring Boot 启动与业务模块（按包分模块）
├── frontend/                    # Vue 3 + Vite + TypeScript
├── deploy/                      # Docker Compose 基础设施（MySQL/Redis/RabbitMQ）
├── docs/                        # 决策记录与架构说明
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

Flyway 启动时自动执行 `flashmall-app/src/main/resources/db/migration` 下的迁移脚本。

### 当前接口（M3a）

| 方法 | 路径 | 权限 | 说明 |
|---|---|---|---|
| GET | `/api/health` | 公开 | 健康检查 |
| POST | `/api/auth/register` | 公开 | 注册普通用户 |
| POST | `/api/auth/login` | 公开 | 登录，返回 access / refresh token |
| POST | `/api/auth/refresh` | 公开 | 轮换刷新令牌（旧 refresh token 立即失效） |
| POST | `/api/auth/logout` | 登录 | access token 拉黑并吊销 refresh token |
| GET | `/api/auth/me` | 登录 | 当前用户信息 |
| GET | `/api/categories` | 公开 | 分类列表 |
| GET | `/api/products?page=&size=&categoryId=&keyword=` | 公开 | 在售商品分页 |
| GET | `/api/products/{id}` | 公开 | 在售商品详情 |
| GET | `/api/admin/products?page=&size=&categoryId=&keyword=&status=` | 管理员 | 后台商品分页 |
| POST / GET / PUT | `/api/admin/products`、`/api/admin/products/{id}` | 管理员 | 新增 / 查看 / 编辑商品（单规格） |
| PATCH | `/api/admin/products/{id}/status` | 管理员 | 上下架（`ON_SALE` / `OFF_SHELF`） |
| GET / PUT | `/api/admin/products/{id}/inventory` | 管理员 | 查看 / 调整库存 |
| POST / PUT / DELETE | `/api/admin/categories`、`/api/admin/categories/{id}` | 管理员 | 新增 / 编辑 / 删除分类（分类下有商品时禁止删除） |

首期建模：每个商品单规格（一个价格、一个库存）；商品图片存 URL 字段，后续可替换为阿里云 OSS；商品新建后默认下架，需要上架后才会出现在公开接口。

### 3. 前端

```bash
cd frontend
pnpm install
pnpm dev
```

打开 <http://localhost:5173>，页面会调用 `/api/health` 显示后端状态。开发服务器已配置 `/api` 代理到 `http://localhost:18080`。

## 验证

```bash
# 后端编译 + 单元测试 + Testcontainers 集成测试（需 Docker 运行中）
cd backend && mvn -B test

# 前端类型检查 + 构建
cd frontend && pnpm build

# Compose 配置校验
cd deploy && docker compose config
```
