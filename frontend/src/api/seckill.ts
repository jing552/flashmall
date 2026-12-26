import type {
  AdminSeckillView,
  PageResult,
  SeckillActivityView,
} from '../types'
import { apiRequest } from './http'

export function listSeckillActivitiesApi(): Promise<SeckillActivityView[]> {
  return apiRequest<SeckillActivityView[]>({ url: '/seckill/activities', method: 'get' })
}

export function getSeckillActivityApi(id: number): Promise<SeckillActivityView> {
  return apiRequest<SeckillActivityView>({ url: `/seckill/activities/${id}`, method: 'get' })
}

export interface AdminSeckillQuery {
  page: number
  size: number
  status?: string
  keyword?: string
}

export interface SeckillSavePayload {
  name: string
  productId: number
  skuId?: number
  seckillPrice: number
  totalQuantity: number
  perUserLimit: number
  startTime: string
  endTime: string
  description?: string
}

export function adminListSeckillApi(params: AdminSeckillQuery): Promise<PageResult<AdminSeckillView>> {
  return apiRequest<PageResult<AdminSeckillView>>({
    url: '/admin/seckill/activities',
    method: 'get',
    params,
  })
}

export function adminCreateSeckillApi(data: SeckillSavePayload): Promise<AdminSeckillView> {
  return apiRequest<AdminSeckillView>({ url: '/admin/seckill/activities', method: 'post', data })
}

export function adminUpdateSeckillApi(id: number, data: SeckillSavePayload): Promise<AdminSeckillView> {
  return apiRequest<AdminSeckillView>({ url: `/admin/seckill/activities/${id}`, method: 'put', data })
}

export function adminUpdateSeckillStatusApi(
  id: number,
  status: 'ENABLED' | 'DISABLED',
): Promise<AdminSeckillView> {
  return apiRequest<AdminSeckillView>({
    url: `/admin/seckill/activities/${id}/status`,
    method: 'patch',
    data: { status },
  })
}
