import { expect, test } from '@playwright/test'
import { api, applyBrowserSession, iso, registerBuyer, seedCouponScenario } from './support'

test('头像菜单进入我的积分，签到与幸运转盘原地更新并展示流水', async ({ page }) => {
  const scenario = await seedCouponScenario()
  const buyer = await registerBuyer()
  await applyBrowserSession(page, buyer.login)

  await page.goto('/')
  await page.locator('.store-user').click()
  await page.locator('.el-dropdown-menu__item', { hasText: '我的积分' }).click()
  await page.waitForURL(/\/account\/points$/, { timeout: 10_000 })
  // 个人中心侧边栏也提供「我的积分」入口
  await expect(page.locator('.account-menu')).toContainText('我的积分')
  await expect(page.locator('.account-menu-item.active')).toContainText('我的积分')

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

  // 积分兑换：管理员发放积分并上架优惠券奖励，买家在积分页兑换
  const suffix = Date.now().toString(36)
  const couponName = `E2E积分兑换券-${suffix}`
  const coupon = await api<{ id: number }>('POST', '/api/admin/coupons', scenario.adminLogin.accessToken, {
    name: couponName,
    thresholdAmount: 50,
    discountAmount: 10,
    scopeType: 'ALL',
    scopeId: null,
    stackable: true,
    excludeSeckill: false,
    totalQuantity: 50,
    claimStart: iso(-2),
    claimEnd: iso(48),
    validStart: iso(-2),
    validEnd: iso(72),
    description: 'E2E 积分兑换优惠券',
  })
  // 先通过领券中心领取同款优惠券，再积分兑换一张，应允许同时持有多张相同优惠券
  await api('POST', `/api/coupons/${coupon.id}/claim`, buyer.login.accessToken)
  const rewardName = `E2E积分兑换奖励-${suffix}`
  await api('POST', '/api/admin/points/rewards', scenario.adminLogin.accessToken, {
    name: rewardName,
    rewardType: 'COUPON',
    couponId: coupon.id,
    pointsCost: 30,
    stock: 2,
    perUserLimit: 1,
    limitPeriod: 'DAILY',
    sortOrder: 0,
  })
  await api('POST', '/api/admin/points/adjust', scenario.adminLogin.accessToken, {
    username: buyer.username,
    points: 100,
    reason: 'E2E积分兑换',
  })
  const overviewBeforeRedeem = await api<{ balance: number }>(
    'GET',
    '/api/points/overview',
    buyer.login.accessToken,
  )
  await page.goto('/account/points')
  await expect(page.locator('.points-view')).toBeVisible({ timeout: 15_000 })
  await expect(balanceCard).toHaveText(String(overviewBeforeRedeem.balance), { timeout: 15_000 })
  await page.locator('.points-tab', { hasText: '积分兑换' }).click()
  const rewardCard = page.locator('.reward-card', { hasText: rewardName })
  await expect(rewardCard).toBeVisible({ timeout: 15_000 })
  await expect(rewardCard).toContainText('每日限兑 1 次')
  await rewardCard.getByRole('button', { name: '立即兑换' }).click()
  const redeemDialog = page.locator('.el-dialog')
  await expect(redeemDialog).toBeVisible()
  await expect(redeemDialog.locator('.redeem-summary')).toContainText(rewardName)
  await redeemDialog.getByRole('button', { name: '确认兑换' }).click()
  await expect(page.locator('.el-message').filter({ hasText: '兑换成功' })).toBeVisible()
  await expect(redeemDialog).toBeHidden()
  await expect(balanceCard).toHaveText(String(overviewBeforeRedeem.balance - 30))
  await expect(rewardCard.getByRole('button', { name: '已达兑换上限' })).toBeDisabled()
  await expect(rewardCard).toContainText('今日已兑 1 次')
  const mineCoupons = await api<Array<{ couponId: number; status: string }>>(
    'GET',
    '/api/coupons/mine',
    buyer.login.accessToken,
  )
  expect(mineCoupons.filter((item) => item.couponId === coupon.id)).toHaveLength(2)
  const redemptionRow = page.locator('.redemption-row', { hasText: rewardName })
  await expect(redemptionRow).toHaveCount(1)
  await expect(redemptionRow).toContainText('已发放')
  await expect(redemptionRow).toContainText('-30 积分')

  // 订单页的「积分兑换」分区展示兑换记录，不再只藏在积分页内
  await page.goto('/orders')
  await page.locator('.order-section-tab', { hasText: '积分兑换' }).click()
  const redemptionOrderCard = page.locator('.redemption-order-card', { hasText: rewardName })
  await expect(redemptionOrderCard).toBeVisible({ timeout: 10_000 })
  await expect(redemptionOrderCard).toContainText('优惠券奖励')
  await expect(redemptionOrderCard).toContainText('已发放')
  await expect(redemptionOrderCard).toContainText('-30 积分')
  await redemptionOrderCard.getByRole('button', { name: '查看优惠券' }).click()
  await page.waitForURL(/\/account\/coupons$/)
})

