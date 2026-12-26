# 技能：文档、知识库与提交同步

## 改动完成后要更新哪里

| 类型 | 必须更新 |
|---|---|
| 所有功能/修复 | `docs/progress.md`（做了什么 + 真实验证结果）；知识库 `knowledge/README.md` 快照、`knowledge/sdd/product-and-roadmap.md` 当前短期状态 |
| 重要技术/产品取舍、新方案/放弃方案 | `docs/decisions.md`（加入日期、背景、方案、理由、验证、云端证据）；必要时更新 `knowledge/rules/` 对应规则 |
| 新增/修改接口、字段、业务规则、状态机 | `docs/api.md`；`knowledge/sdd/current-data-and-api-spec.md` 若为长期契约 |
| 页面/角色/交互/文案变化 | `docs/features.md`；`knowledge/sdd/current-product-spec.md`、`knowledge/rules/product-and-ux.md`（角色/数据边界变化时） |
| 环境变量/端口/Flyway 迁移 | `docs/configuration.md`；迁移列表追加新版本 |
| 演示数据/图片/账号变化 | `docs/demo-images.md`、`README.md` 概述、必要时 `docs/progress.md` |
| 新功能规格/计划（SDD） | `knowledge/sdd/` 当前规格、`knowledge/sdd/product-and-roadmap.md`；可选保留功能 spec |

- `README.md` 保持精简（项目介绍、功能概览、技术栈、核心设计、启动、演示账号、文档导航）；详细内容放 `docs/` 与 `knowledge/`。
- `docs/progress.md` 记录“做了什么、如何验证、当前状态”；`docs/decisions.md` 记录“为什么这样选、取舍复盘”。不要把大段实现细节重复塞进 README。
- 知识库是后续新对话入口：**每次对话结束前更新快照/短期状态**，避免“上次做到哪/最新决策是什么”丢失。

## 提交前检查

```powershell
cd D:\ProjectFile\flashmall
git status --short
git diff --check          # 无冲突标记/尾随空格/明显格式问题
# 可选：确认知识库相对链接目标存在，如 rg 搜索 markdown 链接
git add -A
git commit -m "feat: <简述>"   # 或 fix:/docs:
git push origin main
git status --short          # 确认干净
git log -1 --oneline
```

- 提交信息风格：`feat: ...`、`fix: ...`、`docs: ...`（可带 scope 如 `docs: ...`）。
- 不提交：真实密钥/环境文件、`target/`、`frontend/dist/`、`node_modules/`、IDE 临时文件、Testcontainers/调试临时脚本（放系统临时目录）。
- 运行时改动（后端/前端/迁移/数据影响）部署云端后再在 `docs/progress.md` 写清入口 asset、Flyway 版本、验证结果；纯文档/知识库改动无需部署云端。

## 知识库维护约定

- 三类目录固定：
  - `knowledge/rules/`：长期不可随意违反的规则；用户明确改变约定时更新对应规则文件。
  - `knowledge/sdd/`：工作流、模板、当前产品/数据/API 规格、路线图与短期需求。
  - `knowledge/skills/`：怎么做的操作手册；出现新的重复性流程时新增/更新技能，不把操作细节塞进 rules。
- 新对话入口 `AGENTS.md` 已指向 `knowledge/README.md`；不要把大段知识库内容复制进 AGENTS.md，保持其精简导航。
- 知识库不要记录真实密钥/云服务器密码/私钥内容；演示账号只记录文档已公开的本地/演示默认值。
