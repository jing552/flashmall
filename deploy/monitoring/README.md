# FlashMall 本地监控栈（Prometheus + Grafana）

监控与压测放在**本地电脑**，不要占用云服务器的 2C4G 资源。该栈默认抓取本机后端 `http://host.docker.internal:18080/actuator/prometheus`，也可以改为抓取云服务器后端。

## 启动

```powershell
cd deploy/monitoring
# 国内网络访问 Docker Hub 受限时可指定镜像源（例如 DaoCloud 公共镜像）
$env:MONITORING_REGISTRY='docker.m.daocloud.io'
docker compose up -d
```

> 当前 `prometheus.yml` 默认抓取已部署的 4C8G 云服务器 `47.115.218.199:80`（nginx 80 代理 `/actuator/prometheus`）；本地开发时把 target 改为 `host.docker.internal:18080` 即可。`MONITORING_REGISTRY` 默认为 `docker.io`，可切换为 `docker.m.daocloud.io`、`docker.1ms.run` 等可访问的镜像源（Prometheus、Grafana 配置与仪表盘 JSON 已通过校验）。

- Prometheus：<http://localhost:9090>（targets 页面可查看 `flashmall-backend` 是否 UP）
- Grafana：<http://localhost:3000>，默认账号 `admin / admin123`（可用 `GRAFANA_ADMIN_USER` / `GRAFANA_ADMIN_PASSWORD` 覆盖）
- 预置仪表盘：**FlashMall 高并发总览**（QPS、P95/P99、5xx 错误率、缓存命中率、异步下单受理/落库、库存预扣、限流拒绝、JVM 堆、各 URI P95）

停止：`docker compose down`（加 `-v` 会清空监控数据卷）。

## 抓取云服务器后端

将 `prometheus.yml` 的 target 改为云服务器公网地址：若安全组放行了 18080，写 `['<云服务器公网IP>:18080']`（建议只允许本地公网 IP）；若云端通过 nginx 80 端口反向代理后端，可写 `['<云服务器公网IP>:80']`。

```yaml
      - targets: ['<云服务器公网IP>:80']
```

或者更安全地使用 SSH 隧道（无需在公网开放 18080）：

```powershell
ssh -N -L 18081:127.0.0.1:18080 user@<云服务器公网IP>
```

然后把 `prometheus.yml` 的 target 改为 `host.docker.internal:18081`，并重载配置：`curl -X POST http://localhost:9090/-/reload`。

云服务器只需在安全组中放行业务所需端口（至少 `18080` 给 k6 压测机；用 SSH 隧道时甚至不需要放行 18080）。**不要**将 MySQL 3306、Redis 6379、RabbitMQ 5672/15672 暴露到公网。

## 说明

- Prometheus/Grafana 使用本地 Docker 卷保存数据；首次启动会拉取镜像。
- 指标来源：`/actuator/prometheus`（Spring Boot Actuator + Micrometer）。
- 异步下单指标中 `flashmall_orders_total` 对应代码里的 `flashmall.orders.created`（Micrometer 的 Prometheus 命名会去掉 `created` 后缀以避开保留后缀）。
