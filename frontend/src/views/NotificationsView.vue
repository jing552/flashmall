<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import {
  listNotificationsApi,
  markAllNotificationsReadApi,
  markNotificationReadApi,
} from '../api/notifications'
import { getErrorMessage } from '../api/http'
import { useNotificationStore } from '../stores/notifications'
import { formatDateTime } from '../utils/format'
import type { NotificationItem } from '../types'

const PAGE_SIZE = 10

const router = useRouter()
const notificationStore = useNotificationStore()

const items = ref<NotificationItem[]>([])
const total = ref(0)
const page = ref(1)
const unreadOnly = ref(false)
const loading = ref(false)
const loaded = ref(false)
const errorMessage = ref('')
const actingId = ref<number | null>(null)
const markingAll = ref(false)

let requestSeq = 0

const typeMeta: Record<string, { label: string; icon: string; tone: string }> = {
  ORDER_PAID: { label: '订单支付', icon: '💳', tone: 'orange' },
  SELLER_ORDER_PAID: { label: '新订单', icon: '🛒', tone: 'orange' },
  ORDER_SHIPPED: { label: '订单发货', icon: '🚚', tone: 'blue' },
  ORDER_CANCELLED: { label: '订单取消', icon: '🚫', tone: 'gray' },
  ORDER_COMPLETED: { label: '订单完成', icon: '✅', tone: 'green' },
  REVIEW_RECEIVED: { label: '新评价', icon: '⭐', tone: 'amber' },
  REVIEW_REPLY: { label: '评价回复', icon: '💬', tone: 'orange' },
  CHAT_MESSAGE: { label: '聊天消息', icon: '📨', tone: 'green' },
  SELLER_APPLICATION: { label: '开店申请', icon: '🏪', tone: 'orange' },
  RETURN_APPLIED: { label: '售后申请', icon: '↩️', tone: 'orange' },
  RETURN_APPROVED: { label: '退货通过', icon: '✅', tone: 'green' },
  RETURN_REJECTED: { label: '售后拒绝', icon: '⛔', tone: 'gray' },
  RETURN_SHIPPED: { label: '退货寄回', icon: '📦', tone: 'blue' },
  RETURN_COMPLETED: { label: '退款完成', icon: '💸', tone: 'green' },
  RETURN_AUTO_CLOSED: { label: '售后关闭', icon: '🕒', tone: 'gray' },
}

function metaOf(type: string) {
  return typeMeta[type] ?? { label: '系统通知', icon: '🔔', tone: 'gray' }
}

async function loadNotifications() {
  const seq = ++requestSeq
  if (items.value.length === 0) loaded.value = false
  loading.value = true
  errorMessage.value = ''
  try {
    const result = await listNotificationsApi({
      page: page.value,
      size: PAGE_SIZE,
      ...(unreadOnly.value ? { unreadOnly: true } : {}),
    })
    if (seq !== requestSeq) return
    items.value = result.records
    total.value = result.total
    loaded.value = true
    if (result.records.length === 0 && result.total > 0 && page.value > 1) {
      page.value = Math.max(1, Math.ceil(result.total / PAGE_SIZE))
      void loadNotifications()
    }
    void notificationStore.fetchUnread()
  } catch (error) {
    if (seq !== requestSeq) return
    items.value = []
    total.value = 0
    loaded.value = true
    errorMessage.value = getErrorMessage(error, '通知加载失败，请稍后重试')
  } finally {
    if (seq === requestSeq) loading.value = false
  }
}

onMounted(() => {
  void notificationStore.fetchUnread()
  void loadNotifications()
})

function switchTab(nextUnreadOnly: boolean) {
  if (unreadOnly.value === nextUnreadOnly) return
  unreadOnly.value = nextUnreadOnly
  page.value = 1
  void loadNotifications()
}

function handlePageChange(nextPage: number) {
  page.value = nextPage
  void loadNotifications()
}

function navigateLink(link: string) {
  const target = link.trim()
  if (!target) return
  if (target.startsWith('http://') || target.startsWith('https://')) {
    window.open(target, '_blank', 'noopener,noreferrer')
  } else if (target.startsWith('/')) {
    router.push(target)
  }
}

async function handleOpen(item: NotificationItem) {
  if (actingId.value !== null) return
  let current = item
  if (!item.read) {
    actingId.value = item.id
    try {
      const updated = await markNotificationReadApi(item.id)
      const index = items.value.findIndex((row) => row.id === item.id)
      if (index >= 0) items.value.splice(index, 1, updated)
      current = updated
      void notificationStore.fetchUnread()
      if (unreadOnly.value) {
        total.value = Math.max(0, total.value - 1)
        await loadNotifications()
      }
    } catch (error) {
      ElMessage.error(getErrorMessage(error, '标记已读失败，请稍后重试'))
      return
    } finally {
      actingId.value = null
    }
  }
  if (current.link) {
    navigateLink(current.link)
  }
}

