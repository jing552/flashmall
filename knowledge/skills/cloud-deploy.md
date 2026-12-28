# 技能：云端部署（IP + HTTP）

> 当前约定：云端 `http://47.115.218.199`，**保持 IP + HTTP**，不做域名/HTTPS。运行时功能改动（后端/前端/迁移）按本流程部署；纯文档改动不部署。

## 环境（不要写入真实密钥）

- SSH：`ssh -i C:\Users\19342\.ssh\id_ed25519 -o BatchMode=yes root@47.115.218.199`（私钥只在当前电脑，绝不入库）
- systemd 服务：`flashmall.service`；后端 jar：`/opt/flashmall/flashmall-app.jar`；环境变量：`/opt/flashmall/flashmall.env`
- 静态站点目录：`/var/www/flashmall`；nginx 80：静态站点 + `/api`、`/ws`、`/actuator` 反代到 `127.0.0.1:18080`
- 后端健康检查（服务器本机）：`curl -s http://127.0.0.1:18080/api/health`
- 云端数据库/Redis/RabbitMQ 由服务器本地服务/容器承载；Flyway 随 jar 启动自动执行。

## 打包前检查

1. 后端全量测试通过（大改动必须）；前端 `pnpm build` 通过。
2. 本地服务如占用 jar，先停止 18080/5173 再打包，或直接使用刚构建且包含最新代码的 jar（确认时间戳/提交内容）。
3. 生成前端压缩包：`tar -czf <tmp>\flashmall-dist-<tag>.tar.gz -C D:\ProjectFile\flashmall\frontend\dist .`
4. 记录新前端入口 asset（`dist/index.html` 中的 `assets/index-*.js`）以便部署后核对。

## 部署步骤（PowerShell 本机 + SSH 远端）

```powershell
$tmp='C:\Users\19342\AppData\Local\Temp\opencode'
$jar='D:\ProjectFile\flashmall\backend\flashmall-app\target\flashmall-app-0.1.0-SNAPSHOT.jar'
$tar="$tmp\flashmall-dist-<tag>.tar.gz"

# 1. 上传
scp -i 'C:\Users\19342\.ssh\id_ed25519' -o BatchMode=yes "$tar" "$jar" root@47.115.218.199:/tmp/

# 2. 远端备份旧 jar、替换 jar、替换静态站点、重启并等健康检查（示例脚本，按 tag 调整文件名）
$script = @'
set -euo pipefail
ts=$(date +%Y%m%d%H%M%S)
cp -a /opt/flashmall/flashmall-app.jar /opt/flashmall/flashmall-app.jar.bak-$ts
mv /tmp/flashmall-app-0.1.0-SNAPSHOT.jar /opt/flashmall/flashmall-app.jar
chmod 644 /opt/flashmall/flashmall-app.jar
rm -rf /var/www/flashmall/*
tar -xzf /tmp/flashmall-dist-<tag>.tar.gz -C /var/www/flashmall
chmod -R u=rwX,go=rX /var/www/flashmall
systemctl restart flashmall
ok=0
for i in $(seq 1 45); do
  if curl -fsS http://127.0.0.1:18080/api/health >/dev/null 2>&1; then ok=1; break; fi
  sleep 1
done
if [ "$ok" != "1" ]; then
  echo "HEALTH_FAILED"
  journalctl -u flashmall -n 80 --no-pager | tail -80
  exit 1
fi
echo "RESTART_OK backup=$ts"
systemctl is-active flashmall
curl -s http://127.0.0.1:18080/api/health; echo
grep -o 'index-[A-Za-z0-9_-]*\.js' /var/www/flashmall/index.html | head -1
journalctl -u flashmall --no-pager -n 300 | grep -F version | tail -5 || true
'@
ssh -i 'C:\Users\19342\.ssh\id_ed25519' -o BatchMode=yes root@47.115.218.199 $script
```

- 如果 scp/ssh 在后台运行超时，等待完成通知；不要并发重复上传同名文件。
- 迁移日志确认：输出应出现 `Migrating schema ... to version "xx"` 与 `Successfully applied ... now at version vXX`（或当前版本已是 vXX）。
- 旧 jar 备份保留在 `/opt/flashmall/flashmall-app.jar.bak-<ts>`，可用于回滚（回滚还需注意迁移只前向兼容，通常不回退数据库）。

## 部署后验证（必做）

1. `GET /api/health` → `UP`；Systemd `active`；新入口 asset 与前端 `index.html` 一致且 `GET /assets/index-*.js` 200。
2. 关键接口冒烟（用 Node `fetch`/`Invoke-RestMethod`/`execute` 的 fetch 均可）：
   - 公开商品总数/重点商品规格数据没丢（当前 43 商品、机械键盘 4 SKU；除非本次需求有意改变）。
   - 本次功能相关 API：正常路径、错误提示、权限。
   - 旧账号/旧订单/旧购物车兼容抽样。
   - 前端 SPA 路由 `GET /register` 等返回 200（nginx history fallback）。
3. 记录云端证据（Flyway 版本、入口 asset、备份名、测试结果）到 `docs/progress.md` / `docs/decisions.md` / 知识库快照。
4. 若包含孤儿预留对账、演示券或积分改动：启动约 60s 后检查云端 `/actuator/prometheus` 出现 `flashmall_reconcile_runs_total{result="success"}`（证明对账任务已执行）；核对 `/api/coupons` 活动券数量/字段；核对 Flyway 版本（M20 积分二期上线为 V17，同款券多张与兑换周期限次为 V18；店铺主页与销量档位无新迁移），用测试/买家账号验 `GET /api/points/overview`、签到/转盘、`GET /api/points/rewards`，以及管理员 `GET/PUT /api/admin/points/rules`、奖励创建与兑换发货、`POST /api/admin/points/adjust` 等接口且不泄露内部数据。若包含店铺主页/店铺列表改动：验 `GET /api/shops` 与 `GET /api/shops/{id}` 返回启用店铺 `id/name/description/productCount`（列表按在售数倒序，支持 `keyword`）且不泄露内部字段、`GET /api/products?shopId={id}&categoryId=&keyword=` 过滤在售商品、不存在店铺 404「店铺不存在」，静态资源与 `/shops`、`/shops/{id}` SPA 路由 200。若包含积分兑换同款券/限次/确认收货改动：核对 Flyway v18，用测试买家验证先积分兑换再领券中心仍可领取、同款券可持有多张、每日/每周限次 409 文案与后台奖励 `limitPeriod` 配置，以及实物 `SHIPPED → RECEIVED` 确认收货与后台 `RECEIVED` 筛选。若包含卖家订单面板：用卖家账号验 `GET /api/seller/orders` 仅返回包含本店商品的订单/本店商品项且不返回买家收货信息、`/stats` 统计正确、买家/管理员访问 403，静态资源与 `/seller/orders` SPA 路由 200。
5. 本地服务如被停掉，重新启动并确认本地 18080/5173 可用。

## 已知事项

- 本机 headless Edge 可能因安全策略无法访问公网 IP（`net::ERR_BLOCKED_BY_CLIENT`）；这不是站点故障，可用 Node fetch/curl 验证 API + 静态资源并如实汇报。
- 不修改云端 nginx 为 HTTPS/证书，除非用户明确改变决策。
