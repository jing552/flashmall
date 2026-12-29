# FlashMall 决策记录

> 本文件记录项目从 M0 到 M17 的关键技术/产品决策、方案取舍与问题复盘；功能清单见 [features.md](features.md)，接口规则见 [api.md](api.md)，推进与验证见 [progress.md](progress.md)。

## 决策速览

| 主题 | 结论 | 详见章节 |
|---|---|---|
| 总体架构 | 模块化单体 + 前后端分离，按瓶颈渐进演进 | 项目目标、M2 |
| 后端与数据 | Java 21 + Spring Boot 3.5 + MySQL 8 + Flyway + MyBatis-Plus | 技术选型、M3 |
| 高并发交易 | Redis + Lua 预扣库存、数据库条件更新兜底、RabbitMQ 异步下单、幂等与限流 | M5、M6 |
| 读性能 | Caffeine L1 + Redis L2 两级缓存、全局版本失效、空值/抖动/防击穿 | M5、M6 |
| 权限与账号 | 统一登录；`USER/SELLER/ADMIN` 分权；卖家保留买家能力；管理员仅管理与浏览 | M12、登录与管理员权限边界 |
| 多卖家与互动 | 店铺隔离商品/评价/聊天，WebSocket + STOMP 实时聊天，站内通知中心 | M10、M11 |
| 营销能力 | 优惠券状态机与 Redis Lua 防超发；限时秒杀 Redis Lua + 配额表防超卖/限购 | M14、M15 |
| 商品规格 | 完整多规格 SKU：规格属性组合独立价格/库存/图片，购物车、订单、库存与秒杀精确到 SKU | M16 |
| 注册与登录 | 「用户名」统一改名「账号」；账号+手机号注册；Redis 验证码与演示固定码 111111；账号或手机号+密码登录 | M17 |
| 前端体验 | 简洁登录/注册、三栏顶部导航、活动信息透出、地址自动保存、窄屏适配 | M13、体验打磨、顶部导航、地址保存 |
| 部署与监控 | 云端 4C8G 单机部署，nginx 前端 + 反代；Prometheus/Grafana + k6 压测 | M6、部署文档 |

## 2026-12-29：`ai-service` 合并 main 并部署云端（V28）

- **合并与发布**：`ai-service` 合并到 `main`（merge commit `2b54b01`）并推送；部署前完成本地真实 DeepSeek/百炼冒烟（验证知识库检索、`recommend_products`、`cancel_order` 真实工具调用与确认执行），密钥只通过本地忽略的 `backend/.env.local` / 云端 env 注入，未入库、未打印。
- **部署**：云端备份旧 jar `flashmall-app.jar.bak-20261229182553`、env `flashmall.env.bak-20261229182553`、数据库 `flashmall-db-bak-20261229182553.sql.gz`；Flyway V28 生效、健康 `UP`、前端入口 `index-Bb6_p_ym.js`；nginx SSE 配置保持不变；云端 10 篇知识文档继续使用百炼 v4 向量、53 商品与 27 子单不变。
- **验证边界**：云端验证了健康、静态资源/SPA、游客 401、买家 AI config/profile 与数据库版本/数据；按用户要求不主动在云端执行真实 Token 消耗调用（后续需另行确认），云端默认管理员/卖家凭据不可用未做猜测。

## 2026-12-29：`ai-service` P2 可观测性与成本控制

- **运行统计**：新增 `AiAdminStatsService` 与 `GET /api/admin/ai/stats?days=7`（仅 ADMIN），返回今日会话/用户提问/助手消息数、模型调用成功/失败/Token（输入/输出/总）/平均耗时、工具调用与失败/平均耗时、确认动作各状态数、知识检索次数/平均耗时、近 N 日调用趋势与今日热门工具 Top 8；数据全部来自既有 `ai_*` 表与 `ai_knowledge_retrieval_logs`，不新增表。管理员 `/admin/ai-knowledge` 页面顶部增加「AI 运行概览」卡片展示今日指标与热门工具并支持刷新。
- **成本控制**：新增 `AiCostGuard` 基于 Redis 记录每用户每日模型 Token 用量（`flashmall:ai:tokens:day:{userId}:{yyyyMMdd}`，保留 2 天），`AI_DAILY_TOKEN_LIMIT` 默认 `300000`；`/api/ai/chat` 与确认接口在限流后校验配额，超出返回 429「今日 AI 服务额度已用完，请明天再试」；模型调用结束后累加 `total_tokens`；Redis 异常 fail-open 不阻断正常对话。响应仍为统一 JSON，不暴露内部实现。
- **测试**：`AiCustomerServiceIntegrationTest.aiAdminStatsAndDailyTokenBudgetWork` 覆盖管理员统计接口结构与权限（卖家 403/游客 401）、Token 配额耗尽后 429 JSON 提示。

## 2026-12-29：`ai-service` P1 工具效率、画像推荐与写工具扩展

- **读工具效率**：`AiToolSupport` 增加工具调用计数/耗时指标（`flashmall.ai.tool.calls`、`flashmall.ai.tool.latency`）与单轮读缓存（`readCached`），同一轮内重复调用 `list_categories`、`get_user_profile` 直接复用 JSON 并记录 `flashmall.ai.tool.cache`；不跨轮缓存，避免数据陈旧。
- **画像推荐**：新增只读工具 `recommend_products(keyword?, limit?)`，自动读取当前用户画像的偏好分类/品牌/预算范围，在售商品按品牌匹配、分类匹配、有货与销量排序返回推荐理由（`recommendReason`），画像为空时退化为销量推荐；系统提示词引导无明确筛选条件时直接调用一次完成推荐。
- **更多写工具**：新增 `cancel_order(orderId)`（取消本人待支付订单，复用 `OrderCancellationService.cancelByUser`，幂等）与 `confirm_receipt(orderId, subOrderId)`（确认本人某一店铺已发货子单收货，复用 `OrderService.confirmSubOrder`）；均纳入 `WRITE_TOOLS` ASK 确认卡片，新增预览卡片与 `get_order_detail.subOrders[].subOrderId` 字段；写工具由 7 个扩展到 9 个。
- **测试**：`AiCustomerServiceIntegrationTest.aiRecommendProfileCancelAndConfirmReceiptWork` 覆盖画像推荐（工具调用、推荐理由、商品链接）、取消待支付订单确认执行与状态流转、确认收货确认执行与父/子单完成状态。

## 2026-12-29：`ai-service` P1 RAG 质量与知识库管理二期（V28）

- **分支边界**：优化全部在 `ai-service` 分支进行，`main` 与云端保持已部署 V27；密钥仍只存本地 `.env.local` / 云端 env，不新增外部服务与密钥。
- **混合检索与 Rerank**：`AiKnowledgeSearchService` 改为向量 + 关键词混合打分（向量权重 0.7、关键词 0.3；向量分 ≥ `minScore` 或关键词分 ≥ 0.35 即可入选），关键词分由查询片段在标题/正文中的覆盖度 + 短语命中构成；Embedding 调用异常时自动降级为关键词检索而不是整体失败；检索后再按标题覆盖度与短语命中做本地 Rerank（不额外调用模型，控制延迟与成本）。新增规则化查询改写 `AiQueryRewriter`（去礼貌前缀/疑问语气词、常见售后/积分/物流同义扩展），不改写原始向量查询以保持语义向量稳定。
- **检索日志（V28）**：新增 `ai_knowledge_retrieval_logs` 记录原始查询、改写后查询、过滤条件、命中数、最高分、耗时、Embedding Provider/模型与命中摘要 JSON（写入失败只告警不阻断检索）。
- **评估集**：新增 `backend/flashmall-app/src/main/resources/ai/retrieval-eval.json`（8 条 FAQ/售后规则评估用例）与 `AiKnowledgeEvalService`，统计各用例命中标题、通过率与耗时；本地 mock 混合检索评估 8/8 通过。
- **知识库管理二期（API + 页面）**：管理员新增 `GET/POST/PUT/DELETE /api/admin/ai/knowledge/docs`、`PATCH /docs/{id}/status`、`POST /reindex`、`GET /logs`、`GET /eval`，前台新增 `/admin/ai-knowledge` 页面（筛选、新建/编辑、启停、删除、重建索引、检索评估与日志弹窗）；卖家新增 `GET/PUT /api/seller/ai/knowledge/rule` 与 `/seller/ai-rule` 页面选择本店优先使用的平台售后规则模板（未选择时使用全部模板）。保留 SQL 维护兼容。
- **测试**：新增 `AiQueryRewriterTest` 与 `AiCustomerServiceIntegrationTest` 的混合检索/日志/评估、知识库管理 CRUD/重建/日志/评估/卖家规则选择/权限用例；Playwright 新增管理员知识库维护与卖家规则选择 2 个用例。

## 2026-12-29：AI 用户画像方案 A（`feature/ai-customer-service`，V27）

- **范围与原则**：用户选择先实现方案 A 结构化画像，随后明确画像保存在服务端即可，不在个人中心提供用户修改入口；AI 不自动推断或记录敏感信息；手机号/地址不存明文，只存用户地址 ID，工具返回脱敏展示。
- **数据表（V27）**：新增 `ai_user_profiles`（`user_id` 主键、`preferred_categories`/`preferred_brands` JSON 字符串、`budget_min`/`budget_max` DECIMAL(10,2)、`preferred_specs`、`communication_style`=`CONCISE`/`BALANCED`/`DETAILED`、`after_sales_preference`、`preferred_address_id`、时间），无数据时返回默认空画像（`configured=false`）。
- **接口与 AI**：`GET/PUT/DELETE /api/ai/profile`（仅 USER/SELLER，ADMIN 403）作为服务端维护接口，不提供个人中心页面/菜单/路由；AI 侧新增只读工具 `get_user_profile`（`READ_TOOLS` ALLOW），系统提示词要求在商品推荐/个性化建议/询问偏好时读取画像，并按 `communicationStyle` 调整表达。
- **测试**：`AiCustomerServiceIntegrationTest.userProfileCrudAndMockAgentToolWork` 覆盖默认空画像、保存与脱敏地址返回、预算/风格/地址校验、管理员 403、mock Agent 调用 `get_user_profile` 及审计、清除；Playwright 验证个人中心无「AI 偏好」入口、服务端保存画像后 AI 可读取。

## 2026-12-29：AI 知识库 RAG 第一阶段（`feature/ai-customer-service`，V25–V26）

- **用户确认方案**：知识范围包括平台 FAQ、平台多份售后规则模板（供商家后续选择）和商品说明（每个商品可关联多份文档）；向量存储先走轻量自建方案 A（MySQL 存文档/分块/向量），暂不引入 Qdrant；向量先用 E2E mock 假向量，跑通后再接外部 Embedding API；知识管理首版只通过 SQL 维护，不做管理员/卖家后台页面。
- **数据表（V25）**：`ai_knowledge_docs`（`doc_type`=`PLATFORM_FAQ`/`AFTER_SALES_RULE`/`PRODUCT_DESCRIPTION`、`owner_type`、`shop_id`、`product_id`、`title`、`content`、`source_url`、`is_template`、`status`、`version`、`indexed_version`）；`ai_knowledge_chunks`（分块内容、embedding JSON、provider/model、token 数，随文档级联删除）；`ai_shop_rule_selections`（预留店铺售后规则选择，后续接卖家接口）。V26 SQL 种子写入 2 篇平台 FAQ、3 份售后规则模板，并为已有前 5 个在售商品生成商品说明文档。
- **索引与检索**：新增 `AiEmbeddingProvider` SPI 与 `AiEmbeddingResolver`，首版 `MockAiEmbeddingProvider` 使用确定性字符/词哈希向量（512 维、L2 归一化），供本地/E2E 使用；`AiKnowledgeIndexer` 在启动及每次检索前增量扫描 `indexed_version < version` 的文档，按标题/段落分块（默认 400 字、重叠 60 字）生成向量并替换旧分块，SQL 更新文档内容后需递增 `version` 触发重建。
- **工具与过滤**：新增只读工具 `search_knowledge_base(query, docType?, productId?, shopId?)`，按余弦相似度 + 阈值返回 Top K（默认 5）片段与来源链接；`PRODUCT_DESCRIPTION` 仅当商品 `ON_SALE` 时可检索；`AFTER_SALES_RULE` 仅检索平台模板（`is_template=1`），若 `ai_shop_rule_selections` 中该店铺已选择模板则只返回所选模板；纯符号/表情等无关查询无特征向量时返回空结果。
- **真实 Embedding 接入（阿里云百炼）**：新增 `BailianEmbeddingProvider`（`AI_EMBEDDING_PROVIDER=bailian`，模型 `text-embedding-v4`，512 维），调用工作空间 MaaS 的 OpenAI 兼容 `/compatible-mode/v1/embeddings`，地址与 Key 仅通过环境变量注入；`AiKnowledgeStore.findPendingDocs` 同时检查 `embedding_provider/embedding_model` 是否匹配，切换 Provider/模型时自动重建分块（本地从 mock 切到百炼后 10 篇文档自动重建）；百炼 CLI 登录配置放用户目录 `~/.bailian/config.json`，不进入仓库；失败统一提示“知识库检索暂不可用，请稍后再试”，不暴露密钥与供应商细节。
- **后续扩展**：卖家上传商品说明、卖家选择售后规则模板、后台知识管理页面与向量库（Qdrant）扩展留到后续阶段。

## 2026-12-29：AI 客服（`feature/ai-customer-service`，V24）

- **分支与上线边界**：全部改动在 `feature/ai-customer-service`；`main` 与云端保持 V23，待开发验收并用户确认后再合并、部署及执行云端 V24。
- **框架选型**：AgentScope Java 2.0.5（`ReActAgent` + `Toolkit` + Permission `ASK`/`ConfirmResult` + `MysqlAgentStateStore`），不新增 Python 服务；模型供应商自建 `AiModelProvider` SPI + `AiModelResolver`，首版 DeepSeek（`OpenAIChatModel` + `DeepSeekFormatter`），配置走 yml + 环境变量，数据库/后台管理留待后续；Langfuse 部署方式暂缓，当前仅 `traceId` + OpenTelemetry Span + Prometheus 指标，默认脱敏。
- **入口与范围**：仅商城前台、仅登录 `USER`/`SELLER`（`ADMIN` 403、游客不显示悬浮入口）；欢迎语介绍能力且无快捷按钮；14 个只读工具 + 7 个写操作（`add_to_cart`、`update_cart_item`、`remove_cart_item`、`claim_coupon`、`set_favorite`、`checkin_points`、`create_order`）；所有查询/操作仅限当前用户本人，手机号/地址脱敏，库存只返回有货/缺货、不返回销量等内部数字；后端按查询工具结果附带去重站内链接最多 5 个。
- **确认与幂等**：写工具统一 Permission `ASK`，仅确认卡片按钮确认/取消（不支持文本“确认”直接执行）；批量确认全部执行/全部取消，按工具名记录批量进度并聚合结果，全部完成才标记 `EXECUTED`；每次确认重新校验，事务 + `ai-action-{actionNo}` 幂等；TTL 默认 5 分钟，`@Scheduled` 默认 30 秒扫描；`create_order` 首版仅单店铺、自动选最优可用优惠券、只生成 `PENDING_PAYMENT` 订单，支付由用户手动完成；失败统一兜底，不暴露模型/供应商/HTTP 异常。
- **数据与会话**：Flyway V24 新增 `ai_conversations`、`ai_messages`、`ai_pending_actions`、`ai_tool_calls`、`ai_model_calls`、`agentscope_sessions`；历史支持列表/查看/继续/重命名/物理删除，删除级联清理 5 张 AI 表与 AgentScope 状态；本地 E2E 使用 `e2e` profile + 动态端口 `MockAiServer`（`provider=mock`），不影响真实 DeepSeek 配置。
- **上下文与限制**：输入上限 1000 字、输出 800 token、最多 6 轮工具；轮次达到阈值且估算 token 达到窗口 1/2 时先将最早工具结果替换为占位符，仍超目标阈值再调用 DeepSeek 生成摘要，保留最近轮次与待确认动作，完整历史仍保留 `ai_messages`；限流默认 10 次/分钟、200 次/天；总开关 `AI_FEATURE_ENABLED`（兼容 `AI_ENABLED`）。
- **验证**：后端 AI 单测/集成测试覆盖只读查询+链接、7 个写操作、批量确认/拒绝、幂等、过期（手动+定时扫描）、执行失败回滚、AI 下单自动选最优券、硬删除级联、限流/输入上限、工具结果占位符与 DeepSeek 摘要压缩；前端 `pnpm build` 通过，Playwright 18 个用例通过（含 AI 悬浮窗 3 个用例）。真实 DeepSeek 冒烟需用户提供/配置 `DEEPSEEK_API_KEY`，当前以 mock provider 验证。

## 2026-12-24：项目目标与首期范围

- 定位：学习与作品集，不接入真实支付和真实用户。
- 高并发口径：商品读接口 10,000 QPS，下单写接口 2,000 TPS；先本机基线，最终云服务器复测。
- 首期周期：1–2 周做出第一个可运行版本。
- 架构起点：模块化单体，按压测瓶颈渐进演进。
- 首期功能：注册/登录、商品、购物车、下单、模拟支付、取消订单、评价、最小运营后台。
- 取消订单（简化版）：
  - 待支付订单可手动取消；30 分钟未支付由 RabbitMQ 延迟消息自动取消。
  - 取消时回补库存；重复取消幂等，不会重复回补。
  - 已支付订单首期不做取消/退款。
- 评价：仅已完成订单可评价，每个订单商品评价一次（1–5 星 + 文字）；商品详情展示，后台可查看。

## 2026-12-24：技术选型

| 决策项 | 选择 | 说明 |
|---|---|---|
| 后端版本 | Java 21 + Spring Boot 3.5.16 | 本机 JDK 22 通过 `--release 21` 编译 |
| 数据库 | MySQL 8.0 + Flyway | 表结构版本化管理 |
| 持久层 | MyBatis-Plus 3.5.19 | 复杂 SQL 手写可控 |
| 缓存 / 防超卖 | Redis 7 + Lua 原子预扣 | 数据库条件更新兜底 |
| 消息队列 | RabbitMQ | TTL + 死信队列实现超时取消 |
| 鉴权 | Spring Security 6 + JWT + Redis | 退出登录黑名单 / refresh token |
| 支付 | 自建模拟支付 | 记录模拟流水，不依赖第三方 |
| 前端 | Vue 3 + Vite + TypeScript + Element Plus + Vue Router + Pinia + Axios | 前后端分离 |
| 仓库与构建 | 单仓库 + Maven 多模块 | 后端先拆 `flashmall-common`、`flashmall-app` |

## 2026-12-24：M2 骨架约定

- 后端业务按包划分（`user`、`product`、`inventory`、`cart`、`order`、`payment`、`review`、`admin`），首期不拆成多个 Maven 业务模块。
- 后端默认端口 `18080`（本机已有其他项目容器占用 `8080`）。
- Docker Compose 宿主机端口：MySQL `3307`、Redis `6381`、RabbitMQ `5672`、管理台 `15672`，避开本机已占用的 MySQL `3306`、Redis `6379`、WSL 中继占用的 `6380` 及其他项目容器占用的 `8080`。
- 本地密钥只放在 `deploy/.env`（已 gitignore），仓库只提交 `.env.example`。

## 2026-12-24：M3 建模选择

- 商品采用**单规格**建模（每个商品一个价格、一个库存）；多规格 SKU 留到后续版本。
- 商品图片使用 **URL 字段**（`imageUrl`），后续可将上传接入阿里云 OSS，不改动商品主表语义。
- 管理员账号由启动初始化器创建：读取 `ADMIN_USERNAME`、`ADMIN_PASSWORD`、`ADMIN_NICKNAME`，账号不存在时创建 `ADMIN` 角色用户；仓库仅提供本地开发默认值，部署时用环境变量覆盖。
- 登录令牌：JWT Access Token（默认 30 分钟）；Refresh Token 为随机串存 Redis（默认 7 天），刷新时一次性消费并轮换。退出登录将 Access Token 的 `jti` 写入 Redis 黑名单并吊销 Refresh Token。
- 商品新建默认为 `OFF_SHELF`，上架 `ON_SALE` 后才出现在公开商品查询；后台库存单独存于 `inventory` 表，便于后续用条件更新和 Redis 预扣扩展。

## 2026-12-24：M3b 交易链路

- 下单请求提交 `items(productId, quantity)` 与收货信息；服务端读取商品当前价格并写入订单快照，不信任前端传入的价格；同一订单重复商品直接拒绝。
- 库存扣减使用单条条件更新 `UPDATE inventory SET stock = stock - ? WHERE product_id = ? AND stock >= ?`，任一商品扣减失败则整单回滚；按 `productId` 升序扣减以降低多商品订单死锁概率。
- 状态机：`PENDING_PAYMENT -> PAID -> SHIPPED -> COMPLETED`，以及 `PENDING_PAYMENT -> CANCELLED`。支付、取消、发货、确认收货都用 `WHERE status = 前置状态` 的条件更新抢占状态，非法状态返回 409。
- 取消幂等：只有成功把订单从 `PENDING_PAYMENT` 更新为 `CANCELLED` 的请求才回补库存；重复取消和重复超时消息都不会重复回补。已支付订单首期不可取消/退款。
- 30 分钟超时取消：RabbitMQ 延迟队列使用 **消息级 TTL + 死信交换（DLX）**，到期消息路由到超时队列，消费后按订单 ID 幂等取消。消费前不判断过期时间，是否到期由消息 TTL 保证；`ORDER_PAYMENT_TIMEOUT` 可配置（测试用 8s）。M3 发送失败仅记录日志并依靠手动取消兜底，后续可升级为 outbox。
- 模拟支付：`POST /api/orders/{id}/pay` 固定渠道 `MOCK`，`payments.order_id` 唯一；重复支付返回同一流水，已取消订单拒绝支付。
- 评价：仅订单本人且订单为 `COMPLETED` 时可评价；`reviews.order_item_id` 唯一约束 + 事务内查重保证每个订单商品只能评价一次；公开评价只暴露昵称，后台可查看用户名。
- 时间字段（订单创建/支付/取消、评价等）统一由应用使用 JVM 本地时间写入，避免数据库时区与 JVM 时区不一致影响超时判断。
- 自动化验证：Testcontainers（MySQL 8 + Redis 7 + RabbitMQ 3.13）集成测试覆盖权限、完整交易状态流转、重复支付/重复取消幂等、评价唯一、真实 MQ 超时取消，以及 30 并发抢 10 件库存仅 10 单成功。

## 2026-12-24：M4 最小前端