async function handleMarkAllRead() {
  if (markingAll.value || notificationStore.unreadCount === 0) return
  markingAll.value = true
  try {
    const result = await markAllNotificationsReadApi()
    ElMessage.success(
      result.updated > 0 ? `已将 ${result.updated} 条通知标为已读` : '当前没有未读通知',
    )
    notificationStore.setUnread(0)
    if (unreadOnly.value) {
      page.value = 1
      await loadNotifications()
    } else {
      const now = new Date().toISOString().slice(0, 19)
      items.value = items.value.map((item) => (item.read ? item : { ...item, read: true, readAt: now }))
    }
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '批量已读失败，请稍后重试'))
  } finally {
    markingAll.value = false
  }
}
</script>

<template>
  <div class="page-container notifications-view">
    <div class="page-heading">
      <div>
        <h1>消息通知</h1>
        <p>订单状态、评价回复与离线聊天消息都会汇总在这里</p>
      </div>
      <div class="notify-head-actions">
        <el-button round :loading="loading" @click="loadNotifications">刷新</el-button>
        <el-button
          type="primary"
          plain
          round
          :disabled="notificationStore.unreadCount === 0 || loading"
          :loading="markingAll"
          @click="handleMarkAllRead"
        >
          全部标为已读
        </el-button>
      </div>
    </div>

    <div class="fm-card notify-card">
      <div class="notify-toolbar">
        <div class="notify-tabs" role="tablist" aria-label="通知筛选">
          <button
            type="button"
            class="notify-tab"
            :class="{ active: !unreadOnly }"
            role="tab"
            :aria-selected="!unreadOnly"
            @click="switchTab(false)"
          >
            全部通知
          </button>
          <button
            type="button"
            class="notify-tab"
            :class="{ active: unreadOnly }"
            role="tab"
            :aria-selected="unreadOnly"
            @click="switchTab(true)"
          >
            未读通知
            <span v-if="notificationStore.unreadCount > 0" class="tab-count">
              {{ notificationStore.unreadCount > 99 ? '99+' : notificationStore.unreadCount }}
            </span>
          </button>
        </div>
        <span class="muted">共 {{ total }} 条{{ unreadOnly ? '未读' : '' }}通知</span>
      </div>

      <div v-if="errorMessage" class="state-card error-state compact">
        <div class="state-icon">⚠️</div>
        <h3>通知加载失败</h3>
        <p>{{ errorMessage }}</p>
        <el-button type="primary" round @click="loadNotifications">重新加载</el-button>
      </div>

      <div v-else-if="loading && !loaded" class="notify-loading">
        <el-skeleton animated :rows="6" />
      </div>

      <div v-else-if="items.length === 0" class="state-card empty-state compact notify-empty">
        <div class="state-icon">{{ unreadOnly ? '🎉' : '🔔' }}</div>
        <h3>{{ unreadOnly ? '没有未读通知' : '暂时没有通知' }}</h3>
        <p>
          {{
            unreadOnly
              ? '所有通知都已阅读，可以切换到全部通知查看历史记录。'
              : '订单状态变化、评价收到回复或离线聊天消息时，这里会及时提醒你。'
          }}
        </p>
        <el-button v-if="unreadOnly" round @click="switchTab(false)">查看全部通知</el-button>
      </div>

      <div v-else v-loading="loading" class="notification-list">
        <button
          v-for="item in items"
          :key="item.id"
          type="button"
          class="notification-item"
          :class="{ unread: !item.read }"
          :disabled="actingId === item.id"
          @click="handleOpen(item)"
        >
          <span class="notify-icon" :class="`tone-${metaOf(item.type).tone}`">
            {{ metaOf(item.type).icon }}
          </span>
          <span class="notify-main">
            <span class="notify-top">
              <strong>{{ item.title }}</strong>
              <span class="notify-type">{{ metaOf(item.type).label }}</span>
              <span class="notify-time">{{ formatDateTime(item.createdAt) }}</span>
            </span>
            <span class="notify-content">{{ item.content }}</span>
            <span v-if="item.link" class="notify-link">查看详情 →</span>
          </span>
          <span v-if="!item.read" class="unread-dot" aria-label="未读"></span>
        </button>
      </div>

      <div v-if="total > PAGE_SIZE" class="pagination-wrap notify-pagination">
        <el-pagination
          background
          layout="prev, pager, next"
          :total="total"
          :page-size="PAGE_SIZE"
          :current-page="page"
          @current-change="handlePageChange"
        />
      </div>
    </div>
  </div>
