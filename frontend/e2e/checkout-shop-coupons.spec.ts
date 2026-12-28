import { expect, test } from '@playwright/test'
import { api, applyBrowserSession, getAdminLogin, iso, login, registerBuyer } from './support'

function couponPayload(
  name: string,
  discountAmount: number,
) {
  return {
    name,
    thresholdAmount: 0,
    discountAmount,
    scopeType: 'ALL',
    scopeId: null,
    stackable: true,
    excludeSeckill: false,
    totalQuantity: 50,
    claimStart: iso(-2),
    claimEnd: iso(48),
    validStart: iso(-2),
    validEnd: iso(72),
    description: 'E2E 按店铺选券测试券',
  }
}

test('购物车多店铺商品按店铺独立选择优惠券并分别计入子单', async ({ page }) => {
  const admin = await getAdminLogin()
  const suffix = `${Date.now().toString(36)}${Math.floor(Math.random() * 1000)}`
  const categories = await api<Array<{ id: number; name: string }>>('GET', '/api/categories')

  async function createSellerShop(tag: string, productName: string, price: number) {
    const username = `e2e_cshop_${tag}_${suffix}`
    const shopName = `E2E多店券-${tag}-${suffix}`
    await api('POST', '/api/admin/sellers', admin.accessToken, {
      username,
      password: 'pass1234',
      nickname: `多店券${tag}`,
      shopName,
      description: 'E2E 多店铺选券测试店铺',
    })
    const seller = await login(username, 'pass1234')
    const product = await api<{ id: number }>('POST', '/api/seller/products', seller.accessToken, {
      categoryId: categories[0].id,
      name: productName,
      description: 'E2E 多店铺选券测试商品',
      imageUrl: '/demo-products/keyboard.jpg',
      price,
      stock: 5,
    })
    await api('PATCH', `/api/seller/products/${product.id}/status`, seller.accessToken, {
      status: 'ON_SALE',
    })
    const detail = await api<{
      id: number
      shopId: number
      shopName: string
      skus: Array<{ id: number; price: number }>
    }>('GET', `/api/products/${product.id}`)
    return {
      username,
      shopName,
      productId: detail.id,
      skuId: detail.skus[0].id,
      price: Number(detail.skus[0].price),
    }
  }

  const shopA = await createSellerShop('a', `E2E多店券商品A-${suffix}`, 60)
  const shopB = await createSellerShop('b', `E2E多店券商品B-${suffix}`, 50)
  const couponAName = `E2E店铺A券-${suffix}`
  const couponBName = `E2E店铺B券-${suffix}`
  const couponA = await api<{ id: number }>(
    'POST',
    '/api/admin/coupons',
    admin.accessToken,
    couponPayload(couponAName, 10),
  )
  const couponB = await api<{ id: number }>(
    'POST',
    '/api/admin/coupons',
    admin.accessToken,
    couponPayload(couponBName, 5),
  )

  const buyer = await registerBuyer('E2E多店券买家')
  await api('POST', `/api/coupons/${couponA.id}/claim`, buyer.login.accessToken)
  await api('POST', `/api/coupons/${couponB.id}/claim`, buyer.login.accessToken)
  await api('POST', '/api/cart/items', buyer.login.accessToken, {
    productId: shopA.productId,
    skuId: shopA.skuId,
    quantity: 1,
  })
  await api('POST', '/api/cart/items', buyer.login.accessToken, {
    productId: shopB.productId,
    skuId: shopB.skuId,
    quantity: 1,
  })

  await applyBrowserSession(page, buyer.login)
  await page.goto(`/checkout?skuIds=${shopA.skuId},${shopB.skuId}`)
  await expect(page.locator('.checkout-shop-head')).toHaveCount(2, { timeout: 20_000 })
  await expect(page.locator('.checkout-shop-head', { hasText: shopA.shopName })).toHaveCount(1)
  await expect(page.locator('.checkout-shop-head', { hasText: shopB.shopName })).toHaveCount(1)

  const cardA = page.locator('.coupon-card', { hasText: shopA.shopName })
  const cardB = page.locator('.coupon-card', { hasText: shopB.shopName })
  await expect(cardA).toHaveCount(1)
  await expect(cardB).toHaveCount(1)
  await expect(cardA.locator('.coupon-option.active')).toHaveCount(1, { timeout: 15_000 })
  await expect(cardB.locator('.coupon-option.active')).toHaveCount(1)

  // 清空两家店铺的自动选券，再分别选择不同优惠券
  await cardA.locator('.coupon-option', { hasText: '本店不使用优惠券' }).click()
  await expect(page.locator('.summary-applied-row')).toHaveCount(1)
  await cardB.locator('.coupon-option', { hasText: '本店不使用优惠券' }).click()
  await expect(page.locator('.summary-applied-row')).toHaveCount(0)

  await cardA.locator('.coupon-option', { hasText: couponAName }).click()
  await expect(cardA.locator('.coupon-option.active')).toContainText(couponAName)
  await expect(page.locator('.summary-applied-row')).toHaveCount(1)

  await cardB.locator('.coupon-option', { hasText: couponBName }).click()
  await expect(cardB.locator('.coupon-option.active')).toContainText(couponBName)
  await expect(page.locator('.summary-applied-row')).toHaveCount(2)
  await expect(page.locator('.summary-applied-row').filter({ hasText: shopA.shopName })).toContainText('-¥10.00')
  await expect(page.locator('.summary-applied-row').filter({ hasText: shopB.shopName })).toContainText('-¥5.00')
  await expect(page.locator('.total-price')).toHaveText('¥95.00')

  // 同一张券已被店铺 B 使用，不能在店铺 A 重复选择
  await cardA.locator('.coupon-option', { hasText: couponBName }).click()
  await expect(page.locator('.el-message').filter({ hasText: '每张券只能在一个店铺使用' })).toBeVisible()
  await expect(cardA.locator('.coupon-option.active')).toContainText(couponAName)
  await expect(page.locator('.summary-applied-row')).toHaveCount(2)

  await page.getByPlaceholder('请输入收货人姓名').fill('多店券收货人')
  await page.getByPlaceholder('请输入手机号或联系电话（6-20 位）').fill('13900002222')
  await page.getByPlaceholder('请输入省市区及详细地址').fill('上海市浦东新区多店路 2 号')
  await page.locator('.submit-btn').click()
  await page.waitForURL(/\/orders\/\d+$/, { timeout: 25_000 })

  const subOrders = page.locator('.detail-suborder')
  await expect(subOrders).toHaveCount(2, { timeout: 15_000 })
  await expect(subOrders.filter({ hasText: shopA.shopName })).toContainText('¥50.00')
  await expect(subOrders.filter({ hasText: shopB.shopName })).toContainText('¥45.00')
  await expect(page.locator('.total-pay')).toContainText('¥95.00')
})
