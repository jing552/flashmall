import { expect, test } from '@playwright/test'
import { API_BASE, login, registerBuyer } from './support'

test('买家可通过手机号验证码找回并重置密码', async ({ page }) => {
  const buyer = await registerBuyer('E2E找回密码买家')
  await page.goto('/login')
  await page.getByRole('link', { name: '忘记密码？' }).click()
  await expect(page).toHaveURL(/\/forgot-password$/)
  await expect(page.locator('.forgot-head h1')).toHaveText('找回密码')

  await page.setViewportSize({ width: 390, height: 844 })
  const overflow = await page.evaluate(
    () => document.documentElement.scrollWidth - document.documentElement.clientWidth,
  )
  expect(overflow).toBeLessThanOrEqual(1)
  await page.setViewportSize({ width: 1280, height: 800 })

  await page.getByPlaceholder('请输入注册时填写的 11 位手机号').fill(buyer.phone)
  await page.getByRole('button', { name: '获取验证码' }).click()
  await expect(page.locator('.el-message').filter({ hasText: '验证码已发送' })).toBeVisible()
  await page.getByPlaceholder('请输入 6 位验证码').fill('111111')
  await page.getByPlaceholder('6-64 位新密码').fill('newpass456')
  await page.getByPlaceholder('请再次输入新密码').fill('newpass456')
  await page.getByRole('button', { name: '重置密码' }).click()
  await expect(page.locator('.el-message').filter({ hasText: '密码重置成功' })).toBeVisible({
    timeout: 10_000,
  })
  await expect(page).toHaveURL(/\/login\?username=/)
  await expect(page.getByPlaceholder('请输入账号或手机号')).toHaveValue(buyer.phone)

  const oldLogin = await fetch(`${API_BASE}/api/auth/login`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ username: buyer.username, password: buyer.password }),
  })
  expect(oldLogin.status).toBe(401)
  const relogin = await login(buyer.username, 'newpass456')
  expect(relogin.accessToken).toBeTruthy()
})
