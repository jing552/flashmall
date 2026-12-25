import type { SellerApplicationView } from '../types'
import { apiRequest } from './http'

export interface SellerApplicationPayload {
  shopName: string
  description?: string
}

export function getMySellerApplicationApi(): Promise<SellerApplicationView | null> {
  return apiRequest<SellerApplicationView | null>({ url: '/seller-applications/me', method: 'get' })
}

export function submitSellerApplicationApi(data: SellerApplicationPayload): Promise<SellerApplicationView> {
  return apiRequest<SellerApplicationView>({ url: '/seller-applications', method: 'post', data })
}
