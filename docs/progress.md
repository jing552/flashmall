# FlashMall 项目推进记录

> 本文件记录各阶段功能推进、验证结果与当前运行状态；技术方案取舍见 [decisions.md](decisions.md)，接口/功能/配置见 [api.md](api.md)、[features.md](features.md)、[configuration.md](configuration.md)。

## 快速概览

- **当前完成范围**：M1–M20 全部功能已完成并部署云端（在线演示：<http://47.115.218.199>，主分支/云端当前 **V28**）；`ai-service` 已合并到 `main`（merge commit `2b54b01`）并部署：AI 客服、知识库 RAG、百炼 Embedding、服务端用户画像、P0 体验优化、P1（混合检索/管理后台/画像推荐/写工具扩展）与 P2（AI 运行统计/每日 Token 配额）。
- **后端质量**：`main` 全量 **73 个**测试通过（含新增 `AiQueryRewriterTest` 1 个 + `AiCustomerServiceIntegrationTest` 4 个，现 9 个覆盖知识库混合检索/管理/卖家规则/画像推荐/取消订单/确认收货/统计与 Token 配额；`mvn -B -ntp test` 0 失败，Surefire `forkCount=4` 约 4.4 分钟）。
- **前端质量**：`pnpm build` 通过（当前云端入口 `index-Bb6_p_ym.js`）；Playwright（Edge 通道）**21 个**冒烟用例通过（AI 客服 4 个 + 管理员知识库/卖家规则 2 个以及原有 15 个；需本地后端以 `--spring.profiles.active=e2e` 启动）；E2E 通过临时文件跨进程共享管理员登录会话与 `e2e` Profile 限流解耦；CI 工作流 `.github/workflows/ci.yml` 自动跑后端测试与前端构建。
- **近期重点**：M13 首页改版与个性化推荐 → M14 优惠券与年终好物节 → M15 限时秒杀 → M16 商品多规格 SKU → M17 账号更名与手机号注册/登录、验证码流程 → M18 优惠券适用范围/叠加与逐张快照、优化包 → 12-27 演示券数据、孤儿预留对账、CI、CouponService 拆分与后台筛选 → 领券中心原地更新修复 → M19 积分系统一期 → **M20 积分系统二期（优惠券与实物奖励兑换、后台积分管理、规则后台可编辑、手动调账、个人中心侧边栏加回「我的积分」）** → 订单页新增积分兑换分区 → 独立店铺主页与商品详情店铺入口 → 商品卡片销量档位 → 积分兑换同款券多张持有与每日/每周限次 → 四项体验与权限优化 → **卖家负责商城订单发货与淘式父子订单（V19）、按店铺选券、管理员订单只读** → 退货退款模块（V20） → 售后与工程优化（V21–V22） → **基础能力补齐方案 A（V23）：正向发货物流、发货 7 天自动确认收货、手机号验证码找回密码**。
- **本地运行**：后端 `http://localhost:18080`（Flyway V28；本地真实 AI 从 `backend/.env.local` 注入环境变量，E2E 联调加 `--spring.profiles.active=e2e`）、前端 `http://localhost:5173`、Docker 基础设施 MySQL `3307` / Redis `6381` / RabbitMQ `5672`。

## 阶段索引

| 主题 | 对应章节 |
|---|---|
| 商城导购与展示 | M8 商城展示体验、M13 首页改版与推荐 |
| 交易与用户中心 | M3/M5（见 decisions）、M7 用户中心 |
| 评价、运营与后台 | M9 评价回复与运营后台、M11 通知与运营内容 |
| 多卖家与实时互动 | M10 多卖家与实时聊天、M12 统一账号与卖家资格 |
| 营销活动 | M14 优惠券与年终好物节、M15 限时秒杀、M18 优惠券适用范围与叠加（订单逐张券展示） |
| 质量与工程化 | M18 优化（V15 长券名、试算/下单统一校验、规则锁定、远程搜索、Playwright 冒烟）；12-27 孤儿预留对账、CI、CouponService 拆分与后台筛选 |
| 商品规格与库存 | M16 多规格 SKU（属性组合、独立价格/库存/图片、按 SKU 下单与秒杀） |
| 账号与注册登录 | M17 账号文案统一、账号+手机号注册、模拟短信验证码、账号/手机号双登录 |
| 体验优化与修复 | 领券中心领取原地更新（不切骨架屏/不跳滚动）；此前：欢迎弹窗下线、登录/注册精简、管理员边界、地址自动保存、顶部导航、头像徽标、我的订单数量提示、窄屏检查 |
| 积分体系 | M19 积分系统一期（积分账户与流水、购物返积分、7 日签到、每日幸运转盘、我的积分页、结算页预计积分）；M20 积分系统二期（优惠券/实物奖励兑换、后台积分管理、规则可编辑、侧边栏入口、订单页兑换分区、同款券多张持有、每日/每周限次） |
| 店铺主页 | 独立店铺主页 `/shops/:id`、商品详情店铺入口、公开店铺信息接口与公开商品 `shopId` 筛选 |
| 验证与运行状态 | 文末「验证」「云服务器部署与本地监控」 |

## 2026-12-30 AI 客服悬浮入口改为仅首页显示

- **调整**：`StoreLayout` 中 `AiChatWidget` 条件由「登录买家」改为「登录买家且当前路由为首页（`route.name === 'home'`）」；聊天、个人主页、购物车、商品详情、订单等页面不再显示 AI 客服悬浮按钮，离开首页时组件自动卸载并重置面板状态。
- **上下文保留**：路由 `afterEach` 将最近浏览的商品/订单 ID 记录到 `sessionStorage`（键 `flashmall_ai_last_context`），首页打开 AI 仍可解析最近商品/订单所属店铺并展示「联系卖家」入口，不影响转人工功能。
- **验证**：`pnpm build` 通过（入口 `index-Awb37Cv6.js`）；Playwright Edge 全量 **31 个**用例通过（新增「AI 客服悬浮入口仅在登录买家首页显示」校验 `/messages`、`/account/profile`、`/account/points`、`/cart` 均无入口且首页可见；转人工用例改为商品页获取上下文后回首页打开 AI，按钮正常出现）。
- **云端部署**：仅更新前端静态资源（备份 `frontend-bak-20261230132010.tar.gz`，入口 `index-Awb37Cv6.js` 资源 200，服务健康 `UP`）；无后端/数据库/真实 AI 调用。

## 2026-12-30 买卖家聊天窗口新增常用语与本地表情

- **常用语**：买家与卖家聊天输入区上方新增「💬 常用语」按钮，点击弹出常用语面板（点击直接发送，不覆盖输入框草稿）；买家/卖家各内置 8 条场景常用语（如买家「你好，这个商品还有货吗？」、卖家「您好，请问有什么可以帮您？」）。
- **表情**：新增「😊 表情」按钮，弹出本地表情面板，含常用/心情/手势/购物 4 组共 64 个内置表情；点击插入输入框当前光标位置并保持焦点；最近使用的最多 12 个表情写入浏览器 `localStorage`（键 `flashmall_chat_recent_emojis`）；表情与常用语均内置在前端本地文件 `frontend/src/data/chatPresets.ts`，不请求第三方接口；聊天消息仍走现有文本消息与 WebSocket，无需后端/数据库变更。
- **交互细节**：打开一个面板会自动关闭另一个；点击面板外部自动收起；发送中禁用常用语点击；买家和卖家共用的 `ChatWorkspace` 同步生效。
- **验证**：`pnpm build` 通过（入口 `index-Bvk41Mn3.js`）；Playwright Edge 全量 **30 个**用例通过（新增 `chat-tools`：买家点击常用语直接发送、插入表情并持久化最近使用、发送表情消息；卖家常用语与切换「手势」分组发送 👍，最近使用置顶）。
- **云端部署**：仅更新前端静态资源（备份 `frontend-bak-20261230130642.tar.gz`，入口 `index-Bvk41Mn3.js` 资源 200，服务健康 `UP`）；无后端/数据库/真实 AI 调用变更。
- **文案精简（同日）**：按用户反馈移除聊天输入区「消息将通过 WebSocket 实时送达」与表情面板「表情保存在本地，点击插入输入框」等技术实现提示，常用语面板标题简化为「常用语」，发送按钮右对齐；前端重新构建入口 `index-CzKmxIBc.js`，`chat-tools` E2E 增加不含技术提示断言并通过；云端更新前端静态资源（备份 `frontend-bak-20261230131406.tar.gz`，资源 200，健康 `UP`）。

## 2026-12-30 AI 反馈/转人工与卖家运营能力（V29）

> 用户选定方案：AI 转人工唤起卖家聊天；在售商品知识由管理员按钮手动同步；店铺设置做 Logo + 简介 + 公告；图片本地磁盘存储；每店统一库存预警阈值；批量上下架 + 批量调库存 + 订单导出；售后拒绝原因店铺自定义模板。**云端未触发真实 DeepSeek/百炼调用**（未点击同步/评估/重建，stats 今日 modelCalls=0）。

- **数据库 V29**：`ai_message_feedback`（用户对 AI 回答的赞/踩、原因、补充、唯一键 user+message）；`shops` 增加 `logo_url`、`announcement`、`low_stock_threshold`（默认 10）；`shop_return_reject_templates`（店铺常用拒绝原因，最多 20 条）。
- **AI 回答反馈**：新增 `POST /api/ai/messages/{messageId}/feedback`（仅本人 ASSISTANT TEXT 消息可评价，UP/DOWN 可切换更新，UP 清空原因/补充）；消息列表返回 `feedback`；`GET /api/admin/ai/stats` 增加今日 `feedbackUp/feedbackDown`，新增 `GET /api/admin/ai/feedback?limit=` 最近反馈；前端 AI 消息底部新增 👍/👎，点踩可填原因与补充说明，管理后台「AI 知识库」新增用户反馈统计与弹窗列表。
- **AI 转人工（唤起卖家聊天）**：AI 输入含「转人工/人工客服/联系卖家」等直接返回转接文案（不调用模型）；前端按当前路由传入 `productId` 或 `orderId`，后端解析在售商品所属店铺，消息 metadata 与 `message_end` 返回 `handoff{productId,shopId,shopName}`，AI 兜底或回答出现无法处理信号时也附带；前端展示「联系卖家：店铺名」按钮，跳转 `/messages?productId=...`，聊天工作台自动创建/打开该商品会话；无关联商品/订单时提示去我的订单并附 `/orders` 链接。
- **在售商品知识手动同步**：新增 `POST /api/admin/ai/knowledge/products/sync`，为全部在售商品补齐/更新 `PRODUCT_DESCRIPTION` 文档（跳过管理员停用文档，幂等）并索引新增/变更文档；管理后台 AI 知识库新增「同步商品知识」按钮（带确认提示）。**云端按钮未点击，仍为 10 篇知识文档，避免未经确认触发真实百炼 Embedding Token；需要时可手动确认后执行。**
- **检索评估集扩充**：`retrieval-eval.json` 8 → **31 条**（FAQ、售后规则、商品说明三类），E2E mock 环境评估 31/31 通过（原集成断言 ≥8 更新为 ≥30 且通过率 ≥75%）。
- **卖家店铺设置**：`GET/PUT /api/seller/shop` 扩展 Logo、简介、公告、退货地址、库存预警阈值（PUT 支持部分更新）；新增卖家后台 `/seller/shop`「店铺设置」页（菜单入口）；公开店铺接口增加 `logoUrl/announcement`，店铺主页展示 Logo 与公告；店铺 Logo/商品主图/SKU 图均支持填写 URL 或上传本地图片。
- **本地图片上传**：`POST /api/uploads/images`（USER/SELLER/ADMIN 可上传，JPG/PNG/WEBP/GIF，≤5MB）返回 `/api/uploads/images/{uuid}`，`GET /api/uploads/images/**` 公开；存储目录 `${UPLOAD_DIR}/images`（云端已创建 `/opt/flashmall/uploads/images`）；复用 `EvidenceStorageService` 与 WebMvc 静态资源映射。
- **库存预警**：每店统一阈值（默认 10），SKU 库存 ≤ 阈值时向卖家发送 `LOW_STOCK` 站内通知（同 SKU 24 小时内不重复提醒，内容含商品、规格、剩余数、阈值），库存调整/商品编辑/下单扣减触发；卖家商品列表对存在低库存规格的商品显示「低库存」标签。
- **卖家批量操作**：新增 `POST /api/seller/products/batch-status`（批量上下架，校验本店商品）与 `POST /api/seller/products/batch-stock`（`INCREASE/DECREASE/SET` 对每个启用 SKU 统一调整，减少最低 0），商品列表新增勾选列与批量按钮/弹窗；`GET /api/seller/orders/export` 按当前状态/关键字导出本店发货单 CSV（最多 5000 条，含 BOM），订单页新增「导出订单」按钮。
- **售后快捷拒绝原因**：新增 `GET/POST/PUT/DELETE /api/seller/return-reject-templates`（按店铺隔离、内容 ≤200 字、最多 20 条、重复校验）；卖家退货管理新增「常用拒绝原因」维护弹窗，拒绝弹窗新增下拉选择快速填入（仍可手工修改）。
- **测试与构建**：后端全量 **75 个**测试通过（`AiCustomerServiceIntegrationTest` 10 个、`AdminOperationsIntegrationTest` 3 个，含反馈/转人工、商品同步幂等、店铺设置、上传后公开字段、批量操作、库存通知、快捷模板、订单导出与权限）；Playwright Edge 全量 **29 个**用例通过（新增 `ai-feedback-handoff` 与 `seller-ops` 3 个）；`pnpm build` 通过（入口 `index-C_LDt1o8.js`）。
- **云端部署（2026-12-30 12:20:45）**：部署 jar + 前端静态资源；备份 `flashmall-app.jar.bak-20261230122045`、`flashmall.env.bak-20261230122045`、`flashmall-db-bak-20261230122045.sql.gz`、`frontend-bak-20261230122045.tar.gz`；Flyway 自动迁移至 **V29**，健康 `UP`，静态资源 200；云端只做只读冒烟（公开店铺字段、卖家设置/模板/导出、管理员 AI 统计和反馈列表均 200，商品总数仍 153，未触发真实 AI/Embedding 调用）。

## 2026-12-29 卖家 AI 售后规则卡片统一尺寸

- **调整**：`/seller/ai-rule` 四个规则选项卡片改为等尺寸 2×2 网格（桌面端两列，窄屏 ≤960px 单列），所有卡片统一高度 240px（窄屏 210px），标题固定、规则正文区域内部滚动，避免卡片因文字长短出现大小不一致。
- **验证**：`pnpm build` 通过（入口 `index-66zze6aI.js`）；Playwright Edge 全量 **24 个**用例通过，卖家售后规则用例新增断言 4 个 `.rule-item` 渲染高度一致。
- **云端部署**：仅更新前端静态资源（备份 `frontend-bak-20261229202134.tar.gz`，入口 `index-66zze6aI.js`，资源 200，健康 `UP`）。

## 2026-12-29 卖家 AI 售后规则页展示模板正文

- **问题**：卖家后台 `/seller/ai-rule`「AI 售后规则」只显示「不指定 + 3 个模板」四个选项，每条仅展示标题与内部「文档 #id」，看不到具体规则内容，页面显得像空选项。
- **后端**：`AiKnowledgeStore.findRuleTemplates` 查询补充 `content`，`RuleTemplateRow` 增加 `content` 字段，`GET/PUT /api/seller/ai/knowledge/rule` 返回每个模板的完整规则正文；`AiCustomerServiceIntegrationTest` 增加模板 `content` 非空断言（9 个用例通过）。
- **前端**：`SellerAiRuleView.vue` 移除 `文档 #id`，每个模板卡片直接展示标题与完整规则正文（保留换行、卡片可整体点击选择），顶部文案说明可查看具体规则并选择本店优先模板；`AiSellerRuleTemplate` 类型补充 `content`。
- **验证**：`pnpm build` 通过（入口 `index-B2o_GXSR.js`）；Playwright Edge 全量 **24 个**用例通过（更新卖家售后规则用例断言模板正文含「一、」且不再出现「文档 #」）。
- **云端部署**：2026-12-29 20:08–20:09 部署后端 jar 与前端静态资源（备份 `flashmall-app.jar.bak-20261229200856`、`flashmall.env.bak-20261229200856`、`frontend-bak-20261229200856.tar.gz`，无迁移、Flyway v28、健康 `UP`，入口 `index-B2o_GXSR.js` 且资源 200）；云端卖家账号实测 `GET /api/seller/ai/knowledge/rule` 返回 3 个模板，正文长度 272/197/175 字，首行分别为「一、适用范围」「一、生鲜商品」「一、质保范围」。

## 2026-12-29 云端新建规格测试商品并隐藏前台规格数量

- **测试商品**：通过云端管理员接口新建并上架「规格选择测试商品（可下架删除）」（id **154**，分类数码，复用 `/demo-products/keyboard.jpg`，价格 199/209/299，每个 SKU 库存 10），含 3 个 SKU：`版本 A版 / 尺码 A码 / 颜色 白色`、`版本 A版 / 尺码 B码 / 颜色 白色`、`版本 B版 / 尺码 B码 / 颜色 黑色`。详情页 `/products/154` 初始 `A版 / A码 / 白色` 下 `B版` 与 `黑色` 禁用、仅 `B码` 可点击；点击 `B码` 后其他规格保持 `A版 / 白色`，`B版` 与 `黑色` 仍禁用。
- **前台隐藏规格数量**：商品详情页价格区不再显示「X 个规格可选」文案，并移除对应 `.sku-count` 样式；管理后台列表/库存弹窗的规格数量保持不变，便于运营管理。
- **数据状态**：云端在售商品一度 **153 → 154**、多规格商品 **96 → 97**；用户测试完成后已删除测试商品 id=154（先经管理员接口下架，再事务清理 `product_skus` 3 行、`inventory` 1 行、`products` 1 行并递增商品缓存版本），云端恢复 **153 个在售商品 / 96 个多规格 / 57 个单规格**，公网详情/后台详情均返回 404，分类仍 10 个。
- **验证与部署**：`pnpm build` 通过（入口 `index-QhFtpH3T.js`）；云端仅更新前端静态资源（备份 `frontend-bak-20261229195828.tar.gz`，入口 200，静态资源中已无「个规格可选」文案，健康 `UP`）；Playwright 浏览器实测公网 `/products/154` 禁用逻辑与无规格数量文案均正确；本地 Playwright Edge 全量 **24 个**用例通过。

## 2026-12-29 禁用无法到达的规格选项并补全云端规格网格

- **前端交互**：`isSpecAvailable` 改为校验「候选值 + 当前其他已选规格」是否能在启用 SKU 中匹配；当前组合下无法组成有效 SKU 的规格按钮直接置灰禁用（例如 SKU 为 AAA/ABA 时，已选 AAA 后只能把第二维改为 B，其他维度无法点击），不再允许点到缺货组合；有效组合对应的规格仍可正常切换，选中的规格只改变当前规格。
- **云端数据**：通过管理员接口将 11 个商品（6 款笔记本/台式机、4 款手机、速干 T 恤）由少量枚举 SKU 扩展为完整规格组合网格，共 **172 个 SKU**（如华顶 无畏 Pro 15 32 个 SKU、联相 商用台式机 16 个 SKU、花位 畅享 70 12 个 SKU），使 CPU/显卡/内存/存储/颜色、颜色/内存/存储、颜色/尺码等组合均可选；商品总数仍 153、多规格商品 96 个不变。
- **验证**：`pnpm build` 通过（入口 `index-BC8sADF3.js`）；Playwright Edge 全量 **24 个**用例通过，新增「当前规格组合无法到达的选项不可点击」用例（A版/A码/白色 下 B版 与 黑色 禁用，仅 B码 可点，点后其他规格保持不变并恢复可购买；`multi-sku-redirect` 调整为 2×2 完整规格网格）。
- **云端部署**：仅更新前端静态资源（备份 `frontend-bak-20261229195444.tar.gz`，入口 `index-BC8sADF3.js`，资源 200，健康 `UP`）；公网抽查联相 商用台式机返回 16 个 SKU。

## 2026-12-29 修复规格选择联动问题

- **问题**：商品详情页选择某个规格时，`chooseSpec` 会在当前组合不存在的情况下自动寻找最接近的 SKU，并把其他规格一并改掉（例如联相 商用台式机选择内存/CPU 时联动修改显卡、内存、存储等）。
- **修复**：选择规格时只更新当前点击的规格值，保持其他已选规格不变；若当前组合在启用 SKU 中不存在，则清空 `selectedSkuId` 并提示「当前规格组合暂时缺货，请更换规格」，禁用加入购物车/立即购买，直到用户继续选择其他规格组成有效组合；不再自动改动其他规格。有效组合匹配后恢复价格/库存/加购。
- **验证**：`pnpm build` 通过（入口 `index-BlcieNmC.js`）；Playwright Edge 全量 **24 个**用例通过，新增「选择单个规格不会自动改动其他规格」用例（i5/集成/16GB/512GB 组合下选 i7 仅改 CPU 并提示缺货，改 1TB 后恢复可买；再选 32GB 仍只改内存，最后选 GTX 1650 组合完整）。
- **云端部署**：仅更新前端静态资源（备份 `frontend-bak-20261229194731.tar.gz`，入口 `index-BlcieNmC.js`，资源 200，健康 `UP`）。

## 2026-12-29 云端商品补充多配置 SKU（CPU/显卡/内存/存储/颜色）

- **补充范围**：通过管理员接口更新 **42 个商品**，共配置 **130 个 SKU**；云端多规格商品 **57 → 96 个**，单规格商品 **96 → 57 个**，商品总数仍 153。
- **笔记本/台式机（6 款）**：补齐 `CPU / 显卡 / 内存 / 存储 / 颜色` 多维配置，例如小新 Air 14（i5/i7、核芯显卡、16/32GB、512GB/1TB、深空灰/云雾银 5 SKU）、战将 16 游戏本（i7-13650HX/i9-14900HX、RTX 4060/4070、16/32GB、1TB、曜石黑/机甲灰 5 SKU）、灵越 14 / 星耀 15 / 无畏 Pro 15 / 商用台式机（含 RTX 3050、GTX 1650、R7/R9 等组合）。
- **手机（4 款）**：花位 畅享 70、极光 60、小咪 星环 15 Ultra、米享 14 青春版补充 `颜色 / 内存 / 存储` 组合（如 8GB/12GB/16GB、128GB/256GB/512GB/1TB）。
- **其他（32 款单 SKU 商品）**：数码（移动电源、降噪耳机、充电宝、鼠标、手表、键盘、手环等）补颜色/容量/轴体；家居（被芯尺寸、炒锅口径）；服饰运动（速干 T 恤颜色×尺码 8 SKU、瑜伽垫/保温壶颜色）；食品（果干规格、牛奶盒数、酸奶口味）；家电（空调匹数、风扇颜色、洗衣机容量）；美妆（洁面/洗发水规格、电动牙刷颜色）；母婴（推车/安全座椅颜色）；汽车（脚垫颜色、记录仪镜头版本）；珠宝（项链长度、耳钉款式、手表表带、钱包颜色）。
- **验证**：`updated_products=42`、`total_skus=130`、`missing_products=0`、`multi_sku_products=96`、`single_sku_products=57`；公网抽查小新 Air 14 返回 5 个 SKU（`CPU：酷睿 i5-1340P / 显卡：核芯显卡 / 内存：16GB / 存储：512GB / 颜色：深空灰` 等）、战将 16 返回 5 个 SKU、花位 畅享 70 返回 4 个 SKU；无代码/迁移变更。

## 2026-12-29 多规格商品列表加购跳转详情选择

- **列表加购行为**：`ProductCard`、首页热销卡片、销量榜、我的收藏中的「加入购物车」在商品存在多个启用 SKU 时不再默认加购首个规格，而是跳转到商品详情页让用户选择规格；单规格商品保持原直接加购行为。新增 `frontend/src/utils/product.ts` 的 `hasMultipleActiveSkus` 统一判断。
- **收藏接口补充字段**：`FavoriteView` 增加 `skuCount`（启用 SKU 数），供收藏页判断多规格商品并跳转详情；前端类型同步，单规格收藏仍直接加购。
- **验证**：`UserCenterIntegrationTest` 通过；`pnpm build` 通过（入口 `index-CvNhU24U.js`）；Playwright Edge 全量 **23 个**用例通过（新增「多规格商品列表点击加入购物车跳转详情页选择规格」：从搜索列表点击加购跳转详情、选择白色/L 规格后成功加入购物车并核对 SKU 名称）。
- **云端部署**：2026-12-29 19:35–19:36 部署后端 jar 与前端静态资源（备份 `flashmall-app.jar.bak-20261229193550`、`flashmall.env.bak-20261229193550`、`flashmall-db-bak-20261229193550.sql.gz`、`frontend-bak-20261229193550.tar.gz`）；入口 `index-CvNhU24U.js`、健康 `UP`、Flyway v28、153 商品不变；公网抽查「花位 星耀 80 Pro」详情 3 个 SKU、新买家收藏返回 `skuCount=3`。

