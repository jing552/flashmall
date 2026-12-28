import type { OrderReturnView, PageResult } from '../types'
import { apiRequest } from './http'

export interface ApplyReturnPayload {
  quantity: number
  reason: string
  description?: string
}

export interface ShipReturnPayload {
  logisticsCompany: string
  logisticsNo: string
}

export interface ReturnQuery {
  page: number
  size: number
  status?: string
  keyword?: string
  shopId?: number
}

export function applyReturnApi(
  orderId: number,
  itemId: number,
  data: ApplyReturnPayload,
): Promise<OrderReturnView> {
  return apiRequest<OrderReturnView>({
    url: `/orders/${orderId}/items/${itemId}/returns`,
    method: 'post',
    data,
  })
}

export function listMyReturnsApi(params: ReturnQuery): Promise<PageResult<OrderReturnView>> {
  return apiRequest<PageResult<OrderReturnView>>({ url: '/returns', method: 'get', params })
}

export function cancelReturnApi(id: number): Promise<OrderReturnView> {
  return apiRequest<OrderReturnView>({ url: `/returns/${id}/cancel`, method: 'post' })
}

export function shipReturnApi(id: number, data: ShipReturnPayload): Promise<OrderReturnView> {
  return apiRequest<OrderReturnView>({ url: `/returns/${id}/ship`, method: 'post', data })
}

export function sellerListReturnsApi(params: ReturnQuery): Promise<PageResult<OrderReturnView>> {
  return apiRequest<PageResult<OrderReturnView>>({ url: '/seller/returns', method: 'get', params })
}

export function sellerApproveReturnApi(id: number): Promise<OrderReturnView> {
  return apiRequest<OrderReturnView>({ url: `/seller/returns/${id}/approve`, method: 'post' })
}

export function sellerRejectReturnApi(id: number, reason: string): Promise<OrderReturnView> {
  return apiRequest<OrderReturnView>({
    url: `/seller/returns/${id}/reject`,
    method: 'post',
    data: { reason },
  })
}

export function sellerReceiveReturnApi(id: number): Promise<OrderReturnView> {
  return apiRequest<OrderReturnView>({ url: `/seller/returns/${id}/receive`, method: 'post' })
}

export function adminListReturnsApi(params: ReturnQuery): Promise<PageResult<OrderReturnView>> {
  return apiRequest<PageResult<OrderReturnView>>({ url: '/admin/returns', method: 'get', params })
}
