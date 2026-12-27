import type {
  PageResult,
  PointsActionView,
  PointsGameSpinView,
  PointsLedgerView,
  PointsOverview,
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
