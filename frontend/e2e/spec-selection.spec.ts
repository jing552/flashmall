import { expect, test, type Page } from '@playwright/test'
import { api, applyBrowserSession, getAdminLogin, registerBuyer } from './support'

function specGroup(page: Page, label: string) {
  return page.locator('.spec-group').filter({
    has: page.locator('.spec-label', { hasText: label }),
  })
}

test('选择单个规格不会自动改动其他规格', async ({ page }) => {
  const admin = await getAdminLogin()
  const categories = await api<Array<{ id: number; name: string }>>('GET', '/api/categories')
  const suffix = `${Date.now().toString(36)}${Math.floor(Math.random() * 1000)}`
  const name = `E2E规格联动测试-${suffix}`
  const created = await api<{ id: number }>('POST', '/api/admin/products', admin.accessToken, {
    categoryId: categories[0].id,
    name,
    description: '规格联动测试商品',
    imageUrl: '/demo-products/keyboard.jpg',
    price: 3299,
    stock: 30,
    skus: [
      {
        specs: [
          { name: 'CPU', value: '酷睿 i5-12400' },
          { name: '显卡', value: '集成显卡' },
          { name: '内存', value: '16GB' },
          { name: '存储', value: '512GB' },
          { name: '颜色', value: '黑色' },
        ],
        price: 3299,
        stock: 10,
        imageUrl: '',
      },
      {
        specs: [
          { name: 'CPU', value: '酷睿 i5-12400' },
          { name: '显卡', value: '集成显卡' },
          { name: '内存', value: '16GB' },
          { name: '存储', value: '1TB' },
          { name: '颜色', value: '黑色' },
        ],
        price: 3499,
        stock: 10,
        imageUrl: '',
      },
      {
        specs: [
          { name: 'CPU', value: '酷睿 i7-12700' },
          { name: '显卡', value: '集成显卡' },
          { name: '内存', value: '16GB' },
          { name: '存储', value: '1TB' },
          { name: '颜色', value: '黑色' },
        ],
        price: 3999,
        stock: 8,
        imageUrl: '',
      },
      {
        specs: [
          { name: 'CPU', value: '酷睿 i7-12700' },
          { name: '显卡', value: 'GTX 1650 4G' },
          { name: '内存', value: '32GB' },
          { name: '存储', value: '1TB' },
          { name: '颜色', value: '黑色' },
        ],
        price: 4999,
        stock: 4,
        imageUrl: '',
      },
    ],
  })
  await api('PATCH', `/api/admin/products/${created.id}/status`, admin.accessToken, {
    status: 'ON_SALE',
  })

  const buyer = await registerBuyer('规格联动E2E买家')
  await applyBrowserSession(page, buyer.login)
  await page.goto(`/products/${created.id}`)

  const cpu = specGroup(page, 'CPU')
  const gpu = specGroup(page, '显卡')
  const memory = specGroup(page, '内存')
  const storage = specGroup(page, '存储')
  const actions = page.locator('.detail-actions')

  await expect(cpu.locator('.spec-option.active')).toHaveText('酷睿 i5-12400')
  await expect(memory.locator('.spec-option.active')).toHaveText('16GB')
  await expect(storage.locator('.spec-option.active')).toHaveText('512GB')

  // 选择当前组合下不存在的 CPU 时，只改 CPU，不自动改动其他规格
  await cpu.getByRole('button', { name: '酷睿 i7-12700' }).click()
  await expect(cpu.locator('.spec-option.active')).toHaveText('酷睿 i7-12700')
  await expect(gpu.locator('.spec-option.active')).toHaveText('集成显卡')
  await expect(memory.locator('.spec-option.active')).toHaveText('16GB')
  await expect(storage.locator('.spec-option.active')).toHaveText('512GB')
  await expect(page.locator('.detail-buy-row')).toContainText('当前规格组合暂时缺货')
  await expect(actions.getByRole('button', { name: '加入购物车' })).toBeDisabled()

  // 继续选择 1TB 存储后组合完整，恢复可购买
  await storage.getByRole('button', { name: '1TB' }).click()
  await expect(cpu.locator('.spec-option.active')).toHaveText('酷睿 i7-12700')
  await expect(gpu.locator('.spec-option.active')).toHaveText('集成显卡')
  await expect(memory.locator('.spec-option.active')).toHaveText('16GB')
  await expect(storage.locator('.spec-option.active')).toHaveText('1TB')
  await expect(actions.getByRole('button', { name: '加入购物车' })).toBeEnabled()
  await expect(page.locator('.detail-buy-row')).not.toContainText('当前规格组合暂时缺货')

  // 再选 32GB 内存时同样只改内存；随后选独立显卡组合完整
  await memory.getByRole('button', { name: '32GB' }).click()
  await expect(cpu.locator('.spec-option.active')).toHaveText('酷睿 i7-12700')
  await expect(gpu.locator('.spec-option.active')).toHaveText('集成显卡')
  await expect(memory.locator('.spec-option.active')).toHaveText('32GB')
  await expect(storage.locator('.spec-option.active')).toHaveText('1TB')
  await expect(page.locator('.detail-buy-row')).toContainText('当前规格组合暂时缺货')

  await gpu.getByRole('button', { name: 'GTX 1650 4G' }).click()
  await expect(gpu.locator('.spec-option.active')).toHaveText('GTX 1650 4G')
  await expect(page.locator('.detail-buy-row')).not.toContainText('当前规格组合暂时缺货')
  await expect(actions.getByRole('button', { name: '加入购物车' })).toBeEnabled()
})
