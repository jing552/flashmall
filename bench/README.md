# FlashMall 压测脚本（k6）

`bench/k6/` 下是 M5 的 k6 脚本：

| 脚本 | 场景 | 目标 |
|---|---|---|
| `product-read.js` | 商品详情（70%）+ 商品列表（30%）随机读 | 10,000 QPS，P99 < 200ms，错误率 < 0.1%，缓存命中率 ≥ 95% |
| `order-submit.js` | `POST /api/orders`（带 `Idempotency-Key` 的异步下单） | 2,000 TPS，P99 < 500ms，错误率 < 0.1%，不超卖 |

脚本内置 `setup()` 会自动通过管理员接口创建独立的压测分类与商品，并在读压测前预热缓存；`teardown()` 会读取 `/actuator/prometheus`，输出 Redis 缓存命中率与异步下单/落库计数器。

## 运行方式（Docker）

宿主机已安装 `grafana/k6` 镜像（k6 v2.4.0），用 Docker 运行即可，无需本机安装 k6。容器内通过 `host.docker.internal` 访问宿主机后端（默认 `http://host.docker.internal:18080`，可用 `-e BASE_URL=...` 覆盖）。

### 启动压测用后端

压测时请临时放宽限流（`order-submit.js` 默认 20 个用户循环下单，单用户 60 次/分钟会触发 429；读接口本身不限流）。例如：

```powershell
$env:RATE_LIMIT_AUTH_PER_MINUTE = '100000'
$env:RATE_LIMIT_ORDER_PER_MINUTE = '1000000'
& "$env:JAVA_HOME\bin\java.exe" -jar backend\flashmall-app\target\flashmall-app-0.1.0-SNAPSHOT.jar
```

生产/作品集环境按 `application.yml` 默认值（认证 60 次/分钟/IP、下单 60 次/分钟/用户）即可。

### 商品读压测

```powershell
docker run --rm -v "${PWD}\bench\k6:/scripts" grafana/k6 run `
  -e RATE=10000 -e DURATION=20s -e PRE_ALLOCATED_VUS=300 -e MAX_VUS=1500 `
  /scripts/product-read.js
```

### 下单写压测

```powershell
docker run --rm -v "${PWD}\bench\k6:/scripts" grafana/k6 run `
  -e RATE=2000 -e DURATION=15s -e PRE_ALLOCATED_VUS=100 -e MAX_VUS=600 -e USER_POOL=20 `
  /scripts/order-submit.js
```

> 说明：`order-submit.js` 压测只统计 `POST /api/orders` 的受理耗时/吞吐；订单由 MQ 消费者异步落库，可通过 `teardown()` 输出的 `ORDER_METRICS` 与 MySQL `orders` 行数确认最终落库数量。订单写入会真实写入开发库，并在 30 分钟后由延迟队列触发超时取消回补库存。

## 本地基线结果

> 环境：本机 Windows + Docker Desktop（MySQL/Redis/RabbitMQ 容器），后端 jar 运行在宿主机，k6 容器与后端/中间件共用同一台机器的 CPU。k6 v2.4.0（`grafana/k6:latest`）。基线用于记录当前实现状态与定位瓶颈；**云服务器 + 独立压测机复测留待 M6**。

### 商品读接口（`product-read.js`）

| 目标 | 实际请求数 / 速率 | P50 / P95 / P99 | 错误率 | 缓存命中率 | 结果 |
|---|---|---|---|---|---|
| 2,000 QPS，15s | 29,863 次（约 1,990 QPS） | 5.7ms / 36.6ms / 99.7ms | 0.023% | 99.96% | ✅ P99<200ms、错误率<0.1% 达标（丢弃 153 次迭代） |
| 10,000 QPS，20s | 49,704 次（约 2,485 QPS） | 530ms / 840ms / 1,343ms | 0% | 99.97% | ❌ 本机 VU/CPU 饱和，丢弃 150,317 次迭代，未达 10k QPS 与 P99<200ms |