## 2026-12-29 云端补充多规格 SKU

- **补充范围**：通过管理员接口为新增的 50 个商品补充多规格 SKU，覆盖全部 10 个分类，共新增 **155 个 SKU**条目；云端商品总数仍为 153，其中多规格商品由 7 个增加到 **57 个**，单规格商品 96 个。
- **规格示例**：手机颜色/存储（花位 星耀 80 Pro 3 色、折叠屏 X6 2 色、平板 2 色、手表 3 款式、耳机 2 色）；笔记本配置（小新 Air 14 3 配置、战将 16 2 配置）；键鼠（机械键盘 3 轴体、鼠标 3 色）；家电（电饭煲 3 容量、空气炸锅 3 容量、冰箱 3 容量、吹风机 2 色、热水壶 2 色）；美妆（精华/肌底液/防晒规格、口红 3 色号、面膜 3 片数）；运动（跑步鞋/运动鞋 5 尺码、外套/冲锋衣颜色×尺码 8 SKU、背包 3 色）；食品（坚果 3 包装、面包 3 口味、大米 3 规格、水饺 3 口味、矿泉水 3 包装）；家纺（四件套 2 尺寸×3 颜色 6 SKU、餐具 3 款式、保温杯 3 色、香薰 3 香型、枕头 3 高度）；母婴（纸尿裤 3 尺码、奶瓶 2 容量、水杯 3 色、积木 3 粒数、公仔 3 尺寸）；汽车（支架/充电器 2 色、香薰 3 香型、座套 3 色、遮阳挡 2 车型）；珠宝（转运珠 3 款式、对戒 3 尺码、手表 3 表带、太阳镜 3 色、手链 3 长度）。
- **验证**：管理员查询返回 `updated_products=50`、`total_new_skus=155`、`missing_products=0`、`multi_sku_products=57`；公网抽查「花位 星耀 80 Pro 5G 手机」详情返回 3 个颜色 SKU（曜石黑/雪域白/晨曦金，价格 3499，库存各 40）。无代码/数据库结构变更。

## 2026-12-29 云端品类去重合并与表情标签

- **合并重复分类**：通过管理员接口把 50 个商品迁移到对应大类并删除 5 个重复分类：手机通讯 + 电脑办公 → 数码；食品生鲜 → 食品饮料；家纺厨具 → 家居生活；珠宝配饰 → 服饰鞋包。
- **最终 10 个分类（含表情标签）**：数码 📱（36）、家居生活 🏠（27）、服饰鞋包 👟（19）、食品饮料 ☕（15）、图书文创 📚（6）、家用电器 🔌（10）、美妆个护 💄（10）、运动户外 🏃（10）、母婴玩具 🧸（10）、汽车用品 🚗（10），排序 1–10；在售商品仍为 **153**、店铺 **18** 不变。
- **前端标签**：`CategoryView.vue` 的 `CATEGORY_ICONS` 补齐 5 个新增分类表情，未匹配分类回退为 🏷️；其他原有分类图标保留。`pnpm build` 通过（入口 `index-DV5zRazk.js`）。
- **云端部署与验证**：仅更新前端静态资源（备份 `frontend-bak-20261229192236.tar.gz`，入口 `index-DV5zRazk.js`）；公网 `/api/categories` 返回 10 个分类、`/api/products` 总数 153、`/api/shops` 18；「花位」商品详情分类为「数码」、图片和 SKU 正常。

## 2026-12-29 云端扩展 100 个演示商品、10 个卖家店铺与 10 个新分类

- **数据规模**：云端在售商品 **53 → 153**（+100）、分类 **5 → 15**（+10）、店铺 **8 → 18**（+10 个新卖家店铺）；全部通过云端现有管理员/卖家 REST API 创建并上架，无代码/迁移改动。
- **新增分类**：手机通讯、电脑办公、家用电器、美妆个护、运动户外、食品生鲜、家纺厨具、母婴玩具、汽车用品、珠宝配饰（每个分类 10 个在售商品）。
- **新增卖家账号**：`v29_seller_01` ～ `v29_seller_10`（演示密码 `pass1234`），对应店铺：数码先锋旗舰店、智联电脑办公店、悦享家电生活馆、美研美妆个护店、悦动运动户外店、鲜选食品生鲜店、雅居家纺厨具店、萌宝母婴玩具店、车享汽车用品店、时光珠宝配饰店；每个卖家发布 10 个商品。
- **品牌与商品命名**：采用虚构/借鉴式品牌名称，例如「花位」手机（星耀 80 Pro、折叠屏 X6、平板 12 Pro、智能手表 GT 5 等）、「小咪」手机、「联相」笔记本、「美迪/格利/海耳/松夏」家电、「雅诗兰/兰寇/姿生堂」美妆、「耐步/阿迪斯/安达/山脊鸟」运动户外、「三只松果/良品小铺/百草园/农夫山涧」食品、「周大金/老凤翔/潘多乐」珠宝等。
- **图片**：沿用现有 `frontend/public/demo-products/` 演示图并按品类轮换复用（用户允许复用同一图片），未新增图片资源或前端部署。
- **验证**：公网 `/api/products` 总数 153、`/api/categories` 15 个分类、`/api/shops` 18 个店铺；关键词「花位」命中 8 个商品，商品详情含 1 个 SKU 且图片 200；`v29_seller_01` 登录成功且卖家商品列表 10 个（店铺「数码先锋旗舰店」）。

## 2026-12-29 AI 客服拖拽窗口与交互精简

- **移除「重新生成」**：普通 AI 回答的元信息只保留耗时与「复制」，不再显示感觉无用的「重新生成」按钮；仅在失败兜底消息上保留「重试」。
- **窗口可拖拽**：`AiChatWidget.vue` 桌面端支持按住标题栏（`pointer` 事件）在页面内自由拖动，自动限制在视口范围内并随窗口缩放重新夹紧；标题栏按钮仍可正常点击；≤640px 移动端维持全屏展示并禁用拖拽。
- **测试**：`pnpm build` 通过（入口 `index-CzN3k9cl.js`）；Playwright Edge 全量 **22 个**用例通过（新增「AI 客服窗口可在页面内拖拽」用例；原普通回答「重新生成」断言改为不存在按钮）。
- **云端部署（仅前端静态资源）**：备份旧静态目录 `frontend-bak-20261229190601.tar.gz`，替换 `/var/www/flashmall` 后入口 `index-CzN3k9cl.js` 与资源 200、健康 `UP`；后端 jar/数据库无需变更。

## 2026-12-29 AI 客服人设与提示语优化

- **用户反馈**：真实对话中用户让 AI 推荐一双鞋时，回复暴露“还未设置好画像”等内部术语；欢迎语罗列功能过多、偏机械。
- **提示词与人设**：重写 `AiAgentConfig` 系统提示词，把 AI 设定为自然亲切的商城在线客服，要求先回答问题、通常 2～4 句或 3 条以内，不罗列全部功能；明确禁止向用户提及“画像/偏好设置/工具/参数/提示词/权限/确认卡片/模型”等内部说法，没有历史偏好时直接按当前需求推荐或自然追问预算/尺码/风格，不再提示“未设置画像/偏好为空”。
- **工具输出与文案**：`AiProfileTools` 工具描述改为“购物偏好/喜好”等自然表述，并从 `get_user_profile`、`recommend_products` 结果中移除 `configured` 字段，降低模型泄露配置状态的概率；`AiChatService.WELCOME` 精简为更自然的在线客服欢迎语；工具状态文案改为“正在帮您挑选商品/查阅资料/为您处理…”等客服口吻；前端输入框占位与底部提示同步改为更自然表达；`MockAiServer` 同步更新测试回复并更新后端集成测试与 Playwright 断言。
- **验证**：`AiCustomerServiceIntegrationTest` 9 个用例通过（`mvn -B -ntp -Dtest=AiCustomerServiceIntegrationTest -Dsurefire.failIfNoSpecifiedTests=false test`）；`pnpm build` 通过（入口 `index-7j7zr7TJ.js`）；Playwright Edge 全量 **21 个**用例通过（1.3m）。
- **云端部署**：2026-12-29 提交 `62ae087` 推送 `main` 并部署云端（18:37–18:38）：备份 `flashmall-app.jar.bak-20261229183749`、`flashmall.env.bak-20261229183749`、`flashmall-db-bak-20261229183749.sql.gz`；健康 `UP`、Flyway v28、入口 `index-7j7zr7TJ.js`、资产/SPA 200、53 商品不变；按约定未在云端执行真实 Token 冒烟。

## 2026-12-29 `ai-service` 合并 main 并部署云端（V28）

- **合并与推送**：`ai-service` 通过 merge commit `2b54b01` 合并到 `main` 并推送 `origin/main`（包含 `452ac23`、`6ba8716`、`758d1eb`、`0ff5c7a` 四个提交）；部署前本地真实 API 冒烟已验证 DeepSeek + 百炼 Embedding（知识库问答、`recommend_products`、`cancel_order` 确认卡与确认恢复，均无 fallback；管理员统计显示本轮 +6 次模型调用、+20,269 Token、+3 次工具调用、+1 次检索日志）。
- **云端部署（2026-12-29 18:25–18:26）**：上传新 jar 与前端 dist（入口 `index-Bb6_p_ym.js`），备份旧 jar `flashmall-app.jar.bak-20261229182553`、旧 env `flashmall.env.bak-20261229182553`（权限 600）、数据库 `flashmall-db-bak-20261229182553.sql.gz`；`systemctl restart flashmall` 成功，`systemd active`、健康检查 `UP`；Flyway 自动执行 `V28 - create ai knowledge retrieval logs`，当前云端 schema **v28**；nginx `/api/ai/` SSE 独立 location（180s/关闭 buffering+cache+gzip）保留；云端 `ai_knowledge_docs` 10 篇、`ai_knowledge_chunks` 10 行均为 `bailian/text-embedding-v4`、在售商品 53、子单 27 不变；云端 env 变量名包含 DeepSeek 与百炼配置（仅检查变量名，不打印值，不进仓库）。
- **云端非 Token 冒烟**：公网 `GET /api/health` `UP`；`GET /api/products` 总数 53；`/` 与 `index-Bb6_p_ym.js` 200；`/admin/ai-knowledge`、`/seller/ai-rule`、`/orders` SPA 路由 200；游客 `/api/ai/config` 401；新注册买家 `/api/ai/config` 返回 `enabled=true`、`GET /api/ai/profile` 200；默认管理员/卖家账号登录返回 401（云端使用非默认凭据，未尝试猜测），新管理/卖家接口已由本地集成测试与前端 E2E 覆盖。按约定未在云端执行真实 DeepSeek/百炼 Token 冒烟，待需要时另行申请确认。

## 2026-12-29 `ai-service` P2 可观测性与成本控制（已合并部署）

- **AI 运行统计**：新增 `AiAdminStatsService` 与 `GET /api/admin/ai/stats?days=7`（仅 ADMIN），从既有 AI 表与 V28 检索日志表统计今日会话数、用户/助手消息数、模型调用成功/失败/Token（输入/输出/总）/平均耗时、工具调用/失败/平均耗时、确认动作各状态、知识检索次数/平均耗时，并返回近 N 日调用趋势与今日热门工具 Top 8；`/admin/ai-knowledge` 顶部新增「AI 运行概览」卡片并支持刷新（不新增数据表，不改动知识库列表结构）。
- **Token 配额（成本控制）**：新增 `AiCostGuard`，用 Redis `flashmall:ai:tokens:day:{userId}:{yyyyMMdd}`（保留 2 天）累计每用户每日模型 Token；`AI_DAILY_TOKEN_LIMIT` 默认 `300000`（0 关闭），`/api/ai/chat` 与确认接口在限流后检查配额，超过返回 429 统一 JSON「今日 AI 服务额度已用完，请明天再试」；模型调用成功后累加 `total_tokens`；Redis 异常 fail-open，不影响正常对话。
- **验证**：`AiCustomerServiceIntegrationTest` 9 个用例通过（新增 `aiAdminStatsAndDailyTokenBudgetWork` 验证统计接口结构、卖家 403/游客 401、Token 配额耗尽 429 JSON 提示）；`pnpm build` 通过；Playwright Edge 全量 **21 个**用例通过（管理员知识库用例新增「AI 运行概览」与 Token 消耗断言）；分支全量后端 **73 个**测试通过（0 失败）。

## 2026-12-29 `ai-service` P1 工具效率、画像推荐与写工具扩展（待合并 `main`）

- **工具效率与指标**：`AiToolSupport` 新增 `flashmall.ai.tool.calls`（按工具/类型/结果）、`flashmall.ai.tool.latency` 指标与 `readCached` 单轮读缓存；`list_categories`、`get_user_profile` 同一轮重复调用命中缓存（`flashmall.ai.tool.cache`），不跨轮缓存避免数据陈旧。
- **画像推荐**：新增只读工具 `recommend_products(keyword?, limit?)`，自动应用画像的偏好分类/预算区间/品牌匹配在售商品并返回 `recommendReason`（画像为空按销量推荐）；系统提示词与 Mock 工具链同步。
- **更多写工具（7→9）**：新增 `cancel_order(orderId)` 取消本人待支付订单（复用 `OrderCancellationService.cancelByUser`，幂等）与 `confirm_receipt(orderId, subOrderId)` 确认本人店铺已发货子单收货（复用 `OrderService.confirmSubOrder`）；两者均加入 `WRITE_TOOLS` ASK 确认与预览卡片（`CANCEL_ORDER`/`CONFIRM_RECEIPT`），`get_order_detail.subOrders[]` 增加 `subOrderId`，`AiChatService` 增加对应工具状态文案。
- **验证**：`AiCustomerServiceIntegrationTest` 8 个用例通过（新增 `aiRecommendProfileCancelAndConfirmReceiptWork` 覆盖画像推荐、取消待支付订单确认与状态取消、确认收货确认与父/子单 `COMPLETED`）；后端编译与相关测试通过；本次无前端页面改动。

## 2026-12-29 `ai-service` P1 RAG 质量与知识库管理二期（V28，待合并 `main`）

- **混合检索 + Rerank + 查询改写**：`AiKnowledgeSearchService` 改为向量（0.7）+ 关键词（0.3）混合打分，关键词分由查询片段覆盖度与短语命中构成，向量 ≥ `minScore` 或关键词 ≥ 0.35 即可入选；Embedding 调用异常自动降级关键词检索。检索后按标题覆盖度与短语命中做本地 Rerank；新增 `AiQueryRewriter` 去除礼貌前缀/语气词并扩展售后、物流、积分、优惠券等同义表达，原始查询仍用于向量化。
- **检索日志（V28）**：Flyway V28 新增 `ai_knowledge_retrieval_logs` 记录原始查询、改写后查询、过滤条件、命中数、最高分、耗时、Embedding Provider/模型与命中摘要 JSON（日志写入失败不影响检索）。
- **评估集**：新增 `backend/flashmall-app/src/main/resources/ai/retrieval-eval.json`（8 条 FAQ/售后规则用例）与 `AiKnowledgeEvalService`；本地 E2E mock + 混合检索评估 **8/8 通过**，支持通过管理接口/页面随时运行。
- **知识库管理二期**：管理员新增 `/api/admin/ai/knowledge/docs`（列表/详情/新建/更新/启停/删除）、`POST /reindex`、`GET /logs`、`GET /eval`，新增 `/admin/ai-knowledge` 页面（筛选、编辑、重建索引、检索评估与日志弹窗）；卖家新增 `GET/PUT /api/seller/ai/knowledge/rule` 与 `/seller/ai-rule` 页面选择本店优先使用的平台售后规则模板；保留 SQL 维护方式。
- **验证**：后端 `AiCustomerServiceIntegrationTest` 7 个用例通过（新增混合检索/日志/评估、知识库管理 CRUD/权限/卖家规则选择 2 个）；`AiKnowledgeUnitTest`、`AiQueryRewriterTest`（规则改写与关键词评分）通过；`pnpm build` 通过；Playwright Edge 全量 **21 个**用例通过（新增管理员知识库维护、卖家规则选择 2 个）；分支全量后端最终复跑 **73 个**测试通过（0 失败）。

## 2026-12-29 `ai-service` P0 体验优化（待合并 `main`）

- **分支**：从 `main`（`2897ff4`，已含云端部署与 nginx SSE 文档）创建 `ai-service`，后续优化均在该分支提交，不直接在 `main`/云端变更。
- **P0-1 Markdown 安全渲染**：新增 `frontend/src/utils/markdown.ts`（`marked` + `dompurify`），AI 回复支持标题/列表/表格/引用/行内代码与代码块、加粗与链接；白名单过滤脚本/内联样式，外链强制 `target="_blank" rel="noopener noreferrer"`；`MockAiServer` 画像回复加入 Markdown 加粗并在 E2E 断言 `<strong>` 渲染与复制按钮。
- **P0-2 SSE 稳定与收尾**：`AiSseSink` 每 15 秒发送 `:keepalive` 注释心跳并在发送失败/心跳失败时触发断连回调；`AiChatService` 流式空闲超时默认 45 秒（`AI_STREAM_IDLE_TIMEOUT` 可配），`AiAgentConfig` 模型调用 `ExecutionConfig` 超时 45 秒、最多 2 次尝试；超时/模型错误统一走 `fallback + message_end` 并记录 `STREAM_TIMEOUT`/`PROVIDER_ERROR`，客户端断开统一取消订阅、保存已生成片段并结束 trace；`GlobalExceptionHandler` 对 `AsyncRequestNotUsableException`/`AsyncRequestTimeoutException` 仅 debug 记录且统一错误响应 `application/json`，移除 AI SSE 接口的 `produces=text/event-stream` 避免校验错误 contentType 冲突；`AiCustomerServiceIntegrationTest` 新增空消息 + `Accept: text/event-stream` 返回 400 JSON 的断言与 `message_end.elapsedMs` 断言。
- **P0-3 会话体验**：新增停止生成（发送中显示「停止」按钮并中止请求）、复制、重新生成/失败重试（仅最新回复显示）、消息耗时（后端持久化 `metadata.elapsedMs` 并随 `message_end` 下发，历史会话可恢复）、来源提示「相关来源」标签、确认卡片倒计时（`剩余 m:ss`，到期自动隐藏按钮并显示已过期）、自动滚动暂停（用户上滑后不强制拉到底）与历史会话搜索。
- **验证**：后端 `mvn -B -ntp -Dtest=AiCustomerServiceIntegrationTest -Dsurefire.failIfNoSpecifiedTests=false test` 5 个用例通过、`mvn -B -ntp -DskipTests package` 通过（P0 首轮完整 68 个后端测试通过）；`pnpm build` 通过；Playwright Edge 全量 **19 个**用例通过（AI 用例覆盖 Markdown 加粗、复制/重新生成按钮、耗时、来源标签、确认卡片倒计时、历史搜索）。

## 2026-12-29 AI 能力合并部署（main `8234d6c`，云端 V24–V27）

- **合并与部署**：`feature/ai-customer-service` 已合并到 `main`（merge commit `8234d6c`）并推送 GitHub；2026-12-29 17:12–17:13 上传新 jar 与前端 dist（入口 `index-C2GB7QiE.js`），Flyway 自动执行 V24（AI 会话/动作/调用/AgentScope 状态）、V25–V26（知识库表与种子）、V27（用户画像表），当前云端 schema **v27**；健康检查 `UP`，systemd `active`。云端备份：旧 jar `flashmall-app.jar.bak-20261229171259`、旧 env `flashmall.env.bak-20261229171259`、数据库 `flashmall-db-bak-20261229171259.sql.gz`。
- **云端配置**：`/opt/flashmall/flashmall.env` 追加 `DEEPSEEK_API_KEY`、`AI_PROVIDER=deepseek`、`AI_FEATURE_ENABLED=true`、`AI_EMBEDDING_PROVIDER=bailian`、`AI_EMBEDDING_MODEL=text-embedding-v4`、`AI_EMBEDDING_DIMENSIONS=512`、`BAILIAN_BASE_URL`、`BAILIAN_API_KEY`、`BAILIAN_WORKSPACE_ID`、`BAILIAN_REGION`（密钥仅在云端 env，不输出/不入库）；`flashmall.env` 权限 600。
- **nginx SSE 修复**：发现普通 `/api/` 的 `proxy_read_timeout 15s` 会中断 DeepSeek 流式回答并触发 Broken pipe/AsyncRequestNotUsable 异常；已在 `/etc/nginx/conf.d/flashmall.conf` 新增独立 `location /api/ai/`（`proxy_read_timeout 180s`、`proxy_send_timeout 180s`、`proxy_buffering off`、`proxy_cache off`、`gzip off`，配置备份 `flashmall.conf.bak-20261229171455`），`nginx -t` 通过并 reload；该配置需同步到后续云端部署与文档。
- **云端验证**：Flyway v27；`ai_knowledge_docs` 10 篇、`ai_knowledge_chunks` 10 行全部 `bailian / text-embedding-v4`；在售商品仍为 53；静态入口 `index-C2GB7QiE.js` 与 `/assets/index-C2GB7QiE.js` 200；新注册云端冒烟用户 `v27_smoke_*`、`v27_chat_*` 验证 `/api/ai/config` 返回 enabled=true、游客 401、`GET/PUT/DELETE /api/ai/profile` 状态下发与清除、真实 DeepSeek + 百炼知识库对话「平台售后规则里七天无理由退货怎么规定？」经 nginx SSE 正常流式返回（`search_knowledge_base` 工具调用、`/orders?section=returns` 链接、无 fallback）；首次冒烟因 DeepSeek 上游瞬时 500/nginx 15s 超时失败，nginx 修复并重试后成功（失败详情仅作为流式稳定性优化依据，已记录到 ai-service 待办）。

## AI 用户画像方案 A（`feature/ai-customer-service`，2026-12-29，V27，待验收合并）

- **范围与原则**：用户选择先实现方案 A 结构化画像，随后明确画像保存在服务端即可，不在个人中心提供用户修改页面；AI 不自动推断或记录敏感信息；仅当前用户可读写自己的画像；手机号/地址不存明文，仅保存地址 ID，AI 工具返回脱敏展示（`138****8123`/前 8 位+`****`）。
- **数据库（V27）**：`ai_user_profiles`（`user_id` 主键、`preferred_categories`/`preferred_brands` JSON 字符串、`budget_min`/`budget_max` DECIMAL(10,2)、`preferred_specs`、`communication_style`（`CONCISE`/`BALANCED`/`DETAILED`，默认 `BALANCED`）、`after_sales_preference`、`preferred_address_id`、时间）；无记录返回默认空画像（`configured=false`）。
- **后端**：`com.flashmall.ai.profile` 新增 `AiUserProfile`/`AiUserProfileRequest`/`AiUserProfileView`/`AiUserProfileStore`/`AiUserProfileService`/`AiUserProfileController`/`AiProfileTools`；接口 `GET/PUT/DELETE /api/ai/profile`（仅 `USER`/`SELLER`，`ADMIN` 403，受 `AI_FEATURE_ENABLED` 控制）作为服务端维护接口；校验预算非负且最低≤最高、列表项数与长度、沟通风格枚举、收货地址归属；只读工具 `get_user_profile` 加入 `READ_TOOLS` 与 `Toolkit`，系统提示词要求商品推荐/个性化建议/询问偏好时读取画像并按沟通风格调整表达；`MockAiServer` 增加偏好关键词触发 `get_user_profile` 用于本地 E2E。
- **前端**：按用户要求**不在个人中心提供修改入口**（已移除 `/account/ai-profile` 页面、路由、侧边栏入口及前端 profile API 封装）；AI 悬浮窗仍通过 `get_user_profile` 读取服务端画像。
- **验证**：`AiCustomerServiceIntegrationTest.userProfileCrudAndMockAgentToolWork` 覆盖默认空画像、保存与脱敏地址返回、预算/风格/地址校验、管理员 403、mock Agent 调用 `get_user_profile` 与 `ai_tool_calls` 审计、清除；Playwright AI 用例 4 个通过（画像用例验证个人中心无「AI 偏好」入口、服务端 API 保存画像后 AI 客服可读取）；本地真实 DeepSeek 已验证调用 `get_user_profile` 读取画像（测试后已清除演示账号画像）。
- **后续**：方案 B 长期记忆片段、AI 确认后更新画像、画像查看/导出的更细粒度隐私控制留待后续；合并 `main` 与云端部署仍待用户验收确认。

