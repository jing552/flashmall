# FlashMall 配置说明

## 一、开发环境要求

| 组件 | 版本要求 | 说明 |
|---|---|---|
| JDK | 21+（当前开发使用 BellSoft Liberica JDK 22） | 后端编译目标为 Java 21；先确认 `mvn -version` 输出 Java 21+ |
| Maven | 3.9+ | 多模块构建与测试 |
| Node.js / pnpm | Node 20+、pnpm | 前端开发与构建 |
| Docker Desktop | 任意较新版本 | 本地运行 MySQL / Redis / RabbitMQ 与 Testcontainers 测试 |

> 若终端里 `java -version` 仍指向旧版 JDK（例如系统 PATH 中旧版本排在前面），请将 `JAVA_HOME` 指向 JDK 21+ 目录并调整 PATH 顺序，或直接使用 `& "$env:JAVA_HOME\bin\java.exe" -jar ...` 启动后端。Maven 会优先使用 `JAVA_HOME`。

## 二、本地默认端口

| 服务 | 端口 | 说明 |
|---|---|---|
| 后端 Spring Boot | `18080` | `SERVER_PORT` 可覆盖；健康检查 `/api/health` |
| 前端 Vite | `5173` | 代理 `/api` 到 `18080`、`/ws` 到 `ws://localhost:18080` |
| MySQL | `3307` | Docker Compose 映射，避免与本机 3306 冲突 |
| Redis | `6381` | Docker Compose 映射，避免与本机 6379/6380 冲突 |
| RabbitMQ | `5672` / `15672` | AMQP / 管理台 |
| Prometheus / Grafana | `9090` / `3000` | `deploy/monitoring/docker-compose.yml` 可选监控栈 |

## 三、连接与基础环境变量

| 变量 | 默认值 | 说明 |
|---|---|---|
| `SERVER_PORT` | `18080` | 后端 HTTP 端口 |
| `TOMCAT_MAX_THREADS` | `200` | Tomcat 最大线程数 |
| `DB_URL` | `jdbc:mysql://localhost:3307/flashmall?...` | MySQL JDBC 连接（UTF-8、Asia/Shanghai 时区） |
| `DB_USERNAME` / `DB_PASSWORD` | `flashmall` / `flashmall` | 数据库账号（部署时必须覆盖密码） |
| `DB_POOL_MAX` | `20` | HikariCP 最大连接数 |
| `REDIS_HOST` / `REDIS_PORT` / `REDIS_PASSWORD` | `localhost` / `6381` / 空 | Redis 连接 |
| `RABBITMQ_HOST` / `RABBITMQ_PORT` | `localhost` / `5672` | RabbitMQ 地址 |
| `RABBITMQ_USERNAME` / `RABBITMQ_PASSWORD` | `flashmall` / `flashmall` | RabbitMQ 账号 |

## 四、鉴权与账号初始化

| 变量 | 默认值（仅本地开发） | 说明 |
|---|---|---|
| `JWT_SECRET` | `flashmall-dev-secret-change-me-0123456789abcdef` | HS256 签名密钥，部署时必须覆盖 |
| `JWT_ACCESS_TTL` | `30m` | Access Token 有效期 |
| `JWT_REFRESH_TTL` | `7d` | Refresh Token 有效期 |
| `MOCK_SMS_CODE` | `111111` | 演示环境注册验证码固定值（不接短信服务商时返回/校验该值，后续接入真实短信可替换 `SmsCodeService` 发送实现） |
| `SMS_CODE_TTL` | `5m` | 注册验证码有效期 |
| `SMS_RESEND_INTERVAL` | `60s` | 同一手机号验证码重发冷却时间 |
| `ADMIN_USERNAME` / `ADMIN_PASSWORD` / `ADMIN_NICKNAME` | `admin` / `admin123` / `管理员` | 启动时若不存在则创建的管理员账号 |
| `SELLER_USERNAME` / `SELLER_PASSWORD` | `seller` / `seller123` | 启动时创建的默认卖家账号（登录账号留空可跳过） |
| `SELLER_NICKNAME` / `SELLER_SHOP_NAME` | `闪电卖家` / `闪电优选店` | 默认卖家昵称与店铺名称 |