test('管理员在积分管理创建奖励、保存规则、调整积分并发货兑换记录', async ({ page }) => {
  const scenario = await seedCouponScenario()
  const adminToken = scenario.adminLogin.accessToken
  const buyer = await registerBuyer()
  const suffix = Date.now().toString(36)

  // 预先通过接口生成一条待发货的实物兑换记录供后台发货
  const productRewardName = `E2E实物兑换奖励-${suffix}`
  await api('POST', '/api/admin/points/rewards', adminToken, {
    name: productRewardName,
    rewardType: 'PRODUCT',
    productId: scenario.product.id,
    pointsCost: 10,
    stock: 2,
    perUserLimit: 1,
    limitPeriod: 'DAILY',
    sortOrder: 0,
  })
  const rewards = await api<{ records: Array<{ id: number; name: string }> }>(
    'GET',
    `/api/admin/points/rewards?keyword=${encodeURIComponent(productRewardName)}`,
    adminToken,
  )
  const productRewardId = rewards.records[0].id
  await api('POST', '/api/admin/points/adjust', adminToken, {
    username: buyer.username,
    points: 60,
    reason: 'E2E实物兑换',
  })
  await api('POST', '/api/points/redemptions', buyer.login.accessToken, {
    rewardId: productRewardId,
    receiverName: '测试收货人',
    receiverPhone: '13800138000',
    receiverAddress: '上海市浦东新区测试路 1 号',
  })

  await applyBrowserSession(page, scenario.adminLogin)
  await page.goto('/admin/points')
  await expect(page.locator('.admin-page-head h2')).toHaveText('积分管理')
  await expect(page.locator('.el-table__body tbody tr').first()).toBeVisible({ timeout: 20_000 })

  // 新建优惠券奖励
  const couponRewardName = `E2E后台奖励-${suffix}`
  await page.getByRole('button', { name: '+ 新建奖励' }).click()
  const dialog = page.locator('.el-dialog')
  await expect(dialog).toBeVisible()
  const formItem = (label: string) =>
    dialog.locator('.el-form-item').filter({
      has: page.locator('.el-form-item__label', { hasText: new RegExp(`^${label}$`) }),
    })
  const targetSelect = formItem('兑换优惠券').locator('.el-select')
  await targetSelect.click()
  await targetSelect.locator('input').first().fill(scenario.names.global)
  const targetOption = page
    .locator('.el-select-dropdown:visible .el-select-dropdown__item')
    .filter({ hasText: scenario.names.global })
  await expect(targetOption.first()).toBeVisible({ timeout: 10_000 })
  await targetOption.first().click()
  const nameInput = formItem('奖励名称').locator('input').first()
  await nameInput.fill(couponRewardName)
  const costInput = formItem('所需积分').locator('input').first()
  await costInput.fill('15')
  await costInput.press('Tab')
  const stockInput = formItem('兑换库存').locator('input').first()
  await stockInput.fill('1')
  await stockInput.press('Tab')
  await dialog.getByRole('button', { name: '创建奖励' }).click()
  await expect(dialog).toBeHidden({ timeout: 10_000 })
  const rewardRow = page.locator('.el-table__body tbody tr', { hasText: couponRewardName })
  await expect(rewardRow).toHaveCount(1, { timeout: 15_000 })
  await expect(rewardRow).toContainText(scenario.names.global)
  await expect(rewardRow).toContainText('每日 1 次')
  await expect(rewardRow).toContainText('启用中')
  await rewardRow.getByRole('button', { name: '停用' }).click()
  await page.locator('.el-message-box').getByRole('button', { name: '确定' }).click()
  await expect(rewardRow).toContainText('已停用', { timeout: 10_000 })

  // 保存积分规则（保持当前值不变，验证读取与保存链路）
  await page.locator('.points-admin-tab', { hasText: '积分规则' }).click()
  const rulesForm = page.locator('.points-admin-form-card')
  await expect(rulesForm.getByPlaceholder('如 5,5,5,5,5,5,20')).toHaveValue('5,5,5,5,5,5,20')
  await rulesForm.getByRole('button', { name: '保存规则' }).click()
  await expect(page.locator('.el-message').filter({ hasText: '积分规则已保存' })).toBeVisible()

  // 手动调整积分
  await page.locator('.points-admin-tab', { hasText: '积分调整' }).click()
  await page.getByPlaceholder('请输入用户账号').fill(buyer.username)
  const adjustInput = page
    .locator('.el-form-item')
    .filter({ has: page.locator('.el-form-item__label', { hasText: /^调整积分$/ }) })
    .locator('input')
    .first()
  await adjustInput.fill('25')
  await adjustInput.press('Tab')
  await page.getByPlaceholder('如 活动补发 / 纠正发放').fill('E2E活动补发')
  await page.getByRole('button', { name: '确认调整' }).click()
  await expect(page.locator('.adjust-result')).toContainText('+25 积分')
  await expect(page.locator('.adjust-result')).toContainText('当前余额 75 积分')

  // 实物兑换记录发货
  await page.locator('.points-admin-tab', { hasText: '兑换记录' }).click()
  const redemptionRow = page.locator('.el-table__body tbody tr', { hasText: productRewardName })
  await expect(redemptionRow).toHaveCount(1, { timeout: 15_000 })
  await expect(redemptionRow).toContainText('待发货')
  await redemptionRow.getByRole('button', { name: '发货' }).click()
  await page.locator('.el-message-box').getByRole('button', { name: '确定' }).click()
  await expect(redemptionRow).toContainText('已发货', { timeout: 10_000 })
})

