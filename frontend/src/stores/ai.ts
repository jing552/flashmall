import { computed, ref } from 'vue'
import { defineStore } from 'pinia'
import {
  deleteAiConversationApi,
  getAiActionApi,
  getAiConfigApi,
  listAiConversationsApi,
  listAiMessagesApi,
  renameAiConversationApi,
  streamAiChat,
  streamAiConfirmAction,
  submitAiFeedbackApi,
  type AiActionRequiredPayload,
  type AiActionResultPayload,
  type AiChatContext,
  type AiFallbackPayload,
  type AiMessageEndPayload,
  type AiSessionPayload,
  type AiTextDeltaPayload,
  type AiToolStatusPayload,
} from '../api/ai'
import { ApiError } from '../api/http'
import { useAuthStore } from './auth'
import type {
  AiActionView,
  AiConversation,
  AiHandoff,
  AiLink,
  AiMessage,
  AiMessageFeedback,
} from '../types'

export interface AiDisplayMessage {
  key: string
  serverId?: number
  role: 'USER' | 'ASSISTANT'
  type: 'TEXT' | 'ACTION_CARD'
  content: string
  action?: AiActionView | null
  links?: AiLink[]
  handoff?: AiHandoff | null
  feedback?: AiMessageFeedback | null
  streaming?: boolean
  error?: boolean
  elapsedMs?: number
  createdAt?: string
}

const GENERIC_ERROR = 'AI 客服暂时无法处理，请稍后再试'

function userFacingError(error: unknown): string {
  if (error instanceof ApiError && [400, 429, 503].includes(error.status) && error.message) {
    return error.message
  }
  return GENERIC_ERROR
}

function isAbortError(error: unknown): boolean {
  return error instanceof DOMException && error.name === 'AbortError'
}

let localKeySeq = 0
function nextKey(prefix: string): string {
  localKeySeq += 1
  return `${prefix}-${Date.now()}-${localKeySeq}`
}

