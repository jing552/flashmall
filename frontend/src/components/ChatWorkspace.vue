<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage } from 'element-plus'
import { Client, type IMessage } from '@stomp/stompjs'
import {
  listConversationsApi,
  listMessagesApi,
  markConversationReadApi,
  sendMessageApi,
  startConversationApi,
} from '../api/chat'
import { ApiError, getErrorMessage } from '../api/http'
import ProductImage from './ProductImage.vue'
import { useAuthStore } from '../stores/auth'
import { useChatStore } from '../stores/chat'
import {
  CHAT_EMOJI_GROUPS,
  CHAT_QUICK_PHRASES,
  MAX_RECENT_EMOJIS,
  loadRecentEmojis,
  saveRecentEmojis,
} from '../data/chatPresets'
import { getAccessToken } from '../utils/session'
import type { ChatConversation, ChatEvent, ChatMessage } from '../types'

const props = defineProps<{
  mode: 'buyer' | 'seller'
}>()

const route = useRoute()
const auth = useAuthStore()
const chatStore = useChatStore()

const conversations = ref<ChatConversation[]>([])
const activeId = ref<number | null>(null)
const messages = ref<ChatMessage[]>([])
const conversationsLoading = ref(false)
const messagesLoading = ref(false)
const conversationsError = ref('')
const messagesError = ref('')
const sending = ref(false)
const draft = ref('')
const socketState = ref<'connecting' | 'connected' | 'offline'>('connecting')
const messageListRef = ref<HTMLElement | null>(null)
const composerRef = ref<HTMLElement | null>(null)
const toolbarRef = ref<HTMLElement | null>(null)
const quickOpen = ref(false)
const emojiOpen = ref(false)
const activeEmojiGroup = ref(CHAT_EMOJI_GROUPS[0].key)
const recentEmojis = ref<string[]>(loadRecentEmojis())

const quickPhrases = computed(() => CHAT_QUICK_PHRASES[props.mode])
const activeEmojis = computed(
  () => CHAT_EMOJI_GROUPS.find((group) => group.key === activeEmojiGroup.value)?.emojis ?? [],
)

let stompClient: Client | null = null
let conversationSeq = 0
let messageSeq = 0

const activeConversation = computed(
  () => conversations.value.find((item) => item.id === activeId.value) ?? null,
)

const emptyHint = computed(() =>
  props.mode === 'buyer'
    ? '还没有会话，去商品详情页点击「联系卖家」发起咨询吧'
    : '暂时没有买家咨询，有新消息时会实时显示在这里',
)

const socketLabel = computed(() => {
  if (socketState.value === 'connected') return '实时连接中'
  if (socketState.value === 'connecting') return '正在连接...'
  return '连接已断开，自动重连中'
})

function peerName(conversation: ChatConversation): string {
  if (props.mode === 'buyer') return conversation.shopName || '卖家店铺'
  return conversation.buyerNickname || conversation.buyerUsername || '买家'
}

function peerInitial(conversation: ChatConversation): string {
  return peerName(conversation).trim().slice(0, 1).toUpperCase() || '?'
}

function formatTime(value?: string): string {
  if (!value) return ''
  const date = new Date(value)
  if (Number.isNaN(date.getTime())) return value.replace('T', ' ').slice(5, 16)
  const now = new Date()
  const hh = String(date.getHours()).padStart(2, '0')
  const mm = String(date.getMinutes()).padStart(2, '0')
  if (date.toDateString() === now.toDateString()) return `${hh}:${mm}`
  return `${String(date.getMonth() + 1).padStart(2, '0')}-${String(date.getDate()).padStart(2, '0')} ${hh}:${mm}`
}

function isMine(message: ChatMessage): boolean {
  return message.senderId === auth.user?.id
}

function sortConversations() {
  conversations.value.sort((left, right) => {
    const timeCompare = (right.lastMessageAt || '').localeCompare(left.lastMessageAt || '')
    return timeCompare !== 0 ? timeCompare : right.id - left.id
  })
}

function upsertConversation(conversation: ChatConversation) {
  const index = conversations.value.findIndex((item) => item.id === conversation.id)
  if (index >= 0) {
    conversations.value.splice(index, 1, conversation)
  } else {
    conversations.value.unshift(conversation)
  }
  sortConversations()
}

