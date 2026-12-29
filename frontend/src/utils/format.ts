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

export const RETURN_STATUS_LABELS: Record<string, string> = {
  PENDING_REVIEW: '待审核',
  APPROVED: '待买家退货',
  RETURNING: '待商家收货',
  COMPLETED: '已完成',
  REJECTED: '已拒绝',
  CANCELLED: '已取消',
}

export const RETURN_STATUS_OPTIONS = Object.entries(RETURN_STATUS_LABELS).map(([value, label]) => ({
  value,
  label,
}))

export const RETURN_STATUS_CLASSES: Record<string, string> = {
  PENDING_REVIEW: 'status-pending',
  APPROVED: 'status-paid',
  RETURNING: 'status-shipped',
  COMPLETED: 'status-completed',
  REJECTED: 'status-cancelled',
  CANCELLED: 'status-cancelled',
}

export function returnStatusLabel(status: string): string {
  return RETURN_STATUS_LABELS[status] ?? status
}

export function returnStatusClass(status: string): string {
  return RETURN_STATUS_CLASSES[status] ?? 'status-cancelled'
}

export const RETURN_REASON_OPTIONS = [
  '商品质量问题',
  '商品与描述不符',
  '收到商品损坏',
  '拍错/多拍/不想要',
  '尺寸/规格不合适',
  '其他原因',
]

export const RETURN_TYPE_LABELS: Record<string, string> = {
  RETURN_REFUND: '退货退款',
  REFUND_ONLY: '仅退款',
}

export function returnTypeLabel(type?: string): string {
  return RETURN_TYPE_LABELS[type || 'RETURN_REFUND'] ?? type ?? '退货退款'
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