- **布局与视觉**：商城前台使用顶部导航的独立布局，管理后台使用独立的 `/admin` 左侧深色菜单布局；整体采用暖橙红电商风（白 / 浅灰底 + `#f4511e` 主色），覆盖 Element Plus 主题变量；桌面优先，窄屏下卡片换行、导航折行、后台侧栏转为顶部横向菜单、表格横向滚动。
- **登录保持**：选择「保持登录 7 天」——access token / refresh token / 用户信息存于 `localStorage`（key：`flashmall_access_token`、`flashmall_refresh_token`、`flashmall_user`）；access token 过期时 Axios 拦截器自动 refresh 一次并重试原请求，并发 401 通过比较请求发出时的 token 避免重复轮换 refresh token；刷新失败清理登录态并跳转 `/login?redirect=...`。退出登录调用后端登出接口并立即清除本地数据。
- **路由与权限**：前台 `/`、`/products/:id`、`/login`、`/register`、`/cart`、`/checkout`、`/orders`、`/orders/:id`；后台 `/admin`（重定向 `/admin/orders`）、`/admin/orders`、`/admin/products`、`/admin/categories`、`/admin/reviews`。`requiresAuth` 未登录跳登录页；`requiresAdmin` 非管理员提示后拦回前台。
- **登录后跳转**：优先使用安全的站内 `redirect`（以 `/` 开头、非 `//`、非登录/注册页；非管理员忽略 `/admin*`），否则管理员去 `/admin/orders`、普通用户去 `/`。
- **前端状态与数据流**：Pinia 管理 `auth` 与 `cart`；购物车选中状态由 `cart.selectedIds` 维护并可在改数量、删除、重算合计时保持一致；结算页数据来源通过路由 query 传递（购物车 `/checkout?productIds=1,2` 由前端重新拉取购物车过滤，立即购买 `/checkout?productId=..&quantity=..` 重新请求商品详情）。
- **交互约定**：未登录加购跳登录并在登录后回到原页（不自动重复提交加购）；支付、取消订单、确认收货、发货、上下架、删除分类等操作均有确认框与提交中禁用；待支付订单提示 30 分钟支付时限，不做实时倒计时或轮询；后台新建商品默认为下架并明确提示，编辑商品不含库存，库存通过独立「调整库存」弹窗修改；评价弹窗默认 5 星、内容 ≤500 字，成功后刷新列表；订单与商品等列表均有加载、空态、错误重试；409 等冲突展示后端消息并刷新最新状态。
- **复用与健壮性**：统一 `ProductImage` 组件处理图片为空或加载失败的暖色占位（缩略图自适应字号）；统一 `ReviewDialog` 组件供订单列表和详情复用；金额统一 `¥xx.xx` 格式。
- **前端验证**：`pnpm build`（`vue-tsc -b && vite build`）通过；真实后端 + 浏览器联调覆盖注册/登录、浏览筛选搜索、详情、加购、购物车改量/勾选/删除/清空、购物车与立即购买两种结算下单、模拟支付与重复支付幂等、取消订单与库存回补、后台订单发货、商品新增/编辑/库存调整/上架、分类新增/编辑/删除（含 409 占用提示）、确认收货、评价与商品详情展示、后台评价筛选、401 自动刷新（并发仅一次 refresh）、refresh 失败跳登录、普通用户访问后台被拦截、图片失败占位、420px 窄屏无横向溢出。

## 2026-12-24：M5 高并发加固

按“缓存 → 库存预扣 → 幂等 → MQ 异步下单 → 限流与监控 → 压测”的顺序实施，技术选型沿用 M1 已确定的 Redis 7 Lua、RabbitMQ 与 Micrometer/Prometheus。

### 1. 商品读缓存（Cache-Aside）
- 缓存范围：公开商品详情、公开商品列表（分页 + 分类 + 关键字）、分类列表；后台接口不走缓存。
- 商品缓存 key 带全局版本号 `flashmall:cache:product:version`；商品新增/编辑/上下架、分类改名/删除时递增版本即可一次性让全部商品详情/列表失效，避免 `KEYS/SCAN` 全量删除。
- **缓存不保存库存**：缓存中商品 `stock` 固定为 0，读取时实时从 Redis 库存计数合并，因此高频下单/取消不会击穿商品缓存；实测压测缓存命中率 ≥ 99.9%。
- TTL：详情默认 10 分钟、列表 5 分钟、分类 10 分钟，统一附加 0–30 秒随机抖动防过期雪崩；对不存在/已下架商品缓存 10 秒空值标记防穿透。
- 防击穿：JVM 内 64 段 `ReentrantLock` 对缓存 key 做加载合并（singleflight），同一 key 只有一个线程回源数据库；Redis 读异常自动降级数据库，不影响可用性。
- 两级缓存（M6 前置优化）：增加 Caffeine 本地 L1 缓存（默认 60s TTL、最多 10000 条、可关闭），命中时不再访问 Redis；本机写入/失效会立即清本地缓存并刷新版本，跨实例通过 200ms 的本地版本缓存 TTL 感知，最坏存在 200ms 的跨实例失效延迟；本地缓存同样承载空值标记。

### 2. Redis + Lua 原子预扣库存
- 每个商品库存维护 Redis 计数 `flashmall:stock:{productId}`，与 MySQL `inventory` 表同步；库存键缺失时从 MySQL 懒初始化（`SETNX`），Redis 故障时读接口降级数据库库存。
- 下单时按 `productId` 升序执行单个 Lua 脚本：先检查全部 key 存在且库存充足，再统一 `DECRBY`；任一不足则整单失败、不会部分预扣。
- 数据库条件更新 `UPDATE inventory SET stock = stock - ? WHERE product_id = ? AND stock >= ?` 保留为最终防超卖兜底；消费者落库失败或事务回滚时调用补偿脚本（仅对仍存在的库存键 `INCRBY`）。
- 取消订单在数据库事务内回补 `inventory`，通过 after-commit 回调回补 Redis 库存；后台调整库存/新建商品在事务提交后同步覆盖 Redis 库存键。
- 公开商品读接口返回的库存来自 Redis 计数，能立即反映已受理未落库订单的预扣。

### 3. 下单幂等
- `POST /api/orders` 支持 `Idempotency-Key` 请求头（≤64 位字母/数字/下划线/连字符，前端每次结算尝试生成 UUID 并在网络异常重试时复用；收到 4xx/业务失败后重置）。
- Redis key `flashmall:order:idem:{userId}:{key}` 通过 `SET NX EX`（默认 24 小时）抢占；值 `PROCESSING:{token}:{orderNo}` 绑定本次受理订单号，完成后更新为 `DONE:{orderId}`。
- 处理中重复提交返回同一 `orderNo` 的受理结果；完成后的重复提交直接返回原订单（`id + 当前状态`）；消费者落库失败或 API 发布失败时用 Lua compare-and-delete 释放幂等键，允许用户换新单重试。

### 4. RabbitMQ 异步下单削峰
- 新增 `flashmall.order.create.exchange` / `flashmall.order.create.queue`（durable + 持久化消息）。`POST /api/orders` 只做：校验商品存在/在售并生成服务端价格快照 → Redis 库存预扣 → 投递订单创建消息并等待 confirm → 立即返回 `CreateOrderResponse { orderNo, status: "CREATING" }`（HTTP 200）。
- 投递可靠性（M6 前置优化）：启用 RabbitMQ `publisher-confirm-type=correlated`、`publisher-returns=true`、`template.mandatory=true`；每次发布带 `CorrelationData`，默认等待 confirm 3 秒（`ORDER_PUBLISH_CONFIRM_TIMEOUT`），要求 broker ack 且消息可路由（无 returned），否则视为发布失败并补偿 Redis 预扣、释放幂等键。
- 消费端 `OrderCreateConsumer` 使用独立容器工厂 `orderCreateContainerFactory`：默认 8 并发（`ORDER_CREATE_CONCURRENCY`）、prefetch 100、开启批量消费（`ORDER_CREATE_BATCH_SIZE=20`，`ORDER_CREATE_BATCH_TIMEOUT=50ms` 凑批等待）。每批消息逐条调用事务服务落库：写订单与明细、按数据库条件更新扣库存、删除购物车对应商品、提交后投递 30 分钟超时消息；随后把受理状态更新为 `CREATED:{orderId}`、幂等记录更新为 `DONE:{orderId}`。批量模式只合并消息投递/确认，不合并订单事务，失败仍逐条补偿且可安全处理重复投递。
- 消费失败（如落库时数据库库存不足）会补偿 Redis 预扣、记录 `FAILED:{message}` 并释放幂等键；消息重复投递通过状态 `CREATED` 检查与 `orderNo` 唯一约束识别，不会重复扣库存或重复建单。
- 新增 `GET /api/orders/submissions/{orderNo}`（仅本人）供查询异步受理结果；前端结算页提交后轮询该接口（最多约 12 秒，250ms 间隔），拿到订单 ID 后跳转订单详情；若超时则提示稍后在“我的订单”查看。
- M4 的原有下单契约由同步返回 `OrderView` 调整为上述异步受理 + 状态查询；`OrderPersistenceService` 接管原 `OrderService.create` 的落库逻辑，订单后续状态流转（支付/发货/确认收货/取消）不变。

### 5. 接口限流与监控指标
- `RateLimitFilter`（Servlet Filter，位于 Spring Security 之后以获取登录用户）对认证接口按客户端 IP（`login/register/refresh`）与下单接口按用户（`POST /api/orders`）做 **Redis 滑动窗口限流**（ZSET 保存窗口内请求时间戳，Lua 脚本完成清理、计数、写入与过期，拒绝时返回需要等待的毫秒数）；默认窗口 1 分钟、认证 60 次/分钟、下单 60 次/分钟，均可通过 `RATE_LIMIT_*` 环境变量调整。
- 超限返回 HTTP 429、`code=42900` 与 `Retry-After` 头；Redis 异常时 fail-open 放行请求，限流拒绝计入 `flashmall.ratelimit.rejected` 指标。
- 引入 `micrometer-registry-prometheus`，Actuator 暴露 `health,info,metrics,prometheus`（`/actuator/prometheus` 供抓取）；自定义指标：
  - `flashmall.cache.requests{cache,result}`：详情/列表/分类缓存命中与未命中
  - `flashmall.stock.reserve{result}`：预扣成功/库存不足/不可用
  - `flashmall.orders.submitted{result}`：受理成功/拒绝
  - `flashmall.orders.created{result}`：消费者落库成功/失败（Prometheus 中指标名为 `flashmall_orders_total`）
  - `flashmall.ratelimit.rejected{bucket}`：认证/下单限流拒绝次数
  - `flashmall.stock.compensate`：库存补偿次数
- 测试说明：Spring Boot 测试默认关闭指标导出，需要验证 `/actuator/prometheus` 的测试类加 `@AutoConfigureObservability`。

### 6. 验证与压测基线
- 自动化测试扩展为 11 个：在原有权限、目录、交易全链路、超时取消、并发不超卖（改为 30 并发经由异步下单接口验证 10 成功/20 库存不足且 DB/Redis 最终一致）基础上，新增幂等下单、缓存命中/失效一致性、库存同步、Prometheus 抓取断言与限流测试（`RateLimitIntegrationTest`）。
- 真实后端 + `flashmall-real-e2e.ps1` 验证异步下单、幂等重放、支付、取消、库存回补与缓存/库存键/队列/Prometheus 指标。
- 本机 k6 基线（Docker `grafana/k6` v2.4.0，与本机后端/Docker 共用 CPU）：
  - 商品读 2,000 QPS 目标：15 秒 29,863 次请求（约 1,990 QPS），P50 5.7ms / P95 36.6ms / P99 99.7ms，错误率 0.023%，缓存命中率 99.96%，符合 P99<200ms 与错误率<0.1%。
  - 商品读 10,000 QPS 目标：20 秒 49,704 次请求（约 2,485 QPS），0 错误，缓存命中率 99.97%；受本机共享 CPU 与单 k6 进程 VU 上限限制未达到 10k QPS（丢弃 150,317 次迭代），P99 1.34s；需在云服务器分离压测机复测。
  - 下单 2,000 TPS 目标：10 秒受理约 6,350 单（约 635 TPS），0 错误，P99 2.14s（未达 P99<500ms）；MQ 队列积压由消费者异步落库，消费端本机吞吐约 150 单/秒，未出现超卖/重复。稳定档 150 TPS 结果见 `bench/README.md`。
  - 结论：本机基线用于验证功能正确性与瓶颈定位（单机资源竞争、消费者并发与 DB 写入是主要瓶颈）；云服务器 + 独立压测机复测留待 M6。

### 7. 已知限制与后续（M6）
- 异步下单已开启 publisher confirm；后续可补充发送重试/outbox 表以覆盖 confirm 失败后的自动恢复。
- 消费端已开启批量投递/确认与 8 并发，但订单仍逐条事务落库；后续可做批量插入/批量扣库进一步提升写入吞吐（需处理单条失败补偿与返回 ID 的复杂度）。
- 库存键按 `productId` 分片，尚未使用 Redis Cluster hash tag；限流 ZSET 内存占用与窗口内请求数成正比（当前仅用于认证与下单接口）。
- 本机压测产生的分类、商品、用户、订单及对应 Redis/队列数据已在验证后清理（压测脚本每次运行会自动重建压测数据），开发库保留原有演示数据；云服务器复测前可按需重新初始化库。

## 2026-12-24：M6 部署准备（4C8G）与推荐优化

- **云服务器规格**：用户已从 2C4G 更换为 **4C8G**。推荐架构：云端同一台 4C8G 运行 Spring Boot + MySQL 8 + Redis 7 + RabbitMQ 3.13；本地电脑只运行 k6 压测与 Prometheus/Grafana 监控。不建议把 MySQL/Redis/RabbitMQ 放在本地让云端跨公网访问（延迟、稳定性与安全风险大）。资源分配与参数见 `docs/deployment-4c8g.md`（2C4G 最低配建议保留在 `docs/deployment-2c4g.md`）。
- **按推荐做法开启的优化**：
  1. RabbitMQ publisher confirm（correlated）+ mandatory return，confirm 超时默认 3s；失败自动补偿 Redis 预扣并释放幂等键。
  2. 订单创建消费者改为专用批量容器工厂：默认 8 并发、prefetch 100、批量消费（batch size 20、receive timeout 50ms），逐条事务落库。
  3. 限流升级为 Redis 滑动窗口（ZSET + Lua），消除固定窗口边界突刺。
  4. 商品/分类缓存升级为 Caffeine 本地 L1 + Redis L2 两级缓存；本机失效立即清本地缓存，跨实例版本缓存 TTL 200ms；`CACHE_LOCAL_ENABLED` 可关闭。
  5. 本地监控栈 `deploy/monitoring/`：Prometheus v2.53 + Grafana 11.1 的 Compose、自动 provisioning 的数据源与 `FlashMall 高并发总览` 仪表盘（QPS、P95/P99、5xx、缓存命中率、受理/落库、库存预扣、限流拒绝、JVM 堆、各 URI P95）；支持 SSH 隧道或安全组限制方式抓取云端 `/actuator/prometheus`。
- **校验**：后端 11 个测试已全量通过（批量消费者、publisher confirm、Caffeine 缓存、滑动窗口限流），真实 E2E（异步下单、幂等、支付/取消回补）通过；监控 Compose 配置、Grafana 仪表盘 JSON 与 `prometheus.yml` YAML 语法已校验；本地 Prometheus/Grafana 镜像启动留待实际使用时拉取。
- **云端实际部署与复测（4C8G，2026-12-24）**：通过阿里云 Workbench CLI + SSH 部署到 `cn-heyuan` 的 4C8G ECS（详见 `docs/deployment-4c8g.md`）：后端 systemd、MySQL 8.0.46/Redis 6.2.24 原生、RabbitMQ 3.13 Podman 容器、nginx 80 同时提供前端静态站点与 `/api`、`/actuator` 反向代理；真实 E2E（注册/登录、异步下单、幂等、支付、取消回补、评价）在云端通过，Flyway 自动建表，Prometheus 指标正常。云端复测结果（详见 `bench/README.md`）：本地 k6 经 SSH 隧道 2,000 QPS 读取达标（P99 103ms、0 错误、缓存命中 99.82%）；云端本机 k6 10,000 QPS 档实测约 5,212 QPS（P99 674ms，未达 10k/P99<200ms）；下单 150 TPS 稳定档达标（P99 87ms），2,000 TPS 档实测受理约 793 TPS（P99 2.32s，未达标，瓶颈为 4C 上 k6 与后端抢 CPU + 消费者逐单事务 MySQL 写入约 120–150 单/秒）；异步链路最终受理=落库 9,430 单，无丢单/重复。压测数据与临时 k6 已清理，恢复默认限流。
- **M6 收尾补充（2026-12-24）**：
  1. 前端 `frontend/dist` 已部署到云端 `/var/www/flashmall`，nginx 80 提供静态站点 + SPA fallback + `/api`/`/actuator` 代理 + gzip；重新初始化演示数据（5 个分类、12 个在售商品），真实浏览器 HTTP 访问与 API 验证通过。
  2. 后端开启 `http.server.requests` 的 `percentiles-histogram` 与 SLO 桶（50ms/100ms/200ms/500ms/1s/2s），Grafana 延迟面板可直接使用 `http_server_requests_seconds_bucket`。
  3. 本地监控配置 `deploy/monitoring/prometheus.yml` 的 target 已指向云端 `47.115.218.199:80`；Compose、Grafana provisioning/dashboard JSON 与 YAML 已校验。Docker Hub 直连受限，Compose 支持 `MONITORING_REGISTRY`（`${MONITORING_REGISTRY:-docker.io}`）切换镜像源；2026-12-25 使用 `MONITORING_REGISTRY=docker.m.daocloud.io` 后本地 Prometheus v2.53.0 + Grafana 11.1.0 实际启动成功：Prometheus 目标 `flashmall-backend` 为 UP（抓取 `http://47.115.218.199:80/actuator/prometheus`），900 个 HTTP 延迟直方图序列有数据；Grafana 自动加载 Prometheus 数据源与「FlashMall 高并发总览」（10 个面板）。
  4. 演示地址：`http://47.115.218.199`（当前为 HTTP；如需 HTTPS 或自定义域名，可在宝塔/nginx 中绑定域名并申请证书）。

## 2026-12-25：M7 用户中心增强包

在性能目标暂缓后，按用户选择扩展“用户中心增强包”，涉及后端、数据库与前端：

- **数据库（Flyway V3）**：新增 `user_addresses`（用户收货地址，`tag` 标签、`is_default` 默认标记，按用户查询索引）与 `product_favorites`（用户商品收藏，唯一约束 `(user_id, product_id)` 防重复收藏）。
- **个人资料与密码**：
  - `GET/PUT /api/user/profile`：返回用户名、昵称、角色与注册时间；昵称 1–50 字符，保存后前端通过 `/api/auth/me` 同步顶部昵称与本地缓存。
  - `PUT /api/user/password`：校验原密码（BCrypt），新密码 6–64 位且不能与原密码相同；修改成功后前端清除本地登录态并跳转登录页使用新密码重新登录（当前会话退出登录接口会吊销 refresh token）。
- **收货地址簿**：
  - `/api/user/addresses` 完整 CRUD + `/{id}/default` 设为默认；所有操作校验归属，他人地址一律返回 404“收货地址不存在”；单用户最多 20 个地址，首个地址自动默认，设置/编辑默认时清除其它默认；参数校验与下单收货信息保持一致。
  - 前端 `/account/addresses` 卡片管理（默认/标签徽标、设为默认、编辑、删除确认、新增/编辑弹窗）。
  - 结算页加载常用地址并自动选中默认地址回填收货表单，可切换地址、点击“使用新地址”或跳转地址管理；手动修改输入框时取消选中，不改变原有下单契约。
- **商品收藏 / 心愿单**：
  - `GET /api/favorites?page=&size=` 分页返回商品当前名称、分类、图片、价格、Redis 当前库存与在售状态；`POST/DELETE /api/favorites/{productId}` 幂等收藏/取消；`GET /api/favorites/{productId}/status` 查询状态；仅允许收藏在售商品。
  - 前端商品详情新增「☆ 收藏 / ★ 已收藏」按钮；个人中心 `/account/favorites` 卡片网格展示、支持分页、查看详情、加入购物车（更新购物车角标）与取消收藏，已下架/缺货商品禁用加购并提示。
- **再次购买**：订单列表与订单详情对已完成/已取消订单展示「再次购买」，前端按订单商品逐项调用购物车接口（跳过已下架/库存不足项并提示），成功/部分成功后跳转购物车。
- **导航**：顶部用户下拉新增「个人中心」「我的收藏」；个人中心 `/account` 含左侧用户信息与三栏菜单（个人资料/收货地址/我的收藏），窄屏自动改为顶部菜单。
- **验证**：新增 `UserCenterIntegrationTest` 3 个集成测试覆盖资料/密码、地址簿（默认切换/校验/上限 20/越权）、收藏（幂等、列表字段、状态、权限、下架限制）；全量 14 个测试通过；前端 `pnpm build` 通过；云端已部署新 jar 与前端并执行 Flyway V3，云端 API E2E 通过；本地浏览器实测个人资料改名、地址新增默认、详情页收藏、收藏页加购、结算页自动带出默认地址、取消订单后再次购买加入购物车。

## 2026-12-25：M8 商城展示体验包

按用户选择继续扩展“商城展示体验包”，性能优化暂缓，聚焦首页展示、筛选与搜索体验：

- **数据库（Flyway V4）**：`products` 新增 `sales_count INT NOT NULL DEFAULT 0`，新增 `idx_products_status_price (status, price)`、`idx_products_status_sales (status, sales_count)`、`idx_products_status_created (status, created_at)`；迁移时从 `PAID/SHIPPED/COMPLETED` 历史订单按订单明细数量回填销量。`ProductView` 新增 `salesCount` 字段。
- **商品列表查询增强**：
  - `GET /api/products` 新增可选参数 `sort`（`default`/`newest`/`sales_desc`/`price_asc`/`price_desc`，非法值 400）、`minPrice`/`maxPrice`（≥0、闭区间，最低价高于最高价 400）、`inStockOnly`（`EXISTS` 子查询筛选有库存商品）。
  - 排序全部通过白名单 switch 生成，不拼接用户输入；价格区间与仅看有货作为查询条件进入 SQL，所有条件与 `sort` 一起纳入两级缓存 key（`ProductCacheService.listKey`），不会相互串缓存。
- **销量累计与缓存一致性**：
  - 模拟支付成功（状态条件更新 `PENDING_PAYMENT -> PAID` 抢占成功的那次）在同一事务内按订单明细数量执行 `sales_count = sales_count + quantity`；重复支付幂等直接返回原支付流水，不会重复累计。
  - 支付事务注册 after-commit 回调统一递增商品缓存版本，提交后列表/详情缓存失效；事务回滚不会误失效。
  - 取消仍仅支持待支付订单（支付未发生，无销量可回退）；销量快照不参与价格/库存逻辑。
