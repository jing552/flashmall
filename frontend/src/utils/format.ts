import type { OrderStatus } from '../types'

export const ORDER_STATUS_LABELS: Record<OrderStatus, string> = {
  PENDING_PAYMENT: '待支付',
  PAID: '已支付',
  SHIPPED: '已发货',
  COMPLETED: '已完成',
  CANCELLED: '已取消',
}

export const ORDER_STATUS_CLASSES: Record<OrderStatus, string> = {
  PENDING_PAYMENT: 'status-pending',
  PAID: 'status-paid',
  SHIPPED: 'status-shipped',
  COMPLETED: 'status-completed',
  CANCELLED: 'status-cancelled',
}

export const ORDER_STATUS_OPTIONS: { value: OrderStatus; label: string }[] = [
  { value: 'PENDING_PAYMENT', label: '待支付' },
  { value: 'PAID', label: '已支付' },
  { value: 'SHIPPED', label: '已发货' },
  { value: 'COMPLETED', label: '已完成' },
  { value: 'CANCELLED', label: '已取消' },
]

export function orderStatusLabel(status: string): string {
  return ORDER_STATUS_LABELS[status as OrderStatus] ?? status
}

export function orderStatusClass(status: string): string {
  return ORDER_STATUS_CLASSES[status as OrderStatus] ?? 'status-cancelled'
}

export function productStatusLabel(status: string): string {
  return status === 'ON_SALE' ? '在售' : '已下架'
}

export function productStatusClass(status: string): string {
  return status === 'ON_SALE' ? 'status-onsale' : 'status-offshelf'
}

export function formatMoney(value: number | string | null | undefined): string {
  const amount = Number(value ?? 0)
  return `¥${(Number.isFinite(amount) ? amount : 0).toFixed(2)}`
}

/** 商品卡片销量档位：每 10 件一档（10+、20+…），0 销量显示「新品」。 */
export function salesTierLabel(salesCount?: number | null): string {
  const sales = Number(salesCount ?? 0)
  if (!Number.isFinite(sales) || sales <= 0) return '新品'
  const tier = Math.max(10, Math.floor(sales / 10) * 10)
  return `已售 ${tier}+`
}

export function formatDateTime(value?: string | null): string {
  if (!value) return '—'
  return value.replace('T', ' ').slice(0, 19)
}

export function firstChar(value?: string | null): string {
  const text = (value ?? '').trim()
  return text ? text.slice(0, 1).toUpperCase() : '?'
}