## AI 知识库 RAG 第一阶段（`feature/ai-customer-service`，2026-12-29，V25–V26，待验收合并）

- **范围（用户确认）**：平台 FAQ、平台多份售后规则模板（供商家后续选择）、商品说明（一个商品可关联多份文档）；存储走方案 A（MySQL 文档/分块/向量）；首版使用 E2E mock 假向量，后续再接真实 Embedding API；知识管理首版只通过 SQL 录入，不做管理后台。
- **数据库（V25–V26）**：`ai_knowledge_docs`（文档类型/归属/店铺/商品/标题/内容/来源链接/模板标记/状态/版本/已索引版本）、`ai_knowledge_chunks`（分块、embedding JSON、向量供应方与模型、token 数，随文档外键级联删除）、`ai_shop_rule_selections`（预留店铺选择售后规则模板）；V26 种子 SQL 写入 2 篇平台 FAQ、3 份售后规则模板（七天无理由/生鲜定制/数码家电质保）及已有在售前 5 个商品的说明文档。
- **实现**：`com.flashmall.ai.knowledge` 新增 `AiKnowledgeProperties`（`flashmall.ai.knowledge.*`）、`AiEmbeddingProvider`/`MockAiEmbeddingProvider`/`AiEmbeddingResolver`、`AiKnowledgeChunker`、`AiKnowledgeStore`、`AiKnowledgeIndexer`、`AiKnowledgeSearchService`、`AiKnowledgeTools`；应用启动与每次检索前增量索引 `indexed_version < version` 的启用文档，标题+分块生成 512 维确定性假向量；`search_knowledge_base` 只读工具支持 `docType`/`productId`/`shopId` 过滤与余弦相似度阈值，商品说明仅返回在售商品，售后规则模板支持店铺选择过滤，返回片段与来源链接并加入回答链接去重；`AiAgentConfig` 注册工具与权限 ALLOW，系统提示词补充知识库使用边界；`MockAiServer` 增加知识库关键词分支与结果回答用于本地 E2E。
- **验证**：新增 `AiKnowledgeUnitTest`（假向量确定性/归一化与分块长度）与 `AiCustomerServiceIntegrationTest.knowledgeBaseSearchAndMockAgentToolWork`（平台 FAQ 检索、售后模板选择过滤、无结果返回空、SQL 插入商品说明与版本重建、下架商品隐藏、mock Agent 完整工具调用与 `ai_tool_calls` 审计）；`docs/configuration.md` 已补充 V25/V26 与 `AI_KNOWLEDGE_*`/`AI_EMBEDDING_*` 配置说明；后端全量 **68 个**测试通过，Playwright **19 个**用例通过（AI 用例增加知识库检索、刷新恢复与画像断言），本地真实 DeepSeek 已验证调用 `search_knowledge_base` 返回售后规则内容与 `/orders?section=returns` 来源链接（API Key 仅保存在被 `.gitignore` 忽略的 `backend/.env.local`，未入库/未推送）。
- **真实百炼 Embedding 接入（2026-12-29）**：已运行用户提供的百炼 CLI 引导命令（禁用遥测 `DO_NOT_TRACK=1`，凭据写入用户目录 `~/.bailian/config.json`，未入库）；新增 `BailianEmbeddingProvider`（OpenAI 兼容 `/embeddings`，工作空间地址 `https://ws-p98lvrftntftfceb.cn-beijing.maas.aliyuncs.com/compatible-mode/v1`，模型 `text-embedding-v4`，512 维，超时 20s，失败统一返回“知识库检索暂不可用，请稍后再试”且不泄露密钥/供应商细节）；本地 `.env.local`（已被 `.gitignore` 忽略）新增 `AI_EMBEDDING_PROVIDER=bailian`、`BAILIAN_BASE_URL`、`BAILIAN_API_KEY`、`BAILIAN_WORKSPACE_ID`、`BAILIAN_REGION` 等变量；索引任务改为检测分块 provider/model 不一致时自动重建，重启后 10 篇知识文档已全部用百炼 v4 重建（`ai_knowledge_chunks` 10 行均为 `bailian/text-embedding-v4`）；真实 DeepSeek + 百炼语义检索验证：提问“我买的生鲜食品坏了怎么售后？”正确命中“生鲜与定制商品售后规则模板”并返回 `/orders?section=returns` 链接；Bailian Provider 增补后 AI 定向测试（`AiKnowledgeUnitTest` 与 `AiCustomerServiceIntegrationTest#knowledgeBaseSearchAndMockAgentToolWork`）2 个用例复跑通过。
- **未完成/后续**：卖家上传商品说明与选择售后规则模板接口/页面、后台知识管理页面、知识库 retrieval 日志与评估指标（当前已有 `ai_tool_calls` 工具调用记录）；合并 `main` 与云端部署仍待用户验收确认（云端需把 `BAILIAN_API_KEY`、`BAILIAN_BASE_URL` 等配置加入 `/opt/flashmall/flashmall.env`，不提交到仓库）。

## AI 客服（`feature/ai-customer-service`，2026-12-29，V24，待验收合并）

- **分支与范围**：全部开发在 `feature/ai-customer-service`，不修改 `main`、不部署云端、不执行云端迁移。用户确认的方案：AgentScope Java 2.0.5 + DeepSeek（`OpenAIChatModel` + `DeepSeekFormatter`，自建 `AiModelProvider` SPI + `AiModelResolver`，配置走 yml + 环境变量）；仅商城前台且仅登录 `USER`/`SELLER` 可见悬浮客服窗（`ADMIN` 403、游客不显示），欢迎语介绍能力且无快捷按钮；只读工具覆盖商品/分类/店铺、订单物流、售后、积分、优惠券、收藏、收货地址，全部仅查当前用户、手机号/地址脱敏、库存仅有货/缺货、不返回销量等内部数字；后端按查询结果生成去重站内链接（最多 5 个）。
- **写操作与确认**：首版 7 个写工具 `add_to_cart`、`update_cart_item`、`remove_cart_item`、`claim_coupon`、`set_favorite`、`checkin_points`、`create_order`；AgentScope Permission `ASK` + `ConfirmResult` 恢复，仅确认卡片按钮确认/取消（不支持文本“确认”直接执行），批量全部确认/全部取消（按工具记录批量进度聚合结果，全部完成才标记 `EXECUTED`）；每次确认重新校验、事务 + 幂等键防重复；TTL 默认 5 分钟、`@Scheduled` 默认 30 秒扫描过期；`create_order` 首版仅单店铺、自动选择最优可用优惠券、只生成 `PENDING_PAYMENT` 订单，支付由用户手动完成；失败统一兜底不暴露模型/供应商/HTTP 异常。
- **数据与会话**：Flyway V24 新增 `ai_conversations`、`ai_messages`、`ai_pending_actions`、`ai_tool_calls`、`ai_model_calls`、`agentscope_sessions`；会话历史列表/查看/继续/重命名/物理删除，删除级联清理 5 张 AI 表与 AgentScope 状态；`ai_messages` 保留完整历史；上下文达到轮次阈值且估算 token 达窗口 1/2 时先替换最早工具结果为占位符，仍超目标阈值再调用 DeepSeek 生成摘要，保留最近轮次与待确认动作；输入上限 1000 字、输出 800 token、最多 6 轮工具；限流 10 次/分钟、200 次/天；总开关 `AI_FEATURE_ENABLED`（兼容 `AI_ENABLED`）。
- **前端**：`api/ai.ts` + `utils/sse.ts` + `stores/ai.ts` + `components/ai/AiChatWidget.vue`/`AiActionCard.vue`，挂载在 `StoreLayout.vue`（仅 `auth.isLoggedIn && auth.isBuyer`）；流式文本、工具状态、跳转链接、确认卡片状态（待确认/处理中/已执行/已取消/已过期/失败）、历史会话内联重命名/删除、错误提示与 390px 全屏适配；按用户 ID 在 `localStorage` 记录最近会话号，刷新页面/重新打开 AI 客服时自动恢复上次关闭时的对话，点击“新对话”或删除当前会话时清除记录（会话不存在/无权时静默回退欢迎语）；Playwright AI 用例增加刷新页面后恢复上次对话断言。
- **测试与验证**：`AiCustomerServiceIntegrationTest` 5 用例（只读查询+脱敏+链接、写操作确认/重复确认幂等/拒绝、AI 下单待支付、模型失败统一兜底、会话重命名/消息/硬删除级联含 AgentScope 状态、权限边界；7 个写工具与批量确认/拒绝、过期确认（手动+定时扫描）、执行失败回滚、AI 下单自动应用最优券；限流与 1000 字输入上限；知识库检索与 Agent 工具调用；用户画像 CRUD/脱敏/校验/Agent 读取）；`AiCompactionIntegrationTest` 验证上下文摘要调用、AgentScope 状态含摘要且完整 `ai_messages` 保留；`AiContextCompactionMiddlewareTest` 验证工具结果先替换占位符；`AiKnowledgeUnitTest` 验证假向量与分块；本地 `e2e` Profile 使用随机端口 `MockAiServer`（`provider=mock`）；后端全量 68 测试通过、`pnpm build` 通过（入口 `index-CnyANhgL.js`）、Playwright 19 用例通过（含 AI 悬浮窗 4 用例：游客/管理员隐藏、查询/知识库/刷新恢复/确认/取消/历史重命名与物理删除、AI 偏好画像维护与读取、390px 全屏无溢出）。
- **未完成/阻塞**：真实 DeepSeek 调用已在本地通过 `DEEPSEEK_API_KEY` 验证、真实百炼 `text-embedding-v4` Embedding 已接入并验证（密钥放本地被忽略的 `backend/.env.local`，不入库/不推送）；卖家上传商品说明/选择售后规则模板与后台知识管理页面留待后续；Langfuse 部署方式待用户后续决定，当前只有 `traceId` + OpenTelemetry Span + Prometheus 指标；合并 `main`、云端部署、云端 env 配置与执行云端 V24–V27 迁移需用户验收确认后进行。

## 基础能力补齐方案 A（2026-12-29）

- **范围**：用户确认补充方案 A：① 正向发货物流（卖家填写物流公司+物流单号，买家/卖家/管理员订单展示）；② 发货后自动确认收货（默认 7 天，可配置/可关闭）；③ 忘记密码/手机号验证码重置密码。
- **数据库（Flyway V23）**：`order_sub_orders` 新增 `logistics_company`、`logistics_no`（`VARCHAR(100) NOT NULL DEFAULT ''`），历史已发货订单物流为空仍正常展示与确认收货；找回密码复用 Redis，不需要新表。
- **后端**：
  - 物流：`ShipOrderRequest`（`logisticsCompany`、`logisticsNo`，@NotBlank 且 ≤100 字）；`POST /api/seller/orders/{id}/ship` 请求体可选（省略兼容旧调用，提供时校验并 trim 保存）；`OrderSubOrder`/`SellerOrderView`/`OrderSubOrderView` 增加物流字段并由 `OrderQueryService`、`SellerOrderService` 返回；发货通知 `notifySubOrderShipped` 内容携带「物流：公司 单号」。
  - 自动确认：`OrderAutoConfirmProperties`（`flashmall.order.auto-confirm-enabled/auto-confirm-timeout/auto-confirm-fixed-delay-ms/auto-confirm-initial-delay-ms`，默认启用/7 天/10 分钟/60 秒），`OrderAutoConfirmScheduler` 定时调用 `OrderAutoConfirmService.autoConfirmOverdueSubOrders(cutoff)`：`OrderSubOrderMapper.selectShippedBefore` 每批 100 条，逐单走 `OrderService.autoConfirmSubOrder` 事务条件更新 `SHIPPED → COMPLETED`（写 `receivedAt/completedAt`）并 `syncParentStatus`，父订单完成时通知 `ORDER_COMPLETED`；E2E Profile 关闭该任务。
  - 找回密码：`SmsCodeService` 增加独立键 `flashmall:auth:sms:reset:code:{phone}` 与独立冷却键，`sendPasswordResetCode` 校验手机号已注册（404「该手机号尚未注册，请核对手机号或先注册账号」），`verifyPasswordResetCode` 校验后立即删除；`AuthService.resetPassword` 校验新密码不能与原密码相同（先于验证码消耗）后更新密码哈希与 `updated_at`；`POST /api/auth/password-reset/sms-code` 与 `/api/auth/password-reset` 加入 `SecurityConfig` permitAll 与 `RateLimitFilter` 认证限流桶。
- **前端**：`LoginView` 增加「忘记密码？」入口；新增 `/forgot-password` `ForgotPasswordView`（手机号、验证码+60 秒倒计时+演示码提示、新密码、确认新密码，成功后跳转登录并预填手机号）；`SellerOrdersView` 发货改为弹窗必填物流公司/物流单号并在表格展示物流；`OrderDetailView`/`OrderListView`/`AdminOrdersView` 展示物流信息；`api/seller.ts`/`api/auth.ts` 与类型同步。
- **本地验证**：定向 `CoreApiIntegrationTest,TradeApiIntegrationTest` 16 个测试通过（1:53）；全量 `mvn -B -ntp test` **60 个测试全部通过**（`Tests run: 60, Failures: 0, Errors: 0`，`BUILD SUCCESS`，4:47）；`pnpm build` 通过（入口 `index-fgAig6vK.js`）；本地后端 `--spring.profiles.active=e2e` 启动日志确认 V23 `23 - order shipping logistics` 迁移成功；`pnpm test:e2e` **15 个用例全部通过**（1.0m），新增 `account-recovery.spec.ts`（登录页忘记密码→获取验证码→重置→新密码登录、旧密码 401、390px 无溢出），并更新 `seller-orders.spec.ts`（发货弹窗填写物流与 API/页面断言）与 `returns.spec.ts`（发货带物流、买家订单详情展示物流）。
- **云端部署**：2026-12-29 13:03:10 部署（旧 jar 备份 `/opt/flashmall/flashmall-app.jar.bak-20261229130310`）；Flyway V23 于 13:03:16 成功应用（`23 - order shipping logistics`，当前 v23）；systemd `active`、健康 `UP`、前端入口 `index-fgAig6vK.js`。
- **云端冒烟**：新买家 `v23_smoke_my88qm7c` 验证找回密码：未注册手机号取码 404、已注册取码返回 `111111`、错误验证码 400、与原密码相同 400、重置成功、旧密码登录 401、新密码登录成功、验证码复用 400；`seller2`（店铺 6）用商品 45（¥129）下单支付（订单 17/子单 41），发货缺物流单号/物流公司分别 400「请填写物流单号」「请填写物流公司」，填写「顺丰速运 SFV23my88ql3y」发货成功；卖家列表、买家订单详情、管理员订单详情均返回物流字段，买家 `ORDER_SHIPPED` 通知内容含物流且链接 `/orders/17`；省略 body 重复发货幂等且保留原物流；目录 53 在售商品/6 活动券/8 店铺不变，入口脚本及 `/forgot-password`、`/login`、`/seller/orders`、`/orders` SPA 路由 200。自动确认收货云端验证：将子单 41 的 `shipped_at` 调至 8 天前后，应用启动 60 秒首轮任务于 13:04:20 日志输出 `Auto confirmed 1 overdue shipped sub-order(s)`，订单 17 与子单 41 均为 `COMPLETED`（`receivedAt/completedAt=2026-12-29T13:04:20.381`），买家收到 `ORDER_COMPLETED` 通知且原物流单号保留。

## 售后与工程优化包（2026-12-29）

- **范围**：按用户要求依次完成四类优化：① 售后模块补齐（未发货仅退款、卖家/管理员订单退款与净额/退款率、店铺退货地址与可配置退货原因、管理员售后店铺筛选）；② 售后体验（待审核超时自动关闭、寄回超时自动确认收货、买家售后详情处理进度时间线、凭证图片上传、390px 窄屏检查）；③ 工程质量（后端测试并行提速、E2E 与认证限流解耦、看板退货指标与近 7 日退款趋势、下单 MQ Outbox 重试与死信补偿）；④ 权限边界（买家售后/上传接口仅 `USER/SELLER`、买家售后通知跳转 `/orders?section=returns`）。
- **数据库（Flyway V21–V22）**：V21 `order_returns` 新增 `return_type`（默认 `RETURN_REFUND`）、`return_address`、`auto_closed`、`evidence_images`；`shops` 新增 `return_address`；新增 `return_reasons` 并初始化 6 个默认原因（商品质量问题/商品与描述不符/收到商品损坏/拍错多拍不想要/尺寸规格不合适/其他原因）。V22 新增 `order_outbox`（`order_no` 唯一、`payload`、`status`、`attempts`、`next_retry_at`、`last_error`、`sent_at`，索引 `(status,next_retry_at)`）。本地启动日志确认 `21 - return enhancements`、`22 - create order outbox` 成功。
- **后端**：
  - 售后：`ApplyReturnRequest` 支持 `returnType` 与最多 3 张 `evidenceImages`；`REFUND_ONLY` 仅未发货 `PAID` 子单可申请，卖家同意在同一事务内直接退款并置 `COMPLETED`（已发货时同意 409「订单已发货，无法继续仅退款，请拒绝后由买家申请退货退款」），仅退款调用 ship 返回 409；发货单全部商品数量退完时子单置 `CANCELLED` 并同步父订单 `CANCELLED`（`cancelReason=订单商品已全部退款`），部分退款后仍可发剩余数量（`SellerOrderService.ship` 拒绝已全额退款发货单 409「该发货单已全额退款，无需发货」）；原因从 `return_reasons` 启用项校验并快照文字，退货退款申请快照店铺退货地址；`ReturnTimeoutScheduler` 默认每 10 分钟扫描（启动后 60 秒首跑）：待审核超过 7 天自动关闭并置 `autoClosed=true` 通知 `RETURN_AUTO_CLOSED`，待商家收货超过 7 天自动确认收货并完成退款（`RETURN_*` 可配置）。
  - 上传与原因：`POST /api/uploads/returns`（仅 `USER`/`SELLER`，JPG/PNG/WEBP/GIF ≤5MB）保存到 `${UPLOAD_DIR}/evidence/{uuid}.{ext}` 并通过 `/api/uploads/evidence/**` 公开读取；`GET /api/returns/reasons` 公开启用原因；管理员 `/api/admin/return-reasons` 新增/编辑/启停原因（label 唯一 `return_reasons.label`）。卖家 `GET/PUT /api/seller/shop` 维护退货地址（≤255 字）。
  - 统计与看板：`SellerOrderView` 增加 `refundedAmount/netAmount` 与商品项 `refundedQuantity/shippableQuantity`，`SellerOrderStatsView` 改为扣除退款后的净销售额并增加 `refundAmount/refundRate`；`AdminDashboardService` 增加 `todayReturnApplications/pendingReturns/completedReturns/totalRefundAmount/todayRefundAmount/returnRate/refundTrend[]`。
  - Outbox：`OrderSubmissionService` 先写 `order_outbox(PENDING)` 再立即尝试发布（`SENDING → SENT`），失败由 `OrderOutboxDispatcher` 每 5 秒扫描按指数退避重试；超过最大次数（默认 10）置 `DEAD` 并补偿 Redis 库存、释放券/秒杀名额、标记受理失败「下单服务繁忙，请稍后重新下单」并释放幂等键；`SENDING` 超时 300 秒恢复 `PENDING`；`StaleReservationReconciler` 跳过仍有 `PENDING/SENDING` outbox 的订单号；新增指标 `flashmall.order.outbox{result}`、`flashmall.returns.events{action,type}`、`flashmall.returns.refunded_amount{type}`。
  - 权限：`SecurityConfig` 将 `/api/returns/**`、`/api/uploads/returns` 与买家申请接口收紧为 `USER/SELLER`（管理员访问 `/api/returns` 403），`GET /api/returns/reasons` 与 `GET /api/uploads/evidence/**` 公开；买家售后通知链接改为 `/orders?section=returns`。
- **前端**：`OrderDetailView` 增加未发货「申请仅退款」/已发货「申请退货」弹窗（启用原因下拉、说明、最多 3 张凭证上传）、已退与退款标记；`OrderListView` 售后记录支持类型/退货地址/凭证缩略图/自动关闭标记及「查看详情」处理进度时间线抽屉；`SellerReturnsView` 增加退货地址设置与仅退款「同意退款」、凭证/地址/时间线详情；`AdminReturnsView` 增加店铺筛选、退货原因配置弹窗、类型/凭证/自动关闭展示；`AdminDashboardView` 增加售后与退款趋势面板；`SellerOrdersView`/`AdminOrdersView` 展示退款、净额/退款率、已退/待发数量；`NotificationsView` 支持自动关闭通知；补充窄屏样式使 `/orders?section=returns`、`/seller/returns`、`/admin/returns` 在 390px 无页面级横向溢出。
- **测试与构建**：Maven Surefire 配置 `forkCount=4, reuseForks=true`（`-Dtest.forkCount=1` 可单线程）；`application-e2e.yml` 在 `e2e` Profile 将认证/下单限流提至 1000 次/分钟并关闭对账/售后超时任务。全量 `mvn -B -ntp test`：**58 个测试通过**（`Tests run: 58, Failures: 0, Errors: 0`，`BUILD SUCCESS`，总耗时 3:59；`OrderReturnIntegrationTest` 5 用例、`OrderOutboxIntegrationTest` 1 用例含重试投递与死信补偿）。`pnpm build` 通过（入口 `index-408N593r.js`）。本地后端 `--spring.profiles.active=e2e` 下 `pnpm test:e2e`：**14 个用例全部通过**（47.3s；新增仅退款 E2E 首轮因占位符文案误写「商品问题描述」及固定卖家账号前缀过长失败，修正后两次 returns 用例 2/2 通过并全量 14/14 通过；390px 溢出断言覆盖用户售后列表、卖家售后页与管理员售后页）。
- **云端部署**：2026-12-29 11:42:18 部署（旧 jar 备份 `/opt/flashmall/flashmall-app.jar.bak-20261229114218`）；创建 `/opt/flashmall/uploads/evidence` 并在 `/opt/flashmall/flashmall.env` 增加 `UPLOAD_DIR=/opt/flashmall/uploads`；Flyway 于 11:42:24–25 成功应用 V21/V22（当前 v22）；systemd `active`、健康 `UP`、前端入口 `index-408N593r.js`。
- **云端冒烟**：新买家 `v22_smoke_my85ud99`；默认 6 个退货原因可读，管理员新增原因 id=7 后停用且公开列表不可见；卖家 `seller2`（店铺 id=6）保存退货地址成功；上传 PNG 凭证返回 `/api/uploads/evidence/b4b1029b42634be7b2086755a6b2548d.png` 且 GET 200；购买店铺 6 商品 45（¥129，初始库存 88/销量 2）支付后下单返 129 积分，申请未发货仅退款（带凭证）→ 对仅退款单调用 ship 409 → 卖家同意直接完成，子单与父订单 `CANCELLED`（`cancelReason=订单商品已全部退款`）、订单 `refundedAmount=129`、商品项 `refundedQuantity=1/returnableQuantity=0`、库存/销量/积分复原（积分扣回 129、余额 0）、对已全额退款发货单发货 409「该发货单已全额退款，无需发货」；新建已发货订单 id=16 申请退货退款快照店铺退货地址，卖家拒绝后买家撤销 409；卖家售后查询含凭证、统计返回 `refundAmount/refundRate` 且累计退款≥129；管理员按 `shopId=6` 筛选命中且详情含 `returnType=REFUND_ONLY/evidenceImages/returnAddress=''`，管理员访问 `/api/returns` 与调用卖家拒绝 403、其他买家访问该售后 404；看板 `totalRefundAmount=377`、`todayRefundAmount=129`、`completedReturns=3`、`returnRate=13.33`、`refundTrend` 7 天；买家通知含 `RETURN_COMPLETED` 且 `link=/orders?section=returns`，卖家通知含 `RETURN_APPLIED`；`/actuator/prometheus` 含 `flashmall_order_outbox_total{result="sent"}` >0 与 `flashmall_returns_events_total`；53 在售商品/6 活动券/8 店铺不变；入口脚本 `/assets/index-408N593r.js` 与 `/seller/returns`、`/admin/returns`、`/orders`、`/notifications` 均 200。

