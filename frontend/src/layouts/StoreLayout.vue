<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { listPublicSiteContentsApi } from '../api/content'
import { getActiveOrderCountApi } from '../api/order'
import { listHotSearchApi, recordSearchApi } from '../api/search'
import { useAuthStore } from '../stores/auth'
import { useCartStore } from '../stores/cart'
import { useChatStore } from '../stores/chat'
import { useNotificationStore } from '../stores/notifications'
import { confirmDialog } from '../utils/dialog'
import { firstChar } from '../utils/format'
import {
  HOT_KEYWORDS,
  clearSearchHistory,
  readSearchHistory,
  rememberSearchHistory,
} from '../utils/searchHistory'
import type { SiteContent } from '../types'

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()
const cart = useCartStore()
const chatStore = useChatStore()
const notificationStore = useNotificationStore()

const searchText = ref('')
const searchFocused = ref(false)
const searchHistory = ref<string[]>(readSearchHistory())
const hotSearchKeywords = ref<string[]>([...HOT_KEYWORDS])
const announcements = ref<SiteContent[]>([])
const announcementDialogVisible = ref(false)
const announcementDismissed = ref(false)
const activeOrderCount = ref(0)

let unreadTimer: number | undefined
let searchBlurTimer: number | undefined

const hasAccountBadge = computed(() => {
  if (!auth.isLoggedIn) return false
  if (auth.isBuyer) {
    return (
      activeOrderCount.value > 0 ||
      cart.totalQuantity > 0 ||
      chatStore.buyerUnread > 0 ||
      notificationStore.unreadCount > 0
    )
  }
  return notificationStore.unreadCount > 0
})

async function refreshActiveOrderCount() {
  if (!auth.isLoggedIn || !auth.isBuyer) {
    activeOrderCount.value = 0
    return
  }
  try {
    const result = await getActiveOrderCountApi()
    activeOrderCount.value = result.count ?? 0
  } catch {
    // 角标刷新失败不影响商城浏览
  }
}

function refreshHeaderBadges() {
  if (!auth.isLoggedIn) {
    notificationStore.setUnread(0)
    chatStore.setBuyerUnread(0)
    activeOrderCount.value = 0
    return
  }
  void notificationStore.fetchUnread()
  if (auth.isBuyer) {
    void chatStore.fetchBuyerUnread()
    void refreshActiveOrderCount()
  } else {
    activeOrderCount.value = 0
  }
}

async function loadSiteContents() {
  try {
    const announcementList = await listPublicSiteContentsApi('ANNOUNCEMENT')
    announcements.value = announcementList
    announcementDismissed.value = isAnnouncementDismissed(announcementList[0])
  } catch {
    // 运营内容加载失败不阻塞商城浏览
  }
}

function openLink(link?: string) {
  const target = (link ?? '').trim()
  if (!target) return
  if (target.startsWith('http://') || target.startsWith('https://')) {
    window.open(target, '_blank', 'noopener,noreferrer')
  } else if (target.startsWith('/')) {
    router.push(target)
  }
}

function localDayKey(date: Date): string {
  const month = String(date.getMonth() + 1).padStart(2, '0')
  const day = String(date.getDate()).padStart(2, '0')
  return `${date.getFullYear()}-${month}-${day}`
}

function announcementDismissKey(announcement?: SiteContent): string {
  return `flashmall_announcement_closed_${announcement?.id ?? 'default'}_${localDayKey(new Date())}`
}

function isAnnouncementDismissed(announcement?: SiteContent): boolean {
  if (!announcement) return false
  try {
    return localStorage.getItem(announcementDismissKey(announcement)) === '1'
  } catch {
    return false
  }
}

function handleAnnouncementClick() {
  const first = announcements.value[0]
  if (!first) return
  if (first.linkUrl && first.linkUrl.trim()) {
    openLink(first.linkUrl)
    return
  }
  announcementDialogVisible.value = true
}

