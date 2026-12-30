<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { useAuthStore } from '../stores/auth'
import { useChatStore } from '../stores/chat'
import { useNotificationStore } from '../stores/notifications'
import { confirmDialog } from '../utils/dialog'
import { firstChar } from '../utils/format'

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()
const chatStore = useChatStore()
const notificationStore = useNotificationStore()

const isSellerWorkspace = computed(() => route.path.startsWith('/seller'))
const pageTitle = computed(() => (typeof route.meta.title === 'string' ? route.meta.title : '工作台'))

const sellerMenuItems = [
  { path: '/seller/products', label: '商品管理' },
  { path: '/seller/orders', label: '店铺订单' },
  { path: '/seller/returns', label: '退货管理' },
  { path: '/seller/ai-rule', label: '售后规则' },
  { path: '/seller/reviews', label: '评价回复' },
  { path: '/seller/chat', label: '聊天消息' },
  { path: '/seller/shop', label: '店铺设置' },
  { path: '/seller/notifications', label: '消息通知' },
]

const adminMenuItems = [
  { path: '/admin/dashboard', label: '数据看板' },
  { path: '/admin/orders', label: '订单管理' },
  { path: '/admin/returns', label: '退货管理' },
  { path: '/admin/products', label: '商品管理' },
  { path: '/admin/categories', label: '分类管理' },
  { path: '/admin/reviews', label: '评价管理' },
  { path: '/admin/sellers', label: '卖家管理' },
  { path: '/admin/contents', label: '内容运营' },
  { path: '/admin/coupons', label: '优惠券管理' },
  { path: '/admin/seckill', label: '秒杀活动' },
  { path: '/admin/points', label: '积分管理' },
  { path: '/admin/ai-knowledge', label: 'AI 知识库' },
]

function menuBadge(path: string): number {
  if (path === '/seller/chat') return chatStore.sellerUnread
  if (path === '/seller/notifications') return notificationStore.unreadCount
  return 0
}

const menuItems = computed(() => (isSellerWorkspace.value ? sellerMenuItems : adminMenuItems))
const brandRoute = computed(() =>
  isSellerWorkspace.value ? { name: 'seller-products' } : { name: 'admin-dashboard' },
)
const roleLabel = computed(() => (auth.user?.role === 'ADMIN' ? '管理员' : '卖家'))

let unreadTimer: number | undefined

function refreshSellerUnread() {
  if (!auth.isLoggedIn) {
    notificationStore.reset()
    return
  }
  void notificationStore.fetchUnread()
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
  notificationStore.reset()
  ElMessage.success('已退出登录')
  await router.replace({ name: 'login' })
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
            v-if="menuBadge(item.path) > 0"
            class="menu-unread-badge"
          >
            {{ menuBadge(item.path) > 99 ? '99+' : menuBadge(item.path) }}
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
          <router-link
            :to="isSellerWorkspace ? { name: 'seller-notifications' } : { name: 'admin-notifications' }"
            class="admin-notice-link"
            :class="{ active: route.name === 'seller-notifications' || route.name === 'admin-notifications' }"
            title="消息通知"
          >
            🔔
            <span v-if="notificationStore.unreadCount > 0" class="notice-badge">
              {{ notificationStore.unreadCount > 99 ? '99+' : notificationStore.unreadCount }}
            </span>
          </router-link>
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
.admin-notice-link {
  position: relative;
  display: inline-grid;
  place-items: center;
  width: 34px;
  height: 34px;
  border: 1px solid #efe3db;
  border-radius: 50%;
  background: #fff;
  font-size: 16px;
  text-decoration: none;
  transition: border-color 0.15s ease, background 0.15s ease;
}

.admin-notice-link:hover,
.admin-notice-link.active {
  border-color: #f5bda7;
  background: #fff4ee;
}

.notice-badge {
  position: absolute;
  top: -5px;
  right: -6px;
  display: inline-grid;
  place-items: center;
  min-width: 17px;
  height: 17px;
  padding: 0 4px;
  border-radius: 999px;
  background: #f4511e;
  color: #fff;
  font-size: 10px;
  font-weight: 800;
  line-height: 1;
}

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
