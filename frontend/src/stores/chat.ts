import { ref } from 'vue'
import { defineStore } from 'pinia'
import { unreadCountApi } from '../api/chat'
import { useAuthStore } from './auth'

export const useChatStore = defineStore('chat', () => {
  const buyerUnread = ref(0)
  const sellerUnread = ref(0)

  async function fetchBuyerUnread(): Promise<void> {
    const auth = useAuthStore()
    if (!auth.isLoggedIn || !auth.isBuyer) {
      buyerUnread.value = 0
      return
    }
    try {
      const result = await unreadCountApi('buyer')
      buyerUnread.value = Number(result.count ?? 0)
    } catch {
      // 未读数失败不影响页面浏览
    }
  }

  async function fetchSellerUnread(): Promise<void> {
    const auth = useAuthStore()
    if (!auth.isLoggedIn || !auth.canAccessSeller) {
      sellerUnread.value = 0
      return
    }
    try {
      const result = await unreadCountApi('seller')
      sellerUnread.value = Number(result.count ?? 0)
    } catch {
      // 未读数失败不影响后台使用
    }
  }

  function setBuyerUnread(value: number): void {
    buyerUnread.value = Math.max(0, value)
  }

  function setSellerUnread(value: number): void {
    sellerUnread.value = Math.max(0, value)
  }

  function reset(): void {
    buyerUnread.value = 0
    sellerUnread.value = 0
  }

  return {
    buyerUnread,
    sellerUnread,
    fetchBuyerUnread,
    fetchSellerUnread,
    setBuyerUnread,
    setSellerUnread,
    reset,
  }
})