function closeAnnouncement() {
  const first = announcements.value[0]
  announcementDismissed.value = true
  if (!first) return
  try {
    localStorage.setItem(announcementDismissKey(first), '1')
  } catch {
    // 忽略本地存储异常
  }
}

function handleOrdersChanged() {
  void refreshActiveOrderCount()
}

onMounted(async () => {
  refreshHeaderBadges()
  unreadTimer = window.setInterval(refreshHeaderBadges, 15000)
  window.addEventListener('flashmall:orders-changed', handleOrdersChanged)
  void loadSiteContents()
  void loadHotSearch()
})

onBeforeUnmount(() => {
  if (unreadTimer !== undefined) window.clearInterval(unreadTimer)
  if (searchBlurTimer !== undefined) window.clearTimeout(searchBlurTimer)
  window.removeEventListener('flashmall:orders-changed', handleOrdersChanged)
})

watch(
  () => route.fullPath,
  () => {
    if (route.name === 'home') {
      searchText.value = ''
    } else if (route.name === 'search') {
      const keyword = typeof route.query.keyword === 'string' ? route.query.keyword.trim() : ''
      searchText.value = keyword
      if (keyword) {
        searchHistory.value = rememberSearchHistory(keyword)
      }
    }
    refreshHeaderBadges()
  },
  { immediate: true },
)

watch(
  () => [auth.isLoggedIn, auth.user?.role],
  () => refreshHeaderBadges(),
)

async function loadHotSearch() {
  try {
    const result = await listHotSearchApi(8)
    if (result.length > 0) {
      hotSearchKeywords.value = result
    }
  } catch {
    // 热搜接口不可用时保留静态兜底词
  }
}

function recordSearch(term: string) {
  const keyword = term.trim()
  if (!keyword) return
  void recordSearchApi(keyword).catch(() => undefined)
}

function openSearchPanel() {
  if (searchBlurTimer !== undefined) {
    window.clearTimeout(searchBlurTimer)
    searchBlurTimer = undefined
  }
  searchHistory.value = readSearchHistory()
  searchFocused.value = true
  void loadHotSearch()
}

function closeSearchPanelSoon() {
  if (searchBlurTimer !== undefined) window.clearTimeout(searchBlurTimer)
  searchBlurTimer = window.setTimeout(() => {
    searchFocused.value = false
    searchBlurTimer = undefined
  }, 150)
}

function submitSearch() {
  const keyword = searchText.value.trim()
  if (keyword) {
    searchHistory.value = rememberSearchHistory(keyword)
    recordSearch(keyword)
  }
  searchFocused.value = false
  router.push({ name: 'search', query: keyword ? { keyword } : {} })
}

function searchByKeyword(term: string) {
  searchText.value = term
  searchHistory.value = rememberSearchHistory(term)
  recordSearch(term)
  searchFocused.value = false
  router.push({ name: 'search', query: { keyword: term } })
}

function handleClearHistory() {
  clearSearchHistory()
  searchHistory.value = []
}

function handleClear() {
  searchText.value = ''
  if (route.name === 'search') {
    router.push({ name: 'home' })
  }
}

async function handleLogout() {
  const ok = await confirmDialog('确定退出登录吗？', '退出登录', 'warning')
  if (!ok) return
  await auth.logout()
  chatStore.reset()
  notificationStore.reset()
  ElMessage.success('已退出登录')
  if (
    route.meta.requiresAuth ||
    route.meta.requiresAdmin ||
    route.meta.requiresSeller ||
    route.meta.requiresBuyer
  ) {
    router.replace({ name: 'home' })
  }
}

