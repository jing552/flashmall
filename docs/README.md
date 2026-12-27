# FlashMall 文档总览

本目录集中维护 FlashMall 的产品功能、接口、配置、部署与研发过程文档。项目 README 只保留概览与快速启动，详细信息从这里进入。

> 新对话/长期协作请先读项目知识库 [`knowledge/README.md`](../knowledge/README.md)：按「规则 / SDD 规范 / 项目技能」组织，沉淀长期目标、短期状态、编码习惯与操作手册；本目录继续保存完整接口与历史记录。

## 推荐阅读路径

| 读者 | 建议阅读顺序 |
|---|---|
| 首次了解项目 | [knowledge/README.md](../knowledge/README.md) → [README.md](../README.md) → [features.md](features.md) → [decisions.md](decisions.md) 的「里程碑」与 M5/M14/M15/M16/M17/M18/M19/M20 部分 |
| 前后端联调 / 二次开发 | [api.md](api.md) → [configuration.md](configuration.md) → [progress.md](progress.md) 的「验证」与「运行状态」 |
| 部署与运维 | [configuration.md](configuration.md) → [deployment-4c8g.md](deployment-4c8g.md)（或 [deployment-2c4g.md](deployment-2c4g.md)）→ [../deploy/monitoring/README.md](../deploy/monitoring/README.md) |
| 性能与压测 | [../bench/README.md](../bench/README.md) → [decisions.md](decisions.md) 中的 M5、M6、M15 |

## 文档索引

| 文档 | 内容 | 更新时机 |
|---|---|---|
| [features.md](features.md) | 页面清单、角色权限矩阵、前台/卖家/后台功能与交互说明 | 新增或调整页面/角色权限时 |
| [api.md](api.md) | 接口约定、分模块接口一览、订单状态机、缓存/库存/限流/优惠券/秒杀规则 | 新增或修改接口/业务规则时 |
| [configuration.md](configuration.md) | 环境要求、环境变量默认值、端口约定、Flyway 迁移列表 | 新增配置项或迁移脚本时 |
| [progress.md](progress.md) | 各阶段推进记录、验证结果、当前本地/云端运行状态 | 每个阶段完成后追加 |
| [decisions.md](decisions.md) | 关键技术与产品决策、方案取舍、问题复盘、里程碑总表 | 做出重要决策或修复疑难问题时 |
| [demo-images.md](demo-images.md) | 演示商品图来源、尺寸规范与商品映射 | 增删演示图片时 |
| [deployment-4c8g.md](deployment-4c8g.md) | 4C8G 云服务器部署结构、JVM/中间件参数、安全与压测建议、实际部署记录 | 云端部署方式变化时 |
| [deployment-2c4g.md](deployment-2c4g.md) | 2C4G 低配部署方案与参数取舍 | 低配部署方案变化时 |

相关文档：
- [../README.md](../README.md)：项目介绍、技术栈、核心设计、本地启动与演示账号
- [../bench/README.md](../bench/README.md)：k6 压测脚本、本机与云端基线、瓶颈分析
- [../deploy/monitoring/README.md](../deploy/monitoring/README.md)：Prometheus + Grafana 本地监控栈

## 文档约定

- **README 保持精简**：只保留项目介绍、核心功能、技术栈、核心设计、目录结构、本地启动、演示账号和文档导航。
- **功能/API/配置与代码同步**：涉及页面、接口、环境变量、数据库迁移的改动，必须同步更新对应文档。
- **进度与决策分开放**：`progress.md` 记录“做了什么、怎么验证、当前状态”；`decisions.md` 记录“为什么这样做、有哪些取舍”。
- **敏感信息不入库**：真实密码、密钥、服务器凭据只放在部署环境文件或本机环境变量中，文档只写占位符或本地开发默认值。
- **时间与阶段标注**：阶段性记录使用 `YYYY-MM-DD` 或里程碑编号（M1–M20）标注，便于回溯。
