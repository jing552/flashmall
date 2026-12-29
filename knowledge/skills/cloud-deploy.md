# 技能：云端部署（IP + HTTP）

> 当前约定：云端 `http://47.115.218.199`，**保持 IP + HTTP**，不做域名/HTTPS。运行时功能改动（后端/前端/迁移）按本流程部署；纯文档改动不部署。

## 环境（不要写入真实密钥）

- SSH：`ssh -i C:\Users\19342\.ssh\id_ed25519 -o BatchMode=yes root@47.115.218.199`（私钥只在当前电脑，绝不入库）
- systemd 服务：`flashmall.service`；后端 jar：`/opt/flashmall/flashmall-app.jar`；环境变量：`/opt/flashmall/flashmall.env`；售后凭证目录：`/opt/flashmall/uploads`（`UPLOAD_DIR=/opt/flashmall/uploads`，`evidence/` 存图片）
- nginx SSE 注意：`/api/` 的默认 `proxy_read_timeout 15s` 会中断 AI 流式回答；必须在 `/etc/nginx/conf.d/flashmall.conf` 保留独立 `/api/ai/` location（`proxy_read_timeout 180s`、`proxy_send_timeout 180s`、`proxy_buffering off`、`proxy_cache off`、`gzip off`），修改后 `nginx -t && systemctl reload nginx`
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
4. 若包含孤儿预留对账、演示券或积分改动：启动约 60s 后检查云端 `/actuator/prometheus` 出现 `flashmall_reconcile_runs_total{result="success"}`（证明对账任务已执行）；核对 `/api/coupons` 活动券数量/字段；核对 Flyway 版本（M20 积分二期上线为 V17，同款券多张与兑换周期限次为 V18；店铺主页与销量档位无新迁移），用测试/买家账号验 `GET /api/points/overview`、签到/转盘、`GET /api/points/rewards`，以及管理员 `GET/PUT /api/admin/points/rules`、奖励创建与兑换发货、`POST /api/admin/points/adjust` 等接口且不泄露内部数据。若包含店铺主页/店铺列表改动：验 `GET /api/shops` 与 `GET /api/shops/{id}` 返回启用店铺 `id/name/description/productCount`（列表按在售数倒序，支持 `keyword`）且不泄露内部字段、`GET /api/products?shopId={id}&categoryId=&keyword=` 过滤在售商品、不存在店铺 404「店铺不存在」，静态资源与 `/shops`、`/shops/{id}` SPA 路由 200。若包含积分兑换同款券/限次/确认收货改动：核对 Flyway v18，用测试买家验证先积分兑换再领券中心仍可领取、同款券可持有多张、每日/每周限次 409 文案与后台奖励 `limitPeriod` 配置，以及实物 `SHIPPED → RECEIVED` 确认收货与后台 `RECEIVED` 筛选。若包含卖家订单面板/淘式父子订单（V19）：核对 Flyway v19 与 `order_sub_orders`/`order_items.sub_order_id` 历史订单回填；用跨店铺商品创建订单并支付，确认 `subOrders[]` 按店铺拆分且优惠分摊后金额合计与父订单一致；用卖家 A 登录 `GET /api/seller/orders` 应仅返回本店发货单（含 `subOrderNo/orderId/orderNo/status/receiver*/ownAmount`，无其他店铺商品/金额），`/stats` 正确；卖家 B 尝试 `POST /api/seller/orders/{A子单}/ship` 返回 404，卖家 A 发货成功且买家详情父订单在仅 A 发货时仍为 `PAID`（部分发货），买家 `POST /api/orders/{orderId}/sub-orders/{A子单}/confirm` 后 A 子单 `COMPLETED` 而父订单仍 `PAID`；卖家 B 发货后父订单变 `SHIPPED`；买家确认 B 子单后父订单变 `COMPLETED`；管理员 `POST /api/admin/orders/{id}/ship` 返回 403「商城订单由卖家负责发货，管理员仅管理积分兑换奖品发货」；买家/管理员访问 `/api/seller/orders` 403；管理员积分兑换奖品发货 `POST /api/admin/points/redemptions/{id}/ship` 仍可用；历史已支付/已发货/已完成订单经 V19 回填后在卖家订单页可见；静态资源与 `/seller/orders`、`/admin/orders`、`/orders`、`/orders/{id}` SPA 路由 200；顶部导航不再显示「店铺」入口但 `/shops` 仍可访问。若同时包含按店铺选券：用新买家领取可用券，调用 `POST /api/coupons/checkout/preview` 与 `POST /api/orders` 传 `shopCoupons[{shopId, userCouponIds[]}]`，验 `shopGroups[]` 每店独立金额、优惠券仅写入所选用途店铺子单（另一店子单优惠为 0）、同一张券跨店返回 400「同一张优惠券不能同时用于多个店铺订单，请重新选择」，以及多店订单使用旧 `selectedUserCouponIds` 返回 400「多店铺订单请按店铺分别选择优惠券」、结算页每个店铺渲染独立优惠券面板。若包含退货退款（V20）：核对 Flyway v20 及 `order_returns`/`refunded_amount`/`refunded_quantity` 字段；用新买家下单（带可用券）支付 → 卖家发货 → 未发货/超可退数量申请 409、待审核撤销释放可退数量、卖家拒绝、部分数量退货完整流程，验证退款按商品实付（扣除子单优惠分摊、退完尾差校准累计=实付）、库存回补/Redis、销量回退、按累计退款比例扣回购物积分（`ORDER_REFUND`）且优惠券不返还；跨店卖家 404、买家/管理员访问 `/api/seller/returns` 403、管理员 `GET /api/admin/returns` 只读且无处理入口，订单视图 `refundedAmount/refundedQuantity/returnableQuantity` 正确；静态资源与 `/seller/returns`、`/admin/returns`、`/orders?section=returns` SPA 路由 200。若包含售后与工程优化（V21–V22）：核对 Flyway v22，云端创建 `/opt/flashmall/uploads/evidence` 且 `/opt/flashmall/flashmall.env` 配置 `UPLOAD_DIR=/opt/flashmall/uploads`（否则 default `./uploads` 相对 systemd 工作目录）；用新买家验证 `GET /api/returns/reasons` 默认 6 个原因、管理员 `POST/PUT /api/admin/return-reasons` 新增并停用后公开列表不可见；卖家 `PUT /api/seller/shop` 保存 `returnAddress`；上传 `POST /api/uploads/returns`（multipart `file`）返回 `/api/uploads/evidence/...` 且 GET 公开 200；未发货订单支付后申请 `REFUND_ONLY`（带凭证）→ 对仅退款单调用 ship 返回 409 → 卖家 `approve` 直接 `COMPLETED`、子单/父订单 `CANCELLED`（`cancelReason=订单商品已全部退款`）、库存/销量/积分复原、对已全额退款子单发货返回 409；已发货订单申请 `RETURN_REFUND` 快照退货地址、卖家拒绝后撤销 409；`GET /api/seller/orders/stats` 含 `refundAmount/refundRate` 且净销售额扣除退款；管理员 `GET /api/admin/returns?shopId=&keyword=` 店铺筛选、详情含 `returnType/evidenceImages`；买家售后通知 `link=/orders?section=returns` 且 `RETURN_APPLIED` 通知卖家；管理员访问 `/api/returns` 与 `POST /api/seller/returns/{id}/reject` 403；看板 `refundTrend` 7 天、`totalRefundAmount/todayRefundAmount/returnRate` 正确；`/actuator/prometheus` 含 `flashmall_order_outbox_total{result="sent"}` 且 >0、`flashmall_returns_events_total`；53 商品/6 活动券/8 店铺不变；静态资源与 `/seller/returns`、`/admin/returns`、`/orders?section=returns` SPA 路由 200。若包含正向物流/自动确认收货/找回密码（V23）：核对 Flyway v23；用新买家验证 `POST /api/auth/password-reset/sms-code` 未注册手机号 404、已注册返回演示码，`POST /api/auth/password-reset` 错误码/同旧密码 400、重置成功后旧密码登录 401/新密码登录 200/验证码复用 400；用卖家发货 `POST /api/seller/orders/{id}/ship` 缺少物流公司/单号返回 400，传 `{logisticsCompany, logisticsNo}` 成功并核对卖家列表、买家订单详情、管理员订单详情返回物流字段且买家 `ORDER_SHIPPED` 通知含物流，省略 body 重复发货幂等并保留物流；自动确认收货可在云端将冒烟子单 `shipped_at` 调至 8 天前后等待应用启动 60 秒后首轮任务日志出现 `Auto confirmed` 并核对订单/子单 `COMPLETED`、`ORDER_COMPLETED` 通知与物流保留（或仅核对集成测试与任务无报错）；53 商品/6 活动券/8 店铺不变，静态资源与 `/forgot-password`、`/login`、`/seller/orders`、`/orders` SPA 路由 200。
5. 本地服务如被停掉，重新启动并确认本地 18080/5173 可用。

## 已知事项

- 本机 headless Edge 可能因安全策略无法访问公网 IP（`net::ERR_BLOCKED_BY_CLIENT`）；这不是站点故障，可用 Node fetch/curl 验证 API + 静态资源并如实汇报。
- 不修改云端 nginx 为 HTTPS/证书，除非用户明确改变决策。
