import { computed, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { previewCheckoutCouponsApi, type CheckoutCouponPreviewPayload } from '../api/coupon'
import { getErrorMessage } from '../api/http'
import type {
  CheckoutCouponApplyView,
  CheckoutCouponPreviewView,
  CheckoutCouponView,
  CheckoutShopCouponGroupView,
  CheckoutShopCouponSelection,
} from '../types'

interface UseCheckoutCouponsOptions {
  totalAmount: () => number
  canSubmit: () => boolean
  buildPayload: (selections: CheckoutShopCouponSelection[]) => CheckoutCouponPreviewPayload
}

type ShopSelectionMap = Record<number, number[]>

export function useCheckoutCoupons(options: UseCheckoutCouponsOptions) {
  const couponGroups = ref<CheckoutShopCouponGroupView[]>([])
  const selectedByShop = ref<ShopSelectionMap>({})
  const couponsLoading = ref(false)
  const couponApplying = ref(false)
  const appliedCoupons = ref<CheckoutCouponApplyView[]>([])
  const previewDiscount = ref(0)
  const previewMaxStackable = ref(3)
  const previewError = ref('')
  let previewSeq = 0

  const selectedCouponNames = computed(() =>
    appliedCoupons.value.length > 0
      ? appliedCoupons.value.map((coupon) => coupon.couponName).join('、')
      : '未使用',
  )
  const discountAmount = computed(() => Math.min(previewDiscount.value, options.totalAmount()))
  const payableAmount = computed(
    () => Math.max(0, Math.round((options.totalAmount() - discountAmount.value) * 100) / 100),
  )
  const couponBlocked = computed(() => previewError.value.length > 0)
  const selectedSelections = computed<CheckoutShopCouponSelection[]>(() => {
    const selections: CheckoutShopCouponSelection[] = []
    for (const [key, ids] of Object.entries(selectedByShop.value)) {
      if (ids.length > 0) {
        selections.push({ shopId: Number(key), userCouponIds: [...ids] })
      }
    }
    return selections
  })

  function cloneSelectionMap(map: ShopSelectionMap): ShopSelectionMap {
    const copy: ShopSelectionMap = {}
    for (const [key, ids] of Object.entries(map)) {
      copy[Number(key)] = [...ids]
    }
    return copy
  }

  function selectionsFromMap(map: ShopSelectionMap): CheckoutShopCouponSelection[] {
    const selections: CheckoutShopCouponSelection[] = []
    for (const [key, ids] of Object.entries(map)) {
      if (ids.length > 0) {
        selections.push({ shopId: Number(key), userCouponIds: [...ids] })
      }
    }
    return selections
  }

  function applyPreview(result: CheckoutCouponPreviewView) {
    couponGroups.value = result.shopGroups
    const next: ShopSelectionMap = {}
    for (const group of result.shopGroups) {
      next[group.shopId] = [...group.selectedUserCouponIds]
    }
    selectedByShop.value = next
    appliedCoupons.value = result.appliedCoupons
    previewDiscount.value = result.discountAmount
    previewMaxStackable.value = result.maxStackable
    previewError.value = ''
  }

  function resetCoupons() {
    couponGroups.value = []
    selectedByShop.value = {}
    appliedCoupons.value = []
    previewDiscount.value = 0
    previewMaxStackable.value = 3
  }

  async function fetchCouponPreview(
    nextMap: ShopSelectionMap,
    previousMap: ShopSelectionMap,
    seq: number,
    silent = false,
  ): Promise<boolean> {
    couponApplying.value = true
    selectedByShop.value = cloneSelectionMap(nextMap)
    try {
      const result = await previewCheckoutCouponsApi(
        options.buildPayload(selectionsFromMap(nextMap)),
      )
      if (seq !== previewSeq) return false
      applyPreview(result)
      return true
    } catch (error) {
      if (seq !== previewSeq) return false
      selectedByShop.value = previousMap
      if (!silent) {
        ElMessage.error(getErrorMessage(error, '优惠券试算失败，请重新选择'))
      }
      return false
    } finally {
      if (seq === previewSeq) couponApplying.value = false
    }
  }

  async function loadCoupons() {
    if (!options.canSubmit() || options.totalAmount() <= 0) {
      previewSeq++
      couponApplying.value = false
      previewError.value = ''
      resetCoupons()
      return
    }
    couponsLoading.value = true
    couponApplying.value = false
    previewError.value = ''
    const seq = ++previewSeq
    try {
      const result = await previewCheckoutCouponsApi(options.buildPayload([]))
      if (seq !== previewSeq) return
      applyPreview(result)
      const emptyMap: ShopSelectionMap = {}
      const autoMap: ShopSelectionMap = {}
      const used = new Set<number>()
      let hasAuto = false
      for (const group of result.shopGroups) {
        emptyMap[group.shopId] = []
        autoMap[group.shopId] = []
        const auto = group.coupons.find(
          (coupon) => coupon.usable && !used.has(coupon.userCouponId),
        )
        if (auto) {
          autoMap[group.shopId] = [auto.userCouponId]
          used.add(auto.userCouponId)
          hasAuto = true
        }
      }
      if (hasAuto) {
        await fetchCouponPreview(autoMap, emptyMap, seq, true)
      }
    } catch (error) {
      if (seq !== previewSeq) return
      resetCoupons()
      previewError.value = getErrorMessage(error, '当前订单暂不可用，请检查商品信息后重试')
    } finally {
      if (seq === previewSeq) couponsLoading.value = false
    }
  }

  function clearCoupons(shopId: number) {
    if (couponApplying.value) return
    const currentIds = selectedByShop.value[shopId] ?? []
    if (currentIds.length === 0) return
    const previous = cloneSelectionMap(selectedByShop.value)
    const next = cloneSelectionMap(previous)
    next[shopId] = []
    const seq = ++previewSeq
    void fetchCouponPreview(next, previous, seq)
  }

  function toggleCoupon(shopId: number, coupon: CheckoutCouponView) {
    if (!coupon.usable || couponApplying.value) return
    const current = selectedByShop.value[shopId] ?? []
    const group = couponGroups.value.find((item) => item.shopId === shopId)
    let nextIds: number[]
    if (current.includes(coupon.userCouponId)) {
      nextIds = current.filter((id) => id !== coupon.userCouponId)
    } else {
      for (const [key, ids] of Object.entries(selectedByShop.value)) {
        if (Number(key) !== shopId && ids.includes(coupon.userCouponId)) {
          const otherGroup = couponGroups.value.find((item) => item.shopId === Number(key))
          ElMessage.warning({
            message: `该优惠券已用于「${otherGroup?.shopName ?? '其他店铺'}」订单，每张券只能在一个店铺使用`,
            duration: 3000,
          })
          return
        }
      }
      if (!coupon.stackable) {
        nextIds = [coupon.userCouponId]
      } else {
        const stackableIds = current.filter((id) => {
          const selected = group?.coupons.find((item) => item.userCouponId === id)
          return selected?.stackable === true
        })
        if (stackableIds.length >= previewMaxStackable.value) {
          ElMessage.warning({
            message: `每个店铺最多叠加使用 ${previewMaxStackable.value} 张可叠加优惠券，请先取消一张`,
            duration: 3000,
          })
          return
        }
        nextIds = [...stackableIds, coupon.userCouponId]
      }
    }
    const previous = cloneSelectionMap(selectedByShop.value)
    const next = cloneSelectionMap(previous)
    next[shopId] = nextIds
    const seq = ++previewSeq
    void fetchCouponPreview(next, previous, seq)
  }

  function selectedIdsForShop(shopId: number): number[] {
    return selectedByShop.value[shopId] ?? []
  }

  function couponGroupFor(shopId: number): CheckoutShopCouponGroupView | null {
    return couponGroups.value.find((group) => group.shopId === shopId) ?? null
  }

  return {
    couponGroups,
    selectedByShop,
    couponsLoading,
    couponApplying,
    selectedSelections,
    appliedCoupons,
    previewMaxStackable,
    previewError,
    couponBlocked,
    selectedCouponNames,
    discountAmount,
    payableAmount,
    loadCoupons,
    clearCoupons,
    toggleCoupon,
    selectedIdsForShop,
    couponGroupFor,
  }
}