function appendMessage(message: ChatMessage) {
  if (messages.value.some((item) => item.id === message.id)) return
  messages.value.push(message)
  messages.value.sort((left, right) => left.id - right.id)
}

function syncUnreadStore() {
  if (props.mode === 'buyer') {
    void chatStore.fetchBuyerUnread()
  } else {
    void chatStore.fetchSellerUnread()
  }
}

async function scrollToBottom() {
  await nextTick()
  const el = messageListRef.value
  if (el) el.scrollTop = el.scrollHeight
}

async function loadConversations() {
  const seq = ++conversationSeq
  conversationsLoading.value = true
  conversationsError.value = ''
  try {
    const result = await listConversationsApi(props.mode, 1, props.mode === 'buyer' ? 50 : 100)
    if (seq !== conversationSeq) return
    conversations.value = result.records
    sortConversations()
    let target = activeId.value
    const queryProductId = Number(route.query.productId)
    if (props.mode === 'buyer' && Number.isInteger(queryProductId) && queryProductId > 0) {
      const started = await startConversationApi(queryProductId)
      if (seq !== conversationSeq) return
      upsertConversation(started)
      target = started.id
    }
    const queryId = Number(route.query.conversationId)
    if (!target && Number.isInteger(queryId) && queryId > 0) target = queryId
    if (!target && props.mode === 'seller' && result.records.length > 0) {
      target = result.records[0].id
    }
    if (target) {
      if (target !== activeId.value) {
        await selectConversation(target)
      } else if (conversations.value.some((item) => item.id === target)) {
        // 保持当前会话
      } else {
        await selectConversation(target)
      }
    }
    syncUnreadStore()
  } catch (error) {
    if (seq !== conversationSeq) return
    conversations.value = []
    conversationsError.value = getErrorMessage(error, '会话列表加载失败，请稍后重试')
  } finally {
    if (seq === conversationSeq) conversationsLoading.value = false
  }
}

async function selectConversation(id: number) {
  const switching = activeId.value !== id
  activeId.value = id
  messagesError.value = ''
  if (!switching && messages.value.length > 0) return
  const seq = ++messageSeq
  messagesLoading.value = true
  messages.value = []
  try {
    const list = await listMessagesApi(props.mode, id, undefined, 50)
    if (seq !== messageSeq || activeId.value !== id) return
    messages.value = list
    messagesLoading.value = false
    await scrollToBottom()
    await markRead(id)
  } catch (error) {
    if (seq !== messageSeq || activeId.value !== id) return
    messagesLoading.value = false
    messagesError.value = getErrorMessage(error, '消息加载失败，请稍后重试')
  }
}

async function markRead(id: number) {
  try {
    const updated = await markConversationReadApi(props.mode, id)
    upsertConversation(updated)
    syncUnreadStore()
  } catch {
    // 已读状态更新失败不阻塞聊天
  }
}

async function sendContent(rawContent: string): Promise<boolean> {
  const content = rawContent.trim()
  const conversationId = activeId.value
  if (!conversationId || sending.value) return false
  if (props.mode === 'buyer' && !auth.isBuyer) {
    ElMessage.warning('当前登录账号不是买家账号，请使用买家账号登录后再发送消息')
    return false
  }
  if (props.mode === 'seller' && !auth.canAccessSeller) {
    ElMessage.warning('当前登录账号无权以卖家身份发送消息，请使用卖家账号登录')
    return false
  }
  if (!content) {
    ElMessage.warning('请输入消息内容')
    return false
  }
  if (content.length > 1000) {
    ElMessage.warning('消息内容不能超过 1000 个字符，请精简后再发送')
    return false
  }
  sending.value = true
  try {
    const message = await sendMessageApi(props.mode, conversationId, content)
    appendMessage(message)
    const conversation = conversations.value.find((item) => item.id === conversationId)
    if (conversation) {
      upsertConversation({
        ...conversation,
        lastMessage: message.content,
        lastMessageAt: message.createdAt,
        unreadCount: 0,
      })
    }
    await scrollToBottom()
    syncUnreadStore()
    return true
  } catch (error) {
    if (error instanceof ApiError && error.status === 403) {
      ElMessage.error(
        props.mode === 'buyer'
          ? '当前登录账号没有买家聊天权限：同一浏览器多标签登录卖家/管理员会覆盖买家登录态，请改用无痕窗口或另一个浏览器同时测试双方'
          : '当前登录账号没有卖家聊天权限，请使用卖家或管理员账号登录',
      )
    } else {
      ElMessage.error(getErrorMessage(error, '消息发送失败，请稍后重试'))
    }
    return false
  } finally {
    sending.value = false
  }
}

