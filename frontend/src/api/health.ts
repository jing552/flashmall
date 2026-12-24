import { http, type ApiResponse } from './http'

export interface HealthData {
  status: string
  service: string
}

export async function getHealth(): Promise<HealthData> {
  const { data } = await http.get<ApiResponse<HealthData>>('/health')
  if (data.code !== 0) {
    throw new Error(data.message)
  }
  return data.data
}
