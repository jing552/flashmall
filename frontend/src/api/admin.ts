import type {
  AdminReview,
  Category,
  DashboardOverview,
  InventoryView,
  OrderView,
  PageResult,
  Product,
  SellerApplicationView,
  SellerView,
  SkuStockView,
} from '../types'
import { apiRequest } from './http'

export interface AdminProductQuery {
  page: number
  size: number
  categoryId?: number
  keyword?: string
  status?: string
}

export interface SkuPayload {
  specs: Array<{ name: string; value: string }>
  price: number
  stock: number
  imageUrl?: string
}

export interface ProductCreatePayload {
  categoryId: number
  name: string
  description: string
  imageUrl: string
  price: number
  stock: number
  skus?: SkuPayload[]
}

export interface ProductUpdatePayload {
  categoryId: number
  name: string
  description: string
  imageUrl: string
  price: number
  skus?: SkuPayload[]
}

export interface CategoryPayload {
  name: string
  sortOrder: number
}

export interface AdminOrderQuery {
  page: number
  size: number
  status?: string
  keyword?: string
}

export interface AdminReviewQuery {
  page: number
  size: number
  productId?: number
  rating?: number
  keyword?: string
  replied?: boolean
}

export function adminListProductsApi(params: AdminProductQuery): Promise<PageResult<Product>> {
  return apiRequest<PageResult<Product>>({ url: '/admin/products', method: 'get', params })
}

export function adminCreateProductApi(data: ProductCreatePayload): Promise<Product> {
  return apiRequest<Product>({ url: '/admin/products', method: 'post', data })
}

export function adminGetProductApi(id: number): Promise<Product> {
  return apiRequest<Product>({ url: `/admin/products/${id}`, method: 'get' })
}

export function adminUpdateProductApi(id: number, data: ProductUpdatePayload): Promise<Product> {
  return apiRequest<Product>({ url: `/admin/products/${id}`, method: 'put', data })
}

export function adminUpdateProductStatusApi(id: number, status: 'ON_SALE' | 'OFF_SHELF'): Promise<Product> {
  return apiRequest<Product>({
    url: `/admin/products/${id}/status`,
    method: 'patch',
    data: { status },
  })
}

export function adminGetInventoryApi(id: number): Promise<InventoryView> {
  return apiRequest<InventoryView>({ url: `/admin/products/${id}/inventory`, method: 'get' })
}

export function adminUpdateInventoryApi(id: number, stock: number): Promise<InventoryView> {
  return apiRequest<InventoryView>({
    url: `/admin/products/${id}/inventory`,
    method: 'put',
    data: { stock },
  })
}

export function adminUpdateSkuInventoryApi(
  productId: number,
  skuId: number,
  stock: number,
): Promise<SkuStockView> {
  return apiRequest<SkuStockView>({
    url: `/admin/products/${productId}/skus/${skuId}/inventory`,
    method: 'put',
    data: { stock },
  })
}

export function adminCreateCategoryApi(data: CategoryPayload): Promise<Category> {
  return apiRequest<Category>({ url: '/admin/categories', method: 'post', data })
}

export function adminUpdateCategoryApi(id: number, data: CategoryPayload): Promise<Category> {
  return apiRequest<Category>({ url: `/admin/categories/${id}`, method: 'put', data })
}

export function adminDeleteCategoryApi(id: number): Promise<void> {
  return apiRequest<void>({ url: `/admin/categories/${id}`, method: 'delete' })
}

export function adminListOrdersApi(params: AdminOrderQuery): Promise<PageResult<OrderView>> {
  return apiRequest<PageResult<OrderView>>({ url: '/admin/orders', method: 'get', params })
}

export function adminGetOrderApi(id: number): Promise<OrderView> {
  return apiRequest<OrderView>({ url: `/admin/orders/${id}`, method: 'get' })
}

export function adminShipOrderApi(id: number): Promise<OrderView> {
  return apiRequest<OrderView>({ url: `/admin/orders/${id}/ship`, method: 'post' })
}

export function adminListReviewsApi(params: AdminReviewQuery): Promise<PageResult<AdminReview>> {
  return apiRequest<PageResult<AdminReview>>({ url: '/admin/reviews', method: 'get', params })
}

export function adminReplyReviewApi(id: number, content: string): Promise<AdminReview> {
  return apiRequest<AdminReview>({
    url: `/admin/reviews/${id}/reply`,
    method: 'put',
    data: { content },
  })
}

export function adminDeleteReviewReplyApi(id: number): Promise<AdminReview> {
  return apiRequest<AdminReview>({ url: `/admin/reviews/${id}/reply`, method: 'delete' })
}

export function adminDashboardOverviewApi(): Promise<DashboardOverview> {
  return apiRequest<DashboardOverview>({ url: '/admin/dashboard/overview', method: 'get' })
}

export interface SellerCreatePayload {
  username: string
  password: string
  nickname?: string
  shopName: string
  description?: string
}

export function adminListSellersApi(params: {
  page: number
  size: number
  keyword?: string
}): Promise<PageResult<SellerView>> {
  return apiRequest<PageResult<SellerView>>({ url: '/admin/sellers', method: 'get', params })
}

export function adminCreateSellerApi(data: SellerCreatePayload): Promise<SellerView> {
  return apiRequest<SellerView>({ url: '/admin/sellers', method: 'post', data })
}

export interface SellerApplicationQuery {
  page: number
  size: number
  status?: string
  keyword?: string
}

export function adminListSellerApplicationsApi(
  params: SellerApplicationQuery,
): Promise<PageResult<SellerApplicationView>> {
  return apiRequest<PageResult<SellerApplicationView>>({
    url: '/admin/seller-applications',
    method: 'get',
    params,
  })
}

export function adminApproveSellerApplicationApi(id: number): Promise<SellerApplicationView> {
  return apiRequest<SellerApplicationView>({
    url: `/admin/seller-applications/${id}/approve`,
    method: 'post',
  })
}

export function adminRejectSellerApplicationApi(
  id: number,
  reviewRemark: string,
): Promise<SellerApplicationView> {
  return apiRequest<SellerApplicationView>({
    url: `/admin/seller-applications/${id}/reject`,
    method: 'post',
    data: { reviewRemark },
  })
}
