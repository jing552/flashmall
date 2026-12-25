import type { AuthResponse, UserInfo } from '../types'
import { apiRequest } from './http'

export interface LoginPayload {
  username: string
  password: string
}

export interface RegisterPayload {
  username: string
  password: string
  nickname?: string
}

export function loginApi(data: LoginPayload): Promise<AuthResponse> {
  return apiRequest<AuthResponse>({ url: '/auth/login', method: 'post', data })
}

export function registerApi(data: RegisterPayload): Promise<UserInfo> {
  return apiRequest<UserInfo>({ url: '/auth/register', method: 'post', data })
}

export function getMeApi(): Promise<UserInfo> {
  return apiRequest<UserInfo>({ url: '/auth/me', method: 'get' })
}

export function refreshTokenApi(refreshToken: string): Promise<AuthResponse> {
  return apiRequest<AuthResponse>({
    url: '/auth/refresh',
    method: 'post',
    data: { refreshToken },
  })
}

export function logoutApi(refreshToken?: string | null): Promise<void> {
  return apiRequest<void>({
    url: '/auth/logout',
    method: 'post',
    data: refreshToken ? { refreshToken } : {},
  })
}