- **前端首页（`HomeView.vue`）**：
  - Banner 专题轮播 3 个渐变专题（数码/居家/咖啡），CTA 按分类名查找并跳分类，缺失时回退关键词；
  - 热门专题 4 宫格入口（数码焕新、居家好物、穿搭出行、咖啡茶饮）；保留并沿用分类筛选条；
  - 搜索发现：热门搜索词（与演示目录匹配：机械键盘/耳机/咖啡/台灯/双肩包/跑鞋）+ 本地搜索历史 `flashmall_search_history`（最多 8 条、自动去重、支持清空）；
  - 商品列表工具栏：排序下拉、最低/最高价输入（回车或“确定”应用，前端校验非负/大小关系并提示）、仅看有货开关；所有筛选条件与页码同步到 URL query，支持刷新还原；重置筛选只清除排序/价格/库存，顶部“查看全部商品”清空全部条件；
  - 首页默认落地状态展示“热销推荐”Top 4（`sales_desc` + `inStockOnly` 拉取），进入筛选/搜索/翻页后隐藏；主列表与热销卡片均展示已售件数；
  - 卡片悬浮抬升 + 缩略图缓动放大；桌面 4 列、≤1080px 热销/专题 2 列 + 商品 3 列、≤820px 商品 2 列、≤520px 单列且热销单列。
- **商品详情**：价格信息区展示“已售 N 件”（`salesCount` 缺省按 0）。
- **验证**：
  - 新增 `CoreApiIntegrationTest.publicCatalogSupportsSortingPriceAndStockFilters` 覆盖默认/价格升降序、销量/新品排序、闭区间价格、仅看有货、组合条件及非法 sort/价格范围错误；`TradeApiIntegrationTest` 增加支付前销量为 0、支付后列表/详情销量更新（含重复支付幂等不重复累计）与销量排序断言。
  - 后端全量 `mvn -B -ntp test` 共 15 个测试通过；前端 `pnpm build`（vue-tsc + vite）通过。
  - 本地浏览器实测：首页 Banner/专题/热销/搜索发现渲染正常；排序切换更新 URL 并重排；价格 50–200 筛选出 1 件；仅看有货开关叠加 `inStockOnly=1`；重置筛选回到 `/`；搜索“机械键盘”后写入最近搜索并支持清空；热门词点击可搜索；商品详情显示已售件数。
  - 云端升级：上传新 jar 与 `frontend/dist` 重启后 Flyway V4 迁移成功（`sales_count` 列与 3 个组合索引存在，12 个演示商品销量初始为 0）；云端只读 API 验证默认列表、价格升降序、100–300 价格区间（5 件）、仅看有货（12 件）、非法 sort 返回 400，新首页资源已上线。

## 2026-12-25：M9 评价回复与运营后台

按用户选择“评价回复 + 运营后台增强”，在现有交易与评价体系上增加商家回复能力与运营数据看板：

- **数据库（Flyway V5）**：
  - `reviews` 增加 `reply_content VARCHAR(500) NULL`、`replied_at DATETIME(3) NULL`、`replied_by BIGINT NULL`，并为 `replied_by` 增加指向 `users(id)` 的外键 `fk_reviews_replied_by`。
  - 每条评价最多一条商家回复；回复删除时三列统一清空，不保留历史版本（首期从简）。
- **评价回复后端**：
  - `PUT /api/admin/reviews/{id}/reply`（body `{content}`）：发布或编辑回复，去除首尾空白后 1–500 字（`@NotBlank` / `@Size(max=500)`）；回复写入 `reply_content`、`replied_at=now`、`replied_by=当前管理员`，返回含回复字段的 `ReviewView`；评价不存在返回 404「评价不存在」。
  - `DELETE /api/admin/reviews/{id}/reply`：清空回复并返回最新评价视图，未回复或重复删除均幂等成功。
  - 公开评价 `GET /api/products/{productId}/reviews` 新增非空字段 `replyContent`、`repliedAt`（`default-property-inclusion: non_null`，未回复时不下发）；平均分与评价数逻辑不变。
  - 后台评价分页 `GET /api/admin/reviews` 新增 `replied=true/false` 过滤（按 `replied_at IS NOT NULL` / `IS NULL`）；关键字筛选从仅评价内容扩展为 `content LIKE ? OR reply_content LIKE ?`，便于按回复内容检索。
- **运营数据看板后端**：
  - 新增 `GET /api/admin/dashboard/overview`，由 `AdminDashboardMapper` 聚合查询 + `AdminDashboardService` 组装，不缓存以保证后台看到的运营数据实时。
  - 返回指标：用户总数与今日新增；商品总数、在售数、缺货数（库存=0）、低库存数（1–10 件，阈值集中在 Service 常量）；订单总数、今日订单（按下单时间）、待支付/已支付待发货/已发货/已完成/已取消数量；累计销售额与今日销售额（统计状态 `PAID/SHIPPED/COMPLETED`，今日按 `paid_at` 落在当天）；评价总数、已回复数（`replied_at IS NOT NULL`）、待回复数、平均评分（保留 2 位）。
  - 近 7 日销售趋势：统计含今天在内的 7 个自然日，按 `DATE_FORMAT(paid_at,'%Y-%m-%d')` 分组，Java 端补齐无数据日期为 0，返回 `date / orderCount / salesAmount`。
  - 热销商品 Top 5：按 `products.sales_count DESC, id DESC`，左连接 `inventory` 返回价格、累计销量、当前库存、上下架状态。
  - 权限沿用 `/api/admin/**` 仅 `ADMIN`：未登录 401，普通用户 403。
- **前端商品详情与后台评价管理**：
  - 商品详情每条公开评价下，若有 `replyContent` 则显示暖色「商家回复」卡片（标签 + 回复时间 + 原文换行展示）。
  - 后台 `/admin/reviews` 新增「回复状态」筛选（全部 / 待回复 / 已回复）、「商家回复」列、「操作」列（回复 / 编辑回复 / 删除回复）；回复弹窗展示原评价引用、500 字计数与友好提示，编辑时回填原文，删除使用 `confirmDialog` 确认；保存/删除后重新加载当前筛选结果，若当前页因状态变化为空会自动回退到有效页。
  - 支持 `/admin/reviews?replied=false|true` 深链带入筛选，后台订单管理支持 `/admin/orders?status=...` 深链带入状态。
- **前端运营数据看板**：
  - 新增 `/admin/dashboard` 作为后台默认首页；`/admin` 重定向、管理员登录默认跳转、后台菜单与商城用户菜单中的“管理后台”均改为指向数据看板。
  - 页面包含：待处理事项横幅（待发货订单 / 待回复评价及快捷跳转）、4 个指标卡、近 7 日销售趋势纯 CSS 柱状图（无新增图表依赖，带金额/订单数 tooltip）、订单状态分布（进度条 + 占比，点击状态跳转对应筛选订单列表）、热销商品 Top 5、商品与评价概况（含评价回复率与快捷操作）。
  - 看板加载/错误/刷新状态完整：首次加载骨架屏、失败重试、刷新失败保留旧数据并提示、刷新按钮 loading。
- **验证**：
  - 新增 `AdminOperationsIntegrationTest`（2 个集成测试）：
    - `reviewReplyFlowWorks`：覆盖 401/403 权限、参数校验（空白 / 超 500 字）、不存在评价 404、回复去除首尾空格并记录管理员、公开评价返回回复、`replied=true/false` 过滤、关键字匹配评价与回复内容、编辑回复、删除回复清空三列且重复删除幂等。
    - `dashboardOverviewAggregatesBusinessMetrics`：通过固定数据对比前后差值，验证用户/商品/库存/订单状态/销售额/评价回复/平均分/近 7 日趋势（今天与昨天）/热销 Top 5 聚合准确，并覆盖 401/403。
  - 后端全量 `mvn -B -ntp test` 共 17 个测试全部通过；前端 `pnpm build` 通过。
  - 本地浏览器联调：管理员登录自动进入 `/admin/dashboard`；看板指标卡、近 7 日柱状图、订单状态分布、热销 Top 5、商品与评价概况渲染正常；“去回复”跳转 `/admin/reviews?replied=false` 并自动筛选待回复；回复后列表待回复数量减少；切换到已回复页看到回复内容与编辑/删除按钮，编辑弹窗回填原文；商品详情页 `/products/1` 的评价下展示「商家回复」与时间。本地数据库保留该条商家回复供试用。
  - 云端部署：上传新 jar 与前端 dist 后重启，Flyway V5 执行成功（`reply_content/replied_at/replied_by` 三列存在）；云端只读验证未登录访问看板 401、管理员访问看板 200（12 个商品、7 日趋势长度 7、Top 5 长度 5）、对不存在评价回复/删除返回 404「评价不存在」、评价列表 `replied=false` 过滤 200、后台新页面资源已上线。

## 2026-12-25：M10 多卖家与实时聊天（双登录入口后来由 M12 统一）

按用户确认的选型落地：**多卖家多店铺 + 买家/卖家双登录入口 + WebSocket/STOMP 聊天 + 平台预置/管理员创建卖家 + 图片 URL + 卖家直接上架 + 保留 ADMIN 并允许进入卖家后台**：

- **数据库（Flyway V6）**：
  - 新增 `shops`（`seller_user_id` 唯一、`name` 唯一、简介、`status`）；迁移时为已有管理员创建默认店铺并将存量商品归属该店铺；`products.shop_id` 设为 `NOT NULL`，加 `(shop_id, status)` 索引与 `fk_products_shop` 外键。
  - 新增 `chat_conversations`（买家/店铺/商品唯一约束 `(buyer_id, shop_id, product_id)`、最后消息与时间、`buyer_unread`/`seller_unread` 未读计数）与 `chat_messages`（会话、发送人、发送角色、内容、`read_at`）。
- **角色与账号**：
  - 角色扩展为 `USER` / `SELLER` / `ADMIN`；`ShopService.createSeller` 由平台管理员在事务内创建卖家账号与店铺，用户名唯一、店铺名唯一；`AdminSellerController` 提供 `GET/POST /api/admin/sellers`。
  - `AdminInitializer` 确保管理员拥有默认店铺（管理员也可使用卖家后台）；`SellerInitializer` 按 `SELLER_USERNAME` / `SELLER_PASSWORD` / `SELLER_NICKNAME` / `SELLER_SHOP_NAME` 预置默认卖家与店铺（本地默认 `seller / seller123`，云端通过环境变量设置强密码）。
  - 权限规则：`/api/admin/**` 仅 `ADMIN`；`/api/seller/**` 允许 `SELLER` 与 `ADMIN`；`/api/chat/**` 仅 `USER`；`/api/seller/chat/**` 继承卖家权限。未登录 401、角色不符 403。
- **双登录入口（前端）**：
  - 路由 `/login/buyer`（`login-buyer`）与 `/login/seller`（`login-seller`）复用 `LoginView`，同一页面以顶部双入口标签页切换，共用 `POST /api/auth/login`；`/login` 重定向买家入口。
  - 登录后按入口校验角色：买家入口仅允许 `USER`，卖家入口允许 `SELLER` 与 `ADMIN`；角色不匹配时调用退出接口清理登录态、提示正确入口并带着用户名跳转到对应登录入口。
  - 路由守卫：`requiresSeller` 校验 `SELLER/ADMIN`；`requiresBuyer` 校验 `USER`；`requiresAdmin` 仅 `ADMIN`。管理员默认进 `/admin/dashboard`，卖家默认进 `/seller/products`，买家回商城或原跳转页。
  - 商城顶部导航仅对买家/游客显示购物车、订单、消息；卖家/管理员用户菜单显示「卖家后台」、管理员额外显示「平台管理后台」。
- **卖家后台与多店铺隔离**：
  - 前端 `/seller/**` 使用共享的 `AdminLayout` 按路径切换为卖家菜单（商品管理 / 评价回复 / 聊天消息）与「卖家后台」视觉；平台管理员菜单新增「卖家管理」。
  - 商品：`Product`/`ProductView` 增加 `shopId`、`shopName`；`ProductService` 拆出 `create(request, shopId)`、`updateForShop`、`changeStatusForShop`、`sellerPage`、`getInventoryForShop`/`updateInventoryForShop` 及 `requireOwnedProduct`（跨店统一 404「商品不存在」）。卖家新增商品归属当前卖家店铺，默认 `OFF_SHELF`，点击上架直接 `ON_SALE`；平台管理员可在 `/admin/products` 查看/管理全部店铺商品并看到所属店铺列。
  - 店铺商品公开列表/详情返回 `shopId`、`shopName`，商品详情展示店铺标签与「联系卖家」按钮。
  - 评价：`ReviewService` 抽取公共查询，`sellerPage` 先按店铺查询商品 ID 范围再过滤评价；`replyForShop`/`deleteReplyForShop` 校验评价所属商品归属，跨店返回 404「评价不存在」；后台评价页根据路由自动切换卖家/管理员接口。
  - 前端卖家商品/评价页复用现有 `AdminProductsView`、`AdminReviewsView`，按 `route.path.startsWith('/seller')` 切换接口与文案，避免重复页面实现。
  - **范围边界**：本期多卖家覆盖店铺/商品/评价/聊天隔离与卖家上架；下单仍为平台统一订单（一次结算生成一个订单、平台管理员统一发货），未实现按店铺拆单、卖家订单履约与结算，已在 README 明确说明。
- **实时聊天（WebSocket + STOMP）**：
  - 后端新增 `spring-boot-starter-websocket`；`WebSocketConfig` 开启 `@EnableWebSocketMessageBroker`，端点 `/ws`（允许跨域来源模式 `*`，安全由 JWT 保证），简单 broker `/queue`、`/topic`，用户前缀 `/user`。
  - `StompAuthChannelInterceptor` 在 `CONNECT` 帧读取 `Authorization: Bearer <token>`，复用 `TokenService` 校验 JWT 与 Redis 黑名单，设置 `StompPrincipal(userId, username, role)`（Principal 名称为 userId）。
  - `ChatService` 所有发送/已读操作先写 MySQL，并在 after-commit 通过 `SimpMessagingTemplate.convertAndSendToUser(userId, "/queue/chat", event)` 推送 `MESSAGE`/`READ` + 对应视角的会话视图；事务回滚不会误推送，推送异常仅记录日志不影响 REST 结果。
  - 会话创建：买家按 `productId` 发起，校验商品在售并解析归属店铺；同一 `(buyer, shop, product)` 复用同一会话（唯一约束冲突时回查已有记录）。
  - 发送消息原子更新会话最后消息、时间和未读计数（`touchOnBuyerMessage` / `touchOnSellerMessage`），消息内容 1–1000 字；已读时清零对应角色未读并批量更新对方消息 `read_at`；会话/消息读写均做参与者或店铺归属校验，越权返回 404。
  - 接口：买家 `/api/chat/**`（会话列表、发起会话、消息历史/增量、发送、已读、未读总数）；卖家 `/api/seller/chat/**`（当前店铺会话分页、消息、发送、已读、未读总数）。
  - 前端新增 `@stomp/stompjs` 与共享 `ChatWorkspace` 组件：STOMP 客户端连接 `/ws`，`CONNECT` 头带当前 token，自动重连（3s）、`beforeConnect` 读取最新 token；消息先按 REST 拉取最近 50 条，STOMP 事件实时追加并按消息 ID 去重；当前会话收到对方消息自动调用已读接口；连接状态显示「实时连接中 / 正在连接 / 自动重连中」。
  - 买家端 `/messages`：顶部「消息」导航与未读角标（Pinia `chat` store 轮询/事件同步），商品详情点击「联系卖家」创建/复用会话后跳转指定会话；双栏布局（会话列表 + 聊天面板），未登录跳买家登录。
  - 卖家端 `/seller/chat`：共享聊天组件 `mode="seller"`，会话列表展示买家、商品、最后消息与未读角标；后台菜单显示未读总数；连接后自动选中第一个会话。
  - 部署：云端 nginx 增加 `location /ws` 反向代理（HTTP/1.1 + Upgrade/Connection upgrade 头，3600s 超时）；Vite 开发代理增加 `/ws` 且 `ws: true`。
- **验证**：
  - 新增 `SellerChatIntegrationTest`（4 个集成测试）：卖家预置/创建校验与商品隔离（401/403/409、默认下架、归属、跨店编辑/上下架/库存 404、公开接口返回店铺、管理员可管理全部）、评价回复隔离（仅本店评价、跨店 404、管理员仍可编辑、公开评价返回回复）、买卖聊天全流程（会话复用、越权 404、空白/超长校验、未读与已读、增量消息、Mockito 验证 WebSocket `convertAndSendToUser` 推送目标与事件内容）、STOMP CONNECT 鉴权（有效 JWT 生成 Principal、缺失/非法 token 抛「未登录或登录已过期」）。
  - 后端全量 `mvn -B -ntp test` 共 21 个测试全部通过；前端 `pnpm build` 通过。
  - 本地浏览器联调：`/login/seller` 卖家入口页面与标签页渲染正常；用卖家账号登录自动进入 `/seller/products`，仅看到归属自己的 5 个商品；卖家评价页正确加载本店评价；平台管理员从卖家入口登录进入 `/admin/dashboard`，在 `/admin/sellers` 成功新建第二个卖家「潮流数码二店」；卖家账号从买家入口登录被拒绝并自动清理登录态跳转 `/login/seller`；买家从商品详情「联系卖家」进入 `/messages?conversationId=2`；买家发送消息后卖家页面通过 STOMP 实时收到并自动已读；卖家在页面回复后买家经 REST/STOMP 均可见；使用 API 以买家身份再发消息，卖家页面无刷新实时收到；以卖家身份经 API 回复，买家页面无刷新实时收到；两端均显示「实时连接中」。
  - 云端部署：升级 jar + dist，Flyway V6 执行成功；nginx `/ws` 配置校验通过；默认卖家 `seller` 创建并归属 12 个演示商品；云端验证卖家登录角色为 `SELLER`、卖家商品 12 件（闪电优选店）、卖家访问管理员看板/买家聊天接口 403、管理员卖家列表显示 `seller/闪电优选店/12`、公开商品返回 `闪电优选店`；Node STOMP 客户端经云端 `ws://47.115.218.199/ws` 使用卖家 JWT 连接并订阅 `/user/queue/chat` 成功。

## 2026-12-25：演示商品本地图片

- 从 Pexels 免费图库收集 12 张对应品类的商品图，按 900×675（4:3）裁剪压缩后放到 `frontend/public/demo-products/`，构建时随 `frontend/dist/demo-products/` 部署，商品 `image_url` 使用相对路径 `/demo-products/xxx.jpg`，商品列表、热销推荐、详情页、购物车/订单/Favorites 等所有 `ProductImage` 场景统一展示，不依赖运行时外网图片 CDN。
- 12 张图片与云端 12 个演示商品一一对应：机械键盘、无线降噪耳机、便携充电宝、北欧风台灯、纯棉四件套、桌面收纳套装、简约双肩包、轻量运动跑鞋、精品挂耳咖啡、高山乌龙茶、精装手账本、《设计中的设计》；完整来源清单见 `docs/demo-images.md`。
- 本地 5 个开发测试商品已统一为完整演示商品：分类改名为 数码 / 影音数码 / 运动户外 / 箱包服饰，商品改名为 机械键盘 Pro / 无线降噪耳机 / 便携充电宝 / 轻量运动跑鞋 / 简约双肩包，并补齐真实商品描述与合理价格（229 / 399 / 129 / 329 / 189）；本地评价用户昵称与 `Real API verification review` 等测试文案也替换为真实买家昵称与评价内容（保留原订单、评价、收藏、聊天关系与商家回复）。
- 更新数据库 `products.image_url` 后同步递增 Redis 商品缓存版本（本地与云端执行 `INCR flashmall:cache:product:version`），公开列表/详情缓存即时生效；本地 Vite 与云端 nginx 均返回 `200 image/jpeg`，本地首页热销推荐与云端商品接口均已验证显示本地图片 URL。

## 2026-12-25：M11 站内通知中心与运营内容

按用户选择扩展“消息通知与运营内容包”：

- **数据库（Flyway V7）**：新增 `notifications`（用户、类型、标题、内容、跳转链接、业务 ID、`read_at`、时间索引）与 `site_contents`（类型 `BANNER/ANNOUNCEMENT/POPUP`、标题/副标题/正文、图片/链接及文字、排序、启用、生效开始/结束时间，类型检查约束）；预置 3 个首页 Banner、1 条顶部公告、1 个欢迎弹窗（使用本地商品图并链接到商品详情）。
- **站内通知后端（`com.flashmall.notification`）**：
  - `NotificationService` 提供统一创建与业务通知方法；`NotificationController` 提供分页（`unreadOnly`）、未读数、单条已读、全部已读接口，所有查询/更新限制在当前登录用户；他人/不存在通知返回 404「通知不存在」。
  - 触发接入：`PaymentService` 支付成功 → `ORDER_PAID`；`OrderService.ship` → `ORDER_SHIPPED`；`OrderService.confirm` → `ORDER_COMPLETED`；`OrderCancellationService.tryCancel` → `ORDER_CANCELLED`（区分用户取消/超时取消文案）；`ReviewService.create` → 通知商品所属店铺卖家 `REVIEW_RECEIVED`；`ReviewService.applyReply` 仅首次回复（原回复为空）通知评价作者 `REVIEW_REPLY`，编辑回复不重复打扰。
  - 聊天离线提醒：`ChatService` 注入 `SimpUserRegistry`，发送消息时若接收方当前没有 WebSocket 会话连接，则创建 `CHAT_MESSAGE` 通知（买家通知链接 `/messages?conversationId=...`，卖家通知链接 `/seller/chat?conversationId=...`）；同一会话未读聊天通知合并更新为最新消息，不重复堆积；买卖双方调用会话已读接口时自动将对应聊天通知标为已读。
  - 通知内容使用文本截断生成摘要；所有通知在业务事务内落库，随业务事务提交/回滚。
- **运营内容后端（`com.flashmall.content`）**：
  - `SiteContentService` 提供公开列表（仅 `enabled=true` 且当前时间在开始/结束时间窗口内，按 `sortOrder ASC, id DESC`）与后台分页/详情/创建/更新/启停/删除。
  - 校验：类型白名单、公告/弹窗正文必填、图片/链接格式（`/`、`http://`、`https://`）、开始时间不得晚于结束时间；错误返回 400，不存在返回 404「内容不存在」。
  - 接口：公开 `GET /api/site-contents?type=`；管理员 `GET/POST /api/admin/site-contents`、`GET/PUT/DELETE /api/admin/site-contents/{id}`、`PATCH /api/admin/site-contents/{id}/status`。SecurityConfig 放行公开 GET，管理接口受 `/api/admin/**` 保护。
