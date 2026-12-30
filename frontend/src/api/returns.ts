import type {
  OrderReturnView,
  PageResult,
  ReturnReasonView,
  ReturnRejectTemplateView,
  SellerShopSettingsView,
} from '../types'
import { apiRequest } from './http'

export interface ApplyReturnPayload {
  quantity: number
  reason: string
  description?: string
  returnType?: 'RETURN_REFUND' | 'REFUND_ONLY'
  evidenceImages?: string[]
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

export interface ReturnReasonPayload {
  label: string
  sortOrder: number
  enabled: boolean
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

export function listReturnReasonsApi(): Promise<ReturnReasonView[]> {
  return apiRequest<ReturnReasonView[]>({ url: '/returns/reasons', method: 'get' })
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

export function uploadReturnEvidenceApi(file: File): Promise<{ url: string }> {
  const form = new FormData()
  form.append('file', file)
  return apiRequest<{ url: string }>({ url: '/uploads/returns', method: 'post', data: form })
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

export function adminListReturnReasonsApi(): Promise<ReturnReasonView[]> {
  return apiRequest<ReturnReasonView[]>({ url: '/admin/return-reasons', method: 'get' })
}

export function adminCreateReturnReasonApi(data: ReturnReasonPayload): Promise<ReturnReasonView> {
  return apiRequest<ReturnReasonView>({ url: '/admin/return-reasons', method: 'post', data })
}

export function adminUpdateReturnReasonApi(
  id: number,
  data: ReturnReasonPayload,
): Promise<ReturnReasonView> {
  return apiRequest<ReturnReasonView>({ url: `/admin/return-reasons/${id}`, method: 'put', data })
}

export function getSellerShopSettingsApi(): Promise<SellerShopSettingsView> {
  return apiRequest<SellerShopSettingsView>({ url: '/seller/shop', method: 'get' })
}

export interface SellerShopSettingsPayload {
  logoUrl?: string
  description?: string
  announcement?: string
  returnAddress?: string
  lowStockThreshold?: number
}

export function updateSellerShopSettingsApi(
  data: SellerShopSettingsPayload,
): Promise<SellerShopSettingsView> {
  return apiRequest<SellerShopSettingsView>({
    url: '/seller/shop',
    method: 'put',
    data,
  })
}

export function listReturnRejectTemplatesApi(): Promise<ReturnRejectTemplateView[]> {
  return apiRequest<ReturnRejectTemplateView[]>({
    url: '/seller/return-reject-templates',
    method: 'get',
  })
}

export function createReturnRejectTemplateApi(content: string): Promise<ReturnRejectTemplateView> {
  return apiRequest<ReturnRejectTemplateView>({
    url: '/seller/return-reject-templates',
    method: 'post',
    data: { content },
  })
}

export function updateReturnRejectTemplateApi(
  id: number,
  content: string,
): Promise<ReturnRejectTemplateView> {
  return apiRequest<ReturnRejectTemplateView>({
    url: `/seller/return-reject-templates/${id}`,
    method: 'put',
    data: { content },
  })
}

export function deleteReturnRejectTemplateApi(id: number): Promise<void> {
  return apiRequest<void>({
    url: `/seller/return-reject-templates/${id}`,
    method: 'delete',
  })
}
