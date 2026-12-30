import { expect, test } from '@playwright/test'
import { api, applyBrowserSession, getAdminLogin, registerBuyer } from './support'

async function createProduct(): Promise<number> {
  const admin = await getAdminLogin()
  const categories = await api<Array<{ id: number; name: string }>>('GET', '/api/categories')
  if (!categories.length) throw new Error('缺少商品分类，无法创建 AI 转人工测试商品')
  const created = await api<{ id: number }>('POST', '/api/admin/products', admin.accessToken, {
    categoryId: categories[0].id,
    name: `E2E-AI转人工商品-${Date.now().toString(36)}`,
    description: 'AI 转人工 E2E 测试商品',
    imageUrl: '/demo-products/keyboard.jpg',
    price: 69,
    stock: 10,
  })
  await api('PATCH', `/api/admin/products/${created.id}/status`, admin.accessToken, {
    status: 'ON_SALE',
  })
  return created.id
}

test('AI 客服支持回答点赞点踩反馈和转人工联系卖家', async ({ page }) => {
  const productId = await createProduct()
  const buyer = await registerBuyer('AI反馈E2E买家')
  await applyBrowserSession(page, buyer.login)

  await page.goto(`/products/${productId}`)
  await expect(page.getByTestId('ai-fab')).toHaveCount(0)
  await page.goto('/')
  await page.getByTestId('ai-fab').click()
  await expect(page.getByTestId('ai-panel')).toBeVisible()

  await page.getByTestId('ai-input').fill('查询我的积分')
  await page.getByTestId('ai-send-btn').click()
  const answer = page
    .locator('[data-testid="ai-message"]')
    .filter({ hasText: '已为你查询到相关信息' })
  await expect(answer).toBeVisible({ timeout: 15_000 })

  await answer.getByTestId('ai-feedback-up').click()
  await expect(answer.getByTestId('ai-feedback-up')).toHaveClass(/active/)
  await expect(page.locator('.el-message').filter({ hasText: '感谢您的反馈' })).toBeVisible()

  await answer.getByTestId('ai-feedback-down').click()
  const panel = answer.getByTestId('ai-feedback-panel')
  await expect(panel).toBeVisible()
  await panel.getByRole('button', { name: '没有解决我的问题' }).click()
  await panel.getByTestId('ai-feedback-comment').fill('E2E 反馈补充')
  await panel.getByTestId('ai-feedback-submit').click()
  await expect(answer.getByTestId('ai-feedback-down')).toHaveClass(/active/)
  await expect(page.locator('.el-message').filter({ hasText: '感谢反馈' })).toBeVisible()

  const conversationNo = await page.evaluate(() => {
    for (let i = 0; i < localStorage.length; i++) {
      const key = localStorage.key(i)
      if (key && key.startsWith('flashmall_ai_last_conversation_')) {
        return localStorage.getItem(key)
      }
    }
    return null
  })
  expect(conversationNo).toBeTruthy()
  const messages = await api<{
    records: Array<{
      role: string
      feedback?: { rating: string; reason: string; comment: string } | null
    }>
  }>('GET', `/api/ai/conversations/${conversationNo}/messages?page=1&size=50`, buyer.login.accessToken)
  const downMessage = messages.records.find((item) => item.feedback?.rating === 'DOWN')
  expect(downMessage).toBeTruthy()
  expect(downMessage?.feedback?.reason).toBe('没有解决我的问题')
  expect(downMessage?.feedback?.comment).toBe('E2E 反馈补充')

  await page.getByTestId('ai-input').fill('我要转人工')
  await page.getByTestId('ai-send-btn').click()
  const handoffButton = page.getByTestId('ai-handoff-btn')
  await expect(handoffButton).toBeVisible({ timeout: 10_000 })
  await expect(handoffButton).toContainText('联系卖家')
  await expect(page.getByTestId('ai-message').last()).toContainText('正在为您转接卖家')
  await handoffButton.click()

  await expect(page).toHaveURL(new RegExp(`/messages\\?productId=${productId}`))
  await expect(page.getByTestId('ai-panel')).toHaveCount(0)
  await expect(page.locator('.chat-shell')).toBeVisible({ timeout: 15_000 })
  await expect(page.locator('.conv-item.active')).toBeVisible({ timeout: 15_000 })
})