- **前端通知中心与前台运营内容**：
  - 新增 Pinia `notifications` store 与 `NotificationsView.vue`；买家 `/notifications`、卖家 `/seller/notifications`、管理员 `/admin/notifications` 复用同一页面：全部/仅看未读切换、未读数、全部标为已读、分页、点击自动标已读并按 `link` 跳转（内部 `router.push`、外链新窗口）。
  - 商城顶部导航新增「通知」与未读角标，用户下拉新增「消息通知」；买家原「消息」聊天入口文案调整为「聊天」；卖家菜单新增「消息通知」并显示未读角标；后台顶栏新增 🔔 通知入口与角标；StoreLayout/AdminLayout 每 15 秒、路由切换与角色变化时刷新未读。
  - 新增 `AdminSiteContentsView.vue`（`/admin/contents`，管理员菜单「内容运营」）：筛选、分页、图片缩略图、启停、删除确认、新建/编辑弹窗（类型、标题/副标题/正文、图片预览、链接、排序、生效时间范围、启用开关与校验）。
  - 首页 `HomeView` 优先加载后台启用的 `BANNER` 作为动态轮播（本地/网络图片背景 + 渐变遮罩 + 标题/副标题/按钮文字，支持内链/外链跳转），无配置或失败时回退原有内置专题；`StoreLayout` 新增顶部公告条与公告弹窗、每日一次的欢迎弹窗（`localStorage` 按弹窗 ID + 日期记录已展示）。
- **验证**：
  - 新增 `NotificationContentIntegrationTest`（2 个集成测试）：① 运营内容公开列表、管理员权限、创建/校验（标题、类型、正文、链接、时间倒置）、未来生效/已过期内容不公开、更新、启停、筛选、404 与删除；② 通知中心覆盖订单支付/发货/完成/取消、评价新评价通知卖家、首次回复通知买家且编辑不重复、聊天离线提醒与合并、重复发送更新最新内容、会话已读自动已读通知、单条/全部已读、未读筛选、越权已读 404 与分页校验。
  - 后端全量 `mvn -B -ntp test` 共 23 个测试全部通过；前端 `pnpm build` 通过。
  - 本地浏览器联调：首次打开首页弹出「欢迎来到 FlashMall」弹窗（带本地书籍图、每日一次记录），关闭后可见后台下发的动态 Banner 轮播与顶部公告条；买家登录后顶部显示「通知」未读角标；通过卖家 API 回复聊天后，买家产生离线聊天通知，进入 `/notifications` 显示 1 条未读聊天通知，点击后自动标已读并跳转 `/messages?conversationId=2`，聊天消息正常显示且通知角标归零；管理员登录进入 `/admin/contents`，列表展示 5 条预置内容（3 Banner + 1 公告 + 1 弹窗）及图片缩略图、链接、排序、状态与编辑/停用/删除操作，新建内容弹窗字段与日期选择器正常渲染。
  - 云端部署：升级 jar 与 dist 后 Flyway V7 执行成功；`site_contents` 预置 3 Banner / 1 公告 / 1 弹窗，公开接口返回中文标题与本地图片/链接；`/api/notifications/unread-count` 未登录返回 401；SPA `/notifications` 可访问且新前端 chunk（NotificationsView、AdminSiteContentsView）已上线。
- **范围说明**：通知采用前台轮询/路由切换刷新未读数（发送消息、订单、回复等业务动作即时落库），未额外为通知建立第二条 WebSocket 推送通道；弹窗展示频率为每天一次/浏览器；欢迎弹窗与公告内容由管理员在后台配置，可随时启停或设定生效时间。

## 2026-12-25：修复同浏览器多标签切换账号导致买家聊天 403

- **现象**：本地测试“买家与客服聊天”时，买家端发送消息提示无权限。排查本地数据库发现测试买家 `jing`（USER）能成功创建会话（说明买家接口权限正常），但会话中没有消息；原因是同一浏览器普通标签间共享 `localStorage`，在另一个标签切换/登录卖家（或管理员）账号后，旧买家聊天标签页内存中仍显示买家界面，但请求携带的已是卖家/管理员 Token，访问 `/api/chat/**` 被 `SecurityConfig` 的 `hasRole("USER")` 拒绝返回 403「无权限执行该操作」。
- **修复**：
  - `auth` store 新增 `syncFromStorage()`；`App.vue` 监听 `storage` 事件同步跨标签登录态。账号被其他标签切换/退出时，旧标签自动清空购物车/聊天/通知角标；若当前页面对新角色不合法（例如买家聊天页变为卖家），提示并跳转到对应角色首页；若变为已登录状态停留在登录/注册页也自动跳转对应首页；退出登录时受保护页面跳转登录入口。
  - `ChatWorkspace` 发送前校验当前角色：买家模式要求 `auth.isBuyer`、卖家模式要求 `auth.canAccessSeller`；收到 403 时给出明确提示，说明同浏览器多标签登录会覆盖买家登录态，并建议使用无痕窗口或另一个浏览器同时测试双方。
  - 未放宽后端权限：`/api/chat/**` 仍严格仅 `USER` 可访问，`/api/seller/chat/**` 仅卖家/管理员可访问。
- **验证**：前端 `pnpm build` 通过；本地浏览器双标签复现验证——标签 A 以买家登录打开 `/messages?conversationId=2` 正常显示聊天与发送框；标签 B 清空登录态并登录卖家后，标签 A 自动同步角色并跳转到 `/seller/products`（不再停留在买家聊天页触发 403）。云端前端 dist 已同步更新。测试双方聊天请使用普通窗口 + 无痕窗口分别登录买家与卖家账号。

## 2026-12-25：买家端提示语人性化与隐藏库存数量

- **购物车/下单报错不再暴露库存数量**：
  - 原 `库存不足，当前库存 10，购物车已有 2`、`库存不足，当前库存 5` 等提示改为：`「商品名」库存不足，请调整购物车中的数量后再试` / `「商品名」库存不足，请减少购买数量后再试`；下单与异步落库失败文案统一为 `「商品名」库存不足，请调整购买数量后再试`，不再出现库存/购物车数量与商品 ID。
  - 数量上限提示由 `数量不能超过 9999` 改为 `购买数量过多，请减少后再试`；数量下限改为 `购买数量至少为 1 件`；重复商品下单改为 `同一商品请合并购买数量后再下单`；下架商品改为 `「商品名」已下架，请选择其他商品`；购物车冲突改为 `购物车更新失败，请稍后重试` / `购物车中已没有这件商品，请刷新后重试`。
  - 全局请求异常提示由 `请求体格式错误`、`缺少请求参数: xxx`、`参数类型错误: xxx` 改为 `提交的信息有误，请检查后重试`、`请求信息不完整，请刷新页面后重试`、`请求信息有误，请刷新页面后重试`。
- **买家端不再展示精确库存数量**：
  - 首页商品卡片、热销卡片（原仅显示库存/已售，不改已售）、商品详情、购物车、结算页失效原因、收藏页统一改为 `有货` / `暂时缺货` / `已售罄` / `库存不足，请减少购买数量`。
  - 商品详情移除「单次最多购买 N 件」，改为 `数量有限，售完即止`；购买数量输入框仍按真实库存限制可选上限，但不向买家显示具体数字。
  - 购物车底部提示改为 `部分商品状态有变化，请调整后再结算`；结算提交超时提示保留业务规则但不再暴露库存数字；卖家/管理员后台的库存数字保留用于运营。
- **测试同步**：更新 `TradeApiIntegrationTest` 中购物车/下单库存与数量校验断言；后端全量 23 个测试通过、前端 `pnpm build` 通过；本地后端 jar 与前端资源已重启更新，云端同步部署。

## 2026-12-25：M12 统一账号与卖家资格申请

- **账号模型调整**：
  - 保留 `USER` / `SELLER` / `ADMIN` 三种角色值，但 `SELLER` 语义调整为“买家 + 已认证卖家资格”：`SELLER` 同样拥有全部买家能力，前端 `isBuyer` 包含 `USER` 与 `SELLER`，`/api/chat/**` 权限由仅 `USER` 放宽为 `USER` / `SELLER`；`/api/seller/**` 继续仅 `SELLER` / `ADMIN`，`/api/admin/**` 仅 `ADMIN`。
  - `UserView` 新增 `shopId`（仅卖家/管理员有店铺时返回），登录、刷新、`/api/auth/me` 统一携带，供前端判断自有商品与卖家入口。
  - `/api/auth/register` 注册默认 `USER`；统一登录入口 `/login` 不再区分买家/卖家，登录后除管理员进入 `/admin/dashboard` 外均进入商城 `/`；`/login/buyer`、`/login/seller` 保留兼容重定向并传递 query。
  - 前端 `auth.restoreProfile()` 检测到角色或 `shopId` 变化时自动调用 `/api/auth/refresh` 轮换 access/refresh token，使审核通过后的账号无需手动退出即可进入卖家后台。
- **开店申请与审核（Flyway V8 新增 `seller_applications`）**：
  - 表字段：申请人 `user_id`、店铺名称、简介、状态（`PENDING`/`APPROVED`/`REJECTED`）、审核备注 `review_remark`、审核人/时间、创建/更新时间；索引覆盖用户+状态、店铺名+状态。
  - 买家接口：`GET /api/seller-applications/me` 返回最近一次申请（无申请时数据为空）；`POST /api/seller-applications` 提交申请。校验：管理员无需申请；已开通卖家或已有店铺不可重复申请；同一用户仅允许一个待审核申请；店铺名不能与现有店铺或他人待审核申请重复。
  - 管理员接口：`GET /api/admin/seller-applications?page=&size=&status=&keyword=` 分页（状态筛选 + 店铺名/简介/申请人用户名/昵称关键字）；`POST /api/admin/seller-applications/{id}/approve` 通过；`POST /api/admin/seller-applications/{id}/reject` 驳回（驳回原因必填）。已处理申请再次审核返回 409「该申请已处理，请刷新后重试」。
  - 审核通过在同一事务内校验并创建 `ACTIVE` 店铺、将用户角色升级为 `SELLER`、更新申请为 `APPROVED`；驳回后保留申请记录并允许修改资料重新提交。审核结果写入站内通知 `SELLER_APPLICATION`（通过链接 `/seller/products`，驳回链接 `/account/seller-application` 并附原因）。
- **交易与聊天边界**：
  - `CartService.addItem/updateItem`、`OrderSubmissionService.buildSnapshot` 校验商品所属店铺，禁止购买自己店铺的商品；商品详情对自有商品禁用加购/立即购买并隐藏「联系卖家」。
  - `ChatService.startBuyerConversation` 禁止卖家与自己店铺发起会话；卖家可作为买家咨询其他店铺。
  - 传统管理员创建卖家接口 `POST /api/admin/sellers` 继续保留，便于平台直接预置/邀请卖家。
- **前端页面**：
  - `LoginView` 精简为统一登录表单与统一品牌说明，移除双入口标签页与角色入口校验；`RegisterView` 文案同步说明可申请开店。
  - 商城导航与用户菜单对 `SELLER` 显示购物车、订单、聊天等买家入口，同时显示「卖家后台」；未开通卖家资格的买家显示「申请成为卖家」。
  - 新增个人中心菜单「卖家资格」与 `/account/seller-application` 页面：根据账号状态展示申请书表单、待审核详情与刷新状态、驳回原因与重新提交、已开通后的卖家后台/继续逛商城入口。
  - `AdminSellersView` 改为「开店申请 / 卖家列表」双标签：申请支持状态筛选、关键字搜索、通过确认、驳回原因弹窗与分页；保留新建卖家与卖家列表。
  - `NotificationsView` 增加 `SELLER_APPLICATION` 类型展示。
- **测试与验证**：
  - 新增 `SellerApplicationIntegrationTest`（2 个集成测试）：覆盖统一账号申请→管理员通过→角色升级与 token 刷新后卖家权限、卖家保留买家购物车/聊天能力、禁止购买自有商品、禁止与自有店铺聊天、驳回→重新提交、店铺名冲突、通知与权限校验。
  - 更新 `SellerChatIntegrationTest`：卖家账号访问买家聊天未读接口由 403 改为 200。
  - 后端全量 `mvn -B -ntp test`：25 个测试全部通过；前端 `pnpm build` 通过。
  - 本地部署验证：重启本地后端后 Flyway V8 自动执行；统一登录页 `/login` 正常展示且无买家/卖家入口切换；本地默认卖家 `seller / seller123` 登录后进入商城，顶部可见「我的订单 / 购物车 / 聊天 / 通知」，用户菜单可进入卖家后台，访问自有商品详情显示「这是你店铺的商品，暂不支持购买」且加购/立即购买禁用、联系卖家隐藏；通过本地 API 冒烟验证临时买家提交申请→管理员通过→同一账号角色升级 `SELLER`、获得 `shopId`、卖家商品接口与买家聊天接口均 200，临时数据已清理。
  - 云端部署验证：上传新 jar 与前端 dist 后重启，Flyway V8 执行成功，`/api/health` 返回 UP，新前端入口资源 `index-B8T2bpDn.js` 已上线；云端卖家 `seller` 登录返回 `SELLER` 与 `shopId=2`，买家聊天未读与购物车接口均 200；管理员登录返回 `ADMIN`，开店申请分页接口 200（当前 0 条待审核）。

## 2026-12-25：M13 首页改版与演示目录扩充

- **主页与分类页改版（方案 B：首页发现页 + 分类中心）**：
  - 默认首页结构：公告条 → 紧凑 Banner 轮播（200px）→ 「热销榜」Top3 横排紧凑小卡 → 「为你推荐」个性化推荐流；移除首页分类条、筛选工具栏与全部商品网格，热销榜卡片不再展示销量数字。
  - 推荐流：前端读取本地最近搜索记录并合并热搜关键词，请求 `GET /api/products/recommendations?keywords=&limit=16`；后端对每个关键词按名称 100 / 分类 60 / 店铺 30 / 描述 20 的权重加权（越靠前的关键词权重越高），同分按有货优先、销量倒序与商品 ID 倒序排列，不落库任何关键词；无搜索历史时使用热搜词与热销兜底。首页初始展示 8 件，点击「加载更多好物」每次追加 4 件、最多 16 件，之后展示「查看全部分类」；推荐卡片与分类/搜索页统一复用 `ProductCard.vue`，不展示销量/库存数字。
  - 新增商品分类页 `/categories`（`CategoryView.vue`）：左侧分类导航（全部 + 5 个分类，移动端横向滚动），右侧筛选工具栏（排序 / 价格区间 / 仅看有货）+ 4 列商品网格；每页 12 件，支持「加载更多」按钮与滚动接近底部自动加载，支持 `/categories?categoryId=...` 深链；旧 `/?categoryId=...` 自动重定向到分类页。顶部导航「商品分类」由下拉菜单改为页面链接。
  - 销售演示数据：本地与云端再新增 4 个商品（真无线蓝牙耳机 23、陶瓷马克杯 15、原木桌面台灯 19、防滑瑜伽垫 13）与 4 张 Pexels 图片，合计 22 个在售商品、6 个卖家店铺、5 个分类，便于测试推荐、分类加载更多与滚动加载。
  - 搜索区整合：移除首页独立的「热门搜索 / 最近搜索」卡片，新增 `frontend/src/utils/searchHistory.ts` 统一维护静态兜底关键词与 `localStorage` 搜索历史（最多 8 条）；`StoreLayout` 搜索框支持点击/聚焦弹出下拉菜单，包含「最近搜索」历史标签（可清空）与双列「热搜榜」排行榜（前 3 名高亮 +「热」标记），并美化输入框聚焦与下拉面板样式；提交搜索、点击词条或路由携带 `keyword` 时自动记录历史；搜索/分类筛选状态隐藏 Banner 与热销区，让结果更靠前。
  - 热搜榜（方案 3：动态统计 + 静态兜底）：新增 `SearchController` / `HotSearchService`，公开接口 `GET /api/search/hot?limit=8` 与 `POST /api/search/records`；搜索词写入 Redis ZSET `flashmall:search:hot`（`ZINCRBY +1`，关键词去首尾空白并压缩空格，1–50 字），读取时按次数倒序取前 N（limit 1–20），动态数量不足时用 8 个静态兜底词补齐，Redis 异常时降级只返回兜底词；**公开接口仅返回关键词字符串数组，不向客户端暴露搜索次数**，前端下拉面板只展示排名与关键词，接口失败时保留静态兜底词。已向本地 Redis 写入模拟数据（机械键盘 68、耳机 54、咖啡 46、鼠标 39、香薰蜡烛 32、台灯 27、双肩包 25、跑鞋 18），点击热搜或提交搜索会实时 +1（仅用于内部排序）。
  - 热销榜由 4 个大卡改为 Top3 横排紧凑卡（仍按销量倒序且有货商品优先，仅默认首页显示）；商品列表每页 `PAGE_SIZE` 由 10 提升为 12。
  - 原有销量榜 `/sales-ranking`、搜索结果页 `/search?keyword=...` 保持不变并复用 `ProductCard.vue`；销量榜展示前 10 名排行与详情跳转，搜索页支持筛选、分页与加入购物车，均不展示销量/库存数字。
  - 响应式：≤1080px 商品 3 列；≤820px 商品 2 列、热销 1 列；≤520px 热销/商品单列。
- **演示数据扩充与统一（本地 + 云端）**：
  - 新增 6 张 Pexels 演示图：`mouse.jpg`（无线静音鼠标）、`speaker.jpg`（桌面蓝牙音箱）、`smartwatch.jpg`（轻智能运动手表）、`candle.jpg`（香薰蜡烛）、`tumbler.jpg`（不锈钢保温随行杯）、`tote-bag.jpg`（简约帆布托特包），同步更新 `docs/demo-images.md`。
  - 本地补齐居家生活馆 3 个商品（北欧风台灯、纯棉四件套、桌面收纳套装）与咖啡文创馆 4 个商品（精品挂耳咖啡、高山乌龙茶、精装手账本、《设计中的设计》），商品分类统一为 5 类：数码、家居生活、服饰鞋包、食品饮料、图书文创。
  - 新增卖家 `seller2`（潮流数码二店，3 个数码商品）与 `seller_lifestyle`（慢生活杂货铺，3 个家居/服饰商品）；本地与云端各为 6 个卖家店铺、18 个在售商品，演示销量同步填充（机械键盘 Pro 36、无线降噪耳机 28、精品挂耳咖啡 25 等），热销榜可展示多店铺商品。
  - 商品缓存版本已递增，本地/云端分类与商品缓存已刷新。
- **验证**：
  - 前端 `pnpm build` 通过；本地浏览器验证首页：Banner 高度 200px、3 个热销卡、5 个分类、商品列表每页 12 件共 18 件，热销榜位于商品分类上方，已移除场景区块；搜索框点击弹出双列热搜榜（仅排名与关键词，无搜索次数）与历史记录下拉，点击「耳机」后搜索框自动填入「耳机」并展示搜索结果，Redis 中耳机的搜索次数从 54 增至 55，验证真实统计生效且次数不对外暴露；修复后端返回字段与前端不匹配导致热搜榜无法展示/点击的问题（统一接口返回关键词字符串数组）。
  - 销量榜页面验证：本地访问 `/sales-ranking` 正常展示 10 个商品，顺序与累计销量一致，点击商品行或「查看详情」跳转对应商品详情页，支持直接加入购物车。
  - 搜索结果页验证：首页搜索「咖啡」跳转 `/search?keyword=咖啡` 并独立展示搜索结果（仅 1 件精品挂耳咖啡），点击卡片跳转 `/products/28` 商品详情；搜索页点击热搜「耳机」自动填入搜索框并展示「耳机」搜索结果；旧链接 `/?keyword=咖啡` 自动重定向到 `/search`。
  - 首页推荐与分类页验证：`GET /api/products/recommendations?keywords=咖啡` 首条为精品挂耳咖啡；首页展示 Banner + 热销榜 3 件 + 为你推荐 8 件（根据最近搜索提示），点击加载更多依次变为 12、16 件，随后出现「查看全部分类」；`/categories` 展示 6 个分类入口（全部 + 5 类）与 22 件商品，初始 12 件，点击加载更多或滚动到底自动补齐 22 件；切换「家居生活」显示 7 件并更新 URL `/categories?categoryId=13`；旧 `/?categoryId=13` 自动重定向到分类页。
  - 后端新增 `CoreApiIntegrationTest.productRecommendationsPrioritizeKeywordMatches`，覆盖关键词加权排序、无关键词兜底与 limit 校验；后端全量 `mvn -B -ntp test`：27 个测试全部通过。
  - 后端新增 `CoreApiIntegrationTest.hotSearchMergesRedisRankingWithFallback`：覆盖无数据时兜底、关键词校验、Redis 计数排序与兜底补齐、公开响应仅含关键词字符串、limit 范围校验；后端全量 `mvn -B -ntp test`：26 个测试全部通过。
  - 已统一推送 `main` 并部署最新后端 jar 与前端 dist 到云端；云端核对 22 个在售商品（每页 12）、推荐接口关键词排序（咖啡优先精品挂耳咖啡）、热搜关键词列表、搜索结果/分类/销量榜 SPA 路由及 22 张商品图片资源均正常，本地后端 `18080` 与前端 `5173` 保持运行。

## 2026-12-25：M14 优惠券与年终好物节

按用户确认的方案 B 落地优惠券与年终好物节活动：

- **优惠券模型（Flyway V9）**：
  - `coupons`：优惠券模板，`threshold_amount = 0` 表示无门槛券，`discount_amount` 为优惠金额；含总发行量 `total_quantity` 与已领计数 `claimed_count`、领取与使用起止时间、说明、状态 `ENABLED/DISABLED`。
  - `user_coupons`：用户券，状态 `UNUSED/LOCKED/USED/EXPIRED`，记录 `order_id`、`locked_order_no`、领取/使用时间；唯一约束 `(user_id, coupon_id)` 保证每人每券限领 1 张，索引支持按用户/券/订单查询。
  - `orders` 增加 `original_amount`（商品金额）、`discount_amount`（优惠金额）、`user_coupon_id`、`coupon_name`；`total_amount` 语义调整为实付金额，历史订单按 `original_amount = total_amount` 回填。
  - V10 将 `site_contents` 中年终好物节公告的 `link_url` 更新为 `/campaign/year-end`，并预置 3 张演示券（满 100 减 15、满 200 减 30、无门槛 5 元）。