test('积分兑换实物发货后买家可确认收货并在积分页与订单页显示已完成', async ({ page }) => {
  const scenario = await seedCouponScenario()
  const adminToken = scenario.adminLogin.accessToken
  const buyer = await registerBuyer('E2E确认收货买家')
  const suffix = Date.now().toString(36)
  const rewardName = `E2E确认收货奖励-${suffix}`
  const reward = await api<{ id: number }>('POST', '/api/admin/points/rewards', adminToken, {
    name: rewardName,
    rewardType: 'PRODUCT',
    productId: scenario.product.id,
    pointsCost: 10,
    stock: 2,
    perUserLimit: 1,
    limitPeriod: 'DAILY',
    sortOrder: 0,
  })
  await api('POST', '/api/admin/points/adjust', adminToken, {
    username: buyer.username,
    points: 50,
    reason: 'E2E确认收货',
  })
  const redeemed = await api<{ redemption: { id: number; status: string } }>(
    'POST',
    '/api/points/redemptions',
    buyer.login.accessToken,
    {
      rewardId: reward.id,
      receiverName: '确认收货人',
      receiverPhone: '13800138000',
      receiverAddress: '上海市测试路 2 号',
    },
  )
  expect(redeemed.redemption.status).toBe('PENDING_SHIPMENT')
  await api('POST', `/api/admin/points/redemptions/${redeemed.redemption.id}/ship`, adminToken)

  await applyBrowserSession(page, buyer.login)
  await page.goto('/account/points')
  await page.locator('.points-tab', { hasText: '积分兑换' }).click()
  const row = page.locator('.redemption-row', { hasText: rewardName })
  await expect(row).toBeVisible({ timeout: 15_000 })
  await expect(row).toContainText('已发货')
  await row.getByRole('button', { name: '确认收货' }).click()
  await page.locator('.el-message-box').getByRole('button', { name: '确定' }).click()
  await expect(page.locator('.el-message').filter({ hasText: '确认收货成功' })).toBeVisible()
  await expect(row).toContainText('已完成', { timeout: 10_000 })
  await expect(row.getByRole('button', { name: '确认收货' })).toHaveCount(0)

  await page.goto('/orders')
  await page.locator('.order-section-tab', { hasText: '积分兑换' }).click()
  const orderCard = page.locator('.redemption-order-card', { hasText: rewardName })
  await expect(orderCard).toBeVisible({ timeout: 10_000 })
  await expect(orderCard).toContainText('已完成')
})
