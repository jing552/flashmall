import { expect, test } from '@playwright/test'
import { api, applyBrowserSession, getAdminLogin, registerBuyer } from './support'

test('多规格商品列表点击加入购物车跳转详情页选择规格', async ({ page }) => {
  const admin = await getAdminLogin()
  const categories = await api<Array<{ id: number; name: string }>>('GET', '/api/categories')
  const suffix = `${Date.now().toString(36)}${Math.floor(Math.random() * 1000)}`
  const name = `E2E多规格跳转商品-${suffix}`
  const created = await api<{ id: number }>('POST', '/api/admin/products', admin.accessToken, {
    categoryId: categories[0].id,
    name,
    description: '多规格跳转测试商品',
    imageUrl: '/demo-products/keyboard.jpg',
    price: 199,
    stock: 20,
    skus: [
      {
        specs: [
          { name: '颜色', value: '黑色' },
          { name: '尺码', value: 'M' },
        ],
        price: 199,
        stock: 5,
        imageUrl: '',
      },
      {
        specs: [
          { name: '颜色', value: '黑色' },
          { name: '尺码', value: 'L' },
        ],
        price: 199,
        stock: 5,
        imageUrl: '',
      },
      {
        specs: [
          { name: '颜色', value: '白色' },
          { name: '尺码', value: 'M' },
        ],
        price: 209,
        stock: 5,
        imageUrl: '',
      },
      {
        specs: [
          { name: '颜色', value: '白色' },
          { name: '尺码', value: 'L' },
        ],
        price: 209,
        stock: 5,
        imageUrl: '',
      },
    ],
  })
  await api('PATCH', `/api/admin/products/${created.id}/status`, admin.accessToken, {
    status: 'ON_SALE',
  })

  const buyer = await registerBuyer('多规格跳转E2E买家')
  await applyBrowserSession(page, buyer.login)
  await page.goto(`/search?keyword=${encodeURIComponent(name)}`)
  const card = page.locator('.product-card', { hasText: name })
  await expect(card).toBeVisible({ timeout: 15_000 })

  await card.getByRole('button', { name: '加入购物车' }).click()
  await expect(page).toHaveURL(new RegExp(`/products/${created.id}$`))
  await expect(page.locator('.spec-selector')).toBeVisible()
  await expect(page.locator('.spec-group').filter({ hasText: '颜色' })).toContainText('黑色')

  await page
    .locator('.spec-group')
    .filter({ hasText: '颜色' })
    .getByRole('button', { name: '白色' })
    .click()
  await page
    .locator('.spec-group')
    .filter({ hasText: '尺码' })
    .getByRole('button', { name: 'L' })
    .click()
  await page.locator('.detail-actions').getByRole('button', { name: '加入购物车' }).click()
  await expect(page.locator('.el-message').filter({ hasText: '已将 1 件' })).toBeVisible()

  const cart = await api<{
    items: Array<{ productId: number; skuName: string; quantity: number }>
  }>('GET', '/api/cart', buyer.login.accessToken)
  const item = cart.items.find((entry) => entry.productId === created.id)
  expect(item).toBeTruthy()
  expect(item!.skuName).toContain('白色')
  expect(item!.skuName).toContain('L')
})
