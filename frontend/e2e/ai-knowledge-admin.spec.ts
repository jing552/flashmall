import { expect, test } from '@playwright/test'
import { api, applyBrowserSession, getAdminLogin, login } from './support'

test('管理员可维护 AI 知识文档并查看检索评估与日志', async ({ page }) => {
  const admin = await getAdminLogin()
  await applyBrowserSession(page, admin)
  await page.goto('/admin/ai-knowledge')
  await expect(page.locator('.admin-page-head')).toContainText('AI 知识库')
  await expect(page.getByTestId('ai-stats-card')).toContainText('AI 运行概览')
  await expect(page.getByTestId('ai-stats-card')).toContainText('Token 消耗')
  await expect(page.locator('.el-table__body tbody tr').first()).toBeVisible({ timeout: 15_000 })

  const suffix = `${Date.now().toString(36)}${Math.floor(Math.random() * 1000)}`
  const title = `E2E 知识文档-${suffix}`
  await page.getByTestId('ai-kb-create-btn').click()
  const dialog = page.locator('.el-dialog').filter({ hasText: '新建知识文档' })
  await expect(dialog).toBeVisible()
  await dialog.getByPlaceholder('文档标题').fill(title)
  await dialog.getByPlaceholder(/保存后自动分块/).fill('问：E2E 测试活动怎么参加？\n答：在活动页点击报名即可参加。')
  await dialog.getByRole('button', { name: '保存' }).click()
  await expect(page.locator('.el-message').filter({ hasText: '知识文档已创建' })).toBeVisible()

  await page.getByPlaceholder('标题 / 正文').fill(title)
  await page.getByRole('button', { name: '查询' }).click()
  const row = page.locator('.el-table__body tbody tr', { hasText: title })
  await expect(row).toHaveCount(1)

  await row.getByRole('button', { name: '停用' }).click()
  await expect(row).toContainText('已停用')
  await row.getByRole('button', { name: '启用' }).click()
  await expect(row).toContainText('启用中')

  await page.getByRole('button', { name: '检索评估' }).click()
  const evalDialog = page.locator('.el-dialog').filter({ hasText: '知识库检索评估' })
  await expect(evalDialog).toContainText('通过率', { timeout: 15_000 })
  await evalDialog.locator('.el-dialog__headerbtn').click()

  await page.getByRole('button', { name: '检索日志' }).click()
  const logsDialog = page.locator('.el-dialog').filter({ hasText: '知识检索日志' })
  await expect(logsDialog.locator('.el-table__body tbody tr').first()).toBeVisible({ timeout: 15_000 })
  await logsDialog.locator('.el-dialog__headerbtn').click()

  await row.getByRole('button', { name: '删除' }).click()
  await page.getByRole('button', { name: '确定' }).click()
  await expect(page.locator('.el-message').filter({ hasText: '知识文档已删除' })).toBeVisible()
  await expect(row).toHaveCount(0)
})

test('卖家可选择本店优先使用的 AI 售后规则模板', async ({ page }) => {
  const admin = await getAdminLogin()
  const suffix = `${Date.now().toString(36)}${Math.floor(Math.random() * 1000)}`
  const sellerUsername = `e2e_rule_seller_${suffix}`
  await api('POST', '/api/admin/sellers', admin.accessToken, {
    username: sellerUsername,
    password: 'pass1234',
    nickname: 'E2E规则卖家',
    shopName: `E2E规则店铺-${suffix}`,
    description: 'E2E AI 售后规则测试店铺',
  })
  const seller = await login(sellerUsername, 'pass1234')
  await applyBrowserSession(page, seller)
  await page.goto('/seller/ai-rule')
  await expect(page.locator('.admin-page-head')).toContainText('AI 售后规则')
  const items = page.locator('.rule-item')
  await expect(items.first()).toBeVisible({ timeout: 15_000 })
  expect(await items.count()).toBeGreaterThanOrEqual(3)
  const heights = await items.evaluateAll((nodes) =>
    nodes.map((node) => Math.round(node.getBoundingClientRect().height)),
  )
  expect(new Set(heights).size).toBe(1)
  await expect(items.nth(1).locator('.rule-content')).toContainText('一、')
  await expect(page.locator('.rule-card')).not.toContainText('文档 #')

  await items.nth(1).click()
  await page.getByTestId('seller-ai-rule-save').click()
  await expect(page.locator('.el-message').filter({ hasText: '本店售后规则已保存' })).toBeVisible()
  const rule = await api<{ selectedRuleDocId: number | null }>(
    'GET',
    '/api/seller/ai/knowledge/rule',
    seller.accessToken,
  )
  expect(rule.selectedRuleDocId).toBeTruthy()
})

test('管理员可查看 AI 用户反馈并同步在售商品知识', async ({ page }) => {
  const admin = await getAdminLogin()
  await applyBrowserSession(page, admin)
  await page.goto('/admin/ai-knowledge')
  await expect(page.getByTestId('ai-stats-card')).toContainText('用户反馈')

  await page.getByTestId('ai-kb-feedback').click()
  const feedbackDialog = page.locator('.el-dialog').filter({ hasText: 'AI 回答用户反馈' })
  await expect(feedbackDialog).toBeVisible()
  await expect(feedbackDialog.locator('.el-table')).toBeVisible()
  await feedbackDialog.locator('.el-dialog__headerbtn').click()

  await page.getByTestId('ai-kb-sync-products').click()
  const syncConfirm = page.locator('.el-message-box').filter({ hasText: '同步在售商品知识' })
  await expect(syncConfirm).toBeVisible()
  await expect(syncConfirm).toContainText('可能消耗 Token')
  await syncConfirm.getByRole('button', { name: '取消' }).click()
})
