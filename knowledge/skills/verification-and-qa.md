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
- 当前基线：37 个测试，约 4–5 分钟。新增功能改动公共 helper（如注册、登录、商品创建）时建议跑全量。

## 2. 前端

```powershell
cd D:\ProjectFile\flashmall\frontend
pnpm build   # vue-tsc -b && vite build
```

- 构建有大 chunk 提示属正常（当前入口约 1.1MB）；只要 `built in ...` 且无 TS 错误即成功（PowerShell 可能把 stderr 提示显示成红色 `NativeCommandError`，以退出码/输出产物判断）。
- 本地开发：`pnpm dev --host 127.0.0.1`（5173，代理 `/api`、`/ws` 到 18080）。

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
- [ ] 接口正常/异常/权限/兼容冒烟
- [ ] 涉及 UI：真实页面流程 + 控制台无异常 + 390px 无页面级溢出
- [ ] 涉迁移：Flyway 在本地/云端执行成功，旧数据可用
- [ ] 文档与知识库同步、提交推送、云端部署（运行时改动）
