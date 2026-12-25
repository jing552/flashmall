export const HOT_KEYWORDS = ['机械键盘', '耳机', '咖啡', '台灯', '双肩包', '跑鞋', '鼠标', '香薰蜡烛']

export const SEARCH_HISTORY_KEY = 'flashmall_search_history'
const HISTORY_LIMIT = 8

export function readSearchHistory(): string[] {
  try {
    const raw = localStorage.getItem(SEARCH_HISTORY_KEY)
    const parsed: unknown = raw ? JSON.parse(raw) : []
    if (!Array.isArray(parsed)) return []
    return parsed
      .filter((item): item is string => typeof item === 'string' && item.trim().length > 0)
      .slice(0, HISTORY_LIMIT)
  } catch {
    return []
  }
}

export function rememberSearchHistory(term: string): string[] {
  const value = term.trim()
  if (!value) return readSearchHistory()
  const next = [
    value,
    ...readSearchHistory().filter((item) => item !== value),
  ].slice(0, HISTORY_LIMIT)
  try {
    localStorage.setItem(SEARCH_HISTORY_KEY, JSON.stringify(next))
  } catch {
    // 本地存储不可用时仅保留当前会话内的搜索历史
  }
  return next
}

export function clearSearchHistory(): void {
  try {
    localStorage.removeItem(SEARCH_HISTORY_KEY)
  } catch {
    // ignore
  }
}
