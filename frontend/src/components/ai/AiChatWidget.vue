<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import type { AiChatContext } from '../../api/ai'
import { useAiStore, type AiDisplayMessage } from '../../stores/ai'
import { confirmDialog } from '../../utils/dialog'
import { renderMarkdown } from '../../utils/markdown'
import type { AiConversation } from '../../types'
import AiActionCard from './AiActionCard.vue'

const route = useRoute()
const router = useRouter()
const ai = useAiStore()

const feedbackOpenKey = ref<string | null>(null)
const feedbackReason = ref('')
const feedbackComment = ref('')
const feedbackSubmitting = ref(false)
const feedbackReasons = ['回答不准确', '没有解决我的问题', '信息过时或错误', '语气或表达不佳', '其他']

const draft = ref('')
const scrollRef = ref<HTMLElement | null>(null)
const panelRef = ref<HTMLElement | null>(null)
const editingNo = ref<string | null>(null)
const editTitle = ref('')
const autoScroll = ref(true)
const historyQuery = ref('')
const isMobile = ref(false)
const dragging = ref(false)
const panelPosition = ref<{ x: number; y: number } | null>(null)

let dragState: { pointerId: number; startX: number; startY: number; left: number; top: number } | null = null

const panelStyle = computed(() => {
  if (!panelPosition.value || isMobile.value) return undefined
  return {
    left: `${panelPosition.value.x}px`,
    top: `${panelPosition.value.y}px`,
    right: 'auto',
    bottom: 'auto',
  }
})

function clampPanelPosition(x: number, y: number): { x: number; y: number } {
  const panel = panelRef.value
  const width = panel?.offsetWidth ?? 400
  const height = panel?.offsetHeight ?? 620
  const maxX = Math.max(0, window.innerWidth - width)
  const maxY = Math.max(0, window.innerHeight - height)
  return {
    x: Math.min(Math.max(0, x), maxX),
    y: Math.min(Math.max(0, y), maxY),
  }
}

function handleDragMove(event: PointerEvent): void {
  if (!dragState || event.pointerId !== dragState.pointerId) return
  panelPosition.value = clampPanelPosition(
    dragState.left + event.clientX - dragState.startX,
    dragState.top + event.clientY - dragState.startY,
  )
}

function stopDrag(event?: PointerEvent): void {
  if (!dragState || (event && event.pointerId !== dragState.pointerId)) return
  dragState = null
  dragging.value = false
  window.removeEventListener('pointermove', handleDragMove)
  window.removeEventListener('pointerup', stopDrag)
  window.removeEventListener('pointercancel', stopDrag)
}

function startDrag(event: PointerEvent): void {
  if (isMobile.value) return
  if (event.pointerType === 'mouse' && event.button !== 0) return
  const target = event.target as HTMLElement | null
  if (target?.closest('button, a, input, textarea, select')) return
  const panel = panelRef.value
  if (!panel) return
  const rect = panel.getBoundingClientRect()
  panelPosition.value = { x: rect.left, y: rect.top }
  dragState = {
    pointerId: event.pointerId,
    startX: event.clientX,
    startY: event.clientY,
    left: rect.left,
    top: rect.top,
  }
  dragging.value = true
  window.addEventListener('pointermove', handleDragMove)
  window.addEventListener('pointerup', stopDrag)
  window.addEventListener('pointercancel', stopDrag)
  event.preventDefault()
}

function handleViewportResize(): void {
  isMobile.value = window.innerWidth <= 640
  if (isMobile.value) {
    stopDrag()
    return
  }
  if (panelPosition.value) {
    panelPosition.value = clampPanelPosition(panelPosition.value.x, panelPosition.value.y)
  }
}

const canSend = computed(() => !ai.busy && draft.value.trim().length > 0)
const lastAssistantTextKey = computed(() => {
  const list = ai.messages
  const last = list[list.length - 1]
  if (!last || last.role !== 'ASSISTANT' || last.type !== 'TEXT' || last.streaming) return null
  return last.key
})
const filteredConversations = computed(() => {
  const keyword = historyQuery.value.trim().toLowerCase()
  if (!keyword) return ai.conversations
  return ai.conversations.filter((item) =>
    (item.title || '新对话').toLowerCase().includes(keyword),
  )
})

function scrollToBottom(force = false): void {
  if (!autoScroll.value && !force) return
  const el = scrollRef.value
  if (el) el.scrollTop = el.scrollHeight
}

function handleMessagesScroll(): void {
  const el = scrollRef.value
  if (!el) return
  autoScroll.value = el.scrollHeight - el.scrollTop - el.clientHeight < 80
}

async function copyText(text: string): Promise<void> {
  try {
    await navigator.clipboard.writeText(text)
    ElMessage.success('已复制')
  } catch {
    ElMessage.error('复制失败，请手动复制')
  }
}

function openConversation(item: AiConversation): void {
  autoScroll.value = true
  void ai.loadConversation(item.conversationNo)
}