</template>

<style scoped>
.notifications-view {
  width: min(960px, calc(100% - 40px));
  margin: 0 auto;
  padding-top: 22px;
  padding-bottom: 30px;
}

.notify-head-actions {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
}

.notify-card {
  overflow: hidden;
  padding: 0;
}

.notify-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 10px;
  padding: 14px 18px;
  border-bottom: 1px solid #f1e8e2;
}

.notify-tabs {
  display: flex;
  align-items: center;
  gap: 6px;
  padding: 4px;
  border-radius: 12px;
  background: #f8f3ef;
}

.notify-tab {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 7px 14px;
  border: none;
  border-radius: 9px;
  background: transparent;
  color: #7c716a;
  font-size: 13px;
  font-weight: 600;
  cursor: pointer;
  transition: all 0.16s ease;
}

.notify-tab:hover {
  color: #d84314;
}

.notify-tab.active {
  background: #fff;
  color: #d84314;
  box-shadow: 0 2px 8px rgba(120, 70, 40, 0.1);
}

.tab-count {
  display: inline-grid;
  place-items: center;
  min-width: 18px;
  height: 18px;
  padding: 0 5px;
  border-radius: 999px;
  background: #f4511e;
  color: #fff;
  font-size: 10px;
  font-weight: 800;
}

.notify-loading {
  padding: 22px;
}

.notify-empty {
  border: none;
  border-radius: 0;
}

.notification-list {
  display: flex;
  flex-direction: column;
  min-height: 120px;
}

.notification-item {
  position: relative;
  display: flex;
  align-items: flex-start;
  gap: 12px;
  width: 100%;
  padding: 14px 18px;
  border: none;
  border-bottom: 1px solid #f5eee9;
  background: #fff;
  text-align: left;
  cursor: pointer;
  transition: background 0.15s ease;
}

.notification-item:last-child {
  border-bottom: none;
}

.notification-item:hover {
  background: #fffaf7;
}

.notification-item.unread {
  background: #fffdfb;
}

.notification-item:disabled {
  opacity: 0.65;
  cursor: wait;
}

.notify-icon {
  display: grid;
  place-items: center;
  flex: 0 0 40px;
  width: 40px;
  height: 40px;
  border-radius: 12px;
  background: #f6f1ee;
  font-size: 19px;
  line-height: 1;
}

.notify-icon.tone-orange {
  background: #fff1e8;
}

.notify-icon.tone-blue {
  background: #eaf2ff;
}

.notify-icon.tone-green {
  background: #e9f6ee;
}

.notify-icon.tone-amber {
  background: #fff5df;
}

.notify-main {
  display: flex;
  flex: 1;
  flex-direction: column;
  gap: 4px;
  min-width: 0;
}

.notify-top {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px 8px;
}

.notify-top strong {
  color: #2c2320;
  font-size: 14px;
}

.notification-item.unread .notify-top strong {
  color: #1f1815;
}

.notify-type {
  padding: 1px 8px;
  border-radius: 999px;
  background: #f8f1ec;
  color: #9a7c68;
  font-size: 11px;
  font-weight: 600;
}

.notify-time {
  margin-left: auto;
  color: #b0a49c;
  font-size: 12px;
  white-space: nowrap;
}

.notify-content {
  color: #6b5e56;
  font-size: 13px;
  line-height: 1.65;
  word-break: break-word;
}

.notify-link {
  margin-top: 2px;
  color: #f4511e;
  font-size: 12px;
  font-weight: 600;
}

.unread-dot {
  flex: 0 0 8px;
  width: 8px;
  height: 8px;
  margin-top: 6px;
  border-radius: 50%;
  background: #f4511e;
  box-shadow: 0 0 0 3px rgba(244, 81, 30, 0.14);
}

.notify-pagination {
  margin: 0;
  padding: 14px 18px;
  border-top: 1px solid #f5eee9;
}

@media (max-width: 560px) {
  .notifications-view {
    width: calc(100% - 24px);
    padding-top: 16px;
  }

  .notification-item {
    padding: 12px;
    gap: 9px;
  }

  .notify-icon {
    flex-basis: 34px;
    width: 34px;
    height: 34px;
    font-size: 16px;
  }

  .notify-time {
    width: 100%;
    margin-left: 0;
  }
}
</style>