## 退货退款模块（2026-12-28）

- **需求与方案**：用户要求“开发退货模块吧，每个商家后台管理退货处理”。确认采用**标准退货退款流程**：买家按订单项+数量申请退货 → 卖家审核同意/拒绝 → 买家填写退货物流 → 卖家确认收货模拟退款；按**商品实付**退款并联动库存/销量/积分；每商家仅管理本店退货，管理员后台只读；模拟退款、无图片上传、预设原因+文字说明。
- **数据库（Flyway V20）**：`orders`/`order_sub_orders` 新增 `refunded_amount`，`order_items` 新增 `refunded_quantity`；新增 `order_returns`（退货单号唯一、订单/子单/店铺/买家/订单项/商品快照、数量、退款金额、六状态、原因/说明/拒绝原因、退货物流、扣回积分与审核/拒绝/寄回/完成/取消时间，索引用户/店铺状态/订单/订单项，CHECK 数量/金额/积分约束）。本地 V20 已执行成功（`20 - create order returns`）。
- **后端（`com.flashmall.aftersale`）**：`OrderReturnService` 实现买家申请/分页（状态筛选）/详情/撤销/填写退货物流，卖家分店分页（状态+关键字）/详情/同意/拒绝/确认收货退款，管理员全平台只读分页（状态/店铺/关键字）/详情；申请/确认收货按 `orders → order_items → order_returns` 行锁串行化并使用 `FOR UPDATE` 当前读避免并发超退与跨商品并发退款的尾差/积分重复计算。退款金额=订单项小计-子单优惠按原价比例最大余数法分摊；部分数量=实付×数量/购买数量 HALF_UP 到分，退完剩余数量时取剩余未退实付校准尾差。完成退款更新订单/子单/订单项退款字段，回补 SKU 库存并同步 `inventory`/提交后 Redis、`sales_count` 回退不低于 0、刷新商品缓存版本；按原 `ORDER_REWARD` 返分×累计退款/订单实付向下取整计算累计应扣积分，扣除已记录 `points_deducted`，以当前余额封顶（不足扣至 0），写 `ORDER_REFUND` 流水（`biz_id=退货单 ID`），优惠券不返还；`OrderQueryService` 返回 `refundedAmount/refundedQuantity/returnableQuantity`；`NotificationService` 新增 `RETURN_APPLIED/APPROVED/REJECTED/SHIPPED/COMPLETED` 通知；`PointsService` 新增 `orderRewardPoints`、`deductOrderRefundPoints` 与 `ORDER_REFUND` 流水类型。接口见 `docs/api.md`。
- **前端**：`OrderDetailView` 展示订单已退款/子单已退金额、商品「已退 N 件/退货处理中」标记，提供「申请退货」弹窗（可退数量、预设原因、补充说明）与退货记录入口；`OrderListView` 新增「退货记录」分区（状态筛选、分页、撤销申请、填写退货物流弹窗、拒绝原因/退货物流/时间/已原路退回展示，支持 `?section=returns` 直达并修复首次进入未加载）；新增卖家后台 `/seller/returns`（`SellerReturnsView`：本店退货筛选/分页、同意/拒绝原因弹窗/确认收货退款、详情抽屉展示买家与收货信息/物流/扣回积分）；新增管理员后台 `/admin/returns`（`AdminReturnsView`：只读提示、状态/关键字筛选、分页、详情抽屉，无处理按钮）；`AdminLayout`/路由/通知类型与 `api/returns.ts` 接入。
- **本地验证**：`OrderReturnIntegrationTest` 3 个用例通过（完整生命周期+权限/通知/筛选、并发申请不超退、跨商品并发确认退款与积分一致）；`pnpm build` 通过（入口 `index-BEd7SnpK.js`）；`pnpm test:e2e` **13 个用例全部通过**（新增退货 E2E：买家订单详情申请→卖家后台同意→买家退货记录填物流→卖家确认收货退款→买家查看退款标记→管理员只读查看；`e2e/support.ts` 增加跨进程临时文件缓存管理员会话，避免 13 用例触发 60 次/分钟认证限流）。
- **全量回归与云端部署**：后端全量 `mvn -B -ntp test` **55 个测试通过**。2026-12-28 23:57:05 部署云端（旧 jar 备份 `flashmall-app.jar.bak-20261228235705`），Flyway V20 于 23:57:12 执行成功（`20 - create order returns`，当前 v20），systemd `active`、健康 `UP`、入口 `index-BEd7SnpK.js`（`returns-BYp1l2kq.js`、`SellerReturnsView-D5EU5b5-.js`、`AdminReturnsView-BRu2jjeS.js`、`OrderListView-BhE5hk7X.js`、`OrderDetailView-CbleZ1xb.js`）；随后对账指标 `flashmall_reconcile_runs_total{result="success"} 1.0`。云端冒烟通过：新买家 `v20_smoke_my7gni4b` 领取活动券 id=4「满100减10 全场可叠券」，购买店铺 6 商品 45（¥129，SKU 100）数量 2，订单 id=14 / `FM20261228235723937035305` 原价 258/优惠 10/实付 248；未发货申请 409、超可退数量 409；R1 待审核撤销幂等并释放可退数量、R2 卖家拒绝且跨店/越权 404/403、R3/R4 两次部分数量退货各退款 ¥124 并各扣回 124 积分（返分 248 全扣回，余额 0），累计订单/子单 `refundedAmount=248`、订单项 `refundedQuantity=2/returnableQuantity=0`，商品库存 88→86→88、销量 2→4→2，优惠券不返还，R1 取消/R2 拒绝/R3、R4 完成共 4 条退货记录、卖家/管理员按状态筛选与详情正常，买家与卖家退货通知类型齐全，跨店 `GET /api/seller/returns/{id}`/`approve`/`reject`/`receive` 404、买家/管理员访问卖家退货接口 403、管理员 `/api/admin/returns` 只读无处理入口；53 在售商品/6 活动券/8 店铺不变；入口脚本、退货相关分包与 `/orders?section=returns`、`/seller/returns`、`/admin/returns` 均 200。

## 卖家发货、淘式父子订单与按店铺选券（2026-12-28）

- **需求与方案**：用户要求顶部导航去掉「店铺」入口、商城订单改由卖家负责发货、管理员只管理积分兑换奖品发货；多店铺订单经选择采用**完整淘式父订单 + 独立子订单**（一次结算/合并支付，按店铺拆分发货单，各店铺独立发货、买家按店铺确认收货与评价，全部子单完成后父订单完成）。随后用户反馈购物车多商品无法为单个商品选券，确认淘宝按店铺订单选券，并选择**方案 1：按店铺分组选券**（每个店铺订单独立选择优惠券，优惠只计入本店子单）。
- **数据库（Flyway V19）**：新增 `order_sub_orders`（`order_id`、`sub_order_no VARCHAR(64)`、`shop_id/shop_name` 快照、`status`、`original_amount/discount_amount/total_amount`、`paid_at/shipped_at/received_at/completed_at/cancelled_at`，唯一 `(order_id, shop_id)` 与 `sub_order_no`，索引 `(shop_id, status)`）；`order_items.sub_order_id` 可空外键与索引。历史订单按商品当前所属店铺回填子单（父状态映射到子单，优惠按店铺金额比例回填）并回填 `order_items.sub_order_id`。不新增 V20，按店铺选券沿用 V19 表结构。
- **下单与卖家发货**：`OrderCreateItem` 消息携带 `shopId/shopName` 快照；`OrderPersistenceService` 按店铺拆分子单并写入 `order_items.sub_order_id`。`POST /api/seller/orders/{id}/ship` 仅本店铺 `PAID` 子单可发货（跨店/不存在 404「发货单不存在」，重复发货幂等），全部子单 `SHIPPED/COMPLETED` 时父订单变 `SHIPPED`（部分发货保持 `PAID`，前端展示「部分发货」）；`POST /api/orders/{orderId}/sub-orders/{subOrderId}/confirm` 按子单确认收货（`SHIPPED → COMPLETED`），全部子单完成后父订单 `COMPLETED`；取消/超时父订单与全部子单同步 `CANCELLED`；支付成功父订单与全部子单转 `PAID` 并通知各店铺卖家 `SELLER_ORDER_PAID`（卖家通知中心新增「新订单」类型），发货按子单通知买家；`ReviewService` 允许商品所属子单完成即评价；`OrderService.syncParentStatus` 统一同步父订单状态。
- **权限与后台**：`AdminOrderController.ship` 固定返回 403「商城订单由卖家负责发货，管理员仅管理积分兑换奖品发货」；管理员订单页改为只读并展示各店铺发货单/进度/金额；管理员看板取消「去发货」按钮（仅提示待卖家发货并可查看订单）；管理员积分兑换奖品发货 `POST /api/admin/points/redemptions/{id}/ship` 保持不变。管理员后台新建商品归入平台默认卖家店铺（`ShopService.requireDefaultSellerShop()`，取 `flashmall.seller.username` 对应店铺），避免出现无卖家可履约的订单。顶部导航移除「店铺」链接，保留 `/shops` 列表页与店铺主页。
- **按店铺选券（后端）**：`CheckoutCouponPreviewRequest` 与 `CreateOrderRequest` 新增 `shopCoupons[{shopId, userCouponIds[]}]`（旧 `selectedUserCouponIds` / `userCouponId(s)` 仅兼容单店铺订单，不能与 `shopCoupons` 同时提交；多店铺订单使用旧整单参数返回 400「多店铺订单请按店铺分别选择优惠券」）。`CouponService` 按商品所属店铺分组，在每店商品范围内独立评估适用范围/门槛/叠加（每店最多 3 张可叠加券、不可叠加券店内独占、每店独立封顶），拒绝同一张券跨店（400「同一张优惠券不能同时用于多个店铺订单，请重新选择」）；`SHOP` 券仅在所属店铺展示/生效，其他范围券可在适用店铺选用但一次结算仅用于一个店铺。预览返回 `shopGroups[]`（每店 `shopId/shopName/originalAmount/discountAmount/payableAmount/coupons[]/appliedCoupons[]/selectedUserCouponIds`）与带 `shopId/shopName` 的 `appliedCoupons`；`OrderCreateMessage` 新增 `shopDiscounts[{shopId, discountAmount}]`，`OrderPersistenceService` 直接写入各子单 `discount_amount`（旧消息回退按原价比例最大余数法分摊）。`CartItemView` 增加 `shopId/shopName` 供结算分组。
- **前端**：`OrderListView`/`OrderDetailView` 按店铺展示发货单、子单状态/金额/节点时间与逐店铺「确认收货」按钮（商品按子单完成态显示评价按钮，父订单部分发货显示「部分发货」）；`SellerOrdersView` 改为本店发货工作台（统计口径改为发货单/实收，展示买家收货人/电话/地址、状态与关键字筛选、已支付子单「发货」按钮与确认弹窗）；`AdminOrdersView` 移除发货操作、展示店铺发货进度列与发货单详情；`CheckoutView` 商品清单按店铺分组、每个店铺一个 `CheckoutCouponsPanel`（本店小计/已优惠/本店不使用优惠券），`useCheckoutCoupons` 改为按店铺选择映射、自动每店选最优券且跨店去重、阻止同券跨店并提示，摘要逐张展示「店铺 + 券名 + 抵扣」；提交携带 `shopCoupons`。
- **验证与部署**：定向后端测试 `TradeApiIntegrationTest` 7、`CouponIntegrationTest` 8 通过；后端全量 **52 个测试通过**；前端 `pnpm build` 通过（入口 `index-CRup7Zju.js`，`CheckoutView-CTSpqKD9.js`、`SellerOrdersView-MXPeCwC4.js`、`AdminOrdersView-8U0iNp9V.js`、`OrderListView-b8pMDxLt.js`、`OrderDetailView-BkWI22kv.js`）；Playwright **12 个用例通过**（新增多店铺按店选券用例、管理员订单只读用例；同步店铺订单发货用例）。2026-12-28 23:27:18 部署云端（旧 jar 备份 `flashmall-app.jar.bak-20261228232718`），Flyway V19 于 23:27:25–26 执行成功（`19 - create order sub orders`，当前 v19），systemd `active`、健康 `UP`、入口 `index-CRup7Zju.js`。云端冒烟通过：新买家 `v19_smoke_my7fllgm` 用 `shopCoupons` 按店选券，把满100减10全场可叠券（id=4）仅用于「潮流数码二店」商品 便携蓝牙音箱 Mini（129 元）→ 父订单优惠 10/实付 418，子单 `-S6` 优惠 10/实收 119、「居家生活馆」子单 `-S3`（亲肤磨毛四件套 299 元）优惠 0/实收 299；同一张券同时提交到两个店铺预览返回 400「同一张优惠券不能同时用于多个店铺订单，请重新选择」；卖家 A 发货后跨店卖家 B 发货返回 404「发货单不存在」、管理员 `POST /api/admin/orders/{id}/ship` 返回 403「商城订单由卖家负责发货，管理员仅管理积分兑换奖品发货」、买家/管理员访问 `/api/seller/orders` 403；部分发货时父订单保持 `PAID`，买家确认 A 子单后 A `COMPLETED` 父订单仍 `PAID`，B 发货后父订单 `SHIPPED`，买家确认 B 后父订单 `COMPLETED`；积分兑换实物奖励 id=2「积分兑换·桌面灵感便签盒」由管理员发货 `SHIPPED`、重复发货 409、买家确认 `RECEIVED`、重复确认 409（冒烟记录 id=9，奖励 id=2 当前库存余 1/已兑 4）；历史订单全部回填子单（后台订单 12 条、`missingSubOrders=0`，旧多店铺订单 id=10 已拆成 3 个子单）；53 商品/6 活动券/8 店铺不变；入口脚本、`CheckoutView`/`SellerOrdersView`/`AdminOrdersView`/`OrderListView`/`OrderDetailView` 分包与 `/checkout`、`/orders`、`/orders/12`、`/seller/orders`、`/admin/orders`、`/shops` 均 200。

## 四项体验与权限优化（2026-12-28）

- **领券中心同款券状态修复**：`CouponService.listCampaign` 与 `claim` 仅检查 `claim_token='CLAIM'` 的领取记录；积分兑换产生的同款券（`claim_token=NULL`）不再让领券中心误判「已领取」，用户可先积分兑换再从领券中心领取活动券，`POST /api/coupons/{id}/claim` 仍保持活动券每人每券限领 1 张（数据库唯一索引兜底）。`PointsIntegrationTest` 增加先积分兑换再领券流程断言（列表状态 `AVAILABLE` → 手工领取 → `CLAIMED`、持有 2 张、重复领取 409）。
- **积分实物兑换确认收货**：新增 `POST /api/points/redemptions/{id}/confirm`（仅本人、仅 `SHIPPED` 状态可确认一次），成功后状态变为 `RECEIVED`（已完成）；重复确认/非已发货 409，他人记录 404；管理端兑换记录状态筛选增加 `RECEIVED`。前端 `PointsView` 的「我的兑换」与 `OrderListView` 的「积分兑换」分区均展示状态「已完成」并提供「确认收货」按钮（确认弹窗、按钮 loading/disabled、成功后原地刷新）。`PointsIntegrationTest` 覆盖本人确认/他人 404/重复 409/后台 `RECEIVED` 筛选；E2E 新增 `points.spec.ts` 确认收货用例。
- **店铺列表与店内筛选**：`ShopPublicView` 增加 `productCount`（在售商品数），新增公开 `GET /api/shops?keyword=`（启用店铺，按在售商品数倒序、id 升序，`keyword` 匹配名称/简介，不泄露内部字段）；`ShopService`/`ShopController` 实现列表，详情同步返回 `productCount`；新增公开首页 `/shops`（`ShopListView`）并加入顶部导航「店铺」，支持搜索、空态/错误重试，点击进入店铺主页；`ShopHomeView` 新增分类筛选、店内关键词搜索、重置筛选；`SalesRankingView` 店铺名改为可点击进入店铺主页。`SellerApplicationIntegrationTest` 覆盖列表/`keyword`/`productCount`/分类过滤；E2E `shop-home.spec.ts` 覆盖店内搜索、空态重置、店铺列表与销量榜店铺链接。
- **卖家订单只读面板与经营统计**：新增 `SellerOrderService`/`SellerOrderController`：`GET /api/seller/orders?page=&size=&status=&keyword=` 仅返回包含本店商品的订单，`items` 仅含本店商品，返回 `orderNo/status/ownAmount/ownQuantity/节点时间`，**不返回买家收货信息**；`keyword` 匹配订单号或本店商品名称；`GET /api/seller/orders/stats` 返回全部/待支付/待发货/已发货/已完成/已取消订单数、累计销售额与今日销售额（按 `Asia/Shanghai` 支付时间，统计已支付/已发货/已完成订单的本店商品金额）。前端新增 `/seller/orders`（`SellerOrdersView`）与卖家后台菜单「店铺订单」，含 4 个统计卡、状态/关键字筛选、只读说明与订单表格。`TradeApiIntegrationTest` 新增跨店铺隔离、仅本店商品、无隐私字段、状态/关键字筛选、权限 403 与发货后统计更新测试。
- **验证与部署**：`PointsIntegrationTest` 7、`SellerApplicationIntegrationTest` 3、`CouponIntegrationTest` 8、`TradeApiIntegrationTest` 6 用例定向通过；后端全量 **51 个测试通过**；前端 `pnpm build` 通过（入口 `index-HLcCl6JL.js`）；Playwright E2E 新增确认收货与卖家订单面板用例，`pnpm test:e2e` **10 个用例通过**。2026-12-28 21:04 部署云端（旧 jar 备份 `flashmall-app.jar.bak-20261228210355`）：无新迁移（Flyway 当前 v18）、systemd `active`、健康 `UP`、前端入口 `index-HLcCl6JL.js`（`ShopListView-tkU1wE6b.js`、`ShopHomeView-DEfquejo.js`、`SellerOrdersView-CxxZkt72.js`、`PointsView-CPoeOESl.js`）。云端冒烟通过：新买家 `m28_smoke_30529470` 调账 300 后先积分兑换优惠券奖励（券 id=6）→ 领券中心券 6 仍为未领取/可领取 → 领取成功 → 持有 2 张同款未使用券；再积分兑换实物奖励（id=10）→ 后台发货 → 买家确认收货变为 `RECEIVED`，重复确认 409，后台 `RECEIVED` 筛选命中；`GET /api/shops` 返回 8 个启用店铺按在售数倒序（咖啡文创馆 12 件居首）、`keyword` 搜索正常、详情 `productCount` 与店铺商品 `total` 一致、店内关键词过滤仅返回本店；卖家 `seller_style`/`seller_book` 订单面板分别返回 1/3 单且样本订单无买家收货/账号字段，买家与管理员访问 `/api/seller/orders` 403；53 商品与 6 活动券不变；入口脚本、`ShopListView`/`ShopHomeView`/`SellerOrdersView`/`PointsView` 分包与 `/shops`、`/shops/6`、`/seller/orders`、`/account/points` 均 200。

## 积分兑换列表排序优化（2026-12-27）

- **需求**：用户要求将当前周期已达兑换上限的积分兑换商品排在积分兑换列表最后，方便优先看到仍可兑换的奖励。
- **实现**：仅调整后端 `PointsMallService.rewards` 排序：组装奖励视图后按 `limitReached` 稳定排序（`Comparator.comparing(PointsRewardView::limitReached)`，未达上限在前、已达上限在后，同组保持原 `sortOrder`/`id` 顺序）；前端兑换成功后重新加载奖励列表即可自动将被限次奖励排到末尾；无数据库迁移、无前端代码改动。
- **验证与部署**：`PointsIntegrationTest` 增加排序断言（7 个用例通过，此前全量 50 测试通过）。2026-12-27 22:43 仅更新后端 jar 部署云端（旧 jar 备份 `flashmall-app.jar.bak-20261227224317`）：无新迁移（Flyway 当前 v18）、systemd `active`、健康 `UP`、前端入口保持 `index-BCcUvpiH.js`。云端冒烟：当天已兑换过奖励 id=1 的买家 `m20_fix_20264146` 调用 `GET /api/points/rewards` 返回 10 个奖励，id=1 的 `limitReached=true` 且排在最后，其余 id=2..10（未达周期上限）保持原有 `sortOrder` 顺序在前。

## 云端新增演示商品与积分兑换奖励（2026-12-27）

- **操作方式**：仅通过线上现有卖家/管理员接口补充云端演示数据，无代码/迁移改动；所有商品复用 `frontend/public/demo-products/` 已上传的演示图片并立即上架；积分奖励复用现有活动券与新旧商品。
- **新增 10 个在售商品（ID 44–53，覆盖 5 个店铺，云端在售商品 43 → 53）**：
  - 潮流数码二店：id=44 开放式运动耳机 Pro（数码，¥299，库存 60，`earbuds-air.jpg`）、id=45 便携蓝牙音箱 Mini（数码，¥129，库存 90，`speaker.jpg`）
  - 居家生活馆：id=46 原木风桌面收纳盒（家居生活，¥59，库存 120，`desk-organizer.jpg`）、id=47 亲肤磨毛四件套 1.8m（家居生活，¥299，库存 35，`bedding.jpg`）
  - 咖啡文创馆：id=48 咖啡随行保温杯 420ml（家居生活，¥89，库存 100，`tumbler.jpg`）、id=49 《手绘旅行手账》（图书文创，¥49，库存 90，`notebook.jpg`）
  - 运动出行馆：id=50 轻薄防晒户外皮肤衣（服饰鞋包，¥199，库存 70，`outdoor-jacket.jpg`）、id=51 折叠便携瑜伽垫 6mm（服饰鞋包，¥109，库存 60，`yoga-mat.jpg`）
  - 慢生活杂货铺：id=52 无火藤条香薰 120ml（家居生活，¥89，库存 80，`candle.jpg`）、id=53 大容量不锈钢保温壶 1.5L（家居生活，¥139，库存 75，`tumbler.jpg`）
- **新增 8 个积分兑换奖励（ID 3–10，云端奖励 2 → 10）**：
  - 优惠券：id=3 积分兑换·满80减8图书文创券（券 5，50 积分/库存 20，每日限兑 1 次）、id=4 积分兑换·满120减20咖啡文创馆券（券 6，90 积分/库存 15，**每周限兑 1 次**）
  - 实物：id=5 积分兑换·复古牛皮手账本（商品 34，150 积分/库存 8，每日）、id=6 积分兑换·冷萃浓缩咖啡液 10 杯装（商品 32，200 积分/库存 6，每日）、id=7 积分兑换·316 不锈钢保温杯 500ml（商品 37，280 积分/库存 5，每日）、id=8 积分兑换·原木风桌面收纳盒（新商品 46，180 积分/库存 6，**每周限兑 1 次**）、id=9 积分兑换·无火藤条香薰 120ml（新商品 52，220 积分/库存 5，每日）、id=10 积分兑换·《手绘旅行手账》（新商品 49，140 积分/库存 10，**不限次数**）
- **验证**：公开商品接口 `total=53`，ID 44–53 详情均为 `ON_SALE`、分类/店铺/价格/库存正确且图片 URL 均 200；公开积分奖励 10 个、管理端奖励分页 10 条且 `targetName/imageUrl/period` 正确；活动券仍为 6 张；`buyer_demo` 当前积分余额 1139 可直接测试各奖励。

## 积分兑换同款优惠券多张与每日/每周限次（2026-12-27）

