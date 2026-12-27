# FlashMall 项目知识库

> 更新时间：2026-12-27（M18 继续优化完成后）
> 用途：新对话快速建立上下文；长期约束与目标看本页与 `rules/`、`sdd/roadmap`，具体操作看 `skills/`。  
> 详细历史与接口手册仍在 [`docs/`](../docs/README.md)，知识库负责**提炼、导航与执行规范**，不替代原始文档。

## 1. 一分钟速览

- **项目**：FlashMall，全栈高并发电商学习/作品集项目，目标是做出可演示、可扩展、接近真实业务的完整商城系统。
- **用户画像**：技术用户、正在学习全栈开发过程中；可直接使用准确技术术语交流，不需要刻意简化，重要技术取舍仍先给 2–3 个方案与利弊分析（详见 `rules/collaboration-and-coding.md`）。
- **技术栈**：Java 21（本机 JDK 22 编译）+ Spring Boot 3.5.16 + MySQL 8 + Flyway（当前 V16）+ Redis 7 + RabbitMQ + MyBatis-Plus；Vue 3 + Vite + TypeScript + Element Plus + Pinia；WebSocket/STOMP；Prometheus + Grafana。
- **云端演示**：<http://47.115.218.199>（阿里云 4C8G，nginx 80 反代 `/api`、`/ws`、`/actuator`；**用户已明确决定继续使用 IP + HTTP，不购买域名/不做 HTTPS**）。
- **本地运行**：后端 `http://localhost:18080`、前端 `http://localhost:5173`、Docker 基础设施 MySQL `3307` / Redis `6381` / RabbitMQ `5672`。
- **当前完成范围**：M1–M19。包括商品与多规格 SKU、购物车/订单/模拟支付/评价、优惠券（单适用范围、可叠加与订单逐张券快照）与年终活动、限时秒杀、统一账号与角色权限、手机号注册与模拟验证码、多卖家店铺与实时聊天、通知中心、运营内容、搜索热榜、卖家/平台后台、监控与压测基线、积分系统一期（账户流水、购物返分、签到、幸运转盘）。
- **当前数据规模**：本地 5 分类 / 6 店铺 / 22 在售商品；云端 43 个在售商品（37 存量 + 5 个新增多规格商品 + 2 个测试店铺测试商品）；云端公开秒杀 3 场、活动优惠券 6 张（3 张原有全场不可叠券 + 3 张 M18 演示可叠券：全场满100减10、图书文创分类满80减8不含秒杀、咖啡文创馆满120减20）；演示商品图共 27 张（`frontend/public/demo-products/`）；「机械键盘 Pro」以及云端新增 5 个商品配置多规格 SKU（4+4+6+4+6 个 SKU）。
- **质量基线**：后端 45 个集成测试全绿（`mvn -B -ntp test`）；前端 `pnpm build` 通过；Playwright（Edge 通道）6 个冒烟用例通过（`pnpm test:e2e`，需本地后端 18080 + Vite 5173，新增积分页签到/转盘与结算页预计积分）；GitHub Actions CI 自动跑后端测试与前端构建（`.github/workflows/ci.yml`，首跑 run `52087505893` 成功）；Edge CDP 全站巡检与 390px 无页面级横向溢出检查通过。
- **最近变更**：2026-12-27 M19 积分系统一期：Flyway V16 新增 `points_accounts`/`points_ledger`/`points_checkins`；支付成功按实付 × `POINTS_PER_YUAN`（默认 1 元=1 分，向下取整，秒杀单计入）幂等返分；每日签到 7 天周期奖励 `5,5,5,5,5,5,20`，断签重置；每日幸运转盘奖池 `1,2,3,4,5,6,8,10`、默认每日 1 次、服务端随机并防并发超抽；`GET /api/points/overview|ledger`、`POST /api/points/checkin|game/spin`（仅 USER/SELLER）；前端 `/account/points`（仅头像菜单「我的积分」入口，个人中心侧边栏不增加入口）含概览、7 日签到、转盘与流水分页；结算页展示预计获得积分；签到/抽奖原地更新不闪屏。二期兑换方向已确认优惠券兑换 + 指定商品/实物奖励两者都做（本期未实现）。2026-12-27 18:07 已部署云端（提交 `d8e97b8`，Flyway V16、旧 jar 备份 `flashmall-app.jar.bak-20261227180741`、入口 `index-zEwq0gFI.js`），云端冒烟验证管理员 403、演示买家签到 +5、转盘 +5、余额/累计/流水一致、43 商品与 6 活动券不变。此前 12-27 完成领券中心原地更新修复、M18 继续优化（演示券、孤儿对账、CI、后台筛选）等。
- **短期状态**：当前没有未完成的功能任务；下一步工作以用户新需求为准，完成后更新本页快照与 `sdd/product-and-roadmap.md`。