async function sendMessage() {
  if (await sendContent(draft.value)) {
    draft.value = ''
  }
}

function toggleQuickPanel() {
  emojiOpen.value = false
  quickOpen.value = !quickOpen.value
}

function toggleEmojiPanel() {
  quickOpen.value = false
  emojiOpen.value = !emojiOpen.value
}

function handleDocumentClick(event: MouseEvent) {
  const target = event.target as Node | null
  if (toolbarRef.value && target && !toolbarRef.value.contains(target)) {
    quickOpen.value = false
    emojiOpen.value = false
  }
}

async function sendQuickPhrase(phrase: string) {
  quickOpen.value = false
  await sendContent(phrase)
}

function insertEmoji(emoji: string) {
  const textarea = composerRef.value?.querySelector('textarea')
  const current = draft.value
  if (textarea) {
    const start = textarea.selectionStart ?? current.length
    const end = textarea.selectionEnd ?? current.length
    draft.value = current.slice(0, start) + emoji + current.slice(end)
    void nextTick(() => {
      textarea.focus()
      const position = start + emoji.length
      textarea.setSelectionRange(position, position)
    })
  } else {
    draft.value = current + emoji
  }
  recentEmojis.value = [
    emoji,
    ...recentEmojis.value.filter((item) => item !== emoji),
  ].slice(0, MAX_RECENT_EMOJIS)
  saveRecentEmojis(recentEmojis.value)
}

async function handleSocketEvent(frame: IMessage) {
  let event: ChatEvent
  try {
    event = JSON.parse(frame.body) as ChatEvent
  } catch {
    return
  }
  if (!event.conversation) return
  upsertConversation(event.conversation)
  if (event.type === 'MESSAGE' && event.message) {
    const message = event.message
    if (message.conversationId === activeId.value) {
      appendMessage(message)
      await scrollToBottom()
      if (!isMine(message)) {
        await markRead(message.conversationId)
      }
    }
    syncUnreadStore()
  }
}

function connectSocket() {
  const token = getAccessToken()
  if (!token) {
    socketState.value = 'offline'
    return
  }
  const protocol = window.location.protocol === 'https:' ? 'wss' : 'ws'
  const client = new Client({
    brokerURL: `${protocol}://${window.location.host}/ws`,
    connectHeaders: { Authorization: `Bearer ${token}` },
    reconnectDelay: 3000,
    connectionTimeout: 8000,
    beforeConnect: (instance) => {
      const latestToken = getAccessToken()
      if (latestToken) {
        instance.connectHeaders = { Authorization: `Bearer ${latestToken}` }
      }
    },
    onConnect: () => {
      socketState.value = 'connected'
      client.subscribe('/user/queue/chat', (frame) => {
        void handleSocketEvent(frame)
      })
    },
    onStompError: () => {
      socketState.value = 'offline'
    },
    onWebSocketClose: () => {
      socketState.value = 'offline'
    },
    onWebSocketError: () => {
      socketState.value = 'offline'
    },
  })
  socketState.value = 'connecting'
  client.activate()
  stompClient = client
}

function closeSocket() {
  if (stompClient) {
    void stompClient.deactivate()
    stompClient = null
  }
}

function retryMessages() {
  if (activeId.value) {
    const id = activeId.value
    activeId.value = null
    void selectConversation(id)
  }
}

watch(
  () => route.query.conversationId,
  (value) => {
    const id = Number(value)
    if (Number.isInteger(id) && id > 0 && id !== activeId.value) {
      void selectConversation(id)
    }
  },
)

onMounted(() => {
  connectSocket()
  void loadConversations()
  document.addEventListener('click', handleDocumentClick)
})

onBeforeUnmount(() => {
  closeSocket()
  document.removeEventListener('click', handleDocumentClick)
})
</script>

