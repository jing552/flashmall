import type { PageResult, SiteContent } from '../types'
import { apiRequest } from './http'

export interface SiteContentPayload {
  type: 'BANNER' | 'ANNOUNCEMENT' | 'POPUP'
  title: string
  subtitle?: string
  content?: string
  imageUrl?: string
  linkUrl?: string
  linkText?: string
  sortOrder: number
  enabled: boolean
  startAt?: string | null
  endAt?: string | null
}

export interface AdminSiteContentQuery {
  page: number
  size: number
  type?: string
  keyword?: string
  enabled?: boolean
}

export function listPublicSiteContentsApi(type?: string): Promise<SiteContent[]> {
  return apiRequest<SiteContent[]>({
    url: '/site-contents',
    method: 'get',
    params: type ? { type } : {},
  })
}

export function adminListSiteContentsApi(params: AdminSiteContentQuery): Promise<PageResult<SiteContent>> {
  return apiRequest<PageResult<SiteContent>>({ url: '/admin/site-contents', method: 'get', params })
}

export function adminCreateSiteContentApi(data: SiteContentPayload): Promise<SiteContent> {
  return apiRequest<SiteContent>({ url: '/admin/site-contents', method: 'post', data })
}

export function adminUpdateSiteContentApi(id: number, data: SiteContentPayload): Promise<SiteContent> {
  return apiRequest<SiteContent>({ url: `/admin/site-contents/${id}`, method: 'put', data })
}

export function adminSetSiteContentStatusApi(id: number, enabled: boolean): Promise<SiteContent> {
  return apiRequest<SiteContent>({
    url: `/admin/site-contents/${id}/status`,
    method: 'patch',
    data: { enabled },
  })
}

export function adminDeleteSiteContentApi(id: number): Promise<void> {
  return apiRequest<void>({ url: `/admin/site-contents/${id}`, method: 'delete' })
}
