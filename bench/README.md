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

### 后续云端复测（M6，当前云服务器 4C8G）

- 本地压测基线之后，已按推荐做法补齐优化：Caffeine 本地 L1 缓存、RabbitMQ publisher confirm、批量消费（batch size 20、默认 8 并发）、滑动窗口限流；本地 Probe/Grafana 监控栈见 `deploy/monitoring/`。
- 4C8G 云服务器部署建议见 `docs/deployment-4c8g.md`：后端、MySQL、Redis、RabbitMQ 都在云端同机，**压测机（本地 k6）与监控（本地 Prometheus/Grafana）分离**；云服务器复测时通过 `-e BASE_URL=http://<云服务器公网IP>:18080` 覆盖目标地址，并按上文临时放宽限流。
- 复测完成后把结果补充到本节表格，注明云服务器规格、CPU/内存/磁盘与 k6 参数；此前本机基线保留作为对照。
