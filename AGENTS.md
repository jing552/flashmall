# FlashMall 项目协作入口（新对话必读）

开始任何任务前，请先阅读 [`knowledge/README.md`](knowledge/README.md)。

按任务需要继续读取：

- **规则（必须遵守）**：`knowledge/rules/`
  - `collaboration-and-coding.md`：沟通方式、技术决策流程、编码习惯
  - `product-and-ux.md`：角色边界、买家数据展示边界、文案与界面约定
  - `architecture-and-tech.md`：技术栈、模块结构、缓存/库存/MQ 等架构不变量
  - `domain-and-data.md`：账号、SKU、订单、优惠券、秒杀、聊天等核心业务规则
  - `delivery-and-operations.md`：测试、迁移、部署、文档与安全规则
- **SDD 规范**：`knowledge/sdd/`
  - `README.md`（Spec → Plan → Tasks → Implement → Verify → Sync 工作流）
  - `product-and-roadmap.md`（长期目标、当前状态、短期需求）
  - `current-product-spec.md`、`current-data-and-api-spec.md`（当前系统规格）
  - `templates/feature-spec.md`、`templates/change-plan.md`（新需求/改动模板）
- **项目技能**：`knowledge/skills/`
  - 按任务类型选择具体操作手册：功能交付、后端改动、前端改动、数据库迁移、交易/SKU/库存、验证、本地运行、云端部署、文档同步

执行约定：

1. 规则文档是默认约束；若与用户最新明确要求冲突，以用户最新要求为准，并在完成后同步更新知识库。
2. 用户是技术用户、正在学习全栈开发；涉及技术选型、架构、UI/UX 或实现方式取舍且用户未指定时，先列 2–3 个清晰方案（含关键取舍/利弊）请用户选择，不默默决定。
3. 完成功能或修复后，按 `knowledge/skills/docs-and-knowledge-sync.md` 同步代码、测试、文档、知识库快照；适用时提交推送 `main` 并部署云端。
