<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { useAuthStore } from '../stores/auth'
import { useChatStore } from '../stores/chat'
import { confirmDialog } from '../utils/dialog'
import { firstChar } from '../utils/format'

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()
const chatStore = useChatStore()

const isSellerWorkspace = computed(() => route.path.startsWith('/seller'))
const pageTitle = computed(() => (typeof route.meta.title === 'string' ? route.meta.title : '工作台'))

const sellerMenuItems = [
  { path: '/seller/products', label: '商品管理' },
  { path: '/seller/reviews', label: '评价回复' },
  { path: '/seller/chat', label: '聊天消息' },
]

const adminMenuItems = [
  { path: '/admin/dashboard', label: '数据看板' },
  { path: '/admin/orders', label: '订单管理' },
  { path: '/admin/products', label: '商品管理' },
  { path: '/admin/categories', label: '分类管理' },
  { path: '/admin/reviews', label: '评价管理' },
  { path: '/admin/sellers', label: '卖家管理' },
]

const menuItems = computed(() => (isSellerWorkspace.value ? sellerMenuItems : adminMenuItems))
const brandRoute = computed(() =>
  isSellerWorkspace.value ? { name: 'seller-products' } : { name: 'admin-dashboard' },
)
const roleLabel = computed(() => (auth.user?.role === 'ADMIN' ? '管理员' : '卖家'))

let unreadTimer: number | undefined

function refreshSellerUnread() {
  if (isSellerWorkspace.value) {
    void chatStore.fetchSellerUnread()
  }
}

onMounted(() => {
  refreshSellerUnread()
  unreadTimer = window.setInterval(refreshSellerUnread, 15000)
})

onBeforeUnmount(() => {
  if (unreadTimer !== undefined) window.clearInterval(unreadTimer)
})

watch(
  () => route.fullPath,
  () => refreshSellerUnread(),
)

async function handleLogout() {
  const ok = await confirmDialog(
    isSellerWorkspace.value ? '确定退出卖家后台吗？' : '确定退出管理后台吗？',
    '退出登录',
    'warning',
  )
  if (!ok) return
  await auth.logout()
  chatStore.reset()
  ElMessage.success('已退出登录')
  await router.replace({ name: 'login-seller' })
}
</script>

<template>
  <div class="admin-layout">
    <aside class="admin-sidebar">
      <router-link :to="brandRoute" class="admin-brand">
        <span class="admin-brand-bolt">⚡</span>
        <span class="admin-brand-text">
          <strong>FlashMall</strong>
          <small>{{ isSellerWorkspace ? '卖家后台' : '管理后台' }}</small>
        </span>
      </router-link>

      <el-menu :default-active="route.path" router class="admin-menu">
        <el-menu-item v-for="item in menuItems" :key="item.path" :index="item.path">
          <span class="menu-dot"></span>
          <span>{{ item.label }}</span>
          <span
            v-if="item.path === '/seller/chat' && chatStore.sellerUnread > 0"
            class="menu-unread-badge"
          >
            {{ chatStore.sellerUnread > 99 ? '99+' : chatStore.sellerUnread }}
          </span>
        </el-menu-item>
      </el-menu>

      <div class="admin-sidebar-foot">
        <span>{{ isSellerWorkspace ? 'FlashMall Seller' : 'FlashMall Admin' }}</span>
        <small>{{ isSellerWorkspace ? '多店铺 · 经营工作台' : '简洁高效 · 运营工作台' }}</small>
      </div>
    </aside>

    <div class="admin-body">
      <header class="admin-header">
        <div class="admin-heading">
          <span class="admin-crumb">{{ isSellerWorkspace ? '卖家后台' : '管理后台' }}</span>
          <span class="admin-sep">/</span>
          <h1>{{ pageTitle }}</h1>
        </div>
        <div class="admin-header-actions">
          <el-button plain round size="small" @click="router.push('/')">返回商城</el-button>
          <div class="admin-user">
            <span class="avatar">{{ firstChar(auth.displayName) }}</span>
            <span class="admin-user-info">
              <strong>{{ auth.displayName }}</strong>
              <small>{{ roleLabel }}</small>
            </span>
          </div>
          <el-button text type="danger" @click="handleLogout">退出登录</el-button>
        </div>
      </header>

      <main class="admin-main">
        <router-view />
      </main>
    </div>
  </div>
</template>

<style scoped>
.menu-unread-badge {
  display: inline-grid;
  place-items: center;
  min-width: 20px;
  height: 20px;
  margin-left: auto;
  padding: 0 6px;
  border-radius: 999px;
  background: #f4511e;
  color: #fff;
  font-size: 11px;
  font-weight: 800;
  line-height: 1;
}
</style>
