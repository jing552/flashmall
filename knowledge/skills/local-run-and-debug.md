# 技能：本地运行与调试

## 端口与容器

| 服务 | 地址/端口 | 说明 |
|---|---|---|
| 后端 Spring Boot | `http://localhost:18080` | 健康检查 `/api/health` |
| 前端 Vite | `http://localhost:5173` | 代理 `/api`→18080、`/ws`→`ws://localhost:18080` |
| MySQL（Docker） | `localhost:3307` | 容器名 `flashmall-mysql`，库/账号 `flashmall/flashmall` |
| Redis（Docker） | `localhost:6381` | 容器名 `flashmall-redis` |
| RabbitMQ（Docker） | `5672` / 管理台 `15672` | 容器名 `flashmall-rabbitmq`，`flashmall/flashmall` |
| Prometheus/Grafana | `9090` / `3000` | `deploy/monitoring/docker-compose.yml`（可选） |
| 云端 | `http://47.115.218.199` | 阿里云 4C8G，nginx 80 |

## 启动基础设施（Docker Desktop）

```powershell
docker ps --format "{{.Names}} {{.Status}}"
# 若未启动：Docker Desktop 启动后等待 Docker 引擎可用
cd D:\ProjectFile\flashmall\deploy
docker compose up -d
```

本机 Docker Desktop 安装位置可能是用户目录（如 `C:\Users\19342\AppData\Local\Programs\DockerDesktop\Docker Desktop.exe`），不在 `Program Files`。

## 启动后端

```powershell
# 必须在 backend 目录或用 -f 指定 pom
cd D:\ProjectFile\flashmall\backend
$env:JAVA_HOME='C:\Program Files\BellSoft\LibericaJDK-22\'
& 'D:\develop\maven\apache-maven-3.9.16\bin\mvn.cmd' -B -ntp -DskipTests package

# 先停占用 18080 的旧进程，避免 jar 被锁 + 新进程端口冲突
Get-NetTCPConnection -State Listen -LocalPort 18080 -ErrorAction SilentlyContinue |
  Select-Object -ExpandProperty OwningProcess -Unique |
  ForEach-Object { if ($_ -gt 4) { Stop-Process -Id $_ -Force } }

# E2E 联调时加 --spring.profiles.active=e2e（限流提高并关闭超时/对账定时任务）
# 可选：$env:UPLOAD_DIR='C:\Users\19342\AppData\Local\Temp\opencode\flashmall-uploads'
Start-Process -FilePath 'C:\Program Files\BellSoft\LibericaJDK-22\bin\java.exe' `
  -ArgumentList '-jar','D:\ProjectFile\flashmall\backend\flashmall-app\target\flashmall-app-0.1.0-SNAPSHOT.jar' `
  -RedirectStandardOutput 'C:\Users\19342\AppData\Local\Temp\opencode\flashmall-backend.out.log' `
  -RedirectStandardError 'C:\Users\19342\AppData\Local\Temp\opencode\flashmall-backend.err.log' `
  -WindowStyle Hidden

# 轮询健康检查直到 {"code":0,...,"status":"UP"}
Invoke-RestMethod 'http://127.0.0.1:18080/api/health'
```

- 首次/迁移后启动会执行 Flyway（当前最新 v23），日志在 backend out log 或标准输出；启动耗时约数秒。转盘/签到/积分规则配置项见 `docs/configuration.md`（`POINTS_PER_YUAN`、`POINTS_CHECKIN_REWARDS`、`POINTS_GAME_REWARDS`、`POINTS_GAME_DAILY_LIMIT`）。
- 孤儿预留对账：启动 60 秒后首跑、每 5 分钟执行（`RECONCILE_ENABLED` / `RECONCILE_STALE_AFTER` / `RECONCILE_BATCH_SIZE` / `RECONCILE_FIXED_DELAY_MS` / `RECONCILE_INITIAL_DELAY_MS`）；`CouponIntegrationTest` 用 `flashmall.reconcile.enabled=false` 关闭定时触发并手动调用 `reconcileStaleReservations()` 验证。若测试日志出现对账在容器关闭时的一次 WARN（数据库已关闭），不影响测试结果。
- 售后超时任务（`RETURN_TIMEOUT_*`）、下单 Outbox 重试（`ORDER_OUTBOX_*`）与发货自动确认收货（`ORDER_AUTO_CONFIRM_*`，默认 7 天）：启动 60 秒后首跑，E2E Profile 已关闭超时、自动确认与对账任务；本地售后凭证存 `${UPLOAD_DIR}/evidence`（默认 `./uploads`）。
- 本地默认管理员 `admin/admin123`、卖家 `seller/seller123`、示例买家 `chatbuyer_2ft517/pass1234`（详见 `README.md`）。

## 启动前端

```powershell
cd D:\ProjectFile\flashmall\frontend
# 后台运行并写日志（避免长时间占用终端）
Start-Process -FilePath 'cmd.exe' -ArgumentList '/c','cd /d D:\ProjectFile\flashmall\frontend && pnpm dev --host 127.0.0.1 > C:\Users\19342\AppData\Local\Temp\opencode\flashmall-vite.out.log 2>&1' -WindowStyle Hidden
# 检查 http://127.0.0.1:5173/ 可访问
```

## 常见问题

- `mvn package` 报 `Unable to rename ... .jar to .jar.original`：本地旧 Java 进程占用 jar，先停 18080 再打包。
- 18080 没起来：看 backend std/err 日志；端口冲突/数据库/Redis/RabbitMQ 未启动/迁移失败是常见原因。
- 修改代码后后端必须重启；Vite 页面改动通常热更新，但大改/构建失败时重启 Vite。
- Docker 未启动导致 Testcontainers 报 `Could not find a valid Docker environment`：先启动 Docker Desktop，等 `docker ps` 可用再跑测试。
- 本机 PATH 默认 Java 可能不是 22：显式设置 `JAVA_HOME`（Maven 读取 `JAVA_HOME`）；直接 `java -jar` 时用完整 JDK 22 路径。
