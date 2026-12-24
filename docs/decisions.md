# FlashMall 决策记录

## 2026-12-24：项目目标与首期范围

- 定位：学习与作品集，不接入真实支付和真实用户。
- 高并发口径：商品读接口 10,000 QPS，下单写接口 2,000 TPS；先本机基线，最终云服务器复测。
- 首期周期：1–2 周做出第一个可运行版本。
- 架构起点：模块化单体，按压测瓶颈渐进演进。
- 首期功能：注册/登录、商品、购物车、下单、模拟支付、取消订单、评价、最小运营后台。
- 取消订单（简化版）：
  - 待支付订单可手动取消；30 分钟未支付由 RabbitMQ 延迟消息自动取消。
  - 取消时回补库存；重复取消幂等，不会重复回补。
  - 已支付订单首期不做取消/退款。
- 评价：仅已完成订单可评价，每个订单商品评价一次（1–5 星 + 文字）；商品详情展示，后台可查看。

## 2026-12-24：技术选型

| 决策项 | 选择 | 说明 |
|---|---|---|
| 后端版本 | Java 21 + Spring Boot 3.5.16 | 本机 JDK 22 通过 `--release 21` 编译 |
| 数据库 | MySQL 8.0 + Flyway | 表结构版本化管理 |
| 持久层 | MyBatis-Plus 3.5.19 | 复杂 SQL 手写可控 |
| 缓存 / 防超卖 | Redis 7 + Lua 原子预扣 | 数据库条件更新兜底 |
| 消息队列 | RabbitMQ | TTL + 死信队列实现超时取消 |
| 鉴权 | Spring Security 6 + JWT + Redis | 退出登录黑名单 / refresh token |
| 支付 | 自建模拟支付 | 记录模拟流水，不依赖第三方 |
| 前端 | Vue 3 + Vite + TypeScript + Element Plus + Vue Router + Pinia + Axios | 前后端分离 |
| 仓库与构建 | 单仓库 + Maven 多模块 | 后端先拆 `flashmall-common`、`flashmall-app` |

## 2026-12-24：M2 骨架约定

- 后端业务按包划分（`user`、`product`、`inventory`、`cart`、`order`、`payment`、`review`、`admin`），首期不拆成多个 Maven 业务模块。
- 后端默认端口 `18080`（本机已有其他项目容器占用 `8080`）。
- Docker Compose 宿主机端口：MySQL `3307`、Redis `6381`、RabbitMQ `5672`、管理台 `15672`，避开本机已占用的 MySQL `3306`、Redis `6379`、WSL 中继占用的 `6380` 及其他项目容器占用的 `8080`。
- 本地密钥只放在 `deploy/.env`（已 gitignore），仓库只提交 `.env.example`。

## 2026-12-24：M3 建模选择

- 商品采用**单规格**建模（每个商品一个价格、一个库存）；多规格 SKU 留到后续版本。
- 商品图片使用 **URL 字段**（`imageUrl`），后续可将上传接入阿里云 OSS，不改动商品主表语义。
- 管理员账号由启动初始化器创建：读取 `ADMIN_USERNAME`、`ADMIN_PASSWORD`、`ADMIN_NICKNAME`，账号不存在时创建 `ADMIN` 角色用户；仓库仅提供本地开发默认值，部署时用环境变量覆盖。
- 登录令牌：JWT Access Token（默认 30 分钟）；Refresh Token 为随机串存 Redis（默认 7 天），刷新时一次性消费并轮换。退出登录将 Access Token 的 `jti` 写入 Redis 黑名单并吊销 Refresh Token。
- 商品新建默认为 `OFF_SHELF`，上架 `ON_SALE` 后才出现在公开商品查询；后台库存单独存于 `inventory` 表，便于后续用条件更新和 Redis 预扣扩展。

## 2026-12-24：M3b 交易链路

- 下单请求提交 `items(productId, quantity)` 与收货信息；服务端读取商品当前价格并写入订单快照，不信任前端传入的价格；同一订单重复商品直接拒绝。
- 库存扣减使用单条条件更新 `UPDATE inventory SET stock = stock - ? WHERE product_id = ? AND stock >= ?`，任一商品扣减失败则整单回滚；按 `productId` 升序扣减以降低多商品订单死锁概率。
- 状态机：`PENDING_PAYMENT -> PAID -> SHIPPED -> COMPLETED`，以及 `PENDING_PAYMENT -> CANCELLED`。支付、取消、发货、确认收货都用 `WHERE status = 前置状态` 的条件更新抢占状态，非法状态返回 409。
- 取消幂等：只有成功把订单从 `PENDING_PAYMENT` 更新为 `CANCELLED` 的请求才回补库存；重复取消和重复超时消息都不会重复回补。已支付订单首期不可取消/退款。
- 30 分钟超时取消：RabbitMQ 延迟队列使用 **消息级 TTL + 死信交换（DLX）**，到期消息路由到超时队列，消费后按订单 ID 幂等取消。消费前不判断过期时间，是否到期由消息 TTL 保证；`ORDER_PAYMENT_TIMEOUT` 可配置（测试用 8s）。M3 发送失败仅记录日志并依靠手动取消兜底，后续可升级为 outbox。
- 模拟支付：`POST /api/orders/{id}/pay` 固定渠道 `MOCK`，`payments.order_id` 唯一；重复支付返回同一流水，已取消订单拒绝支付。
- 评价：仅订单本人且订单为 `COMPLETED` 时可评价；`reviews.order_item_id` 唯一约束 + 事务内查重保证每个订单商品只能评价一次；公开评价只暴露昵称，后台可查看用户名。
- 时间字段（订单创建/支付/取消、评价等）统一由应用使用 JVM 本地时间写入，避免数据库时区与 JVM 时区不一致影响超时判断。
- 自动化验证：Testcontainers（MySQL 8 + Redis 7 + RabbitMQ 3.13）集成测试覆盖权限、完整交易状态流转、重复支付/重复取消幂等、评价唯一、真实 MQ 超时取消，以及 30 并发抢 10 件库存仅 10 单成功。

## 里程碑

| 阶段 | 内容 | 状态 |
|---|---|---|
| M0 需求基线 | 功能边界、验收口径、项目名 | 完成 |
| M1 技术选型 | 数据库、ORM、缓存、MQ、鉴权、支付、构建 | 完成 |
| M2 项目骨架 | 后端 / 前端 / Compose / 文档 / 首次提交 | 完成 |
| M3 核心后端 | 数据模型、迁移、用户/商品/库存/购物车/订单/支付/评价 API | 完成 |
| M4 最小前端 | 用户端核心页面 + 最小后台 | 待开始 |
| M5 高并发加固 | 缓存、防超卖、幂等、MQ、限流、监控 | 待开始 |
| M6 压测与收尾 | k6/JMeter、Prometheus/Grafana、云服务器复测、文档 | 待开始 |
