export type ChatMode = 'buyer' | 'seller'

export const CHAT_QUICK_PHRASES: Record<ChatMode, string[]> = {
  buyer: [
    '你好，这个商品还有货吗？',
    '请问什么时候可以发货？',
    '这个商品支持七天无理由退货吗？',
    '请问怎么选择合适的规格？',
    '我的订单物流怎么查？',
    '好的，谢谢！',
    '我已经下单了，请尽快发货',
    '可以便宜一点吗？',
  ],
  seller: [
    '您好，请问有什么可以帮您？',
    '您好，这款商品目前有货，可以直接下单。',
    '我们会尽快为您安排发货，请耐心等待。',
    '支持七天无理由退货，请保持商品完好。',
    '收到您的反馈，我们马上为您处理。',
    '请问您方便提供一下订单号吗？',
    '感谢您的理解与支持，祝您购物愉快！',
    '已经为您处理好了，请留意后续通知。',
  ],
}

export interface ChatEmojiGroup {
  key: string
  label: string
  emojis: string[]
}

// 表情和常用语均内置在本地前端文件中，不请求第三方接口；最近使用表情保存在 localStorage。
export const CHAT_EMOJI_GROUPS: ChatEmojiGroup[] = [
  {
    key: 'common',
    label: '常用',
    emojis: [
      '😀', '😁', '😂', '🤣', '😊', '😉', '😍', '🥰',
      '😘', '😎', '🤔', '🙂', '🙃', '😅', '😇', '🥳',
    ],
  },
  {
    key: 'mood',
    label: '心情',
    emojis: [
      '😄', '😃', '😆', '😋', '😌', '😔', '😢', '😭',
      '😤', '😡', '😱', '😴', '🤗', '🤭', '😬', '🙄',
    ],
  },
  {
    key: 'gesture',
    label: '手势',
    emojis: [
      '👍', '👎', '👏', '🙌', '🙏', '🤝', '👌', '✌️',
      '🤞', '💪', '👋', '🤙', '👊', '✊', '🫶', '👐',
    ],
  },
  {
    key: 'shopping',
    label: '购物',
    emojis: [
      '🛒', '📦', '🚚', '💳', '🎁', '🏷️', '💰', '✅',
      '⭐', '❤️', '💯', '🔥', '✨', '🎉', '🌹', '🍀',
    ],
  },
]

export const CHAT_RECENT_EMOJIS_KEY = 'flashmall_chat_recent_emojis'
export const MAX_RECENT_EMOJIS = 12

export function loadRecentEmojis(): string[] {
  try {
    const raw = localStorage.getItem(CHAT_RECENT_EMOJIS_KEY)
    if (!raw) return []
    const parsed = JSON.parse(raw) as unknown
    if (!Array.isArray(parsed)) return []
    return parsed.filter((item): item is string => typeof item === 'string').slice(0, MAX_RECENT_EMOJIS)
  } catch {
    return []
  }
}

export function saveRecentEmojis(emojis: string[]): void {
  try {
    localStorage.setItem(CHAT_RECENT_EMOJIS_KEY, JSON.stringify(emojis.slice(0, MAX_RECENT_EMOJIS)))
  } catch {
    // 本地存储不可用时不影响表情发送
  }
}
