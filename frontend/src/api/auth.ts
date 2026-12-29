import type { AuthResponse, UserInfo } from '../types'
import { apiRequest } from './http'

export interface LoginPayload {
  username: string
  password: string
}

export interface RegisterPayload {
  username: string
  phone: string
  smsCode: string
  password: string
  nickname?: string
}

export interface ResetPasswordPayload {
  phone: string
  smsCode: string
  newPassword: string
}

export interface SmsCodeResponse {
  expiresIn: number
  resendAfter: number
  demoCode: string
}

export function sendSmsCodeApi(phone: string): Promise<SmsCodeResponse> {
  return apiRequest<SmsCodeResponse>({
    url: '/auth/sms-code',
    method: 'post',
    data: { phone },
  })
}

export function sendPasswordResetCodeApi(phone: string): Promise<SmsCodeResponse> {
  return apiRequest<SmsCodeResponse>({
    url: '/auth/password-reset/sms-code',
    method: 'post',
    data: { phone },
  })
}

export function resetPasswordApi(data: ResetPasswordPayload): Promise<void> {
  return apiRequest<void>({
    url: '/auth/password-reset',
    method: 'post',
    data,
  })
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
