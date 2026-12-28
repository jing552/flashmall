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

  // 店内搜索与分类/关键词筛选、重置
  const shopToolbar = page.locator('.shop-toolbar')
  const shopSearch = page.getByPlaceholder('搜索店内商品')
  await shopSearch.fill(scenario.product.name)
  await shopToolbar.getByRole('button', { name: '查询' }).click()
  await expect(page.locator('.product-card', { hasText: scenario.product.name })).toBeVisible()
  await shopSearch.fill(`不存在的店内商品-${Date.now()}`)
  await shopToolbar.getByRole('button', { name: '查询' }).click()
  await expect(page.locator('.state-card.empty-state')).toContainText('没有找到符合条件的商品')
  await page.getByRole('button', { name: '重置筛选' }).click()
  await expect(page.locator('.product-card', { hasText: scenario.product.name })).toBeVisible()

  // 店铺列表入口与搜索
  await page.goto('/shops')
  await expect(page.getByPlaceholder('搜索店铺名称或简介')).toBeVisible()
  const shopListCard = page.locator('.shop-list-card', { hasText: shop.name })
  await expect(shopListCard).toBeVisible({ timeout: 15_000 })
  await expect(shopListCard).toContainText('件在售商品')
  await page.locator('.shop-list-card', { hasText: shop.name }).click()
  await page.waitForURL(new RegExp(`/shops/${detail.shopId}$`))
  await expect(page.locator('.shop-home-name')).toHaveText(shop.name)

  await page.goto('/sales-ranking')
  await expect(page.locator('.ranking-stock').first()).toBeVisible({ timeout: 15_000 })
  await expect(page.locator('.ranking-shop-link').first()).toBeVisible()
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