- **领券并发控制**：`CouponService.claim` 先查数据库重复领取与时间窗；随后通过 Redis Lua 原子完成「库存键懒初始化（按数据库 `total_quantity - claimed_count`）→ 校验用户限领集合 → 扣减库存并记录用户」，返回售罄/重复；Redis 异常时降级为数据库校验。数据库侧仍使用 `UPDATE coupons SET claimed_count = claimed_count + 1 WHERE id = ? AND status = 'ENABLED' AND claimed_count < total_quantity` 条件更新与唯一索引兜底；任一步失败通过补偿脚本删除库存键并移除限领标记，下一次领取按数据库剩余量重新初始化，确保不超发、不重领。管理员修改发行量或启停后删除库存键触发重新初始化。
- **订单联动**：
  - `OrderSubmissionService` 在库存预扣前调用 `CouponService.reserveForOrder` 将券 `UNUSED -> LOCKED` 并绑定 `orderNo`，计算 `discount = min(discountAmount, originalAmount)` 与 `payable = originalAmount - discount`；后续库存预扣/消息投递失败时在 catch 中按 `orderNo` 释放锁定。
  - `OrderCreateMessage` 携带 `originalAmount / discountAmount / totalAmount / couponName / userCouponId`；`OrderPersistenceService` 落库订单与优惠快照后按 `orderNo` 将锁定券关联 `order_id`；`OrderCreateConsumer` 在落库失败补偿时释放该券。
  - `PaymentService` 支付事务内调用 `markUsed` 将锁定券核销为 `USED` 并写入使用时间，支付金额取订单实付金额。
  - `OrderCancellationService` 在手动取消与超时取消的同一取消事务内调用 `releaseOnCancel`，将 `LOCKED` 且订单匹配的券返还为 `UNUSED` 并清空订单关联；重复取消/重复超时不会重复操作。
- **接口与页面**：
  - 公开 `GET /api/coupons` 仅返回展示所需字段与领取状态，不暴露总发行量/已领数量；登录接口提供领券、我的优惠券、结算可用券；管理员接口提供分页、新建、编辑、启停。
  - 公告条复用现有 `ANNOUNCEMENT`：有 `linkUrl` 时点击直接跳转对应站内页面，右侧新增独立关闭按钮，使用 `localStorage` 键 `flashmall_announcement_closed_{id}_{yyyy-MM-dd}`（按本地日期）当天隐藏、次日恢复。
  - 新增 `/campaign/year-end` 活动页、`/account/coupons` 我的优惠券、`/admin/coupons` 后台管理；顶部导航新增「领券中心」，用户下拉与个人中心菜单新增「我的优惠券」；`/checkout` 新增优惠券选择与实付金额试算；`/orders/:id` 展示商品金额/优惠券抵扣/实付金额。
  - 页面文案保持自然委婉并带「请」，买家端不展示库存、销量、发行量等内部数字。
- **验证**：新增 `CouponIntegrationTest` 3 个集成测试（领券限领/库存/结算可用状态、下单锁券/不可复用/支付核销/取消与超时返还后再次使用、6 人并发抢 3 张恰好 3 人成功）；后端全量 30 个测试通过，前端 `pnpm build` 通过；本地浏览器联调公告跳转/关闭、活动页领券、我的优惠券、结算选券、订单详情和后台优惠券管理；提交推送 `main` 并部署云端（`index-B3Jx3mLD.js`），云端 Flyway V9/V10 执行成功，活动券/公告链接/管理端/SPA 路由与资源核对通过。

## 2026-12-25：下线首次访问欢迎弹窗

- 移除 `StoreLayout` 首次访问欢迎弹窗的前台展示逻辑（`POPUP` 拉取、`popupTimer`、弹窗模板与样式），首页首次打开即直接展示公告条 + 首页内容，避免弹窗影响浏览体验；后台 `site_contents` 的 `POPUP` 类型保留为预留配置并在管理端标注「前台暂不展示」。

## 2026-12-25：M15 限时秒杀

按方案 A 落地限时秒杀活动，复用现有 Redis 库存预扣、RabbitMQ 异步下单、优惠券与超时取消链路：

- **数据库（Flyway V11）**：
  - `seckill_activities`：活动名称、商品、秒杀价、总数量、已抢数量、每人限购、起止时间、说明、启停状态；索引 `(status, start_time, end_time)` 与 `product_id`。
  - `seckill_user_quotas`：`(activity_id, user_id)` 唯一，`used_quantity` 记录占用名额；`seckill_orders`：`order_no` 唯一，记录活动/用户/商品/秒杀价/数量及状态 `RESERVED → CONFIRMED → RELEASED`。
  - `orders` 增加 `seckill_activity_id`、`seckill_name`；预置 2 场演示秒杀（机械键盘 Pro ¥159/20 件、防滑瑜伽垫 ¥99/20 件，每人限购 1 件，7 天有效）。
- **管理端规则**：秒杀价需低于商品原价；新增/增加的数量不能超过商品当前库存（编辑时按 `totalQuantity - claimedCount` 校验）；每人限购不能超过秒杀总量；结束时间需晚于开始时间且晚于当前时间；已有用户参与后不可更换商品，数量不可小于已抢数量；修改/启停后清理该活动 Redis 名额缓存以便按数据库状态重建。
- **并发与一致性**：
  - Redis Lua `RESERVE_SCRIPT`：库存键 `flashmall:seckill:stock:{activityId}` 不存在时按数据库剩余名额（`totalQuantity - claimedCount`）懒初始化；用户哈希 `flashmall:seckill:users:{activityId}` 字段不存在时读取数据库 `seckill_user_quotas.used_quantity` 作为基数；在同一脚本内校验 `used + qty <= perUserLimit` 与剩余名额 `>= qty`，原子更新库存、用户哈希与 TTL；返回 `-1` 售罄或 `-2` 达限购。
  - 数据库兜底：`UPDATE seckill_activities SET claimed_count = claimed_count + ? WHERE id = ? AND status='ENABLED' AND claimed_count + ? <= total_quantity`；`INSERT IGNORE` 用户配额行后 `UPDATE ... WHERE used_quantity + ? <= limit`；插入 `seckill_orders`。任一步失败通过 `COMPENSATE_SCRIPT` 归还 Redis 库存与用户占用并回滚事务。Redis 不可用时沿用数据库校验。
  - 名额释放：`releaseByOrderNo` 在事务内按 `order_no` 将 `RESERVED/CONFIRMED` 条件更新为 `RELEASED`，扣减活动 `claimed_count` 与用户 `used_quantity`，并在事务提交后通过 `RELEASE_SCRIPT` 尝试归还 Redis 库存与用户占用（键不存在时跳过，下次按数据库剩余量初始化）。
- **订单联动**：
  - `POST /api/orders` 新增可选 `seckillId`；`OrderSubmissionService` 要求秒杀订单仅含 1 个商品、数量不超过每人限购，按秒杀价构建订单项快照后先预占秒杀名额，再锁定优惠券并预扣商品库存；秒杀订单同时消耗商品真实库存，`originalAmount` 为秒杀价合计，优惠券门槛按秒杀价合计计算。
  - `OrderCreateMessage` 携带 `seckillActivityId / seckillName`；`OrderPersistenceService` 落库订单与明细后关联 `seckill_orders.order_id` 并置为 `CONFIRMED`，秒杀订单不清空用户购物车；`OrderCreateConsumer` 落库失败时释放秒杀名额与优惠券并补偿商品库存。
  - `OrderCancellationService` 在手动取消与超时取消的同一事务内释放秒杀名额；支付成功沿用正常支付与销量累计，名额保持已占用。
- **前端**：
  - 顶部导航新增「秒杀」，新增 `/seckill` 页面：活动主视觉、活动卡片（商品图、名称、说明、秒杀价/原价、每人限购、起止时间、倒计时、状态标签与「立即抢购」），未登录点击先去登录并回跳秒杀结算页；不展示库存、总数量、已抢数量等内部数据。
  - `/checkout` 支持 `?seckillId=&quantity=` 秒杀模式：展示秒杀商品、秒杀价、原价与限购说明，复用地址、优惠券与金额试算；活动状态不可用或自有店铺商品显示原因并禁用提交；提交时携带 `seckillId`。
  - `/orders/:id` 订单信息新增秒杀活动名称；`/admin/seckill` 新增后台秒杀活动管理（筛选、分页、新建/编辑、启停与限量/已抢/限购数据）。
- **验证**：新增 `SeckillIntegrationTest`（4 个集成测试）覆盖管理端校验与公开视图字段、秒杀价下单并叠加优惠券、每人限购与取消返还、不影响购物车、5 人并发抢 2 件不超卖、取消与超时取消释放名额；后端全量 34 个测试通过，前端 `pnpm build` 通过；本地浏览器联调秒杀专区、秒杀结算下单与订单详情秒杀信息、后台秒杀列表与新建弹窗，取消订单后名额与库存恢复；提交推送 `main` 并部署云端（入口 `index-BXEQZI6K.js`），云端 Flyway V11 执行成功，活动接口/管理端/SPA 路由与资源核对通过。

## 2026-12-25：登录页精简与管理员权限边界

- **登录页**：`LoginView` 改为中心简洁卡片，仅保留品牌、标题、用户名/密码、登录按钮、注册与返回商城链接，移除原左侧宣传面板、卖点清单与管理员提示，减少首屏信息干扰；`RegisterView` 后续同步改为简洁卡片。
- **管理员去卖家化**：`auth.canAccessSeller` 改为仅 `SELLER`；`StoreLayout` 不再向管理员展示卖家后台入口；`AccountView` 对管理员隐藏卖家资格及买家菜单；路由守卫对管理员访问 `/seller/**` 提示并跳转 `/admin/dashboard`，对需要买家身份的路由（购物车/结算/订单/地址/收藏/优惠券/聊天/卖家资格）提示并返回管理后台；后端 `/api/seller/**` 收紧为仅 `SELLER`（管理员访问 403），管理端 `/api/admin/**` 保持不变。
- **管理员仅浏览商城**：`ProductDetailView` 对管理员隐藏购买数量、加购、立即购买、收藏与联系卖家操作并显示仅浏览提示；`ProductCard`、首页热销榜、销量榜、秒杀专区的购买按钮对管理员禁用并显示「仅浏览 / 仅限买家参与」；管理员仍可访问首页、分类、搜索、销量榜、秒杀、领券活动与商品详情等浏览页面。
- **验证**：前端 `pnpm build` 通过；后端 `SellerApplicationIntegrationTest`、`SellerChatIntegrationTest` 定向 6 个测试通过（含管理员访问 `/api/seller/products` 403）；本地浏览器验证简洁登录卡片、管理员导航/菜单、商品详情仅浏览提示、`/seller/products` 与 `/cart` 拦截回管理后台；云端部署后入口 `index-WHDAbulK.js`，管理员访问卖家接口 403、卖家 200，管理端与公开商城接口及页面均正常。

## 2026-12-25：结算页新地址自动保存地址簿

- `CheckoutView` 在提交订单成功后调用 `saveNewAddressToBook()`：仅当 `selectedAddressId` 为空（使用新地址或手动修改过地址内容）且地址簿中不存在相同「收货人 + 电话 + 地址」时，调用 `POST /api/user/addresses` 保存；首个地址自动成为默认地址，已有默认地址时作为普通地址追加。
- 地址保存失败不影响已提交订单，仅提示用户可在个人中心手动添加；保存成功后同步更新本地地址列表与选中项。
- 收货信息卡片增加自动保存提示文案。

## 2026-12-25：顶部导航栏三栏布局

- `StoreLayout` 头部结构拆分为 `.store-header-left`（品牌 + 商城浏览导航：首页/商品分类/销量榜/秒杀/领券中心）、中间 `.store-search`、右侧 `.store-header-right`（仅头像用户菜单或登录/注册）；我的订单、购物车、我的聊天、消息通知（含顶部通知入口）等个人功能统一收进头像下拉菜单，不再放在顶部导航，降低顶部拥挤。
- `.store-header-inner` 为三列 Grid（`auto minmax(0,1fr) auto`），导航字号恢复 13px、间距 6px 8px；969px 窗口实测头部高度 64px、左侧 6 项导航、搜索框约 316px 宽、右侧头像位于同一横向行且无横向溢出；≤940px 才折行，≤560px 进一步收紧。

## 2026-12-25：体验打磨（注册页、头像菜单提示、商品详情活动、地址反馈、窄屏）

- **注册页**：`RegisterView` 改为与 `LoginView` 一致的简洁居中卡片，去掉左右大面板与宣传卖点，保留完整表单校验与注册成功跳转登录逻辑。
- **头像菜单提示**：`StoreLayout` 重新引入购物车 store；`hasAccountBadge` 根据买家购物车数量、聊天未读、通知未读（管理员仅通知未读）控制头像小红点；头像菜单中「我的聊天」「消息通知」「购物车」使用 `.store-menu-row` + `.store-menu-badge` 展示数量徽标。
- **商品详情活动**：`ProductDetailView` 并行请求 `GET /api/seckill/activities` 与 `GET /api/coupons`，按商品匹配秒杀活动（进行中优先）展示秒杀价/原价/状态/限购与跳转秒杀结算或秒杀专区的按钮，同时展示活动优惠券概要与去领券入口；管理员在秒杀进行中时按钮禁用并显示仅限买家参与。
- **地址保存反馈**：`CheckoutView` 新地址保存结果区分 `saved/skipped/failed`；保存成功时下单提示合并告知已保存到地址簿；已有地址时展示「将新地址设为默认地址」勾选，保存时传入 `isDefault` 并同步本地地址列表默认状态。
- **窄屏修复**：`CategoryView` 窄屏 `.category-layout` 改为 `minmax(0, 1fr)` 且 `.category-side` 加 `min-width: 0`，修复分类横向滚动列表撑开 Grid 导致页面视口宽度膨胀到 643px 的问题；Edge CDP 390px 检查其余页面均无页面级横向溢出（轮播轨道与后台横向滚动侧栏除外）。

## 2026-12-25：头像菜单未处理订单数量提示

- 后端 `OrderQueryService.activeCount` 使用 `orders` 条件统计当前用户 `PENDING_PAYMENT/PAID/SHIPPED` 数量，`OrderController` 新增 `GET /api/orders/active-count` 返回 `{ count }`。
- 前端 `api/order.ts` 新增 `getActiveOrderCountApi`，支付/取消/确认收货成功后派发 `flashmall:orders-changed` 事件；`StoreLayout` 维护 `activeOrderCount`，在头部徽标刷新、路由切换、15 秒轮询与事件触发时更新，并在头像菜单「我的订单」显示数字徽标、计入头像小红点条件。

## 2026-12-26：M16 商品多规格 SKU

- **需求与方案选择**：商品需要可选更多属性（如机械键盘 86键/68键、不同颜色）。对比完整多规格 SKU、轻量选项（共享价格库存）、选项加价 + 共享库存后，选择**完整多规格 SKU**：每个规格组合独立价格、库存和图片，购物车/订单/秒杀精确到 SKU；老商品自动迁移为默认单规格，保持兼容。
- **数据库（Flyway V12）**：
  - 新增 `product_skus`：`product_id`、`spec_values`（JSON 文本，如 `[{name:"键位",value:"86键"},{name:"颜色",value:"黑色"}]`）、`spec_summary`、`price`、`stock`、`image_url`、`enabled` 与时间戳；索引 `(product_id, enabled)`，外键关联商品，检查约束保证价格 > 0、库存 ≥ 0。
  - 为全部存量商品各回填一条「默认规格」SKU（价格、库存沿用原商品与 `inventory`）。
  - `cart_items` 新增 `sku_id` 并回填默认 SKU，唯一键由 `(user_id, product_id)` 改为 `(user_id, sku_id)`；`order_items` 新增 `sku_id`、`sku_name` 并回填，唯一键改为 `(order_id, sku_id)`，历史订单可同时包含同商品不同规格；`seckill_activities`、`seckill_orders` 新增 `sku_id` 并回填默认 SKU。
  - `inventory.stock` 继续保留为商品启用 SKU 库存汇总，`products.price` 继续保留为启用 SKU 最低价，使列表筛选/排序 SQL、看板聚合与旧库存接口无需重写。
- **SKU 模型与兼容**：
  - `ProductSkuService` 将 SKU 库存作为权威库存，所有 SKU 变更后同步 `inventory` 汇总并写入 Redis；商品新增/编辑请求新增可选 `skus[]`，每个 SKU 支持最多 5 个规格属性，单商品最多 50 个 SKU；规格组合按属性名排序规范化为唯一键校验重复，非法/重复组合返回 400。
  - 编辑商品传入 `skus` 时按组合匹配复用原 SKU（保留 id），新组合插入，未提交的旧组合置 `enabled=false` 停用而不物理删除；默认单规格升级多规格时，旧默认 SKU 行复用给首个未匹配的新组合，避免绑定旧 SKU 的秒杀活动或购物车引用失效。
  - 未传 `skus` 的新增/编辑请求沿用旧行为（单默认规格、单 SKU 改价）；未传 `skuId` 的加购/下单旧调用自动选择该商品首个启用 SKU；购物车旧 `PUT/DELETE /api/cart/items/{productId}` 在按 SKU 未命中时回退按商品匹配。
- **库存与秒杀**：
  - Redis 库存键由商品改为 `flashmall:sku:stock:{skuId}`；`StockService` 按 SKU 升序原子预扣，数据库兜底改为 `UPDATE product_skus SET stock = stock - ? WHERE id = ? AND enabled = 1 AND stock >= ?`；落库、取消、超时后同步汇总库存并回补 Redis。
  - 新增按规格调库存接口 `PUT /api/admin/products/{id}/skus/{skuId}/inventory` 与 `/api/seller/...` 对应接口；旧汇总库存接口按「目标总库存 - 当前启用 SKU 总库存」的差额分配到规格，兼容旧调用。
  - 秒杀活动绑定 `skuId`，秒杀价需低于该 SKU 价格、总量不超过该 SKU 库存；下单校验商品与 SKU 一致并扣对应 SKU 库存，取消/超时释放名额与 SKU 库存。
- **前端**：
  - 商品详情 `ProductDetailView`：根据启用 SKU 动态提取规格属性组并展示可点选项，联动所选 SKU 价格、库存状态、规格图片与秒杀活动（仅所选规格命中的活动展示），规格售罄时禁用购买并提示切换；加入购物车/立即购买携带 `skuId`。
  - 购物车、结算、订单列表/详情展示 `skuName` 规格文案并传递 `skuId`；再次购买按原 SKU 加购；秒杀专区与秒杀结算展示绑定规格。
  - 卖家/管理员商品管理 `AdminProductsView`：规格属性编辑器（属性名 + 逗号分隔值）一键生成 SKU 组合矩阵，逐 SKU 设置价格、库存、图片；调整库存弹窗按规格列出并分别保存；秒杀管理 `AdminSeckillView` 增加规格选择并校验所选规格价格/库存。
- **验证**：新增 `MultiSkuIntegrationTest` 2 个集成测试（多规格创建/校验/购物车分规格/混合规格下单/取消回补/旧调用兼容/规格停用与改价/规格与汇总库存调整、秒杀绑定具体 SKU/错误规格拒绝/库存与名额返还）；原有 34 个测试全量回归通过 + 新增 2 个用例定向复测通过（合计 36 个）；前端 `pnpm build` 通过；本地 Edge CDP 验证多规格选择价格联动、加购规格、购物车规格展示、后台规格编辑器与秒杀页；全站巡检无控制台异常与 4xx/5xx，390px 无页面级横向溢出。云端部署与验证见 [progress.md](progress.md)（Flyway V12 执行成功、健康检查 UP、新入口 `index-4JEYNg7P.js`、37 个在售商品与机械键盘 4 个 SKU 返回正常、历史订单/购物车默认 SKU 回填正常）。
- **演示数据**：本地与云端「机械键盘 Pro」升级为 4 个 SKU：键位 86键/68键 × 颜色 黑色/白色，价格 ¥299/¥309/¥279/¥289，库存 30/24/28/20；原机械键盘秒杀活动复用旧默认 SKU 并展示为 86键黑色（原价 ¥299，秒杀价 ¥159）。

## 2026-12-26：M17 账号更名、手机号注册与验证码登录标识

- **需求**：注册/登录页「用户名」与「昵称」文案易混淆，统一改为「账号」；新增手机号注册，并支持账号或手机号登录。确认方案为「账号 + 手机号都必填」，验证码先不接短信服务商、演示环境固定 `111111`。
- **数据库（Flyway V13）**：`users` 新增 `phone VARCHAR(20) NULL` 与唯一索引 `uk_users_phone`；存量用户手机号为空，继续用账号登录。`UserView`、`UserProfileView` 增加 `phone` 字段返回给本人/登录响应。
- **文案与兼容**：前端登录/注册、个人资料、管理员新建卖家、搜索占位与后端相关错误提示均把「用户名」替换为「账号」；接口字段保留 `username`（登录接口中可传账号或手机号），避免破坏现有 API 与测试。
- **注册与登录规则**：
  - 注册请求 `{ username, phone, smsCode, password, nickname? }`；账号 3-30 位字母/数字/下划线，手机号 `1[3-9]` 开头 11 位，验证码 6 位数字，密码 6-64 位。
  - 注册前依次校验账号已存在、手机号已存在、账号等于他人手机号、手机号等于他人账号，避免登录标识歧义；验证码校验通过后一次性消耗；管理员新建卖家账号同样禁止与现有手机号冲突。
  - 登录 `{ username, password }`：先按 `users.username` 查找，未命中再按 `users.phone` 查找，再校验密码；错误提示统一为「账号或密码错误，请检查后重试」。
- **验证码实现（演示短信通道）**：
  - `POST /api/auth/sms-code` 公开接口（加入认证限流桶），校验手机号格式与未注册；使用 Redis `setIfAbsent` 写入 60 秒冷却键，写入 5 分钟验证码键；返回 `expiresIn/resendAfter/demoCode`。
  - 固定验证码由 `flashmall.auth.mock-sms-code`（`MOCK_SMS_CODE`，默认 `111111`）配置；`SmsCodeService` 暂不调用第三方短信，仅记录日志并返回演示码，后续接真实短信时只需替换发送实现。
  - 前端获取验证码后显示 60 秒倒计时并展示「当前为演示环境，验证码均为 111111」；手机号修改会重置倒计时；注册成功跳转登录并预填账号。
