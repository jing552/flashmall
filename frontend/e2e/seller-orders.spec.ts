import { expect, test } from '@playwright/test'
import { API_BASE, api, applyBrowserSession, login, registerBuyer, seedCouponScenario } from './support'

test('卖家后台店铺订单支持查看买家收货信息并独立发货', async ({ page }) => {
  const scenario = await seedCouponScenario()
  const adminToken = scenario.adminLogin.accessToken
  const suffix = Date.now().toString(36)
  const sellerUsername = `e2e_order_seller_${suffix}`
  await api('POST', '/api/admin/sellers', adminToken, {
    username: sellerUsername,
    password: 'pass1234',
    nickname: 'E2E订单掌柜',
    shopName: `E2E订单店铺-${suffix}`,
    description: 'E2E 卖家订单发货测试店铺',
  })
  const sellerLogin = await login(sellerUsername, 'pass1234')
  const sellerToken = sellerLogin.accessToken
  const categories = await api<Array<{ id: number; name: string }>>('GET', '/api/categories')
  const productName = `E2E卖家订单商品-${suffix}`
  const product = await api<{ id: number }>('POST', '/api/seller/products', sellerToken, {
    categoryId: categories[0].id,
    name: productName,
    description: 'E2E 卖家订单测试商品',
    imageUrl: '/demo-products/keyboard.jpg',
    price: 66,
    stock: 10,
  })
  await api('PATCH', `/api/seller/products/${product.id}/status`, sellerToken, { status: 'ON_SALE' })

  const buyer = await registerBuyer('E2E订单买家')
  const orderResponse = await fetch(`${API_BASE}/api/orders`, {
    method: 'POST',
    headers: {
      Authorization: `Bearer ${buyer.login.accessToken}`,
      'Content-Type': 'application/json',
      'Idempotency-Key': `e2e-seller-order-${suffix}`,
    },
    body: JSON.stringify({
      items: [{ productId: product.id, quantity: 2 }],
      receiverName: '买家收货人',
      receiverPhone: '13800138000',
      receiverAddress: '上海市测试路 3 号',
    }),
  })
  const orderEnvelope = (await orderResponse.json()) as {
    code: number
    data: { orderNo: string }
  }
  expect(orderEnvelope.code).toBe(0)
  const orderNo = orderEnvelope.data.orderNo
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

  await applyBrowserSession(page, sellerLogin)
  await page.goto('/seller/orders')
  await expect(page.locator('.admin-page-head h2')).toHaveText('店铺订单')
  await expect(page.locator('.seller-orders-notice')).toContainText('各店铺独立发货')
  const statCards = page.locator('.seller-stat-card')
  await expect(statCards.filter({ hasText: '全部发货单' })).toContainText('1')
  await expect(statCards.filter({ hasText: '待发货订单' })).toContainText('1')
  await expect(statCards.filter({ hasText: '累计销售额' })).toContainText('¥132.00')
  await expect(statCards.filter({ hasText: '今日销售额' })).toContainText('¥132.00')

  const orderRow = page.locator('.el-table__body tbody tr', { hasText: orderNo })
  await expect(orderRow).toHaveCount(1, { timeout: 15_000 })
  await expect(orderRow).toContainText(productName)
  await expect(orderRow).toContainText('已支付')
  await expect(orderRow).toContainText('¥132.00')
  await expect(orderRow).toContainText('买家收货人')
  await expect(orderRow).toContainText('13800138000')
  await expect(orderRow).toContainText('上海市测试路 3 号')

  await page.getByPlaceholder('发货单号 / 订单号 / 本店商品名称').fill(productName)
  await page.getByRole('button', { name: '查询' }).click()
  await expect(page.locator('.el-table__body tbody tr', { hasText: orderNo })).toHaveCount(1)

  await page.locator('.el-table__body tbody tr', { hasText: orderNo }).getByRole('button', { name: '发货', exact: true }).click()
  const shipDialog = page.locator('.el-dialog').filter({ hasText: '订单发货' })
  await expect(shipDialog).toBeVisible()
  await shipDialog.getByPlaceholder('请输入物流公司，如：顺丰速运').fill('顺丰速运')
  await shipDialog.getByPlaceholder('请输入物流单号').fill(`SF${suffix}`)
  await shipDialog.getByRole('button', { name: '确认发货' }).click()
  await expect(page.locator('.el-message').filter({ hasText: '发货成功' })).toBeVisible()
  await expect(page.locator('.el-table__body tbody tr', { hasText: orderNo })).toContainText('已发货', {
    timeout: 10_000,
  })
  await expect(page.locator('.el-table__body tbody tr', { hasText: orderNo })).toContainText(
    `顺丰速运 SF${suffix}`,
  )
  await expect(statCards.filter({ hasText: '待发货订单' })).toContainText('0')
  await expect(statCards.filter({ hasText: '累计销售额' })).toContainText('¥132.00')

  const buyerOrder = await api<{
    status: string
    subOrders: Array<{
      status: string
      shippedAt?: string
      logisticsCompany?: string
      logisticsNo?: string
    }>
  }>('GET', `/api/orders/${orderId}`, buyer.login.accessToken)
  expect(buyerOrder.status).toBe('SHIPPED')
  expect(buyerOrder.subOrders[0].status).toBe('SHIPPED')
  expect(buyerOrder.subOrders[0].shippedAt).toBeTruthy()
  expect(buyerOrder.subOrders[0].logisticsCompany).toBe('顺丰速运')
  expect(buyerOrder.subOrders[0].logisticsNo).toBe(`SF${suffix}`)
})

test('管理员订单管理为只读视图且不提供商城订单发货按钮', async ({ page }) => {
  const scenario = await seedCouponScenario()
  await applyBrowserSession(page, scenario.adminLogin)
  await page.goto('/admin/orders')
  await expect(page.locator('.admin-page-head h2')).toHaveText('订单管理')
  await expect(page.locator('.admin-readonly-notice')).toContainText('只读视图')
  await expect(page.locator('.admin-readonly-notice')).toContainText('积分兑换奖品的发货')
  await expect(page.locator('.admin-table-card')).toBeVisible({ timeout: 15_000 })
  await expect(page.locator('.admin-table-card').getByRole('button', { name: '发货' })).toHaveCount(0)
  await expect(page.locator('.admin-table-card').getByRole('button', { name: '确认发货' })).toHaveCount(0)
})
