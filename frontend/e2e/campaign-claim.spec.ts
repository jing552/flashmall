import { expect, test } from '@playwright/test'
import { api, applyBrowserSession, iso, seedCouponScenario } from './support'

test('领券中心领取优惠券后原地更新状态，不切骨架屏、不请求列表、不跳动滚动位置', async ({
  page,
}) => {
  const scenario = await seedCouponScenario()
  const couponName = `E2E领券不闪动-${scenario.suffix}`
  await api('POST', '/api/admin/coupons', scenario.adminLogin.accessToken, {
    name: couponName,
    thresholdAmount: 0,
    discountAmount: 2,
    scopeType: 'ALL',
    scopeId: null,
    stackable: true,
    excludeSeckill: false,
    totalQuantity: 20,
    claimStart: iso(-1),
    claimEnd: iso(24),
    validStart: iso(-1),
    validEnd: iso(48),
    description: 'E2E 领取后原地更新',
  })

  let couponListRequests = 0
  page.on('request', (request) => {
    if (
      request.method() === 'GET' &&
      new URL(request.url()).pathname === '/api/coupons'
    ) {
      couponListRequests++
    }
  })

  await applyBrowserSession(page, scenario.buyerLogin)
  await page.goto('/campaign/year-end')

  const card = page.locator('.coupon-card', { hasText: couponName })
  await expect(card).toHaveCount(1, { timeout: 20_000 })
  await expect(page.locator('.skeleton-coupon')).toHaveCount(0)
  await expect(card.getByRole('button', { name: '立即领取' })).toBeVisible()

  await card.scrollIntoViewIfNeeded()
  await page.waitForTimeout(200)
  couponListRequests = 0
  await page.evaluate(() => {
    const state = window as unknown as { __skeletonSeen?: number; __campaignObserver?: MutationObserver }
    state.__skeletonSeen = 0
    state.__campaignObserver = new MutationObserver(() => {
      if (document.querySelector('.skeleton-coupon')) {
        state.__skeletonSeen = (state.__skeletonSeen ?? 0) + 1
      }
    })
    state.__campaignObserver.observe(document.body, { childList: true, subtree: true })
  })
  const scrollBefore = await page.evaluate(() => window.scrollY)

  await card.getByRole('button', { name: '立即领取' }).click()
  await expect(card.getByRole('button', { name: '去使用' })).toBeVisible()
  await expect(page.locator('.el-message').filter({ hasText: '领取成功' })).toBeVisible()
  await page.waitForTimeout(500)

  const result = await page.evaluate(() => {
    const state = window as unknown as { __skeletonSeen?: number; __campaignObserver?: MutationObserver }
    state.__campaignObserver?.disconnect()
    return {
      skeletonSeen: state.__skeletonSeen ?? 0,
      scrollY: window.scrollY,
      cardCount: document.querySelectorAll('.coupon-card').length,
    }
  })
  expect(result.skeletonSeen, '领取过程中不应出现优惠券骨架屏').toBe(0)
  expect(couponListRequests, '领取成功后应原地更新，不重新请求优惠券列表').toBe(0)
  expect(Math.abs(result.scrollY - scrollBefore), '领取后滚动位置不应跳动').toBeLessThanOrEqual(5)
  expect(result.cardCount).toBeGreaterThan(1)
})