function formatDuration(ms?: number): string {
  if (ms === undefined || ms === null || ms < 0) return ''
  return `用时 ${(ms / 1000).toFixed(1)}s`
}

function currentChatContext(): AiChatContext | undefined {
  const productMatch = /^\/products\/(\d+)/.exec(route.path)
  if (productMatch) return { productId: Number(productMatch[1]) }
  const orderMatch = /^\/orders\/(\d+)/.exec(route.path)
  if (orderMatch) return { orderId: Number(orderMatch[1]) }
  try {
    const raw = sessionStorage.getItem('flashmall_ai_last_context')
    if (raw) {
      const parsed = JSON.parse(raw) as AiChatContext
      if (parsed.productId || parsed.orderId) return parsed
    }
  } catch {
    // 没有可用的浏览上下文时按无上下文处理
  }
  return undefined
}

async function handleRegenerate(): Promise<void> {
  autoScroll.value = true
  await ai.regenerateLast(currentChatContext())
  void nextTick(() => scrollToBottom(true))
}

function openFeedback(msg: AiDisplayMessage): void {
  if (feedbackOpenKey.value === msg.key) {
    feedbackOpenKey.value = null
    return
  }
  feedbackOpenKey.value = msg.key
  feedbackReason.value = msg.feedback?.reason || ''
  feedbackComment.value = msg.feedback?.comment || ''
}

async function submitUpFeedback(msg: AiDisplayMessage): Promise<void> {
  if (feedbackSubmitting.value || msg.feedback?.rating === 'UP') return
  feedbackSubmitting.value = true
  try {
    await ai.submitFeedback(msg, { rating: 'UP' })
    feedbackOpenKey.value = null
    ElMessage.success('感谢您的反馈')
  } catch (error) {
    ElMessage.error(error instanceof Error ? error.message : '反馈提交失败，请稍后重试')
  } finally {
    feedbackSubmitting.value = false
  }
}

function handleDownClick(msg: AiDisplayMessage): void {
  if (msg.feedback?.rating === 'UP') {
    feedbackOpenKey.value = null
    openFeedback(msg)
    return
  }
  openFeedback(msg)
}

async function submitDownFeedback(msg: AiDisplayMessage): Promise<void> {
  if (feedbackSubmitting.value) return
  feedbackSubmitting.value = true
  try {
    await ai.submitFeedback(msg, {
      rating: 'DOWN',
      reason: feedbackReason.value,
      comment: feedbackComment.value.trim(),
    })
    feedbackOpenKey.value = null
    ElMessage.success('感谢反馈，我们会持续改进')
  } catch (error) {
    ElMessage.error(error instanceof Error ? error.message : '反馈提交失败，请稍后重试')
  } finally {
    feedbackSubmitting.value = false
  }
}

function contactSeller(msg: AiDisplayMessage): void {
  if (!msg.handoff?.productId) return
  openLink(`/messages?productId=${msg.handoff.productId}`)
}

function openLink(url: string): void {
  const target = (url || '').trim()
  if (!target) return
  if (target.startsWith('http://') || target.startsWith('https://')) {
    window.open(target, '_blank', 'noopener,noreferrer')
  } else if (target.startsWith('/')) {
    void router.push(target)
  }
  ai.closePanel()
}

async function handleSend(): Promise<void> {
  if (!canSend.value) return
  const text = draft.value.trim()
  draft.value = ''
  autoScroll.value = true
  await ai.sendMessage(text, currentChatContext())
}

function handleConfirm(actionNo: string): void {
  void ai.confirmAction(actionNo, true)
}

function handleCancel(actionNo: string): void {
  void ai.confirmAction(actionNo, false)
}

function startRename(item: AiConversation): void {
  editingNo.value = item.conversationNo
  editTitle.value = item.title
}

function cancelRename(): void {
  editingNo.value = null
  editTitle.value = ''
}

async function saveRename(item: AiConversation): Promise<void> {
  const title = editTitle.value.trim()
  if (!title) {
    ElMessage.warning('会话标题不能为空')
    return
  }
  try {
    await ai.renameConversation(item.conversationNo, title)
    ElMessage.success('会话已重命名')
    cancelRename()
  } catch (error) {
    ElMessage.error(error instanceof Error ? error.message : '重命名失败，请稍后重试')
  }
}

async function handleDelete(item: AiConversation): Promise<void> {
  const ok = await confirmDialog(
    `删除后将同时清除「${item.title}」的全部消息、确认记录和工具调用记录，且无法恢复。确定删除吗？`,
    '删除会话',
    'warning',
  )
  if (!ok) return
  try {
    await ai.deleteConversation(item.conversationNo)
    ElMessage.success('会话已删除')
  } catch (error) {
    ElMessage.error(error instanceof Error ? error.message : '删除失败，请稍后重试')
  }
}

function formatTime(value?: string): string {
  if (!value) return ''
  const date = new Date(value)
  if (Number.isNaN(date.getTime())) return value.replace('T', ' ').slice(0, 16)
  const pad = (num: number) => String(num).padStart(2, '0')
  return `${date.getMonth() + 1}-${pad(date.getDate())} ${pad(date.getHours())}:${pad(date.getMinutes())}`
}