- **问题与需求**：用户反馈已有同款优惠券（无论是否使用）时积分兑换被「您已拥有该优惠券」拦截，且每个奖励只能终身兑换一次。要求允许积分兑换已有同款优惠券、可同时持有多张相同优惠券；取消每人终身限兑一次，改为可限定每日或每周次数。
- **根因**：`user_coupons` 存在唯一索引 `(user_id, coupon_id)`；`PointsMallService.redeem` 额外查询已拥有数量并拒绝；`points_rewards.per_user_limit` 按历史累计兑换次数校验（终身限兑）。
- **数据库（Flyway V18）**：`user_coupons` 删除旧唯一索引，新增 `claim_token VARCHAR(20) NULL`（历史行回填 `'CLAIM'`）并建立唯一索引 `(user_id, coupon_id, claim_token)`：领券中心固定 `CLAIM` 仍保证每人每券限领 1 张（Redis 之外 DB 兜底）；积分兑换 `claim_token=NULL`（MySQL 唯一索引允许多个 NULL）可生成多张独立用户券。`points_rewards` 新增 `limit_period`（`NONE`/`DAILY`/`WEEKLY`，默认 `DAILY`）及 CHECK 约束；`points_redemptions` 增加 `(user_id, reward_id, created_at)` 索引。
- **后端**：`PointsMallService.redeem` 移除已拥有优惠券预检与重复键拦截，直接创建新用户券；限兑改为按周期计数（锁账户后查询当前周期兑换数）：`DAILY` 按 `Asia/Shanghai` 当天 00:00 起、`WEEKLY` 按本周一 00:00 起，`NONE` 不限；次数用完分别返回 409「该奖励今日兑换次数已用完，请明天再来」「该奖励本周兑换次数已用完，请下周再来」；`GET /api/points/rewards` 返回 `limitPeriod`、`periodRedeemedCount`、`limitReached`（当前周期）。`PointsAdminService` 校验/保存 `limitPeriod`（空默认 `DAILY`，非法返回 400「请选择正确的兑换频率（不限制、每日或每周）」）；`CouponService.claim` 写入 `claimToken='CLAIM'`。
- **前端**：`PointsView` 奖励卡片展示「不限兑换次数」或「每日/每周限兑 N 次 · 今日/本周已兑 M 次」；`AdminPointsView` 奖励表单新增「兑换频率」（不限制/每日一次/多次/每周一次/多次）与「周期兑换次数」，列表列改为「限兑规则」。
- **验证与部署（本地）**：`PointsIntegrationTest` 增至 7 个用例（新增：先领券中心领 1 张后积分兑换同款 2 次，共持有 3 张未使用同款券；每日限次第 2 次 409 且把首次记录回拨 1 天后可再兑；每周限次第 2 次 409 且回拨 8 天后可再兑；非法频率 400）；`CouponIntegrationTest` 8 个用例通过；`UserCenterIntegrationTest` 3 个用例通过；后端全量 **50 个测试通过**；前端 `pnpm build` 通过（入口 `index-BCcUvpiH.js`）；`e2e/points.spec.ts` 增加先领同款券再积分兑换并验证持有 2 张、每日限次文案与后台新建奖励限兑规则断言，`pnpm test:e2e` **8 个用例通过**。2026-12-27 本地 Flyway V18 执行成功。2026-12-27 22:33 部署云端（旧 jar 备份 `flashmall-app.jar.bak-20261227223326`）：V18 于 22:33:32–33 执行成功（`18 - allow multiple coupons and redeem period`，当前 v18），systemd `active`、健康检查 `UP`，前端入口 `index-BCcUvpiH.js`（`PointsView-BjvV41me.js`、`AdminPointsView-DSEtc3F7.js`）。云端冒烟：现有奖励 id=1 迁移为 `limitPeriod=DAILY`；新买家 `m20_fix_20264146` 调账 +200 后先通过领券中心领取券 id=1，再积分兑换奖励 id=1（60 积分，名称「积分兑换·满100减10全场券」）成功且余额 140，`/api/coupons/mine` 同时持有 2 张同款 `UNUSED` 券；当天第二次兑换返回 409「该奖励今日兑换次数已用完，请明天再来」，奖励视图 `periodRedeemedCount=1`、`limitReached=true` 且不返回库存；非法 `limitPeriod=MONTHLY` 创建返回 400「请选择正确的兑换频率（不限制、每日或每周）」；买家访问后台积分接口 403；43 商品与 6 活动券不变；入口脚本、`PointsView`/`AdminPointsView` 分包与 `/account/points`、`/admin/points`、`/orders`、`/sales-ranking` 均 200。

## 商品展示卡销量档位展示（2026-12-27）

- **需求**：用户要求将商品展示卡上的「有货」改为展示销量档位，不显示准确销量；每卖出 10 件一个档位（例如 `10+`、`20+`）。
- **实现**：`frontend/src/utils/format.ts` 新增 `salesTierLabel`：销量 ≤0 显示「新品」，有销量时按 `max(10, floor(sales/10)*10)` 取档并显示「已售 N+」（1–19 显示已售 10+，20–29 显示已售 20+，以此类推），统一加「已售」前缀避免歧义；缺货商品仍显示「暂时缺货」。应用范围：通用商品卡 `ProductCard`（首页/分类/搜索/店铺主页）、销量榜卡片 `SalesRankingView`、我的收藏卡片 `FavoritesView`；为收藏卡片同步在 `FavoriteView` VO 增加 `salesCount`（`FavoriteService` 透出商品销量）。商品详情页库存状态与已售件数不变。
- **验证与部署**：后端 `UserCenterIntegrationTest` 定向测试 3 个通过（收藏分页断言含 `salesCount`）；前端 `pnpm build` 通过（入口 `index-DAEW6mP8.js`）；`e2e/shop-home.spec.ts` 增加商品卡与销量榜卡片销量档位断言，`pnpm test:e2e` **8 个用例通过**。2026-12-27 20:55 部署云端（旧 jar 备份 `flashmall-app.jar.bak-20261227205540`）：无新迁移（Flyway v17）、systemd `active`、健康 `UP`、入口 `index-DAEW6mP8.js`（`SalesRankingView-0Arx5oi9.js`、`FavoritesView-Cc8SRTqR.js`、`ShopHomeView-DHV7RnF5.js`）。云端冒烟：公开商品 43 个（销量最高 44「机械键盘 Pro」、0 销量 20 个）、活动券 6 张、店铺公开接口正常；`buyer_demo` 收藏列表返回 `salesCount=44`；入口脚本、销量榜/收藏/店铺分包、`/sales-ranking` 与 `/account/favorites` SPA 路由均 200。

## 独立店铺主页与商品详情店铺入口（2026-12-27）

- **需求与方案**：用户反馈商品详情页只有店铺名称、看不到商家主页及该店铺全部商品；确认现状无公开店铺接口/页面、公开商品列表也不支持 `shopId` 筛选。给出独立店铺主页（推荐）、弹窗抽屉、复用列表加店铺筛选三种方案，用户选择**独立店铺主页**。
- **后端**：新增公开 `GET /api/shops/{id}`（`ShopPublicView` 仅 `id/name/description`，仅启用店铺，不存在或非启用返回 404「店铺不存在」，不泄露卖家 ID/状态）；`GET /api/products` 增加可选 `shopId` 过滤在售商品；`ProductCacheService.listKey` 与 `ProductService.publicPage` 加入 `shopId` 维度，避免与关键字/其他店铺/全部商品串缓存；`SecurityConfig` 公开 GET `/api/shops/**`。无数据库迁移。
- **前端**：新增公开路由 `/shops/:id` 与 `ShopHomeView.vue`（店铺名称/简介/在售商品数、综合/销量/新品/价格排序、商品网格每页 12 件分页、加载骨架/空态/错误重试/店铺不存在提示）；`ProductDetailView` 店铺标签改为可点击的 `router-link` 进入 `/shops/:shopId`；`catalog.ts` 增加 `getShopApi` 与 `ProductQuery.shopId`，`types` 增加 `ShopPublicView`。
- **验证与部署**：`SellerApplicationIntegrationTest` 新增 `publicShopHomeExposesShopInfoAndFiltersOnSaleProducts`（公开店铺信息、隐藏内部字段、404、店铺商品仅返回本店在售、与关键字/其他店铺缓存隔离）；后端全量 `mvn -B -ntp test` **49 个测试通过**；前端 `pnpm build` 通过（入口 `index-YOIXRN5e.js`）；新增 `e2e/shop-home.spec.ts`（商品详情店铺链接进入独立主页并展示本店商品、404 店铺提示），`pnpm test:e2e` **8 个用例通过**。2026-12-27 19:02 部署云端（旧 jar 备份 `flashmall-app.jar.bak-20261227190237`）：无新迁移（Flyway 当前 v17）、systemd `active`、健康 `UP`、前端入口 `index-YOIXRN5e.js`（`ShopHomeView-0Ak6OxWX.js`、`ProductDetailView-ConBkWAy.js` 等）。云端冒烟：公开商品 43 个、活动券 6 张不变；抽样商品 43「固体水彩颜料套装」`shopId=5`（咖啡文创馆）；`GET /api/shops/5` 返回 `id=5`、名称一致、简介正常且不泄露 `sellerUserId/status`；`GET /api/shops/99999999` 返回 404「店铺不存在」；`GET /api/products?shopId=5&page=1&size=100` 返回 10 件在售且全部属于店铺 5；关键字+`shopId` 查询不串其他店铺商品（0 条），不过滤关键字可命中其他店铺商品 41（`shopId=4`），再次按 `shopId` 查询仍只返回本店商品；入口脚本、`ShopHomeView` 分包、`/shops/5` 与 `/products/43` 均 200。

## 订单页展示积分兑换记录（2026-12-27）

- **背景与选择**：用户反馈积分兑换的物品在「我的订单」里看不到；确认实物兑换当前只写入 `points_redemptions`（买家在「我的积分 → 积分兑换 → 我的兑换」查看，管理员在「积分管理 → 兑换记录」发货），不生成商城订单。给出三个方案：保持现状、在订单页展示兑换记录（推荐）、生成正式 0 元/积分支付订单；用户选择**在订单页展示兑换记录**。
- **实现**：`OrderListView.vue` 顶部新增「商城订单 / 积分兑换」分区切换（默认商城订单，不影响原有状态筛选/分页/评价/再次购买）；「积分兑换」分区复用 `GET /api/points/redemptions` 分页展示兑换记录卡片：奖励类型（优惠券奖励/实物奖励）、兑换时间、状态（已发放/待发货/已发货）、奖励名称、收货信息与发货时间，优惠券奖励提供「查看优惠券」跳转 `/account/coupons`；支持加载骨架、空态（去积分兑换）、错误重试与分页。无后端/数据库变更，不污染订单金额、支付与销售统计。
- **验证与部署**：`pnpm build` 通过（新入口 `index-bNZiqN5M.js`）；`e2e/points.spec.ts` 增加订单页积分兑换分区断言（优惠券兑换记录可见、已发放、-30 积分、跳转我的优惠券），`pnpm test:e2e` **7 个用例全部通过**。2026-12-27 仅替换云端前端静态资源（后端 jar 与数据库未变，健康 `UP`、Flyway v17）：云端入口 `index-bNZiqN5M.js`（`OrderListView-BTgCV2vM.js`、`PointsView-Cs3gGJBk.js`、`AdminPointsView-Gn7-i9Pw.js`）；入口脚本、`/orders`、`/account/points`、`/admin/points` 均 200；`buyer_demo` 兑换记录接口返回待发货记录正常。

## 积分系统二期（M20，2026-12-27）

- **方案与范围**：在 M19 一期基础上实现剩余全部能力：优惠券兑换 + 指定商品/实物奖励两者都做；后台积分管理（兑换奖励、兑换记录发货、积分规则、手动调账）；按用户最新要求把「我的积分」入口加回个人中心侧边栏（反转 M19 要求，同时保留顶部头像菜单入口）。不实现积分过期、现金结算、物流单号与微服务拆分。
- **数据库（Flyway V17）**：新增 `points_rewards`（`name`、`reward_type` `COUPON`/`PRODUCT`、`coupon_id`/`product_id` 可空外键、`description`、`image_url`、`points_cost`、`stock`、`exchanged_count`、`per_user_limit`、`sort_order`、`status`；CHECK 成本>0、库存/已兑≥0、限兑≥1）；`points_redemptions`（用户、奖励快照 `reward_name/reward_type/points_cost`、状态、券/用户券/商品引用、收货信息快照、`shipped_at`；CHECK 成本>0）；`points_rules` 单行 `id=1`（`order_points_per_yuan`、CSV `checkin_rewards`/`game_rewards`、`game_daily_limit`、`updated_by` 外键、`updated_at`；CHECK 单行与数值合法）。
- **后端**：`PointsRuleService` 读取 `points_rules(id=1)`，有效时覆盖 `PointsProperties` 默认值并从 `PointsService` 返分/签到/转盘/概览读取；`PointsMallService` 提供奖励列表（不返回剩余库存数字，仅 `available`/`limitReached`/已兑次数）、兑换与我的兑换分页：锁积分账户 → 校验启用/每人限兑/余额/目标（券需启用未过期且未拥有；实物需地址簿地址属于本人或完整收货人/电话/地址）→ `PointsRewardMapper.consumeStock` 条件原子扣库存 → 写兑换记录 → 券奖励 `incrementClaimed` + 创建 `UNUSED` 用户券（提交后删除券库存缓存）/实物默认 `PENDING_SHIPMENT` → 扣分写 `POINTS_EXCHANGE` 流水（`biz_id=redemptionId`）；`PointsAdminService` 提供奖励分页/新建/编辑（已有兑换后锁定奖励类型与目标）/启停、兑换记录分页/发货（`PENDING_SHIPMENT → SHIPPED` 条件更新防重复）、手动调账（写 `ADMIN_ADJUST` 流水，`points` 非 0、原因必填、扣减不超余额）；`PointsController` 增加 `GET /api/points/rewards`、`POST/GET /api/points/redemptions`；新增 `AdminPointsController`（`/api/admin/points/**` 仅 ADMIN）。`SecurityConfig` 权限边界不变（`/api/points/**` 管理员 403）。
- **前端**：`AccountView` 侧边栏增加「我的积分」菜单项；`PointsView` 新增「赚积分 / 积分兑换」标签与概览、奖励卡片、兑换弹窗（实物优先默认地址并可切换地址簿/手填新地址、电话与地址校验）、我的兑换分页（状态、收货信息、发货时间）；新增 `AdminPointsView`（路由 `/admin/points`、后台菜单「积分管理」）四标签：兑换奖励（状态/类型/关键字筛选、分页、新建/编辑弹窗远程搜索优惠券或商品、停用/启用确认）、兑换记录（状态/关键字筛选、分页、确认发货）、积分规则（读取/保存并回填）、积分调整（账号/积分/原因与结果提示）；扩展 `src/api/points.ts` 与类型。
- **验证（本地）**：`PointsIntegrationTest` 增至 6 个用例（新增：优惠券奖励兑换扣分/发券/限兑/重复拥有/余额不足/停用；实物奖励地址簿与手填收货信息/库存清零/后台筛选与发货/重复发货 409；后台规则保存覆盖返分/签到/转盘并恢复默认、非法奖励校验、手动调账正负/0/超扣/用户不存在与流水）。后端全量 `mvn -B -ntp test` **48 个测试通过**；前端 `pnpm build` 通过（入口 `index-D42YZs2q.js`，`PointsView-rhcOsd7C.js`、`AdminPointsView-C24NV96a.js`）；`pnpm test:e2e` **7 个用例通过**（积分页断言个人中心侧边栏含「我的积分」、新增积分兑换优惠券与我的兑换记录；新增后台积分管理端到端用例）。
- **云端部署与验证（2026-12-27）**：18:33:00 上传新后端 jar 与前端 dist 并部署（旧 jar 备份 `flashmall-app.jar.bak-20261227183300`），Flyway V17 于 18:33:05–06 执行成功（`17 - create points mall and rules`，当前版本 v17）；systemd `active`、健康检查 `UP`，前端入口 `index-D42YZs2q.js`（`PointsView-rhcOsd7C.js`、`AdminPointsView-C24NV96a.js`）。云端冒烟：43 个在售商品与 6 张活动券数量不变；管理员 `GET /api/admin/points/rules` 返回默认值（每元 1 分、签到 `5,5,5,5,5,5,20`、转盘 `1,2,3,4,5,6,8,10`、每日 1 次）；创建演示奖励 id=1「积分兑换·满100减10全场券」（券 id=1，60 积分/库存 20/限兑 1）与 id=2「积分兑换·桌面灵感便签盒」（商品 id=35，120 积分/库存 5/限兑 1，自动带商品图）；新注册买家 `m20_smoke_76238240` 经管理员调整 +200 积分后，`GET /api/points/rewards` 可见两个奖励且不返回库存数字；兑换优惠券奖励成功（`COMPLETED`，余额 140，「我的优惠券」出现 `UNUSED` 券）；兑换实物奖励成功（`PENDING_SHIPMENT`，余额 20，收货信息保存），重复兑换返回 409「已达到该奖励的兑换上限，请选择其他奖励」；后台按待发货筛选并确认发货（记录 id=2 → `SHIPPED` 带 `shippedAt`），重复发货 409；后台奖励库存/已兑分别 19/1 与 4/1；买家流水 3 条（实物 -120→20、优惠券 -60→140、调账 +200），再调账 -5 后余额 15 且新增流水 1 条；临时把每日抽奖次数改为 2 后 `/api/points/overview` 剩余 2，恢复 1 后剩余 1；权限边界：管理员访问 `/api/points/overview` 403、买家访问 `/api/admin/points/rules` 403；入口脚本、`PointsView`/`AdminPointsView` 分包与 `/account/points`、`/admin/points` SPA 路由均 200；启动约 60s 后 Prometheus 出现 `flashmall_reconcile_runs_total{application="flashmall",result="success"} 1.0`（对账任务正常执行）。冒烟保留奖励 id=1/2 启用与 1 条已发货兑换记录作为云端演示数据。

## 积分系统一期（M19，2026-12-27）

- **方案（用户确认）**：`A1` 一期账户与流水 + 购物返分 + 每日签到 + 每日幸运转盘 + 我的积分页；`B1` 支付成功按实付金额返分（默认每 ¥1 = 1 积分，向下取整，秒杀订单同样计入）；`C1` 每日签到 7 天周期递增，默认第 1–6 天 5 分、第 7 天 20 分，断签重置；`D1` 每日幸运转盘抽积分，默认每日 1 次、服务端随机奖池 `1,2,3,4,5,6,8,10`；`E1` 规则通过 `POINTS_*` 配置；二期兑换方向确认**优惠券兑换 + 指定商品/实物奖励两者都做**（本期不实现兑换，仅落地规则与候选方向）。
- **数据库（Flyway V16）**：新增 `points_accounts`（`user_id` 主键、`balance`、`total_earned`、`total_spent`、时间，非负 CHECK）；`points_ledger`（只追加流水：`change_amount` 正负、`balance_after`、`biz_type`、`biz_id`、`description`、`created_at`，唯一 `(user_id, biz_type, biz_id)` 防重复发放）；`points_checkins`（`checkin_date`、`streak_days`、`points`，唯一 `(user_id, checkin_date)`）。旧数据无需回填。
- **后端**：新增 `com.flashmall.points` 模块（`PointsProperties`、`PointsService`、`PointsController`、实体/Mapper/VO）；账户行使用 `INSERT ... ON DUPLICATE KEY UPDATE` + `SELECT ... FOR UPDATE` 串行化，流水与账户余额在同一事务写入。`PaymentService` 支付成功事务内调用 `awardOrderPaid`（`biz_type=ORDER_REWARD`、`biz_id=orderId`，重复支付幂等不重复发放）；签到按 `Asia/Shanghai` 自然日、连续天数与 7 天周期计算；转盘使用账户锁 + 当日流水锁定读取 + 唯一业务键防并发超抽。`SecurityConfig` 限制 `/api/points/**` 仅 `USER/SELLER`（管理员 403）。`application.yml` 新增 `flashmall.points`：`POINTS_PER_YUAN=1`、`POINTS_CHECKIN_REWARDS=5,5,5,5,5,5,20`、`POINTS_GAME_REWARDS=1,2,3,4,5,6,8,10`、`POINTS_GAME_DAILY_LIMIT=1`。
- **接口**：`GET /api/points/overview`（余额、累计获得/使用、返分比例、签到状态/周期/奖励列表、转盘剩余次数/奖池）、`GET /api/points/ledger?page=&size=`、`POST /api/points/checkin`、`POST /api/points/game/spin`。
- **前端**：新增 `/account/points` 页面（`PointsView.vue`）：积分概览三卡片、7 天签到条、CSS 幸运转盘（服务端结果落点旋转）、积分流水分页；签到/抽奖成功后原地更新余额、状态与流水，不切整块骨架屏、不跳滚动；失败静默刷新并提示。按用户要求**个人中心侧边栏不增加「我的积分」入口**，仅在顶部头像下拉菜单增加「我的积分」入口（M20 已按用户最新要求把入口加回个人中心侧边栏并保留头像菜单入口）；结算页订单摘要新增「预计获得积分」（按实付金额 × 返分比例向下取整，随优惠券实时变化）。
- **验证（本地）**：后端 `mvn -B -ntp test` **45 个测试通过**（新增 `PointsIntegrationTest` 3 个用例：实付 124.50 元购物返 124 分 + 重复支付不重复发放 + 管理员 403；签到 7 天周期/第 7 天 20 分/跨周期重置/断签/重复签到 409；转盘奖池校验、每日限次 409、4 线程并发仅 1 次成功）；前端 `pnpm build` 通过；`pnpm test:e2e` **6 个用例通过**（新增 `points.spec.ts`：头像菜单进入积分页且个人中心侧边栏无入口、签到 +5、转盘抽奖原地更新流水、不出现整块加载骨架、结算页预计积分与商品金额一致）。
- **云端部署与验证（2026-12-27）**：上传新后端 jar 与前端 dist（旧 jar 备份 `flashmall-app.jar.bak-20261227180741`）并重启；Flyway V16 于 18:07:47 执行成功（`16 - create points system`，当前版本 v16），systemd `active`、健康检查 `UP`，前端入口 `index-zEwq0gFI.js`（PointsView 分包 `PointsView-BMIDV6Lm.js`、样式 `PointsView-BQbYx-TN.css`）。云端冒烟：管理员 `GET /api/points/overview` 返回 403「无权限执行该操作」；`buyer_demo` 初始余额 0 → 签到 +5 分（重复签到 409「今日已签到，请明天再来」）→ 幸运转盘 +5 分（奖池/次数校验通过）→ overview 余额 10、累计获得 10、连续签到 1 天、转盘今日剩余 0；积分流水 2 条（幸运转盘、每日签到，含 `balanceAfter` 5/10）；入口脚本、PointsView JS/CSS 与 `/account/points` SPA 路由均 200；云端 43 个在售商品与 6 张活动券保持不变。

## 领券中心领取优惠券闪动修复（2026-12-27）

- **现象与原因**：在 `/campaign/year-end` 点击「立即领取」后，成功/失败分支都会调用 `loadCoupons()` 将 `loading=true`，模板把整块优惠券网格替换为骨架屏再恢复真实卡片；页面高度瞬间变化导致视觉上像刷新页面并快速滚动/跳动。
- **修复**：`CampaignView` 将 `loadCoupons(silent = false)` 改为可选静默刷新；领取成功不再重拉列表，而是按 `id` 原地替换该券状态为 `claimed: true / claimState: 'CLAIMED'`，让按钮从「立即领取」平滑切换为「去使用」，`claimedCount` 自动更新；领取失败（如并发已抢光）调用 `loadCoupons(true)` 静默刷新，不显示骨架屏；`auth.isLoggedIn` 变化触发的刷新也走静默模式（首次加载仍显示骨架屏）。
- **回归测试**：新增 Playwright `e2e/campaign-claim.spec.ts`：监听 DOM 变更确认领取期间不出现 `.skeleton-coupon`、统计网络请求确认点击后不再 `GET /api/coupons`、对比点击前后 `scrollY` 差值 ≤5，且按钮切换为「去使用」并出现「领取成功」提示。
- **验证与部署**：`pnpm build` 通过（新入口 `assets/index-CqP0PigW.js`，CampaignView 分包 `CampaignView-BRGrSmq3.js`）；`pnpm test:e2e` **5 个用例通过**；后端无改动（仍为 Flyway v15、后端健康 `UP`）；仅替换云端 `/var/www/flashmall` 前端静态资源，云端首页、`assets/index-CqP0PigW.js`、`assets/CampaignView-BRGrSmq3.js` 与 `/campaign/year-end` 路由均返回 200。

## 演示券数据、孤儿预留对账、CI 与后台筛选（M18 继续优化，2026-12-27）

