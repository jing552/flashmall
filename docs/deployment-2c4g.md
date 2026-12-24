# 2 核 4G 云服务器部署建议

## 结论

- **2C4G 跑“后端 + MySQL + Redis + RabbitMQ”的单机演示环境：够用但偏紧**，适合功能演示、作品集访问和小流量使用（正确性、异步下单、缓存、限流、监控都可正常工作）。
- **不能承诺在 2C4G 上达成 10k QPS / 2k TPS 验收目标**：2 个 vCPU 同时承载 JVM、MySQL、Redis、RabbitMQ，峰值读取请求目标基本无法达到；异步下单的受理峰值受 Redis/RabbitMQ/CPU 限制，消费者落库速度受 CPU 与 MySQL 单机能力限制。若要验证 10k/2k，建议至少 **4C8G 后端机 + 本地压测机**。
- **不要把 MySQL/Redis/RabbitMQ 放在本地、让云服务器跨公网访问**：每次请求/事务都会跨公网 RTT，延迟抖动大、容易超时，且把本地机器变成公网依赖并暴露中间件端口，安全性与稳定性都不可接受。
- **推荐把“压测（k6）+ 监控（Prometheus/Grafana）”放在本地电脑**，与云服务器分离，避免压测进程争抢目标机 CPU，同时节省 2C4G 资源。

## 推荐部署结构（2C4G）

```text
云服务器 2C4G：
  Spring Boot 后端（JVM 约 1.0–1.2G）
  MySQL 8（约 600–800M）
  Redis 7（约 150–250M）
  RabbitMQ 3.13（约 350–500M）
  系统 + 2G Swap（兜底防 OOM）

本地电脑：
  k6 压测（Docker）
  Prometheus + Grafana（deploy/monitoring，抓取云端 /actuator/prometheus）
```

基础设施可复用 `deploy/docker-compose.yml`，但 2C4G 上需要做以下内存限制与 JVM 调优。

## JVM 与线程

```bash
java -Xms512m -Xmx1024m -XX:+UseG1GC -XX:MaxGCPauseMillis=200 \
  -jar flashmall-app-0.1.0-SNAPSHOT.jar
```

- 堆固定约 1G，元空间/线程栈另需约 200–300M；可通过 `JAVA_OPTS` 传入。
- Tomcat 默认 `max-threads=200` 对本机足够，可通过 `TOMCAT_MAX_THREADS` 调整。
- 消费者并发在 2C4G 上建议先用 `ORDER_CREATE_CONCURRENCY=4`~`6`（默认 8 为更高配置机器准备），批大小可保持 `ORDER_CREATE_BATCH_SIZE=20`；如果 MySQL CPU 太高则降低并发。
- Hikari 连接池默认 20，可通过 `DB_POOL_MAX=12` 降低对 2C4G MySQL 的压力。

## 中间件内存限制（建议）

在 `deploy/docker-compose.yml` 基础上为容器加上 `deploy.resources.limits.memory` 并在服务命令中限制：

| 服务 | 建议内存上限 | 关键配置 |
|---|---|---|
| MySQL 8 | 800M | `--innodb-buffer-pool-size=512M --performance-schema=OFF --max-connections=80` |
| Redis 7 | 256M | `maxmemory 192mb`，`maxmemory-policy allkeys-lru`（注意：库存/幂等/限流键不要被淘汰！若严格使用 allkeys-lru 可能淘汰 `flashmall:stock:*`，更推荐 `noeviction` + 监控内存；256M 足够演示） |
| RabbitMQ 3.13 | 600M | `RABBITMQ_VM_MEMORY_HIGH_WATERMARK=0.4` 或绝对 300MB，设置 `RABBITMQ_DISK_FREE_LIMIT=1GB` |
| Spring Boot | 1.5G（含堆外） | `-Xmx1024m` |

> Redis 提醒：本项目库存计数、幂等、限流状态不能随意被 LRU 淘汰；云服务器内存紧张时优先调小 MySQL/RabbitMQ 内存或增加 swap，不要把 Redis 配成会淘汰 `flashmall:*` 的策略。

系统层面建议创建 2G swap 文件，防止构建/高峰期 OOM：
```bash
sudo fallocate -l 2G /swapfile && sudo chmod 600 /swapfile && sudo mkswap /swapfile && sudo swapon /swapfile
```

## 安全组 / 暴露端口

- 只对公网放行：`22`（SSH，限制来源 IP）、`18080`（后端 API，供压测机/访问）。
- 可选对本地公网 IP 放行管理端口；**不要**把 `3307`、`6381`、`5672`、`15672`、`9090`、`3000` 直接暴露公网。
- Prometheus 抓取建议走 SSH 隧道，或安全组仅允许本地公网 IP 访问 18080。
- 生产部署必须覆盖 `JWT_SECRET`、`ADMIN_PASSWORD`、数据库/Redis/RabbitMQ 密码。

## 环境变量示例（2C4G）

```bash
export JAVA_OPTS="-Xms512m -Xmx1024m -XX:+UseG1GC"
export DB_POOL_MAX=12
export ORDER_CREATE_CONCURRENCY=4
export RATE_LIMIT_ENABLED=true
export RATE_LIMIT_AUTH_PER_MINUTE=60
export RATE_LIMIT_ORDER_PER_MINUTE=60
```

压测时临时放宽限流（并可通过 `ORDER_CREATE_CONCURRENCY` 调高消费者并发）：

```bash
export RATE_LIMIT_AUTH_PER_MINUTE=100000
export RATE_LIMIT_ORDER_PER_MINUTE=1000000
```

## 预期与复测

- 2C4G 上建议以“功能可用、正确性、无超卖、缓存命中率 ≥ 95%、监控链路正常”为目标；压测结果如实写入 `bench/README.md`，并注明硬件规格。
- 若需要验证 10k QPS / 2k TPS，升级后端机到 4C8G 或更大，压测机仍放在本地/独立机器，并考虑：增加消费者并发/多实例、进一步调优 MySQL 写入、开启本地缓存后复测。
- 监控栈部署见 `deploy/monitoring/README.md`。
