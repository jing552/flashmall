import { computed, ref } from 'vue'
import { defineStore } from 'pinia'
import {
  addCartItemApi,
  clearCartApi,
  getCartApi,
  removeCartItemApi,
  updateCartItemApi,
} from '../api/cart'
import type { CartItemView, CartView } from '../types'

const EMPTY_CART: CartView = { items: [], totalQuantity: 0, totalAmount: 0 }

export const useCartStore = defineStore('cart', () => {
  const items = ref<CartItemView[]>([])
  const totalQuantity = ref(0)
  const totalAmount = ref(0)
  const loaded = ref(false)
  const loading = ref(false)
  const selectedIds = ref<number[] | null>(null)

  let pendingFetch: Promise<void> | null = null

  const selectedItems = computed<CartItemView[]>(() => {
    if (selectedIds.value === null) return items.value
    const selected = new Set(selectedIds.value)
    return items.value.filter((item) => selected.has(item.productId))
  })

  const allSelected = computed(() => items.value.length > 0 && selectedItems.value.length === items.value.length)
  const someSelected = computed(() => selectedItems.value.length > 0 && !allSelected.value)
  const selectedQuantity = computed(() =>
    selectedItems.value.reduce((sum, item) => sum + item.quantity, 0),
  )

  function applyCart(cart: CartView): void {
    items.value = cart.items
    totalQuantity.value = cart.totalQuantity
    totalAmount.value = Number(cart.totalAmount ?? 0)
    loaded.value = true
    if (cart.items.length === 0) {
      selectedIds.value = null
      return
    }
    if (selectedIds.value !== null) {
      const validIds = new Set(cart.items.map((item) => item.productId))
      selectedIds.value = selectedIds.value.filter((id) => validIds.has(id))
    }
  }

  async function fetchCart(): Promise<void> {
    if (pendingFetch) return pendingFetch
    loading.value = true
    const task = (async () => {
      try {
        applyCart(await getCartApi())
      } finally {
        loading.value = false
        pendingFetch = null
      }
    })()
    pendingFetch = task
    return task
  }

  async function addItem(productId: number, quantity: number): Promise<void> {
    applyCart(await addCartItemApi(productId, quantity))
  }

  async function updateItem(productId: number, quantity: number): Promise<void> {
    applyCart(await updateCartItemApi(productId, quantity))
  }

  async function removeItem(productId: number): Promise<void> {
    await removeCartItemApi(productId)
    const cart = await getCartApi()
    applyCart(cart)
  }

  async function clear(): Promise<void> {
    await clearCartApi()
    applyCart({ ...EMPTY_CART, items: [] })
  }

  function reset(): void {
    items.value = []
    totalQuantity.value = 0
    totalAmount.value = 0
    loaded.value = false
    loading.value = false
    selectedIds.value = null
  }

  function resetSelection(): void {
    selectedIds.value = null
  }

  function isSelected(productId: number): boolean {
    return selectedIds.value === null || selectedIds.value.includes(productId)
  }

  function toggleItem(productId: number, checked: boolean): void {
    const base = selectedIds.value === null ? items.value.map((item) => item.productId) : selectedIds.value
    if (checked) {
      selectedIds.value = Array.from(new Set([...base, productId]))
    } else {
      selectedIds.value = base.filter((id) => id !== productId)
    }
  }

  function toggleAll(checked: boolean): void {
    selectedIds.value = checked ? items.value.map((item) => item.productId) : []
  }

  return {
    items,
    totalQuantity,
    totalAmount,
    loaded,
    loading,
    selectedIds,
    selectedItems,
    allSelected,
    someSelected,
    selectedQuantity,
    fetchCart,
    addItem,
    updateItem,
    removeItem,
    clear,
    reset,
    resetSelection,
    isSelected,
    toggleItem,
    toggleAll,
  }
})
