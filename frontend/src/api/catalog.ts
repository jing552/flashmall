import type { Category, PageResult, Product, ShopPublicView } from '../types'
import { apiRequest } from './http'

export type ProductSort = 'default' | 'newest' | 'sales_desc' | 'price_asc' | 'price_desc'

export interface ProductQuery {
  page?: number
  size?: number
  categoryId?: number
  shopId?: number
  keyword?: string
  sort?: ProductSort
  minPrice?: number
  maxPrice?: number
  inStockOnly?: boolean
}

export function listCategoriesApi(): Promise<Category[]> {
  return apiRequest<Category[]>({ url: '/categories', method: 'get' })
}

export function listProductsApi(params: ProductQuery): Promise<PageResult<Product>> {
  return apiRequest<PageResult<Product>>({ url: '/products', method: 'get', params })
}

export function getProductApi(id: number): Promise<Product> {
  return apiRequest<Product>({ url: `/products/${id}`, method: 'get' })
}

export function getShopApi(id: number): Promise<ShopPublicView> {
  return apiRequest<ShopPublicView>({ url: `/shops/${id}`, method: 'get' })
}

export function listShopsApi(keyword = ''): Promise<ShopPublicView[]> {
  return apiRequest<ShopPublicView[]>({
    url: '/shops',
    method: 'get',
    params: keyword ? { keyword } : {},
  })
}

export function listRecommendationsApi(
  keywords: string[] = [],
  limit = 16,
): Promise<Product[]> {
  return apiRequest<Product[]>({
    url: '/products/recommendations',
    method: 'get',
    params: {
      limit,
      ...(keywords.length > 0 ? { keywords: keywords.join(',') } : {}),
    },
  })
}
