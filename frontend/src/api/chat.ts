import type { ChatConversation, ChatMessage, PageResult } from '../types'
import { apiRequest } from './http'

function chatBase(mode: 'buyer' | 'seller'): string {
  return mode === 'buyer' ? '/chat' : '/seller/chat'
}

export function listConversationsApi(
  mode: 'buyer' | 'seller',
  page = 1,
  size = 50,
): Promise<PageResult<ChatConversation>> {
  return apiRequest<PageResult<ChatConversation>>({
    url: `${chatBase(mode)}/conversations`,
    method: 'get',
    params: { page, size },
  })
}

export function startConversationApi(productId: number): Promise<ChatConversation> {
  return apiRequest<ChatConversation>({
    url: '/chat/conversations',
    method: 'post',
    data: { productId },
  })
}

export function listMessagesApi(
  mode: 'buyer' | 'seller',
  conversationId: number,
  afterId?: number,
  limit = 50,
): Promise<ChatMessage[]> {
  return apiRequest<ChatMessage[]>({
    url: `${chatBase(mode)}/conversations/${conversationId}/messages`,
    method: 'get',
    params: {
      limit,
      ...(afterId !== undefined ? { afterId } : {}),
    },
  })
}

export function sendMessageApi(
  mode: 'buyer' | 'seller',
  conversationId: number,
  content: string,
): Promise<ChatMessage> {
  return apiRequest<ChatMessage>({
    url: `${chatBase(mode)}/conversations/${conversationId}/messages`,
    method: 'post',
    data: { content },
  })
}

export function markConversationReadApi(
  mode: 'buyer' | 'seller',
  conversationId: number,
): Promise<ChatConversation> {
  return apiRequest<ChatConversation>({
    url: `${chatBase(mode)}/conversations/${conversationId}/read`,
    method: 'post',
  })
}

export function unreadCountApi(mode: 'buyer' | 'seller'): Promise<{ count: number }> {
  return apiRequest<{ count: number }>({
    url: `${chatBase(mode)}/unread-count`,
    method: 'get',
  })
}