- **前端**：`LoginView` 登录框改为「账号 / 手机号」；`RegisterView` 扩展为账号、手机号、验证码（获取按钮+倒计时）、昵称（选填）、密码、确认密码；`AccountProfileView` 展示账号与手机号。
- **验证**：`CoreApiIntegrationTest` 7 个测试通过（新增手机号注册/验证码/冲突/双登录/限频复测用例）；完整回归见 [progress.md](progress.md)（共 37 个测试）；前端 `pnpm build` 通过；Edge CDP 完成注册页验证码发送与倒计时、111111 注册跳转登录、手机号登录、个人资料账号/手机号展示、清除会话后账号登录；云端部署验证通过：Flyway V13 执行成功，健康检查 UP，新入口 `index-DhQiTrve.js`；旧账号仍可按账号登录，验证码接口返回 `111111`，新账号注册后账号与手机号均可登录到同一用户，商品与多规格数据保持不变。

## 2026-12-26：项目知识库（规则 / SDD 规范 / 项目技能）

- **背景**：项目经过 M1–M17 多轮迭代，决策、规格、部署方式与踩坑分散在长对话和 `docs/` 中；新对话需要快速掌握用户协作习惯、长期目标、短期状态、架构不变量和操作流程。
- **方案**：在仓库内新增 `knowledge/` 三类 Markdown 知识库，并用根目录 `AGENTS.md` 作为自动入口；不引入外部向量库/知识管理服务，零依赖、可读、可审阅、随代码提交与回滚。
- **结构**：
  - `knowledge/rules/`：用户协作与编码原则、产品/角色/UX 规则、架构不变量、领域数据规则、交付/部署纪律；
  - `knowledge/sdd/`：轻量 SDD 工作流（Intake → Spec → Plan → Tasks → Implement → Verify → Sync）、规格与计划模板、产品路线与当前短状态、当前产品规格、数据/API 规格摘要；
  - `knowledge/skills/`：按任务选择的操作手册（功能交付、后端、前端、数据库迁移、交易/SKU/库存、验证、本地运行、云端部署、文档同步）。
- **信息优先级**：用户最新明确要求 > 知识库 > `docs/` 历史文档 > 旧注释；代码/测试与文档不一致时以实际结果为准并回头修正。
- **维护约定**：运行时/产品决策变化时同步更新对应 rules/specs、`knowledge/README.md` 快照与 `sdd/product-and-roadmap.md`；纯知识库/文档改动无需部署云端。最新记录：用户明确继续使用 IP + HTTP，不做域名/HTTPS；当前无进行中需求。
- **验证**：26 个 Markdown 相对链接检查 0 缺失，`git diff --check` 通过。

## 2026-12-26：M18 优惠券适用范围、叠加规则与订单逐张展示

- **背景**：M14 优惠券为全场通用、一单仅一张，无法支持分类/商品/店铺定向营销，也不能同单叠加多张券；订单仅保存单个券名与总优惠。
- **方案选择（用户确认）**：
  - 使用场景选 **S1 单适用范围**（每张券一个 `scopeType` + 单 `scopeId` + 可选排除秒杀），不采用 S2 多目标范围表或 S3 规则引擎；
  - 叠加选 **A 可叠加开关 + 每单最多 3 张**，不支持自定义互斥矩阵或平台券/店铺券分层；可叠加券允许单独使用。
- **数据库（Flyway V14）**：
  - `coupons` 增加 `scope_type VARCHAR(20) NOT NULL DEFAULT 'ALL'`、`scope_id BIGINT NULL`、`stackable TINYINT(1) NOT NULL DEFAULT 0`、`exclude_seckill TINYINT(1) NOT NULL DEFAULT 0` 与 `(scope_type, scope_id)` 索引；既有券默认全场、不可叠加、不排除秒杀。
  - 新增 `order_coupons(id, order_id, user_coupon_id, coupon_id, coupon_name, discount_amount, created_at)`，唯一 `(order_id, user_coupon_id)`，外键订单/用户券/券模板；迁移时将历史单券订单回填为 `order_coupons` 行。
- **适用范围与叠加规则**：
  - `CouponScopeType`：`ALL`/`CATEGORY`/`PRODUCT`/`SHOP`；非全场券要求 `scopeId` 必填且目标存在（分类/商品/店铺），后台创建/编辑校验；公开与用户券视图返回 `scopeName`（如「分类：服饰鞋包」）。
  - 每张券独立计算适用商品金额 `eligibleAmount`（匹配范围行小计之和，秒杀单按秒杀价），再判断各自门槛；不扣其他券；`estimatedDiscount = min(discountAmount, eligibleAmount)`；多券按用户券 ID 升序依次用剩余商品金额封顶，总优惠 ≤ 订单商品金额，实付 ≥ 0。
  - 不可叠加券 (`stackable=false`) 一单单独占用，不能与其他券同用；可叠加券 (`stackable=true`) 之间最多同单 3 张，可单用；`excludeSeckill=true` 的券在秒杀订单不可用。
- **接口与交易**：
  - 新增 `POST /api/coupons/checkout/preview`：入参商品明细 + 可选 `seckillId`/`selectedUserCouponIds`，返回全部券的 `usable/unusableReason/scopeName/eligibleAmount/estimatedDiscount` 与 `appliedCoupons[]`、汇总金额、`maxStackable`；保留 `GET /api/coupons/checkout?amount=` 旧接口（仅全场券按总额估算）。
  - `CreateOrderRequest` 保留 `userCouponId` 并新增 `userCouponIds`（`@Size(max=3)`）；`OrderSubmissionService.resolveCouponIds` 合并去重，`CouponService.reserveForOrder` 统一校验范围/门槛/叠加/状态/有效期并锁定；`OrderCreateMessage` 携带 `OrderCreateCoupon[]` 列表并保留旧 `couponName/userCouponId` 汇总字段。
  - `OrderPersistenceService` 写入所有 `order_coupons` 快照，`orders.coupon_name` 存顿号拼接券名、`user_coupon_id` 存首张券 ID、`discount_amount` 存总优惠保持旧字段兼容；`OrderView` 新增 `coupons[]`（`userCouponId/couponId/couponName/discountAmount`）。
  - `PaymentService` 用 `markUsedByOrder(orderId, now)` 将订单下所有 `LOCKED` 券置 `USED`；`OrderCancellationService` 用 `releaseByOrderId` 释放所有锁定券；`OrderCreateConsumer` 失败补偿条件改为 `userCouponId != null || coupons` 非空并调用 `releaseByOrderNo`；`OrderSubmissionService` 异常路径同样释放全部锁定券。删除旧单券专用 `markUsed/releaseOnCancel`。
- **前端**：
  - `AdminCouponsView`：表单增加适用范围（全场/指定分类/指定商品/指定店铺 + 可筛选选择器，加载分类/商品/卖家店铺选项）、「可叠加使用」与「排除秒杀商品」复选框；列表展示范围、可叠加/不可叠加、排除秒杀标签；编辑回显并处理超出首 100 项的选项兜底。
  - `CheckoutView`：多选券 UI，按钮显示范围/可叠加标签/适用商品金额/不可用原因与预计抵扣；不可叠加券选中后替换其他券，可叠加券最多 3 张（超出 Warning 提示）；每次变更调用试算接口并同步逐张抵扣；摘要逐张列出券名与抵扣金额；提交传 `userCouponIds`；试算请求进行中禁用提交与券按钮。
  - `OrderDetailView` 显示「优惠券抵扣合计」与每张券名称/抵扣金额；`OrderListView` 订单卡片展示逐张券抵扣标签；`CampaignView`/`AccountCouponsView` 展示范围与叠加说明；`ProductDetailView` 活动券概要按当前商品分类/商品/店铺过滤适用的券。
- **验证与部署**：后端 `mvn -B -ntp test` 38 个测试通过（含 `CouponIntegrationTest` 4 个）；`pnpm build` 通过；本地 Flyway V14 成功，Edge CDP 端到端验证多券选择/替换/提交/订单详情逐张展示与后台配置回显，无控制台异常与 4xx/5xx 请求。2026-12-26 18:04 部署云端（旧 jar 备份 `flashmall-app.jar.bak-20261226180429`）：Flyway V14 执行成功、健康 `UP`、新入口 `index-CbAzT0VI.js`；云端冒烟确认 43 个商品、3 张旧活动券默认全场不可叠加、新试算接口与旧结算接口正常、历史带券订单回填后返回逐张 `coupons[]`、SPA 路由与静态资源 200（详见 [progress.md](progress.md)）。

## 2026-12-26：M18 优化（长券名字段加固、试算/下单校验统一、规则锁定、远程搜索与 E2E）

- **P0 `orders.coupon_name` 长度加固（Flyway V15）**：3 张最长 100 字的券名用顿号拼接可达 302 字，而原字段 `VARCHAR(100)` 在严格模式下会令异步落库失败；V15 扩为 `VARCHAR(320)`，保留旧字段兼容语义，逐张券名仍以 `order_coupons` 为准；新增 3 张 100 字券名叠加下单测试验证完整落库与返回。
- **P1 试算与下单共用校验**：新增 `CheckoutLineResolver`，统一校验商品存在/在售、SKU 归属与启用、不能购买自己店铺商品、秒杀活动状态/绑定规格/每人限购/用户剩余额度、SKU 当前库存与数量，并统一计算秒杀价与行小计；`CouponService.previewCheckout` 与 `OrderSubmissionService` 均改用它，`SeckillService` 新增只读 `assertUserQuota` 供试算与提交前置校验；`OrderSubmissionService` 仍保留 `StockService.reserve` 的结果兜底处理并发。试算不预占库存、秒杀名额或优惠券。
- **前端试算错误处理**：结算页拆出 `useCheckoutCoupons` 组合式函数与 `CheckoutCouponsPanel` 子组件；初始试算因商品/库存/秒杀校验失败时在优惠券区域展示具体原因并禁用提交按钮，避免“页面显示可选但提交才报错”。优惠券选择/取消/替换/3 张上限逻辑保持在组合式函数内。
- **P1 多券失败与超时补偿测试**：`CouponIntegrationTest` 新增 3 个用例（共 7 个）：3 张 100 字券名叠加下单后等待支付超时自动取消，确认全部券释放回 `UNUSED`；模拟订单落库异常（`@MockitoSpyBean OrderPersistenceService` 抛错），确认消费失败补偿释放全部券并恢复 SKU 库存、提交状态返回 409；已领取券修改范围/叠加/排除秒杀返回 400，仅改说明/数量仍可保存，未领取券仍可改规则。
- **P1/P2 后台远程搜索与规则锁定**：`AdminCouponsView` 的分类仍一次加载；商品与店铺选择器改为远程搜索（每次 50 条 + 关键字查询，保留已选编辑项兜底），不再受前 100 条限制；已被领取的券在编辑弹窗中锁定适用范围/叠加/秒杀控件并显示提示，后端 `CouponService.adminUpdate` 同步强制校验（`claimed_count > 0` 后修改规则字段返回 400「优惠券已被领取，适用范围、叠加与秒杀设置不可修改，请新建优惠券」）。
- **P2 Playwright 冒烟**：前端新增 `@playwright/test`（复用本机 Edge `channel: 'msedge'`，无需下载浏览器）、`playwright.config.ts` 与 `e2e/` 4 个用例：管理员 UI 登录并检查优惠券标签与已领取规则锁定、后台远程搜索商品创建指定商品券并设置可叠加/排除秒杀、买家结算页多券叠加/独占替换/提交订单/订单详情与列表逐张展示、试算接口返回校验错误时展示原因并禁用提交。测试通过 API 自建独立券与买家数据，前置条件为本地后端 18080 与 Vite 5173 运行中。
- **验证与部署**：后端全量 `mvn -B -ntp test` **41 个测试通过**；前端 `pnpm build` 通过；本地 `pnpm test:e2e` **4 个用例通过**；本地 Flyway V15 成功（`orders.coupon_name` 为 `varchar(320)`）。2026-12-26 18:39 部署云端（旧 jar 备份 `flashmall-app.jar.bak-20261226183855`）：Flyway V15 执行成功、健康 `UP`、新入口 `index-CeBOJuLG.js`；云端冒烟确认试算库存校验与已领取规则锁定文案生效、历史带券订单逐张券快照正常、静态资源与 SPA 路由 200（详见 [progress.md](progress.md)）。

## 2026-12-27：M18 继续优化（演示券、孤儿预留对账、CI、CouponService 拆分与后台筛选）

- **P1.1 云端演示券（用户明确允许新增）**：保留原有 3 张不可叠加全场券，新增 id=4「满100减10 全场可叠券」、id=5「满80减8 图书文创可叠券（不含秒杀）」（`CATEGORY scopeId=5`、`excludeSeckill=true`）、id=6「满120减20 咖啡文创馆可叠券」（`SHOP scopeId=5`），均为 `stackable=true`；云端活动券共 6 张，可在活动页/领券中心/后台直接体现适用范围、可叠加与排除秒杀能力。
- **P2.5 孤儿预留对账（选 A 轻量定时对账，不引入 Outbox）**：新增 `StaleReservationReconciler`、`ReconcileProperties` 与 `@EnableScheduling`；默认每 5 分钟扫描超过 30 分钟且无持久化订单的 `LOCKED` 用户券（`order_id IS NULL`、`locked_order_no` 查无订单）和 `RESERVED` 秒杀单（`order_id IS NULL`），分别调用现有 `CouponService.releaseByOrderNo` / `SeckillService.releaseByOrderNo` 释放；若 Redis 提交状态仍为 `QUEUED` 则标记失败「订单创建超时，请重新下单」；`CreateOrderState` 增加 `idempotencyKey/idempotencyToken` 并提前 `initSubmission`，以便对账释放幂等键。只处理孤儿不碰正常待支付订单；指标 `flashmall.reconcile.runs` / `released`。配置项 `RECONCILE_ENABLED / STALE_AFTER / BATCH_SIZE / FIXED_DELAY_MS / INITIAL_DELAY_MS`。
- **P2.6 CI**：新增 `.github/workflows/ci.yml`，push `main` / PR / 手动触发；`Backend tests` 用 Ubuntu + Temurin JDK 21 + Maven 缓存运行 `mvn -B -ntp test`，`Frontend build` 用 pnpm 10.3.0 + Node 22 运行冻结锁文件安装与 `pnpm build`。Playwright E2E 依赖本地后端与浏览器，暂不纳入 CI，保留本地 `pnpm test:e2e` 4 用例。
- **P2.7 结构与后台筛选**：`CouponService` 拆出 `CouponAdminService`（后台 CRUD/启停/已领取规则校验）与 `CouponScopeSupport`（范围解析/名称解析/请求与锁定校验），`AdminCouponController` 改注入 `CouponAdminService`；`GET /api/admin/coupons` 新增 `scopeType`、`stackable` 筛选并在 `AdminCouponsView` 增加“适用范围/叠加属性”下拉与重置，Playwright 断言筛选与重置；老账号绑定/换绑手机号、登录设备/会话管理属于新功能，本次明确不纳入。
- **验证与部署**：本地后端全量 `mvn -B -ntp test` **42 个测试通过**（`CouponIntegrationTest` 8 个，新增孤儿券/秒杀对账、幂等键释放、未过期不释放与后台筛选断言）；前端 `pnpm build` 通过；`pnpm test:e2e` 4 个用例通过。2026-12-27 17:23 部署云端（旧 jar 备份 `flashmall-app.jar.bak-20261227172254`）：无新迁移（Flyway v15），健康 `UP`，入口 `index-lOj9Pk7i.js`；冒烟确认 6 张活动券、后台筛选/非法范围 400、试算与库存校验、静态资源/SPA 200；启动约 60s 后 Prometheus 出现 `flashmall_reconcile_runs_total{result="success"} 1.0`（对账任务周期执行）。

## 2026-12-27：M19 积分系统一期（账户流水、购物返分、签到与幸运转盘）

- **需求与方案选择**：用户确认按 `A1 + B1 + C1 + D1 + E1` 实施一期；二期兑换方向选择**优惠券兑换 + 指定商品/实物奖励两者都做**，本期不实现兑换。明确「个人中心侧边栏不增加『我的积分』入口，只保留顶部头像菜单入口」。一期不做后台积分规则页/管理员调账/积分过期，规则用 `POINTS_*` 配置。
- **数据模型（Flyway V16）**：`points_accounts(user_id PK, balance, total_earned, total_spent, created_at, updated_at)`、`points_ledger(user_id, change_amount, balance_after, biz_type, biz_id, description, created_at, unique(user_id,biz_type,biz_id))`、`points_checkins(user_id, checkin_date, streak_days, points, created_at, unique(user_id,checkin_date))`，CHECK 约束保证余额/累计非负、流水变动非零、签到积分/连续天数正数；积分用整数。账户行 `INSERT ... ON DUPLICATE KEY UPDATE` + `SELECT ... FOR UPDATE` 避免首次并发创建账户时的 S→X 锁升级死锁。
- **赚取规则**：`awardOrderPaid` 在 `PaymentService` 支付事务内执行，按订单实付 `totalAmount × POINTS_PER_YUAN` 向下取整（默认 1 元=1 分，秒杀单按实付计），`biz_id=orderId` 保证重复支付/回调幂等；0 元实付不发分。签到按 `Asia/Shanghai` 自然日，默认奖励 `[5,5,5,5,5,5,20]` 循环，断签/漏签重置为第 1 天；转盘默认奖池 `[1,2,3,4,5,6,8,10]`、每日 1 次，服务端 `ThreadLocalRandom` 抽取并返回 `rewardIndex` 供前端轮盘对齐。
- **接口与权限**：`PointsController` 提供 `GET /api/points/overview`、`GET /api/points/ledger`、`POST /api/points/checkin`、`POST /api/points/game/spin`；`SecurityConfig` 仅允许 `USER/SELLER` 访问 `/api/points/**`（管理员 403）。重复签到/抽奖次数用完返回 409 自然中文提示。
- **前端**：新增 `src/api/points.ts`、`types` 积分类型、`PointsView.vue`；路由 `/account/points`（`requiresBuyer`）；仅 `StoreLayout` 头像菜单添加「我的积分」，`AccountView` 侧边栏不添加；签到/抽奖操作原地更新，流水静默刷新，避免闪屏；`CheckoutView` 调用 overview 取 `orderPointsPerYuan` 展示「预计获得积分」（基于实付 `payableAmount` 实时计算）。
- **验证与部署**：后端全量 `mvn -B -ntp test` **45 个测试通过**（新增 `PointsIntegrationTest` 3 用例：返分/幂等/403、签到周期与重复、转盘限次与并发）；`pnpm build` 通过；`pnpm test:e2e` **6 个用例通过**（新增积分页端到端流程）。2026-12-27 18:07 部署云端（旧 jar 备份 `flashmall-app.jar.bak-20261227180741`）：Flyway V16 执行成功（当前 v16），健康 `UP`，入口 `index-zEwq0gFI.js`；云端冒烟确认管理员 403、`buyer_demo` 签到 +5、转盘 +5、余额/累计/流水一致，静态资源与 `/account/points` 路由 200，43 商品与 6 活动券不变（详见 [progress.md](progress.md)）。

## 2026-12-27：M20 积分系统二期（兑换奖励、后台积分管理与侧边栏入口反转）

- **需求与范围**：实现一期确认的剩余能力——积分兑换优惠券 + 指定商品/实物奖励两者都做；新增平台后台积分管理（兑换奖励 CRUD/启停、兑换记录发货、规则编辑、手动调账）；按用户最新要求把「我的积分」入口加回个人中心侧边栏（反转 M19 的“不增加入口”，同时保留顶部头像菜单入口）。明确不做积分过期、现金结算、物流单号跟踪与微服务拆分，继续模块化单体。
- **数据模型（Flyway V17）**：`points_rewards`（`name`、`reward_type` `COUPON`/`PRODUCT`、`coupon_id`/`product_id` 可空外键、`description`、`image_url`、`points_cost`、`stock`、`exchanged_count`、`per_user_limit`、`sort_order`、`status`，CHECK 成本>0/库存与已兑≥0/限兑≥1）；`points_redemptions`（用户、奖励快照 `reward_name/reward_type/points_cost`、状态 `COMPLETED`/`PENDING_SHIPMENT`/`SHIPPED`、券/用户券/商品引用、收货信息快照、`shipped_at`）；`points_rules` 单行 `id=1`（`order_points_per_yuan`、CSV `checkin_rewards`/`game_rewards`、`game_daily_limit`、`updated_by` 外键、`updated_at`，CHECK 单行与数值合法）。
- **规则动态化**：`PointsRuleService` 读取 `points_rules(id=1)`，有效时覆盖 `PointsProperties`（`POINTS_*` 环境默认值），否则回退默认值；`PointsService` 购物返分、签到、转盘与 `overview` 全部改为读取动态规则；后台保存后立即生效、无需重启。
- **兑换链路**：`PointsMallService.redeem` 同一事务内锁积分账户（沿用 `INSERT ... ON DUPLICATE KEY UPDATE` + `SELECT ... FOR UPDATE`）→ 校验奖励启用/每人限兑/余额 → 券奖励校验券启用未过期且用户未拥有；实物奖励校验 `addressId` 属于本人或完整收货人/电话（6–20 位数字 `+ - 空格`）/地址 → `PointsRewardMapper.consumeStock` 条件原子扣减库存与已兑数（`status='ENABLED' AND stock >= 1`）→ 写兑换记录 → 券奖励 `incrementClaimed` 并创建 `UNUSED` 用户券（事务提交后删除 `flashmall:coupon:stock:{couponId}` 缓存）；实物默认 `PENDING_SHIPMENT` → 扣减积分并写 `POINTS_EXCHANGE` 流水（`biz_id=redemptionId`）。`Points` 接口仍仅 `USER/SELLER`（管理员 403）。
- **后台管理**：`PointsAdminService` 提供奖励分页/新建/编辑（已有兑换记录时锁定奖励类型与兑换目标）/启停、兑换记录分页/发货（`PENDING_SHIPMENT → SHIPPED` 条件更新防重复）、按账号手动调账（`PointsService.adjustByAdmin` 写 `ADMIN_ADJUST` 流水，`points` 不可为 0、原因必填、扣减不可超过余额）；`AdminPointsController` 挂 `/api/admin/points/**`（仅 ADMIN）：规则 GET/PUT、奖励分页/新建/编辑/启停、兑换记录分页/发货、手动调账。
- **前端**：`AccountView` 侧边栏加入「我的积分」（`buyerOnly`）；`PointsView` 新增「赚积分 / 积分兑换」标签与奖励卡片（无库存数字，仅可用/限兑状态）、兑换弹窗（实物优先默认地址、可切换地址簿或填写新收货信息、电话/地址校验）、我的兑换分页（状态标签、收货信息与发货时间）；新增 `AdminPointsView`（`/admin/points`，菜单「积分管理」）四标签：兑换奖励（筛选/新建/编辑弹窗远程搜索优惠券或商品、停用/启用确认）、兑换记录（筛选/搜索/确认发货）、积分规则（读取/保存并回填）、积分调整（账号/积分/原因与结果提示）；扩展 `src/api/points.ts` 与类型。
- **验证（本地）**：`PointsIntegrationTest` 增至 6 个用例，新增：优惠券兑换扣分发券/限兑/重复拥有/余额不足/停用/非法奖励校验及流水；实物奖励地址簿与手填收货信息/库存清零/后台筛选与发货/重复发货 409；后台规则保存覆盖签到/转盘/返分并在恢复后回退、非法奖励校验、手动调账正负/0/扣减超额/用户不存在与流水。后端全量 `mvn -B -ntp test` **48 个测试通过**；前端 `pnpm build` 通过（入口 `index-D42YZs2q.js`，`PointsView-rhcOsd7C.js`、`AdminPointsView-C24NV96a.js`）；`pnpm test:e2e` **7 个用例通过**（积分页新增兑换优惠券与记录断言、个人中心侧边栏含「我的积分」；新增后台积分管理用例覆盖新建奖励/停用/保存规则/调账/发货）。
- **云端部署与冒烟**：2026-12-27 18:33:00 部署云端（旧 jar 备份 `flashmall-app.jar.bak-20261227183300`），Flyway V17 于 18:33:05–06 执行成功（`17 - create points mall and rules`，当前 v17），systemd `active`、健康 `UP`，入口 `index-D42YZs2q.js`（`PointsView-rhcOsd7C.js`、`AdminPointsView-C24NV96a.js`）。云端冒烟通过：43 商品/6 活动券不变；创建演示奖励 id=1（优惠券，60 积分/库存 20）与 id=2（实物便签盒，120 积分/库存 5）；新买家 `m20_smoke_76238240` 调账 +200 后兑换优惠券（发券 `UNUSED`、余额 140）与实物（待发货、余额 20），重复兑换 409；后台发货 id=2 → `SHIPPED`、重复发货 409；库存/已兑 19/1 与 4/1；流水 3 条后调账 -5 余额 15；规则临时改每日 2 次并恢复 1 次生效；管理员访问用户积分接口 403、买家访问后台积分接口 403；静态资源与 SPA 路由 200；约 60s 后对账指标 `flashmall_reconcile_runs_total{result="success"} 1.0`（详见 [progress.md](progress.md)）。