watch(
  () => ai.panelOpen,
  (open) => {
    if (open) {
      autoScroll.value = true
      void nextTick(() => scrollToBottom(true))
    }
  },
)

watch(
  () => ai.activeConversationNo,
  () => {
    autoScroll.value = true
    void nextTick(() => scrollToBottom(true))
  },
)

watch(
  () => ai.messages,
  () => {
    void nextTick(() => scrollToBottom())
  },
  { deep: true },
)

watch(
  () => [ai.toolStatus, ai.messagesLoading],
  () => {
    void nextTick(() => scrollToBottom())
  },
)

onMounted(() => {
  handleViewportResize()
  window.addEventListener('resize', handleViewportResize)
  void ai.loadConfig()
})

onBeforeUnmount(() => {
  stopDrag()
  window.removeEventListener('resize', handleViewportResize)
  ai.reset()
})
</script>

<template>
  <div class="ai-widget" data-testid="ai-widget">
    <button
      v-if="!ai.panelOpen"
      type="button"
      class="ai-fab"
      aria-label="打开 AI 客服"
      data-testid="ai-fab"
      @click="ai.openPanel()"
    >
      <span class="ai-fab-icon" aria-hidden="true">🤖</span>
      <span class="ai-fab-label">AI 客服</span>
    </button>

    <section
      v-if="ai.panelOpen"
      ref="panelRef"
      class="ai-panel"
      :class="{ dragging }"
      :style="panelStyle"
      role="dialog"
      aria-label="AI 客服"
      data-testid="ai-panel"
    >
      <header
        class="ai-header"
        title="按住标题栏可拖动窗口"
        data-testid="ai-drag-handle"
        @pointerdown="startDrag"
      >
        <div class="ai-header-title">
          <span class="ai-header-avatar" aria-hidden="true">🤖</span>
          <div class="ai-header-text">
            <strong>AI 客服</strong>
            <span>FlashMall 智能助手</span>
          </div>
        </div>
        <div class="ai-header-actions">
          <button
            type="button"
            class="ai-header-btn"
            title="新对话"
            aria-label="新对话"
            data-testid="ai-new-chat"
            :disabled="ai.busy"
            @click="ai.newConversation()"
          >
            新对话
          </button>
          <button
            type="button"
            class="ai-header-btn"
            :class="{ active: ai.historyOpen }"
            title="历史会话"
            aria-label="历史会话"
            data-testid="ai-history-btn"
            @click="ai.toggleHistory()"
          >
            历史
          </button>
          <button
            type="button"
            class="ai-header-close"
            title="关闭"
            aria-label="关闭 AI 客服"
            data-testid="ai-close-btn"
            @click="ai.closePanel()"
          >
            ×
          </button>
        </div>
      </header>

      <div v-if="!ai.configLoaded" class="ai-state">正在加载...</div>

      <div v-else-if="!ai.enabled" class="ai-state" data-testid="ai-disabled">
        AI 客服暂未开放，请稍后再试
      </div>

      <template v-else>
        <div v-if="ai.historyOpen" class="ai-history" data-testid="ai-history">
          <div class="ai-history-head">
            <span>历史会话</span>
            <button
              type="button"
              class="ai-history-back"
              data-testid="ai-history-back"
              @click="ai.toggleHistory()"
            >
              返回对话
            </button>
          </div>
          <div v-if="ai.conversationsLoading" class="ai-state">正在加载历史会话...</div>
          <div v-else-if="ai.conversations.length === 0" class="ai-state">
            暂无历史会话，开始和 AI 客服聊聊吧
          </div>
          <template v-else>
            <div class="ai-history-search">
              <input
                v-model="historyQuery"
                class="ai-history-search-input"
                type="search"
                placeholder="搜索历史会话"
                aria-label="搜索历史会话"
                data-testid="ai-history-search"
              />
            </div>
            <div v-if="filteredConversations.length === 0" class="ai-state">
              没有匹配的历史会话
            </div>
            <ul v-else class="ai-history-list">
            <li
              v-for="item in filteredConversations"
              :key="item.conversationNo"
              class="ai-history-item"
              :class="{ active: item.conversationNo === ai.activeConversationNo }"
              data-testid="ai-history-item"
            >
              <template v-if="editingNo === item.conversationNo">
                <div class="ai-history-edit">
                  <input
                    v-model="editTitle"
                    class="ai-history-input"
                    maxlength="100"
                    aria-label="会话标题"
                    data-testid="ai-rename-input"
                    @keydown.enter.prevent="saveRename(item)"
                    @keydown.esc="cancelRename()"
                  />
                  <div class="ai-history-edit-actions">
                    <button
                      type="button"
                      class="ai-mini-btn primary"
                      data-testid="ai-rename-save"
                      @click="saveRename(item)"
                    >
                      保存
                    </button>
                    <button type="button" class="ai-mini-btn" @click="cancelRename()">
                      取消
                    </button>
                  </div>
                </div>
              </template>
              <template v-else>
                <button
                  type="button"
                  class="ai-history-main"
                  data-testid="ai-history-open"
                  :disabled="ai.busy"
                  @click="openConversation(item)"
                >
                  <span class="ai-history-title">{{ item.title || '新对话' }}</span>
                  <span class="ai-history-time">{{ formatTime(item.lastMessageAt || item.updatedAt) }}</span>
                </button>
                <div class="ai-history-actions">
                  <button
                    type="button"
                    class="ai-mini-btn"
                    data-testid="ai-rename-btn"
                    :disabled="ai.busy"
                    @click="startRename(item)"
                  >
                    重命名
                  </button>
                  <button
                    type="button"
                    class="ai-mini-btn danger"
                    data-testid="ai-delete-btn"
                    :disabled="ai.busy"
                    @click="handleDelete(item)"
                  >
                    删除
                  </button>
                </div>
              </template>
            </li>
            </ul>
          </template>
        </div>

        <template v-else>
          <div
            ref="scrollRef"
            class="ai-messages"
            data-testid="ai-messages"
            @scroll.passive="handleMessagesScroll"
          >
            <div v-if="ai.messagesLoading" class="ai-state">正在加载对话...</div>
            <template v-else>
              <div v-if="ai.messages.length === 0 && ai.welcome" class="ai-msg assistant" data-testid="ai-welcome">
                <span class="ai-msg-avatar" aria-hidden="true">🤖</span>
                <div class="ai-bubble assistant">{{ ai.welcome }}</div>
              </div>

              <div
                v-for="msg in ai.messages"
                :key="msg.key"
                class="ai-msg"
                :class="msg.role === 'USER' ? 'user' : 'assistant'"
                :data-testid="msg.type === 'ACTION_CARD' ? 'ai-action-message' : 'ai-message'"
              >
                <span v-if="msg.role !== 'USER' && msg.type !== 'ACTION_CARD'" class="ai-msg-avatar" aria-hidden="true">
                  🤖
                </span>
                <div class="ai-msg-body">
                  <template v-if="msg.type === 'ACTION_CARD' && msg.action">
                    <AiActionCard
                      :action="msg.action"
                      :busy="ai.confirmingActionNo !== null"
                      @confirm="handleConfirm(msg.action.actionNo)"
                      @cancel="handleCancel(msg.action.actionNo)"
                    />
                  </template>
                  <template v-else>
                    <div
                      v-if="msg.role === 'USER'"
                      class="ai-bubble user"
                    >
                      {{ msg.content }}
                    </div>
                    <div
                      v-else
                      class="ai-bubble assistant markdown"
                      :class="{ error: msg.error }"
                      v-html="renderMarkdown(msg.content)"
                    ></div>
                    <div
                      v-if="msg.role === 'ASSISTANT' && !msg.streaming && msg.content"
                      class="ai-msg-meta"
                    >
                      <span v-if="msg.elapsedMs !== undefined" class="ai-msg-elapsed">
                        {{ formatDuration(msg.elapsedMs) }}
                      </span>
                      <button
                        v-if="!msg.error"
                        type="button"
                        class="ai-copy-btn"
                        data-testid="ai-copy-btn"
                        @click="copyText(msg.content)"
                      >
                        复制
                      </button>
                      <button
                        v-if="msg.error && msg.key === lastAssistantTextKey"
                        type="button"
                        class="ai-copy-btn"
                        data-testid="ai-regenerate-btn"
                        :disabled="ai.busy"
                        @click="handleRegenerate"
                      >
                        重试
                      </button>
                      <span
                        v-if="!msg.error && msg.serverId"
                        class="ai-feedback-actions"
                      >
                        <button
                          type="button"
                          class="ai-feedback-btn"
                          :class="{ active: msg.feedback?.rating === 'UP' }"
                          title="有帮助"
                          aria-label="有帮助"
                          data-testid="ai-feedback-up"
                          :disabled="feedbackSubmitting"
                          @click="submitUpFeedback(msg)"
                        >
                          👍
                        </button>
                        <button
                          type="button"
                          class="ai-feedback-btn"
                          :class="{ active: msg.feedback?.rating === 'DOWN' }"
                          title="需要改进"
                          aria-label="需要改进"
                          data-testid="ai-feedback-down"
                          :disabled="feedbackSubmitting"
                          @click="handleDownClick(msg)"
                        >
                          👎
                        </button>
                      </span>
                    </div>
                    <div
                      v-if="feedbackOpenKey === msg.key"
                      class="ai-feedback-panel"
                      data-testid="ai-feedback-panel"
                    >
                      <div class="ai-feedback-reasons">
                        <button
                          v-for="reason in feedbackReasons"
                          :key="reason"
                          type="button"
                          class="ai-feedback-reason"
                          :class="{ active: feedbackReason === reason }"
                          @click="feedbackReason = feedbackReason === reason ? '' : reason"
                        >
                          {{ reason }}
                        </button>
                      </div>
                      <textarea
                        v-model="feedbackComment"
                        class="ai-feedback-comment"
                        rows="2"
                        maxlength="200"
                        placeholder="补充说明（选填）"
                        data-testid="ai-feedback-comment"
                      ></textarea>
                      <div class="ai-feedback-submit-row">
                        <button type="button" class="ai-mini-btn" @click="feedbackOpenKey = null">取消</button>
                        <button
                          type="button"
                          class="ai-mini-btn primary"
                          data-testid="ai-feedback-submit"
                          :disabled="feedbackSubmitting"
                          @click="submitDownFeedback(msg)"
                        >
                          {{ feedbackSubmitting ? '提交中...' : '提交反馈' }}
                        </button>
                      </div>
                    </div>
                    <div v-if="msg.handoff" class="ai-handoff-row">
                      <button
                        type="button"
                        class="ai-handoff-btn"
                        data-testid="ai-handoff-btn"
                        :disabled="ai.busy"
                        @click="contactSeller(msg)"
                      >
                        联系卖家：{{ msg.handoff.shopName }} →
                      </button>
                    </div>
                    <div v-if="msg.links && msg.links.length > 0" class="ai-links">
                      <span class="ai-links-label">相关来源</span>
                      <button
                        v-for="link in msg.links"
                        :key="link.url"
                        type="button"
                        class="ai-link"
                        data-testid="ai-link"
                        @click="openLink(link.url)"
                      >
                        {{ link.title }} →
                      </button>
                    </div>
                  </template>
                </div>
              </div>

              <div v-if="ai.toolStatus" class="ai-tool-status" data-testid="ai-tool-status">
                <span class="ai-dot-spinner" aria-hidden="true"></span>
                {{ ai.toolStatus }}...
              </div>
              <div
                v-else-if="ai.streaming"
                class="ai-tool-status"
                data-testid="ai-thinking"
              >
                <span class="ai-dot-spinner" aria-hidden="true"></span>
                正在思考...
              </div>
            </template>
          </div>

          <div v-if="ai.errorMessage" class="ai-error" role="alert" data-testid="ai-error">
            {{ ai.errorMessage }}
          </div>

          <form class="ai-input-area" @submit.prevent="handleSend">
            <textarea
              v-model="draft"
              class="ai-input"
              rows="1"
              maxlength="1000"
              placeholder="想找点什么？可以问我商品、订单或售后问题"
              aria-label="输入消息"
              data-testid="ai-input"
              :disabled="ai.busy"
              @keydown.enter.exact.prevent="handleSend"
            ></textarea>
            <button
              v-if="ai.streaming"
              type="button"
              class="ai-stop-btn"
              data-testid="ai-stop-btn"
              @click="ai.stopStreaming()"
            >
              停止
            </button>
            <button
              v-else
              type="submit"
              class="ai-send-btn"
              data-testid="ai-send-btn"
              :disabled="!canSend"
            >
              发送
            </button>
          </form>
          <div class="ai-hint">以上内容仅供参考，下单后请您在订单页手动完成支付</div>
        </template>
      </template>
    </section>
  </div>
