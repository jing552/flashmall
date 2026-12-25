<script setup lang="ts">
import { onBeforeUnmount, onMounted, watch } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { useAuthStore } from './stores/auth'
import { useCartStore } from './stores/cart'
import { useChatStore } from './stores/chat'
import { useNotificationStore } from './stores/notifications'

const AUTH_STORAGE_KEYS = new Set([
  'flashmall_access_token',
  'flashmall_refresh_token',
  'flashmall_user',
])

const auth = useAuthStore()
const cart = useCartStore()
const chatStore = useChatStore()
const notificationStore = useNotificationStore()
const router = useRouter()

watch(
  () => auth.isLoggedIn,
  (loggedIn) => {
    if (loggedIn) {
      if (auth.isBuyer) {
        cart.fetchCart().catch(() => undefined)
      } else {
        cart.reset()
      }
    } else {
      cart.reset()
      chatStore.reset()
      notificationStore.reset()
    }
  },
  { immediate: true },
)

function homeForRole(role: string | undefined): string {
  if (role === 'ADMIN') return '/admin/dashboard'
  if (role === 'SELLER') return '/seller/products'
  return '/'
}

function routeAllowedForRole(meta: Record<string, unknown>, role: string | undefined): boolean {
  if (meta.requiresAdmin) return role === 'ADMIN'
  if (meta.requiresSeller) return role === 'SELLER' || role === 'ADMIN'
  if (meta.requiresBuyer) return role === 'USER'
  if (meta.requiresAuth) return Boolean(role)
  return true
}

function handleAuthExpired() {
  const wasLoggedIn = auth.isLoggedIn
  auth.clearAuth()
  cart.reset()
  chatStore.reset()
  notificationStore.reset()
  const current = router.currentRoute.value
  if (current.meta.requiresAuth || current.meta.requiresAdmin || current.meta.requiresSeller) {
    const name = current.path.startsWith('/seller') || current.path.startsWith('/admin') ? 'login-seller' : 'login-buyer'
    router.replace({ name, query: { redirect: current.fullPath } })
  } else if (wasLoggedIn) {
    ElMessage.warning('登录已过期，请重新登录')
  }
}

function handleStorageSync(event: StorageEvent) {
  if (event.key !== null && !AUTH_STORAGE_KEYS.has(event.key)) return
  const wasLoggedIn = auth.isLoggedIn
  const previousRole = auth.user?.role
  auth.syncFromStorage()
  const loggedIn = auth.isLoggedIn
  const currentRole = auth.user?.role
  if (wasLoggedIn === loggedIn && previousRole === currentRole) return

  cart.reset()
  chatStore.reset()
  notificationStore.reset()
  const current = router.currentRoute.value

  if (!loggedIn) {
    if (
      current.meta.requiresAuth ||
      current.meta.requiresAdmin ||
      current.meta.requiresSeller ||
      current.meta.requiresBuyer
    ) {
      const name =
        current.path.startsWith('/seller') || current.path.startsWith('/admin')
          ? 'login-seller'
          : 'login-buyer'
      router.replace({ name, query: { redirect: current.fullPath } })
    }
    return
  }

  if (
    current.name === 'login-buyer' ||
    current.name === 'login-seller' ||
    current.name === 'register'
  ) {
    router.replace(homeForRole(currentRole))
    return
  }

  if (!routeAllowedForRole(current.meta as Record<string, unknown>, currentRole)) {
    ElMessage.warning(
      currentRole === 'USER'
        ? '当前浏览器已切换为买家账号，已返回商城'
        : '当前浏览器已切换为卖家/管理员账号，已返回对应后台',
    )
    router.replace(homeForRole(currentRole))
  } else if (auth.isBuyer) {
    cart.fetchCart().catch(() => undefined)
  }
}

window.addEventListener('flashmall:auth-expired', handleAuthExpired)
window.addEventListener('storage', handleStorageSync)

onMounted(() => {
  void auth.restoreProfile()
})

onBeforeUnmount(() => {
  window.removeEventListener('flashmall:auth-expired', handleAuthExpired)
  window.removeEventListener('storage', handleStorageSync)
})
</script>

<template>
  <router-view />
</template>
