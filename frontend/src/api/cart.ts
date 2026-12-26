import type { CartView } from '../types'
import { apiRequest } from './http'

export function getCartApi(): Promise<CartView> {
  return apiRequest<CartView>({ url: '/cart', method: 'get' })
}

export function addCartItemApi(productId: number, quantity: number, skuId?: number): Promise<CartView> {
  return apiRequest<CartView>({
    url: '/cart/items',
    method: 'post',
    data: { productId, skuId, quantity },
  })
}

export function updateCartItemApi(skuId: number, quantity: number): Promise<CartView> {
  return apiRequest<CartView>({
    url: `/cart/items/${skuId}`,
    method: 'put',
    data: { quantity },
  })
}

export function removeCartItemApi(skuId: number): Promise<void> {
  return apiRequest<void>({ url: `/cart/items/${skuId}`, method: 'delete' })
}

export function clearCartApi(): Promise<void> {
  return apiRequest<void>({ url: '/cart', method: 'delete' })
}
