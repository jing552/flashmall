import { mkdirSync, readFileSync, writeFileSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { join } from 'node:path'

export const API_BASE = process.env.E2E_API_URL ?? 'http://127.0.0.1:18080'

interface ApiEnvelope<T> {
  code: number
  message: string
  data: T
}

export interface AuthResult {
  accessToken: string
  refreshToken: string
  tokenType: string
  expiresIn: number
  user: {
    id: number
    username: string
    nickname?: string
    role: string
    shopId?: number
  }
}

interface ProductDetail {
  id: number
  name: string
  categoryId: number
  skuId: number
  price: number
}

export async function api<T = unknown>(
  method: string,
  path: string,
  token?: string,
  body?: unknown,
): Promise<T> {
  const response = await fetch(API_BASE + path, {
    method,
    headers: {
      ...(token ? { Authorization: `Bearer ${token}` } : {}),
      ...(body !== undefined ? { 'Content-Type': 'application/json' } : {}),
    },
    body: body === undefined ? undefined : JSON.stringify(body),
  })
  const envelope = (await response.json().catch(() => null)) as ApiEnvelope<T> | null
  if (!response.ok || !envelope || envelope.code !== 0) {
    throw new Error(`${method} ${path} -> ${response.status} ${JSON.stringify(envelope)}`)
  }
  return envelope.data
}

export async function login(username: string, password: string): Promise<AuthResult> {
  return api<AuthResult>('POST', '/api/auth/login', undefined, { username, password })
}

let cachedAdminLogin: AuthResult | null = null
const adminCacheDir = join(tmpdir(), 'flashmall-e2e')
const adminCacheFile = join(
  adminCacheDir,
  `admin-${Buffer.from(API_BASE).toString('base64url')}.json`,
)

export async function getAdminLogin(): Promise<AuthResult> {
  if (cachedAdminLogin) return cachedAdminLogin
  try {
    const cached = JSON.parse(readFileSync(adminCacheFile, 'utf8')) as {
      at: number
      auth: AuthResult
    }
    if (cached.auth?.accessToken && Date.now() - cached.at < 15 * 60_000) {
      cachedAdminLogin = cached.auth
      return cachedAdminLogin
    }
  } catch {
    // 首次运行或缓存不可用时重新登录
  }
  cachedAdminLogin = await login('admin', process.env.E2E_ADMIN_PASSWORD ?? 'admin123')
  try {
    mkdirSync(adminCacheDir, { recursive: true })
    writeFileSync(adminCacheFile, JSON.stringify({ at: Date.now(), auth: cachedAdminLogin }))
  } catch {
    // 缓存写入失败不影响测试执行
  }
  return cachedAdminLogin
}

export interface RegisteredBuyer {
  username: string
  phone: string
  password: string
  login: AuthResult
}

export async function registerBuyer(nickname = 'E2E积分买家'): Promise<RegisteredBuyer> {
  const suffix = `${Date.now().toString(36)}${Math.floor(Math.random() * 1000)}`
  const phone = `139${String(Date.now()).slice(-5)}${Math.floor(100 + Math.random() * 900)}`
  const password = 'pass1234'
  const username = `e2e_points_${suffix}`
  const sms = await api<{ demoCode: string }>('POST', '/api/auth/sms-code', undefined, { phone })
  await api('POST', '/api/auth/register', undefined, {
    username,
    phone,
    smsCode: sms.demoCode,
    password,
    nickname,
  })
  const loginResult = await login(username, password)
  return { username, phone, password, login: loginResult }
}

export function iso(hoursFromNow: number): string {
  const date = new Date(Date.now() + hoursFromNow * 3600 * 1000)
  const pad = (value: number) => String(value).padStart(2, '0')
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}T${pad(date.getHours())}:${pad(date.getMinutes())}:00`
}

function couponBody(
  name: string,
  scopeType: 'ALL' | 'CATEGORY' | 'PRODUCT' | 'SHOP',
  scopeId: number | null,
  stackable: boolean,
  thresholdAmount: number,
  discountAmount: number,
) {
  return {
    name,
    thresholdAmount,
    discountAmount,
    scopeType,
    scopeId,
    stackable,
    excludeSeckill: false,
    totalQuantity: 50,
    claimStart: iso(-2),
    claimEnd: iso(48),
    validStart: iso(-2),
    validEnd: iso(72),
    description: `E2E ${scopeType} 范围优惠券`,
  }
}

async function findSuitableProduct(adminToken: string): Promise<ProductDetail> {
  const page = await api<{ records: Array<{ id: number; status: string }> }>(
    'GET',
    '/api/products?page=1&size=100',
  )
  for (const record of page.records) {
    if (record.status !== 'ON_SALE') continue
    const detail = await api<{
      id: number
      name: string
      categoryId: number
      skus?: Array<{ id: number; price: number; stock: number; enabled: boolean }>
    }>('GET', `/api/products/${record.id}`)
    const sku = (detail.skus ?? []).find((item) => item.enabled && item.stock > 0)
    if (sku && Number(sku.price) >= 100 && detail.categoryId) {
      return { id: detail.id, name: detail.name, categoryId: detail.categoryId, skuId: sku.id, price: Number(sku.price) }
    }
  }
  const categories = await api<Array<{ id: number; name: string }>>('GET', '/api/categories')
  if (!categories.length) throw new Error('no category available for E2E product')
  const suffix = Date.now().toString(36)
  const created = await api<{ id: number }>('POST', '/api/admin/products', adminToken, {
    categoryId: categories[0].id,
    name: `E2E测试商品-${suffix}`,
    description: 'Playwright 冒烟测试商品',
    imageUrl: 'https://example.com/e2e-product.jpg',
    price: 129,
    stock: 20,
  })
  const detail = await api<{ id: number; name: string; categoryId: number; skus: Array<{ id: number; price: number }> }>(
    'GET',
    `/api/admin/products/${created.id}`,
    adminToken,
  )
  await api('PATCH', `/api/admin/products/${created.id}/status`, adminToken, { status: 'ON_SALE' })
  return {
    id: detail.id,
    name: detail.name,
    categoryId: detail.categoryId,
    skuId: detail.skus[0].id,
    price: Number(detail.skus[0].price),
  }
}

export interface CouponScenario {
  suffix: string
  adminLogin: AuthResult
  buyerLogin: AuthResult
  product: ProductDetail
  names: {
    global: string
    category: string
    exclusive: string
  }
}

export async function seedCouponScenario(): Promise<CouponScenario> {
  const adminLogin = await getAdminLogin()
  const product = await findSuitableProduct(adminLogin.accessToken)
  const suffix = `${Date.now().toString(36)}${Math.floor(Math.random() * 1000)}`
  const names = {
    global: `E2E可叠全场券-${suffix}`,
    category: `E2E可叠分类券-${suffix}`,
    exclusive: `E2E独占券-${suffix}`,
  }
  const coupons = [
    await api<{ id: number }>(
      'POST',
      '/api/admin/coupons',
      adminLogin.accessToken,
      couponBody(names.global, 'ALL', null, true, 50, 10),
    ),
    await api<{ id: number }>(
      'POST',
      '/api/admin/coupons',
      adminLogin.accessToken,
      couponBody(names.category, 'CATEGORY', product.categoryId, true, 50, 5),
    ),
    await api<{ id: number }>(
      'POST',
      '/api/admin/coupons',
      adminLogin.accessToken,
      couponBody(names.exclusive, 'ALL', null, false, 100, 20),
    ),
  ]

  const phone = `139${String(Date.now()).slice(-5)}${Math.floor(100 + Math.random() * 900)}`
  const sms = await api<{ demoCode: string }>('POST', '/api/auth/sms-code', undefined, { phone })
  const username = `e2e_buyer_${suffix}`
  await api('POST', '/api/auth/register', undefined, {
    username,
    phone,
    smsCode: sms.demoCode,
    password: 'pass1234',
    nickname: 'E2E买家',
  })
  const buyerLogin = await login(username, 'pass1234')
  for (const coupon of coupons) {
    await api('POST', `/api/coupons/${coupon.id}/claim`, buyerLogin.accessToken)
  }
  return { suffix, adminLogin, buyerLogin, product, names }
}

export async function applyBrowserSession(
  page: import('@playwright/test').Page,
  auth: AuthResult,
): Promise<void> {
  await page.addInitScript((session) => {
    localStorage.setItem('flashmall_access_token', session.accessToken)
    localStorage.setItem('flashmall_refresh_token', session.refreshToken)
    localStorage.setItem('flashmall_user', JSON.stringify(session.user))
  }, auth)
}
