import type {
  AdminPointsRedemptionView,
  AdminPointsRewardView,
  PageResult,
  PointsActionView,
  PointsAdjustView,
  PointsGameSpinView,
  PointsLedgerView,
  PointsOverview,
  PointsRedeemResult,
  PointsRedemptionView,
  PointsRewardView,
  PointsRulesView,
} from '../types'
import { apiRequest } from './http'

export function getPointsOverviewApi(): Promise<PointsOverview> {
  return apiRequest<PointsOverview>({ url: '/points/overview', method: 'get' })
}

export function listPointsLedgerApi(params: {
  page: number
  size: number
}): Promise<PageResult<PointsLedgerView>> {
  return apiRequest<PageResult<PointsLedgerView>>({ url: '/points/ledger', method: 'get', params })
}

export function checkInPointsApi(): Promise<PointsActionView> {
  return apiRequest<PointsActionView>({ url: '/points/checkin', method: 'post' })
}

export function spinPointsGameApi(): Promise<PointsGameSpinView> {
  return apiRequest<PointsGameSpinView>({ url: '/points/game/spin', method: 'post' })
}

export function listPointsRewardsApi(): Promise<PointsRewardView[]> {
  return apiRequest<PointsRewardView[]>({ url: '/points/rewards', method: 'get' })
}

export interface PointsRedeemPayload {
  rewardId: number
  addressId?: number
  receiverName?: string
  receiverPhone?: string
  receiverAddress?: string
}

export function redeemPointsRewardApi(data: PointsRedeemPayload): Promise<PointsRedeemResult> {
  return apiRequest<PointsRedeemResult>({ url: '/points/redemptions', method: 'post', data })
}

export function listMyPointsRedemptionsApi(params: {
  page: number
  size: number
}): Promise<PageResult<PointsRedemptionView>> {
  return apiRequest<PageResult<PointsRedemptionView>>({
    url: '/points/redemptions',
    method: 'get',
    params,
  })
}

export function confirmPointsRedemptionApi(id: number): Promise<PointsRedemptionView> {
  return apiRequest<PointsRedemptionView>({
    url: `/points/redemptions/${id}/confirm`,
    method: 'post',
  })
}

export interface AdminPointsRewardQuery {
  page: number
  size: number
  status?: string
  rewardType?: string
  keyword?: string
}

export interface PointsRewardSavePayload {
  name: string
  rewardType: 'COUPON' | 'PRODUCT'
  couponId?: number | null
  productId?: number | null
  description?: string
  pointsCost: number
  stock: number
  perUserLimit: number
  limitPeriod: 'NONE' | 'DAILY' | 'WEEKLY'
  sortOrder: number
}

export function adminListPointsRewardsApi(
  params: AdminPointsRewardQuery,
): Promise<PageResult<AdminPointsRewardView>> {
  return apiRequest<PageResult<AdminPointsRewardView>>({
    url: '/admin/points/rewards',
    method: 'get',
    params,
  })
}

export function adminCreatePointsRewardApi(
  data: PointsRewardSavePayload,
): Promise<AdminPointsRewardView> {
  return apiRequest<AdminPointsRewardView>({ url: '/admin/points/rewards', method: 'post', data })
}

export function adminUpdatePointsRewardApi(
  id: number,
  data: PointsRewardSavePayload,
): Promise<AdminPointsRewardView> {
  return apiRequest<AdminPointsRewardView>({
    url: `/admin/points/rewards/${id}`,
    method: 'put',
    data,
  })
}

export function adminUpdatePointsRewardStatusApi(
  id: number,
  status: 'ENABLED' | 'DISABLED',
): Promise<AdminPointsRewardView> {
  return apiRequest<AdminPointsRewardView>({
    url: `/admin/points/rewards/${id}/status`,
    method: 'patch',
    data: { status },
  })
}

export interface AdminPointsRedemptionQuery {
  page: number
  size: number
  status?: string
  keyword?: string
}

export function adminListPointsRedemptionsApi(
  params: AdminPointsRedemptionQuery,
): Promise<PageResult<AdminPointsRedemptionView>> {
  return apiRequest<PageResult<AdminPointsRedemptionView>>({
    url: '/admin/points/redemptions',
    method: 'get',
    params,
  })
}

export function adminShipPointsRedemptionApi(id: number): Promise<AdminPointsRedemptionView> {
  return apiRequest<AdminPointsRedemptionView>({
    url: `/admin/points/redemptions/${id}/ship`,
    method: 'post',
  })
}

export function adminGetPointsRulesApi(): Promise<PointsRulesView> {
  return apiRequest<PointsRulesView>({ url: '/admin/points/rules', method: 'get' })
}

export interface PointsRulesSavePayload {
  orderPointsPerYuan: number
  checkinRewards: number[]
  gameRewards: number[]
  gameDailyLimit: number
}

export function adminUpdatePointsRulesApi(
  data: PointsRulesSavePayload,
): Promise<PointsRulesView> {
  return apiRequest<PointsRulesView>({ url: '/admin/points/rules', method: 'put', data })
}

export interface PointsAdjustPayload {
  username: string
  points: number
  reason: string
}

export function adminAdjustPointsApi(data: PointsAdjustPayload): Promise<PointsAdjustView> {
  return apiRequest<PointsAdjustView>({ url: '/admin/points/adjust', method: 'post', data })
}