## 五、订单与消息队列

| 变量 | 默认值 | 说明 |
|---|---|---|
| `ORDER_PAYMENT_TIMEOUT` | `30m` | 待支付订单超时自动取消时长（RabbitMQ TTL + DLX） |
| `ORDER_IDEMPOTENCY_TTL` | `24h` | `Idempotency-Key` 幂等记录保存时长 |
| `ORDER_SUBMISSION_TTL` | `30m` | 异步下单受理状态（`QUEUED/CREATED/FAILED`）保存时长 |
| `ORDER_CREATE_CONCURRENCY` | `8` | 异步下单 RabbitMQ 消费者并发数（2C4G 可降到 4） |
| `ORDER_CREATE_BATCH_SIZE` | `20` | 批量消费每批消息数 |
| `ORDER_CREATE_BATCH_TIMEOUT` | `50ms` | 批量消费等待凑批的最长时间 |
| `ORDER_PUBLISH_CONFIRM_TIMEOUT` | `3s` | 等待 RabbitMQ publisher confirm 的超时时间 |
| `ORDER_OUTBOX_DISPATCH_MS` | `5000` | `order_outbox` 待重试消息扫描间隔（毫秒） |
| `ORDER_OUTBOX_INITIAL_DELAY_MS` | `10000` | 应用启动后首次扫描 outbox 的延迟（毫秒） |
| `ORDER_OUTBOX_MAX_ATTEMPTS` | `10` | 单条下单消息最大投递尝试次数，超过后置为 `DEAD` 并释放预扣库存/券/秒杀名额、标记受理失败 |
| `ORDER_OUTBOX_BASE_BACKOFF_SECONDS` | `5` | 失败重试退避基数（指数退避，单次最多 300 秒） |
| `ORDER_OUTBOX_TIMEOUT_SECONDS` | `300` | `SENDING` 状态超时恢复阈值（进程崩溃/卡住后回到 `PENDING` 重新投递） |
| `ORDER_AUTO_CONFIRM_ENABLED` | `true` | 是否启用发货后自动确认收货定时任务 |
| `ORDER_AUTO_CONFIRM_TIMEOUT` | `7d` | 发货后超过该时长未确认收货的发货单自动确认收货并完成订单 |
| `ORDER_AUTO_CONFIRM_FIXED_DELAY_MS` | `600000` | 自动确认收货任务扫描间隔（毫秒） |
| `ORDER_AUTO_CONFIRM_INITIAL_DELAY_MS` | `60000` | 启动后首次执行自动确认收货任务的延迟（毫秒） |
| `RECONCILE_ENABLED` | `true` | 是否启用孤儿预留定时对账任务 |
| `RECONCILE_STALE_AFTER` | `30m` | `LOCKED` 券/`RESERVED` 秒杀单无订单且超过该时长才视为孤儿释放 |
| `RECONCILE_BATCH_SIZE` | `100` | 每轮每类最多扫描的孤儿记录数 |
| `RECONCILE_FIXED_DELAY_MS` | `300000` | 两轮对账间隔（毫秒） |
| `RECONCILE_INITIAL_DELAY_MS` | `60000` | 启动后首轮对账延迟（毫秒） |

## 六、缓存、限流与监控

| 变量 | 默认值 | 说明 |
|---|---|---|
| `CACHE_PRODUCT_DETAIL_TTL` | `10m` | 商品详情缓存 TTL |
| `CACHE_PRODUCT_LIST_TTL` | `5m` | 商品列表缓存 TTL |
| `CACHE_CATEGORY_TTL` | `10m` | 分类列表缓存 TTL |
| `CACHE_NULL_TTL` | `10s` | 不存在/下架商品空值缓存 TTL |
| `CACHE_TTL_JITTER` | `30s` | 缓存 TTL 随机抖动上限 |
| `CACHE_LOCAL_ENABLED` | `true` | 是否启用 Caffeine 本地 L1 缓存 |
| `CACHE_LOCAL_TTL` / `CACHE_LOCAL_MAX_SIZE` | `60s` / `10000` | 本地缓存 TTL 与最大条目数 |
| `CACHE_VERSION_LOCAL_TTL` | `200ms` | 本地缓存版本号刷新间隔（跨实例失效感知延迟） |
| `RATE_LIMIT_ENABLED` | `true` | 是否启用 Redis 滑动窗口限流 |
| `RATE_LIMIT_AUTH_PER_MINUTE` | `60` | 登录/注册/刷新令牌/验证码/找回密码每 IP 每窗口上限 |
| `RATE_LIMIT_ORDER_PER_MINUTE` | `60` | 下单接口每用户每窗口上限 |
| `RATE_LIMIT_WINDOW` | `1m` | 限流滑动窗口时长 |

