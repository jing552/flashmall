import type { NotificationItem, PageResult } from '../types'
import { apiRequest } from './http'

export function listNotificationsApi(params: {
  page: number
  size: number
  unreadOnly?: boolean
}): Promise<PageResult<NotificationItem>> {
  return apiRequest<PageResult<NotificationItem>>({
    url: '/notifications',
    method: 'get',
    params,
  })
}

export function unreadNotificationCountApi(): Promise<{ count: number }> {
  return apiRequest<{ count: number }>({ url: '/notifications/unread-count', method: 'get' })
}

export function markNotificationReadApi(id: number): Promise<NotificationItem> {
  return apiRequest<NotificationItem>({ url: `/notifications/${id}/read`, method: 'post' })
}

export function markAllNotificationsReadApi(): Promise<{ updated: number }> {
  return apiRequest<{ updated: number }>({ url: '/notifications/read-all', method: 'post' })
}
