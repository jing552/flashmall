# 交付与运维规则

## 测试与验证

- 后端：`mvn -B -ntp test`（集成测试优先使用 Testcontainers 启动 MySQL/Redis/RabbitMQ；**需要 Docker Desktop 运行**）。Surefire 默认 `forkCount=4, reuseForks=true` 并行测试类（`-Dtest.forkCount=1` 可单进程调试，约 4 分钟全量）；**不要与其他 Maven 构建/测试并发运行**（同 target 编译会导致瞬时缺类 500）。当前基线：**60 个测试全绿**（见 `docs/progress.md` 最新验证；含 V21 售后仅退款/凭证/超时/并发、V22 Outbox 重试/死信补偿、V23 正向物流/自动确认收货/找回密码）。
- 前端：`pnpm build`（`vue-tsc -b && vite build`）必须通过；涉及 UI 交互时用本地后端 + Vite 做浏览器/接口联调，并检查 390px 窄屏无页面级横向溢出。
- 前端 E2E 冒烟：`cd frontend; pnpm test:e2e`（Playwright + 本机 Edge `channel: 'msedge'`，无需下载浏览器；要求本地后端 18080 以 **`--spring.profiles.active=e2e`** 启动与 Vite 5173 运行中，E2E Profile 将认证/下单限流提至 1000 次/分钟并关闭对账/售后超时任务；测试通过 API 自建独立券与买家/卖家数据；管理员登录会话由 `getAdminLogin()` 跨用例缓存）。当前基线 **15 个用例**：管理员登录/标签/已领规则锁定与筛选、远程搜索建指定商品券、买家多券结算到订单逐张展示、试算错误展示与提交禁用、多店铺商品按店铺独立选择优惠券并分别计入子单、领券中心原地更新不闪屏、积分页（头像菜单/侧边栏入口、签到/转盘、同款券多张/每日限次/订单页兑换分区/确认收货）、后台积分管理、商品详情→店铺主页/店铺列表/店内搜索、卖家后台店铺订单填写物流发货与管理员订单页只读、退货退款全流程（含买家查看物流）与管理员退货只读、仅退款+凭证上传+店铺退货地址+买家时间线+后台原因配置与 390px 窄屏检查、**找回密码（登录页失败链接→手机号验证码→重置→新密码登录）**。若 Vite 5173 未启动，Playwright 配置会自动执行 `pnpm dev --host 127.0.0.1`。
- 小改动跑定向测试/相关类；跨模块、鉴权、交易、库存、数据库迁移等大改动跑全量测试。
- 测试必须验证真实行为与异常路径；不为了让测试通过而弱化断言或伪造结果。新增接口/校验/状态机应有对应测试或用例。
- 接口/前端验证优先级：单元/集成测试 → 真实 `curl`/Node fetch 冒烟 → Edge CDP 页面流程 → 云端只读/半只读冒烟。

## 数据库迁移（Flyway）

- 已应用迁移（V1–V23）禁止修改（V20 退货、V21 售后增强、V22 Outbox、V23 正向发货物流均已上线并冻结），只能在 `backend/flashmall-app/src/main/resources/db/migration/` 追加新版本（下一版 `V24__...sql`）。
- 迁移须同时兼容本地已存在数据、云端存量数据与全新 Testcontainers 空库：
  - 新列先可空/给默认或回填后再收紧；历史数据必须可继续使用（参考 V12 默认 SKU 回填、V13 手机号可空）。
  - 大表/外部键/唯一索引考虑现有数据冲突；MySQL 8 语法。
- 同步更新 `docs/configuration.md` 迁移表与 `docs/progress.md`/决策记录。

## 部署与环境

- **本地**：后端 `18080`（E2E 联调加 `--spring.profiles.active=e2e`，售后凭证目录 `UPLOAD_DIR` 默认 `./uploads`；找回密码验证码固定演示码 `111111`）、Vite `5173`、Docker MySQL `3307` / Redis `6381` / RabbitMQ `5672`；项目期间保持服务运行供试用。
- **云端**：`http://47.115.218.199`（阿里云 4C8G），nginx 80 托管 `/var/www/flashmall` 并反代 `/api`、`/ws`、`/actuator`；后端 systemd 服务 `flashmall`，jar `/opt/flashmall/flashmall-app.jar`，环境文件 `/opt/flashmall/flashmall.env`。
- **明确决策**：继续使用 IP + HTTP，不购买域名、不配置 HTTPS；除非用户后续明确改变要求，否则不把域名/证书作为待办。
- 运行时代码/数据库/前端改动完成后：验证通过 → 提交并推送 `main` → 部署云端（备份旧 jar、替换 jar 与前端 dist、重启、等健康检查 `UP`、核对 Flyway 版本与前端入口资源、等待/核对对账指标等）→ 云端冒烟。
- **GitHub Actions CI**：`.github/workflows/ci.yml` 在 push `main`/PR/手动触发时运行 `Backend tests`（`mvn -B -ntp test`，Ubuntu + JDK 21）与 `Frontend build`（pnpm 10.3.0 + Node 22，`pnpm install --frozen-lockfile && pnpm build`）；修改后端测试/前端构建不能破坏该工作流。Playwright E2E 需本地后端/Edge，仍本地运行。
- 纯文档/知识库改动不需要部署云端，但需要提交推送。
- 本地部署/重启注意：旧后端进程占用 jar 时 `mvn package` 会报重命名失败，先停止 18080/5173 监听进程再打包启动。

## 安全与仓库卫生

- 真实密钥（`JWT_SECRET`、云服务器密码、私钥、短信/OSS/支付凭据）只存在本机或云端环境文件，不写入仓库/知识库/聊天摘要。
- README 可保留本地开发默认演示账号；云端敏感配置不入库。
- 不提交 `node_modules`、`target`、`dist`、`.env`、IDE 临时文件、Testcontainers 临时数据。
- 对外接口坚持最小暴露：买家端不返回内部计数、密码哈希；管理/卖家接口必须角色校验与所有权校验。

## 文档、知识库与 Git

- 提交前 `git diff --check`；约定提交信息风格：`feat: ...`、`fix: ...`、`docs: ...`；完成后 `git push origin main`。
- 文档分工：
  - `README.md`：项目门面，保持精简；
  - `knowledge/`：新对话入口、长期规则/SDD 规格/技能手册（本知识库）；
  - `docs/features.md`：页面与功能清单；`docs/api.md`：接口与业务规则；`docs/configuration.md`：环境变量/端口/迁移；`docs/progress.md`：做过什么与验证证据；`docs/decisions.md`：为什么这样选/取舍复盘；`docs/demo-images.md`：演示图来源与映射。
- 每次功能/修复/决策完成后同步：知识库快照与路线图（`knowledge/README.md`、`knowledge/sdd/product-and-roadmap.md`）、相关规则/规格、`docs/progress.md`，重大取舍补 `docs/decisions.md`。
- 知识库目录结构保持三类：`rules/`（规则）、`sdd/`（SDD 规范与当前规格）、`skills/`（操作技能）；新增内容先归入对应类别，不新造平行体系。