</template>

<style scoped>
.ai-widget {
  position: fixed;
  right: 24px;
  bottom: 24px;
  z-index: 2000;
  font-family: inherit;
}

.ai-fab {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  height: 48px;
  padding: 0 18px;
  border: none;
  border-radius: 999px;
  background: linear-gradient(135deg, #f06a2b, #e2591f);
  box-shadow: 0 10px 24px rgba(226, 89, 31, 0.32);
  color: #fff;
  font-size: 14px;
  font-weight: 700;
  cursor: pointer;
  transition: transform 0.16s ease, box-shadow 0.16s ease;
}

.ai-fab:hover {
  transform: translateY(-2px);
  box-shadow: 0 14px 28px rgba(226, 89, 31, 0.38);
}

.ai-fab-icon {
  font-size: 19px;
  line-height: 1;
}

.ai-panel {
  position: fixed;
  right: 24px;
  bottom: 24px;
  display: flex;
  flex-direction: column;
  width: 400px;
  max-width: calc(100vw - 32px);
  height: 620px;
  max-height: calc(100vh - 48px);
  border: 1px solid #f3e2d6;
  border-radius: 16px;
  background: #fff;
  box-shadow: 0 20px 50px rgba(60, 35, 20, 0.2);
  overflow: hidden;
  box-sizing: border-box;
}

.ai-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  flex: 0 0 auto;
  padding: 12px 14px;
  background: linear-gradient(135deg, #fff6ef, #fff);
  border-bottom: 1px solid #f3e5dc;
  cursor: grab;
  touch-action: none;
  user-select: none;
}

.ai-panel.dragging .ai-header {
  cursor: grabbing;
}

.ai-panel.dragging {
  box-shadow: 0 24px 60px rgba(60, 35, 20, 0.26);
}

.ai-header-title {
  display: flex;
  align-items: center;
  gap: 9px;
  min-width: 0;
}

.ai-header-avatar {
  display: inline-grid;
  place-items: center;
  width: 34px;
  height: 34px;
  border-radius: 50%;
  background: #ffe9db;
  font-size: 18px;
  flex: 0 0 auto;
}

.ai-header-text {
  display: flex;
  flex-direction: column;
  min-width: 0;
}

.ai-header-text strong {
  color: #2c2320;
  font-size: 14px;
  line-height: 1.3;
}

.ai-header-text span {
  color: #9a877c;
  font-size: 11px;
  line-height: 1.4;
  white-space: nowrap;
}

.ai-header-actions {
  display: flex;
  align-items: center;
  gap: 6px;
  flex: 0 0 auto;
}

.ai-header-btn {
  padding: 5px 9px;
  border: 1px solid #f0dccf;
  border-radius: 7px;
  background: #fff;
  color: #6b5e56;
  font-size: 12px;
  cursor: pointer;
  transition: all 0.15s ease;
}

.ai-header-btn:hover:not(:disabled),
.ai-header-btn.active {
  border-color: #f2c3a4;
  background: #fff3ea;
  color: #c24a14;
}

.ai-header-btn:disabled {
  opacity: 0.5;
  cursor: not-allowed;
}

.ai-header-close {
  display: inline-grid;
  place-items: center;
  width: 28px;
  height: 28px;
  padding: 0;
  border: none;
  border-radius: 50%;
  background: transparent;
  color: #9a877c;
  font-size: 22px;
  line-height: 1;
  cursor: pointer;
}

.ai-header-close:hover {
  background: #f8ece4;
  color: #c24a14;
}

.ai-state {
  padding: 36px 20px;
  color: #9a877c;
  font-size: 13px;
  text-align: center;
}

.ai-messages {
  flex: 1 1 auto;
  min-height: 0;
  padding: 14px;
  overflow-y: auto;
  overflow-x: hidden;
  background: #fffdfb;
}

.ai-msg {
  display: flex;
  align-items: flex-start;
  gap: 8px;
  margin-bottom: 12px;
  min-width: 0;
}

.ai-msg.user {
  justify-content: flex-end;
}

.ai-msg-avatar {
  display: inline-grid;
  place-items: center;
  flex: 0 0 auto;
  width: 28px;
  height: 28px;
  border-radius: 50%;
  background: #ffe9db;
  font-size: 15px;
}

.ai-msg-body {
  display: flex;
  flex-direction: column;
  gap: 6px;
  min-width: 0;
  max-width: calc(100% - 36px);
}

.ai-msg.user .ai-msg-body {
  align-items: flex-end;
  max-width: 84%;
}

.ai-msg.assistant:has(.ai-action-card) .ai-msg-body {
  flex: 1 1 auto;
  max-width: 100%;
}

.ai-bubble {
  padding: 9px 12px;
  border-radius: 12px;
  font-size: 13px;
  line-height: 1.65;
  white-space: pre-wrap;
  word-break: break-word;
  overflow-wrap: anywhere;
}

.ai-bubble.assistant {
  border: 1px solid #f3e5dc;
  border-top-left-radius: 4px;
  background: #fff;
  color: #3a2f29;
}

.ai-bubble.user {
  border-top-right-radius: 4px;
  background: linear-gradient(135deg, #f06a2b, #e2591f);
  color: #fff;
}

.ai-bubble.error {
  border-color: #f3cfc9;
  background: #fff5f3;
  color: #a33a2a;
}

.ai-bubble.markdown {
  white-space: normal;
}

.ai-bubble.markdown :deep(p) {
  margin: 0 0 6px;
}

.ai-bubble.markdown :deep(p:last-child) {
  margin-bottom: 0;
}

.ai-bubble.markdown :deep(ul),
.ai-bubble.markdown :deep(ol) {
  margin: 4px 0 6px;
  padding-left: 20px;
}

.ai-bubble.markdown :deep(li) {
  margin: 2px 0;
}

.ai-bubble.markdown :deep(h1),
.ai-bubble.markdown :deep(h2),
.ai-bubble.markdown :deep(h3),
.ai-bubble.markdown :deep(h4) {
  margin: 8px 0 4px;
  font-size: 13px;
  font-weight: 700;
}

.ai-bubble.markdown :deep(code) {
  padding: 1px 4px;
  border-radius: 4px;
  background: #f6efe9;
  font-size: 12px;
}

.ai-bubble.markdown :deep(pre) {
  margin: 6px 0;
  padding: 8px 10px;
  border-radius: 8px;
  background: #2c2320;
  color: #fff7f1;
  overflow-x: auto;
}

.ai-bubble.markdown :deep(pre code) {
  padding: 0;
  background: transparent;
  color: inherit;
}

.ai-bubble.markdown :deep(blockquote) {
  margin: 6px 0;
  padding: 2px 10px;
  border-left: 3px solid #f0c6aa;
  color: #7b6a60;
}

.ai-bubble.markdown :deep(table) {
  display: block;
  margin: 6px 0;
  border-collapse: collapse;
  overflow-x: auto;
  font-size: 12px;
}

.ai-bubble.markdown :deep(th),
.ai-bubble.markdown :deep(td) {
  padding: 4px 8px;
  border: 1px solid #f0e0d4;
}

.ai-bubble.markdown :deep(a) {
  color: #c24a14;
  text-decoration: underline;
}

.ai-msg-meta {
  display: flex;
  align-items: center;
  justify-content: flex-start;
  gap: 6px;
}

.ai-msg-elapsed {
  color: #a39085;
  font-size: 11px;
}

.ai-copy-btn:disabled {
  opacity: 0.5;
  cursor: not-allowed;
}

.ai-copy-btn {
  padding: 2px 8px;
  border: 1px solid #f0e2d8;
  border-radius: 6px;
  background: #fff;
  color: #9a877c;
  font-size: 11px;
  cursor: pointer;
}

.ai-copy-btn:hover {
  border-color: #f2c3a4;
  color: #c24a14;
}

.ai-feedback-actions {
  display: inline-flex;
  align-items: center;
  gap: 4px;
}

.ai-feedback-btn {
  width: 26px;
  height: 22px;
  padding: 0;
  border: 1px solid #f0e2d8;
  border-radius: 6px;
  background: #fff;
  font-size: 12px;
  line-height: 1;
  cursor: pointer;
  opacity: 0.72;
}

.ai-feedback-btn:hover:not(:disabled),
.ai-feedback-btn.active {
  border-color: #f2a778;
  background: #fff3e8;
  opacity: 1;
}

.ai-feedback-btn:disabled {
  cursor: not-allowed;
  opacity: 0.5;
}

.ai-feedback-panel {
  display: flex;
  flex-direction: column;
  gap: 8px;
  padding: 10px;
  border: 1px solid #f2dfd3;
  border-radius: 10px;
  background: #fffaf6;
}

.ai-feedback-reasons {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}

.ai-feedback-reason {
  padding: 4px 9px;
  border: 1px solid #f0e2d8;
  border-radius: 999px;
  background: #fff;
  color: #7c685c;
  font-size: 11px;
  cursor: pointer;
}

.ai-feedback-reason.active {
  border-color: #f0a67c;
  background: #fff0e2;
  color: #c24a14;
  font-weight: 600;
}

.ai-feedback-comment {
  width: 100%;
  box-sizing: border-box;
  padding: 7px 9px;
  border: 1px solid #f0e2d8;
  border-radius: 8px;
  font-family: inherit;
  font-size: 12px;
  line-height: 1.5;
  resize: vertical;
  outline: none;
}

.ai-feedback-comment:focus {
  border-color: #f0a67c;
}

.ai-feedback-submit-row {
  display: flex;
  justify-content: flex-end;
  gap: 6px;
}

.ai-handoff-row {
  display: flex;
}

.ai-handoff-btn {
  padding: 6px 12px;
  border: 1px solid #f0a67c;
  border-radius: 999px;
  background: #fff3e6;
  color: #c24a14;
  font-size: 12px;
  font-weight: 600;
  cursor: pointer;
}

.ai-handoff-btn:hover:not(:disabled) {
  background: #ffe7d1;
}

.ai-handoff-btn:disabled {
  cursor: not-allowed;
  opacity: 0.5;
}

.ai-links {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px;
}

.ai-links-label {
  color: #a39085;
  font-size: 11px;
}

.ai-link {
  max-width: 100%;
  padding: 5px 10px;
  border: 1px solid #f3d4bd;
  border-radius: 999px;
  background: #fff7f1;
  color: #c24a14;
  font-size: 12px;
  font-weight: 600;
  text-align: left;
  cursor: pointer;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.ai-link:hover {
  background: #ffeede;
}

.ai-tool-status {
  display: flex;
  align-items: center;
  gap: 7px;
  margin: 2px 0 10px 36px;
  color: #9a877c;
  font-size: 12px;
}

.ai-dot-spinner {
  width: 10px;
  height: 10px;
  border: 2px solid #f0d4c0;
  border-top-color: #e2591f;
  border-radius: 50%;
  animation: ai-spin 0.8s linear infinite;
  flex: 0 0 auto;
}

@keyframes ai-spin {
  to {
    transform: rotate(360deg);
  }
}

.ai-error {
  flex: 0 0 auto;
  margin: 0 12px 8px;
  padding: 8px 10px;
  border: 1px solid #f3cfc9;
  border-radius: 8px;
  background: #fff5f3;
  color: #a33a2a;
  font-size: 12px;
  line-height: 1.5;
}

.ai-input-area {
  display: flex;
  align-items: flex-end;
  gap: 8px;
  flex: 0 0 auto;
  padding: 10px 12px 6px;
  border-top: 1px solid #f3e5dc;
  background: #fff;
}

.ai-input {
  flex: 1 1 auto;
  min-width: 0;
  max-height: 96px;
  padding: 9px 11px;
  border: 1px solid #ead8cc;
  border-radius: 10px;
  background: #fffdfb;
  color: #2c2320;
  font: inherit;
  font-size: 13px;
  line-height: 1.5;
  resize: none;
  outline: none;
}

.ai-input:focus {
  border-color: #e59a6e;
  box-shadow: 0 0 0 2px rgba(226, 89, 31, 0.1);
}

.ai-input:disabled {
  background: #f7f2ee;
}

.ai-send-btn {
  flex: 0 0 auto;
  height: 38px;
  padding: 0 16px;
  border: none;
  border-radius: 10px;
  background: linear-gradient(135deg, #f06a2b, #e2591f);
  color: #fff;
  font-size: 13px;
  font-weight: 700;
  cursor: pointer;
}

.ai-send-btn:disabled {
  background: #f0d9cb;
  color: #fff;
  cursor: not-allowed;
}

.ai-stop-btn {
  flex: 0 0 auto;
  height: 38px;
  padding: 0 14px;
  border: 1px solid #e6b4ad;
  border-radius: 10px;
  background: #fff;
  color: #c0392b;
  font-size: 13px;
  font-weight: 700;
  cursor: pointer;
}

.ai-stop-btn:hover {
  background: #fff3f1;
}

.ai-hint {
  flex: 0 0 auto;
  padding: 0 12px 9px;
  background: #fff;
  color: #b3a399;
  font-size: 11px;
  line-height: 1.4;
  text-align: center;
}

.ai-history {
  display: flex;
  flex-direction: column;
  flex: 1 1 auto;
  min-height: 0;
  background: #fffdfb;
}

.ai-history-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  padding: 10px 14px;
  border-bottom: 1px solid #f6e9e0;
  color: #5f5048;
  font-size: 13px;
  font-weight: 700;
}

.ai-history-back {
  padding: 4px 9px;
  border: 1px solid #f0dccf;
  border-radius: 7px;
  background: #fff;
  color: #c24a14;
  font-size: 12px;
  cursor: pointer;
}

.ai-history-search {
  flex: 0 0 auto;
  padding: 8px 8px 0;
}

.ai-history-search-input {
  width: 100%;
  box-sizing: border-box;
  padding: 7px 10px;
  border: 1px solid #ead8cc;
  border-radius: 8px;
  background: #fffdfb;
  color: #2c2320;
  font: inherit;
  font-size: 12px;
  outline: none;
}

.ai-history-search-input:focus {
  border-color: #e59a6e;
}

.ai-history-list {
  flex: 1 1 auto;
  margin: 0;
  padding: 8px;
  list-style: none;
  overflow-y: auto;
}

.ai-history-item {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 9px 10px;
  border: 1px solid transparent;
  border-radius: 10px;
  background: #fff;
  margin-bottom: 6px;
}

.ai-history-item.active {
  border-color: #f3c9a9;
  background: #fff7f1;
}

.ai-history-main {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 2px;
  flex: 1 1 auto;
  min-width: 0;
  padding: 0;
  border: none;
  background: transparent;
  text-align: left;
  cursor: pointer;
}

.ai-history-main:disabled {
  cursor: not-allowed;
  opacity: 0.6;
}

.ai-history-title {
  max-width: 100%;
  overflow: hidden;
  color: #3a2f29;
  font-size: 13px;
  font-weight: 600;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.ai-history-time {
  color: #a8978c;
  font-size: 11px;
}

.ai-history-actions {
  display: flex;
  align-items: center;
  gap: 5px;
  flex: 0 0 auto;
}

.ai-mini-btn {
  padding: 4px 7px;
  border: 1px solid #efdfd3;
  border-radius: 6px;
  background: #fff;
  color: #7b6a60;
  font-size: 11px;
  cursor: pointer;
  white-space: nowrap;
}

.ai-mini-btn:hover:not(:disabled) {
  background: #fff4ec;
  color: #c24a14;
}

.ai-mini-btn.primary {
  border-color: #e2591f;
  background: #e2591f;
  color: #fff;
}

.ai-mini-btn.danger:hover:not(:disabled) {
  border-color: #e6b4ad;
  background: #fff3f1;
  color: #c0392b;
}

.ai-mini-btn:disabled {
  opacity: 0.5;
  cursor: not-allowed;
}

.ai-history-edit {
  display: flex;
  flex-direction: column;
  gap: 6px;
  flex: 1 1 auto;
  min-width: 0;
}

.ai-history-input {
  width: 100%;
  box-sizing: border-box;
  padding: 6px 8px;
  border: 1px solid #e59a6e;
  border-radius: 7px;
  color: #2c2320;
  font: inherit;
  font-size: 13px;
  outline: none;
}

.ai-history-edit-actions {
  display: flex;
  justify-content: flex-end;
  gap: 6px;
}

@media (max-width: 640px) {
  .ai-widget {
    right: 16px;
    bottom: 16px;
  }

  .ai-panel {
    inset: 0;
    width: 100vw;
    max-width: 100vw;
    height: 100vh;
    height: 100dvh;
    max-height: 100dvh;
    border: none;
    border-radius: 0;
  }

  .ai-fab {
    height: 44px;
    padding: 0 15px;
  }
}
</style>