- 2,000 QPS 档 k6 阈值全部通过（exit 0）；10,000 QPS 档 `maxVUs=1500` 下延迟被排队拉高，实际承接约 2.5k QPS。
- 缓存命中率由 `teardown()` 读取 `/actuator/prometheus` 的 `flashmall_cache_requests_total{result="hit|miss"}` 计算，缓存预热后稳定在 99.9% 以上。
- 瓶颈判断：k6 压测进程、后端 JVM、MySQL/Redis/RabbitMQ 容器与 Docker Desktop 共用本机 CPU；需要独立压测机与云端后端复测确认 10k QPS。

### 下单写接口（`order-submit.js`）

| 目标 | 受理结果（`POST /api/orders`） | P50 / P95 / P99 | 错误率 | 队列/落库 | 结果 |
|---|---|---|---|---|---|
| 150 TPS，10s（稳定档） | 1,500 单全部受理（100%） | 8.5ms / 16.1ms / 62.7ms | 0% | 消费者可跟上，队列最终为 0；累计受理 4,850 = 落库 4,850 | ✅ P99<500ms 达标（exit 0） |
| 500 TPS，10s | 约 3,350 单（约 335 TPS） | 586ms / 1.6s / 2.0s | 0% | 队列积压由消费者异步消化，最终全部落库 | ❌ 延迟超阈值（VU/本机资源饱和） |
| 2,000 TPS，10s | 约 6,350 单（约 635 TPS） | 1.67s / 2.03s / 2.14s | 0% | 受理 6,350 单进入 `flashmall.order.create.queue`，消费者约 150 单/秒异步落库，最终全部创建，无重复/无超卖 | ❌ 延迟超阈值，未达 2,000 TPS |

- 150 TPS 档验证了正常负载下异步下单 API 延迟很低（P99 62.7ms）；高目标档的瓶颈在于本机 CPU 竞争与单机消费者逐条落库速度（实测约 150 单/秒，默认 4 并发，可通过 `ORDER_CREATE_CONCURRENCY` 调整并在云端水平扩展消费者）。
- 压测期间 `flashmall_orders_submitted_total{result="accepted"}` 与 `flashmall_orders_total{result="success"}` 最终一致（4,850 = 4,850），队列最终为 0，说明异步链路无丢单；`order-submit.js` 的 `teardown()` 会输出 `ORDER_METRICS`。
- 压测会向开发库写入压测分类/商品/用户/订单数据（每次运行自动创建新的压测数据）；本次验证后已清理压测数据、对应 Redis 库存/缓存/幂等键及延迟队列消息。

## 4C8G 云服务器复测结果（M6）

**环境**：阿里云 ECS `ecs.e-c1m2.xlarge`（4 vCPU / 7.3GiB / 40G，地域 `cn-heyuan`，Alibaba Cloud Linux 3）。
**部署**：后端 systemd 运行（`-Xms1g -Xmx2g`）；MySQL 8.0.46 原生（`innodb_buffer_pool_size=1.5G`）；Redis 6.2.24 原生（`maxmemory 512mb`、`noeviction`）；RabbitMQ 3.13 容器（Podman，1G 内存限制）；nginx 1.24 监听公网 80 端口反向代理到后端 `127.0.0.1:18080`。后端部署前已按推荐做法启用 Caffeine L1 缓存、publisher confirm、批量消费（batch 20 / 8 并发）、滑动窗口限流。

> 说明：安全组未放行 18080，公网只能经 80 端口访问 nginx；本地 k6 直连公网 80 端口时观测到严重限速/建连超时（200 QPS 档 P50 340ms，2000 QPS 档 79% 请求连接失败，nginx 侧只收到少量请求），判断为公网链路/端口限速而非应用问题。因此采用两条复测路径：
> - **路径 A（本地 k6 → SSH 隧道 → 云端 nginx/后端）**：包含真实公网 RTT（本机到云端约 50ms），用于验证公网延迟目标。
> - **路径 B（云端本机 k6 → `127.0.0.1:18080`）**：避免公网限速，但 k6 与后端/中间件共享 4 vCPU，用于观察单机处理上限。