### 售后退货、超时任务与凭证上传

| 变量 | 默认值 | 说明 |
|---|---|---|
| `RETURN_TIMEOUT_ENABLED` | `true` | 是否启用售后超时定时任务 |
| `RETURN_REVIEW_TIMEOUT` | `7d` | 待审核售后超过该时长自动关闭（`CANCELLED`，`autoClosed=true`）并通知买家 |
| `RETURN_RECEIVE_TIMEOUT` | `7d` | 买家已寄回（`RETURNING`）超过该时长自动确认收货并完成模拟退款 |
| `RETURN_TIMEOUT_FIXED_DELAY_MS` | `600000` | 售后超时任务扫描间隔（毫秒） |
| `RETURN_TIMEOUT_INITIAL_DELAY_MS` | `60000` | 启动后首次执行售后超时任务的延迟（毫秒） |
| `UPLOAD_DIR` | `./uploads` | 本地凭证图片存储根目录（实际写入 `${UPLOAD_DIR}/evidence/`；云端建议 `/opt/flashmall/uploads` 并确保进程可写） |
| `UPLOAD_MAX_FILE_SIZE` | `5MB` | 单张凭证图片大小上限（Spring multipart） |
| `UPLOAD_MAX_REQUEST_SIZE` | `16MB` | 单次上传请求总大小上限 |
| `UPLOAD_MAX_SIZE_BYTES` | `5242880` | 服务端二次校验的图片字节数上限 |

> 本地 E2E 可使用 Spring Profile `--spring.profiles.active=e2e`（`application-e2e.yml`）：认证/下单限流提升到 1000 次/分钟并关闭售后超时、自动确认收货与孤儿对账定时任务，避免全套 Playwright 用例受 60 次/分钟认证限流影响；AI 客服在 E2E Profile 下切换为 `provider=mock`（进程内随机端口 MockAI 兼容服务，不调用真实 DeepSeek）；云端生产不启用该 Profile。

## 七、积分规则配置（V16–V18）

| 变量 | 默认值 | 说明 |
|---|---|---|
| `POINTS_PER_YUAN` | `1` | 购物返积分比例：每实付 1 元获得积分数（支付成功按实付金额向下取整） |
| `POINTS_CHECKIN_REWARDS` | `5,5,5,5,5,5,20` | 连续签到周期每日奖励，第 7 天额外奖励；断签后从第 1 天重新计算 |
| `POINTS_GAME_REWARDS` | `1,2,3,4,5,6,8,10` | 每日幸运转盘奖池（服务端等概率抽取，也用于前端转盘扇区展示） |
| `POINTS_GAME_DAILY_LIMIT` | `1` | 每日幸运转盘可抽奖次数 |

> 对应后端 `PointsProperties`（前缀 `flashmall.points`），仅作为默认值；M20 起管理员可在 `/admin/points`「积分规则」标签页修改并保存到 `points_rules` 单行表（`id=1`），保存后立即覆盖上述环境变量默认值，无需重启服务；未保存/无有效行时回退到环境变量默认值。积分兑换奖励的限兑频率（`NONE` 不限制 / `DAILY` 每日 / `WEEKLY` 每周）与周期次数由 `/admin/points` 奖励配置维护，不通过环境变量配置。

## 八、Flyway 迁移（V1–V27）

启动时自动执行 `backend/flashmall-app/src/main/resources/db/migration` 下的迁移脚本：

