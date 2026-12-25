import type {
  AddressPayload,
  AddressView,
  FavoriteStatusView,
  FavoriteView,
  PageResult,
  UserProfile,
} from '../types'
import { apiRequest } from './http'

export function getUserProfileApi(): Promise<UserProfile> {
  return apiRequest<UserProfile>({ url: '/user/profile', method: 'get' })
}

export function updateUserProfileApi(data: { nickname: string }): Promise<UserProfile> {
  return apiRequest<UserProfile>({ url: '/user/profile', method: 'put', data })
}

export function changePasswordApi(data: { oldPassword: string; newPassword: string }): Promise<void> {
  return apiRequest<void>({ url: '/user/password', method: 'put', data })
}

export function listAddressesApi(): Promise<AddressView[]> {
  return apiRequest<AddressView[]>({ url: '/user/addresses', method: 'get' })
}

export function createAddressApi(data: AddressPayload): Promise<AddressView> {
  return apiRequest<AddressView>({ url: '/user/addresses', method: 'post', data })
}

export function updateAddressApi(id: number, data: AddressPayload): Promise<AddressView> {
  return apiRequest<AddressView>({ url: `/user/addresses/${id}`, method: 'put', data })
}

export function deleteAddressApi(id: number): Promise<void> {
  return apiRequest<void>({ url: `/user/addresses/${id}`, method: 'delete' })
}

export function setDefaultAddressApi(id: number): Promise<AddressView> {
  return apiRequest<AddressView>({ url: `/user/addresses/${id}/default`, method: 'put' })
}

export function listFavoritesApi(params: { page: number; size: number }): Promise<PageResult<FavoriteView>> {
  return apiRequest<PageResult<FavoriteView>>({ url: '/favorites', method: 'get', params })
}

export function addFavoriteApi(productId: number): Promise<FavoriteStatusView> {
  return apiRequest<FavoriteStatusView>({ url: `/favorites/${productId}`, method: 'post' })
}

export function removeFavoriteApi(productId: number): Promise<FavoriteStatusView> {
  return apiRequest<FavoriteStatusView>({ url: `/favorites/${productId}`, method: 'delete' })
}

export function getFavoriteStatusApi(productId: number): Promise<FavoriteStatusView> {
  return apiRequest<FavoriteStatusView>({ url: `/favorites/${productId}/status`, method: 'get' })
}
