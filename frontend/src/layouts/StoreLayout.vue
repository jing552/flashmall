<script setup lang="ts">
import { onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { listCategoriesApi } from '../api/catalog'
import { useAuthStore } from '../stores/auth'
import { useCartStore } from '../stores/cart'
import { useChatStore } from '../stores/chat'
import { confirmDialog } from '../utils/dialog'
import { firstChar } from '../utils/format'
import type { Category } from '../types'

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()
const cart = useCartStore()
const chatStore = useChatStore()

const categories = ref<Category[]>([])
const searchText = ref('')

let unreadTimer: number | undefined

function refreshBuyerUnread() {
  if (auth.isLoggedIn && auth.isBuyer) {
    void chatStore.fetchBuyerUnread()
  }
}

onMounted(async () => {
  refreshBuyerUnread()
  unreadTimer = window.setInterval(refreshBuyerUnread, 15000)
  try {
    categories.value = await listCategoriesApi()
  } catch {
    categories.value = []
  }
})

onBeforeUnmount(() => {
  if (unreadTimer !== undefined) window.clearInterval(unreadTimer)
})

watch(
  () => route.fullPath,
  () => {
    if (route.name === 'home') {
      searchText.value = typeof route.query.keyword === 'string' ? route.query.keyword : ''
    }
    refreshBuyerUnread()
  },
  { immediate: true },
)

watch(
  () => [auth.isLoggedIn, auth.user?.role],
  () => refreshBuyerUnread(),
)

function submitSearch() {
  const keyword = searchText.value.trim()
  router.push({ name: 'home', query: keyword ? { keyword } : {} })
}

function handleClear() {
  searchText.value = ''
  if (route.name === 'home' && typeof route.query.keyword === 'string') {
    const query: Record<string, string> = {}
    if (typeof route.query.categoryId === 'string') {
      query.categoryId = route.query.categoryId
    }
    router.push({ name: 'home', query })
  }
}

function goCategory(command: string | number | object) {
  const value = String(command)
  router.push({ name: 'home', query: value ? { categoryId: value } : {} })
}

async function handleLogout() {
  const ok = await confirmDialog('确定退出登录吗？', '退出登录', 'warning')
  if (!ok) return
  await auth.logout()
  chatStore.reset()
  ElMessage.success('已退出登录')
  if (route.meta.requiresAuth || route.meta.requiresAdmin || route.meta.requiresSeller) {
    router.replace({ name: 'home' })
  }
}

function handleUserCommand(command: string | number | object) {
  const value = String(command)
  if (value === 'account') {
    router.push({ name: 'account-profile' })
  } else if (value === 'favorites') {
    router.push({ name: 'account-favorites' })
  } else if (value === 'orders') {
    router.push({ name: 'orders' })
  } else if (value === 'cart') {
    router.push({ name: 'cart' })
  } else if (value === 'messages') {
    router.push({ name: 'messages' })
  } else if (value === 'seller') {
    router.push({ name: 'seller-products' })
  } else if (value === 'admin') {
    router.push({ name: 'admin-dashboard' })
  } else if (value === 'logout') {
    void handleLogout()
  }
}
</script>

<template>
  <div class="store-layout">
    <header class="store-header">
      <div class="store-header-inner">
        <router-link :to="{ name: 'home' }" class="store-brand">
          <span class="brand-bolt">⚡</span>
          <span class="brand-name">FlashMall</span>
        </router-link>

        <form class="store-search" role="search" @submit.prevent="submitSearch">
          <el-input
            v-model="searchText"
            placeholder="搜索商品名称，例如：键盘"
            clearable
            @clear="handleClear"
          >
            <template #append>
              <el-button native-type="submit" type="primary">搜索</el-button>
            </template>
          </el-input>
        </form>

        <nav class="store-nav">
          <router-link
            :to="{ name: 'home' }"
            class="store-nav-link"
            :class="{ active: route.name === 'home' }"
          >
            首页
          </router-link>

          <el-dropdown trigger="click" @command="goCategory">
            <span class="store-nav-link nav-dropdown">商品分类<span class="caret">▾</span></span>
            <template #dropdown>
              <el-dropdown-menu>
                <el-dropdown-item command="">全部商品</el-dropdown-item>
                <el-dropdown-item v-for="category in categories" :key="category.id" :command="String(category.id)">
                  {{ category.name }}
                </el-dropdown-item>
              </el-dropdown-menu>
            </template>
          </el-dropdown>

          <template v-if="!auth.isLoggedIn || auth.isBuyer">
            <router-link
              :to="{ name: 'orders' }"
              class="store-nav-link"
              :class="{ active: route.name === 'orders' || route.name === 'order-detail' }"
            >
              我的订单
            </router-link>

            <router-link
              :to="{ name: 'cart' }"
              class="store-nav-link store-cart-link"
              :class="{ active: route.name === 'cart' }"
            >
              购物车
              <span v-if="cart.totalQuantity > 0" class="cart-badge">
                {{ cart.totalQuantity > 99 ? '99+' : cart.totalQuantity }}
              </span>
            </router-link>

            <router-link
              v-if="auth.isBuyer"
              :to="{ name: 'messages' }"
              class="store-nav-link store-cart-link"
              :class="{ active: route.name === 'messages' }"
            >
              消息
              <span v-if="chatStore.buyerUnread > 0" class="cart-badge">
                {{ chatStore.buyerUnread > 99 ? '99+' : chatStore.buyerUnread }}
              </span>
            </router-link>
          </template>

          <el-dropdown v-if="auth.isLoggedIn" trigger="click" @command="handleUserCommand">
            <span class="store-user">
              <span class="avatar">{{ firstChar(auth.displayName) }}</span>
              <span class="store-user-name">{{ auth.displayName }}</span>
              <span class="caret">▾</span>
            </span>
            <template #dropdown>
              <el-dropdown-menu>
                <template v-if="auth.isBuyer">
                  <el-dropdown-item command="account">个人中心</el-dropdown-item>
                  <el-dropdown-item command="favorites">我的收藏</el-dropdown-item>
                  <el-dropdown-item command="messages">我的消息</el-dropdown-item>
                  <el-dropdown-item command="orders" divided>我的订单</el-dropdown-item>
                  <el-dropdown-item command="cart">购物车</el-dropdown-item>
                  <el-dropdown-item command="logout" divided>退出登录</el-dropdown-item>
                </template>
                <template v-else>
                  <el-dropdown-item v-if="auth.canAccessSeller" command="seller">卖家后台</el-dropdown-item>
                  <el-dropdown-item v-if="auth.isAdmin" command="admin" :divided="auth.canAccessSeller">
                    平台管理后台
                  </el-dropdown-item>
                  <el-dropdown-item command="logout" divided>退出登录</el-dropdown-item>
                </template>
              </el-dropdown-menu>
            </template>
          </el-dropdown>

          <div v-else class="store-auth-links">
            <el-button text @click="router.push({ name: 'login-buyer' })">登录</el-button>
            <el-button type="primary" round size="small" @click="router.push({ name: 'register' })">
              注册
            </el-button>
          </div>
        </nav>
      </div>
    </header>

    <main class="store-main">
      <router-view />
    </main>

    <footer class="store-footer">
      <div class="store-footer-inner">
        <span>⚡ FlashMall · 闪电好物</span>
        <span>高并发电商作品集 · 模拟支付，仅供演示</span>
      </div>
    </footer>
  </div>
</template>
