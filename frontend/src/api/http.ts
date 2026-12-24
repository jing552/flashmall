import axios, { type AxiosError, type AxiosRequestConfig, type InternalAxiosRequestConfig } from 'axios'
import type { ApiResponse, AuthResponse } from '../types'
import { clearSession, getAccessToken, getRefreshToken, saveAuthSession } from '../utils/session'

export type { ApiResponse }

export class ApiError extends Error {
  status: number
  code: number

  constructor(message: string, status = 0, code = -1) {
    super(message)
    this.name = 'ApiError'
    this.status = status
    this.code = code
  }
}

export function getErrorMessage(error: unknown, fallback = '操作失败，请稍后重试'): string {
  if (error instanceof Error && error.message) return error.message
  return fallback
}

interface RetryConfig extends InternalAxiosRequestConfig {
  _retry?: boolean
  _sentToken?: string | null
}

export const http = axios.create({
  baseURL: '/api',
  timeout: 10000,
})

const refreshClient = axios.create({
  baseURL: '/api',
  timeout: 10000,
})

http.interceptors.request.use((config: RetryConfig) => {
  const token = getAccessToken()
  if (token) {
    config.headers.Authorization = `Bearer ${token}`
  }
  config._sentToken = token
  return config
})

let refreshPromise: Promise<string> | null = null

async function requestNewAccessToken(): Promise<string> {
  const refreshToken = getRefreshToken()
  if (!refreshToken) {
    throw new ApiError('登录已过期，请重新登录', 401, 40100)
  }
  const response = await refreshClient.post<ApiResponse<AuthResponse>>('/auth/refresh', { refreshToken })
  const body = response.data
  if (body.code !== 0 || !body.data) {
    throw new ApiError(body.message || '登录已过期，请重新登录', 401, body.code)
  }
  saveAuthSession(body.data)
  return body.data.accessToken
}

function refreshAccessToken(): Promise<string> {
  if (!refreshPromise) {
    refreshPromise = requestNewAccessToken().finally(() => {
      refreshPromise = null
    })
  }
  return refreshPromise
}

function isAuthEndpoint(url: string): boolean {
  return url.startsWith('/auth/login') || url.startsWith('/auth/register') || url.startsWith('/auth/refresh')
}

function normalizeError(error: AxiosError<ApiResponse<unknown>>): ApiError {
  const status = error.response?.status ?? 0
  const body = error.response?.data
  if (body && typeof body.message === 'string' && body.message) {
    return new ApiError(body.message, status, body.code ?? -1)
  }
  if (status > 0) {
    return new ApiError(`请求失败（${status}），请稍后重试`, status, -1)
  }
  return new ApiError('无法连接后端服务，请确认服务已启动', 0, -1)
}

function expireSession(): void {
  clearSession()
  window.dispatchEvent(new CustomEvent('flashmall:auth-expired'))
}

http.interceptors.response.use(
  (response) => response,
  async (error: AxiosError<ApiResponse<unknown>>) => {
    const original = error.config as RetryConfig | undefined
    const status = error.response?.status ?? 0
    const url = original?.url ?? ''

    if (status === 401 && original && !isAuthEndpoint(url)) {
      if (!original._retry) {
        const currentToken = getAccessToken()
        // 并发请求中若已有其他请求完成令牌刷新，直接用新令牌重试，避免二次轮换刷新令牌
        if (currentToken && original._sentToken && original._sentToken !== currentToken) {
          original._retry = true
          return http(original)
        }
        if (getRefreshToken()) {
          original._retry = true
          try {
            await refreshAccessToken()
            return http(original)
          } catch {
            expireSession()
            return Promise.reject(normalizeError(error))
          }
        }
        expireSession()
      } else {
        expireSession()
      }
    }
    return Promise.reject(normalizeError(error))
  },
)

export async function apiRequest<T>(config: AxiosRequestConfig): Promise<T> {
  try {
    const response = await http.request<ApiResponse<T>>(config)
    const body = response.data
    if (body.code !== 0) {
      throw new ApiError(body.message || '请求失败', response.status, body.code)
    }
    return body.data
  } catch (error) {
    if (error instanceof ApiError) throw error
    throw normalizeError(error as AxiosError<ApiResponse<unknown>>)
  }
}