| 版本 | 内容 |
|---|---|
| V1 | 用户、商品、库存等基础表 |
| V2 | 购物车、订单、支付、评价表 |
| V3 | 用户收货地址、商品收藏表 |
| V4 | 商品销量字段与列表筛选索引 |
| V5 | 评价商家回复字段 |
| V6 | 多卖家店铺、商品归属、聊天表 |
| V7 | 站内通知与运营内容表 |
| V8 | 卖家开店申请表 |
| V9 | 优惠券、用户优惠券与订单优惠快照字段 |
| V10 | 年终好物节公告链接与演示优惠券 |
| V11 | 秒杀活动、用户配额、秒杀订单表与订单秒杀字段 |
| V12 | 多规格 SKU 表；老商品回填默认 SKU；购物车/订单/秒杀绑定 `sku_id` 并回填历史记录；库存按启用 SKU 汇总 |
| V13 | 用户表新增 `phone` 字段与唯一索引（存量账号可为空，新注册账号必填手机号） |
| V14 | 优惠券新增 `scope_type`/`scope_id`/`stackable`/`exclude_seckill`（默认 `ALL`/空/0/0，存量券保持全场不可叠加）；新增订单券快照表 `order_coupons` 并从存量单券订单回填 |
| V15 | 将 `orders.coupon_name` 从 `VARCHAR(100)` 扩为 `VARCHAR(320)`，容纳 3 张 100 字上限优惠券拼接后的兼容摘要（逐张券名仍以 `order_coupons` 为准） |
| V16 | 新增积分系统表：`points_accounts`（用户积分账户）、`points_ledger`（只追加积分流水，唯一 `(user_id, biz_type, biz_id)`）、`points_checkins`（每日签到，唯一 `(user_id, checkin_date)`） |
| V17 | 新增积分兑换与规则表：`points_rewards`（兑换奖励，优惠券/实物奖励、所需积分、库存、每人限兑、排序、启停）、`points_redemptions`（兑换记录快照与收货信息、状态）、`points_rules`（单行 `id=1` 规则覆盖默认值） |
| V18 | `user_coupons` 删除旧唯一索引 `(user_id, coupon_id)`，新增 `claim_token` 并建唯一索引 `(user_id, coupon_id, claim_token)`（历史行回填 `'CLAIM'`；领券中心固定 `CLAIM` 仍限领 1 张，积分兑换为 NULL 可持有多张同款券）；`points_rewards` 新增 `limit_period`（`NONE`/`DAILY`/`WEEKLY`，默认 `DAILY`）与 CHECK 约束；`points_redemptions` 新增 `(user_id, reward_id, created_at)` 索引 |
| V19 | 淘式父子订单：新增 `order_sub_orders`（`order_id`、`sub_order_no`、`shop_id/shop_name` 快照、状态、原价/优惠/实收、`paid_at/shipped_at/received_at/completed_at/cancelled_at`，唯一 `(order_id, shop_id)` 与 `sub_order_no`）；`order_items` 新增可空 `sub_order_id` 外键及索引；历史订单按商品所属店铺回填子单（父状态映射到子单，优惠按店铺金额比例回填）并回填订单项 `sub_order_id` |
| V20 | 退货退款：新增 `order_returns`（退货单号、订单/子单/店铺/买家/订单项/商品快照、退货数量、退款金额、状态 `PENDING_REVIEW/APPROVED/RETURNING/COMPLETED/REJECTED/CANCELLED`、原因/说明/拒绝原因、退货物流、扣回积分与各节点时间，索引 `(user_id,created_at)`/`(shop_id,status,created_at)`/`(order_id)`/`(order_item_id)`）；`orders`/`order_sub_orders` 新增 `refunded_amount`（默认 0），`order_items` 新增 `refunded_quantity`（默认 0） |
| V21 | 售后增强：`shops.return_address`；`order_returns` 新增 `return_type`（`RETURN_REFUND`/`REFUND_ONLY`）、`return_address`、`auto_closed`、`evidence_images`（TEXT，换行分隔凭证图片 URL）；新增 `return_reasons` 并初始化 6 个默认退货原因 |
| V22 | 下单 Outbox：新增 `order_outbox`（`order_no` 唯一、消息 `payload`、状态 `PENDING/SENDING/SENT/DEAD`、`attempts`、`next_retry_at`、`last_error`、`sent_at`，索引 `(status,next_retry_at)`），用于 MQ 发布失败重试与死信资源补偿 |
| V23 | 正向发货物流：`order_sub_orders` 新增 `logistics_company`、`logistics_no`（`VARCHAR(100)` 默认空字符串），用于卖家发货填写物流公司/单号并在买家、卖家、管理员订单中展示 |
| V24 | AI 客服：新增 `ai_conversations`、`ai_messages`、`ai_pending_actions`、`ai_tool_calls`、`ai_model_calls`、`agentscope_sessions`（会话状态存储，支持跨实例恢复） |
| V25 | AI 知识库：新增 `ai_knowledge_docs`（知识文档，支持平台 FAQ / 售后规则模板 / 商品说明与版本）、`ai_knowledge_chunks`（分块与向量，随文档级联删除）、`ai_shop_rule_selections`（预留店铺选择的售后规则模板） |
| V26 | AI 知识库种子：SQL 初始化 2 篇平台 FAQ、3 份平台售后规则模板，并为现有前 5 个在售商品生成初始商品说明文档（测试库无商品时仅写入平台文档） |
| V27 | AI 用户画像（方案 A）：新增 `ai_user_profiles`（`user_id` 主键、偏好分类/预算区间/偏好品牌/偏好规格/沟通风格/售后偏好/常用收货地址 ID、时间），画像保存在服务端（不在个人中心提供修改页面），AI 通过只读工具 `get_user_profile` 读取，地址只返回脱敏信息 |
| V28 | AI 知识库检索日志：新增 `ai_knowledge_retrieval_logs`（原始查询、改写后查询、过滤条件、命中数、最高分、耗时、Embedding Provider/模型、命中摘要 JSON、时间），`ai-service` 分支使用 |

