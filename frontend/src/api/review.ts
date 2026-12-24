import type { ProductReviewsView } from '../types'
import { apiRequest } from './http'

export interface CreateReviewPayload {
  rating: number
  content: string
}

export function listProductReviewsApi(
  productId: number,
  page: number,
  size: number,
): Promise<ProductReviewsView> {
  return apiRequest<ProductReviewsView>({
    url: `/products/${productId}/reviews`,
    method: 'get',
    params: { page, size },
  })
}

export function createReviewApi(
  orderId: number,
  itemId: number,
  data: CreateReviewPayload,
): Promise<void> {
  return apiRequest<void>({
    url: `/orders/${orderId}/items/${itemId}/review`,
    method: 'post',
    data,
  })
}
