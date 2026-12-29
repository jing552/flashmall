# 4 核 8G 云服务器部署建议（当前推荐）

你当前使用 **4C8G** 云服务器：适合把 **Spring Boot 后端 + MySQL 8 + Redis 7 + RabbitMQ 3.13** 全部部署在云端同一台机器上；**本地电脑只运行 k6 压测和 Prometheus/Grafana 监控**。这样资源充足、链路短，也避免跨公网访问数据库/中间件。

> 2C4G 的最低配说明保留在 `docs/deployment-2c4g.md`；4C8G 可以按下面更宽松的参数部署。

## 推荐部署结构

```text
云服务器 4C8G（同一台）：
  Spring Boot 后端      JVM -Xms1g -Xmx2g（总占用约 2.3–2.5G）
  MySQL 8               innodb_buffer_pool_size=1.5G（总占用约 2G）
  Redis 7               maxmemory 512mb（库存/幂等/缓存/限流，noeviction）
  RabbitMQ 3.13         约 1G（内存高水位 1GB）
  OS / Docker / 页缓存  约 1–2G，建议额外 2G swap 兜底

本地电脑：
  k6 压测（Docker 容器 grafana/k6）
  Prometheus + Grafana（deploy/monitoring，抓取云端 /actuator/prometheus）
```

## JVM 参数

```bash
java -Xms1g -Xmx2g -XX:+UseG1GC -XX:MaxGCPauseMillis=200 \
  -jar flashmall-app-0.1.0-SNAPSHOT.jar
```

- 堆 2G 足够支撑 Tomcat 200 线程、异步消费与 Redis/MySQL 客户端；建议保留 `-Xms` 与 `-Xmx` 一致避免运行期扩容抖动。
- 如需更高吞吐可调整 `TOMCAT_MAX_THREADS=300`，但优先观察 CPU 与数据库压力。
- Hikari 连接池：`DB_POOL_MAX=20`（默认）即可，压测时若 MySQL CPU 高可降到 12–16。
- 异步订单消费者：默认 `ORDER_CREATE_CONCURRENCY=8`、`ORDER_CREATE_BATCH_SIZE=20`；4C8G 可先保持默认，压测后可根据 DB 能力调到 8–16。

## 中间件配置（建议在 `deploy/docker-compose.yml` 基础上调整）

| 服务 | 建议配置 |
|---|---|
| MySQL 8 | 内存上限约 2G；`--innodb-buffer-pool-size=1.5G --max-connections=150`；保留 `--character-set-server=utf8mb4 --collation-server=utf8mb4_unicode_ci` |
| Redis 7 | 内存上限约 700M；`maxmemory 512mb`、`maxmemory-policy noeviction`（不要淘汰 `flashmall:stock:*`、幂等与限流键；Redis 只是缓存/计数，持久化建议 `appendonly yes`） |
| RabbitMQ 3.13 | 内存上限约 1G；`RABBITMQ_VM_MEMORY_HIGH_WATERMARK=0.6`；数据卷持久化；不用时清空压测队列 |
| 系统 | 建议创建 2G swap 防止镜像构建/高峰期 OOM；开启 Docker 日志轮转（`json-file max-size=50m max-file=3`） |

## 部署与安全

- 需要从本机访问云服务器时，仅放行：`22`（SSH，限制来源 IP）、`18080`（后端 API；压测机/本地公网 IP 访问）。
- **不要**把 `3307`、`6381`、`5672`、`15672`、`9090`、`3000` 暴露公网；Prometheus 抓取推荐使用 SSH 隧道：
  ```powershell
  ssh -N -L 18081:127.0.0.1:18080 user@<云服务器公网IP>
  ```
  本地 `deploy/monitoring/prometheus.yml` 的 target 改为 `host.docker.internal:18081`。
- 上线前用环境变量覆盖：`JWT_SECRET`、`ADMIN_PASSWORD`、`DB_PASSWORD`、`REDIS_PASSWORD`、`RABBITMQ_PASSWORD`。
- Flyway 启动时自动执行迁移；首次启动会创建管理员账号（默认 `admin/admin123`，上线前用 `ADMIN_PASSWORD` 覆盖）。

## 4C8G 压测与目标

- 本地 k6 指向云服务器。例如：
  ```powershell
  docker run --rm -v "${PWD}\bench\k6:/scripts" grafana/k6 run `
    -e BASE_URL=http://<云服务器公网IP>:18080 `
    -e RATE=10000 -e DURATION=20s -e PRE_ALLOCATED_VUS=300 -e MAX_VUS=1500 `
    /scripts/product-read.js
  ```
