import type {
  AiActionView,
  AiConfig,
  AiConversation,
  AiHandoff,
  AiLink,
  AiMessage,
  AiMessageFeedback,
  AuthResponse,
  PageResult,
} from '../types'
import { ApiError, apiRequest } from './http'
import { refreshTokenApi } from './auth'
import {
  getAccessToken,
  getRefreshToken,
  saveAuthSession,
} from '../utils/session'
import { readSseStream, type SseEventHandler } from '../utils/sse'

export interface AiSessionPayload {
  conversationNo: string
}

export interface AiTextDeltaPayload {
  delta: string
}

export interface AiToolStatusPayload {
  tool: string
  label: string
}

export interface AiActionRequiredPayload {
  conversationNo: string
  messageId: number
  action: AiActionView
}

export interface AiActionResultPayload {
  action: AiActionView
}

export interface AiFallbackPayload {
  message: string
}

export interface AiMessageEndPayload {
  conversationNo: string
  messageId: number
  status: string
  links: AiLink[]
  handoff?: AiHandoff
  traceId?: string
  elapsedMs?: number
}

export interface AiChatContext {
  productId?: number
  orderId?: number
}

export function submitAiFeedbackApi(
  messageId: number,
  data: { rating: 'UP' | 'DOWN'; reason?: string; comment?: string },
): Promise<AiMessageFeedback> {
  return apiRequest<AiMessageFeedback>({
    url: `/ai/messages/${messageId}/feedback`,
    method: 'post',
    data,
  })
}

export function getAiConfigApi(): Promise<AiConfig> {
  return apiRequest<AiConfig>({ url: '/ai/config', method: 'get' })
}

export function listAiConversationsApi(
  page = 1,
  size = 50,
): Promise<PageResult<AiConversation>> {
  return apiRequest<PageResult<AiConversation>>({
    url: '/ai/conversations',
    method: 'get',
    params: { page, size },
  })
}

export function listAiMessagesApi(
  conversationNo: string,
  page = 1,
  size = 200,
): Promise<PageResult<AiMessage>> {
  return apiRequest<PageResult<AiMessage>>({
    url: `/ai/conversations/${encodeURIComponent(conversationNo)}/messages`,
    method: 'get',
    params: { page, size },
  })
}

export function renameAiConversationApi(
  conversationNo: string,
  title: string,
): Promise<AiConversation> {
  return apiRequest<AiConversation>({
    url: `/ai/conversations/${encodeURIComponent(conversationNo)}`,
    method: 'put',
    data: { title },
  })
}

export function deleteAiConversationApi(conversationNo: string): Promise<void> {
  return apiRequest<void>({
    url: `/ai/conversations/${encodeURIComponent(conversationNo)}`,
    method: 'delete',
  })
}

export function getAiActionApi(actionNo: string): Promise<AiActionView> {
  return apiRequest<AiActionView>({
    url: `/ai/actions/${encodeURIComponent(actionNo)}`,
    method: 'get',
  })
}

async function postSse(
  path: string,
  body: unknown,
  onEvent: SseEventHandler,
  signal?: AbortSignal,
): Promise<void> {
  const doRequest = async (): Promise<Response> => {
    const token = getAccessToken()
    return fetch(`/api${path}`, {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        Accept: 'text/event-stream',
        ...(token ? { Authorization: `Bearer ${token}` } : {}),
      },
      body: JSON.stringify(body ?? {}),
      signal,
    })
  }

  let response = await doRequest()
  if (response.status === 401 && getRefreshToken()) {
    const refreshed: AuthResponse = await refreshTokenApi(getRefreshToken() as string)
    saveAuthSession(refreshed)
    response = await doRequest()
  }
  if (!response.ok) {
    let message = `请求失败（${response.status}），请稍后重试`
    try {
      const envelope = (await response.json()) as { message?: string }
      if (envelope?.message) message = envelope.message
    } catch {
      // 非 JSON 错误响应使用默认提示
    }
    throw new ApiError(message, response.status, -1)
  }
  if (!response.body) {
    throw new ApiError('服务返回为空，请稍后重试', 0, -1)
  }
  await readSseStream(response.body, { signal, onEvent })
}

export function streamAiChat(
  conversationNo: string | null,
  message: string,
  onEvent: SseEventHandler,
  signal?: AbortSignal,
  context?: AiChatContext,
): Promise<void> {
  return postSse(
    '/ai/chat',
    {
      ...(conversationNo ? { conversationNo } : {}),
      message,
      ...(context?.productId ? { productId: context.productId } : {}),
      ...(context?.orderId ? { orderId: context.orderId } : {}),
    },
    onEvent,
    signal,
  )
}

export function streamAiConfirmAction(
  actionNo: string,
  approved: boolean,
  onEvent: SseEventHandler,
  signal?: AbortSignal,
): Promise<void> {
  return postSse(
    `/ai/actions/${encodeURIComponent(actionNo)}/confirm`,
    { approved },
    onEvent,
    signal,
  )
}
