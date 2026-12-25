<script setup lang="ts">
import { onBeforeUnmount, onMounted, watch } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { useAuthStore } from './stores/auth'
import { useCartStore } from './stores/cart'

const auth = useAuthStore()
const cart = useCartStore()
const router = useRouter()

watch(
  () => auth.isLoggedIn,
  (loggedIn) => {
    if (loggedIn) {
      cart.fetchCart().catch(() => undefined)
    } else {
      cart.reset()
    }
  },
  { immediate: true },
)

function handleAuthExpired() {
  const wasLoggedIn = auth.isLoggedIn
  auth.clearAuth()
  cart.reset()
  const current = router.currentRoute.value
  if (current.meta.requiresAuth || current.meta.requiresAdmin || current.meta.requiresSeller) {
    const name = current.path.startsWith('/seller') || current.path.startsWith('/admin') ? 'login-seller' : 'login-buyer'
    router.replace({ name, query: { redirect: current.fullPath } })
  } else if (wasLoggedIn) {
    ElMessage.warning('登录已过期，请重新登录')
  }
}

window.addEventListener('flashmall:auth-expired', handleAuthExpired)

onMounted(() => {
  auth.restoreProfile()
})

onBeforeUnmount(() => {
  window.removeEventListener('flashmall:auth-expired', handleAuthExpired)
})
</script>

<template>
  <router-view />
</template>
