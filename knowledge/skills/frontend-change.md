# 技能：前端改动

## 目录与模式

- `frontend/src/api/*.ts`：接口函数与 payload 类型（如 `auth.ts`、`cart.ts`、`admin.ts`、`seckill.ts`）。
- `frontend/src/types/index.ts`：全局共享 View/DTO 类型。
- `frontend/src/stores/*.ts`：Pinia 状态（`auth` 登录态、`cart` 购物车、`chat`、`notifications`）。
- `frontend/src/views/**`：页面（买家/账号/卖家/管理员共用部分后台页）；`components/` 复用组件；`layouts/` 店铺/后台布局；`router/index.ts` 路由与守卫。
- `frontend/src/utils/*`：格式化、会话存储、确认框、搜索历史等。

## 开发步骤

1. 先读相关页面 + `api` + `types` + store，确认数据流（接口返回字段、缓存、路由 query）。
2. API 类型与后端 DTO/VO 对齐（可选/旧字段用 `?`；注意时间字符串、金额 number、null/缺省）。
3. 修改页面：
   - 表单 `el-form` 规则与后端校验一致，提交/加载用 loading/disabled 防重复。
   - 接口错误统一 `getErrorMessage(error, fallback)` 并用 `ElMessage` 提示；成功空态/加载态/骨架/错误重试齐全。
   - 买家页面不展示精确库存/销量/搜索次数/秒杀总量已抢/券发行已领等内部数字；文案自然带“请”。
   - 规格/SKU、结算、订单展示规格文案；保持路由 query 兼容（如 `productIds` 已换 `skuIds`，`productId+skuId` 购买）。
   - 响应式：390px 无页面级横向滚动；长文本/表格用 `min-width:0`、截断或容器滚动。
4. 路由/守卫/角色：
   - 管理员仅管理后台 + 商城浏览；卖家后台仅 `SELLER`；不要放开越权入口。
5. 构建与检查：
   - `cd frontend && pnpm build`（vue-tsc + vite）必须通过。
   - 运行本地 `pnpm dev --host 127.0.0.1`（5173）查看实际页面；改动复杂时跑浏览器流程与窄屏检查。
   - 不要直接修改 `frontend/dist`（由构建生成）；不要提交 `dist/node_modules`。

## 前端检查清单

- [ ] 类型检查/构建通过，无控制台错误/异常/4xx-5xx
- [ ] 正常/异常/空/加载/禁用状态完整
- [ ] 角色入口与权限一致
- [ ] 买家数据边界与文案规范
- [ ] 旧本地缓存（localStorage 用户信息等）兼容（新字段可选）
- [ ] 390px 页面无横向溢出；关键按钮可点/防重复
