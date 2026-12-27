import { expect, test } from '@playwright/test'
import { applyBrowserSession, registerBuyer, seedCouponScenario } from './support'

test('头像菜单进入我的积分，签到与幸运转盘原地更新并展示流水', async ({ page }) => {
  const scenario = await seedCouponScenario()
  const buyer = await registerBuyer()
  await applyBrowserSession(page, buyer.login)

  await page.goto('/')
  await page.locator('.store-user').click()
  await page.locator('.el-dropdown-menu__item', { hasText: '我的积分' }).click()
  await page.waitForURL(/\/account\/points$/, { timeout: 10_000 })
  // 个人中心侧边栏不增加积分入口
  await expect(page.locator('.account-menu')).not.toContainText('我的积分')

  await expect(page.locator('.points-view')).toBeVisible({ timeout: 15_000 })
  const balanceCard = page.locator('.points-stat-card.primary .stat-value')
  await expect(balanceCard).toHaveText('0')

  await page.getByRole('button', { name: '立即签到' }).click()
  await expect(page.locator('.el-message').filter({ hasText: '签到成功，获得 5 积分' })).toBeVisible()
  await expect(balanceCard).toHaveText('5')
  await expect(page.getByRole('button', { name: '今日已签到' })).toBeDisabled()
  await expect(page.locator('.ledger-row')).toHaveCount(1)
  await expect(page.locator('.ledger-row').first()).toContainText('每日签到')

  await page.evaluate(() => {
    const state = window as unknown as { __pointsLoadingSeen?: number; __pointsObserver?: MutationObserver }
    state.__pointsLoadingSeen = 0
    state.__pointsObserver = new MutationObserver(() => {
      if (document.querySelector('.points-loading, .ledger-skeleton')) {
        state.__pointsLoadingSeen = (state.__pointsLoadingSeen ?? 0) + 1
      }
    })
    state.__pointsObserver.observe(document.body, { childList: true, subtree: true })
  })

  await page.getByRole('button', { name: '立即抽奖' }).click()
  await expect(page.locator('.el-message').filter({ hasText: /抽中 \d+ 积分/ })).toBeVisible({
    timeout: 10_000,
  })
  await expect(page.getByRole('button', { name: '今日已抽完' })).toBeDisabled()
  await expect(page.locator('.ledger-row')).toHaveCount(2)
  await expect(page.locator('.ledger-row').first()).toContainText('幸运转盘')
  await expect(balanceCard).not.toHaveText('5')

  const actionState = await page.evaluate(() => {
    const state = window as unknown as { __pointsLoadingSeen?: number; __pointsObserver?: MutationObserver }
    state.__pointsObserver?.disconnect()
    return { loadingSeen: state.__pointsLoadingSeen ?? 0 }
  })
  expect(actionState.loadingSeen, '签到/抽奖后应原地更新，不应重新出现整块加载骨架').toBe(0)

  // 结算页显示预计获得积分（新买家无优惠券，按商品金额向下取整）
  await page.goto(
    `/checkout?productId=${scenario.product.id}&skuId=${scenario.product.skuId}&quantity=1`,
  )
  await expect(page.locator('.summary-card')).toContainText('预计获得积分', { timeout: 15_000 })
  await expect(page.locator('.points-earn-text')).toHaveText(
    `+${Math.floor(scenario.product.price)} 积分`,
  )
})