- 压测前按 `bench/README.md` 临时放宽限流（`RATE_LIMIT_AUTH_PER_MINUTE` / `RATE_LIMIT_ORDER_PER_MINUTE`），压测后恢复默认。
- **预期**：4C8G 明显优于本机共享 Docker 的基线，是最接近 10k QPS / 2k TPS 验收的合理配置；但能否达标仍取决于云服务器 CPU 型号/网络、MySQL 磁盘 IOPS、限流与消费者并发，需要以实际 k6 + Prometheus 数据为准，结果记录到 `bench/README.md`。
- 若 10k QPS 仍不足：可继续增大 k6 VU、检查 CPU/网络瓶颈，必要时增加 Caffeine 本地缓存命中、调整 Tomcat 线程/连接数或升级到 8C16G；若 2k TPS 不足：检查 RabbitMQ 发布确认耗时、消费者并发与 MySQL 写入瓶颈（批量落库、分库/升级配置）。

## 本地监控

在本地运行 `deploy/monitoring` 的 Prometheus + Grafana，抓取云端 `/actuator/prometheus`（通过 SSH 隧道最安全）。详见 `deploy/monitoring/README.md`。

## 本次云端实际部署记录（2026-12-24）

已在阿里云 4C8G（`ecs.e-c1m2.xlarge`、Alibaba Cloud Linux 3、40G 磁盘，另有宝塔面板占用 8888）完成真实部署，具体形态如下，供后续重装/迁移参考：

