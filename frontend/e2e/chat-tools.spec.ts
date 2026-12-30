import { expect, test } from '@playwright/test'
import { api, applyBrowserSession, getAdminLogin, login, registerBuyer } from './support'

test('买家和卖家聊天窗口支持常用语与本地表情', async ({ page }) => {
  const admin = await getAdminLogin()
  const suffix = `${Date.now().toString(36)}${Math.floor(Math.random() * 1000)}`
  const sellerUsername = `e2e_chat_seller_${suffix}`
  await api('POST', '/api/admin/sellers', admin.accessToken, {
    username: sellerUsername,
    password: 'pass1234',
    nickname: 'E2E聊天卖家',
    shopName: `E2E聊天店铺-${suffix}`,
    description: 'E2E 聊天工具测试店铺',
  })
  const seller = await login(sellerUsername, 'pass1234')
  const categories = await api<Array<{ id: number; name: string }>>('GET', '/api/categories')
  const product = await api<{ id: number }>('POST', '/api/seller/products', seller.accessToken, {
    categoryId: categories[0].id,
    name: `E2E聊天商品-${suffix}`,
    description: '用于测试常用语与表情',
    imageUrl: '/demo-products/keyboard.jpg',
    price: 39,
    stock: 20,
  })
  await api('PATCH', `/api/seller/products/${product.id}/status`, seller.accessToken, {
    status: 'ON_SALE',
  })

  const buyer = await registerBuyer('E2E聊天买家')
  const conversation = await api<{ id: number }>(
    'POST',
    '/api/chat/conversations',
    buyer.login.accessToken,
    { productId: product.id },
  )

  await applyBrowserSession(page, buyer.login)
  await page.goto(`/messages?conversationId=${conversation.id}`)
  await expect(page.locator('.chat-shell')).toBeVisible({ timeout: 15_000 })

  // 买家常用语：点击直接发送，不覆盖输入框
  const composer = page.locator('.chat-composer')
  await page.getByTestId('chat-quick-toggle').click()
  await expect(page.getByTestId('chat-quick-panel')).toBeVisible()
  await page
    .getByTestId('chat-quick-item')
    .filter({ hasText: '你好，这个商品还有货吗？' })
    .click()
  await expect(
    page.locator('.message-bubble').filter({ hasText: '你好，这个商品还有货吗？' }),
  ).toBeVisible()
  await expect(page.getByTestId('chat-quick-panel')).toHaveCount(0)

  // 买家表情：插入输入框并保存最近使用到本地
  await expect(composer).not.toContainText('WebSocket')
  await page.getByTestId('chat-emoji-toggle').click()
  await expect(page.getByTestId('chat-emoji-panel')).toBeVisible()
  await expect(page.getByTestId('chat-emoji-panel')).not.toContainText('保存在本地')
  await page
    .getByTestId('chat-emoji-item')
    .filter({ hasText: /^😀$/ })
    .click()
  const buyerTextarea = composer.locator('textarea')
  await expect(buyerTextarea).toHaveValue(/😀/)
  const recentAfterBuyer = await page.evaluate(() =>
    JSON.parse(localStorage.getItem('flashmall_chat_recent_emojis') || '[]'),
  )
  expect(recentAfterBuyer).toContain('😀')
  await composer.getByRole('button', { name: '发送消息' }).click()
  await expect(page.locator('.message-bubble').filter({ hasText: '😀' })).toBeVisible()

  // 卖家常用语与表情
  await applyBrowserSession(page, seller)
  await page.goto(`/seller/chat?conversationId=${conversation.id}`)
  await expect(page.locator('.chat-shell')).toBeVisible({ timeout: 15_000 })
  await page.getByTestId('chat-quick-toggle').click()
  const sellerQuickPanel = page.getByTestId('chat-quick-panel')
  await expect(sellerQuickPanel).toContainText('您好，请问有什么可以帮您？')
  await sellerQuickPanel
    .getByTestId('chat-quick-item')
    .filter({ hasText: '您好，请问有什么可以帮您？' })
    .click()
  await expect(
    page.locator('.message-bubble').filter({ hasText: '您好，请问有什么可以帮您？' }),
  ).toBeVisible()

  await page.getByTestId('chat-emoji-toggle').click()
  await page.getByTestId('chat-emoji-panel').getByRole('button', { name: '手势' }).click()
  await page
    .getByTestId('chat-emoji-item')
    .filter({ hasText: /^👍$/ })
    .click()
  const sellerComposer = page.locator('.chat-composer')
  const sellerTextarea = sellerComposer.locator('textarea')
  await expect(sellerTextarea).toHaveValue(/👍/)
  const recentAfterSeller = await page.evaluate(() =>
    JSON.parse(localStorage.getItem('flashmall_chat_recent_emojis') || '[]'),
  )
  expect(recentAfterSeller[0]).toBe('👍')
  expect(recentAfterSeller).toContain('😀')
  await sellerComposer.getByRole('button', { name: '发送消息' }).click()
  await expect(page.locator('.message-bubble').filter({ hasText: '👍' })).toBeVisible()
})
