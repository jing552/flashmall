import { readFileSync } from 'node:fs'
import { expect, test, type Page } from '@playwright/test'
import { api, applyBrowserSession, getAdminLogin, login, type AuthResult } from './support'

async function createSeller(): Promise<{ seller: AuthResult; shopId: number; username: string }> {
  const admin = await getAdminLogin()
  const suffix = `${Date.now().toString(36)}${Math.floor(Math.random() * 1000)}`
  const username = `e2e_ops_${suffix}`
  await api('POST', '/api/admin/sellers', admin.accessToken, {
    username,
    password: 'pass1234',
    nickname: 'E2E运营卖家',
    shopName: `E2E运营店铺-${suffix}`,
    description: 'E2E 运营测试店铺',
  })
  const seller = await login(username, 'pass1234')
  const settings = await api<{ shopId: number }>('GET', '/api/seller/shop', seller.accessToken)
  return { seller, shopId: settings.shopId, username }
}

async function createSellerProduct(
  token: string,
  categoryId: number,
  name: string,
  stock = 30,
): Promise<{ id: number; skuId: number }> {
  const created = await api<{ id: number }>('POST', '/api/seller/products', token, {
    categoryId,
    name,
    description: 'E2E 卖家运营测试商品',
    imageUrl: '/demo-products/keyboard.jpg',
    price: 99,
    stock,
  })
  await api('PATCH', `/api/seller/products/${created.id}/status`, token, { status: 'ON_SALE' })
  const detail = await api<{ skus: Array<{ id: number }> }>(
    'GET',
    `/api/seller/products/${created.id}`,
    token,
  )
  return { id: created.id, skuId: detail.skus[0].id }
}

async function expectMessage(page: Page, text: string) {
  await expect(page.locator('.el-message').filter({ hasText: text })).toBeVisible({ timeout: 10_000 })
}