function handleUserCommand(command: string | number | object) {
  const value = String(command)
  if (value === 'account') {
    router.push({ name: 'account-profile' })
  } else if (value === 'favorites') {
    router.push({ name: 'account-favorites' })
  } else if (value === 'coupons') {
    router.push({ name: 'account-coupons' })
  } else if (value === 'points') {
    router.push({ name: 'account-points' })
  } else if (value === 'orders') {
    router.push({ name: 'orders' })
  } else if (value === 'cart') {
    router.push({ name: 'cart' })
  } else if (value === 'messages') {
    router.push({ name: 'messages' })
  } else if (value === 'notifications') {
    router.push({ name: 'notifications' })
  } else if (value === 'seller-apply') {
    router.push({ name: 'account-seller-application' })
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
        <div class="store-header-left">
          <router-link :to="{ name: 'home' }" class="store-brand">
            <span class="brand-bolt">⚡</span>
            <span class="brand-name">FlashMall</span>
          </router-link>

          <nav class="store-nav-main" aria-label="商城导航">
            <router-link
              :to="{ name: 'home' }"
              class="store-nav-link"
              :class="{ active: route.name === 'home' }"
            >
              首页
            </router-link>

            <router-link
              :to="{ name: 'categories' }"
              class="store-nav-link"
              :class="{ active: route.name === 'categories' }"
            >
              商品分类
            </router-link>

            <router-link
              :to="{ name: 'shop-list' }"
              class="store-nav-link"
              :class="{ active: route.name === 'shop-list' || route.name === 'shop-home' }"
            >
              店铺
            </router-link>

            <router-link
              :to="{ name: 'sales-ranking' }"
              class="store-nav-link"
              :class="{ active: route.name === 'sales-ranking' }"
            >
              销量榜
            </router-link>

            <router-link
              :to="{ name: 'seckill' }"
              class="store-nav-link"
              :class="{ active: route.name === 'seckill' }"
            >
              秒杀
            </router-link>

            <router-link
              :to="{ name: 'campaign-year-end' }"
              class="store-nav-link store-campaign-link"
              :class="{ active: route.name === 'campaign-year-end' }"
            >
              领券中心
            </router-link>

          </nav>
        </div>

        <form class="store-search" role="search" @submit.prevent="submitSearch">
          <div class="store-search-field" @click="openSearchPanel">
            <el-input
              v-model="searchText"
              placeholder="搜索商品名称"
              clearable
              @focus="openSearchPanel"
              @blur="closeSearchPanelSoon"
              @keydown.esc="searchFocused = false"
              @clear="handleClear"
            >
              <template #append>
                <el-button native-type="submit" type="primary">搜索</el-button>
              </template>
            </el-input>
          </div>
          <transition name="search-panel-fade">
            <div v-if="searchFocused" class="search-suggest-panel" @mousedown.prevent>
              <div class="search-suggest-group">
                <div class="search-suggest-head">
                  <span class="search-suggest-title">最近搜索</span>
                  <button
                    v-if="searchHistory.length > 0"
                    type="button"
                    class="search-suggest-clear"
                    @click="handleClearHistory"
                  >
                    清空历史
                  </button>
                </div>
                <div v-if="searchHistory.length > 0" class="search-history-chips">
                  <button
                    v-for="term in searchHistory"
                    :key="term"
                    type="button"
                    class="search-history-chip"
                    :class="{ active: searchText.trim() === term }"
                    @click="searchByKeyword(term)"
                  >
                    {{ term }}
                  </button>
                </div>
                <p v-else class="search-suggest-empty">暂无搜索记录，看看大家都在搜什么</p>
              </div>

              <div class="search-suggest-group hot-search-group">
                <div class="search-suggest-head">
                  <span class="search-suggest-title">热搜榜</span>
                  <span class="search-suggest-sub">大家都在搜</span>
                </div>
                <div class="hot-search-list">
                  <button
                    v-for="(keyword, index) in hotSearchKeywords"
                    :key="keyword"
                    type="button"
                    class="hot-search-item"
                    :class="{ top: index < 3, active: searchText.trim() === keyword }"
                    @click="searchByKeyword(keyword)"
                  >
                    <span class="hot-search-rank">{{ index + 1 }}</span>
                    <span class="hot-search-term">{{ keyword }}</span>
                    <span v-if="index < 3" class="hot-search-badge">热</span>
                  </button>
                </div>
              </div>

              <div class="search-suggest-foot">
                <span>最多保留 8 条历史</span>
              </div>
            </div>
          </transition>
        </form>

        <div class="store-header-right">
          <el-dropdown v-if="auth.isLoggedIn" trigger="click" @command="handleUserCommand">
            <span class="store-user">
              <span class="avatar">{{ firstChar(auth.displayName) }}</span>
              <span v-if="hasAccountBadge" class="avatar-dot"></span>
              <span class="store-user-name">{{ auth.displayName }}</span>
              <span class="caret">▾</span>
            </span>
            <template #dropdown>
              <el-dropdown-menu>
                <template v-if="auth.isBuyer">
                  <el-dropdown-item command="account">个人中心</el-dropdown-item>
                  <el-dropdown-item command="favorites">我的收藏</el-dropdown-item>
                  <el-dropdown-item command="coupons">我的优惠券</el-dropdown-item>
                  <el-dropdown-item command="points">我的积分</el-dropdown-item>
                  <el-dropdown-item command="messages">
                    <span class="store-menu-row">
                      <span>我的聊天</span>
                      <span v-if="chatStore.buyerUnread > 0" class="store-menu-badge">
                        {{ chatStore.buyerUnread > 99 ? '99+' : chatStore.buyerUnread }}
                      </span>
                    </span>
                  </el-dropdown-item>
                  <el-dropdown-item command="notifications">
                    <span class="store-menu-row">
                      <span>消息通知</span>
                      <span v-if="notificationStore.unreadCount > 0" class="store-menu-badge">
                        {{ notificationStore.unreadCount > 99 ? '99+' : notificationStore.unreadCount }}
                      </span>
                    </span>
                  </el-dropdown-item>
                  <el-dropdown-item command="orders" divided>
                    <span class="store-menu-row">
                      <span>我的订单</span>
                      <span v-if="activeOrderCount > 0" class="store-menu-badge">
                        {{ activeOrderCount > 99 ? '99+' : activeOrderCount }}
                      </span>
                    </span>
                  </el-dropdown-item>
                  <el-dropdown-item command="cart">
                    <span class="store-menu-row">
                      <span>购物车</span>
                      <span v-if="cart.totalQuantity > 0" class="store-menu-badge">
                        {{ cart.totalQuantity > 99 ? '99+' : cart.totalQuantity }}
                      </span>
                    </span>
                  </el-dropdown-item>
                  <el-dropdown-item v-if="!auth.canAccessSeller" command="seller-apply" divided>
                    申请成为卖家
                  </el-dropdown-item>
                </template>
                <el-dropdown-item v-if="auth.canAccessSeller" command="seller" :divided="auth.isBuyer">
                  卖家后台
                </el-dropdown-item>
                <el-dropdown-item v-if="auth.isAdmin" command="admin" :divided="auth.isBuyer">
                  平台管理后台
                </el-dropdown-item>
                <el-dropdown-item v-if="!auth.isBuyer" command="notifications" divided>
                  <span class="store-menu-row">
                    <span>消息通知</span>
                    <span v-if="notificationStore.unreadCount > 0" class="store-menu-badge">
                      {{ notificationStore.unreadCount > 99 ? '99+' : notificationStore.unreadCount }}
                    </span>
                  </span>
                </el-dropdown-item>
                <el-dropdown-item command="logout" divided>退出登录</el-dropdown-item>
              </el-dropdown-menu>
            </template>
          </el-dropdown>

          <div v-else class="store-auth-links">
            <el-button text @click="router.push({ name: 'login' })">登录</el-button>
            <el-button type="primary" round size="small" @click="router.push({ name: 'register' })">
              注册
            </el-button>
          </div>
        </div>
      </div>
    </header>

    <div v-if="!announcementDismissed && announcements.length > 0" class="announcement-bar">
      <div class="announcement-inner">
        <button type="button" class="announcement-trigger" @click="handleAnnouncementClick">
          <span class="announcement-icon">📢</span>
          <span class="announcement-text">
            {{ announcements[0].title }}
            <span v-if="announcements.length > 1">等 {{ announcements.length }} 条公告</span>
          </span>
          <span class="announcement-more">查看详情 →</span>
        </button>
        <button
          type="button"
          class="announcement-close"
          aria-label="关闭公告"
          title="今日不再显示"
          @click="closeAnnouncement"
        >
          ×
        </button>
      </div>
    </div>

    <main class="store-main">
      <router-view />
    </main>

    <footer class="store-footer">
      <div class="store-footer-inner">
        <span>⚡ FlashMall · 闪电好物</span>
        <span>高并发电商作品集 · 模拟支付，仅供演示</span>
      </div>
    </footer>

    <el-dialog v-model="announcementDialogVisible" title="站点公告" width="580px">
      <div class="announcement-dialog-list">
        <article v-for="item in announcements" :key="item.id" class="announcement-dialog-item">
          <h4>{{ item.title }}</h4>
          <p>{{ item.content }}</p>
          <el-button
            v-if="item.linkUrl"
            link
            type="primary"
            @click="announcementDialogVisible = false; openLink(item.linkUrl)"
          >
            {{ item.linkText || '查看详情' }} →
          </el-button>
        </article>
      </div>
    </el-dialog>
  </div>
</template>

<style scoped>
.announcement-bar {
  border-bottom: 1px solid #f7e3d6;
  background: linear-gradient(90deg, #fff5ed, #fff9f4);
}

.announcement-inner {
  display: flex;
  align-items: center;
  gap: 8px;
  width: min(1200px, calc(100% - 40px));
  margin: 0 auto;
}

.announcement-trigger {
  display: flex;
  flex: 1;
  align-items: center;
  gap: 8px;
  min-width: 0;
  padding: 9px 2px;
  border: none;
  background: transparent;
  color: #8a4a2c;
  font-size: 13px;
  text-align: left;
  cursor: pointer;
}

.announcement-icon {
  flex: 0 0 auto;
  font-size: 15px;
}

.announcement-text {
  flex: 1;
  min-width: 0;
  overflow: hidden;
  font-weight: 600;
  white-space: nowrap;
  text-overflow: ellipsis;
}

.announcement-more {
  flex: 0 0 auto;
  color: #e2591f;
  font-size: 12px;
  font-weight: 600;
}

.announcement-close {
  display: inline-grid;
  place-items: center;
  flex: 0 0 auto;
  width: 24px;
  height: 24px;
  padding: 0;
  border: none;
  border-radius: 50%;
  background: transparent;
  color: #b08065;
  font-size: 20px;
  line-height: 1;
  cursor: pointer;
  transition: all 0.16s ease;
}

.announcement-close:hover {
  background: #ffe8dc;
  color: #d9531e;
}

.announcement-dialog-list {
  display: flex;
  flex-direction: column;
  gap: 12px;
  max-height: 60vh;
  overflow-y: auto;
}

.announcement-dialog-item {
  padding: 14px 16px;
  border: 1px solid #f3e5dc;
  border-radius: 12px;
  background: #fffaf7;
}

.announcement-dialog-item h4 {
  margin: 0 0 6px;
  color: #2c2320;
  font-size: 15px;
}

.announcement-dialog-item p {
  margin: 0 0 6px;
  color: #6b5e56;
  font-size: 13px;
  line-height: 1.75;
  white-space: pre-wrap;
  word-break: break-word;
}

@media (max-width: 560px) {
  .announcement-inner {
    width: calc(100% - 24px);
  }

  .announcement-more {
    font-size: 11px;
  }
}
</style>
