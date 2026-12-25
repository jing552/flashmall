import { computed, ref } from 'vue'
import { defineStore } from 'pinia'
import {
  getMeApi,
  loginApi,
  logoutApi,
  refreshTokenApi,
  registerApi,
  type LoginPayload,
  type RegisterPayload,
} from '../api/auth'
import { ApiError } from '../api/http'
import type { AuthResponse, UserInfo } from '../types'
import {
  clearSession,
  getAccessToken,
  getRefreshToken,
  getStoredUser,
  saveAuthSession,
  saveStoredUser,
} from '../utils/session'

export const useAuthStore = defineStore('auth', () => {
  const user = ref<UserInfo | null>(getStoredUser())
  const accessToken = ref<string | null>(getAccessToken())

  const isLoggedIn = computed(() => Boolean(accessToken.value && user.value))
  const isAdmin = computed(() => user.value?.role === 'ADMIN')
  const isSeller = computed(() => user.value?.role === 'SELLER')
  const isBuyer = computed(() => user.value?.role === 'USER' || user.value?.role === 'SELLER')
  const canAccessSeller = computed(() => isSeller.value || isAdmin.value)
  const displayName = computed(() => user.value?.nickname || user.value?.username || '')

  function applyAuth(data: AuthResponse): void {
    saveAuthSession(data)
    accessToken.value = data.accessToken
    user.value = data.user
  }

  function clearAuth(): void {
    clearSession()
    accessToken.value = null
    user.value = null
  }

  async function login(payload: LoginPayload): Promise<void> {
    const data = await loginApi(payload)
    applyAuth(data)
  }

  async function register(payload: RegisterPayload): Promise<void> {
    await registerApi(payload)
  }

  let restorePromise: Promise<void> | null = null

  async function doRestoreProfile(): Promise<void> {
    if (!getAccessToken() && !getRefreshToken()) return
    try {
      const me = await getMeApi()
      const current = user.value
      const changed =
        !current ||
        current.role !== me.role ||
        (current.shopId ?? null) !== (me.shopId ?? null)
      const refreshToken = getRefreshToken()
      if (changed && refreshToken) {
        try {
          applyAuth(await refreshTokenApi(refreshToken))
          return
        } catch {
          // 刷新失败时仍保留最新资料，后续请求会按登录过期处理
        }
      }
      user.value = me
      accessToken.value = getAccessToken()
      saveStoredUser(me)
    } catch (error) {
      if (error instanceof ApiError && error.status === 401) {
        clearAuth()
      }
    }
  }

  function restoreProfile(): Promise<void> {
    if (!restorePromise) {
      restorePromise = doRestoreProfile().finally(() => {
        restorePromise = null
      })
    }
    return restorePromise
  }

  function syncFromStorage(): void {
    const token = getAccessToken()
    const storedUser = getStoredUser()
    if (!token || !storedUser) {
      accessToken.value = null
      user.value = null
      return
    }
    accessToken.value = token
    user.value = storedUser
  }

  async function logout(): Promise<void> {
    const refreshToken = getRefreshToken()
    if (getAccessToken()) {
      try {
        await logoutApi(refreshToken)
      } catch {
        // 即使服务端注销失败，也清理本地登录态
      }
    }
    clearAuth()
  }

  return {
    user,
    accessToken,
    isLoggedIn,
    isAdmin,
    isSeller,
    isBuyer,
    canAccessSeller,
    displayName,
    login,
    register,
    restoreProfile,
    syncFromStorage,
    logout,
    clearAuth,
  }
})