## 九、AI 客服配置

配置前缀 `flashmall.ai`（`application.yml`），密钥只允许通过环境变量/云端 env 注入，不提交到仓库：

| 变量 | 默认值 | 说明 |
|---|---|---|
| `AI_FEATURE_ENABLED` / `AI_ENABLED` | `true` | AI 客服总开关（`AI_FEATURE_ENABLED` 优先） |
| `AI_PROVIDER` | `deepseek` | 模型供应商；本地 E2E 可用 `mock`（`application-e2e.yml`） |
| `DEEPSEEK_API_KEY` | 空 | DeepSeek API Key；未配置时模型调用失败会统一兜底，不向用户暴露异常 |
| `DEEPSEEK_BASE_URL` | `https://api.deepseek.com` | DeepSeek 兼容接口地址 |
| `DEEPSEEK_MODEL` | `deepseek-chat` | 对话与摘要模型 |
| `AI_CONTEXT_WINDOW_TOKENS` | `0` | 上下文窗口 token；0 自动读取模型窗口（未知时 128000） |
| `AI_MAX_INPUT_CHARS` | `1000` | 单条用户输入最大字符数 |
| `AI_MAX_OUTPUT_TOKENS` | `800` | 单次模型输出最大 token |
| `AI_MAX_ITERS` | `6` | 单轮最多工具调用轮次 |
| `AI_ACTION_TTL` | `5m` | 确认卡片有效期 |
| `AI_ACTION_EXPIRE_SCAN_MS` | `30000` | 过期确认扫描间隔（Spring `@Scheduled`） |
| `AI_RATE_LIMIT_PER_MINUTE` | `10` | 每用户每分钟 AI 请求上限 |
| `AI_DAILY_MESSAGE_LIMIT` | `200` | 每用户每天 AI 请求上限 |
| `AI_SUMMARY_ENABLED` | `true` | 是否启用上下文压缩摘要 |
| `AI_COMPACT_TRIGGER_RATIO` | `0.5` | 上下文 token 达到窗口该比例时触发压缩 |
| `AI_COMPACT_TARGET_RATIO` | `0.4` | 压缩目标 token 比例 |
| `AI_COMPACT_MIN_TURNS` | `10` | 触发压缩的最小对话轮次 |
| `AI_KEEP_RECENT_TURNS` | `4` | 压缩时保留最近轮次数 |
| `AI_SUMMARY_MAX_TOKENS` | `300` | 摘要输出最大 token |
| `AI_STREAM_IDLE_TIMEOUT` | `45s` | 模型调用与流式响应空闲超时（35~45 秒建议范围）；超时后统一兜底并结束本轮 |
| `AI_DAILY_TOKEN_LIMIT` | `300000` | 每用户每日模型 Token 配额（Redis 累计，超出返回 429；Redis 异常 fail-open；设为 0 关闭） |
| `AI_KNOWLEDGE_ENABLED` | `true` | 是否启用知识库检索（`search_knowledge_base` 工具） |
| `AI_EMBEDDING_PROVIDER` | `mock` | 向量模型供应方：`mock`（确定性哈希假向量，用于本地/E2E）或 `bailian`（阿里云百炼 OpenAI 兼容 Embedding） |
| `AI_EMBEDDING_DIMENSIONS` | `512` | 向量维度；百炼 `text-embedding-v4` 支持 2048/1536/1024/768/512/256/128/64 |
| `AI_EMBEDDING_MODEL` | `text-embedding-v4` | 百炼 Embedding 模型 |
| `BAILIAN_BASE_URL` | 空 | 百炼工作空间 OpenAI 兼容地址：`https://{WorkspaceId}.{Region}.maas.aliyuncs.com/compatible-mode/v1` |
| `BAILIAN_API_KEY` / `DASHSCOPE_API_KEY` | 空 | 百炼工作空间 API Key，仅通过环境变量/云端 env 注入，不入库不提交；`BAILIAN_API_KEY` 优先 |
| `AI_EMBEDDING_TIMEOUT_SECONDS` | `20` | 百炼 Embedding 请求超时秒数 |
| `AI_KNOWLEDGE_TOP_K` | `5` | 检索最多返回片段数 |
| `AI_KNOWLEDGE_MIN_SCORE` | `0.08` | 相似度阈值，低于该值不返回 |
| `AI_KNOWLEDGE_CHUNK_SIZE` | `400` | 文档分块目标字符数 |
| `AI_KNOWLEDGE_CHUNK_OVERLAP` | `60` | 分块重叠字符数 |
| `AI_KNOWLEDGE_MAX_SNIPPET_CHARS` | `600` | 返回给模型的单片段最大字符数 |