export const useAiStore = defineStore('ai', () => {
  const auth = useAuthStore()
  const enabled = ref(false)
  const configLoaded = ref(false)
  const welcome = ref('')
  const panelOpen = ref(false)
  const historyOpen = ref(false)
  const activeConversationNo = ref<string | null>(null)
  const messages = ref<AiDisplayMessage[]>([])
  const conversations = ref<AiConversation[]>([])
  const conversationsLoading = ref(false)
  const messagesLoading = ref(false)
  const streaming = ref(false)
  const toolStatus = ref('')
  const confirmingActionNo = ref<string | null>(null)
  const errorMessage = ref('')

  let controller: AbortController | null = null
  let streamStartedAt = 0

  const busy = computed(
    () => streaming.value || confirmingActionNo.value !== null || messagesLoading.value,
  )
  const canUse = computed(() => enabled.value)

  function conversationStorageKey(): string | null {
    const userId = auth.user?.id
    return userId ? `flashmall_ai_last_conversation_${userId}` : null
  }

  function rememberConversation(conversationNo: string | null): void {
    const key = conversationStorageKey()
    if (!key) return
    try {
      if (conversationNo) localStorage.setItem(key, conversationNo)
      else localStorage.removeItem(key)
    } catch {
      // 本地存储不可用时不影响对话
    }
  }

  function readRememberedConversation(): string | null {
    const key = conversationStorageKey()
    if (!key) return null
    try {
      const value = localStorage.getItem(key)
      return value && value.trim() ? value.trim() : null
    } catch {
      return null
    }
  }

  async function loadConfig(force = false): Promise<void> {
    if (configLoaded.value && !force) return
    try {
      const config = await getAiConfigApi()
      enabled.value = Boolean(config.enabled)
      welcome.value = config.welcome || ''
    } catch {
      enabled.value = false
    } finally {
      configLoaded.value = true
    }
  }

  function openPanel(): void {
    panelOpen.value = true
    void loadConfig().then(() => {
      if (enabled.value) void restoreLastConversation()
    })
  }

  function closePanel(): void {
    panelOpen.value = false
  }

  function togglePanel(): void {
    if (panelOpen.value) closePanel()
    else openPanel()
  }

  function newConversation(): void {
    if (busy.value) return
    rememberConversation(null)
    activeConversationNo.value = null
    messages.value = []
    historyOpen.value = false
    toolStatus.value = ''
    errorMessage.value = ''
  }

  async function loadConversations(): Promise<void> {
    conversationsLoading.value = true
    try {
      const result = await listAiConversationsApi(1, 50)
      conversations.value = result.records
    } catch (error) {
      errorMessage.value = userFacingError(error)
    } finally {
      conversationsLoading.value = false
    }
  }

  async function refreshConversationsSilently(): Promise<void> {
    try {
      const result = await listAiConversationsApi(1, 50)
      conversations.value = result.records
    } catch {
      // 刷新历史列表失败不影响当前对话
    }
  }

  function toggleHistory(): void {
    historyOpen.value = !historyOpen.value
    if (historyOpen.value) {
      errorMessage.value = ''
      void loadConversations()
    }
  }

  function mapServerMessage(message: AiMessage): AiDisplayMessage {
    const role = message.role === 'USER' ? 'USER' : 'ASSISTANT'
    if (message.messageType === 'ACTION_CARD' && message.action) {
      return {
        key: `action-${message.action.actionNo}`,
        serverId: message.id,
        role: 'ASSISTANT',
        type: 'ACTION_CARD',
        content: message.content || message.action.card?.title || '',
        action: message.action,
        createdAt: message.createdAt,
      }
    }
    return {
      key: `srv-${message.id}`,
      serverId: message.id,
      role,
      type: 'TEXT',
      content: message.content,
      links: message.metadata?.links ?? [],
      handoff: message.metadata?.handoff ?? null,
      feedback: message.feedback ?? null,
      elapsedMs: message.metadata?.elapsedMs,
      createdAt: message.createdAt,
    }
  }

  async function loadConversation(conversationNo: string, silentNotFound = false): Promise<void> {
    if (streaming.value || confirmingActionNo.value !== null) return
    messagesLoading.value = true
    errorMessage.value = ''
    try {
      const result = await listAiMessagesApi(conversationNo, 1, 200)
      activeConversationNo.value = conversationNo
      messages.value = result.records
        .slice()
        .sort((a, b) => a.id - b.id)
        .map(mapServerMessage)
      toolStatus.value = ''
      historyOpen.value = false
      rememberConversation(conversationNo)
    } catch (error) {
      if (silentNotFound && error instanceof ApiError && error.status === 404) {
        rememberConversation(null)
        return
      }
      if (!silentNotFound) errorMessage.value = userFacingError(error)
    } finally {
      messagesLoading.value = false
    }
  }

  async function restoreLastConversation(): Promise<void> {
    if (busy.value || activeConversationNo.value || messages.value.length > 0) return
    const saved = readRememberedConversation()
    if (!saved) return
    await loadConversation(saved, true)
  }

  async function renameConversation(conversationNo: string, title: string): Promise<void> {
    const updated = await renameAiConversationApi(conversationNo, title)
    const target = conversations.value.find((item) => item.conversationNo === conversationNo)
    if (target) {
      target.title = updated.title
      target.updatedAt = updated.updatedAt
    }
  }

  async function deleteConversation(conversationNo: string): Promise<void> {
    await deleteAiConversationApi(conversationNo)
    conversations.value = conversations.value.filter(
      (item) => item.conversationNo !== conversationNo,
    )
    if (activeConversationNo.value === conversationNo) {
      rememberConversation(null)
      activeConversationNo.value = null
      messages.value = []
      historyOpen.value = false
    }
  }

  function findActionMessage(actionNo: string): AiDisplayMessage | undefined {
    return messages.value.find(
      (item) => item.type === 'ACTION_CARD' && item.action?.actionNo === actionNo,
    )
  }

  function applyActionResult(action: AiActionView): void {
    const target = findActionMessage(action.actionNo)
    if (target) {
      target.action = action
      if (action.card?.title) target.content = action.card.title
      return
    }
    messages.value.push({
      key: `action-${action.actionNo}`,
      role: 'ASSISTANT',
      type: 'ACTION_CARD',
      content: action.card?.title || '',
      action,
    })
  }

  function appendDelta(
    keyRef: { value: string | null },
    delta: string,
    createMessage: () => string,
  ): void {
    if (!delta) return
    if (!keyRef.value) {
      keyRef.value = createMessage()
    }
    const target = messages.value.find((item) => item.key === keyRef.value)
    if (target) target.content += delta
  }

  function finishStreamingMessage(
    key: string | null,
    links?: AiLink[],
    messageId?: number,
    elapsedMs?: number,
    handoff?: AiHandoff | null,
  ): void {
    if (!key) return
    const index = messages.value.findIndex((item) => item.key === key)
    if (index === -1) return
    const target = messages.value[index]
    target.streaming = false
    if (links) {
      target.links = links
    }
    if (handoff) {
      target.handoff = handoff
    }
    if (messageId && messageId > 0) {
      target.serverId = messageId
    }
    if (elapsedMs !== undefined && elapsedMs >= 0) {
      target.elapsedMs = elapsedMs
    }
    if (!target.content && target.type === 'TEXT') {
      messages.value.splice(index, 1)
    }
  }

  async function streamAssistant(
    rawText: string,
    appendUserBubble: boolean,
    context?: AiChatContext,
  ): Promise<void> {
    const text = rawText.trim()
    if (!text || busy.value) return
    if (!configLoaded.value) await loadConfig()
    if (!enabled.value) {
      errorMessage.value = 'AI 客服暂未开放，请稍后再试'
      return
    }
    errorMessage.value = ''
    toolStatus.value = ''
    if (appendUserBubble) {
      messages.value.push({
        key: nextKey('user'),
        role: 'USER',
        type: 'TEXT',
        content: text,
      })
    }

    const isNewConversation = activeConversationNo.value === null
    const startedAt = Date.now()
    streamStartedAt = startedAt
    const streamKeyRef: { value: string | null } = { value: null }
    const createAssistantBubble = (): string => {
      const key = nextKey('assistant')
      messages.value.push({
        key,
        role: 'ASSISTANT',
        type: 'TEXT',
        content: '',
        streaming: true,
      })
      return key
    }

    streaming.value = true
    controller = new AbortController()
    try {
      await streamAiChat(
        activeConversationNo.value,
        text,
        (event, payload) => {
          if (event === 'session') {
            const data = payload as AiSessionPayload
            if (data?.conversationNo) {
              activeConversationNo.value = data.conversationNo
              rememberConversation(data.conversationNo)
            }
          } else if (event === 'text_delta') {
            toolStatus.value = ''
            const data = payload as AiTextDeltaPayload
            appendDelta(streamKeyRef, data?.delta ?? '', createAssistantBubble)
          } else if (event === 'tool_status') {
            const data = payload as AiToolStatusPayload
            toolStatus.value = data?.label || '正在处理'
          } else if (event === 'action_required') {
            toolStatus.value = ''
            finishStreamingMessage(streamKeyRef.value, undefined, undefined, Date.now() - startedAt)
            streamKeyRef.value = null
            const data = payload as AiActionRequiredPayload
            if (data?.action) {
              const existing = findActionMessage(data.action.actionNo)
              if (existing) {
                existing.action = data.action
                existing.serverId = data.messageId
              } else {
                messages.value.push({
                  key: `action-${data.action.actionNo}`,
                  serverId: data.messageId,
                  role: 'ASSISTANT',
                  type: 'ACTION_CARD',
                  content: data.action.card?.title || '',
                  action: data.action,
                })
              }
            }
          } else if (event === 'action_result') {
            const data = payload as AiActionResultPayload
            if (data?.action) applyActionResult(data.action)
          } else if (event === 'fallback') {
            toolStatus.value = ''
            const data = payload as AiFallbackPayload
            const fallbackText = data?.message || GENERIC_ERROR
            if (!streamKeyRef.value) streamKeyRef.value = createAssistantBubble()
            const target = messages.value.find((item) => item.key === streamKeyRef.value)
            if (target) {
              target.content = fallbackText
              target.error = true
              target.elapsedMs = Date.now() - startedAt
            }
          } else if (event === 'message_end') {
            toolStatus.value = ''
            const data = payload as AiMessageEndPayload
            finishStreamingMessage(
              streamKeyRef.value,
              data?.links ?? [],
              data?.messageId,
              data?.elapsedMs ?? Date.now() - startedAt,
              data?.handoff,
            )
            streamKeyRef.value = null
          }
        },
        controller.signal,
        context,
      )
    } catch (error) {
      if (!isAbortError(error)) {
        toolStatus.value = ''
        finishStreamingMessage(streamKeyRef.value)
        streamKeyRef.value = null
        errorMessage.value = userFacingError(error)
      }
    } finally {
      streaming.value = false
      toolStatus.value = ''
      controller = null
      streamStartedAt = 0
      if (isNewConversation && activeConversationNo.value) {
        void refreshConversationsSilently()
      }
    }
  }

  async function sendMessage(rawText: string, context?: AiChatContext): Promise<void> {
    const text = rawText.trim()
    if (!text || busy.value) return
    await streamAssistant(text, true, context)
  }

  async function regenerateLast(context?: AiChatContext): Promise<void> {
    if (busy.value) return
    let lastUserIndex = -1
    for (let i = messages.value.length - 1; i >= 0; i--) {
      if (messages.value[i].role === 'USER') {
        lastUserIndex = i
        break
      }
    }
    if (lastUserIndex < 0) return
    const text = messages.value[lastUserIndex].content.trim()
    if (!text) return
    messages.value.splice(lastUserIndex + 1)
    await streamAssistant(text, false, context)
  }

  async function submitFeedback(
    message: AiDisplayMessage,
    payload: { rating: 'UP' | 'DOWN'; reason?: string; comment?: string },
  ): Promise<AiMessageFeedback> {
    if (!message.serverId) {
      throw new Error('消息尚未保存，请稍后再试')
    }
    const feedback = await submitAiFeedbackApi(message.serverId, payload)
    message.feedback = feedback
    return feedback
  }

  async function confirmAction(actionNo: string, approved: boolean): Promise<void> {
    if (busy.value) return
    errorMessage.value = ''
    toolStatus.value = ''
    confirmingActionNo.value = actionNo
    controller = new AbortController()
    const startedAt = Date.now()
    streamStartedAt = startedAt

    const streamKeyRef: { value: string | null } = { value: null }
    const createAssistantBubble = (): string => {
      const key = nextKey('assistant')
      messages.value.push({
        key,
        role: 'ASSISTANT',
        type: 'TEXT',
        content: '',
        streaming: true,
      })
      return key
    }

    try {
      await streamAiConfirmAction(
        actionNo,
        approved,
        (event, payload) => {
          if (event === 'session') {
            const data = payload as AiSessionPayload
            if (data?.conversationNo) {
              activeConversationNo.value = data.conversationNo
              rememberConversation(data.conversationNo)
            }
          } else if (event === 'action_result') {
            const data = payload as AiActionResultPayload
            if (data?.action) applyActionResult(data.action)
          } else if (event === 'text_delta') {
            toolStatus.value = ''
            const data = payload as AiTextDeltaPayload
            appendDelta(streamKeyRef, data?.delta ?? '', createAssistantBubble)
          } else if (event === 'tool_status') {
            const data = payload as AiToolStatusPayload
            toolStatus.value = data?.label || '正在处理'
          } else if (event === 'action_required') {
            toolStatus.value = ''
            finishStreamingMessage(streamKeyRef.value, undefined, undefined, Date.now() - startedAt)
            streamKeyRef.value = null
            const data = payload as AiActionRequiredPayload
            if (data?.action) applyActionResult(data.action)
          } else if (event === 'fallback') {
            toolStatus.value = ''
            const data = payload as AiFallbackPayload
            const fallbackText = data?.message || GENERIC_ERROR
            if (!streamKeyRef.value) streamKeyRef.value = createAssistantBubble()
            const target = messages.value.find((item) => item.key === streamKeyRef.value)
            if (target) {
              target.content = fallbackText
              target.error = true
              target.elapsedMs = Date.now() - startedAt
            }
          } else if (event === 'message_end') {
            toolStatus.value = ''
            const data = payload as AiMessageEndPayload
            finishStreamingMessage(
              streamKeyRef.value,
              data?.links ?? [],
              data?.messageId,
              data?.elapsedMs ?? Date.now() - startedAt,
            )
            streamKeyRef.value = null
          }
        },
        controller.signal,
      )
    } catch (error) {
      if (!isAbortError(error)) {
        toolStatus.value = ''
        finishStreamingMessage(streamKeyRef.value)
        streamKeyRef.value = null
        errorMessage.value = userFacingError(error)
        try {
          applyActionResult(await getAiActionApi(actionNo))
        } catch {
          // 刷新确认动作状态失败时保留当前卡片状态
        }
      }
    } finally {
      confirmingActionNo.value = null
      toolStatus.value = ''
      controller = null
      streamStartedAt = 0
      void refreshConversationsSilently()
    }
  }

  function stopStreaming(): void {
    if (!controller || !streaming.value) return
    controller.abort()
    controller = null
    streaming.value = false
    toolStatus.value = ''
    const elapsedMs = streamStartedAt > 0 ? Date.now() - streamStartedAt : undefined
    for (let i = messages.value.length - 1; i >= 0; i--) {
      const message = messages.value[i]
      if (!message.streaming) continue
      message.streaming = false
      if (elapsedMs !== undefined) message.elapsedMs = elapsedMs
      if (!message.content) messages.value.splice(i, 1)
    }
    streamStartedAt = 0
  }

  function reset(): void {
    if (controller) {
      controller.abort()
      controller = null
    }
    enabled.value = false
    configLoaded.value = false
    welcome.value = ''
    panelOpen.value = false
    historyOpen.value = false
    activeConversationNo.value = null
    messages.value = []
    conversations.value = []
    conversationsLoading.value = false
    messagesLoading.value = false
    streaming.value = false
    toolStatus.value = ''
    confirmingActionNo.value = null
    errorMessage.value = ''
    streamStartedAt = 0
  }

  return {
    enabled,
    configLoaded,
    welcome,
    panelOpen,
    historyOpen,
    activeConversationNo,
    messages,
    conversations,
    conversationsLoading,
    messagesLoading,
    streaming,
    toolStatus,
    confirmingActionNo,
    errorMessage,
    busy,
    canUse,
    loadConfig,
    openPanel,
    closePanel,
    togglePanel,
    newConversation,
    loadConversations,
    toggleHistory,
    loadConversation,
    restoreLastConversation,
    renameConversation,
    deleteConversation,
    sendMessage,
    regenerateLast,
    submitFeedback,
    confirmAction,
    stopStreaming,
    reset,
  }
})
