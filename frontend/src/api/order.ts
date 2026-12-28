import type { CreateOrderResponse, OrderView, PageResult, PaymentView } from '../types'
import { apiRequest } from './http'

export interface OrderItemPayload {
  productId: number
  skuId: number
  quantity: number
}

export interface CreateOrderPayload {
  items: OrderItemPayload[]
  receiverName: string
  receiverPhone: string
  receiverAddress: string
  userCouponId?: number
  userCouponIds?: number[]
  seckillId?: number
}

export interface OrderQuery {
  page: number
  size: number
  status?: string
}

export function createOrderApi(data: CreateOrderPayload, idempotencyKey: string): Promise<CreateOrderResponse> {
  return apiRequest<CreateOrderResponse>({
    url: '/orders',
    method: 'post',
    data,
    headers: { 'Idempotency-Key': idempotencyKey },
  })
}

export function getOrderSubmissionApi(orderNo: string): Promise<CreateOrderResponse> {
  return apiRequest<CreateOrderResponse>({
    url: `/orders/submissions/${encodeURIComponent(orderNo)}`,
    method: 'get',
  })
}

export function listOrdersApi(params: OrderQuery): Promise<PageResult<OrderView>> {
  return apiRequest<PageResult<OrderView>>({ url: '/orders', method: 'get', params })
}

export function getActiveOrderCountApi(): Promise<{ count: number }> {
  return apiRequest<{ count: number }>({ url: '/orders/active-count', method: 'get' })
}

export function getOrderApi(id: number): Promise<OrderView> {
  return apiRequest<OrderView>({ url: `/orders/${id}`, method: 'get' })
}

function notifyOrdersChanged() {
  if (typeof window !== 'undefined') {
    window.dispatchEvent(new Event('flashmall:orders-changed'))
  }
}

export async function payOrderApi(id: number): Promise<PaymentView> {
  const result = await apiRequest<PaymentView>({ url: `/orders/${id}/pay`, method: 'post' })
  notifyOrdersChanged()
  return result
}

export async function cancelOrderApi(id: number): Promise<OrderView> {
  const result = await apiRequest<OrderView>({ url: `/orders/${id}/cancel`, method: 'post' })
  notifyOrdersChanged()
  return result
}

export async function confirmSubOrderApi(orderId: number, subOrderId: number): Promise<OrderView> {
  const result = await apiRequest<OrderView>({
    url: `/orders/${orderId}/sub-orders/${subOrderId}/confirm`,
    method: 'post',
  })
  notifyOrdersChanged()
  return result
}