## 2026-12-28：四项体验与权限优化（同款券状态、确认收货、店铺列表、卖家订单面板）

- **领券中心状态修复**：V18 的唯一键 `(user_id, coupon_id, claim_token)` 已允许积分兑换与领券中心各自存券，但 `CouponService` 仍按全部 `user_coupons` 判断已领取；本次在 `listCampaign`/`claim` 过滤 `claim_token='CLAIM'`，积分兑换同款券不再影响活动券的「未领取/可领取」状态，领券仍限每人每券 1 张。
- **积分实物确认收货**：不新增迁移，状态机扩展 `PENDING_SHIPMENT → SHIPPED → RECEIVED`（优惠券仍为 `COMPLETED`）；`POST /api/points/redemptions/{id}/confirm` 仅本人且 `SHIPPED` 时条件更新为 `RECEIVED`，重复/非法状态 409、非本人 404；管理端筛选、买家积分页与订单页的兑换分区同步展示「已完成」与确认按钮；继续保持兑换记录不生成商城订单、不影响销售统计。
- **店铺列表与店内筛选**：`ShopPublicView` 增加 `productCount` 并在 `GET /api/shops` 返回启用店铺列表（可在售商品数排序、关键词搜索名称/简介）；新增顶部导航「店铺」与 `/shops` 列表页；`ShopHomeView` 增加分类筛选/店内关键词搜索/重置；销量榜店铺名链接到店铺主页。继续不暴露卖家内部账号/店铺状态/精确库存，列表页仅展示店铺公开信息。
- **卖家订单只读面板**：新增 `/api/seller/orders` 与 `/api/seller/orders/stats`（仅 `SELLER`，按当前卖家店铺隔离）：订单按“包含本店商品”筛选，只返回本店商品项、本店金额/数量与订单节点时间，不返回买家收货人/电话/地址（隐私隔离，发货仍由平台管理员操作）；统计返回各状态订单数、累计销售额（已支付/已发货/已完成本店商品金额）与今日销售额（`Asia/Shanghai` 支付日期）。前端新增 `/seller/orders` 与菜单「店铺订单」。
- **验证与部署**：定向测试 `PointsIntegrationTest` 7、`SellerApplicationIntegrationTest` 3、`CouponIntegrationTest` 8、`TradeApiIntegrationTest` 6 通过；后端全量 **51 个测试通过**；`pnpm build` 通过（入口 `index-HLcCl6JL.js`）；`pnpm test:e2e` **10 个用例通过**（新增积分确认收货、卖家订单面板 E2E）。2026-12-28 21:04 部署云端（旧 jar 备份 `flashmall-app.jar.bak-20261228210355`），无新迁移（Flyway v18）、健康 `UP`、入口 `index-HLcCl6JL.js`；云端冒烟：先积分兑换券后领券中心仍可领取并持有 2 张同款券；实物兑换发货后买家确认收货 `RECEIVED`、重复 409、后台筛选命中；店铺列表 8 个按在售数倒序、关键词搜索与店内筛选/计数一致；卖家订单面板按店铺隔离且无买家隐私字段、买家/管理员 403；53 商品/6 活动券不变，静态资源与 SPA 路由 200（详见 `docs/progress.md`）。

## 2026-12-29：基础能力补齐方案 A（V23：正向物流、自动确认收货、找回密码）

- **背景**：用户询问基础电商模块还有哪些缺口后选择方案 A：补齐交易履约与账号基础闭环。决定 ① 卖家发货填写物流信息并在买家/卖家/管理员订单展示；② 发货后超时自动确认收货；③ 手机号验证码找回密码。
- **正向物流**：Flyway V23 为 `order_sub_orders` 增加 `logistics_company/logistics_no` 默认空字符串（兼容历史订单）。`POST /api/seller/orders/{id}/ship` 支持 `{ logisticsCompany, logisticsNo }`：**请求体保持可选**，提供时通过 `@Valid` 要求两项必填 ≤100 字并 trim 保存，省略时维持旧调用兼容（物流为空），前端发货弹窗始终要求填写；发货通知带物流信息；买家订单列表/详情、卖家订单列表、管理员订单详情均返回/展示物流字段。
- **自动确认收货**：新增 `OrderAutoConfirmProperties` + `OrderAutoConfirmScheduler` + `OrderAutoConfirmService`，默认启动 60 秒后每 10 分钟扫描 `SHIPPED` 且 `shipped_at <= now - 7d` 的子单，每批 100 条逐单调用 `OrderService.autoConfirmSubOrder` 事务（条件更新 `SHIPPED → COMPLETED`、写 `receivedAt/completedAt`、同步父订单并在全部完成后通知 `ORDER_COMPLETED`），避免单笔失败拖累整批；`ORDER_AUTO_CONFIRM_*` 可配置/关闭，E2E Profile 关闭以免干扰测试；历史订单超过 7 天未确认也会在首轮任务处理（云端冒烟已验证）。
- **找回密码**：登录页新增「忘记密码？」→ `/forgot-password`；后端新增 `POST /api/auth/password-reset/sms-code` 与 `POST /api/auth/password-reset`，采用独立 Redis 验证码/冷却键避免与注册验证码串用，未注册手机号取码返回 404；重置时校验新密码 6–64 位且不能与原密码相同，验证码一次性消耗；两个接口与登录/注册共用按 IP 认证限流桶；不新增数据库表，沿用演示固定验证码 `111111`。
- **验证与部署**：后端全量 60 个测试通过（4:47；首次因 Docker Desktop 瞬时不可达失败后重跑全部通过）；`pnpm build` 通过（入口 `index-fgAig6vK.js`）；Playwright 15 个用例通过（1.0m，含新找回密码与 390px 检查）；2026-12-29 13:03:10 部署云端（旧 jar 备份 `flashmall-app.jar.bak-20261229130310`），Flyway V23 于 13:03:16 成功应用（v23），健康 `UP`，前端入口 `index-fgAig6vK.js`；云端冒烟通过找回密码全流程与物流展示，并将冒烟订单子单发货时间调至 8 天前后首轮定时任务于 13:04:20 自动确认订单 17 完成（日志 `Auto confirmed 1 overdue shipped sub-order(s)`、通知 `ORDER_COMPLETED`、物流保留），目录 53 商品/6 活动券/8 店铺与关键路由 200 不变。

## 2026-12-29：售后与工程优化包（V21–V22）

- **背景**：用户要求按顺序执行四类优化：① 退货模块补齐（未发货仅退款、卖家/管理员订单退款展示与净销售统计、退货地址与原因配置、管理员店铺筛选）；② 售后体验（超时自动关闭/自动确认、详情时间线、凭证图片上传、390px 窄屏检查）；③ 工程质量（后端测试提速、E2E 限流解耦、退货业务指标与看板、下单 MQ Outbox）；④ 权限边界（买家售后/上传接口仅 `USER/SELLER`、买家售后通知跳转退货记录）。
- **数据库（V21 售后增强）**：`shops.return_address`；`order_returns` 新增 `return_type`（默认 `RETURN_REFUND`）、`return_address`、`auto_closed`、`evidence_images`（TEXT，换行分隔凭证 URL）；新增 `return_reasons` 并初始化 6 个默认原因（商品质量问题/商品与描述不符/收到商品损坏/拍错多拍不想要/尺寸规格不合适/其他原因）。
- **仅退款与退货地址/原因**：`ApplyReturnRequest` 支持 `returnType`（缺省 `RETURN_REFUND`）与最多 3 张 `evidenceImages`；`REFUND_ONLY` 仅子单 `PAID` 可申请，卖家同意后在同一事务内直接执行退款联动并置 `COMPLETED`（无需退货物流），若已发货返回 409；若该发货单所有商品数量已退完，子单置 `CANCELLED` 并在全部子单取消时父订单自动 `CANCELLED`（`cancelReason=订单商品已全部退款`），部分仅退款后发货单仍可发剩余数量（`SellerOrderService.ship` 拒绝已全额退款发货单）；`RETURN_REFUND` 保持审核→寄回→确认收货流程并快照店铺退货地址。原因由后台 `/api/admin/return-reasons` 增改/启停，`GET /api/returns/reasons` 仅返回启用原因，申请时校验启用原因并保存文字快照。
- **凭证上传**：新增 `POST /api/uploads/returns`（`USER`/`SELLER`，multipart `file`，JPG/PNG/WEBP/GIF、≤5MB）与本地磁盘存储 `UploadProperties(flashmall.upload.dir, maxSizeBytes)`，随机文件名写入 `${dir}/evidence/`；`WebMvcConfig` 将 `/api/uploads/evidence/**` 映射到该目录且 GET 公开；申请时只接受 `/api/uploads/evidence/{uuid}.{ext}` 形式 URL（最多 3 张）。不接 OSS（未提供凭据），本地目录可通过 `UPLOAD_DIR` 配置，云端使用 `/opt/flashmall/uploads`。
- **售后超时任务**：`ReturnProperties(flashmall.returns.*)` + `ReturnTimeoutScheduler` 按 `fixedDelayMs` 扫描：`PENDING_REVIEW` 超过 `reviewTimeout` 自动 `CANCELLED`（`autoClosed=true`，通知 `RETURN_AUTO_CLOSED`）；`RETURNING` 超过 `receiveTimeout` 自动确认收货并完成模拟退款；默认 7 天/10 分钟扫描，测试与本地 E2E 可关闭或直接调用服务方法验证。
- **订单/统计/看板**：`SellerOrderView` 增加 `refundedAmount/netAmount`、商品项 `refundedQuantity/shippableQuantity`；`SellerOrderStatsView` 的 `totalSalesAmount/todaySalesAmount` 改为扣除退款后的净销售额并新增 `refundAmount`、`refundRate`；管理员订单页展示订单/子单/商品已退款信息；`AdminDashboard` 新增退货申请数、待审核、完成退款数、累计/今日退款金额、退货率（有已完成退款订单数/已支付订单数）与近 7 日退款趋势。
- **工程优化**：① Maven Surefire 设置 `forkCount=4`（父 POM `test.forkCount` 可覆盖，`-Dtest.forkCount=1` 可单进程调试），多个测试类并行启动各自 Testcontainers，显著缩短全量耗时；② 新增 Spring Profile `e2e`（`application-e2e.yml`）将认证/下单限流提升到 1000 次/分钟并关闭售后超时与孤儿对账，本地 Playwright 统一用 `--spring.profiles.active=e2e` 解耦 60 次/分钟限流（仍保留管理员会话缓存）；③ 新增 `order_outbox`（V22）与 `OrderOutboxService`/`OrderOutboxDispatcher`：下单先写 outbox 再投递，失败按指数退避重试（可配置最大次数/退避/超时恢复），达到上限置 `DEAD` 并补偿 Redis 库存、释放券/秒杀名额、标记受理失败与释放幂等键；`StaleReservationReconciler` 跳过仍 `PENDING/SENDING` 的 outbox 订单号；指标 `flashmall.order.outbox{result}`、`flashmall.returns.events/refunded_amount`。
- **权限与通知**：安全配置将 `/api/returns/**`、`/api/uploads/**` 与 `POST /api/orders/*/items/*/returns` 收紧为 `USER/SELLER`（管理员访问买家售后 403），`GET /api/returns/reasons` 与凭证静态文件公开；买家售后通知（通过/拒绝/完成/自动关闭）链接改为 `/orders?section=returns`，通知中心新增 `RETURN_AUTO_CLOSED` 类型。
- **验证与部署**：后端全量 `mvn -B -ntp test` 58 个测试通过（Surefire 4 fork 并行 3:59）；`pnpm build` 通过（入口 `index-408N593r.js`）；本地 `e2e` Profile 下 Playwright 14 个用例通过（47.3s，含仅退款/凭证/退货地址/时间线/原因配置与 390px 窄屏检查）；2026-12-29 11:42:18 部署云端（旧 jar 备份 `flashmall-app.jar.bak-20261229114218`），Flyway V21/V22 于 11:42:24–25 成功应用（v22），健康 `UP`，云端冒烟通过（仅退款全链路与资源复原、退货地址快照/拒绝、原因启停、凭证上传读取、卖家净销售统计、管理员店铺筛选与只读 403/404、看板退款指标、通知链接、Outbox/退货指标、53 商品/6 活动券/8 店铺及关键静态路由 200）。

## 2026-12-28：退货退款模块（V20）

- **需求与方案选择**：用户提出“开发退货模块吧，每个商家后台管理退货处理”。经确认采用**标准退货退款流程**：买家对已发货/已完成商品按订单项+数量申请退货 → 卖家审核同意或拒绝 → 买家填写退货物流 → 卖家确认收货并完成模拟退款；退款按**商品实付**（扣除店铺优惠分摊）计算，并在完成退款时联动回补库存、回退销量、扣回购物积分；管理员后台只读查看全部退货，不参与处理。不接真实支付/退款网关、不做图片上传，原因采用预设原因+文字说明。
- **模块与状态机**：后端新增 `com.flashmall.aftersale` 模块（Java 保留字 `return` 不能作包名），状态 `PENDING_REVIEW`（待审核）→ `APPROVED`（待买家退货）→ `RETURNING`（待商家收货）→ `COMPLETED`（已完成），分支 `REJECTED`（已拒绝）与 `CANCELLED`（已取消）；买家可在 `PENDING_REVIEW`/`APPROVED` 撤销，已寄回/完成/拒绝不可撤销。同意/拒绝/确认收货/撤销在已达目标状态时幂等，非法迁移 409。
- **数据库（Flyway V20）**：`orders`/`order_sub_orders` 新增 `refunded_amount DECIMAL(12,2) DEFAULT 0`，`order_items` 新增 `refunded_quantity INT DEFAULT 0`；新增 `order_returns`（`return_no` 唯一、订单/子单/店铺/买家/订单项/商品快照、`quantity/refund_amount`、状态、`reason/description/reject_reason`、退货物流公司/单号、`points_deducted`、审核/拒绝/寄回/完成/取消时间，索引 `(user_id,created_at)`/`(shop_id,status,created_at)`/`(order_id)`/`(order_item_id)`，CHECK 数量>0、退款/积分为非负）。
- **数量与并发**：同一订单项可多次部分数量申请；`PENDING_REVIEW/APPROVED/RETURNING/COMPLETED` 占用可退数量，`REJECTED/CANCELLED` 释放，申请与完成时重新校验可退数量。申请/确认收货按 `orders → order_items → order_returns` 顺序加行锁，并对该订单项/订单已完成退货使用当前读（`FOR UPDATE`），避免 MySQL REPEATABLE READ 快照下并发超退、同一订单跨商品并发确认时尾差/积分重复计算；并发回归用真实多线程覆盖。
- **退款金额**：商品实付 = 订单项小计 − 子单优惠按子单内商品原价比例分摊（分到分、最大余数法，确保子单优惠分摊合计=子单优惠）；部分数量退款 = 实付 × 退货数量 / 购买数量（HALF_UP 到分），某商品退完全部购买数量时最后一次取剩余未退实付校准尾差，保证全部退完累计退款=商品实付、同一子单全部退完累计=子单实收；`apply` 预估展示，`receive` 最终重算落库。优惠券不返还。
- **完成退款联动**：`orders/order_sub_orders.refunded_amount` 累加、`order_items.refunded_quantity` 累加；对应 SKU `stock` 回补并同步 `inventory` 汇总与提交后 Redis 库存；商品 `sales_count` 回退（`GREATEST(...,0)`）并刷新商品缓存版本；按订单原 `ORDER_REWARD` 返分 × 累计退款金额 / 订单实付向下取整计算累计应扣积分（不超过已返积分），扣除该订单已完成退货已记录的 `points_deducted`，以用户当前积分余额封顶（不足扣至 0），写 `ORDER_REFUND` 流水（`biz_id=退货单 ID`，每张最多一条）；订单/子单主状态不变。已完成退货/申请中数量通过订单视图 `refundedAmount/refundedQuantity/returnableQuantity` 展示。
- **接口与权限**：买家 `POST /api/orders/{orderId}/items/{itemId}/returns`、`GET /api/returns`、`GET /api/returns/{id}`、`POST /api/returns/{id}/cancel|ship`（仅本人，跨买家/不存在 404）；卖家 `GET /api/seller/returns`、`GET /api/seller/returns/{id}`、`POST /api/seller/returns/{id}/approve|reject|receive`（仅本店铺，跨店铺 404，状态/关键字筛选；返回买家账号与收货信息）；管理员 `GET /api/admin/returns`、`GET /api/admin/returns/{id}` 只读（状态/店铺/关键字筛选），不提供退货处理接口。角色越权按 `/api/seller/**`、`/api/admin/**` 返回 403/404。
- **前端**：订单详情 `OrderDetailView` 展示已退款金额/子单已退金额/商品已退件数或「退货处理中」，对 `SHIPPED/COMPLETED` 子单商品提供「申请退货」弹窗（可退数量、预设原因、补充说明）；我的订单 `OrderListView` 新增「退货记录」分区（状态筛选、分页、撤销申请、填写退货物流弹窗、拒绝原因与退货物流展示、已完成「已原路退回（模拟退款）」）、通过 `?section=returns` 可直达并修复首次进入未触发加载的问题；卖家后台新增 `/seller/returns`（退货管理，本店退货状态/关键字筛选、同意/拒绝弹窗/确认收货退款、详情抽屉）；管理员后台新增 `/admin/returns`（只读列表与详情、只读提示、无处理按钮）；通知中心新增退货申请/通过/拒绝/寄回/退款完成类型与跳转。
- **验证与部署**：`OrderReturnIntegrationTest` 3 个用例通过（完整生命周期/筛选/权限/通知、并发申请不超退、跨商品并发确认退款分摊与积分扣回一致）；后端全量 **55 个测试通过**；`pnpm build` 通过（入口 `index-BEd7SnpK.js`）；Playwright **13 个用例通过**（新增 `e2e/returns.spec.ts` 全流程与管理员只读；`e2e/support.ts` 增加跨进程临时文件缓存管理员会话避免 13 用例触发 60 次/分钟认证限流）。2026-12-28 23:57:05 部署云端（旧 jar 备份 `flashmall-app.jar.bak-20261228235705`），Flyway V20 于 23:57:12 执行成功（`20 - create order returns`，当前 v20），systemd `active`、健康 `UP`、入口 `index-BEd7SnpK.js`；云端冒烟新买家 `v20_smoke_my7gni4b` 用券 id=4 购商品 45 ×2（原价 258/优惠 10/实付 248），完成未发货 409、超数量 409、待审核撤销、卖家拒绝、两次部分数量退款（各 ¥124/扣 124 积分，返分 248 全扣回、库存 88→86→88、销量 2→4→2、优惠券不返还），卖家/管理员筛选/详情/只读与跨店/越权 403/404、通知、53 商品/6 活动券/8 店铺及关键路由/分包 200 全部通过（详见 `docs/progress.md`）。

## 2026-12-28：卖家负责商城订单发货与淘式父子订单（V19）