- **P1.1 云端演示优惠券（用户确认允许新增）**：保留原有 3 张活动券，新增 3 张可叠加/指定范围券（`totalQuantity` 分别 200/150/120，领取期 30 天、有效期 60 天）：
  - id=4「满100减10 全场可叠券」：`ALL`、`stackable=true`、`excludeSeckill=false`；
  - id=5「满80减8 图书文创可叠券（不含秒杀）」：`CATEGORY scopeId=5（图书文创）`、`stackable=true`、`excludeSeckill=true`；
  - id=6「满120减20 咖啡文创馆可叠券」：`SHOP scopeId=5（咖啡文创馆）`、`stackable=true`、`excludeSeckill=false`。
  云端活动券现共 6 张；例：固体水彩颜料套装 ¥159 可同单叠加 3 张（-10/-8/-20，实付 ¥121），非图书文创商品不触发 id=5。
- **P2.5 轻量孤儿预留对账**：新增 `StaleReservationReconciler` 与 `ReconcileProperties`（前缀 `flashmall.reconcile`），`FlashmallApplication` 开启 `@EnableScheduling`；默认启动 60s 后首跑、每 5 分钟执行，超时阈值 `staleAfter=30m`、批大小 100，可用 `RECONCILE_*` 配置覆盖。仅处理无持久化订单的孤儿：`user_coupons` 中 `LOCKED + order_id IS NULL + locked_order_no` 对应订单不存在且超时 → `CouponService.releaseByOrderNo` 释放全部锁定券；`seckill_orders` 中 `RESERVED + order_id IS NULL` 且超时 → `SeckillService.releaseByOrderNo` 释放名额/配额/Redis；若提交状态仍为 `QUEUED`，标记失败「订单创建超时，请重新下单」。`OrderSubmissionTracker.CreateOrderState` 增加 `idempotencyKey/idempotencyToken` 并在提交入口提前 `initSubmission`，对账可释放关联幂等键；正常待支付/已支付订单不处理。指标 `flashmall.reconcile.runs{result}`、`flashmall.reconcile.released{type=coupon|seckill}`。
- **P2.6 GitHub Actions CI**：新增 `.github/workflows/ci.yml`，push `main`/PR/手动触发；`backend` 作业（Ubuntu + Temurin JDK 21 + Maven 缓存）运行 `mvn -B -ntp test`（Testcontainers 使用 runner 自带 Docker）；`frontend` 作业（pnpm 10.3.0 + Node 22 + pnpm 缓存）运行 `pnpm install --frozen-lockfile` 与 `pnpm build`；Playwright E2E 仍需本地后端，暂不纳入 CI（后续可接独立测试库）。
- **P2.7 代码结构、后台筛选与 E2E**：`CouponService` 拆出 `CouponAdminService`（后台分页/新建/编辑/启停/锁券规则校验）与 `CouponScopeSupport`（范围解析、名称解析、范围校验、已领取规则锁定校验），`AdminCouponController` 改注入 `CouponAdminService`；`CouponService` 保留领券/试算/预占/释放/核销。后台优惠券列表新增 `scopeType`、`stackable` 查询参数与前端“适用范围/叠加属性”筛选控件（无效范围返回 400「不支持的优惠券适用范围，请刷新后重试」）；Playwright 后台用例增加筛选后仅显示指定分类可叠加券与重置断言。个人中心老账号绑定/换绑手机号、登录设备/会话管理属于新功能，未纳入本次优化。
- **验证（本地）**：后端 `mvn -B -ntp test` **42 个测试通过**（`CouponIntegrationTest` 8 个，新增 `staleUnpersistedReservationsAreReconciled` 覆盖孤儿锁券+秒杀预留释放、超时提交状态 409、幂等键释放、未过期锁券保留、未释放计数 2，另在规则锁定用例中断言后台范围/叠加筛选与非法筛选 400）；前端 `pnpm build` 通过；`pnpm test:e2e` 4 个用例通过（含后台筛选）。本地模拟云端默认配置下对账测试通过；GitHub Actions CI 运行 `52087505893`（提交 `ac97e7d`）`Backend tests` 与 `Frontend build` 均成功。
- **云端部署与验证（2026-12-27）**：上传新后端 jar 与前端 dist（旧 jar 备份 `flashmall-app.jar.bak-20261227172254`）并重启；无新迁移（当前仍为 Flyway v15），systemd `active`、健康检查 `UP`，前端入口 `index-lOj9Pk7i.js`。云端冒烟：3 张新演示券创建成功且活动券共 6 张（公开字段含 `scopeName/stackable/excludeSeckill`，不泄露内部数量）；后台筛选 `scopeType=CATEGORY&stackable=true` 返回 id=5、`stackable=false` 返回 3 张旧券、非法范围返回 400；试算 200 与超库存 409 正常；首页入口/静态脚本/活动页 SPA 均 200；重启约 60s 后 `/actuator/prometheus` 出现 `flashmall_reconcile_runs_total{application="flashmall",result="success"} 1.0`，确认定时对账在云端周期执行。

## 优惠券适用范围、叠加与订单逐张展示（M18，2026-12-26）

- **方案（已确认）**：`S1 单适用范围`（每张券一个 `scopeType` + 单 `scopeId`，可选排除秒杀）+ `A 可叠加开关`（`stackable`，每单最多 3 张可叠加券；不可叠加券单独使用）。全场 / 指定分类 / 指定商品 / 指定店铺四类范围；可叠加券也允许单独使用。
- **数据库（Flyway V14）**：`coupons` 新增 `scope_type VARCHAR(20) NOT NULL DEFAULT 'ALL'`、`scope_id BIGINT NULL`、`stackable TINYINT(1) NOT NULL DEFAULT 0`、`exclude_seckill TINYINT(1) NOT NULL DEFAULT 0` 与 `(scope_type, scope_id)` 索引；新增 `order_coupons(order_id, user_coupon_id, coupon_id, coupon_name, discount_amount, created_at)`（唯一 `(order_id, user_coupon_id)`、外键订单/用户券/券模板）并从历史 `orders.user_coupon_id` 回填券快照；旧券默认保持全场、不可叠加、不排除秒杀。
- **后端规则**：`CouponService` 新增商品项上下文 `OrderItemContext(productId, categoryId, shopId, amount)`、范围名称解析与逐券评估：`eligibleAmount` 为订单内匹配范围的商品金额（秒杀单按秒杀价），各券独立判断门槛；`estimatedDiscount = min(discountAmount, eligibleAmount)`；多券按用户券 ID 升序依次受剩余商品金额封顶，总优惠不超过订单商品金额、实付不低于 0；秒杀订单 + `excludeSeckill` 返回不可用；单券路径保持 `userCouponId` 兼容，新增 `userCouponIds` 与字段合并去重、最多 3 张；不可叠加券与其他券同用、范围/门槛不符返回自然中文 400 提示。
- **试算接口**：`POST /api/coupons/checkout/preview` 接收商品明细（`productId/skuId?/quantity`）、可选 `seckillId` 与 `selectedUserCouponIds`，返回每张券可用性/不可用原因/适用范围/适用金额/预计抵扣，以及 `appliedCoupons[]` 逐张券名称与抵扣金额、总优惠和应付金额；旧 `GET /api/coupons/checkout?amount=` 保留，仅全场券按总金额可用。
- **交易联动**：`OrderCreateMessage` 携带 `OrderCreateCoupon[]` 多券快照，`OrderPersistenceService` 写入 `order_coupons` 并保留 `orders.coupon_name`（顿号拼接）/`user_coupon_id`（首张）/`discount_amount` 兼容；`PaymentService` 通过 `markUsedByOrder` 将所有 `LOCKED` 券置 `USED`；`OrderCancellationService`、超时取消与 `OrderCreateConsumer` 失败补偿按订单/订单号释放所有 `LOCKED` 券回 `UNUSED`；`OrderView` 新增 `coupons[]` 返回每张券名称与抵扣金额（旧订单无快照时回退旧字段）。
- **前端**：`AdminCouponsView` 新建/编辑增加适用范围（选择分类/商品/店铺并校验必选）、可叠加、排除秒杀字段，列表显示范围/可叠加/排除秒杀标签；`CheckoutView` 改为多选券：不可叠加券选中后替换其他券并独占，可叠加券最多同选 3 张（超出提示），每次切换调用试算接口更新逐张抵扣，按钮显示范围/叠加标签/适用商品金额/不可用原因，摘要逐张展示券名与抵扣金额，提交携带 `userCouponIds`；`OrderDetailView` 展示优惠券抵扣合计及每张券名称/抵扣金额，`OrderListView` 订单卡片显示逐张券抵扣标签；活动页、我的优惠券展示范围与叠加说明，商品详情活动券概要仅展示适用于当前商品的券。
- **验证（本地）**：后端 `mvn -B -ntp test` 全量 38 个测试通过（`CouponIntegrationTest` 4 个用例，新增 `couponScopeStackingAndOrderCouponsWork` 覆盖非法范围/缺分类/不存在商品、四类范围、排除秒杀、两张可叠加与三张叠加、不可叠加互斥、最多 3 张、平行门槛、封顶到 0 元、下单锁定/支付核销/取消释放/重复使用 409、旧接口兼容）；本地启动 Flyway V14 成功；`pnpm build` 通过；本地 Edge CDP 端到端验证：商品 35（防滑瑜伽垫 ¥129）结算页默认选中最优单券（独占券 -20 → ¥109），取消后勾选两张可叠加券（全场 -10 + 分类 -5 → ¥114，摘要逐张显示），点独占券自动替换为单券，提交订单成功跳转详情并逐张展示，订单列表出现两张券抵扣标签；后台优惠券列表展示范围/叠加标签、编辑弹窗回显指定分类/可叠加/排除秒杀字段；全程无控制台错误、无 4xx/5xx API 请求。
- **云端部署与验证（2026-12-26）**：上传新后端 jar 与前端 dist（旧 jar 备份为 `flashmall-app.jar.bak-20261226180429`）并重启；Flyway V14 于 18:04:36 执行成功（`14 - coupon scope and stacking`，当前版本 v14），systemd `active`、健康检查 `UP`，新前端入口 `index-CbAzT0VI.js`。云端 Node fetch 冒烟：43 个在售商品保持不变；3 张既有活动券公开/我的优惠券/管理端均返回 `scopeType=ALL`、`scopeName=全场通用`、`stackable=false`、`excludeSeckill=false` 且公开接口不泄露发行/已领数字；新 `POST /api/coupons/checkout/preview` 正常返回 `maxStackable=3`、逐券字段与金额，非法券 ID 返回 400「所选优惠券暂不可用，请重新选择」；旧 `GET /api/coupons/checkout?amount=100` 兼容 200；历史带券订单（id=4）经 V14 回填后返回 `coupons[]` 逐张快照（券 1 减 15）并与旧 `couponName/discountAmount` 一致；首页入口脚本与 SPA `/register` 路由均 200。

## 优惠券与交易链路优化（M18 优化，2026-12-26）

- **P0 长券名字段加固（Flyway V15）**：`orders.coupon_name` 从 `VARCHAR(100)` 扩为 `VARCHAR(320)`，解决 3 张 100 字优惠券名用顿号拼接后超过字段长度的异步落库风险；`order_coupons` 仍逐张保存原始券名。
- **P1 试算与下单共用校验**：新增 `CheckoutLineResolver`（商品存在/在售、SKU 归属与启用、自有店铺禁购、秒杀活动/规格/限购/用户剩余配额、SKU 当前库存与数量、秒杀价与行小计），`CouponService.previewCheckout` 与 `OrderSubmissionService` 共用，`SeckillService.assertUserQuota` 提供只读配额校验；试算不预占库存/名额/券，提交仍保留 `StockService.reserve` 并发结果兜底。试算不满足时返回与下单相同的自然中文 400/404/409 提示。
- **P1 多券补偿测试**：`CouponIntegrationTest` 增至 7 个用例，新增：3 张 100 字券名叠加下单落库成功并等待支付超时自动取消，确认三张券全部释放；通过 `@MockitoSpyBean OrderPersistenceService` 模拟落库异常，确认消费失败补偿释放全部券、恢复 SKU 库存且提交状态返回 409「下单失败，请稍后重试」；已领取券修改范围/叠加/排除秒杀返回 400，仅修改说明/数量可保存，未领取券仍可自由修改。
- **P1/P2 规则锁定与后台远程搜索**：`CouponService.adminUpdate` 对 `claimed_count > 0` 的券校验 `scopeType/scopeId/stackable/excludeSeckill` 不可变；`AdminCouponsView` 编辑弹窗对已领取券禁用对应控件并展示锁定提示；商品/店铺选择器改为远程搜索（关键字 + 每页 50 条），保留当前已选项并对超出默认列表的编辑项做兜底。
- **P2 前端拆分与 Playwright 冒烟**：`CheckoutView` 拆出 `useCheckoutCoupons` 组合式函数与 `CheckoutCouponsPanel.vue` 子组件；试算失败时在优惠券区域展示原因并禁用提交；新增 `@playwright/test`（`channel: 'msedge'`，无需下载浏览器）、`playwright.config.ts`、`e2e/support.ts` 及 4 个冒烟用例，`pnpm test:e2e` 全部通过（测试通过本地 API 自建独立优惠券与买家，要求本地后端 18080 与 Vite 5173 运行中）。
- **验证（本地）**：后端全量 `mvn -B -ntp test` 41 个测试通过；`pnpm build` 通过；本地 Flyway V15 成功（`orders.coupon_name = varchar(320)`）；`pnpm test:e2e` 4 个用例通过（约 18s，覆盖管理员登录/标签/锁定、远程搜索建券、买家多券下单逐张展示、试算错误提示与提交禁用）。
- **云端部署与验证（2026-12-26）**：上传新后端 jar 与前端 dist（旧 jar 备份为 `flashmall-app.jar.bak-20261226183855`）并重启；Flyway V15 于 18:39:01 执行成功（`15 - widen order coupon name`，当前版本 v15），systemd `active`、健康检查 `UP`，新前端入口 `index-CeBOJuLG.js`。云端 Node fetch 冒烟：3 张既有活动券仍默认 `ALL`/不可叠加/不排除秒杀且公开接口不泄露发行与已领数量；43 个在售商品保持不变；新试算接口正常返回 200（`maxStackable=3`）、非法券返回 400；数量 9999 试算返回与下单一致的 409「库存不足，请调整购买数量后再试」；管理端尝试修改已领取 2 张券的叠加设置返回 400「优惠券已被领取，适用范围、叠加与秒杀设置不可修改，请新建优惠券」；历史带券订单（含 `coupons[]` 逐张快照）正常返回；首页入口脚本与 SPA `/register` 路由均 200。

## 项目知识库搭建（2026-12-26）

- 新增根目录 `AGENTS.md` 作为新对话自动入口，指向 `knowledge/README.md`。
- 新建 `knowledge/` 三类知识库（全部为仓库内 Markdown，随代码版本化）：
  - `rules/`：协作与编码习惯、产品/UX/权限与数据展示边界、架构与领域规则、交付/迁移/部署纪律；
  - `sdd/`：SDD 工作流、功能规格与改动计划模板、长期愿景与里程碑路线、当前产品规格、当前数据与 API 规格摘要；
  - `skills/`：功能交付、后端、前端、数据库迁移、交易/SKU/库存、验证、本地运行、云端部署、文档同步 9 个操作手册。
- 内容提炼自历史决策与当前规格文档（`README.md`、`docs/decisions.md`、`progress.md`、`features.md`、`api.md`、`configuration.md` 及实际代码/测试），并记录最新决策：继续使用 IP + HTTP，不做域名/HTTPS；当前无未完成需求。
- 校验：26 个 Markdown 文档相对链接检查 0 缺失；`git diff --check` 通过。后续功能/决策完成后按 `knowledge/skills/docs-and-knowledge-sync.md` 同步知识库快照与路线图。

## 云端新增多规格商品与网络图素材（2026-12-26）

- 从 Pexels 免费图库新挑选并下载 5 张 4:3（900×675）商品图到 `frontend/public/demo-products/`，上传至云端 `/var/www/flashmall/demo-products/`（均返回 200），未依赖外链：
  - `earbuds-air.jpg`（Pexels 10906757）→ 开放式蓝牙耳机 Air
  - `aroma-diffuser.jpg`（Pexels 20444432）→ 超声波香薰加湿器
  - `outdoor-jacket.jpg`（Pexels 9258084）→ 三合一户外冲锋衣
  - `coffee-dripper.jpg`（Pexels 8214439）→ 手冲咖啡滤杯套装
  - `watercolor-palette.jpg`（Pexels 39379383）→ 固体水彩颜料套装
- 通过云端 4 个卖家账号（`seller2`、`seller_home`、`seller_style`、`seller_book`）后台新增并上架 5 个多规格商品（全部为 2 个规格属性、独立价格/库存，共 24 个 SKU）：
  - 潮流数码二店｜开放式蓝牙耳机 Air（颜色：云岩白/曜石黑 × 版本：标准版/长续航版，4 SKU；¥229/¥269/¥239/¥279；总库存 110；起价 ¥229）
  - 居家生活馆｜超声波香薰加湿器（颜色：云雾白/原木纹 × 容量：300ml/500ml，4 SKU；¥99/¥129/¥109/¥139；总库存 135；起价 ¥99）
  - 运动出行馆｜三合一户外冲锋衣（颜色：山野黄/岩石灰 × 尺码：M/L/XL，6 SKU；¥359/¥369/¥379 档；总库存 112；起价 ¥359）
  - 咖啡文创馆｜手冲咖啡滤杯套装（材质：陶瓷/玻璃 × 规格：1-2人份/3-4人份，4 SKU；¥79/¥89/¥99/¥109；总库存 155；起价 ¥79）
  - 咖啡文创馆｜固体水彩颜料套装（规格：24色/36色/48色 × 配件：基础套装/画笔套装，6 SKU；¥69/¥89/¥99/¥119/¥139/¥159；总库存 220；起价 ¥69）
- 验证：云端公开商品总数 43、在售 43；5 个新商品详情接口均返回 `status=ON_SALE`、正确分类/店铺/图片路径、4–6 个启用 SKU 与独立价格库存，`sort=newest` 前 5 位为新商品，按名称关键字搜索各命中 1 个；5 张新图 URL 均返回 200；原机械键盘 4 SKU 与既有秒杀活动不受影响。`docs/demo-images.md`、`README.md`、知识库快照已同步；前端重新构建（新图片进入 `dist/demo-products/`），新图已上传云端静态目录，无需重启后端。

## 云端演示库商品扩充（2026-12-26）

- 通过云端 6 个卖家账号（`seller`、`seller2`、`seller_home`、`seller_style`、`seller_book`、`seller_lifestyle`）在各自店铺新增并上架 14 个商品，全部复用现有本地演示图：
  - 闪电优选店：机械键盘 Pro 青春版（¥199，60 件）、头戴式无线耳机 Lite（¥269，50 件）
  - 潮流数码二店：电竞游戏鼠标 Pro（¥159，60 件）、智能运动手环 5（¥199，45 件）
  - 居家生活馆：记忆棉护颈枕（¥99，70 件）、釉下彩陶瓷碗 4 只装（¥89，50 件）
  - 运动出行馆：城市通勤双肩包 15L（¥159，45 件）、马拉松专业跑鞋 2 代（¥399，30 件）
  - 咖啡文创馆：冷萃浓缩咖啡液 10 杯装（¥69.90，60 件）、高山乌龙袋泡茶（¥49，90 件）、复古牛皮手账本（¥45，80 件）、桌面灵感便签盒（¥25，100 件）
  - 慢生活杂货铺：雪松木质香薰蜡烛 120g（¥69，70 件）、316 不锈钢保温杯 500ml（¥99，75 件）
- 新增后云端商品总数 37、在售 37；公开商品接口 `sort=newest` 可见新商品，详情页库存与卖家设置一致，商品图片可访问，缓存随卖家上架操作自动失效。

## 多规格 SKU（M16 扩展，2026-12-26）

- **数据库（Flyway V12）**：新增 `product_skus`（规格值 JSON、规格摘要、独立价格/库存/图片、启用状态）；所有存量商品自动回填一条「默认规格」SKU；`cart_items`、`order_items`、`seckill_activities`、`seckill_orders` 增加 `sku_id` 并回填默认 SKU，历史购物车/订单/秒杀数据继续有效；订单项增加 `sku_name` 规格快照；`inventory.stock` 保留为启用 SKU 库存汇总，`products.price` 为启用 SKU 最低价。
- **卖家/管理员商品管理**：新增/编辑商品支持配置最多 5 个规格属性（如「键位」填 `86键, 68键`、「颜色」填 `黑色, 白色`），自动笛卡尔积生成最多 50 个 SKU 组合；每个 SKU 可独立设置价格、库存与图片；编辑时相同组合复用原 SKU，删除的组合置为停用；默认单规格商品升级多规格时复用旧默认 SKU 承载首个新组合，保障在途秒杀与购物车引用有效。
- **买家端**：商品详情展示规格属性按钮并联动所选 SKU 的价格、库存状态与图片，规格售罄时禁止购买并提示切换；购物车按 SKU 分行、展示规格文案；结算、订单列表/详情与再次购买均精确到 SKU；未传 `skuId` 的旧调用自动回退首个启用 SKU，保持接口兼容。
- **交易与库存**：Redis 库存键改为 `flashmall:sku:stock:{skuId}`，`StockService` 按 SKU 原子预扣；数据库按 SKU 条件扣减并同步商品汇总库存；取消/超时回补 SKU 库存与 Redis；`PUT /api/admin/products/{id}/skus/{skuId}/inventory` 与卖家对应接口支持按规格调库存，旧的整体库存接口继续按汇总值兼容。
- **秒杀**：活动绑定具体 `skuId`；管理端先选商品再选规格，秒杀价需低于该 SKU 原价且数量不超过该 SKU 库存；下单校验 `productId + skuId` 一致并按该 SKU 秒杀价结算与扣减库存；已参与活动后不允许更换商品或规格，取消/超时释放名额与对应 SKU 库存。
- **演示数据**：本地与云端演示商品「机械键盘 Pro」升级为 4 个 SKU：`键位 86键/68键 × 颜色 黑色/白色`，价格 ¥299/¥309/¥279/¥289，库存 30/24/28/20；原有机械键盘秒杀活动继续绑定首个规格（键位 86键·黑色，原价 ¥299，秒杀价 ¥159）。
- **验证**：新增 `MultiSkuIntegrationTest` 2 个集成测试（多规格创建/校验/购物车分规格/改数量/删除/混合规格下单/取消回补/旧调用默认规格/规格停用与改价/按规格与汇总库存调整、秒杀绑定具体 SKU 与错误规格拒绝/扣减与取消返还）；后端原有 34 个测试全量回归通过，新增 2 个用例定向复测通过（合计 36 个）；前端 `pnpm build` 通过；Edge CDP 本地联调机械键盘详情展示 2 组规格共 4 个 SKU，切换「68键 + 白色」价格由 ¥299 联动为 ¥289，加购生成 `skuName=键位：68键 / 颜色：白色`、购物车展示规格，管理员商品列表显示「4 个规格」且编辑弹窗回显 2 个属性组/4 行 SKU/生成规格组合按钮，后台秒杀页正常；全站巡检无控制台异常/无 4xx/5xx 请求，390px 下详情/购物车/结算页无页面级横向溢出。
- **云端部署与验证（2026-12-26）**：上传新后端 jar 与前端 dist（旧 jar 备份为 `flashmall-app.jar.bak-20261226141720`）并重启；Flyway V12 于 14:17:27 执行成功（当前版本 v12），健康检查 `UP`，新前端入口 `index-4JEYNg7P.js`；云端公开商品总数 37、在售 37；「机械键盘 Pro」返回 4 个 SKU（价格 ¥279 起、启用 SKU 总库存 102），公开秒杀列表 2 场均绑定规格且不泄露总量/已抢/库存；历史订单项与购物车项自动回填默认 SKU 后继续正常返回；云端 API、SPA 路由与静态资源核对通过。

## 账号文案统一与手机号注册登录（M17，2026-12-26）

