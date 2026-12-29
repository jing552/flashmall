import { expect, test, type Page } from '@playwright/test'
import { api, applyBrowserSession, getAdminLogin, registerBuyer } from './support'

function specGroup(page: Page, label: string) {
  return page.locator('.spec-group').filter({
    has: page.locator('.spec-label', { hasText: label }),
  })
}

test('当前规格组合无法到达的选项不可点击', async ({ page }) => {
  const admin = await getAdminLogin()
  const categories = await api<Array<{ id: number; name: string }>>('GET', '/api/categories')
  const suffix = `${Date.now().toString(36)}${Math.floor(Math.random() * 1000)}`
  const name = `E2E规格禁用测试-${suffix}`
  const created = await api<{ id: number }>('POST', '/api/admin/products', admin.accessToken, {
    categoryId: categories[0].id,
    name,
    description: '规格禁用测试商品',
    imageUrl: '/demo-products/keyboard.jpg',
    price: 199,
    stock: 30,
    skus: [
      {
        specs: [
          { name: '版本', value: 'A版' },
          { name: '尺码', value: 'A码' },
          { name: '颜色', value: '白色' },
        ],
        price: 199,
        stock: 10,
        imageUrl: '',
      },
      {
        specs: [
          { name: '版本', value: 'A版' },
          { name: '尺码', value: 'B码' },
          { name: '颜色', value: '白色' },
        ],
        price: 209,
        stock: 10,
        imageUrl: '',
      },
      {
        specs: [
          { name: '版本', value: 'B版' },
          { name: '尺码', value: 'B码' },
          { name: '颜色', value: '黑色' },
        ],
        price: 299,
        stock: 10,
        imageUrl: '',
      },
    ],
  })
  await api('PATCH', `/api/admin/products/${created.id}/status`, admin.accessToken, {
    status: 'ON_SALE',
  })

  const buyer = await registerBuyer('规格禁用E2E买家')
  await applyBrowserSession(page, buyer.login)
  await page.goto(`/products/${created.id}`)

  const version = specGroup(page, '版本')
  const size = specGroup(page, '尺码')
  const color = specGroup(page, '颜色')
  const actions = page.locator('.detail-actions')

  await expect(version.locator('.spec-option.active')).toHaveText('A版')
  await expect(size.locator('.spec-option.active')).toHaveText('A码')
  await expect(color.locator('.spec-option.active')).toHaveText('白色')

  // 当前为 A版/A码/白色：B版与黑色都不能直接点，只有 B码 可以切换
  await expect(version.getByRole('button', { name: 'B版' })).toBeDisabled()
  await expect(color.getByRole('button', { name: '黑色' })).toBeDisabled()
  const sizeB = size.getByRole('button', { name: 'B码' })
  await expect(sizeB).toBeEnabled()

  // 点 B码 只改变尺码，其他规格保持 A版/白色
  await sizeB.click()
  await expect(version.locator('.spec-option.active')).toHaveText('A版')
  await expect(size.locator('.spec-option.active')).toHaveText('B码')
  await expect(color.locator('.spec-option.active')).toHaveText('白色')
  await expect(version.getByRole('button', { name: 'B版' })).toBeDisabled()
  await expect(color.getByRole('button', { name: '黑色' })).toBeDisabled()
  await expect(actions.getByRole('button', { name: '加入购物车' })).toBeEnabled()

  // 切回 A码 仍然只改变尺码
  await size.getByRole('button', { name: 'A码' }).click()
  await expect(version.locator('.spec-option.active')).toHaveText('A版')
  await expect(size.locator('.spec-option.active')).toHaveText('A码')
  await expect(color.locator('.spec-option.active')).toHaveText('白色')
})
