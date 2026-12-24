import type { CartView } from '../types'
import { apiRequest } from './http'

export function getCartApi(): Promise<CartView> {
  return apiRequest<CartView>({ url: '/cart', method: 'get' })
}

export function addCartItemApi(productId: number, quantity: number): Promise<CartView> {
  return apiRequest<CartView>({
    url: '/cart/items',
    method: 'post',
    data: { productId, quantity },
  })
}

export function updateCartItemApi(productId: number, quantity: number): Promise<CartView> {
  return apiRequest<CartView>({
    url: `/cart/items/${productId}`,
    method: 'put',
    data: { quantity },
  })
}

export function removeCartItemApi(productId: number): Promise<void> {
  return apiRequest<void>({ url: `/cart/items/${productId}`, method: 'delete' })
}

export function clearCartApi(): Promise<void> {
  return apiRequest<void>({ url: '/cart', method: 'delete' })
}
