import { apiRequest } from './http'

export function listHotSearchApi(limit = 8): Promise<string[]> {
  return apiRequest<string[]>({
    url: '/search/hot',
    method: 'get',
    params: { limit },
  })
}

export function recordSearchApi(keyword: string): Promise<void> {
  return apiRequest<void>({
    url: '/search/records',
    method: 'post',
    data: { keyword },
  })
}
