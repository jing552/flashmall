import { ref } from 'vue'
import { defineStore } from 'pinia'
import { unreadNotificationCountApi } from '../api/notifications'
import { useAuthStore } from './auth'

export const useNotificationStore = defineStore('notifications', () => {
  const unreadCount = ref(0)

  async function fetchUnread(): Promise<void> {
    const auth = useAuthStore()
    if (!auth.isLoggedIn) {
      unreadCount.value = 0
      return
    }
    try {
      const result = await unreadNotificationCountApi()
      unreadCount.value = Number(result.count ?? 0)
    } catch {
      // 未读数获取失败不影响页面浏览
    }
  }

  function setUnread(value: number): void {
    unreadCount.value = Math.max(0, value)
  }

  function reset(): void {
    unreadCount.value = 0
  }

  return { unreadCount, fetchUnread, setUnread, reset }
})
