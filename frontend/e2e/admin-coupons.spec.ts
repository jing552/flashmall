import { expect, test } from '@playwright/test'
import { applyBrowserSession, seedCouponScenario } from './support'

test('管理员登录后查看优惠券范围/叠加标签，已领取券的规则字段锁定', async ({ page }) => {
  const scenario = await seedCouponScenario()
  await page.goto('/login')
  await page.getByPlaceholder('请输入账号或手机号').fill('admin')
  await page.getByPlaceholder('请输入密码').fill(process.env.E2E_ADMIN_PASSWORD ?? 'admin123')
  await page.locator('.login-submit').click()
  await page.waitForURL(/\/admin\/dashboard$/, { timeout: 15_000 })

  await page.goto('/admin/coupons')
  const globalRow = page.locator('.el-table__body tbody tr', { hasText: scenario.names.global })
  const categoryRow = page.locator('.el-table__body tbody tr', { hasText: scenario.names.category })
  const exclusiveRow = page.locator('.el-table__body tbody tr', { hasText: scenario.names.exclusive })
  await expect(globalRow).toHaveCount(1, { timeout: 20_000 })
  await expect(globalRow).toContainText('全场通用')
  await expect(globalRow).toContainText('可叠加')
  await expect(categoryRow).toContainText('分类：')
  await expect(categoryRow).toContainText('可叠加')
  await expect(exclusiveRow).toContainText('不可叠加')

  await categoryRow.getByRole('button', { name: '编辑' }).click()
  const dialog = page.locator('.el-dialog')
  await expect(dialog).toBeVisible()
  await expect(dialog.locator('.rule-lock-alert')).toContainText('已被领取 1 张')
  await expect(dialog.locator('.rule-lock-alert')).toContainText('已锁定')
  const selects = dialog.locator('.el-select input')
  await expect(selects).toHaveCount(2)
  await expect(selects.nth(0)).toBeDisabled()
  await expect(selects.nth(1)).toBeDisabled()
  await expect(dialog.locator('.el-checkbox.is-disabled')).toHaveCount(2)
  await dialog.getByRole('button', { name: '取消' }).click()
  await expect(dialog).toBeHidden()

  // 后台优惠券列表支持按适用范围与叠加属性筛选
  await page.locator('.admin-filter-card').getByPlaceholder('优惠券名称').fill(scenario.suffix)
  const chooseFilter = async (label: string, optionText: string) => {
    const item = page
      .locator('.admin-filter-card .el-form-item')
      .filter({ has: page.locator('.el-form-item__label', { hasText: new RegExp(`^${label}$`) }) })
    await item.locator('.el-select').click()
    await page
      .locator('.el-select-dropdown:visible .el-select-dropdown__item')
      .filter({ hasText: new RegExp(`^${optionText}$`) })
      .click()
  }
  await chooseFilter('适用范围', '指定分类')
  await chooseFilter('叠加属性', '可叠加')
  await page.locator('.admin-filter-card').getByRole('button', { name: '查询' }).click()
  await expect(page.locator('.el-table__body tbody tr')).toHaveCount(1)
  await expect(page.locator('.el-table__body tbody tr')).toContainText(scenario.names.category)
  await page.locator('.admin-filter-card').getByRole('button', { name: '重置' }).click()
  await expect
    .poll(() => page.locator('.el-table__body tbody tr').count(), { timeout: 10_000 })
    .toBeGreaterThanOrEqual(3)
})

test('管理员新建指定商品优惠券支持远程搜索商品及叠加/排除秒杀设置', async ({ page }) => {
  const scenario = await seedCouponScenario()
  await applyBrowserSession(page, scenario.adminLogin)
  await page.goto('/admin/coupons')
  await expect(page.locator('.el-table__body tbody tr').first()).toBeVisible({ timeout: 20_000 })

  const couponName = `E2E新建商品券-${scenario.suffix}`
  await page.getByRole('button', { name: '+ 新建优惠券' }).click()
  const dialog = page.locator('.el-dialog')
  await expect(dialog).toBeVisible()
  const formItem = (label: string) =>
    dialog.locator('.el-form-item').filter({
      has: page.locator('.el-form-item__label', { hasText: new RegExp(`^${label}$`) }),
    })

  await dialog.getByPlaceholder('如：满 100 减 15').fill(couponName)
  const discountInput = formItem('优惠金额').locator('input').first()
  await discountInput.fill('3')
  await discountInput.press('Tab')

  await formItem('适用范围').locator('.el-select').click()
  await page
    .locator('.el-select-dropdown:visible .el-select-dropdown__item')
    .filter({ hasText: '指定商品' })
    .click()

  const targetItem = formItem('适用商品')
  await expect(targetItem).toBeVisible()
  const targetSelect = targetItem.locator('.el-select')
  await targetSelect.click()
  await targetSelect.locator('input').first().fill(scenario.product.name)
  const productOption = page
    .locator('.el-select-dropdown:visible .el-select-dropdown__item')
    .filter({ hasText: scenario.product.name })
  await expect(productOption.first()).toBeVisible({ timeout: 10_000 })
  await productOption.first().click()

  const stackableCheckbox = dialog.locator('.el-checkbox').filter({ hasText: '可叠加使用' })
  await stackableCheckbox.click()
  await expect(stackableCheckbox).toHaveClass(/is-checked/)
  const excludeCheckbox = dialog.locator('.el-checkbox').filter({ hasText: '排除秒杀商品' })
  await excludeCheckbox.click()
  await expect(excludeCheckbox).toHaveClass(/is-checked/)

  await dialog.getByRole('button', { name: '创建优惠券' }).click()
  await expect(dialog).toBeHidden({ timeout: 10_000 })

  const newRow = page.locator('.el-table__body tbody tr', { hasText: couponName })
  await expect(newRow).toHaveCount(1, { timeout: 15_000 })
  await expect(newRow).toContainText(`商品：${scenario.product.name}`)
  await expect(newRow).toContainText('可叠加')
  await expect(newRow).toContainText('排除秒杀')
})