- **账号文案**：登录/注册页「用户名」统一更名为「账号」（登录框为「账号 / 手机号」），同步个人资料页、管理员新建卖家表单、卖家搜索占位与后端错误提示；数据库与接口字段仍保留 `username` 以兼容既有数据与前端缓存。
- **数据库（Flyway V13）**：`users` 新增 `phone VARCHAR(20) NULL` 与唯一索引 `uk_users_phone`；存量账号手机号为空，仍可用原账号登录。
- **注册与登录**：注册必填账号（3-30 位字母/数字/下划线）、手机号（`1[3-9]` 开头 11 位）、验证码、密码，昵称选填（默认同账号）；账号与已有手机号、手机号与已有账号互相校验防冲突，登录时先按账号后按手机号查找并校验密码。管理员新建卖家仍使用登录账号（无手机号），同样禁止与已有手机号冲突。
- **验证码流程（演示短信通道）**：新增 `POST /api/auth/sms-code`，校验手机号格式与未注册，Redis 保存验证码 5 分钟、同一手机号 60 秒重发冷却；当前不接第三方短信服务，固定验证码为 `111111`（`MOCK_SMS_CODE` 可配置），响应返回 `expiresIn/resendAfter/demoCode`；注册时校验并一次性消耗，错误/过期/重复发送分别返回自然中文提示。验证码接口加入认证接口限流与公开白名单。
- **前端**：`RegisterView` 增加手机号、验证码输入与「获取验证码」60 秒倒计时按钮，并在页面提示「当前为演示环境，验证码均为 111111」；注册成功跳转登录并预填账号；`LoginView` 支持输入账号或手机号；`AccountProfileView` 展示账号与手机号。
- **验证**：`CoreApiIntegrationTest` 新增 `phoneRegistrationAndLoginWork`（验证码发送/格式/限频、错误与失效验证码、账号/手机号冲突、注册成功、账号与手机号双登录、错误密码与空账号提示），原有认证生命周期用例同步适配，共 7 个用例通过；后端全量 37 个测试通过；前端 `pnpm build` 通过；本地 Edge CDP 完成「获取验证码倒计时 → 111111 注册 → 手机号登录 → 个人资料展示 → 清除会话后账号登录」全流程，无控制台异常/4xx/5xx，430px 注册页无横向溢出。
- **云端部署与验证（2026-12-26）**：上传新后端 jar 与前端 dist（旧 jar 备份为 `flashmall-app.jar.bak-20261226144656`）并重启；Flyway V13 于 14:47:02 执行成功（当前版本 v13），健康检查 `UP`，新前端入口 `index-DhQiTrve.js`；云端验证旧账号 `buyer_demo`、`admin` 仍可按账号登录（手机号为空），获取验证码返回 `demoCode=111111 / expiresIn=300 / resendAfter=60`，新测试账号注册成功并分别用账号与手机号登录到同一用户，错误密码返回「账号或密码错误，请检查后重试」；云端商品总数 37 与机械键盘 4 个 SKU 数据保持不变，`/register` 与静态资源访问正常。

## 用户中心（M7 扩展）

- **个人资料** `/account/profile`：查看用户名/角色/注册时间，修改昵称（同步顶部显示与评价昵称）；修改密码需校验原密码，新密码 6–64 位且不能与原密码相同，成功后自动退出并用新密码重新登录。
- **收货地址簿** `/account/addresses`：最多保存 20 个地址，支持新增、编辑、删除、设为默认；首个地址自动成为默认地址；地址标签可选（如家/公司/学校）。
- **我的收藏** `/account/favorites`：商品详情页支持「☆ 收藏 / ★ 已收藏」切换；收藏列表分页展示商品当前价格、库存与在售状态，支持查看详情、加入购物车、取消收藏；已下架/缺货商品会禁用加购并提示。
- **结算页联动** `/checkout`：自动加载已保存地址并优先选中默认地址填充收货信息，可切换其他地址或「使用新地址」，提供「管理收货地址」入口。
- **再次购买**：订单列表与订单详情页对已完成/已取消订单提供「再次购买」，逐项加入购物车（自动跳过已下架或库存不足商品并提示），成功后跳转购物车。
- **顶部用户菜单**：新增「个人中心」「我的收藏」入口；数据库新增 Flyway V3 迁移（`user_addresses`、`product_favorites`）。

## 商城展示体验（M8 扩展）

- **首页 Banner 轮播**：3 个渐变专题（数码焕新 / 居家生活 / 午后咖啡）自动轮播，按钮按分类或关键词直达对应商品。
- **热门专题与分类入口**：4 个场景专题卡片（数码焕新、居家好物、穿搭出行、咖啡茶饮）+ 顶部分类筛选条，支持分类/关键词联动。
- **搜索发现**：展示热门搜索词；本地记录最近搜索（`localStorage` 键 `flashmall_search_history`，去重、最多 8 条、可一键清空），点击热词或历史词即可搜索。
- **商品列表筛选**：排序（综合 / 销量优先 / 新品优先 / 价格升序 / 价格降序）、价格区间（最低价/最高价，闭区间）、仅看有货；所有筛选条件同步到 URL query，刷新/分享可还原。后端列表接口新增 `sort`、`minPrice`、`maxPrice`、`inStockOnly` 参数并参与缓存 key。
- **热销推荐**：首页默认状态展示按累计销量排序的 Top 4 在售有货商品（TOP 角标），可一键查看销量榜；进入筛选/搜索/翻页后自动隐藏。
- **商品销量统计**：Flyway V4 为 `products` 增加 `sales_count`（含价格/销量/上架时间组合索引），并从历史已支付/已发货/已完成订单回填；支付成功时按订单明细数量累加，重复支付幂等不重复累计；支付事务提交后统一失效商品缓存，列表/详情实时展示「已售 N 件」。
- **展示交互**：商品卡片图片悬浮轻微放大、卡片抬升动效，热销榜卡片独立视觉；桌面 4 列、平板 3/2 列、窄屏单列响应式适配。
- **数据与缓存注意**：「仅看有货」的命中集合来自数据库库存并进入商品列表缓存；库存降至 0 时仍以实时 Redis 库存合并展示，极端情况下该筛选的商品集合可能短暂滞后至列表缓存过期或版本失效。

## 评价回复与运营后台（M9 扩展）

- **评价回复**：
  - Flyway V5 为 `reviews` 增加 `reply_content`（≤500 字）、`replied_at`、`replied_by`（关联回复管理员）。
  - 管理员可对评价发布、编辑、删除商家回复；删除后再删除幂等。回复内容去除首尾空白后需为 1–500 字。
  - 商品详情公开评价返回 `replyContent` / `repliedAt`，在评价下方展示「商家回复」标签、回复时间与内容；未回复评价不展示。
  - 后台 `/admin/reviews` 支持按回复状态（全部 / 待回复 / 已回复）筛选，关键字同时匹配评价内容与商家回复内容；表格展示回复内容/时间，提供回复、编辑回复（弹窗回填原文）、删除回复（确认框）操作。
  - 支持深链 `/admin/reviews?replied=false` 或 `?replied=true` 自动带入回复状态筛选。
- **运营数据看板** `/admin/dashboard`：
  - 后台默认首页；`/admin` 与管理员登录后自动跳转数据看板。
  - 顶部 4 个指标卡：今日销售额（累计销售额）、今日订单（累计/待发货）、用户总数（今日新增）、评价总数（待回复/平均评分）。
  - 待处理事项横幅：有待发货已支付订单或待回复评价时高亮，提供「去发货」「去回复」快捷入口。
  - 近 7 日销售趋势：按支付日期统计已支付 / 已发货 / 已完成订单的销售额与订单数（无数据日期补 0），纯 CSS 柱状图展示，不引入额外图表库。
  - 订单状态分布：待支付 / 已支付 / 已发货 / 已完成 / 已取消的数量、占比与进度条，点击任意状态跳转订单管理并自动按该状态筛选（`/admin/orders?status=...`）。
  - 热销商品 Top 5：按累计销量排序，展示价格、库存、在售状态；商品与评价概况：在售/下架、缺货、低库存（≤10 件）、评价回复率、已回复/待回复与平均评分。
  - 后端聚合接口 `GET /api/admin/dashboard/overview` 单次返回全部看板数据，仅 `ADMIN` 可访问，不做缓存以保证后台读到的运营数据尽量实时。
- **权限与错误处理**：新增 `/api/admin/dashboard/**` 与评价回复写接口均受 `/api/admin/**` 管理员权限保护；未登录 401、普通用户 403、评价不存在 404「评价不存在」；看板与回复弹窗均包含加载、空态/错误重试与提交中禁用。

## 多卖家与实时聊天（M10 扩展）

- **角色与登录入口（M12 已升级为统一账号）**：
  - 角色：`USER` 买家、`SELLER` 卖家（同时保留完整买家能力）、`ADMIN` 平台管理员（可访问平台管理后台；后续权限调整已移除管理员的卖家功能，管理员仅保留管理与商城浏览）；M10 原有的买家/卖家双登录入口已在 M12 合并为统一登录 `/login`，旧路径 `/login/buyer`、`/login/seller` 仅保留兼容重定向。
  - 登录后普通买家与卖家默认进入商城 `/` 或原跳转页，卖家可在商城顶部用户菜单进入「卖家后台」；管理员登录后默认进入 `/admin/dashboard`。
  - 卖家资格来源：买家在个人中心 `/account/seller-application` 提交开店申请，平台管理员审核通过后自动创建店铺并获得卖家后台入口；平台管理员仍可直接在后台「卖家管理」创建卖家账号（同时支持启动时按环境变量预置默认卖家：本地演示 `seller / seller123`，店铺「闪电优选店」）。
- **多卖家多店铺与商品归属（Flyway V6）**：
  - 新增 `shops` 表（`seller_user_id` 唯一、店铺名称唯一、简介、状态）；`products` 新增非空 `shop_id` 外键与 `(shop_id, status)` 索引；历史商品自动归属平台管理员默认店铺。
  - 管理后台 `/admin/sellers`：分页/关键字查询卖家、创建卖家（同时创建 `SELLER` 账号与店铺，用户名/店铺名重复返回 409）。
  - 卖家后台 `/seller/**` 与接口 `/api/seller/**`（仅 `SELLER`；原 M10 允许 `ADMIN`，后续权限收紧后管理员访问返回 403）：
    - 商品管理 `/seller/products`：仅能查看/新增/编辑/上下架/调整库存自己店铺的商品；跨店铺访问统一返回 404「商品不存在」；卖家上架无需审核，可直接 `ON_SALE` 展示到商城。
    - 评价回复 `/seller/reviews`：仅能查看/回复/删除自己店铺商品收到的评价，跨店铺返回 404「评价不存在」；平台管理员仍可在 `/admin/reviews` 管理处全部评价。
    - 聊天消息 `/seller/chat`：实时接收并回复买家咨询。
  - 商品公开接口（列表/详情）新增 `shopId`、`shopName`；商品详情展示店铺标签与「💬 联系卖家」入口。
- **实时聊天（WebSocket + STOMP）**：
  - 新增依赖 `spring-boot-starter-websocket`；STOMP 端点 `/ws`，简单 broker `/queue`、`/topic`，用户目的地 `/user/queue/chat`。
  - 鉴权：STOMP `CONNECT` 帧 `Authorization: Bearer <accessToken>`，由 `StompAuthChannelInterceptor` 复用 JWT 校验与 Redis 黑名单；连接 Principal 名称为用户 ID，消息按当前用户定向推送。
  - **消息先落库再推送**：REST 发送/已读签收在事务提交后（after-commit）通过 `SimpMessagingTemplate` 推送 `MESSAGE` / `READ` 事件到买卖双方；前端 STOMP 客户端带自动重连（每 3 秒）与最新 token。
  - 新增表：`chat_conversations`（买家、店铺、商品唯一会话，最后消息、双方未读数）、`chat_messages`（会话、发送人、发送角色、内容、已读时间）。
  - 买家接口 `/api/chat/**`（`USER` / `SELLER`，M12 起卖家同样可用）：会话列表、按商品发起/复用会话、历史消息分页/增量（`afterId`、`limit`）、发送消息、已读、未读总数。
  - 卖家接口 `/api/seller/chat/**`（`SELLER` / `ADMIN`，按店铺隔离）：会话列表、消息、发送、已读、未读总数；跨店铺会话返回 404「会话不存在」。
  - 前台 `/messages`：顶部导航新增「消息」与未读数角标；双栏聊天工作台支持会话列表、实时消息气泡、500/1000 字计数、Enter 发送、Shift+Enter 换行、自动滚动与连接状态提示。
  - 卖家后台 `/seller/chat`：会话列表（买家、商品、最后消息、未读角标），后台菜单显示聊天未读总数，同样支持实时收发。
  - 消息校验：去除首尾空白后 1–1000 字；只有会话参与者可读写；文本使用 Vue 插值展示防 XSS。
- **本地多角色联调提示**：登录态保存在浏览器 `localStorage`，同一浏览器窗口/普通标签页共享登录态。若需同时测试买家与卖家聊天，请使用「普通窗口 + 无痕窗口（或另一个浏览器）」分别登录；前端已监听 `storage` 事件同步跨标签登录态，切换账号后旧标签页会自动刷新角色并跳转到对应首页（不会停留在买家聊天页使用卖家身份而报 403）。
- **范围说明**：本期多卖家聚焦店铺/商品/评价/聊天的归属隔离与商品上架；下单与履约仍沿用平台统一订单（一次结算生成一个订单，平台管理员统一发货），尚未按店铺拆单或提供卖家订单/结算面板，后续可继续扩展。
- **启动/部署变化**：`V7__create_notifications_and_site_contents.sql` 创建通知与运营内容表并预置 3 个 Banner、1 条顶部公告、1 个欢迎弹窗；Vite 代理新增 `/ws`，云端 nginx 新增 `/ws` WebSocket 反代；本地 5 个开发测试数据已整理为完整演示商品（数码 / 影音数码 / 运动户外 / 箱包服饰；机械键盘 Pro / 无线降噪耳机 / 便携充电宝 / 轻量运动跑鞋 / 简约双肩包；真实描述、价格与评价文案）。

## 消息通知与运营内容（M11 扩展）

- **站内通知中心（Flyway V7 新增 `notifications`）**：
  - 通知类型：订单支付 `ORDER_PAID`、订单发货 `ORDER_SHIPPED`、订单取消 `ORDER_CANCELLED`（用户取消 / 超时自动取消区分文案）、订单完成 `ORDER_COMPLETED`、新评价 `REVIEW_RECEIVED`（通知卖家）、评价回复 `REVIEW_REPLY`（通知买家，仅首次回复生成，编辑回复不重复打扰）、聊天离线消息 `CHAT_MESSAGE`。
  - 触发时机：`PaymentService` 支付成功、`OrderService` 发货/确认收货、`OrderCancellationService` 取消订单、`ReviewService` 创建评价/首次回复评价、`ChatService` 发送消息时若接收方当前没有 WebSocket 会话在线则生成离线提醒；同一会话的未读聊天提醒合并为一条并更新为最新消息；买家/卖家调用会话已读接口时自动将该会话对应的聊天通知标为已读。
  - 接口（任意已登录用户，仅能操作自己的通知）：
    - `GET /api/notifications?page=&size=&unreadOnly=`：分页（按创建时间倒序，可选仅未读）
    - `GET /api/notifications/unread-count`：未读总数
    - `POST /api/notifications/{id}/read`：单条标已读（幂等；他人/不存在返回 404「通知不存在」）
    - `POST /api/notifications/read-all`：全部标已读并返回更新条数
  - 前端页面：
    - 商城顶部导航新增「通知」与未读角标，用户菜单新增「消息通知」；买家聊天入口文案改为「聊天」，避免与通知混淆。
    - 买家 `/notifications`、卖家 `/seller/notifications`、管理员 `/admin/notifications` 共用 `NotificationsView`：全部/未读标签切换、全部标为已读、分页、空态/错误重试、点击通知自动标已读并按 `link` 跳转（内部路径用 router，外链新窗口打开）。
    - 卖家后台菜单新增「消息通知」并显示未读数；卖家/管理员后台顶栏新增 🔔 通知入口与角标；头部徽标每 15 秒刷新并在路由切换、角色变化时刷新。
- **运营内容管理（Flyway V7 新增 `site_contents`）**：
  - 内容类型：`BANNER`（首页轮播）、`ANNOUNCEMENT`（顶部公告）、`POPUP`（欢迎弹窗）；字段包含标题（≤100）、副标题（≤150）、正文（≤2000）、图片地址、链接地址/文字、排序值（0–9999）、启用状态、生效开始/结束时间。
  - 校验：类型白名单；标题必填；公告/弹窗正文必填；链接/图片需以 `/`、`http://` 或 `https://` 开头；开始时间不能晚于结束时间；不存在返回 404「内容不存在」。
  - 公开接口（无需登录）：`GET /api/site-contents?type=BANNER|ANNOUNCEMENT|POPUP`，仅返回启用且在生效时间窗口内的内容，按 `sortOrder` 升序、`id` 倒序。
  - 管理接口（仅 `ADMIN`）：`GET/POST /api/admin/site-contents`、`GET/PUT/DELETE /api/admin/site-contents/{id}`、`PATCH /api/admin/site-contents/{id}/status`，支持类型/启用状态/关键字分页筛选。
  - 后台页面 `/admin/contents`（菜单「内容运营」）：内容列表、图片缩略图、链接、生效时间、状态与排序展示；新建/编辑弹窗含类型切换、图片预览、日期范围选择与校验；支持启用/停用与删除确认。
  - 前台联动：
    - 首页 Banner 优先读取后台启用的 `BANNER` 内容（图片背景 + 渐变遮罩 + 标题/副标题/按钮文字），接口无数据或失败时自动回退到原有内置静态专题轮播。
    - 商城顶部新增公告条，展示首条公告标题与公告数量，点击弹窗查看所有公告正文及可选跳转链接。
    - 买家进入商城后按 `POPUP` 内容弹出欢迎弹窗（标题、正文、可选图片与按钮），同一浏览器每天只展示一次（`localStorage` 按弹窗 ID + 日期记录）。
  - V7 预置内容：3 个 Banner（机械键盘 / 无线降噪耳机 / 便携充电宝，使用本地商品图并链接到对应商品详情）、1 条顶部公告、1 个欢迎弹窗。
- **买家端提示语与库存展示**：购物车/下单报错改为自然语言并隐藏库存与购物车数量（如「『商品名』库存不足，请减少购买数量后再试」）；前台商品卡、详情、购物车、结算和收藏页只展示「有货 / 暂时缺货 / 已售罄」，不再显示精确库存数字；卖家与平台后台保留库存数字用于运营。

## 统一账号与卖家资格（M12 扩展）

- **统一账号体系（Flyway V8 新增 `seller_applications`）**：
  - 所有账号统一使用 `/login` 登录、`/register` 注册；注册默认 `USER` 买家，注册后即可购物。旧登录路径 `/login/buyer`、`/login/seller` 自动重定向到 `/login` 并保留 `redirect` 参数。
  - `SELLER` 角色同时具备完整买家能力：购物车、结算、订单、收藏、联系卖家、买家聊天均对 `SELLER` 开放；前端 `isBuyer` 判断包含 `USER` 与 `SELLER`，`/api/chat/**` 允许 `USER` / `SELLER` 访问。
  - 登录信息返回 `shopId`；卖家申请审核通过后前端自动刷新资料并轮换登录令牌，无需手动退出即可进入卖家后台。
- **在线开店申请与审核**：
  - 买家在个人中心「卖家资格」页面（`/account/seller-application`）查看状态并提交店铺名称与简介；提交后状态为 `PENDING`，页面展示「审核中」与申请详情，支持刷新审核状态。
  - 申请校验：每个账号仅允许一个待审核申请；店铺名称不能与现有店铺或待审核申请重复；管理员账号无需申请；已开通卖家资格不可重复申请。
  - 平台管理员在 `/admin/sellers` 的「开店申请」标签页按待审核 / 已通过 / 已驳回 / 全部筛选并关键字搜索；可通过或填写原因驳回。通过后在事务内创建 `ACTIVE` 店铺、将申请人角色升级为 `SELLER`；驳回后买家可修改资料重新提交。
  - 审核结果写入站内通知（类型 `SELLER_APPLICATION`）：通过通知链接 `/seller/products`，驳回通知链接 `/account/seller-application` 并附带驳回原因。
- **交易与聊天边界**：
  - 卖家不能购买自己店铺的商品：加购、修改购物车数量、下单提交均校验商品所属店铺并返回友好提示；商品详情页对自有店铺商品禁用加购/立即购买并隐藏「联系卖家」。
  - 卖家不能与自己店铺发起买家会话（返回 400 提示），但可作为买家咨询其他店铺。
  - 卖家后台继续保留 `/seller/products`、`/seller/reviews`、`/seller/chat`、`/seller/notifications`，顶栏「返回商城」可随时回到商城继续购物；平台管理员仍可创建卖家账号、管理全部商品与审核申请。
- **接口**：
  - `GET /api/seller-applications/me`：当前账号最近一次开店申请（无申请时返回空数据）
  - `POST /api/seller-applications`：提交开店申请（`shopName`、`description`）
  - `GET /api/admin/seller-applications?page=&size=&status=&keyword=`：管理员申请分页与筛选
  - `POST /api/admin/seller-applications/{id}/approve`：通过申请并开通店铺
  - `POST /api/admin/seller-applications/{id}/reject`：驳回申请（`reviewRemark` 必填）

## 首页改版与演示目录扩充（M13 扩展）

- **首页与分类页改版（方案 B：首页发现页 + 分类中心）**：
  - 默认首页顺序：紧凑 Banner 轮播（200px）→ 「热销榜」Top3 横排紧凑卡片 → 「为你推荐」个性化推荐流；移除首页分类条、筛选工具栏和全部商品网格。
  - 「为你推荐」由前端读取本地最近搜索记录（最多 8 条）并合并热搜关键词，请求后端推荐接口按关键词匹配度加权排序；无搜索历史时使用热搜词与热销商品兜底；初始展示 8 件，点击「加载更多好物」每次追加 4 件、最多 16 件，加载完后引导前往分类页或展示「查看全部分类」。不展示销量、库存等内部数字，搜索关键词只在请求中传递、不落库。
  - 新增商品分类页 `/categories`：左侧分类导航（全部 + 5 个分类，窄屏变为横向滚动），右侧筛选工具栏（排序 / 价格区间 / 仅看有货）与商品网格；每页 12 件，支持点击「加载更多」与滚动接近底部自动加载；支持深链 `/categories?categoryId=...`，旧链接 `/?categoryId=...` 自动重定向到分类页。
  - 顶部「商品分类」由下拉菜单改为页面链接，导航包含「商品分类」「销量榜」；搜索结果页、销量榜、商品详情页保持独立。
  - 新增独立搜索结果页 `/search?keyword=...`：顶部搜索框提交、点击热搜或历史词条均进入该页面，不再复用首页下方商品区；页面包含结果标题、排序 / 价格区间 / 仅看有货筛选、分页商品网格（每页 12 件，不展示销量数字）与无结果引导；旧链接 `/?keyword=...` 自动重定向到 `/search`，清空搜索框返回首页。
  - 热门搜索与最近搜索从首页独立区块移入顶部搜索框：点击/聚焦搜索框弹出下拉菜单，包含「最近搜索」历史标签（可清空）与「热搜榜」排行榜（前 3 名高亮 +「热」标记、双列展示）；提交搜索或点击词条自动写入历史；搜索/分类筛选状态下隐藏 Banner 与热销区，结果直接展示。
  - **热搜榜真实统计（方案 3：动态统计 + 静态兜底）**：后端用 Redis ZSET（`flashmall:search:hot`）统计搜索次数，`POST /api/search/records` 对关键词执行 `ZINCRBY +1`，`GET /api/search/hot?limit=8` 仅按搜索次数倒序返回关键词列表（不向客户端暴露搜索次数）；动态数据不足时用内置兜底词补齐，Redis 异常时前端继续显示静态兜底词。已写入模拟搜索数据用于演示：机械键盘 68、耳机 54、咖啡 46、鼠标 39、香薰蜡烛 32、台灯 27、双肩包 25、跑鞋 18（次数仅保存在 Redis 用于排序）。
  - 热销榜由 4 个大卡缩为 Top3 横排小卡（销量前三、仅在有货商品中取），商品列表每页由 10 个提升为 12 个，首页可展示更多商品。
  - 新增独立销量榜页面 `/sales-ranking`：按累计销量展示前 10 个在售商品，采用排行列表样式（前 3 名特殊配色徽章），展示分类、店铺、价格与有货状态，不额外展示销量/库存等内部数字；支持加入购物车，点击整行或「查看详情」进入对应商品详情页继续购买；首页「查看销量榜」与顶部导航「销量榜」均可进入。
  - 响应式：≤1080px 商品 3 列，≤820px 热销 1 列、商品 2 列，≤520px 热销/商品单列。