| 组件 | 部署方式 |
|---|---|
| 后端 | `/opt/flashmall/flashmall-app.jar` + systemd 服务 `flashmall.service`（Java 21 Dragonwell、`-Xms1g -Xmx2g`、`SERVER_FORWARD_HEADERS_STRATEGY=framework`） |
| 敏感配置 | `/opt/flashmall/flashmall.env`（`chmod 600`，含数据库/Redis/RabbitMQ 密码、JWT_SECRET、管理员密码；**不要提交到仓库，上线前请修改默认管理员密码**） |
| MySQL | 原生 `mysql-server 8.0.46`，`/etc/my.cnf.d/flashmall.cnf` 设置 utf8mb4、`innodb_buffer_pool_size=1536M`、`bind-address=127.0.0.1`、端口 3306；启动时 Flyway 自动建表 |
| Redis | 原生 `redis 6.2.24`，`/etc/redis.conf` 设置 `bind 127.0.0.1`、`appendonly yes`、`maxmemory 512mb`、`maxmemory-policy noeviction`，端口 6379 |
| RabbitMQ | 由于国内镜像拉取容器镜像不稳定，将本地 `rabbitmq:3.13-management-alpine` 通过 `docker save` 导出后上传到云端 `podman load`，以 Podman 容器运行（1G 内存限制、重启策略 `--restart=always`，Podman 4.9，`podman-restart.service` 负责开机启动），监听 `127.0.0.1:5672/15672` |
| 反向代理 + 前端 | nginx 1.24 监听 80 端口：`/var/www/flashmall` 提供 `frontend/dist` 静态站点（SPA history fallback 到 index.html，`/assets` 长缓存），`/api/` 与 `/actuator/` 反向代理到 `127.0.0.1:18080`，开启 gzip、`upstream keepalive 256`、`listen ... backlog=8192 reuseport`；同时调整 `net.core.somaxconn=8192`、`tcp_max_syn_backlog=8192`。`/api/ai/` 单独配置 SSE 反向代理：`proxy_read_timeout 180s`、`proxy_send_timeout 180s`、`proxy_buffering off`、`proxy_cache off`、`gzip off`（否则普通 `/api/` 的 15 秒读超时会中断 DeepSeek 流式回答） |
| 防火墙/安全组 | firewalld 放行 18080；安全组未放行 18080，因此公网通过 80 端口经 nginx 访问，内侧中间件仅监听 127.0.0.1 |
| 演示数据 | 初始化 5 个分类（数码、家居生活、服饰鞋包、食品饮料、图书文创）和 12 个在售演示商品，通过管理员 API 创建，缓存/库存键已同步 |
| 指标直方图 | 后端开启 `http.server.requests` 的 `percentiles-histogram` 与 SLO 桶，Prometheus 中可查 `http_server_requests_seconds_bucket` 用于 Grafana P95/P99 面板 |
| 用户中心（M7） | 2026-12-25 升级后端 jar 与前端 dist，重启后 Flyway 自动执行 V3 迁移创建 `user_addresses`、`product_favorites`；云端接口 E2E 验证资料/密码/地址/收藏与 SPA 路由通过 |
| 展示体验（M8） | 2026-12-25 再次升级后端 jar 与前端 dist，Flyway 自动执行 V4 迁移为 `products` 增加 `sales_count` 及列表筛选组合索引；云端只读 API 验证排序、价格区间、仅看有货与非法参数校验通过，新首页资源已上线 |
| 评价回复与看板（M9） | 2026-12-25 升级后端 jar 与前端 dist，Flyway 自动执行 V5 为 `reviews` 增加 `reply_content`、`replied_at`、`replied_by`（外键关联用户）；云端只读验证 `/api/admin/dashboard/overview` 鉴权与聚合返回、评价回复接口 404 校验、后台新资源上线 |
| 多卖家与聊天（M10） | 2026-12-25 升级后端 jar 与前端 dist；Flyway V6 创建 `shops`、`chat_conversations`、`chat_messages` 并为 `products` 增加 `shop_id`；`/opt/flashmall/flashmall.env` 增加 `SELLER_*` 变量预置默认卖家 `seller`；12 个演示商品归属「闪电优选店」；nginx 新增 `/ws` WebSocket 反代；云端验证卖家/管理员权限、卖家商品 12 件、管理员卖家列表、公开商品店铺名及 STOMP 实际连接订阅成功 |
| 通知与内容（M11） | 2026-12-25 升级后端 jar 与前端 dist；Flyway V7 创建 `notifications`、`site_contents` 并预置 3 个 Banner/1 条公告/1 个欢迎弹窗；云端无需新增 nginx 规则；验证公开运营内容、管理员内容管理接口、通知接口鉴权与 SPA 新资源上线 |
| 统一账号与场景导购（M12/M13） | 2026-12-25 升级后端 jar 与前端 dist；Flyway V8 执行 `seller_applications`；完成统一登录、卖家申请审核、首页发现页、分类/搜索/销量榜页面与 6 店铺 22 商品演示数据同步 |
| 优惠券与年终好物节（M14） | 2026-12-25 升级后端 jar 与前端 dist；Flyway V9/V10 创建优惠券与用户券表、订单优惠字段，更新年终公告链接并预置 3 张活动券；验证活动券接口不泄露发行量/已领数量、管理员优惠券分页与活动页资源上线 |
| 限时秒杀与体验优化（M15+） | 2026-12-25 升级后端 jar 与前端 dist；Flyway V11 创建秒杀活动/用户配额/秒杀订单表并预置 2 场秒杀；上线订阅式头像菜单徽标（聊天/通知/购物车/未处理订单）、简洁登录注册、管理员权限边界、商品详情活动信息、结算地址自动保存、三栏顶部导航与窄屏修复；云端核对健康检查 UP 与最新入口资源 |
| Swap | 创建 2G `/swapfile` 并写入 `/etc/fstab` |
| AI 客服 / 知识库 / 用户画像（M24–V27） | 2026-12-29 合并 `feature/ai-customer-service` 到 `main`（`8234d6c`）并部署：Flyway 自动执行 V24–V27（当前 v27）；`/opt/flashmall/flashmall.env` 增加 DeepSeek 与百炼 Embedding 配置（Key 仅云端 env）；nginx 增加 `/api/ai/` SSE location（180s 读/写超时、关闭 buffering/cache/gzip）；旧 jar 备份 `flashmall-app.jar.bak-20261229171259`、env 备份 `flashmall.env.bak-20261229171259`、数据库备份 `flashmall-db-bak-20261229171259.sql.gz`；云端验证 10 篇知识文档均由 `bailian/text-embedding-v4` 重建、53 商品不变、真实 DeepSeek 调用 `search_knowledge_base` 返回售后规则与 `/orders?section=returns` 链接、用户画像 CRUD 正常 |
| AI P0/P1/P2 优化（V28） | 2026-12-29 合并 `ai-service` 到 `main`（`2b54b01`）并部署：Flyway 自动执行 V28（当前 v28，新增 `ai_knowledge_retrieval_logs`）；入口 `index-Bb6_p_ym.js`；备份 `flashmall-app.jar.bak-20261229182553`、`flashmall.env.bak-20261229182553`、`flashmall-db-bak-20261229182553.sql.gz`；健康 `UP`、10 篇知识文档仍为百炼 v4 向量、53 商品/27 子单不变；公网验证商品 53、静态资源/SPA `/admin/ai-knowledge`、`/seller/ai-rule` 200、游客 AI config 401、买家 config enabled/profile 200；云端未主动执行真实 Token 冒烟 |
| 监控/压测 | 本地电脑运行 Prometheus/Grafana；k6 同时在本地经 SSH 隧道及临时上传到云端本机两种方式复测，测试后已清理临时 k6 与压测数据 |

**公网访问注意事项**：
- 当前 80 端口通过 nginx 同时提供前端页面（`/`）和 API（`/api/`、`/actuator/`）；若需要直接压测或绕过 nginx 调试后端，建议在安全组中仅对可信 IP 放行 18080，或通过 SSH 隧道 `ssh -N -L 18081:127.0.0.1:18080 root@<云服务器>` 访问。
- 浏览器如默认强制 HTTPS，请使用 `http://` 访问，或后续绑定域名并通过宝塔/nginx 配置 HTTPS 证书。
- 本地 k6 直连公网 80 端口时出现明显限速/建连超时，复测数据分别来自「本地 k6 经 SSH 隧道」与「云端本机 k6」，详见 `bench/README.md`。
- 生产使用前请将 `ADMIN_PASSWORD` 改为强密码并重新生成 `JWT_SECRET`，不要长期保留默认管理员密码。
