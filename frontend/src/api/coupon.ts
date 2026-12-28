import type {
  AdminCouponView,
  CheckoutCouponPreviewView,
  CheckoutCouponView,
  CouponScopeType,
  CouponView,
  PageResult,
  UserCouponView,
} from '../types'
import { apiRequest } from './http'

export function listCampaignCouponsApi(): Promise<CouponView[]> {
  return apiRequest<CouponView[]>({ url: '/coupons', method: 'get' })
}

export function claimCouponApi(couponId: number): Promise<UserCouponView> {
  return apiRequest<UserCouponView>({ url: `/coupons/${couponId}/claim`, method: 'post' })
}

export function listMyCouponsApi(): Promise<UserCouponView[]> {
  return apiRequest<UserCouponView[]>({ url: '/coupons/mine', method: 'get' })
}

export function listCheckoutCouponsApi(amount: number): Promise<CheckoutCouponView[]> {
  return apiRequest<CheckoutCouponView[]>({
    url: '/coupons/checkout',
    method: 'get',
    params: { amount },
  })
}

export interface ShopCouponSelectionPayload {
  shopId: number
  userCouponIds: number[]
}

export interface CheckoutCouponPreviewPayload {
  items: { productId: number; skuId: number; quantity: number }[]
  seckillId?: number
  shopCoupons?: ShopCouponSelectionPayload[]
}

export function previewCheckoutCouponsApi(
  data: CheckoutCouponPreviewPayload,
): Promise<CheckoutCouponPreviewView> {
  return apiRequest<CheckoutCouponPreviewView>({
    url: '/coupons/checkout/preview',
    method: 'post',
    data,
  })
}

export interface AdminCouponQuery {
  page: number
  size: number
  status?: string
  keyword?: string
  scopeType?: string
  stackable?: boolean
}

export interface CouponSavePayload {
  name: string
  thresholdAmount: number
  discountAmount: number
  scopeType?: CouponScopeType
  scopeId?: number | null
  stackable?: boolean
  excludeSeckill?: boolean
  totalQuantity: number
  claimStart: string
  claimEnd: string
  validStart: string
  validEnd: string
  description?: string
}

export function adminListCouponsApi(params: AdminCouponQuery): Promise<PageResult<AdminCouponView>> {
  return apiRequest<PageResult<AdminCouponView>>({ url: '/admin/coupons', method: 'get', params })
}

export function adminCreateCouponApi(data: CouponSavePayload): Promise<AdminCouponView> {
  return apiRequest<AdminCouponView>({ url: '/admin/coupons', method: 'post', data })
}

export function adminUpdateCouponApi(id: number, data: CouponSavePayload): Promise<AdminCouponView> {
  return apiRequest<AdminCouponView>({ url: `/admin/coupons/${id}`, method: 'put', data })
}

export function adminUpdateCouponStatusApi(
  id: number,
  status: 'ENABLED' | 'DISABLED',
): Promise<AdminCouponView> {
  return apiRequest<AdminCouponView>({
    url: `/admin/coupons/${id}/status`,
    method: 'patch',
    data: { status },
  })
}