test('卖家可维护店铺 Logo、简介、公告与库存预警阈值并展示到店铺主页', async ({ page }) => {
  const { seller, shopId } = await createSeller()
  await applyBrowserSession(page, seller)

  await page.goto('/seller/shop')
  await expect(page.locator('.admin-page-head')).toContainText('店铺设置')
  const nameInput = page
    .locator('.shop-settings-form .el-form-item')
    .filter({ hasText: '店铺名称' })
    .locator('input')
  await expect(nameInput).toBeDisabled()

  const description = 'E2E 更新后的店铺简介'
  const announcement = 'E2E 店铺公告：今日正常发货'
  await page.getByPlaceholder('介绍店铺主营品类与特色').fill(description)
  await page.getByPlaceholder('展示在店铺主页顶部的公告').fill(announcement)
  await page
    .locator('.shop-settings-form .el-form-item')
    .filter({ hasText: '库存预警阈值' })
    .locator('.el-input-number input')
    .fill('20')

  const fileInput = page.locator('input[type="file"]').first()
  await fileInput.setInputFiles({
    name: 'logo.png',
    mimeType: 'image/png',
    buffer: Buffer.from(
      'iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAusB9Y9ZQmcAAAAASUVORK5CYII=',
      'base64',
    ),
  })
  await expectMessage(page, '图片已上传')
  await expect(page.locator('.image-upload-preview img')).toBeVisible()

  await page.getByTestId('seller-shop-save').click()
  await expectMessage(page, '店铺设置已保存')

  const saved = await api<{
    logoUrl: string
    description: string
    announcement: string
    lowStockThreshold: number
  }>('GET', '/api/seller/shop', seller.accessToken)
  expect(saved.logoUrl).toMatch(/^\/api\/uploads\/images\//)
  expect(saved.description).toBe(description)
  expect(saved.announcement).toBe(announcement)
  expect(saved.lowStockThreshold).toBe(20)

  const publicShop = await api<{
    logoUrl: string
    description: string
    announcement: string
  }>('GET', `/api/shops/${shopId}`)
  expect(publicShop.logoUrl).toBe(saved.logoUrl)
  expect(publicShop.description).toBe(description)
  expect(publicShop.announcement).toBe(announcement)

  await page.goto(`/shops/${shopId}`)
  await expect(page.locator('.shop-hero-logo img')).toBeVisible()
  await expect(page.getByTestId('shop-announcement')).toContainText(announcement)
  await expect(page.locator('.shop-home-desc')).toContainText(description)
})

test('卖家可批量上下架、批量调库存、查看低库存标记并导出订单', async ({ page }) => {
  const admin = await getAdminLogin()
  const { seller } = await createSeller()
  const suffix = `${Date.now().toString(36)}${Math.floor(Math.random() * 1000)}`
  const categories = await api<Array<{ id: number; name: string }>>('GET', '/api/categories')
  const categoryId = categories[0].id
  const productAName = `E2E批量商品A-${suffix}`
  const productBName = `E2E批量商品B-${suffix}`
  const productA = await createSellerProduct(seller.accessToken, categoryId, productAName)
  const productB = await createSellerProduct(seller.accessToken, categoryId, productBName)

  await api('PUT', '/api/seller/shop', seller.accessToken, { lowStockThreshold: 20 })
  await applyBrowserSession(page, seller)
  await page.goto('/seller/products')
  await expect(page.locator('.admin-page-head')).toContainText('商品管理')
  const rows = page.locator('.el-table__body tbody tr')
  await expect(rows).toHaveCount(2, { timeout: 15_000 })

  await rows.nth(0).locator('.el-checkbox').click()
  await rows.nth(1).locator('.el-checkbox').click()
  await expect(page.getByTestId('seller-batch-off-shelf')).toBeEnabled()
  await page.getByTestId('seller-batch-off-shelf').click()
  await page.getByRole('button', { name: '确定' }).click()
  await expectMessage(page, '已下架 2 个商品')
  expect(
    (await api<{ status: string }>('GET', `/api/seller/products/${productA.id}`, seller.accessToken)).status,
  ).toBe('OFF_SHELF')
  expect(
    (await api<{ status: string }>('GET', `/api/seller/products/${productB.id}`, seller.accessToken)).status,
  ).toBe('OFF_SHELF')

  await expect(rows).toHaveCount(2)
  await rows.nth(0).locator('.el-checkbox').click()
  await rows.nth(1).locator('.el-checkbox').click()
  await page.getByTestId('seller-batch-stock').click()
  const stockDialog = page.locator('.el-dialog').filter({ hasText: '批量调整库存' })
  await expect(stockDialog).toBeVisible()
  await stockDialog.locator('.el-input-number input').fill('5')
  await page.getByTestId('seller-batch-stock-submit').click()
  await page.getByRole('button', { name: '确定' }).click()
  await expectMessage(page, '已处理 2 个商品')
  expect(
    (await api<{ stock: number }>('GET', `/api/seller/products/${productA.id}`, seller.accessToken)).stock,
  ).toBe(35)
  expect(
    (await api<{ stock: number }>('GET', `/api/seller/products/${productB.id}`, seller.accessToken)).stock,
  ).toBe(35)

  await api('PUT', `/api/seller/products/${productA.id}/skus/${productA.skuId}/inventory`, seller.accessToken, {
    stock: 3,
  })
  const notifications = await api<{ records: Array<{ type: string; content: string }> }>(
    'GET',
    '/api/notifications?page=1&size=20',
    seller.accessToken,
  )
  expect(
    notifications.records.some(
      (item) => item.type === 'LOW_STOCK' && item.content.includes(productAName) && item.content.includes('3 件'),
    ),
  ).toBeTruthy()

  await page.reload()
  await expect(page.getByTestId('low-stock-tag')).toBeVisible({ timeout: 15_000 })

  await page.goto('/seller/orders')
  const downloadPromise = page.waitForEvent('download')
  await page.getByTestId('seller-orders-export').click()
  await expectMessage(page, '订单已导出')
  const download = await downloadPromise
  expect(download.suggestedFilename()).toMatch(/\.csv$/)
  const filePath = await download.path()
  expect(filePath).toBeTruthy()
  const csv = readFileSync(filePath as string, 'utf8')
  expect(csv).toContain('发货单号,订单号,状态')

  // 管理后台不显示卖家批量操作按钮
  await applyBrowserSession(page, admin)
  await page.goto('/admin/products')
  await expect(page.getByTestId('seller-batch-stock')).toHaveCount(0)
})

test('卖家可维护本店常用拒绝原因并在拒绝弹窗中选择', async ({ page }) => {
  const { seller } = await createSeller()
  await applyBrowserSession(page, seller)
  await page.goto('/seller/returns')
  await expect(page.locator('.admin-page-head')).toContainText('退货管理')

  await page.getByTestId('seller-reject-templates-btn').click()
  const dialog = page.locator('.el-dialog').filter({ hasText: '常用拒绝原因管理' })
  await expect(dialog).toBeVisible()
  await dialog.getByTestId('seller-reject-template-input').fill('商品已拆封影响二次销售')
  await dialog.getByTestId('seller-reject-template-add').click()
  await expectMessage(page, '常用拒绝原因已添加')
  await expect(dialog).toContainText('商品已拆封影响二次销售')

  const templates = await api<Array<{ id: number; content: string }>>(
    'GET',
    '/api/seller/return-reject-templates',
    seller.accessToken,
  )
  expect(templates.some((item) => item.content === '商品已拆封影响二次销售')).toBeTruthy()

  await dialog.locator('.el-dialog__headerbtn').click()
  await page.getByTestId('seller-reject-templates-btn').click()
  const reopened = page.locator('.el-dialog').filter({ hasText: '常用拒绝原因管理' })
  await reopened.locator('.template-row', { hasText: '商品已拆封影响二次销售' }).getByRole('button', { name: '删除' }).click()
  await page.getByRole('button', { name: '确定' }).click()
  await expectMessage(page, '常用拒绝原因已删除')
  const after = await api<Array<{ content: string }>>(
    'GET',
    '/api/seller/return-reject-templates',
    seller.accessToken,
  )
  expect(after.some((item) => item.content === '商品已拆封影响二次销售')).toBeFalsy()
})