- **演示卖家和商品扩充（本地 + 云端一致）**：
  - 新增 6 张 Pexels 演示图：鼠标、蓝牙音箱、智能手表、香薰蜡烛、保温随行杯、帆布托特包（详见 [docs/demo-images.md](demo-images.md)）。
  - 新增 2 个卖家账号：`seller2 / seller123`（潮流数码二店：无线静音鼠标、桌面蓝牙音箱、轻智能运动手表）与 `seller_lifestyle / seller123`（慢生活杂货铺：香薰蜡烛、不锈钢保温随行杯、简约帆布托特包）。
  - 本地补齐居家生活馆 3 个商品、咖啡文创馆 4 个商品，并将本地分类统一为 5 个（数码 / 家居生活 / 服饰鞋包 / 食品饮料 / 图书文创）；本地与云端共 6 个卖家店铺，后续又新增 4 个商品（真无线蓝牙耳机、陶瓷马克杯、原木桌面台灯、防滑瑜伽垫）扩充至 22 个在售商品，演示销量也已补齐，热销榜可展示多店铺商品。
- **验证**：前端 `pnpm build` 通过；本地浏览器验证首页为 Banner → 热销榜 → 为你推荐（初始 8 件、加载更多追加）、无首页分类条和全部商品区；分类页 `/categories` 左右布局、分类切换、筛选、加载更多与滚动加载正常；搜索页、热搜下拉、销量榜正常；后端全量 27 个测试通过；云端同步部署并核对商品/卖家数据。

## 优惠券与年终好物节（M14 扩展）

- **数据库（Flyway V9 + V10）**：
  - V9 新增 `coupons`（名称、使用门槛、优惠金额、发行/已领数量、领取起止时间、使用起止时间、说明、启停状态）与 `user_coupons`（用户、优惠券、状态 `UNUSED/LOCKED/USED/EXPIRED`、关联订单与锁定单号、领取/使用时间，唯一索引 `(user_id, coupon_id)` 防重复领取）；`orders` 新增 `original_amount`、`discount_amount`、`user_coupon_id`、`coupon_name` 快照字段并回填历史订单商品金额。
  - V10 将现有年终好物节公告的链接指向活动页 `/campaign/year-end` 并预置 3 张演示券：满 100 减 15（200 张）、满 200 减 30（100 张）、无门槛 5 元券（300 张）。
- **优惠券规则**：满减券与无门槛券统一模型（门槛为 0 即无门槛），全场通用，一单限用一张，每人每券限领 1 张，单笔订单优惠金额不超过商品金额；领取需在领取时间段内且券未过期，使用需在有效期内并达到门槛。
- **领券并发与状态机**：
  - 领券先由 Redis Lua 原子校验限领标记与剩余库存并扣减（库存键缺失时按数据库剩余数量懒初始化），数据库 `claimed_count < total_quantity` 条件递增与 `(user_id, coupon_id)` 唯一索引兜底；数据库失败时释放 Redis 占位，Redis 不可用时降级数据库校验。
  - 下单提交时校验并锁定优惠券 `UNUSED -> LOCKED`（绑定订单号），异步落库后关联订单 ID；落库失败或提交异常自动释放；支付成功在支付事务内核销为 `USED`；手动取消与超时取消在取消事务内返还为 `UNUSED`，可再次使用；未使用且超过有效期的券在「我的优惠券」展示为 `EXPIRED`。
  - 订单保存商品金额、优惠金额、实付金额与优惠券名称快照，订单详情展示商品金额、优惠券抵扣与实付金额。
- **接口**：
  - 公开 `GET /api/coupons`：活动券列表（返回领取状态 `claimState` 与是否已领，不返回发行数量、已领数量等内部数据）；
  - 登录 `POST /api/coupons/{id}/claim` 领券、`GET /api/coupons/mine` 我的优惠券、`GET /api/coupons/checkout?amount=` 结算页可用券列表（标记是否达到门槛）；
  - 管理员 `GET/POST /api/admin/coupons`、`PUT /api/admin/coupons/{id}`、`PATCH /api/admin/coupons/{id}/status` 分页筛选、新建、编辑、启停；
  - `POST /api/orders` 请求体新增可选 `userCouponId`。
- **前端页面**：
  - 顶部公告条继续复用 `site_contents` 的 `ANNOUNCEMENT` 内容，点击首条公告直接跳转活动页，右侧新增关闭按钮；关闭后按公告 ID + 本地日期记录在 `localStorage`，当天不再展示、次日自动恢复；顶部导航新增「领券中心」，用户下拉与个人中心菜单新增「我的优惠券」。
  - `/campaign/year-end` 年终好物节活动页：活动主视觉、领券区（领取/已领取/已抢光/未开始/已结束状态与登录引导）、活动精选好物（复用推荐接口与 `ProductCard`）、分类页与销量榜入口；页面不展示库存、销量、搜索次数等内部数字。
  - `/account/coupons` 我的优惠券：全部/未使用/使用中/已使用/已过期筛选与状态说明，提供去使用与去领券入口。
  - `/checkout` 结算页新增优惠券选择区与订单摘要优惠金额/实付金额试算（默认自动选中优惠力度最大的可用券，可切换为不使用）；提交订单携带选中的 `userCouponId`，优惠券失效或门槛校验失败时自动刷新可用券与金额。
  - `/orders/:id` 订单详情展示商品金额、优惠券名称与抵扣金额、实付金额。
  - `/admin/coupons` 管理后台优惠券页面：状态/关键字筛选、分页、新建/编辑弹窗（门槛、优惠金额、发行数量、领取与使用时间、说明与校验）、启停切换。
- **验证**：新增 `CouponIntegrationTest` 3 个集成测试（领券限领/库存/结算可用状态与管理校验、下单锁券→支付核销 / 取消与超时返还→再次使用、6 人并发抢 3 张不超发）；后端全量 30 个测试通过，前端 `pnpm build` 通过；本地浏览器验证公告跳转活动页与关闭后当天隐藏（刷新后仍隐藏）、活动页 3 张券领券状态切换为「已领取/去使用」、我的优惠券状态展示、结算页自动选券与优惠/实付试算（¥129 → -¥15 → ¥114，可切换不使用优惠券）、后台优惠券列表与新建弹窗字段正常；本地 API 冒烟验证下单锁券 → 取消返还；云端部署后 Flyway V9/V10 执行成功、`/api/coupons` 返回 3 张活动券且不泄露发行/已领数量、年终公告链接指向 `/campaign/year-end`、管理员优惠券分页 3 条、活动页/我的优惠券/后台优惠券 SPA 路由与新前端 chunk 均正常，云端 22 件商品数据保持不变。

## 体验调整：下线首次访问欢迎弹窗

- 移除 `StoreLayout` 中首次进入商城自动弹出的欢迎弹窗（`POPUP` 内容拉取、弹窗模板与样式），首次访问直接进入商城首页，不再被推荐弹窗遮挡；后台内容运营保留 `POPUP` 类型作为预留配置，不再向前台展示。
- 公告条、公告详情弹窗、活动入口与关闭按钮保持不变。

## 限时秒杀活动（M15 扩展）

- **数据库（Flyway V11）**：
  - 新增 `seckill_activities`（活动名称、商品、秒杀价、总数量、已抢数量、每人限购、开始/结束时间、说明、启停状态）、`seckill_user_quotas`（`(activity_id, user_id)` 唯一，记录用户已占用名额）、`seckill_orders`（活动/用户/订单号/订单 ID/商品/秒杀价/数量/状态 `RESERVED/CONFIRMED/RELEASED`）。
  - `orders` 增加 `seckill_activity_id`、`seckill_name` 快照字段；预置 2 场演示秒杀：机械键盘 Pro（¥159，20 件，每人限购 1 件）与防滑瑜伽垫（¥99，20 件，每人限购 1 件），有效期 7 天。
- **秒杀规则**：活动需在启停启用且开始/结束时间窗口内；秒杀价必须低于商品原价；秒杀总量不能超过商品当前可售库存；每人限购数量不能超过秒杀总量。下单时校验商品匹配、限购与活动状态；秒杀订单按秒杀价生成订单项快照（`originalAmount` 为秒杀价合计），支持叠加优惠券（优惠券门槛按秒杀价合计计算）。
- **高并发与状态流转**：
  - 秒杀名额预占使用 Redis Lua 原子完成：`flashmall:seckill:stock:{activityId}` 库存键懒初始化并扣减，`flashmall:seckill:users:{activityId}` 哈希记录每人已占数量并校验限购；Redis 异常时降级数据库。
  - 数据库兜底：`seckill_activities.claimed_count + 数量 <= total_quantity` 条件递增；`seckill_user_quotas` 通过 `INSERT IGNORE` + `used_quantity + 数量 <= limit` 条件递增防超买；`seckill_orders` 记录预占，任一步失败补偿 Redis 占位并回滚事务。
  - 下单同时沿用现有商品库存 Redis 预扣与数据库扣减，秒杀商品与普通订单共享真实库存；秒杀下单不会清空用户购物车中的同商品。
  - RabbitMQ 异步落库成功后 `seckill_orders` 关联订单并置为 `CONFIRMED`；提交失败、异步落库失败、用户取消或 30 分钟超时取消时在事务内释放名额（状态 `RELEASED`、扣减 `claimed_count` 与用户配额，提交后释放 Redis 占位）；支付成功沿用正常支付/销量累计流程，名额保持占用。
- **接口**：
  - 公开 `GET /api/seckill/activities`、`GET /api/seckill/activities/{id}`：返回活动、商品、原价、秒杀价、每人限购、起止时间与展示状态（`UPCOMING/RUNNING/SOLD_OUT/ENDED`），不返回总数量、已抢数量与库存。
  - 管理员 `GET/POST /api/admin/seckill/activities`、`PUT /api/admin/seckill/activities/{id}`、`PATCH /api/admin/seckill/activities/{id}/status`；
  - `POST /api/orders` 新增可选 `seckillId`（一次仅允许一件秒杀商品，数量需在每人限购内）。
- **前端页面**：
  - 顶部导航新增「秒杀」入口，新增 `/seckill` 限时秒杀专区：活动主视觉、进行中/即将开始/已抢光状态与倒计时、秒杀价与原价对比、每人限购说明、立即抢购（未登录先登录并回跳结算页），不展示内部库存/限量剩余数量。
  - `/checkout` 支持秒杀结算模式（`?seckillId=&quantity=`）：展示秒杀商品、秒杀价与原价、限购说明，复用地址、优惠券与金额试算；活动未开始/已抢光/已结束/自有店铺商品会显示不可提交原因；提交订单携带 `seckillId`。
  - `/orders/:id` 订单详情在订单信息中展示秒杀活动名称。
  - `/admin/seckill` 后台秒杀活动管理：状态/关键字筛选、分页、新建/编辑弹窗（商品选择、秒杀价、秒杀数量、每人限购、活动时间、说明与校验）、启停切换、限量/已抢/限购数据展示。
- **验证**：新增 `SeckillIntegrationTest` 4 个集成测试（管理端校验与公开视图不泄露内部数量、秒杀价下单/叠加优惠券/每人限购/取消返还/不影响购物车、5 人并发抢 2 件恰好 2 单且库存准确、取消与超时取消释放名额）；后端全量 `34` 个测试通过，前端 `pnpm build` 通过；本地浏览器联调 `/seckill` 展示 2 场进行中秒杀与倒计时且不展示内部数量、点击「立即抢购」进入 `/checkout?seckillId=...` 秒杀结算（秒杀价 ¥159、原价 ¥229、限购 1 件），提交订单后订单详情展示「秒杀活动」与实付金额 ¥159，取消后活动已抢数量恢复为 0、商品库存恢复；后台 `/admin/seckill` 列表与新建活动弹窗字段正常；云端部署后 Flyway V11 执行成功，`/api/seckill/activities` 返回 2 场活动且不含总数量/已抢数量/库存字段，管理员秒杀分页 2 条、云端 22 件商品数据保持不变，秒杀专区/后台秒杀/秒杀结算 SPA 路由与新前端 chunk（入口 `index-BXEQZI6K.js`）均正常。

## 体验调整：登录页精简与管理员权限边界

- **登录页精简**：`/login` 改为居中的简洁登录卡片，仅保留 FlashMall 品牌、登录标题、用户名/密码输入、登录按钮、注册入口与返回商城链接；移除了左侧大段宣传文案、卖点列表与管理员提示等冗余信息；`/register` 后续也统一为相同的简洁卡片风格。
- **管理员不再拥有卖家功能**：
  - 前端 `canAccessSeller` 仅对 `SELLER` 为真；商城用户菜单不再向管理员展示「卖家后台」；个人中心菜单对管理员隐藏「卖家资格」（仅保留个人资料与密码管理），相关路由对管理员拦截并回到平台管理后台；管理员访问 `/seller/**` 提示并跳转 `/admin/dashboard`。
  - 后端 `SecurityConfig` 将 `/api/seller/**` 权限收紧为仅 `SELLER`（`ADMIN` 访问返回 403）；管理员仍通过 `/api/admin/**` 管理全部商品、评价、分类、卖家、内容、优惠券与秒杀活动。
- **管理员仅浏览商城页面**：购物车、结算、订单、地址、收藏、优惠券、聊天、卖家资格等买家页面路由补充 `requiresBuyer`，管理员访问会被拦截并回到管理后台；商品详情隐藏购买数量/加购/立即购买/收藏/联系卖家并展示「仅支持浏览商品信息」提示；商品卡片、首页热销榜、销量榜、秒杀专区的加购/抢购按钮对管理员禁用并显示「仅浏览」或「仅限买家参与」。管理员仍可正常浏览首页、商品分类、搜索结果、销量榜、秒杀专区、年终活动页与商品详情。
- **验证**：前端 `pnpm build` 通过；后端定向测试 `SellerApplicationIntegrationTest`、`SellerChatIntegrationTest`（含管理员访问 `/api/seller/products` 返回 403 断言）共 6 个测试通过；本地浏览器验证 `/login` 为简洁登录卡片（仅品牌、账号密码、登录、注册与返回商城），管理员商城导航不含购物车/订单/聊天/卖家入口，用户菜单仅「平台管理后台/消息通知/退出登录」，商品卡片与热销按钮为「仅浏览」禁用状态，商品详情仅显示浏览提示、无购买/收藏/联系卖家操作，访问 `/seller/products` 与 `/cart` 均提示并回到 `/admin/dashboard`；本地接口验证管理员 `/api/seller/products` 403、卖家 200、管理员商品管理与公开商品接口 200；云端部署后前端入口更新为 `index-WHDAbulK.js`，云端管理员访问 `/api/seller/products` 403、卖家 200、管理端与公开商品接口 200，登录页/首页/秒杀/管理后台 SPA 路由与新资源均正常。

## 修复：结算页新填写地址自动保存到地址簿

- **问题**：用户在结算页选择「使用新地址」或手动修改收货信息后提交订单，地址只随订单快照保存，未写入个人地址簿，下次下单无法从已保存地址中选择。
- **修复**：
  - `CheckoutView` 在提交订单成功后，如果当前地址不是已选中的地址簿地址且与现有地址不重复，则调用 `POST /api/user/addresses` 自动保存；地址簿为空时首个地址自动设为默认地址，有默认地址时作为普通地址追加，不改变原默认地址。
  - 保存前按「收货人 + 电话 + 地址」与已加载地址簿去重；已选择地址簿地址且未修改时不重复保存；保存失败（如地址数量已达 20 个上限）仅提示「新地址暂未保存到地址簿，请稍后在个人中心手动添加」，不阻塞订单提交。
  - 收货信息区域新增提示「填写的新地址会在下单后自动保存到地址簿，下次可直接选择」。
- **验证**：前端 `pnpm build` 通过；本地浏览器使用新用户（无地址）直接结算并填写新地址，提交订单后地址簿新增 1 条且为默认地址，订单收货信息一致；随后再次下单自动选中已保存地址，提交后地址簿仍为 1 条（无重复保存）。

## 体验调整：顶部导航栏三栏布局

- 商城顶部栏改为「左 / 中 / 右」三栏横向单行结构：
  - 左侧：FlashMall 品牌 + 商城浏览导航（首页、商品分类、销量榜、秒杀、领券中心）；
  - 中间：商品搜索框与最近搜索/热搜榜下拉面板；
  - 右侧：头像用户菜单或登录/注册按钮；我的订单、购物车、我的聊天、消息通知等个人功能统一收进头像下拉菜单，不再占用顶部导航，并在菜单项内显示聊天/通知未读与购物车数量徽标，头像同步显示小红点提示。
- 压缩导航字号/间距/品牌图标尺寸，使常见 960px 左右窗口也能保持左中右单行横向布局；顶部通知入口也已移入头像菜单，左侧仅保留 5 个商城浏览导航项（实测 969px 窗口头部高度 64px、左导航/中间搜索/右侧头像同一行无换行）；≤940px 才折行为品牌+个人区、搜索、导航三行，≤560px 进一步收紧。

## 体验打磨：注册页、头像菜单提示、商品详情活动、地址反馈与窄屏适配

- **注册页统一简洁风格**：`/register` 改为与登录页一致的居中简洁卡片（品牌、标题、用户名/昵称/密码/确认密码、注册按钮、登录与返回商城链接），移除原左右宣传面板。
- **头像菜单未读/数量提示**：我的订单/购物车/我的聊天收进头像菜单后，在「我的聊天」「消息通知」「购物车」菜单项右侧显示未读/数量徽标；头像右上角在存在购物车商品、聊天未读或通知未读时显示小红点，管理员仅按通知未读显示红点。
- **商品详情活动信息**：商品详情同时拉取进行中的秒杀活动与活动优惠券，新增活动卡片：
  - 秒杀卡片展示秒杀价、原价、活动状态与每人限购，进行中显示「立即抢购」（直达秒杀结算，管理员禁用），即将开始/已结束可跳转秒杀专区；已抢光禁用。
  - 优惠券卡片展示活动券概要（满减/无门槛）与「去领券」入口。
- **结算页地址保存反馈与默认地址**：新地址保存成功后提示「下单成功，新地址已保存到地址簿，请在 30 分钟内支付」；已有地址时，新地址表单增加「将新地址设为默认地址」勾选项，勾选后保存的新地址自动成为默认地址并取消原默认标记；保存失败仍只提示不影响下单。
- **窄屏（390px）检查与修复**：通过 Edge CDP 390×844 视口逐页检查首页、登录、注册、商品详情、秒杀、活动页、分类页、销量榜、买家结算/订单/购物车、后台秒杀/优惠券/看板，除轮播内部元素与后台横向可滚动侧栏外无页面横向溢出；修复分类页在窄屏下因左侧分类横向列表撑开 Grid（`1fr` 最小宽度为内容宽度）导致页面布局视口被撑到 643px 的问题，改为 `minmax(0, 1fr)` 并给 `.category-side` 增加 `min-width: 0`，修复后分类页视口与滚动宽度均为 390px、分类列表在自身容器内横向滚动。

## 头像菜单：我的订单未处理数量提示

- 后端新增 `GET /api/orders/active-count`：统计当前用户状态为 `PENDING_PAYMENT`、`PAID`、`SHIPPED` 的订单数量，已完成与已取消订单不计入。
- 前端 `StoreLayout` 在刷新头部徽标、路由切换及每 15 秒轮询时同步未处理订单数；支付/取消/确认收货接口成功后触发 `flashmall:orders-changed` 事件立即刷新；头像菜单「我的订单」显示数字徽标（超过 99 显示 99+），存在未处理订单时头像小红点同步提示。
- 集成测试 `TradeApiIntegrationTest` 增加断言：新订单创建后未处理数量为 1，确认收货完成后归零。

## 首期 MVP 范围

- 用户：注册 / 登录、商品分类与列表、商品详情、购物车
- 交易：下单、模拟支付、取消订单（待支付可取消，30 分钟超时自动取消）、订单查询
- 履约：后台商品上下架、库存查看/调整、订单发货；用户确认收货
- 评价：已完成订单可对每个商品评价一次（1–5 星 + 文字），商品详情展示评价
- 暂不做：真实支付/退款、物流跟踪、秒杀活动页、多商户/多仓库

## 高并发验收口径（草案）

| 指标 | 目标 |
|---|---|
| 商品读接口 | 10,000 QPS，P99 < 200ms，错误率 < 0.1%，缓存命中率 ≥ 95% |
| 下单写接口 | 2,000 TPS，P99 < 500ms，0 超卖，重复请求不生成重复订单 |
| 验证方式 | 先本机拿基线，最终在云服务器复测 |


## 验证

```bash
# 后端编译 + 单元测试 + Testcontainers 集成测试（需 Docker 运行中）
cd backend && mvn -B test

# 前端类型检查 + 构建
cd frontend && pnpm build

# Compose 配置校验
cd deploy && docker compose config

# k6 压测（Docker 版 k6，详见 ../bench/README.md）
docker run --rm -v "${PWD}\bench\k6:/scripts" grafana/k6 run -e RATE=10000 /scripts/product-read.js
docker run --rm -v "${PWD}\bench\k6:/scripts" grafana/k6 run -e RATE=2000 /scripts/order-submit.js
```

当前自动化测试：后端 `mvn -B -ntp test` 共 37 个测试（权限/目录、账号与手机号注册/验证码/双登录、商品排序筛选与销量累计、交易生命周期、超时取消、并发不超卖、幂等、缓存一致性、滑动窗口限流、Prometheus 抓取、用户中心资料/密码/地址簿/收藏、评价回复与看板聚合、多卖家创建与商品/评价隔离、买卖聊天与 STOMP 鉴权、运营内容 CRUD 与公开生效窗口、通知中心订单/评价/离线聊天与已读联动、统一账号与开店申请审核/驳回重提、热搜榜 Redis 统计与静态兜底、个性化商品推荐关键词加权、优惠券并发领取/结算试算与下单锁券核销返还联动、秒杀管理校验/限购并发/订单价格与名额释放、多规格 SKU 商品/购物车/订单/取消/库存调整全链路与秒杀绑定规格/返还库存），全部通过。

## 云服务器部署（当前 4C8G）与本地监控

- **云服务器部署**：推荐把后端 + MySQL + Redis + RabbitMQ 全部放在 4C8G 云服务器上，按 [deployment-4c8g.md](deployment-4c8g.md) 分配内存与 JVM 参数；本地电脑只运行 k6 压测和监控，避免占用云端资源。2C4G 最低配建议保留在 [deployment-2c4g.md](deployment-2c4g.md)。
- **本地监控栈**：
  ```powershell
  docker compose -f deploy/monitoring/docker-compose.yml up -d
  ```
  - Prometheus：<http://localhost:9090>（默认抓取本机后端；抓取云服务器时修改 `deploy/monitoring/prometheus.yml` 的 target，推荐走 SSH 隧道）
  - Grafana：<http://localhost:3000>（`admin / admin123`），已预置 **FlashMall 高并发总览** 仪表盘（QPS、P95/P99、5xx 错误率、缓存命中率、受理/落库、库存预扣、限流拒绝、JVM 堆等）
  - 已在本机实际启动验证：Prometheus 目标 UP，Grafana 数据源与 10 个面板的仪表盘自动加载；国内网络拉取镜像可用 `$env:MONITORING_REGISTRY='docker.m.daocloud.io'`（见 [deploy/monitoring/README.md](../deploy/monitoring/README.md)）。
- **当前本机运行服务**：Docker Desktop 中 `flashmall-mysql/redis/rabbitmq`（基础设施）、`flashmall-prometheus`、`flashmall-grafana` 运行中；本地后端（`http://localhost:18080`）与 Vite 开发服务器（`http://localhost:5173`）保持运行供试用。统一登录入口 `/login`，本地演示账号：管理员 `admin / admin123`、卖家 `seller / seller123`、`seller2 / seller123`、`seller_lifestyle / seller123`、示例买家 `chatbuyer_2ft517 / pass1234`（也可自行注册买家并在个人中心申请开店）；本地 5 个分类、6 个卖家店铺、22 个演示商品已整理完毕，便于调试首页推荐、分类加载更多与交易流程。
