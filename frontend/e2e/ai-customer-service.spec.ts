import { expect, test } from '@playwright/test'
import { api, applyBrowserSession, getAdminLogin, registerBuyer } from './support'

async function createOnSaleProduct(): Promise<number> {
  const admin = await getAdminLogin()
  const categories = await api<Array<{ id: number; name: string }>>('GET', '/api/categories')
  if (!categories.length) throw new Error('缺少商品分类，无法创建 AI 客服测试商品')
  const created = await api<{ id: number }>('POST', '/api/admin/products', admin.accessToken, {
    categoryId: categories[0].id,
    name: `E2E-AI客服商品-${Date.now().toString(36)}`,
    description: 'AI 客服 E2E 测试商品',
    imageUrl: '/demo-products/keyboard.jpg',
    price: 59,
    stock: 8,
  })
  await api('PATCH', `/api/admin/products/${created.id}/status`, admin.accessToken, {
    status: 'ON_SALE',
  })
  return created.id
}

test('游客与管理员不显示 AI 客服悬浮入口', async ({ page }) => {
  await page.goto('/')
  await expect(page.locator('.store-header')).toBeVisible()
  await expect(page.getByTestId('ai-widget')).toHaveCount(0)
  await expect(page.getByTestId('ai-fab')).toHaveCount(0)

  const admin = await getAdminLogin()
  await applyBrowserSession(page, admin)
  await page.goto('/')
  await expect(page.getByTestId('ai-fab')).toHaveCount(0)
})

test('AI 客服悬浮入口仅在登录买家首页显示', async ({ page }) => {
  const buyer = await registerBuyer('AI入口范围E2E买家')
  await applyBrowserSession(page, buyer.login)
  for (const path of ['/messages', '/account/profile', '/account/points', '/cart']) {
    await page.goto(path)
    await expect(page.locator('.store-header')).toBeVisible()
    await expect(page.getByTestId('ai-fab')).toHaveCount(0)
    await expect(page.getByTestId('ai-widget')).toHaveCount(0)
  }
  await page.goto('/')
  await expect(page.getByTestId('ai-fab')).toBeVisible()
})