<template>
  <div class="fm-card chat-shell">
    <aside class="conv-panel">
      <div class="conv-head">
        <div>
          <strong>会话列表</strong>
          <span>{{ conversations.length }} 个会话</span>
        </div>
        <el-button text type="primary" size="small" :loading="conversationsLoading" @click="loadConversations">
          刷新
        </el-button>
      </div>

      <div v-if="conversationsError" class="conv-state">
        <p>{{ conversationsError }}</p>
        <el-button size="small" round @click="loadConversations">重新加载</el-button>
      </div>
      <div v-else-if="conversationsLoading && conversations.length === 0" class="conv-skeleton">
        <el-skeleton animated :rows="6" />
      </div>
      <div v-else-if="conversations.length === 0" class="conv-state">
        <div class="conv-empty-icon">💬</div>
        <p>{{ emptyHint }}</p>
      </div>
      <div v-else class="conv-list">
        <button
          v-for="conversation in conversations"
          :key="conversation.id"
          type="button"
          class="conv-item"
          :class="{ active: conversation.id === activeId }"
          @click="selectConversation(conversation.id)"
        >
          <span class="conv-avatar">{{ peerInitial(conversation) }}</span>
          <span class="conv-main">
            <span class="conv-top">
              <strong>{{ peerName(conversation) }}</strong>
              <small>{{ formatTime(conversation.lastMessageAt) }}</small>
            </span>
            <span class="conv-product">{{ conversation.productName || '商品咨询' }}</span>
            <span class="conv-bottom">
              <span class="conv-preview">{{ conversation.lastMessage || '暂无消息，打个招呼吧' }}</span>
              <span v-if="conversation.unreadCount > 0" class="conv-unread">
                {{ conversation.unreadCount > 99 ? '99+' : conversation.unreadCount }}
              </span>
            </span>
          </span>
        </button>
      </div>
    </aside>

    <section class="chat-panel">
      <template v-if="activeConversation">
        <header class="chat-head">
          <div class="chat-peer">
            <span class="chat-peer-avatar">{{ peerInitial(activeConversation) }}</span>
            <div class="chat-peer-info">
              <strong>{{ peerName(activeConversation) }}</strong>
              <span v-if="mode === 'seller' && activeConversation.buyerUsername">
                买家 @{{ activeConversation.buyerUsername }}
              </span>
              <span v-else>店铺客服会话</span>
            </div>
          </div>
          <div class="chat-head-right">
            <div class="chat-product">
              <div class="chat-product-thumb">
                <ProductImage
                  :src="activeConversation.productImage"
                  :alt="activeConversation.productName"
                />
              </div>
              <span>{{ activeConversation.productName || '商品咨询' }}</span>
            </div>
            <span class="socket-chip" :class="`state-${socketState}`">{{ socketLabel }}</span>
          </div>
        </header>

        <div ref="messageListRef" class="message-list">
          <div v-if="messagesLoading" class="messages-skeleton">
            <el-skeleton animated :rows="5" />
          </div>
          <div v-else-if="messagesError" class="messages-state">
            <p>{{ messagesError }}</p>
            <el-button size="small" round type="primary" @click="retryMessages">重新加载</el-button>
          </div>
          <div v-else-if="messages.length === 0" class="messages-state">
            <div class="conv-empty-icon">👋</div>
            <p>
              {{ mode === 'buyer' ? '还没有聊天记录，和卖家打个招呼吧' : '还没有买家消息，回复后对方会实时收到' }}
            </p>
          </div>
          <template v-else>
            <div
              v-for="message in messages"
              :key="message.id"
              class="message-row"
              :class="{ mine: isMine(message) }"
            >
              <div class="message-bubble-wrap">
                <span class="message-sender">
                  {{ isMine(message) ? '我' : peerName(activeConversation) }}
                </span>
                <div class="message-bubble">{{ message.content }}</div>
                <span class="message-time">{{ formatTime(message.createdAt) }}</span>
              </div>
            </div>
          </template>
        </div>

        <footer ref="composerRef" class="chat-composer">
          <div ref="toolbarRef" class="composer-toolbar">
            <button
              type="button"
              class="composer-tool-btn"
              :class="{ active: quickOpen }"
              data-testid="chat-quick-toggle"
              @click="toggleQuickPanel"
            >
              💬 常用语
            </button>
            <button
              type="button"
              class="composer-tool-btn"
              :class="{ active: emojiOpen }"
              data-testid="chat-emoji-toggle"
              @click="toggleEmojiPanel"
            >
              😊 表情
            </button>

            <div v-if="quickOpen" class="composer-popover quick-popover" data-testid="chat-quick-panel">
              <div class="popover-title">常用语 · 点击直接发送</div>
              <div class="quick-list">
                <button
                  v-for="phrase in quickPhrases"
                  :key="phrase"
                  type="button"
                  class="quick-item"
                  data-testid="chat-quick-item"
                  :disabled="sending"
                  @click="sendQuickPhrase(phrase)"
                >
                  {{ phrase }}
                </button>
              </div>
            </div>

            <div v-if="emojiOpen" class="composer-popover emoji-popover" data-testid="chat-emoji-panel">
              <div class="emoji-tabs">
                <button
                  v-for="group in CHAT_EMOJI_GROUPS"
                  :key="group.key"
                  type="button"
                  class="emoji-tab"
                  :class="{ active: activeEmojiGroup === group.key }"
                  @click="activeEmojiGroup = group.key"
                >
                  {{ group.label }}
                </button>
              </div>
              <div v-if="recentEmojis.length > 0" class="emoji-recent">
                <span>最近使用</span>
                <div class="emoji-grid">
                  <button
                    v-for="emoji in recentEmojis"
                    :key="`recent-${emoji}`"
                    type="button"
                    class="emoji-btn"
                    :aria-label="`插入表情 ${emoji}`"
                    @click="insertEmoji(emoji)"
                  >
                    {{ emoji }}
                  </button>
                </div>
              </div>
              <div class="emoji-grid">
                <button
                  v-for="emoji in activeEmojis"
                  :key="emoji"
                  type="button"
                  class="emoji-btn"
                  data-testid="chat-emoji-item"
                  :aria-label="`插入表情 ${emoji}`"
                  @click="insertEmoji(emoji)"
                >
                  {{ emoji }}
                </button>
              </div>
              <div class="emoji-hint">表情保存在本地，点击插入输入框</div>
            </div>
          </div>

          <el-input
            v-model="draft"
            type="textarea"
            :rows="3"
            resize="none"
            maxlength="1000"
            show-word-limit
            :placeholder="
              mode === 'buyer'
                ? '输入想咨询的问题，Enter 发送，Shift + Enter 换行'
                : '输入回复内容，Enter 发送，Shift + Enter 换行'
            "
            @keydown.enter.exact.prevent="sendMessage"
          />
          <div class="composer-foot">
            <span class="composer-hint">消息将通过 WebSocket 实时送达</span>
            <el-button type="primary" round :loading="sending" :disabled="!draft.trim()" @click="sendMessage">
              发送消息
            </el-button>
          </div>
        </footer>
      </template>

      <div v-else class="chat-empty">
        <div class="chat-empty-icon">💬</div>
        <h3>{{ mode === 'buyer' ? '选择一个会话开始咨询' : '选择一个会话回复买家' }}</h3>
        <p>{{ emptyHint }}</p>
      </div>
    </section>
  </div>
