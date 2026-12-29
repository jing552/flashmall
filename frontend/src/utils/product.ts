import type { ProductSku } from '../types'

export function hasMultipleActiveSkus(skus?: ProductSku[] | null): boolean {
  if (!skus) return false
  return skus.filter((sku) => sku.enabled !== false).length > 1
}