test('登录买家可使用 AI 客服查询、确认写操作并管理历史会话', async ({ page }) => {
  const productId = await createOnSaleProduct()
  const buyer = await registerBuyer('AI客服E2E买家')
  await applyBrowserSession(page, buyer.login)

  await page.goto('/')
  await expect(page.getByTestId('ai-fab')).toBeVisible()
  await page.getByTestId('ai-fab').click()
  await expect(page.getByTestId('ai-panel')).toBeVisible()
  const welcome = page.getByTestId('ai-welcome')
  await expect(welcome).toBeVisible()
  await expect(welcome).toContainText('商品')
  await expect(welcome).toContainText('订单')
  await expect(welcome).toContainText('售后')
  await expect(welcome.locator('button')).toHaveCount(0)

  // 只读查询 + 跳转链接
  await page.getByTestId('ai-input').fill('查询我的积分')
  await page.getByTestId('ai-send-btn').click()
  await expect(
    page.locator('[data-testid="ai-message"]').filter({ hasText: '已为你查询到相关信息' }),
  ).toBeVisible({ timeout: 15_000 })
  const pointsAnswer = page
    .locator('[data-testid="ai-message"]')
    .filter({ hasText: '已为你查询到相关信息' })
  await expect(pointsAnswer.locator('.ai-msg-elapsed')).toContainText('用时')
  await expect(pointsAnswer.getByTestId('ai-copy-btn')).toBeVisible()
  await expect(pointsAnswer.getByTestId('ai-regenerate-btn')).toHaveCount(0)
  await expect(pointsAnswer.locator('.ai-links-label')).toContainText('相关来源')
  const pointsLink = page.getByTestId('ai-link').filter({ hasText: '查看我的积分' })
  await expect(pointsLink).toBeVisible()
  await pointsLink.click()
  await expect(page).toHaveURL(/\/account\/points$/)
  await expect(page.getByTestId('ai-panel')).toHaveCount(0)
  await expect(page.getByTestId('ai-fab')).toHaveCount(0)

  // 知识库检索 + 来源链接（AI 入口仅首页显示）
  await page.goto('/')
  await page.getByTestId('ai-fab').click()
  await page.getByTestId('ai-input').fill('七天无理由退货规则是什么')
  await page.getByTestId('ai-send-btn').click()
  await expect(
    page.locator('[data-testid="ai-message"]').filter({ hasText: '已为你查询到知识库资料' }),
  ).toBeVisible({ timeout: 15_000 })
  await expect(
    page.getByTestId('ai-link').filter({ hasText: '通用七天无理由退货规则模板' }),
  ).toBeVisible()

  // 写操作确认卡片：确认执行
  await page.getByTestId('ai-input').fill(`把商品${productId}加入购物车`)
  await page.getByTestId('ai-send-btn').click()
  const firstCard = page.getByTestId('ai-action-card').last()
  await expect(firstCard).toBeVisible({ timeout: 15_000 })
  await expect(firstCard).toContainText('确认加入购物车')
  await expect(firstCard.getByTestId('ai-action-countdown')).toContainText('剩余')
  await expect(
    page.locator('[data-testid="ai-message"]').filter({ hasText: `把商品${productId}加入购物车` }),
  ).toBeVisible()
  await firstCard.getByTestId('ai-confirm-btn').click()
  await expect(firstCard.getByTestId('ai-action-status')).toHaveText('已执行', { timeout: 15_000 })
  await expect(
    page.locator('[data-testid="ai-message"]').filter({ hasText: '已为你加入购物车' }),
  ).toBeVisible({ timeout: 15_000 })
  const cart = await api<{ items: Array<{ quantity: number }> }>(
    'GET',
    '/api/cart',
    buyer.login.accessToken,
  )
  expect(cart.items).toHaveLength(1)
  expect(cart.items[0].quantity).toBe(1)

  // 写操作确认卡片：取消不执行
  await page.getByTestId('ai-input').fill(`把商品${productId}加入购物车`)
  await page.getByTestId('ai-send-btn').click()
  const secondCard = page.getByTestId('ai-action-card').last()
  await expect(secondCard).toBeVisible({ timeout: 15_000 })
  await expect(secondCard.getByTestId('ai-confirm-btn')).toBeVisible()
  await secondCard.getByTestId('ai-cancel-btn').click()
  await expect(secondCard.getByTestId('ai-action-status')).toHaveText('已取消', { timeout: 15_000 })
  const cartAfterCancel = await api<{ items: Array<{ quantity: number }> }>(
    'GET',
    '/api/cart',
    buyer.login.accessToken,
  )
  expect(cartAfterCancel.items).toHaveLength(1)
  expect(cartAfterCancel.items[0].quantity).toBe(1)

  // 历史会话：重命名、继续、物理删除
  await page.getByTestId('ai-history-btn').click()
  await expect(page.getByTestId('ai-history-item')).toHaveCount(1)
  await page.getByTestId('ai-rename-btn').click()
  await page.getByTestId('ai-rename-input').fill('我的AI客服会话')
  await page.getByTestId('ai-rename-save').click()
  await expect(page.locator('.el-message').filter({ hasText: '会话已重命名' })).toBeVisible()
  await expect(page.getByTestId('ai-history-item').first()).toContainText('我的AI客服会话')
  await page.getByTestId('ai-history-search').fill('不存在的会话')
  await expect(page.getByTestId('ai-history')).toContainText('没有匹配的历史会话')
  await page.getByTestId('ai-history-search').fill('我的AI客服会话')
  await expect(page.getByTestId('ai-history-item')).toHaveCount(1)

  await page.getByTestId('ai-history-open').click()
  await expect(page.getByTestId('ai-messages')).toContainText('查询我的积分')
  await expect(page.getByTestId('ai-action-card')).toHaveCount(2)

  // 刷新页面后再次打开，自动恢复上次关闭时的对话而不是新开对话
  await page.reload()
  await page.getByTestId('ai-fab').click()
  await expect(page.getByTestId('ai-messages')).toContainText('查询我的积分')
  await expect(page.getByTestId('ai-action-card')).toHaveCount(2)

  await page.getByTestId('ai-history-btn').click()
  await expect(page.getByTestId('ai-history-item')).toHaveCount(1)
  await page.getByTestId('ai-delete-btn').click()
  await page.getByRole('button', { name: '确定' }).click()
  await expect(page.locator('.el-message').filter({ hasText: '会话已删除' })).toBeVisible()
  await page.getByTestId('ai-history-btn').click()
  await expect(page.getByTestId('ai-history')).toContainText('暂无历史会话')
})