- **需求与方案选择**：用户指出商城订单发货应由卖家负责，管理员只管理积分兑换奖品的发货，并要求顶部导航去掉「店铺」入口。多店铺订单经两轮确认选择**完整淘式父订单 + 独立子订单**：一次结算/合并支付保持现有体验；按店铺拆出独立发货单（`order_sub_orders`），各店铺独立发货、买家按店铺确认收货与评价，全部子单完成后父订单完成。保留 `/shops` 列表页，仅从顶部导航移除「店铺」链接。
- **数据库（Flyway V19）**：`order_sub_orders`（`order_id`、`sub_order_no VARCHAR(64)`、`shop_id/shop_name` 快照、`status`、`original_amount/discount_amount/total_amount`、`paid_at/shipped_at/received_at/completed_at/cancelled_at`，唯一 `(order_id, shop_id)` 与 `sub_order_no`，索引 `(shop_id, status)`）；`order_items.sub_order_id` 可空外键与索引。历史订单按商品当前所属店铺回填子单（父状态映射：`PENDING_PAYMENT/PAID/SHIPPED/COMPLETED/CANCELLED`，优惠按店铺金额比例回填，已支付/已发货/已完成状态回填 `paid_at/shipped_at/received_at/completed_at`）并回填 `order_items.sub_order_id`。
- **下单与优惠分摊**：`OrderCreateItem` MQ 消息新增 `shopId/shopName`；`OrderPersistenceService` 按店铺建子单，订单级优惠按各店铺原价占比分摊到分（最大余数法，子单优惠合计=父订单优惠、子单实收合计=父订单实付），订单项写入 `sub_order_id`；旧消息缺店铺字段时回查商品/店铺兜底。
- **履约状态机**：支付成功父订单与全部子单 `PENDING_PAYMENT → PAID`（记录 `paid_at`）并通知各店铺卖家 `SELLER_ORDER_PAID`；卖家仅可对当前店铺 `PAID` 子单发货（`POST /api/seller/orders/{id}/ship`，跨店/不存在 404「发货单不存在」，重复发货幂等），全部子单 `SHIPPED/COMPLETED` 时父订单变 `SHIPPED`（部分发货保持 `PAID`，前端展示「部分发货」）；买家按子单确认收货（`POST /api/orders/{orderId}/sub-orders/{subOrderId}/confirm`，`SHIPPED → COMPLETED`），全部子单完成后父订单 `COMPLETED`；取消/超时仅限父订单待支付，父订单与全部子单同步 `CANCELLED`。`OrderService.syncParentStatus` 统一同步父订单状态。
- **评价与通知**：`ReviewService` 允许商品所属子单 `COMPLETED`（或父订单 `COMPLETED`）时评价；`NotificationService` 新增 `SELLER_ORDER_PAID` 与按子单发货通知（`ORDER_SHIPPED` 包裹文案），卖家通知中心补充「新订单」类型。
- **权限边界**：`AdminOrderController.ship` 固定返回 403「商城订单由卖家负责发货，管理员仅管理积分兑换奖品发货」；管理员订单页改为只读并展示各店铺发货单与进度；管理员看板取消「去发货」按钮，仅提示待卖家发货并可查看订单；管理员仅保留 `POST /api/admin/points/redemptions/{id}/ship` 处理积分兑换奖品发货。管理员后台新建商品改归入平台默认卖家店铺（`ShopService.requireDefaultSellerShop()`，取 `flashmall.seller.username` 对应店铺），避免产生无卖家可履约的订单。
- **前端**：`OrderListView`/`OrderDetailView` 按店铺展示发包、子单状态/金额/节点时间与逐店铺「确认收货」按钮（商品按子单完成态显示评价按钮）；`SellerOrdersView` 改为本店发货工作台（统计口径改为发货单/实收，展示买家收货信息、状态与关键字筛选、已支付子单「发货」按钮与确认弹窗）；`AdminOrdersView` 移除发货操作、增加店铺发货进度列与发货单详情；`NotificationsView` 增加卖家新订单类型；顶部导航移除「店铺」入口。
- **按店铺选券（用户确认方案 1）**：用户反馈同一订单多商品时无法为单个商品选券，确认淘宝也是按店铺订单选券而非逐商品选券，并选择「按店铺分组选券」。后端 `CheckoutCouponPreviewRequest`/`CreateOrderRequest` 新增 `shopCoupons[{shopId, userCouponIds[]}]`（旧 `selectedUserCouponIds`/`userCouponId(s)` 仅兼容单店铺订单）；`CouponService` 按商品所属店铺分组，在每店商品范围内独立评估适用范围/门槛/叠加（每店最多 3 张可叠加券、独占券本店独占）、计算封顶与抵扣，拒绝同券跨店与多店使用旧整单参数；`CheckoutCouponPreviewView` 新增 `shopGroups[]`（每店 `shopId/shopName/originalAmount/discountAmount/payableAmount/coupons[]/appliedCoupons[]/selectedUserCouponIds`，`SHOP` 券仅展示到所属店铺），`CheckoutCouponApplyView` 增加 `shopId/shopName`；`OrderCreateMessage` 新增 `shopDiscounts[{shopId, discountAmount}]`，`OrderPersistenceService` 直接按店铺写入子单优惠（旧消息回退按原价比例最大余数分摊），保证子单优惠之和等于订单总优惠。`CartItemView` 增加 `shopId/shopName` 供购物车结算分组。前端 `CheckoutView` 商品清单按店铺分组、每个店铺渲染独立 `CheckoutCouponsPanel`（本店小计/已优惠/不使用本店券），`useCheckoutCoupons` 改为按店铺选择映射、自动每店选最优券且跨店去重、阻止同券跨店选择；摘要 `appliedCoupons` 行展示店铺前缀并汇总；提交携带 `shopCoupons`。
- **验证与部署**：`CouponIntegrationTest` 8、`TradeApiIntegrationTest` 7 定向通过；后端全量 **52 个测试通过**；`pnpm build` 通过（入口 `index-CRup7Zju.js`）；Playwright **12 个用例通过**（新增多店铺按店选券、管理员订单只读用例；E2E 冒烟共享管理员登录会话避免认证限流）。2026-12-28 23:27:18 部署云端（旧 jar 备份 `flashmall-app.jar.bak-20261228232718`），Flyway V19 于 23:27:25–26 执行成功（当前 v19）、健康 `UP`、入口 `index-CRup7Zju.js`；云端冒烟：新买家 `v19_smoke_my7fllgm` 的跨店订单（音箱 129 + 四件套 299）使用满100减10券仅作用于数码二店，父订单优惠 10/实付 418、子单实收 119/299；同券跨店 400；跨店发货 404、管理员发货 403、部分发货/按店确认/父订单 `SHIPPED`/`COMPLETED` 状态流转正确；管理员积分兑换奖品发货 `SHIPPED → 买家确认 RECEIVED`（重复 409）保持可用；历史订单回填 `missingSubOrders=0`；53 商品/6 活动券/8 店铺不变，关键分包与 SPA 路由 200（详见 `docs/progress.md`）。

## 2026-12-27：积分兑换列表将已达上限奖励排到最后

- **需求**：当前周期已达到兑换上限（`limitReached=true`）的积分兑换奖励排在列表最后。
- **实现**：`PointsMallService.rewards` 在内存中对奖励视图按 `limitReached` 做稳定排序（`false` 在前、`true` 在后；同组保持数据库 `sort_order`/`id` 顺序），无需修改接口响应结构、数据库或前端组件；兑换/重载后已达上限的奖励自动移到末尾，周期重置后恢复原位。
- **验证与部署**：`PointsIntegrationTest` 新增排序断言（7 个用例通过），此前全量 50 测试通过；2026-12-27 22:43 仅更新后端 jar 部署云端（旧 jar 备份 `flashmall-app.jar.bak-20261227224317`），无新迁移（Flyway v18）、健康 `UP`、入口保持 `index-BCcUvpiH.js`；云端冒烟：已兑奖励 id=1 的买家 `m20_fix_20264146` 的奖励列表共 10 个，其余 9 个未达上限奖励在前，`limitReached=true` 的 id=1 自动排在最后（详见 `docs/progress.md`）。

## 2026-12-27：积分兑换同款优惠券支持多张与每日/每周限次（缺陷修复）

- **问题根因**：① `user_coupons` 旧唯一索引 `(user_id, coupon_id)` + `PointsMallService` 的「已拥有」预检与 `DuplicateKeyException` 映射，导致用户已有同款券（无论未使用或已使用）都无法积分兑换；② `points_rewards.per_user_limit` 此前按历史累计兑换次数校验，等价于终身每人限兑一次。
- **数据库（Flyway V18）**：不直接丢弃领券限量保护，而是把 `user_coupons` 唯一索引调整为 `(user_id, coupon_id, claim_token)`：新增 `claim_token`，历史行回填 `'CLAIM'`；领券中心固定写入 `'CLAIM'` 保持每人每券限领 1 张且数据库层面仍防并发重复领取；积分兑换不写 `claim_token`（NULL，MySQL 唯一索引允许多个 NULL），因此可生成多张独立用户券并被结算按用户券 ID 分别使用。`points_rewards` 新增 `limit_period`（`NONE`/`DAILY`/`WEEKLY`，默认 `DAILY`）；`points_redemptions` 增加 `(user_id, reward_id, created_at)` 索引支撑周期计数。
- **次数规则**：奖励不再按累计兑换次数限制；改为按周期计数（锁积分账户后查询当前周期兑换数），`DAILY` 以 `Asia/Shanghai` 自然日 00:00 重置，`WEEKLY` 以周一 00:00 重置，`NONE` 不限；`perUserLimit` 表示每个周期最多兑换次数。每日用完返回 409「该奖励今日兑换次数已用完，请明天再来」，每周用完返回 409「该奖励本周兑换次数已用完，请下周再来」。老奖励迁移后默认 `DAILY` + 原 `perUserLimit`，即默认恢复为每日可兑（后续管理员可改每周/不限制/次数）。
- **前端**：`PointsView` 奖励卡片展示「不限兑换次数」或「每日/每周限兑 N 次 · 今日/本周已兑 M 次」；`AdminPointsView` 表单增加「兑换频率」与「周期兑换次数」，列表展示「限兑规则」；类型/接口同步 `limitPeriod`、`periodRedeemedCount`。
- **验证与部署**：`PointsIntegrationTest` 增至 7 用例（覆盖所有者同款券已领/已兑换多张、每日/每周限次与回拨时间跨周期恢复、非法频率 400）；`CouponIntegrationTest` 8、`UserCenterIntegrationTest` 3 通过；后端全量 **50 个测试通过**；`pnpm build` 通过（入口 `index-BCcUvpiH.js`）；`pnpm test:e2e` **8 个用例通过**（`points.spec.ts` 覆盖先领券再积分兑换持有 2 张与每日限次文案）。2026-12-27 22:33 部署云端（旧 jar 备份 `flashmall-app.jar.bak-20261227223326`）：Flyway V18 于 22:33:32–33 执行成功（当前 v18），systemd `active`、健康 `UP`，入口 `index-BCcUvpiH.js`；云端冒烟：现有奖励迁移 `DAILY`，新买家 `m20_fix_20264146` 调账 +200 后先领券再积分兑换同款券成功并同时持有 2 张未使用券，当天第二次兑换返回 409 每日限次提示，奖励视图周期计数/`limitReached` 正确且不返回库存，非法 `MONTHLY` 返回 400，买家后台接口 403，43 商品/6 活动券不变，静态资源与 SPA 路由 200（详见 `docs/progress.md`）。

## 2026-12-27：商品展示卡销量档位展示

- **需求与规则**：用户要求商品卡片「有货」位置改为显示销量档位，不显示准确销量，每卖出 10 件一档（如 `10+`、`20+`）。采用统一显示「已售 10+ / 已售 20+…」，销量不足 20 统一显示「已售 10+」，之后每满 10 件升一档；0 销量显示「新品」，缺货仍显示「暂时缺货」；商品详情页库存状态与已售件数保持不变。
- **实现**：前端 `utils/format.ts` 增加 `salesTierLabel(salesCount)`；`ProductCard.vue`、`SalesRankingView.vue`、`FavoritesView.vue` 替换「有货」文案；后端 `FavoriteView` 增加 `salesCount` 并在 `FavoriteService` 透出商品销量，使收藏卡片与商品卡口径一致；无数据库迁移。
- **验证与部署**：后端 `UserCenterIntegrationTest` 定向 3 个测试通过（覆盖收藏 `salesCount`），此前全量 49 测试通过；前端 `pnpm build` 通过（入口 `index-DAEW6mP8.js`），`pnpm test:e2e` **8 个用例通过**（`shop-home.spec.ts` 增加商品卡与销量榜档位断言）。2026-12-27 20:55 部署云端（旧 jar 备份 `flashmall-app.jar.bak-20261227205540`），无新迁移（Flyway v17）、健康 `UP`、入口 `index-DAEW6mP8.js`；云端冒烟：公开商品 43（最高销量 44、0 销量 20）、活动券 6、店铺接口正常，`buyer_demo` 收藏列表返回 `salesCount=44`，销量榜/收藏/店铺分包与 `/sales-ranking`、`/account/favorites` 均 200（详见 `docs/progress.md`）。

## 2026-12-27：独立店铺主页与商品详情店铺入口

- **需求与方案**：用户指出商品详情页无法查看商家主页与全部商品；确认当前仅有店铺名展示标签，无公开店铺页面/接口，公开商品列表也不支持 `shopId` 筛选。对比「独立店铺主页」「弹窗抽屉」「复用列表页加店铺筛选」后，用户选择**独立店铺主页**。
- **后端**：`ShopService.publicView` + `ShopController` 提供公开 `GET /api/shops/{id}`（仅启用店铺的 `id/name/description`，不存在/非启用返回 404「店铺不存在」）；`ProductController`/`ProductService.publicPage` 增加 `shopId` 过滤；`ProductCacheService.listKey` 增加 `shopId` 维度防止列表缓存串店铺；`SecurityConfig` 放行 GET `/api/shops/**`；无数据库迁移、无内部字段暴露。
- **前端**：`ShopHomeView.vue`（`/shops/:id`）展示店铺名称、简介、在售商品数、排序、商品网格每页 12 件分页及骨架/空态/错误/404 状态；`ProductDetailView` 店铺标签改为 `router-link` 进入店铺主页；`catalog.ts`/types 增加店铺类型与接口；`ProductQuery.shopId` 支持后续复用。
- **验证与部署**：后端新增集成测试 1 条（现全量 **49 个测试通过**）；前端 `pnpm build` 通过（入口 `index-YOIXRN5e.js`）；`pnpm test:e2e` **8 个用例通过**（新增 `shop-home.spec.ts` 商品详情→店铺主页流）。2026-12-27 19:02 部署云端（旧 jar 备份 `flashmall-app.jar.bak-20261227190237`），无新迁移（Flyway v17），健康 `UP`，入口 `index-YOIXRN5e.js`；云端冒烟：43 商品/6 活动券不变，店铺 5 公开信息正常且隐藏内部字段，不存在店铺 404「店铺不存在」，`shopId=5` 返回 10 件本店在售商品，关键字/店铺筛选缓存隔离，静态资源与 `/shops/5`、`/products/43` 均 200（详见 `docs/progress.md`）。

## 2026-12-27：订单页新增积分兑换分区（M20 体验补充）

- **需求**：用户反馈积分兑换实物后「我的订单」里看不到；确认实物兑换当前只有 `points_redemptions` 记录、不生成商城订单。提供三种方案后，用户选择**在订单页展示兑换记录**，不生成正式订单。
- **方案**：`OrderListView.vue` 顶部新增「商城订单 / 积分兑换」分区切换，默认仍为商城订单，原有状态筛选、分页、支付、取消、确认收货、评价、再次购买逻辑不变；积分兑换分区复用 `GET /api/points/redemptions`，展示奖励类型（优惠券/实物）、兑换时间、状态（已发放/待发货/已发货）、奖励名称、收货信息与发货时间，优惠券奖励可跳转「我的优惠券」，支持分页、骨架屏、空态与错误重试。不改后端/数据库，不污染订单金额、支付与销售统计。
- **验证与部署**：`pnpm build` 通过（入口 `index-bNZiqN5M.js`）；`pnpm test:e2e` **7 个用例通过**（`points.spec.ts` 增加订单页积分兑换分区断言）；2026-12-27 仅替换云端前端静态资源（后端 jar 与数据库未变，健康 `UP`、Flyway v17）：入口 `index-bNZiqN5M.js`，`OrderListView-BTgCV2vM.js`/`PointsView-Cs3gGJBk.js`/`AdminPointsView-Gn7-i9Pw.js` 与 `/orders` 等 SPA 路由均 200。

## 2026-12-27：领券中心领取优惠券原地更新（修复闪屏/滚动跳动）

- **问题**：`CampaignView` 领取成功/失败后调用 `loadCoupons()` 将 `loading` 置为 `true`，整块优惠券区被骨架屏替换再恢复，页面高度瞬间变化造成“刷新页面并快速滚动”的闪动感。
- **方案**：`loadCoupons(silent = false)` 支持静默刷新；领取成功使用 `coupons.map` 原地更新对应券 `claimed=true / claimState='CLAIMED'`，不重新请求 `/api/coupons`；失败时 `loadCoupons(true)` 静默刷新（无骨架屏，错误用消息提示）；`auth.isLoggedIn` 监听也走静默刷新（首次加载仍显示骨架屏）。不改后端接口与数据结构，无迁移。
- **验证与部署**：新增 `e2e/campaign-claim.spec.ts`（MutationObserver 确认无 `.skeleton-coupon`、网络监听确认点击后无列表 GET、滚动位置差 ≤5px、按钮切到「去使用」并提示领取成功）；`pnpm build` 通过（入口 `index-CqP0PigW.js`，CampaignView 分包 `CampaignView-BRGrSmq3.js`）；`pnpm test:e2e` **5 个用例通过**；仅部署云端前端静态目录 `/var/www/flashmall`（后端 jar 未变，健康 `UP`、Flyway v15），云端入口/分包/活动路由均 200。

## 里程碑

| 阶段 | 内容 | 状态 |
|---|---|---|
| M0 需求基线 | 功能边界、验收口径、项目名 | 完成 |
| M1 技术选型 | 数据库、ORM、缓存、MQ、鉴权、支付、构建 | 完成 |
| M2 项目骨架 | 后端 / 前端 / Compose / 文档 / 首次提交 | 完成 |
| M3 核心后端 | 数据模型、迁移、用户/商品/库存/购物车/订单/支付/评价 API | 完成 |
| M4 最小前端 | 用户端核心页面 + 最小后台 | 完成 |
| M5 高并发加固 | 缓存、防超卖、幂等、MQ、限流、监控 | 完成（本机基线；云服务器复测归入 M6） |
| M6 压测与收尾 | k6/JMeter、Prometheus/Grafana、云服务器（4C8G）复测、文档 | 进行中（4C8G 已部署并通过云端 E2E；云端基线已记录，10k/2k 目标待独立压测机/升配后复测；本地 Prometheus/Grafana 已启动验证） |
| M7 用户中心增强包 | 个人资料/密码、收货地址簿、商品收藏、再次购买、结算页地址联动 | 完成（已部署云端并验证） |
| M8 商城展示体验包 | 首页 Banner/专题/热销、排序与价格/库存筛选、搜索热词与历史、销量统计 | 完成（已部署云端并验证） |
| M9 评价回复与运营后台 | 商家回复/编辑/删除、公开评价展示回复、运营数据看板、待处理快捷入口与深链筛选 | 完成（已部署云端并验证） |
| M10 多卖家与实时聊天 | 买家/卖家双登录入口、多店铺商品与评价隔离、卖家管理、WebSocket/STOMP 实时聊天与未读 | 完成（已部署云端并验证） |
| M11 通知中心与运营内容 | 订单/评价/离线聊天站内通知与已读角标、Banner/公告/弹窗后台配置与前台展示 | 完成（已部署云端并验证） |
| M12 统一账号与卖家资格 | 统一登录入口、买家在线申请开店、管理员审核/驳回、卖家保留买家能力、禁止购买/咨询自有店铺 | 完成（已部署云端并验证） |
| M13 首页改版与演示目录扩充 | 首页发现页（Banner/热销 Top3/个性化推荐）、独立分类/搜索/销量榜页、Redis 热搜榜（动态+兜底）、6 卖家 22 商品 | 完成（已部署云端并验证） |
| M14 优惠券与年终好物节 | 公告条关闭与活动跳转、年终好物节活动页、领券/我的优惠券/结算选券/订单优惠、后台优惠券管理、Redis Lua 领券防超发与下单锁券核销返还 | 完成（已部署云端并验证） |
| M15 限时秒杀 | 秒杀专区与倒计时、秒杀结算、后台秒杀管理、Redis Lua 名额预占与限购、数据库配额兜底、取消/超时名额释放 | 完成（已部署云端并验证） |
| M16 商品多规格 SKU | 规格属性组合独立价格/库存/图片、购物车/订单/秒杀精确到 SKU、按 SKU 预扣与返还库存、后台 SKU 矩阵编辑与规格库存调整 | 完成（已部署云端并验证） |
| M17 账号与手机号注册登录 | 「账号」文案统一、账号+手机号注册、Redis 验证码与演示固定码 111111、账号或手机号登录、账号与手机号互斥校验 | 完成（已部署云端并验证） |
| M18 优惠券范围与叠加 | 单适用范围（全场/分类/商品/店铺）、排除秒杀、可叠加开关与最多 3 张、平行门槛与封顶、多券试算/锁定/核销/释放、订单逐张券快照与展示 | 完成（已部署云端并验证） |
| M18 优化包 | V15 扩宽 `orders.coupon_name` 至 320、`CheckoutLineResolver` 统一试算/下单校验、已领券规则锁定、后台商品/店铺远程搜索、结算组件拆分、Playwright 4 条冒烟用例 | 完成（已部署云端并验证） |
| M18 继续优化 | 云端新增 3 张可叠加/指定范围演示券、孤儿预留定时对账与指标、GitHub Actions CI、`CouponService` 拆分管理/范围组件、后台优惠券范围/叠加筛选与 E2E 断言 | 完成（已部署云端并验证） |
| 体验修复 | 领券中心领取优惠券原地更新状态（不切骨架屏、不重拉列表、不跳滚动），Playwright 回归用例 1 条 | 完成（已部署云端并验证） |
| M19 积分系统一期 | V16 积分账户/流水/签到表、支付实付返积分（1元=1分）、7 日签到（5×6+20）、每日幸运转盘（1–10分/每日1次）、积分页（仅头像菜单入口）、结算页预计积分；二期确认优惠券+商品兑换 | 完成（已部署云端并验证） |
| M20 积分系统二期 | V17 `points_rewards`/`points_redemptions`/`points_rules`；积分兑换优惠券（自动发券）与指定商品/实物奖励（地址/手填收货信息、后台发货）；个人中心侧边栏加回「我的积分」；后台积分管理（奖励 CRUD/启停、兑换记录发货、规则覆盖默认值、管理员调账）；后端 48 测试、Playwright 7 用例 | 完成（已部署云端并验证） |
| 店铺主页与订单页兑换记录（M20 体验补充） | 公开 `GET /api/shops/{id}` 与 `/api/products?shopId=`（缓存隔离）；`/shops/:id` 店铺主页展示简介与在售商品排序分页，商品详情店铺标签可点击进入；订单页新增「积分兑换」分区；后端 49 测试、Playwright 8 用例 | 完成（已部署云端并验证） |
| 商品展示卡销量档位（M20 体验补充） | 商品展示卡「有货」改为销量档位（每 10 件一档：已售 10+/20+…，0 销量「新品」，缺货「暂时缺货」）；收藏接口补充 `salesCount`；后端 49 测试、Playwright 8 用例 | 完成（已部署云端并验证） |
| 积分兑换同款券多张与周期限次 | V18 `user_coupons.claim_token`（唯一键 `(user_id, coupon_id, claim_token)`，领券中心 `CLAIM` 仍限领 1 张，积分兑换 NULL 可持有多张同款券）；`points_rewards.limit_period`（`NONE`/`DAILY`/`WEEKLY` 默认每日）与周期次数，按 `Asia/Shanghai` 自然日/周一起算自然周；前端奖励卡片与后台奖励表单/列表同步；后端 50 测试、Playwright 8 用例 | 完成并部署 |