</template>

<style scoped>
.chat-shell {
  display: grid;
  grid-template-columns: minmax(250px, 310px) minmax(0, 1fr);
  height: min(680px, calc(100vh - 190px));
  min-height: 500px;
  overflow: hidden;
}

.conv-panel {
  display: flex;
  flex-direction: column;
  min-height: 0;
  border-right: 1px solid #f0e6df;
  background: #fdfaf8;
}

.conv-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  padding: 14px 16px;
  border-bottom: 1px solid #f0e6df;
}

.conv-head strong {
  display: block;
  color: #2c2320;
  font-size: 15px;
}

.conv-head span {
  color: #9a8f88;
  font-size: 12px;
}

.conv-skeleton {
  padding: 16px;
}

.conv-state,
.messages-state,
.chat-empty {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 10px;
  flex: 1;
  padding: 26px 22px;
  color: #9a8f88;
  font-size: 13px;
  line-height: 1.7;
  text-align: center;
}

.conv-state p,
.messages-state p,
.chat-empty p {
  margin: 0;
}

.conv-empty-icon,
.chat-empty-icon {
  font-size: 34px;
  line-height: 1;
}

.conv-list {
  flex: 1;
  overflow-y: auto;
  padding: 8px;
}

.conv-item {
  display: flex;
  gap: 10px;
  width: 100%;
  padding: 11px 10px;
  margin-bottom: 4px;
  border: 1px solid transparent;
  border-radius: 12px;
  background: transparent;
  text-align: left;
  cursor: pointer;
  transition: all 0.15s ease;
}

.conv-item:hover {
  background: #fff6f0;
}