test('AI 购物偏好保存在服务端且不在个人中心展示修改入口', async ({ page }) => {
  const buyer = await registerBuyer('AI画像服务端E2E买家')
  const token = buyer.login.accessToken
  await applyBrowserSession(page, buyer.login)
  const profilePayload = {
    preferredCategories: ['数码'],
    budgetMin: 100,
    budgetMax: 500,
    preferredBrands: ['华为', '小米'],
    preferredSpecs: '深色，大容量',
    communicationStyle: 'CONCISE',
    afterSalesPreference: '优先上门取件',
  }
  await api('PUT', '/api/ai/profile', token, profilePayload)
  await page.goto('/account/profile')
  await expect(page.locator('.account-menu')).not.toContainText('AI 偏好')
  await expect(page.getByTestId('ai-fab')).toHaveCount(0)

  const cleared = await api<{ configured: boolean }>('DELETE', '/api/ai/profile', token).then(() =>
    api<{ configured: boolean }>('GET', '/api/ai/profile', token),
  )
  expect(cleared.configured).toBe(false)
  await api('PUT', '/api/ai/profile', token, profilePayload)

  await page.goto('/')
  await page.getByTestId('ai-fab').click()
  await page.getByTestId('ai-input').fill('根据我的偏好推荐商品')
  await page.getByTestId('ai-send-btn').click()
  await expect(
    page.locator('[data-testid="ai-message"]').filter({ hasText: '已了解您的喜好' }),
  ).toBeVisible({ timeout: 15_000 })
  await expect(
    page.locator('.ai-bubble.markdown strong').filter({ hasText: '您的喜好' }),
  ).toBeVisible()
  await expect(page.getByTestId('ai-copy-btn').first()).toBeVisible()
  const saved = await api<{ configured: boolean; preferredBrands: string[] }>(
    'GET',
    '/api/ai/profile',
    token,
  )
  expect(saved.configured).toBe(true)
  expect(saved.preferredBrands).toEqual(['华为', '小米'])
  await page.getByTestId('ai-close-btn').click()
})

test('AI 客服窗口可在页面内拖拽', async ({ page }) => {
  const buyer = await registerBuyer('AI拖拽E2E买家')
  await applyBrowserSession(page, buyer.login)
  await page.goto('/')
  await page.getByTestId('ai-fab').click()
  const panel = page.getByTestId('ai-panel')
  await expect(panel).toBeVisible()
  const before = await panel.boundingBox()
  expect(before).not.toBeNull()
  const header = page.getByTestId('ai-drag-handle')
  const headerBox = await header.boundingBox()
  expect(headerBox).not.toBeNull()
  const startX = headerBox!.x + 24
  const startY = headerBox!.y + headerBox!.height / 2
  await page.mouse.move(startX, startY)
  await page.mouse.down()
  await page.mouse.move(startX - 120, startY - 40, { steps: 6 })
  await page.mouse.up()
  const after = await panel.boundingBox()
  expect(after).not.toBeNull()
  expect(after!.x).toBeLessThan(before!.x - 80)
  expect(after!.y).toBeLessThan(before!.y - 20)
  const viewport = page.viewportSize()
  expect(after!.x).toBeGreaterThanOrEqual(0)
  expect(after!.y).toBeGreaterThanOrEqual(0)
  expect(after!.x + after!.width).toBeLessThanOrEqual(viewport!.width + 1)
  expect(after!.y + after!.height).toBeLessThanOrEqual(viewport!.height + 1)
})

test('390px 视口下 AI 客服面板全屏展示且无横向溢出', async ({ page }) => {
  const buyer = await registerBuyer('AI客服移动端买家')
  await applyBrowserSession(page, buyer.login)
  await page.setViewportSize({ width: 390, height: 844 })
  await page.goto('/')
  await page.getByTestId('ai-fab').click()
  const panel = page.getByTestId('ai-panel')
  await expect(panel).toBeVisible()
  await expect(page.getByTestId('ai-welcome')).toBeVisible()
  const box = await panel.boundingBox()
  expect(box).not.toBeNull()
  expect(Math.abs(box?.x ?? 99)).toBeLessThanOrEqual(1)
  expect(Math.abs(box?.y ?? 99)).toBeLessThanOrEqual(1)
  expect((box?.width ?? 0) >= 389).toBeTruthy()
  expect((box?.height ?? 0) >= 843).toBeTruthy()
  const overflow = await page.evaluate(
    () => document.documentElement.scrollWidth - document.documentElement.clientWidth,
  )
  expect(overflow).toBeLessThanOrEqual(1)
})
