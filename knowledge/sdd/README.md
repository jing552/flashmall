# SDD 规范（Spec-Driven Development）

本项目采用轻量 SDD：**先把需求写成可验证的规格与计划，再做最小实现，最后用测试/页面/云端验证并同步文档**。避免在需求含糊、方案未定时直接写代码。

## 工作流

1. **Intake 需求澄清**
   - 复述用户目标与成功标准；
   - 找出歧义与假设；技术选型/架构/UX/外部依赖给 2–3 个方案（说明核心思路、取舍与利弊）并请用户选择；
   - 确认是否涉及数据迁移、兼容、云端部署、外部服务。
2. **Spec 规格**
   - 新功能/行为变化：按 [`templates/feature-spec.md`](templates/feature-spec.md) 写清目标、非目标、场景与验收标准；
   - 根据影响更新 `current-product-spec.md` / `current-data-and-api-spec.md` 与 `knowledge/rules/` 对应约束；
   - 小 bug 修复可简化成“复现用例 + 期望结果”，不必写完整 spec。
3. **Plan 计划**
   - 用 [`templates/change-plan.md`](templates/change-plan.md) 列出：改动模块/文件、数据迁移、接口/类型变更、兼容策略、测试与验证方式、风险回滚；
   - 多步骤任务先给用户简短执行计划。
4. **Tasks 任务拆分**
   - 每个任务独立可验证（后端编译/定向测试 → 前端构建 → 联调 → 全量回归 → 部署）；
   - 优先最小改动，不顺手重构无关模块。
5. **Implement 实施**
   - 遵循 `knowledge/rules/` 与对应 `knowledge/skills/` 手册；
   - 需要数据库变更时追加 Flyway 迁移并同步 `docs/configuration.md`。
6. **Verify 验证**
   - 按 [`../skills/verification-and-qa.md`](../skills/verification-and-qa.md)：定向测试、全量测试（大改动）、`pnpm build`、真实接口冒烟、Edge 页面/窄屏检查（涉 UI）、云端健康与关键接口。
   - 记录真实结果；失败就修复并重跑，不在未验证时宣称完成。
7. **Sync 同步**
   - 更新 `docs/progress.md`（做了什么+验证），重大决策/取舍更新 `docs/decisions.md`，接口/功能/配置更新对应 docs；
   - 更新 `knowledge/README.md` 快照与 `knowledge/sdd/product-and-roadmap.md`，必要时改规则/规格；
   - `git diff --check` → 提交（`feat:/fix:/docs:`）→ 推送 `main`；运行时功能改动部署云端。

## SDD 文件地图

| 文件 | 作用 |
|---|---|
| [`product-and-roadmap.md`](product-and-roadmap.md) | 长期目标、范围/非目标、里程碑、当前短期状态与候选 backlog |
| [`current-product-spec.md`](current-product-spec.md) | 当前系统功能规格：角色、主流程、页面行为、权限与非功能要求 |
| [`current-data-and-api-spec.md`](current-data-and-api-spec.md) | 当前数据模型、迁移、API 契约摘要、状态机与核心不变量 |
| [`templates/feature-spec.md`](templates/feature-spec.md) | 新功能规格模板 |
| [`templates/change-plan.md`](templates/change-plan.md) | 改动计划与验证清单模板 |

## 与其他文档的关系

- **本目录**：给新对话与后续开发者看的“当前系统规格摘要 + 工作流”。
- [`docs/api.md`](../../docs/api.md)：最完整的接口表与规则细节；**冲突时以代码/测试和最新 `docs/api.md` 为准并回头修正知识库**。
- [`docs/features.md`](../../docs/features.md)：页面清单与功能细节。
- [`docs/configuration.md`](../../docs/configuration.md)：环境变量、端口、Flyway 迁移表。
- [`docs/progress.md`](../../docs/progress.md)：实施与验证证据；[`docs/decisions.md`](../../docs/decisions.md)：取舍与复盘。
- [`docs/README.md`](../../docs/README.md)：全部文档索引。

## 规格维护规则

- 规格描述**当前真实行为**，不写未实现功能；候选想法放 `product-and-roadmap.md` 的候选池并标注“未承诺”。
- 变更后若旧规格不再成立，必须在本轮更新，避免知识库过期误导后续对话。
- 模板保持短小；能链接到现有 docs 的不重复粘贴大段接口表。
