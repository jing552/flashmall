# 技能：数据库迁移

## 基本规则

- 目录：`backend/flashmall-app/src/main/resources/db/migration/`；文件命名 `V<下一个数字>__<snake_case>.sql`（当前最新 V15，下一版 V16）。
- **不修改已应用迁移**；迁移必须是前向兼容：本地已有数据、云端已有数据、Testcontainers 空库都要能执行。
- MySQL 8 语法；字符集 `utf8mb4`；金额 `DECIMAL(10,2)`（订单/支付汇总可用 12,2）；时间 `DATETIME(3)`。
- 新加非空列、唯一约束、外键前先处理历史数据：
  1. 加可空列/带默认值 → 回填/迁移 → 再去掉默认/收紧非空或添加唯一/外键。
  2. 历史无对应数据时允许可空（参考 V13 `users.phone`）。
  3. 新业务默认值回填参考 V12 给每个商品插默认 SKU、给历史购物车/订单/秒杀回填 `sku_id`。
- 考虑旧数据与新状态兼容（旧订单没有新字段、旧客户端不传新参数）；不要删除历史列/历史引用。
- 大表/外键/唯一键注意重复值与执行失败风险；纯数据修复用 `INSERT ... SELECT ... WHERE NOT EXISTS` 等幂等写法。

## 流程

1. 在实体/Mapper/Service 支持新结构前后成对修改；先写迁移，再写业务。
2. 添加集成测试覆盖迁移后场景（Testcontainers 自动执行全部 Flyway）。
3. 本地启动新后端，确认 Flyway 自动执行成功；`GET /api/health` 正常。
4. 自测真实数据/旧接口（例如旧账号登录、旧订单查询、旧商品详情）。
5. 同步 `docs/configuration.md` 迁移表、`docs/progress.md`、`docs/decisions.md`（重大变更）与知识库数据规格。
6. 部署云端时确认日志 `Successfully applied N migration(s) ... now at version vXX`，然后跑云端冒烟。

## 本地 SQL 辅助

```powershell
# 本地 MySQL 容器（Docker Desktop 运行）
docker exec flashmall-mysql mysql -uflashmall -pflashmall flashmall -e "SELECT VERSION(); SHOW TABLES;"
docker exec flashmall-mysql mysql -uflashmall -pflashmall flashmall -N -e "SELECT COUNT(*) FROM flyway_schema_history WHERE success=1;"
```

PowerShell 控制台可能出现中文乱码，查询带中文结果时写 UTF-8 文件再读，或通过 API 验证。