> 知识库支持两种维护方式：管理员在「AI 知识库」页面（`/admin/ai-knowledge`，`ai-service` 分支）增删改/启停文档与重建索引，或继续通过 SQL 录入/维护：`ai_knowledge_docs` 写入文档后，应用启动或调用 `search_knowledge_base` 时会自动增量分块并生成向量；更新文档内容时请执行 `UPDATE ... , version = version + 1` 触发重建。切换 `AI_EMBEDDING_PROVIDER` / `AI_EMBEDDING_MODEL` 后，索引器检测到分块 `embedding_provider/embedding_model` 不一致会自动全量重建（本地/E2E 默认 `mock`，真实语义检索配置 `bailian` + `text-embedding-v4` + 512 维）。`doc_type` 支持 `PLATFORM_FAQ` / `AFTER_SALES_RULE` / `PRODUCT_DESCRIPTION`；平台售后规则模板标记 `is_template=1`，卖家后台 `/seller/ai-rule` 选择本店优先使用的模板并写入 `ai_shop_rule_selections`；在售商品说明随商品下架自动不可检索。检索采用向量 + 关键词混合打分与本地 Rerank，查询经规则化改写，检索日志写入 `ai_knowledge_retrieval_logs`（V28），评估集位于 `backend/flashmall-app/src/main/resources/ai/retrieval-eval.json`，管理员页面可查看评估与最近 50 条检索日志。百炼 CLI（`bl`）的登录配置由官方脚本写入用户目录 `~/.bailian/config.json`，项目运行仍需通过环境变量/`.env.local` 注入 Key 与 Base URL。

> 首版可观测性实现 `traceId`、OpenTelemetry API/SDK Span 与 Prometheus 指标（`flashmall.ai.*`），暂不接导出器/Langfuse；默认脱敏手机号与地址；模型调用费用由平台承担。
