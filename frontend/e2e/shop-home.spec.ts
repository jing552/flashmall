import { expect, test } from '@playwright/test'
import { api, seedCouponScenario } from './support'

test('商品详情店铺入口进入独立店铺主页并展示该店铺在售商品', async ({ page }) => {
  const scenario = await seedCouponScenario()
  const detail = await api<{ id: number; shopId: number; shopName: string }>(
    'GET',
    `/api/products/${scenario.product.id}`,
  )
  expect(detail.shopId).toBeTruthy()
  const shop = await api<{ id: number; name: string; description: string }>(
    'GET',
    `/api/shops/${detail.shopId}`,
  )
  expect(shop.id).toBe(detail.shopId)
  expect(shop.name).toBe(detail.shopName)

  await page.goto(`/products/${scenario.product.id}`)
  const shopLink = page.locator('.detail-shop-link')
  await expect(shopLink).toBeVisible({ timeout: 15_000 })
  await expect(shopLink).toContainText(shop.name)
  await shopLink.click()
  await page.waitForURL(new RegExp(`/shops/${detail.shopId}$`))

  await expect(page.locator('.shop-home-name')).toHaveText(shop.name)
  await expect(page).toHaveTitle(/店铺主页/)
  await expect(page.locator('.shop-products-head')).toContainText('件在售商品')
  const productCard = page.locator('.product-card', { hasText: scenario.product.name })
  await expect(productCard).toBeVisible({ timeout: 15_000 })
  const tierLabel = productCard.locator('.stock-label')
  await expect(tierLabel).not.toHaveText('有货')
  await expect(tierLabel).toHaveText(/^(新品|已售 [1-9]\d*0\+)$/)

  await page.goto('/sales-ranking')
  await expect(page.locator('.ranking-stock').first()).toBeVisible({ timeout: 15_000 })
  const rankingLabels = await page.locator('.ranking-stock').allTextContents()
  expect(rankingLabels.length).toBeGreaterThan(0)
  expect(
    rankingLabels.every((label) => /^(新品|已售 [1-9]\d*0\+|暂时缺货)$/.test(label.trim())),
  ).toBe(true)

  const filtered = await api<{ total: number; records: Array<{ shopId: number }> }>(
    'GET',
    `/api/products?shopId=${detail.shopId}&page=1&size=12`,
  )
  expect(filtered.total).toBeGreaterThanOrEqual(1)
  expect(filtered.records.every((item) => item.shopId === detail.shopId)).toBe(true)

  await page.goto('/shops/99999999')
  await expect(page.locator('.state-card.error-state')).toContainText('店铺不存在', {
    timeout: 15_000,
  })
})
