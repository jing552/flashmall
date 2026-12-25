import type { CreateOrderResponse, OrderView, PageResult, PaymentView } from '../types'
import { apiRequest } from './http'

export interface OrderItemPayload {
  productId: number
  quantity: number
}

export interface CreateOrderPayload {
  items: OrderItemPayload[]
  receiverName: string
  receiverPhone: string
  receiverAddress: string
  userCouponId?: number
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

export function getOrderApi(id: number): Promise<OrderView> {
  return apiRequest<OrderView>({ url: `/orders/${id}`, method: 'get' })
}

export function payOrderApi(id: number): Promise<PaymentView> {
  return apiRequest<PaymentView>({ url: `/orders/${id}/pay`, method: 'post' })
}

export function cancelOrderApi(id: number): Promise<OrderView> {
  return apiRequest<OrderView>({ url: `/orders/${id}/cancel`, method: 'post' })
}

export function confirmOrderApi(id: number): Promise<OrderView> {
  return apiRequest<OrderView>({ url: `/orders/${id}/confirm`, method: 'post' })
}