### 商品读（`product-read.js`）

| 路径 | 目标 | 实际请求 / 速率 | P50 / P95 / P99 | 错误率 | 缓存命中率 | 结果 |
|---|---|---|---|---|---|---|
| A：本地 k6 → 隧道 → 云 | 1,000 QPS，15s | 14,944 次（约 996 QPS） | 52.0ms / 88.7ms / 167.1ms | 0% | 99.68% | ✅ 达标（exit 0） |
| A：本地 k6 → 隧道 → 云 | 2,000 QPS，15s | 29,936 次（约 1,995 QPS） | 52.6ms / 71.8ms / 103.3ms | 0% | 99.82% | ✅ P99<200ms、错误率<0.1% 达标（exit 0） |
| B：云端本机 k6 | 10,000 QPS，15s | 78,175 次（约 5,212 QPS），丢弃 71,777 次迭代 | 421ms / 620ms / 674ms | 0% | 99.89% | ❌ 未达 10k QPS 与 P99<200ms |

- 路径 A 证明在真实公网 RTT 下，**2,000 QPS 读取达标**（缓存命中 99.8%+，P99 103ms）；路径 B 在 4C8G 单机（k6 与后端抢 CPU、`maxVUs=4000`）下峰值约 5.2k QPS，延迟被排队拉高，未达到 10k QPS 目标。

### 下单写（`order-submit.js`）

| 路径 | 目标 | 受理结果 | P50 / P95 / P99 | 错误率 | 队列/落库 | 结果 |
|---|---|---|---|---|---|---|
| B：云端本机 k6 | 150 TPS，10s（稳定档） | 1,500 单全部受理 | 9.6ms / 35.1ms / 87.2ms | 0% | 队列最终为 0；累计受理 9,430 = 落库 9,430 | ✅ P99<500ms 达标（exit 0） |
| B：云端本机 k6 | 2,000 TPS，10s | 7,929 单受理（约 793 TPS） | 1.81s / 2.26s / 2.32s | 0% | 队列积压 5,510+，消费者异步消化；最终受理 9,430 = 落库 9,430，无重复/无超卖 | ❌ 未达 2,000 TPS 与 P99<500ms |

- 稳定 150 TPS 档达标；2,000 TPS 高目标档在本机 4C 上被 CPU（k6 与后端同机）与消费者逐单事务 MySQL 写入（约 120–150 单/秒）限制，实测峰值受理约 793 TPS。
- 压测期间及结束后校验：`flashmall_orders_submitted_total{result="accepted"}` = `flashmall_orders_total{result="success"}` = 9,430，异步链路无丢单；压测产生的 9,430 笔订单、29 个商品、30 个测试用户以及对应 Redis/队列数据已在云端与本机清理。

### 结论与后续建议

- 4C8G 云服务器可以稳定支撑 **约 2,000 QPS 商品读（P99 103ms）** 与 **150 TPS 异步下单写入（P99 87ms）**，满足作品集正常演示；但 **10,000 QPS 读 / 2,000 TPS 写目标在当前 4C8G 单机 + 同机压测条件未达成**。
- 后续复测/优化建议：
  1. 在安全组仅对本地公网 IP 放行 18080（或使用独立压测机），避免公网 80 限速与同机 CPU 竞争后再测一次真实峰值。
  2. 写路径若需 2,000 TPS：考虑应用与 MySQL/消费者分离部署或升级到 8C16G；演示环境可评估 MySQL `innodb_flush_log_at_trx_commit=2`，并进一步做消费者批量事务/批量插入、非阻塞 publisher confirm、合并下单路径的 Redis 操作。
  3. 读路径若需 10,000 QPS：使用独立压测机、调大 k6 `maxVUs`，并评估多实例后端 + 负载均衡（当前单机 Caffeine+Redis 在 4C 上约 5k QPS 上限）。