## 2. 新对话阅读路径

| 你要做什么 | 最少阅读 |
|---|---|
| 任何任务开始前 | 本页 → [`rules/collaboration-and-coding.md`](rules/collaboration-and-coding.md) → [`sdd/product-and-roadmap.md`](sdd/product-and-roadmap.md) |
| 新增/修改功能 | [`sdd/README.md`](sdd/README.md) → [`sdd/current-product-spec.md`](sdd/current-product-spec.md) → [`skills/feature-delivery.md`](skills/feature-delivery.md) |
| 改后端/接口/数据库 | [`rules/architecture-and-tech.md`](rules/architecture-and-tech.md) → [`rules/domain-and-data.md`](rules/domain-and-data.md) → [`skills/backend-change.md`](skills/backend-change.md) → [`skills/database-migration.md`](skills/database-migration.md) |
| 改前端/交互/样式 | [`rules/product-and-ux.md`](rules/product-and-ux.md) → [`skills/frontend-change.md`](skills/frontend-change.md) |
| 改库存/购物车/订单/秒杀/优惠券 | [`rules/domain-and-data.md`](rules/domain-and-data.md) → [`skills/trade-inventory-catalog.md`](skills/trade-inventory-catalog.md) → [`skills/verification-and-qa.md`](skills/verification-and-qa.md) |
| 本地启动/调试 | [`skills/local-run-and-debug.md`](skills/local-run-and-debug.md) |
| 部署云端 | [`rules/delivery-and-operations.md`](rules/delivery-and-operations.md) → [`skills/cloud-deploy.md`](skills/cloud-deploy.md) |
| 收尾（测试/文档/提交） | [`skills/verification-and-qa.md`](skills/verification-and-qa.md) → [`skills/docs-and-knowledge-sync.md`](skills/docs-and-knowledge-sync.md) |

## 3. 三类知识目录

| 类别 | 目录 | 作用 |
|---|---|---|
| **规则 Rules** | [`rules/`](rules/README.md) | 不可随意违反的长期约束：协作与编码习惯、产品/UX 边界、架构不变量、领域规则、交付与运维纪律 |
| **SDD 规范** | [`sdd/`](sdd/README.md) | Spec-Driven Development 工作流、当前产品/数据/API 规格、长期路线与短期需求、功能与改动模板 |
| **项目技能 Skills** | [`skills/`](skills/README.md) | 可复用的操作手册：后端/前端/迁移/交易库存/验证/本地运行/云端部署/文档同步 |

## 4. 长期目标与短期需求（摘要）

**长期目标**：持续完善一个架构清晰、可压测、可演示的全栈电商项目——真实还原电商核心链路（浏览 → 规格选择 → 购物车 → 下单支付 → 履约评价），具备营销玩法、多角色协作、实时沟通与可观测性；代码简洁、文档与实现同步，能作为个人作品集长期迭代。

**当前短期重点**：

1. 保持本地与云端可运行、测试全绿、文档/知识库同步。
2. 后续需求默认走 SDD：先明确验收标准与方案选项，再最小实现并验证。
3. 维持 IP 演示地址，不引入域名/HTTPS/真实短信/真实支付等外部依赖，除非用户明确要求。
4. 可选扩展池（非承诺）：为更多演示商品配置多 SKU、接入真实短信/OSS/支付、补充域名 HTTPS、继续性能优化与压测目标——动手前必须先问用户。

## 5. 信息优先级与维护

1. **用户最新明确指令** > 本知识库 > `docs/` 历史文档 > 旧代码注释。
2. 代码与文档不一致时：以实际运行/测试结果为准，发现后在本轮修复或明确告知，不默默沿用错误信息。
3. 任何功能、技术决策、部署、迁移完成后，同步更新：`docs/progress.md`、`docs/decisions.md`（重大决策）、`docs/api.md` / `features.md` / `configuration.md`（涉及时）、本页快照与 `sdd/product-and-roadmap.md`。
4. 知识库只记录规则、规格、路径与演示账号约定；**真实密钥、云服务器密码、私钥内容一律不入库**。
5. 每次任务结束前运行 `git diff --check`，确认链接/路径/文档同步后提交推送 `main`；运行时功能改动按规则部署云端。