.conv-item.active {
  border-color: #f8c9b4;
  background: #fff1e8;
}

.conv-avatar,
.chat-peer-avatar {
  display: grid;
  place-items: center;
  flex: 0 0 38px;
  width: 38px;
  height: 38px;
  border-radius: 12px;
  background: linear-gradient(135deg, #ff8a56, #f4511e);
  color: #fff;
  font-size: 15px;
  font-weight: 800;
}

.conv-main {
  display: flex;
  flex: 1;
  flex-direction: column;
  gap: 2px;
  min-width: 0;
}

.conv-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.conv-top strong {
  overflow: hidden;
  color: #2c2320;
  font-size: 13px;
  white-space: nowrap;
  text-overflow: ellipsis;
}

.conv-top small {
  flex: 0 0 auto;
  color: #b0a49c;
  font-size: 11px;
}

.conv-product {
  overflow: hidden;
  color: #c77a52;
  font-size: 11px;
  white-space: nowrap;
  text-overflow: ellipsis;
}

.conv-bottom {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.conv-preview {
  overflow: hidden;
  color: #9a8f88;
  font-size: 12px;
  white-space: nowrap;
  text-overflow: ellipsis;
}

.conv-unread {
  display: inline-grid;
  place-items: center;
  flex: 0 0 auto;
  min-width: 18px;
  height: 18px;
  padding: 0 5px;
  border-radius: 999px;
  background: #f4511e;
  color: #fff;
  font-size: 10px;
  font-weight: 800;
}

.chat-panel {
  display: flex;
  flex-direction: column;
  min-width: 0;
  min-height: 0;
  background: #fff;
}

.chat-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 10px 16px;
  padding: 12px 16px;
  border-bottom: 1px solid #f0e6df;
}

.chat-peer {
  display: flex;
  align-items: center;
  gap: 10px;
  min-width: 0;
}

.chat-peer-info {
  display: flex;
  flex-direction: column;
  gap: 1px;
  min-width: 0;
}

.chat-peer-info strong {
  color: #2c2320;
  font-size: 14px;
}

.chat-peer-info span {
  color: #9a8f88;
  font-size: 12px;
}

.chat-head-right {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
}

.chat-product {
  display: flex;
  align-items: center;
  gap: 7px;
  max-width: 230px;
  padding: 4px 10px 4px 5px;
  border: 1px solid #f0e6df;
  border-radius: 999px;
  background: #fffaf7;
  color: #5c4a40;
  font-size: 12px;
}

.chat-product span {
  overflow: hidden;
  white-space: nowrap;
  text-overflow: ellipsis;
}

.chat-product-thumb {
  flex: 0 0 24px;
  width: 24px;
  height: 24px;
  border-radius: 50%;
  overflow: hidden;
}

.socket-chip {
  padding: 3px 9px;
  border-radius: 999px;
  font-size: 11px;
  font-weight: 600;
  white-space: nowrap;
}

.socket-chip.state-connected {
  background: #e9f6ee;
  color: #2f9a55;
}

.socket-chip.state-connecting {
  background: #fff4e5;
  color: #d97706;
}

.socket-chip.state-offline {
  background: #f3f1f0;
  color: #8a7f78;
}

.message-list {
  display: flex;
  flex: 1;
  flex-direction: column;
  gap: 12px;
  min-height: 0;
  padding: 18px 18px 10px;
  overflow-y: auto;
  background: #fbf8f5;
}

.messages-skeleton {
  padding: 4px;
}

.message-row {
  display: flex;
  justify-content: flex-start;
}

.message-row.mine {
  justify-content: flex-end;
}

.message-bubble-wrap {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 3px;
  max-width: 76%;
}

.message-row.mine .message-bubble-wrap {
  align-items: flex-end;
}

.message-sender {
  padding: 0 4px;
  color: #a39891;
  font-size: 11px;
}

.message-bubble {
  padding: 9px 13px;
  border: 1px solid #efe5de;
  border-radius: 4px 14px 14px 14px;
  background: #fff;
  color: #3a302b;
  font-size: 13.5px;
  line-height: 1.65;
  white-space: pre-wrap;
  word-break: break-word;
}

.message-row.mine .message-bubble {
  border-color: transparent;
  border-radius: 14px 4px 14px 14px;
  background: linear-gradient(135deg, #ff7a33, #f4511e);
  color: #fff;
  box-shadow: 0 4px 12px rgba(244, 81, 30, 0.18);
}

.message-time {
  padding: 0 4px;
  color: #b4a9a1;
  font-size: 11px;
}

.chat-composer {
  display: flex;
  flex-direction: column;
  gap: 8px;
  padding: 12px 16px 14px;
  border-top: 1px solid #f0e6df;
  background: #fff;
}

.composer-toolbar {
  position: relative;
  display: flex;
  align-items: center;
  gap: 8px;
}

.composer-tool-btn {
  padding: 5px 11px;
  border: 1px solid #f0e2d8;
  border-radius: 999px;
  background: #fffaf6;
  color: #7c685c;
  font-size: 12px;
  line-height: 1.4;
  cursor: pointer;
  transition: border-color 0.15s ease, background 0.15s ease, color 0.15s ease;
}

.composer-tool-btn:hover,
.composer-tool-btn.active {
  border-color: #f0a67c;
  background: #fff1e4;
  color: #c24a14;
  font-weight: 600;
}

.composer-popover {
  position: absolute;
  left: 0;
  bottom: calc(100% + 8px);
  z-index: 20;
  box-sizing: border-box;
  border: 1px solid #f0e2d8;
  border-radius: 14px;
  background: #fff;
  box-shadow: 0 12px 32px rgba(107, 74, 52, 0.16);
}

.quick-popover {
  width: min(420px, calc(100vw - 80px));
  padding: 12px;
}

.popover-title {
  margin-bottom: 8px;
  color: #9a877c;
  font-size: 12px;
  font-weight: 600;
}

.quick-list {
  display: flex;
  flex-direction: column;
  gap: 6px;
  max-height: 260px;
  overflow-y: auto;
}

.quick-item {
  width: 100%;
  padding: 8px 10px;
  border: 1px solid #f3e5da;
  border-radius: 9px;
  background: #fffaf6;
  color: #3a302b;
  font-size: 13px;
  line-height: 1.5;
  text-align: left;
  cursor: pointer;
}

.quick-item:hover:not(:disabled) {
  border-color: #f0a67c;
  background: #fff1e4;
  color: #c24a14;
}

.quick-item:disabled {
  cursor: not-allowed;
  opacity: 0.6;
}

.emoji-popover {
  width: min(356px, calc(100vw - 72px));
  padding: 12px;
}

.emoji-tabs {
  display: flex;
  gap: 6px;
  margin-bottom: 10px;
}

.emoji-tab {
  padding: 4px 10px;
  border: 1px solid transparent;
  border-radius: 999px;
  background: #faf4ee;
  color: #7c685c;
  font-size: 12px;
  cursor: pointer;
}

.emoji-tab.active {
  border-color: #f0a67c;
  background: #fff0e2;
  color: #c24a14;
  font-weight: 600;
}

.emoji-recent {
  margin-bottom: 10px;
  padding-bottom: 10px;
  border-bottom: 1px dashed #f0e2d8;
}

.emoji-recent > span {
  display: block;
  margin-bottom: 6px;
  color: #a39085;
  font-size: 11px;
}

.emoji-grid {
  display: grid;
  grid-template-columns: repeat(8, minmax(0, 1fr));
  gap: 4px;
}

.emoji-btn {
  display: grid;
  place-items: center;
  width: 34px;
  height: 34px;
  padding: 0;
  border: 1px solid transparent;
  border-radius: 8px;
  background: transparent;
  font-size: 20px;
  line-height: 1;
  cursor: pointer;
}

.emoji-btn:hover {
  border-color: #f3d4bd;
  background: #fff4eb;
}

.emoji-hint {
  margin-top: 8px;
  color: #b4a9a1;
  font-size: 11px;
  text-align: right;
}

.composer-foot {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
}

.composer-hint {
  color: #a39891;
  font-size: 12px;
}

.chat-empty {
  height: 100%;
}

.chat-empty h3 {
  margin: 0;
  color: #3a302b;
  font-size: 16px;
}

@media (max-width: 760px) {
  .chat-shell {
    grid-template-columns: 1fr;
    height: auto;
    min-height: 0;
  }

  .conv-panel {
    max-height: 250px;
    border-right: none;
    border-bottom: 1px solid #f0e6df;
  }

  .chat-panel {
    min-height: 430px;
  }

  .message-bubble-wrap {
    max-width: 88%;
  }
}
</style>
