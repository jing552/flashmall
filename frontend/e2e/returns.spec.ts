import { expect, test } from '@playwright/test'
import {
  API_BASE,
  api,
  getAdminLogin,
  login,
  registerBuyer,
} from './support'

async function switchSession(
  page: import('@playwright/test').Page,
  auth: Awaited<ReturnType<typeof login>>,
) {
  await page.evaluate((session) => {
    localStorage.setItem('flashmall_access_token', session.accessToken)
    localStorage.setItem('flashmall_refresh_token', session.refreshToken)
    localStorage.setItem('flashmall_user', JSON.stringify(session.user))
  }, auth)
}

test('买家申请退货、卖家审核发货收货退款，管理员只读查看', async ({ page }) => {
  const admin = await getAdminLogin()
  const suffix = `${Date.now().toString(36)}${Math.floor(Math.random() * 1000)}`
  const categories = await api<Array<{ id: number; name: string }>>('GET', '/api/categories')
  const sellerUsername = `e2e_return_seller_${suffix}`
  const shopName = `E2E退货店铺-${suffix}`
  await api('POST', '/api/admin/sellers', admin.accessToken, {
    username: sellerUsername,
    password: 'pass1234',
    nickname: 'E2E退货掌柜',
    shopName,
    description: 'E2E 退货流程测试店铺',
  })
  const sellerLogin = await login(sellerUsername, 'pass1234')
  const productName = `E2E退货商品-${suffix}`
  const product = await api<{ id: number }>('POST', '/api/seller/products', sellerLogin.accessToken, {
    categoryId: categories[0].id,
    name: productName,
    description: 'E2E 退货流程测试商品',
    imageUrl: '/demo-products/keyboard.jpg',
    price: 66,
    stock: 5,
  })
  await api('PATCH', `/api/seller/products/${product.id}/status`, sellerLogin.accessToken, {
    status: 'ON_SALE',
  })
  const buyer = await registerBuyer('E2E退货买家')
  const orderResponse = await fetch(`${API_BASE}/api/orders`, {
    method: 'POST',
    headers: {
      Authorization: `Bearer ${buyer.login.accessToken}`,
      'Content-Type': 'application/json',
      'Idempotency-Key': `e2e-return-order-${suffix}`,
    },
    body: JSON.stringify({
      items: [{ productId: product.id, quantity: 1 }],
      receiverName: '退货买家收货人',
      receiverPhone: '13800138000',
      receiverAddress: '上海市浦东新区退货路 9 号',
    }),
  })
  const envelope = (await orderResponse.json()) as { code: number; data: { orderNo: string } }
  expect(envelope.code).toBe(0)
  const orderNo = envelope.data.orderNo
  let orderId = 0
  for (let i = 0; i < 100; i += 1) {
    const submission = await api<{ id?: number }>(
      'GET',
      `/api/orders/submissions/${orderNo}`,
      buyer.login.accessToken,
    )
    if (submission.id) {
      orderId = submission.id
      break
    }
    await new Promise((resolve) => setTimeout(resolve, 100))
  }
  expect(orderId).toBeGreaterThan(0)
  await api('POST', `/api/orders/${orderId}/pay`, buyer.login.accessToken)
  const orderDetail = await api<{ subOrders: Array<{ id: number }> }>(
    'GET',
    `/api/orders/${orderId}`,
    buyer.login.accessToken,
  )
  await api('POST', `/api/seller/orders/${orderDetail.subOrders[0].id}/ship`, sellerLogin.accessToken)

  // 买家在订单详情申请退货（先进入同源页面再写入会话，避免 init script 覆盖后续角色切换）
  await page.goto('/login')
  await switchSession(page, buyer.login)
  await page.goto(`/orders/${orderId}`)
  await page.getByRole('button', { name: '申请退货' }).click()
  await expect(page.locator('.el-dialog').filter({ hasText: '申请退货退款' })).toBeVisible()
  await page.getByPlaceholder('选填，可补充商品问题描述').fill('收到商品有划痕，申请退货')
  await page.getByRole('button', { name: '提交申请' }).click()
  await expect(page.locator('.el-message').filter({ hasText: '退货申请已提交' })).toBeVisible({
    timeout: 10_000,
  })
  await expect(page.locator('.detail-item').filter({ hasText: productName })).toContainText(
    '退货处理中',
  )
  const myReturns = await api<{ records: Array<{ returnNo: string; refundAmount: number }> }>(
    'GET',
    '/api/returns?page=1&size=10',
    buyer.login.accessToken,
  )
  const returnNo = myReturns.records[0].returnNo
  expect(myReturns.records[0].refundAmount).toBe(66)

  // 卖家后台审核同意
  await switchSession(page, sellerLogin)
  await page.goto('/seller/returns')
  await expect(page.locator('.admin-page-head h2')).toHaveText('退货管理')
  const sellerRow = page.locator('.el-table__body tbody tr', { hasText: returnNo })
  await expect(sellerRow).toHaveCount(1, { timeout: 15_000 })
  await expect(sellerRow).toContainText(productName)
  await expect(sellerRow).toContainText('待审核')
  await sellerRow.getByRole('button', { name: '同意' }).click()
  await page.locator('.el-message-box').getByRole('button', { name: '确定' }).click()
  await expect(page.locator('.el-message').filter({ hasText: '已同意退货申请' })).toBeVisible()
  await expect(page.locator('.el-table__body tbody tr', { hasText: returnNo })).toContainText(
    '待买家退货',
    { timeout: 10_000 },
  )

  // 买家填写退货物流
  await switchSession(page, buyer.login)
  await page.goto('/orders?section=returns')
  const buyerReturnCard = page.locator('.return-card', { hasText: returnNo })
  await expect(buyerReturnCard).toBeVisible({ timeout: 15_000 })
  await expect(buyerReturnCard).toContainText('待买家退货')
  await buyerReturnCard.getByRole('button', { name: '填写退货物流' }).click()
  const shipDialog = page.locator('.el-dialog').filter({ hasText: '填写退货物流' })
  await shipDialog.getByPlaceholder('请输入退货物流单号').fill(`SF${suffix}`)
  await shipDialog.getByRole('button', { name: '提交' }).click()
  await expect(page.locator('.el-message').filter({ hasText: '退货物流已填写' })).toBeVisible()
  await expect(page.locator('.return-card', { hasText: returnNo })).toContainText('待商家收货', {
    timeout: 10_000,
  })
  await expect(page.locator('.return-card', { hasText: returnNo })).toContainText(`顺丰速运 SF${suffix}`)

  // 卖家确认收货并退款
  await switchSession(page, sellerLogin)
  await page.goto('/seller/returns')
  const returningRow = page.locator('.el-table__body tbody tr', { hasText: returnNo })
  await expect(returningRow).toContainText('待商家收货', { timeout: 15_000 })
  await returningRow.getByRole('button', { name: '确认收货退款' }).click()
  await page.locator('.el-message-box').getByRole('button', { name: '确定' }).click()
  await expect(page.locator('.el-message').filter({ hasText: '退款已完成' })).toBeVisible()
  await expect(page.locator('.el-table__body tbody tr', { hasText: returnNo })).toContainText('已完成', {
    timeout: 10_000,
  })

  // 买家查看退款结果与订单已退款标记
  await switchSession(page, buyer.login)
  await page.goto('/orders?section=returns')
  const doneCard = page.locator('.return-card', { hasText: returnNo })
  await expect(doneCard).toContainText('已完成', { timeout: 15_000 })
  await expect(doneCard).toContainText('已原路退回')
  await expect(doneCard).toContainText('¥66.00')
  await page.goto(`/orders/${orderId}`)
  await expect(page.locator('.detail-item').filter({ hasText: productName })).toContainText('已退 1 件')
  await expect(page.locator('.info-card').filter({ hasText: '订单信息' })).toContainText('已退款')
  await expect(page.locator('.info-card').filter({ hasText: '订单信息' })).toContainText('¥66.00')

  // 管理员后台只读查看
  await switchSession(page, admin)
  await page.goto('/admin/returns')
  await expect(page.locator('.admin-page-head h2')).toHaveText('退货管理')
  await expect(page.locator('.admin-readonly-notice')).toContainText('只读视图')
  const adminRow = page.locator('.el-table__body tbody tr', { hasText: returnNo })
  await expect(adminRow).toHaveCount(1, { timeout: 15_000 })
  await expect(adminRow).toContainText(shopName)
  await expect(adminRow).toContainText('已完成')
  await expect(adminRow.getByRole('button', { name: '同意' })).toHaveCount(0)
  await expect(adminRow.getByRole('button', { name: '确认收货退款' })).toHaveCount(0)
})
