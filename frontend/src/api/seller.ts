import type {
  AdminReview,
  InventoryView,
  PageResult,
  Product,
  SellerOrderStatsView,
  SellerOrderView,
  SkuStockView,
} from '../types'
import type { ProductCreatePayload, ProductUpdatePayload } from './admin'
import { apiRequest } from './http'

export interface SellerProductQuery {
  page: number
  size: number
  categoryId?: number
  keyword?: string
  status?: string
}

export interface SellerReviewQuery {
  page: number
  size: number
  productId?: number
  rating?: number
  keyword?: string
  replied?: boolean
}

export interface SellerOrderQuery {
  page: number
  size: number
  status?: string
  keyword?: string
}

export function sellerListOrdersApi(params: SellerOrderQuery): Promise<PageResult<SellerOrderView>> {
  return apiRequest<PageResult<SellerOrderView>>({ url: '/seller/orders', method: 'get', params })
}

export function sellerOrderStatsApi(): Promise<SellerOrderStatsView> {
  return apiRequest<SellerOrderStatsView>({ url: '/seller/orders/stats', method: 'get' })
}

export function sellerExportOrdersApi(params: {
  status?: string
  keyword?: string
}): Promise<{ filename: string; content: string }> {
  return apiRequest<{ filename: string; content: string }>({
    url: '/seller/orders/export',
    method: 'get',
    params,
  })
}

export interface ShipOrderPayload {
  logisticsCompany: string
  logisticsNo: string
}

export function sellerShipOrderApi(
  subOrderId: number,
  data: ShipOrderPayload,
): Promise<SellerOrderView> {
  return apiRequest<SellerOrderView>({
    url: `/seller/orders/${subOrderId}/ship`,
    method: 'post',
    data,
  })
}

export function sellerListProductsApi(params: SellerProductQuery): Promise<PageResult<Product>> {
  return apiRequest<PageResult<Product>>({ url: '/seller/products', method: 'get', params })
}

export function sellerCreateProductApi(data: ProductCreatePayload): Promise<Product> {
  return apiRequest<Product>({ url: '/seller/products', method: 'post', data })
}

export function sellerGetProductApi(id: number): Promise<Product> {
  return apiRequest<Product>({ url: `/seller/products/${id}`, method: 'get' })
}

export function sellerUpdateProductApi(id: number, data: ProductUpdatePayload): Promise<Product> {
  return apiRequest<Product>({ url: `/seller/products/${id}`, method: 'put', data })
}

export function sellerUpdateProductStatusApi(
  id: number,
  status: 'ON_SALE' | 'OFF_SHELF',
): Promise<Product> {
  return apiRequest<Product>({
    url: `/seller/products/${id}/status`,
    method: 'patch',
    data: { status },
  })
}

export function sellerGetInventoryApi(id: number): Promise<InventoryView> {
  return apiRequest<InventoryView>({ url: `/seller/products/${id}/inventory`, method: 'get' })
}

export function sellerUpdateInventoryApi(id: number, stock: number): Promise<InventoryView> {
  return apiRequest<InventoryView>({
    url: `/seller/products/${id}/inventory`,
    method: 'put',
    data: { stock },
  })
}

export function sellerUpdateSkuInventoryApi(
  productId: number,
  skuId: number,
  stock: number,
): Promise<SkuStockView> {
  return apiRequest<SkuStockView>({
    url: `/seller/products/${productId}/skus/${skuId}/inventory`,
    method: 'put',
    data: { stock },
  })
}

export function sellerBatchUpdateProductStatusApi(
  ids: number[],
  status: 'ON_SALE' | 'OFF_SHELF',
): Promise<{ updated: number }> {
  return apiRequest<{ updated: number }>({
    url: '/seller/products/batch-status',
    method: 'post',
    data: { ids, status },
  })
}

export function sellerBatchAdjustStockApi(
  ids: number[],
  mode: 'INCREASE' | 'DECREASE' | 'SET',
  value: number,
): Promise<{ updatedProducts: number; updatedSkus: number }> {
  return apiRequest<{ updatedProducts: number; updatedSkus: number }>({
    url: '/seller/products/batch-stock',
    method: 'post',
    data: { ids, mode, value },
  })
}

export function sellerListReviewsApi(params: SellerReviewQuery): Promise<PageResult<AdminReview>> {
  return apiRequest<PageResult<AdminReview>>({ url: '/seller/reviews', method: 'get', params })
}

export function sellerReplyReviewApi(id: number, content: string): Promise<AdminReview> {
  return apiRequest<AdminReview>({
    url: `/seller/reviews/${id}/reply`,
    method: 'put',
    data: { content },
  })
}

export function sellerDeleteReviewReplyApi(id: number): Promise<AdminReview> {
  return apiRequest<AdminReview>({ url: `/seller/reviews/${id}/reply`, method: 'delete' })
}
