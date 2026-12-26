import { expect, test } from '@playwright/test'
import { applyBrowserSession, seedCouponScenario } from './support'

test('买家结算页可叠加多张券、不可叠加券独占，并逐张展示到订单详情与列表', async ({ page }) => {
  const scenario = await seedCouponScenario()
  await applyBrowserSession(page, scenario.buyerLogin)

  await page.goto(
    `/checkout?productId=${scenario.product.id}&skuId=${scenario.product.skuId}&quantity=1`,
  )
  const options = page.locator('.coupon-option')
  await expect(options).toHaveCount(4, { timeout: 20_000 })

  // 初始默认选中最优单券（不可叠加独占券 -20）
  await expect(page.locator('.coupon-option.active')).toContainText(scenario.names.exclusive)
  await expect(page.locator('.summary-applied-row')).toHaveCount(1)
  await expect(page.locator('.summary-applied-row')).toContainText('-¥20.00')
  await expect(page.locator('.coupon-option.active')).toContainText('不可叠加')
  await expect(page.locator('.coupon-option', { hasText: scenario.names.category })).toContainText('可叠加')

  // 取消独占券 → 不使用优惠券
  await page.locator('.coupon-option', { hasText: scenario.names.exclusive }).click()
  await expect(page.locator('.summary-applied-row')).toHaveCount(0)

  // 选择两张可叠加券：全场 -10 + 分类 -5
  await page.locator('.coupon-option', { hasText: scenario.names.global }).click()
  await expect(page.locator('.summary-applied-row')).toHaveCount(1)
  await page.locator('.coupon-option', { hasText: scenario.names.category }).click()
  await expect(page.locator('.summary-applied-row')).toHaveCount(2)
  await expect(page.locator('.summary-applied-row').nth(0)).toContainText(scenario.names.global)
  await expect(page.locator('.summary-applied-row').nth(0)).toContainText('-¥10.00')
  await expect(page.locator('.summary-applied-row').nth(1)).toContainText(scenario.names.category)
  await expect(page.locator('.summary-applied-row').nth(1)).toContainText('-¥5.00')
  const expectedTotal = `¥${(scenario.product.price - 15).toFixed(2)}`
  await expect(page.locator('.total-price')).toHaveText(expectedTotal)

  // 点击不可叠加券 → 替换掉两张可叠加券
  await page.locator('.coupon-option', { hasText: scenario.names.exclusive }).click()
  await expect(page.locator('.summary-applied-row')).toHaveCount(1)
  await expect(page.locator('.summary-applied-row')).toContainText(scenario.names.exclusive)
  await expect(page.locator('.summary-applied-row')).toContainText('-¥20.00')

  // 重新选回两张可叠加券并提交订单
  await page.locator('.coupon-option', { hasText: scenario.names.global }).click()
  await expect(page.locator('.summary-applied-row')).toHaveCount(1)
  await expect(page.locator('.summary-applied-row')).toContainText(scenario.names.global)
  await page.locator('.coupon-option', { hasText: scenario.names.category }).click()
  await expect(page.locator('.summary-applied-row')).toHaveCount(2)

  await page.getByPlaceholder('请输入收货人姓名').fill('E2E收货人')
  await page.getByPlaceholder('请输入手机号或联系电话（6-20 位）').fill('13900001111')
  await page.getByPlaceholder('请输入省市区及详细地址').fill('上海市浦东新区E2E路 1 号')
  await page.locator('.submit-btn').click()
  await page.waitForURL(/\/orders\/\d+$/, { timeout: 25_000 })

  // 订单详情逐张展示券名与抵扣金额
  const orderCouponLines = page.locator('.coupon-discount-line')
  await expect(orderCouponLines).toHaveCount(2, { timeout: 15_000 })
  await expect(orderCouponLines.nth(0)).toContainText(scenario.names.global)
  await expect(orderCouponLines.nth(0)).toContainText('-¥10.00')
  await expect(orderCouponLines.nth(1)).toContainText(scenario.names.category)
  await expect(orderCouponLines.nth(1)).toContainText('-¥5.00')
  await expect(page.locator('.total-pay')).toContainText(expectedTotal)

  // 订单列表展示逐张券抵扣标签
  await page.goto('/orders')
  await expect(
    page.locator('.order-coupon-item', { hasText: scenario.names.global }),
  ).toHaveCount(1, { timeout: 15_000 })
  await expect(
    page.locator('.order-coupon-item', { hasText: scenario.names.category }),
  ).toHaveCount(1)
})

test('试算接口返回商品校验错误时展示原因并禁用提交', async ({ page }) => {
  const scenario = await seedCouponScenario()
  await applyBrowserSession(page, scenario.buyerLogin)
  await page.route('**/api/coupons/checkout/preview', (route) =>
    route.fulfill({
      status: 409,
      contentType: 'application/json',
      body: JSON.stringify({
        code: 40900,
        message: `「${scenario.product.name}」库存不足，请调整购买数量后再试`,
      }),
    }),
  )
  await page.goto(
    `/checkout?productId=${scenario.product.id}&skuId=${scenario.product.skuId}&quantity=1`,
  )
  await expect(page.locator('.coupon-preview-alert')).toContainText(
    `「${scenario.product.name}」库存不足，请调整购买数量后再试`,
    { timeout: 20_000 },
  )
  await expect(page.locator('.submit-btn')).toBeDisabled()

  await page.setViewportSize({ width: 390, height: 844 })
  const overflow = await page.evaluate(
    () => document.documentElement.scrollWidth - document.documentElement.clientWidth,
  )
  expect(overflow, '结算页 390px 不应出现页面级横向滚动').toBeLessThanOrEqual(1)
})
