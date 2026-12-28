import { expect, test } from '@playwright/test'
import { API_BASE, api, applyBrowserSession, login, registerBuyer, seedCouponScenario } from './support'

test('卖家后台店铺订单只读视图展示本店订单与经营统计', async ({ page }) => {
  const scenario = await seedCouponScenario()
  const adminToken = scenario.adminLogin.accessToken
  const suffix = Date.now().toString(36)
  const sellerUsername = `e2e_order_seller_${suffix}`
  await api('POST', '/api/admin/sellers', adminToken, {
    username: sellerUsername,
    password: 'pass1234',
    nickname: 'E2E订单掌柜',
    shopName: `E2E订单店铺-${suffix}`,
    description: 'E2E 卖家订单只读面板测试店铺',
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
  await expect(page.locator('.seller-orders-notice')).toContainText('只读视图')
  const statCards = page.locator('.seller-stat-card')
  await expect(statCards.filter({ hasText: '全部订单' })).toContainText('1')
  await expect(statCards.filter({ hasText: '待发货订单' })).toContainText('1')
  await expect(statCards.filter({ hasText: '累计销售额' })).toContainText('¥132.00')
  await expect(statCards.filter({ hasText: '今日销售额' })).toContainText('¥132.00')

  const orderRow = page.locator('.el-table__body tbody tr', { hasText: orderNo })
  await expect(orderRow).toHaveCount(1, { timeout: 15_000 })
  await expect(orderRow).toContainText(productName)
  await expect(orderRow).toContainText('已支付')
  await expect(orderRow).toContainText('¥132.00')
  await expect(orderRow).not.toContainText('13800138000')
  await expect(orderRow).not.toContainText('上海市测试路 3 号')

  await page.getByPlaceholder('订单号 / 本店商品名称').fill(productName)
  await page.getByRole('button', { name: '查询' }).click()
  await expect(page.locator('.el-table__body tbody tr', { hasText: orderNo })).toHaveCount(1)
})
