import { apiRequest } from './http'

export function uploadImageApi(file: File): Promise<{ url: string }> {
  const form = new FormData()
  form.append('file', file)
  return apiRequest<{ url: string }>({ url: '/uploads/images', method: 'post', data: form })
}
