import { computed, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { previewCheckoutCouponsApi, type CheckoutCouponPreviewPayload } from '../api/coupon'
import { getErrorMessage } from '../api/http'
import type { CheckoutCouponApplyView, CheckoutCouponPreviewView, CheckoutCouponView } from '../types'

interface UseCheckoutCouponsOptions {
  totalAmount: () => number
  canSubmit: () => boolean
  buildPayload: (selectedIds: number[]) => CheckoutCouponPreviewPayload
}

export function useCheckoutCoupons(options: UseCheckoutCouponsOptions) {
  const coupons = ref<CheckoutCouponView[]>([])
  const couponsLoading = ref(false)
  const couponApplying = ref(false)
  const selectedUserCouponIds = ref<number[]>([])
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

  function applyPreview(result: CheckoutCouponPreviewView) {
    coupons.value = result.coupons
    appliedCoupons.value = result.appliedCoupons
    selectedUserCouponIds.value = result.selectedUserCouponIds
    previewDiscount.value = result.discountAmount
    previewMaxStackable.value = result.maxStackable
    previewError.value = ''
  }

  function resetCoupons() {
    coupons.value = []
    appliedCoupons.value = []
    selectedUserCouponIds.value = []
    previewDiscount.value = 0
    previewMaxStackable.value = 3
  }

  async function fetchCouponSelection(
    ids: number[],
    previousIds: number[],
    seq: number,
    silent = false,
  ) {
    couponApplying.value = true
    selectedUserCouponIds.value = ids
    try {
      const result = await previewCheckoutCouponsApi(options.buildPayload(ids))
      if (seq !== previewSeq) return
      applyPreview(result)
    } catch (error) {
      if (seq !== previewSeq) return
      selectedUserCouponIds.value = previousIds
      if (!silent) {
        ElMessage.error(getErrorMessage(error, '优惠券试算失败，请重新选择'))
      }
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
      const auto = result.coupons.find((coupon) => coupon.usable)
      if (auto) {
        await fetchCouponSelection([auto.userCouponId], result.selectedUserCouponIds, seq, true)
      }
    } catch (error) {
      if (seq !== previewSeq) return
      resetCoupons()
      previewError.value = getErrorMessage(error, '当前订单暂不可用，请检查商品信息后重试')
    } finally {
      if (seq === previewSeq) couponsLoading.value = false
    }
  }

  function clearCoupons() {
    if (couponApplying.value || selectedUserCouponIds.value.length === 0) return
    const previousIds = selectedUserCouponIds.value
    const seq = ++previewSeq
    void fetchCouponSelection([], previousIds, seq)
  }

  function toggleCoupon(coupon: CheckoutCouponView) {
    if (!coupon.usable || couponApplying.value) return
    const current = selectedUserCouponIds.value
    let next: number[]
    if (current.includes(coupon.userCouponId)) {
      next = current.filter((id) => id !== coupon.userCouponId)
    } else if (!coupon.stackable) {
      next = [coupon.userCouponId]
    } else {
      const stackableIds = current.filter((id) => {
        const selected = coupons.value.find((item) => item.userCouponId === id)
        return selected?.stackable === true
      })
      if (stackableIds.length >= previewMaxStackable.value) {
        ElMessage.warning({
          message: `每单最多叠加使用 ${previewMaxStackable.value} 张可叠加优惠券，请先取消一张`,
          duration: 3000,
        })
        return
      }
      next = [...stackableIds, coupon.userCouponId]
    }
    const seq = ++previewSeq
    void fetchCouponSelection(next, current, seq)
  }

  function isCouponSelected(userCouponId: number): boolean {
    return selectedUserCouponIds.value.includes(userCouponId)
  }

  return {
    coupons,
    couponsLoading,
    couponApplying,
    selectedUserCouponIds,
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
    isCouponSelected,
  }
}
