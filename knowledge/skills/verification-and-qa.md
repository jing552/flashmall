# 技能：验证与质量保障

## 1. 后端

```powershell
cd D:\ProjectFile\flashmall\backend
$env:JAVA_HOME='C:\Program Files\BellSoft\LibericaJDK-22\'

# 编译/测试编译
& 'D:\develop\maven\apache-maven-3.9.16\bin\mvn.cmd' -B -ntp -DskipTests test-compile

# 定向测试（同一命令中用引号保护 -D 参数）
& 'D:\develop\maven\apache-maven-3.9.16\bin\mvn.cmd' -B -ntp '-Dtest=CoreApiIntegrationTest' '-Dsurefire.failIfNoSpecifiedTests=false' test

# 全量（大改动/公共逻辑/发布前）
& 'D:\develop\maven\apache-maven-3.9.16\bin\mvn.cmd' -B -ntp test
```

- 测试依赖 Docker Desktop（Testcontainers MySQL 8 / Redis 7 / RabbitMQ）；Docker 未启动时先启动 Docker Desktop 并等容器可用。
- 测试日志建议重定向到新文件（不要复用可能被旧进程锁定的日志文件），完成后用 `Select-String` 查看 `Tests run:`/`BUILD SUCCESS`。
- 当前基线：60 个测试，Surefire `forkCount=4` 并行约 4 分钟（串行约 7–8 分钟；`-Dtest.forkCount=1` 可切回单进程排查）。若 Docker Desktop 在 4 fork 并发启动时瞬时不可达（ContainerFetch 报找不到 Docker 环境），先确认 `docker ps` 正常后重跑全量。新增功能改动公共 helper（如注册、登录、商品创建）时建议跑全量；**不要在测试运行时并发跑另一个 Maven 构建/测试**（共享 `target/` 会造成瞬时缺类错误）。
- CI：`.github/workflows/ci.yml` 在 push `main`/PR/手动触发运行 `Backend tests`（同 `mvn -B -ntp test`，Ubuntu runner 自带 Docker 供 Testcontainers）与 `Frontend build`（`pnpm install --frozen-lockfile && pnpm build`）；提交前保持这两项可过。

## 2. 前端

```powershell
cd D:\ProjectFile\flashmall\frontend
pnpm build      # vue-tsc -b && vite build
pnpm test:e2e   # Playwright + 本机 Edge，15 个冒烟用例；需本地后端 18080（--spring.profiles.active=e2e）与 Vite 5173 运行中
```

- 构建有大 chunk 提示属正常（当前入口约 1.1MB）；只要 `built in ...` 且无 TS 错误即成功（PowerShell 可能把 stderr 提示显示成红色 `NativeCommandError`，以退出码/输出产物判断）。
- 本地开发：`pnpm dev --host 127.0.0.1`（5173，代理 `/api`、`/ws` 到 18080）。E2E 使用后端 `e2e` Profile（`application-e2e.yml`：认证/下单限流 1000 次/分钟、关闭售后超时与孤儿对账）解耦限流。
- Playwright 配置：`playwright.config.ts` 使用 `channel: 'msedge'`（不下载浏览器）、`workers: 1`；`e2e/support.ts` 通过本地 API 自建独立优惠券/买家（`admin/admin123`，可用 `E2E_ADMIN_PASSWORD`、`E2E_API_URL`、`E2E_BASE_URL` 覆盖），`getAdminLogin` 在系统临时目录按 API 地址缓存管理员会话 15 分钟以避免跨测试文件重复登录触发认证限流；测试产物 `test-results/` 已忽略。需要切换多个角色时先 `page.goto('/login')` 同源初始化再用 `evaluate` 改写 `localStorage`，不要用会长期生效的 `addInitScript` 写死会话（会覆盖后续角色切换）。

## 3. 真实接口冒烟

- 本地：`http://localhost:18080/api/...`；前端经 Vite `http://localhost:5173/api/...`。
- 云端：`http://47.115.218.199/api/...`，前端静态站点同域。
- 用 `Invoke-RestMethod` / Node `fetch`（UTF-8 更可靠）；PowerShell 控制台中文可能乱码，可把结果写 UTF-8 文件用读文件查看，或直接用 `execute` 工具 fetch 打印 JSON。
- 重点覆盖：正常路径、校验错误码/文案、越权/未登录、旧调用兼容、数据边界（公开接口不含内部字段）。

## 4. 浏览器 UI / 窄屏/CDP

- 涉及页面/交互时必须打开真实页面验证（本地 Vite），不要只凭编译通过。
- 本机可用 Edge headless + CDP（`C:\Program Files (x86)\Microsoft\Edge\Application\msedge.exe --headless=new --remote-debugging-port=...`）脚本：
  - 页面路由遍历检查：控制台异常/console error/≥400 请求/页面级横向滚动；
  - 流程测试：设置 `localStorage` 登录态（键 `flashmall_access_token`、`flashmall_refresh_token`、`flashmall_user`）→ 操作按钮/输入（原生 setter + `input/change/blur` 事件）→ 查询 DOM/等待跳转；
  - 窄屏 390px 检查 `document.documentElement.scrollWidth <= clientWidth + 1`，允许轮播轨道/后台横向滚动容器等局部滚动。
- 注意：某些本机安全策略可能拦截 headless Edge 访问公网 IP（`net::ERR_BLOCKED_BY_CLIENT`），此时本地页面验证 + 云端 API/静态资源核对即可，并如实说明。

## 5. 验收清单

- [ ] 需求验收标准逐条满足
- [ ] 后端定向/全量测试结果真实通过
- [ ] 前端 `pnpm build` 通过
- [ ] 涉及页面/接口契约时 `pnpm test:e2e` 通过（或说明未运行原因）
- [ ] 接口正常/异常/权限/兼容冒烟
- [ ] 涉及 UI：真实页面流程 + 控制台无异常 + 390px 无页面级溢出
- [ ] 涉迁移：Flyway 在本地/云端执行成功，旧数据可用
- [ ] 文档与知识库同步、提交推送、云端部署（运行时改动）
