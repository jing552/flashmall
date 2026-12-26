<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, type FormInstance, type FormRules } from 'element-plus'
import { getProductApi } from '../api/catalog'
import { previewCheckoutCouponsApi } from '../api/coupon'
import { ApiError, getErrorMessage } from '../api/http'
import { createOrderApi, getOrderSubmissionApi } from '../api/order'
import { getSeckillActivityApi } from '../api/seckill'
import { createAddressApi, listAddressesApi } from '../api/user'
import ProductImage from '../components/ProductImage.vue'
import { useAuthStore } from '../stores/auth'
import { useCartStore } from '../stores/cart'
import { formatDateTime, formatMoney } from '../utils/format'
import type {
  AddressView,
  CheckoutCouponApplyView,
  CheckoutCouponPreviewView,
  CheckoutCouponView,
  Product,
  SeckillActivityView,
} from '../types'

interface CheckoutLine {
  productId: number
  skuId: number
  name: string
  skuName: string
  imageUrl?: string
  price: number
  stock: number
  quantity: number
  valid: boolean
  invalidReason: string
}

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()
const cart = useCartStore()

const seckillId = computed<number | null>(() => {
  const raw = Array.isArray(route.query.seckillId) ? route.query.seckillId[0] : route.query.seckillId
  if (raw === undefined || raw === null || String(raw).trim() === '') return null
  const parsed = Number(raw)
  return Number.isInteger(parsed) && parsed > 0 ? parsed : null
})
const seckillActivity = ref<SeckillActivityView | null>(null)
const lines = ref<CheckoutLine[]>([])
const loaded = ref(false)
const loading = ref(true)
const loadError = ref('')
const submitting = ref(false)
const addresses = ref<AddressView[]>([])
const selectedAddressId = ref<number | null>(null)

const formRef = ref<FormInstance>()
const saveAsDefault = ref(false)
const form = reactive({
  receiverName: '',
  receiverPhone: '',
  receiverAddress: '',
})

const rules: FormRules = {
  receiverName: [
    { required: true, whitespace: true, message: '请输入收货人姓名', trigger: 'blur' },
    { max: 50, message: '收货人姓名不能超过 50 个字符，请精简一下', trigger: 'blur' },
  ],
  receiverPhone: [
    { required: true, message: '请输入联系电话', trigger: 'blur' },
    {
      pattern: /^[0-9+\- ]{6,20}$/,
      message: '请填写正确的联系电话（6-20 位数字、+、- 或空格）',
      trigger: 'blur',
    },
  ],
  receiverAddress: [
    { required: true, whitespace: true, message: '请输入收货地址', trigger: 'blur' },
    { max: 255, message: '收货地址不能超过 255 个字符，请精简一下', trigger: 'blur' },
  ],
}

const coupons = ref<CheckoutCouponView[]>([])
const couponsLoading = ref(false)
const couponApplying = ref(false)
const selectedUserCouponIds = ref<number[]>([])
const appliedCoupons = ref<CheckoutCouponApplyView[]>([])
const previewDiscount = ref(0)
const previewMaxStackable = ref(3)
let previewSeq = 0

const totalQuantity = computed(() => lines.value.reduce((sum, line) => sum + line.quantity, 0))
const totalAmount = computed(
  () => lines.value.reduce((sum, line) => sum + Math.round(line.price * 100) * line.quantity, 0) / 100,
)
const invalidLines = computed(() => lines.value.filter((line) => !line.valid))
const canSubmit = computed(() => lines.value.length > 0 && invalidLines.value.length === 0)
const selectedCouponNames = computed(() =>
  appliedCoupons.value.length > 0
    ? appliedCoupons.value.map((coupon) => coupon.couponName).join('、')
    : '未使用',
)
const discountAmount = computed(() => Math.min(previewDiscount.value, totalAmount.value))
const payableAmount = computed(
  () => Math.max(0, Math.round((totalAmount.value - discountAmount.value) * 100) / 100),
)

function formatCouponDate(value?: string): string {
  return value ? formatDateTime(value).slice(0, 10) : '—'
}

function applyPreview(result: CheckoutCouponPreviewView) {
  coupons.value = result.coupons
  appliedCoupons.value = result.appliedCoupons
  selectedUserCouponIds.value = result.selectedUserCouponIds
  previewDiscount.value = result.discountAmount
  previewMaxStackable.value = result.maxStackable
}

function resetCoupons() {
  coupons.value = []
  appliedCoupons.value = []
  selectedUserCouponIds.value = []
  previewDiscount.value = 0
  previewMaxStackable.value = 3
}

function buildPreviewPayload(selectedIds: number[]) {
  return {
    items: lines.value.map((line) => ({
      productId: line.productId,
      skuId: line.skuId,
      quantity: line.quantity,
    })),
    ...(seckillId.value !== null ? { seckillId: seckillId.value } : {}),
    selectedUserCouponIds: selectedIds,
  }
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
    const result = await previewCheckoutCouponsApi(buildPreviewPayload(ids))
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
  if (!canSubmit.value || totalAmount.value <= 0) {
    previewSeq++
    couponApplying.value = false
    resetCoupons()
    return
  }
  couponsLoading.value = true
  couponApplying.value = false
  const seq = ++previewSeq
  try {
    const result = await previewCheckoutCouponsApi(buildPreviewPayload([]))
    if (seq !== previewSeq) return
    applyPreview(result)
    const auto = result.coupons.find((coupon) => coupon.usable)
    if (auto) {
      await fetchCouponSelection([auto.userCouponId], result.selectedUserCouponIds, seq, true)
    }
  } catch {
    if (seq === previewSeq) resetCoupons()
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

function parsePositiveInt(value: unknown, fallback: number): number {
  const raw = Array.isArray(value) ? value[0] : value
  const parsed = Number(raw)
  return Number.isInteger(parsed) && parsed > 0 ? parsed : fallback
}

function parseSkuIds(): number[] | null {
  const raw = route.query.skuIds
  if (typeof raw !== 'string' || !raw.trim()) return null
  const ids = raw
    .split(',')
    .map((part) => Number(part.trim()))
    .filter((id) => Number.isInteger(id) && id > 0)
  return ids.length > 0 ? Array.from(new Set(ids)) : null
}

function normalizeSkuName(value?: string): string {
  return value && value !== '默认规格' ? value : ''
}

function lineSubtotal(line: CheckoutLine): number {
  return (Math.round(line.price * 100) * line.quantity) / 100
}

function buildCartLine(item: {
  productId: number
  skuId: number
  name: string
  skuName?: string
  imageUrl?: string
  price: number
  stock: number
  quantity: number
  onSale: boolean
  stockEnough: boolean
}): CheckoutLine {
  let invalidReason = ''
  if (!item.onSale) invalidReason = '商品或规格已下架'
  else if (item.stock <= 0) invalidReason = '商品已售罄'
  else if (item.quantity > item.stock || !item.stockEnough) invalidReason = '库存不足，请减少购买数量'
  return {
    productId: item.productId,
    skuId: item.skuId,
    name: item.name,
    skuName: normalizeSkuName(item.skuName),
    imageUrl: item.imageUrl,
    price: item.price,
    stock: item.stock,
    quantity: item.quantity,
    valid: !invalidReason,
    invalidReason,
  }
}

async function load(silent = false) {
  if (!silent) {
    loading.value = true
    loaded.value = false
    loadError.value = ''
  }
  try {
    seckillActivity.value = null
    if (seckillId.value !== null) {
      let activity: SeckillActivityView
      try {
        activity = await getSeckillActivityApi(seckillId.value)
      } catch (error) {
        throw new Error(getErrorMessage(error, '秒杀活动已结束或暂不可用，请返回秒杀专区'))
      }
      seckillActivity.value = activity
      const quantity = parsePositiveInt(route.query.quantity, 1)
      let invalidReason = ''
      if (activity.status === 'UPCOMING') invalidReason = '秒杀尚未开始，请耐心等待'
      else if (activity.status === 'SOLD_OUT') invalidReason = '手慢了，秒杀商品已被抢光'
      else if (activity.status !== 'RUNNING') invalidReason = '秒杀活动已结束'
      else if (quantity > activity.perUserLimit) {
        invalidReason = `每人限购 ${activity.perUserLimit} 件，请调整购买数量`
      } else if (
        auth.isLoggedIn &&
        auth.user?.shopId &&
        activity.shopId &&
        Number(auth.user.shopId) === Number(activity.shopId)
      ) {
        invalidReason = '这是你店铺的商品，暂不支持购买'
      }
      lines.value = [
        {
          productId: activity.productId,
          skuId: activity.skuId,
          name: activity.productName,
          skuName: normalizeSkuName(activity.skuName),
          imageUrl: activity.productImage,
          price: activity.seckillPrice,
          stock: quantity,
          quantity,
          valid: !invalidReason,
          invalidReason,
        },
      ]
    } else if (route.query.productId !== undefined) {
      const id = Number(route.query.productId)
      if (!Number.isInteger(id) || id <= 0) {
        throw new Error('商品信息有变化，请刷新后重试')
      }
      let product: Product
      try {
        product = await getProductApi(id)
      } catch (error) {
        throw new Error(getErrorMessage(error, '商品信息有变化，请刷新后重试'))
      }
      const quantity = Math.min(parsePositiveInt(route.query.quantity, 1), 9999)
      const enabledSkus = (product.skus ?? []).filter((sku) => sku.enabled)
      const requestedSkuId = route.query.skuId === undefined ? null : Number(route.query.skuId)
      const sku =
        (requestedSkuId !== null && Number.isInteger(requestedSkuId)
          ? enabledSkus.find((item) => item.id === requestedSkuId)
          : undefined) ?? enabledSkus[0]
      let invalidReason = ''
      if (!sku) invalidReason = '商品规格已失效，请返回商品详情重新选择'
      else if (requestedSkuId !== null && sku.id !== requestedSkuId) {
        invalidReason = '所选规格已下架，请返回商品详情重新选择'
      } else if (sku.stock <= 0) invalidReason = '该规格已售罄，请选择其他规格'
      else if (quantity > sku.stock) invalidReason = '库存不足，请减少购买数量'
      lines.value = [
        {
          productId: product.id,
          skuId: sku?.id ?? 0,
          name: product.name,
          skuName: normalizeSkuName(sku?.specSummary),
          imageUrl: sku?.imageUrl || product.imageUrl,
          price: sku?.price ?? product.price,
          stock: sku?.stock ?? 0,
          quantity,
          valid: !invalidReason,
          invalidReason,
        },
      ]
    } else {
      await cart.fetchCart()
      const requestedIds = parseSkuIds()
      const selected = requestedIds
        ? cart.items.filter((item) => requestedIds.includes(item.skuId))
        : [...cart.items]
      lines.value = selected.map((item) => buildCartLine(item))
      if (lines.value.length === 0) {
        loadError.value = '结算商品已失效，请返回购物车重新选择'
      }
    }
    if (!loadError.value) {
      await loadCoupons()
    }
  } catch (error) {
    lines.value = []
    loadError.value = getErrorMessage(error, '结算信息加载失败，请稍后重试')
  } finally {
    loading.value = false
    loaded.value = true
  }
}

function applyAddress(address: AddressView) {
  selectedAddressId.value = address.id
  saveAsDefault.value = false
  form.receiverName = address.receiverName
  form.receiverPhone = address.receiverPhone
  form.receiverAddress = address.receiverAddress
  formRef.value?.clearValidate()
}

function useNewAddress() {
  selectedAddressId.value = null
  saveAsDefault.value = false
  form.receiverName = ''
  form.receiverPhone = ''
  form.receiverAddress = ''
  formRef.value?.clearValidate()
}

function clearSelectedAddress() {
  if (selectedAddressId.value !== null) selectedAddressId.value = null
}

type AddressSaveResult = 'saved' | 'skipped' | 'failed'

async function saveNewAddressToBook(): Promise<AddressSaveResult> {
  const receiverName = form.receiverName.trim()
  const receiverPhone = form.receiverPhone.trim()
  const receiverAddress = form.receiverAddress.trim()
  if (!receiverName || !receiverPhone || !receiverAddress) return 'skipped'
  if (selectedAddressId.value !== null) return 'skipped'
  const exists = addresses.value.some(
    (item) =>
      item.receiverName === receiverName &&
      item.receiverPhone === receiverPhone &&
      item.receiverAddress === receiverAddress,
  )
  if (exists) return 'skipped'
  try {
    const created = await createAddressApi({
      receiverName,
      receiverPhone,
      receiverAddress,
      isDefault: addresses.value.length === 0 || saveAsDefault.value,
    })
    addresses.value = [
      created,
      ...addresses.value.map((item) =>
        created.isDefault ? { ...item, isDefault: false } : item,
      ),
    ]
    selectedAddressId.value = created.id
    saveAsDefault.value = false
    return 'saved'
  } catch {
    return 'failed'
  }
}

async function loadAddresses() {
  try {
    addresses.value = await listAddressesApi()
    if (
      addresses.value.length > 0 &&
      selectedAddressId.value === null &&
      !form.receiverName &&
      !form.receiverPhone &&
      !form.receiverAddress
    ) {
      const preferred = addresses.value.find((item) => item.isDefault) ?? addresses.value[0]
      applyAddress(preferred)
    }
  } catch {
    addresses.value = []
  }
}

onMounted(() => {
  void loadAddresses()
  void load()
})

let pendingIdempotencyKey = ''

function ensureIdempotencyKey(): string {
  if (!pendingIdempotencyKey) {
    pendingIdempotencyKey =
      typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function'
        ? crypto.randomUUID()
        : `k-${Date.now()}-${Math.random().toString(36).slice(2, 12)}`
  }
  return pendingIdempotencyKey
}

async function waitForOrderCreation(orderNo: string): Promise<number | null> {
  const deadline = Date.now() + 12000
  while (Date.now() < deadline) {
    try {
      const submission = await getOrderSubmissionApi(orderNo)
      if (typeof submission.id === 'number') return submission.id
    } catch (error) {
      if (error instanceof ApiError && error.status > 0 && error.status < 500) {
        throw error
      }
      // 网络抖动或 5xx 时继续轮询，直到超时
    }
    await new Promise((resolve) => setTimeout(resolve, 250))
  }
  return null
}

async function submitOrder() {
  if (submitting.value || !canSubmit.value || couponApplying.value) return
  form.receiverName = form.receiverName.trim()
  form.receiverPhone = form.receiverPhone.trim()
  form.receiverAddress = form.receiverAddress.trim()
  const valid = await formRef.value?.validate().catch(() => false)
  if (!valid) return
  submitting.value = true
  try {
    const submission = await createOrderApi(
      {
        items: lines.value.map((line) => ({
          productId: line.productId,
          skuId: line.skuId,
          quantity: line.quantity,
        })),
        receiverName: form.receiverName,
        receiverPhone: form.receiverPhone,
        receiverAddress: form.receiverAddress,
        ...(selectedUserCouponIds.value.length > 0
          ? { userCouponIds: [...selectedUserCouponIds.value] }
          : {}),
        ...(seckillId.value !== null ? { seckillId: seckillId.value } : {}),
      },
      ensureIdempotencyKey(),
    )
    const addressSaveResult = await saveNewAddressToBook()
    let orderId = typeof submission.id === 'number' ? submission.id : null
    if (orderId === null) {
      orderId = await waitForOrderCreation(submission.orderNo)
    }
    if (orderId === null) {
      pendingIdempotencyKey = ''
      ElMessage.warning({ message: '订单处理中，请稍后在「我的订单」查看', duration: 4000 })
      if (addressSaveResult === 'saved') {
        ElMessage.success({ message: '新地址已保存到地址簿，可在个人中心管理', duration: 3500 })
      } else if (addressSaveResult === 'failed') {
        ElMessage.warning({ message: '新地址暂未保存到地址簿，请稍后在个人中心手动添加', duration: 4000 })
      }
      cart.fetchCart().catch(() => undefined)
      await router.replace({ name: 'orders' })
      return
    }
    pendingIdempotencyKey = ''
    ElMessage.success({
      message:
        addressSaveResult === 'saved'
          ? '下单成功，新地址已保存到地址簿，请在 30 分钟内支付'
          : '下单成功，请在 30 分钟内支付',
      duration: 3500,
    })
    if (addressSaveResult === 'failed') {
      ElMessage.warning({ message: '新地址暂未保存到地址簿，请稍后在个人中心手动添加', duration: 4000 })
    }
    cart.fetchCart().catch(() => undefined)
    await router.replace({ name: 'order-detail', params: { id: String(orderId) } })
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '提交订单失败，请稍后重试'))
    if (error instanceof ApiError) {
      if (error.status >= 400 && error.status < 500) {
        pendingIdempotencyKey = ''
      }
      if (error.status === 409 || error.status === 404 || error.status === 400) {
        pendingIdempotencyKey = ''
        await load(true)
      }
    }
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <div class="checkout-view page-container">
    <div class="page-heading">
      <div>
        <h1>确认订单</h1>
        <p>{{ seckillActivity ? '秒杀商品请在 30 分钟内完成支付' : '核对商品与收货信息后提交订单' }}</p>
      </div>
    </div>

    <div v-if="loading && !loaded" class="state-card">
      <el-skeleton animated :rows="6" style="width: 100%" />
    </div>

    <div v-else-if="loadError" class="state-card error-state">
      <div class="state-icon">🧾</div>
      <h3>无法结算</h3>
      <p>{{ loadError }}</p>
      <div class="state-actions">
        <el-button
          type="primary"
          round
          @click="router.push({ name: seckillId !== null ? 'seckill' : 'cart' })"
        >
          {{ seckillId !== null ? '返回秒杀专区' : '返回购物车' }}
        </el-button>
        <el-button round @click="load()">重新加载</el-button>
      </div>
    </div>

    <div v-else class="checkout-grid">
      <div class="checkout-main">
        <section class="fm-card checkout-card">
          <div class="card-head">
            <h2>{{ seckillActivity ? '秒杀商品' : '商品清单' }}</h2>
            <span class="muted">共 {{ totalQuantity }} 件</span>
          </div>

          <div
            v-for="line in lines"
            :key="`${line.productId}-${line.skuId}`"
            class="checkout-line"
            :class="{ 'is-invalid': !line.valid }"
          >
            <router-link :to="{ name: 'product-detail', params: { id: String(line.productId) } }" class="line-thumb">
              <ProductImage :src="line.imageUrl" :alt="line.name" />
            </router-link>
            <div class="line-info">
              <router-link :to="{ name: 'product-detail', params: { id: String(line.productId) } }" class="line-name">
                {{ line.name }}
              </router-link>
              <span v-if="line.skuName" class="line-sku">规格：{{ line.skuName }}</span>
              <span class="line-meta">
                <span v-if="seckillActivity" class="seckill-pill">秒杀价</span>
                {{ formatMoney(line.price) }} × {{ line.quantity }}
                <span v-if="seckillActivity" class="line-origin">
                  {{ formatMoney(seckillActivity.productPrice) }}
                </span>
              </span>
              <span v-if="seckillActivity" class="seckill-note">
                {{ seckillActivity.name }} · 每人限购 {{ seckillActivity.perUserLimit }} 件
              </span>
              <span v-if="!line.valid" class="warn-tag">{{ line.invalidReason }}</span>
            </div>
            <div class="line-subtotal">{{ formatMoney(lineSubtotal(line)) }}</div>
          </div>

          <el-alert
            v-if="invalidLines.length > 0"
            type="warning"
            :closable="false"
            show-icon
            title="部分商品暂时无法结算"
            :description="invalidLines.map((line) => `${line.name}：${line.invalidReason}`).join('；')"
            class="invalid-alert"
          />
        </section>

        <section class="fm-card checkout-card coupon-card">
          <div class="card-head">
            <h2>优惠券</h2>
            <router-link :to="{ name: 'campaign-year-end' }" class="manage-address">去领券中心</router-link>
          </div>
          <p class="coupon-rule-tip">
            可叠加券最多同享 {{ previewMaxStackable }} 张，不可叠加券仅可单独使用；每张券按各自的适用范围和门槛独立计算。
          </p>

          <div v-if="couponsLoading && coupons.length === 0" class="coupon-empty">优惠券加载中...</div>
          <div v-else-if="coupons.length === 0" class="coupon-empty">
            暂无可用优惠券，
            <router-link :to="{ name: 'campaign-year-end' }" class="coupon-link">去领券中心看看</router-link>
          </div>
          <div v-else class="coupon-options">
            <button
              type="button"
              class="coupon-option none-option"
              :class="{ active: selectedUserCouponIds.length === 0 }"
              :disabled="couponApplying"
              @click="clearCoupons"
            >
              <span class="option-radio"></span>
              <span class="coupon-option-main">
                <strong>不使用优惠券</strong>
                <small>保留优惠券，下次下单再用</small>
              </span>
            </button>
            <button
              v-for="coupon in coupons"
              :key="coupon.userCouponId"
              type="button"
              class="coupon-option"
              :class="{
                active: isCouponSelected(coupon.userCouponId),
                disabled: !coupon.usable,
                stackable: coupon.stackable,
              }"
              :disabled="!coupon.usable || couponApplying"
              @click="toggleCoupon(coupon)"
            >
              <span class="option-radio"></span>
              <span class="coupon-option-main">
                <span class="coupon-title">
                  <strong>{{ coupon.name }}</strong>
                  <em v-if="coupon.stackable" class="coupon-tag stackable-tag">可叠加</em>
                  <em v-else class="coupon-tag exclusive-tag">不可叠加</em>
                  <em v-if="coupon.excludeSeckill" class="coupon-tag">不含秒杀</em>
                </span>
                <small>
                  {{ Number(coupon.thresholdAmount) > 0 ? `满 ${Number(coupon.thresholdAmount)} 元可用` : '无门槛使用' }}
                  · {{ coupon.scopeName }}
                  · 有效期至 {{ formatCouponDate(coupon.validEnd) }}
                </small>
                <small>本单适用商品金额 {{ formatMoney(coupon.eligibleAmount) }}</small>
                <small v-if="!coupon.usable" class="coupon-unusable-tip">
                  {{ coupon.unusableReason || '当前订单暂不可用' }}
                </small>
              </span>
              <span class="coupon-option-amount">
                -{{ formatMoney(coupon.usable ? coupon.estimatedDiscount : coupon.discountAmount) }}
              </span>
            </button>
          </div>
        </section>

        <section class="fm-card checkout-card">
          <div class="card-head">
            <h2>收货信息</h2>
            <router-link :to="{ name: 'account-addresses' }" class="manage-address">管理收货地址</router-link>
          </div>
          <p class="address-save-tip">填写的新地址会在下单后自动保存到地址簿，下次可直接选择。</p>

          <div v-if="addresses.length > 0" class="saved-addresses">
            <div class="saved-title">选择已保存的收货地址</div>
            <div class="address-options">
              <button
                v-for="address in addresses"
                :key="address.id"
                type="button"
                class="address-option"
                :class="{ active: selectedAddressId === address.id }"
                @click="applyAddress(address)"
              >
                <span class="option-top">
                  <strong>{{ address.receiverName }}</strong>
                  <span>{{ address.receiverPhone }}</span>
                  <em v-if="address.isDefault" class="option-default">默认</em>
                  <em v-if="address.tag" class="option-tag">{{ address.tag }}</em>
                </span>
                <span class="option-address">{{ address.receiverAddress }}</span>
              </button>
              <button
                type="button"
                class="address-option new-option"
                :class="{ active: selectedAddressId === null }"
                @click="useNewAddress"
              >
                ＋ 使用新地址
              </button>
            </div>
          </div>

          <el-form ref="formRef" :model="form" :rules="rules" label-position="top" @submit.prevent>
            <el-form-item label="收货人" prop="receiverName">
              <el-input
                v-model="form.receiverName"
                size="large"
                maxlength="50"
                placeholder="请输入收货人姓名"
                @input="clearSelectedAddress"
              />
            </el-form-item>
            <el-form-item label="联系电话" prop="receiverPhone">
              <el-input
                v-model="form.receiverPhone"
                size="large"
                maxlength="20"
                placeholder="请输入手机号或联系电话（6-20 位）"
                @input="clearSelectedAddress"
              />
            </el-form-item>
            <el-form-item label="收货地址" prop="receiverAddress">
              <el-input
                v-model="form.receiverAddress"
                type="textarea"
                :rows="3"
                maxlength="255"
                show-word-limit
                resize="none"
                placeholder="请输入省市区及详细地址"
                @input="clearSelectedAddress"
              />
            </el-form-item>
            <el-checkbox
              v-if="selectedAddressId === null && addresses.length > 0"
              v-model="saveAsDefault"
              class="save-default-check"
            >
              将新地址设为默认地址
            </el-checkbox>
          </el-form>
        </section>
      </div>

      <aside class="checkout-aside">
        <section class="fm-card summary-card">
          <h2>订单摘要</h2>
          <div class="summary-row">
            <span>商品件数</span>
            <span>{{ totalQuantity }} 件</span>
          </div>
          <div class="summary-row">
            <span>商品金额</span>
            <span>{{ formatMoney(totalAmount) }}</span>
          </div>
          <div class="summary-row">
            <span>优惠券</span>
            <span class="coupon-summary-name" :title="selectedCouponNames">{{ selectedCouponNames }}</span>
          </div>
          <div v-if="appliedCoupons.length > 0" class="summary-applied-coupons">
            <div
              v-for="coupon in appliedCoupons"
              :key="coupon.userCouponId"
              class="summary-applied-row"
            >
              <span class="summary-applied-name" :title="coupon.couponName">{{ coupon.couponName }}</span>
              <span class="discount-text">-{{ formatMoney(coupon.discountAmount) }}</span>
            </div>
          </div>
          <div v-if="discountAmount > 0" class="summary-row">
            <span>优惠金额</span>
            <span class="discount-text">-{{ formatMoney(discountAmount) }}</span>
          </div>
          <div class="summary-divider"></div>
          <div class="summary-row summary-total">
            <span>应付总额</span>
            <span class="total-price">{{ formatMoney(payableAmount) }}</span>
          </div>
          <el-button
            type="primary"
            size="large"
            round
            class="submit-btn"
            :loading="submitting"
            :disabled="submitting || !canSubmit || couponApplying"
            @click="submitOrder"
          >
            提交订单
          </el-button>
          <p class="summary-tip">
            {{
              seckillActivity
                ? '秒杀名额有限，提交订单后请在 30 分钟内完成支付，超时订单将自动取消并释放名额与优惠券。'
                : '提交订单后请在 30 分钟内完成支付，超时订单将自动取消并释放库存与优惠券。'
            }}
          </p>
        </section>
      </aside>
    </div>
  </div>
</template>

<style scoped>
.checkout-view {
  padding-top: 24px;
}

.checkout-grid {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 330px;
  align-items: start;
  gap: 20px;
}

.checkout-main {
  display: flex;
  flex-direction: column;
  gap: 18px;
  min-width: 0;
}

.checkout-card {
  padding: 20px 22px;
}

.card-head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 12px;
}

.card-head h2,
.summary-card h2 {
  margin: 0;
  font-size: 18px;
  color: #2c2320;
}

.manage-address {
  color: #f4511e;
  font-size: 13px;
  font-weight: 600;
  white-space: nowrap;
}

.manage-address:hover {
  text-decoration: underline;
}

.address-save-tip {
  margin: -4px 0 12px;
  color: #a39891;
  font-size: 12px;
  line-height: 1.6;
}

.save-default-check {
  margin: -8px 0 4px;
}

.saved-addresses {
  margin-bottom: 18px;
  padding: 14px;
  border-radius: 14px;
  background: #fffaf7;
  border: 1px solid #f4e7de;
}

.saved-title {
  margin-bottom: 10px;
  color: #7c716a;
  font-size: 13px;
  font-weight: 600;
}

.address-options {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 8px;
}

.address-option {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 5px;
  width: 100%;
  padding: 10px 12px;
  border: 1px solid #f0e2d8;
  border-radius: 12px;
  background: #fff;
  color: #5c4a40;
  font-family: inherit;
  font-size: 13px;
  text-align: left;
  cursor: pointer;
  transition: all 0.18s ease;
}

.address-option:hover {
  border-color: #f6a37f;
}

.address-option.active {
  border-color: #f4511e;
  background: #fff4ee;
  box-shadow: inset 0 0 0 1px #f4511e;
}

.option-top {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px;
  width: 100%;
}

.option-top strong {
  color: #2c2320;
  font-size: 13px;
}

.option-top span {
  color: #8a7f78;
  font-size: 12px;
}

.option-default,
.option-tag {
  padding: 1px 6px;
  border-radius: 999px;
  font-size: 10px;
  font-style: normal;
  font-weight: 700;
}

.option-default {
  background: linear-gradient(135deg, #ff7a2f, #f4511e);
  color: #fff;
}

.option-tag {
  background: #fff0e7;
  color: #d9531e;
}

.option-address {
  color: #6f645d;
  font-size: 12px;
  line-height: 1.55;
  word-break: break-word;
}

.new-option {
  align-items: center;
  justify-content: center;
  min-height: 62px;
  border-style: dashed;
  color: #d9531e;
  font-weight: 700;
}

@media (max-width: 620px) {
  .address-options {
    grid-template-columns: 1fr;
  }
}

.checkout-line {
  display: flex;
  align-items: center;
  gap: 14px;
  padding: 14px 0;
  border-bottom: 1px solid #f5efeb;
}

.checkout-line:last-of-type {
  border-bottom: none;
}

.checkout-line.is-invalid .line-thumb,
.checkout-line.is-invalid .line-name {
  opacity: 0.7;
}

.line-thumb {
  flex: 0 0 68px;
  width: 68px;
  height: 68px;
  border-radius: 12px;
  overflow: hidden;
}

.line-info {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 5px;
}

.line-name {
  color: #2c2320;
  font-size: 15px;
  font-weight: 600;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.line-name:hover {
  color: #f4511e;
}

.line-sku {
  color: #8a7f78;
  font-size: 12px;
  line-height: 1.5;
}

.line-meta {
  color: #9a8f88;
  font-size: 13px;
}

.seckill-pill {
  display: inline-block;
  margin-right: 6px;
  padding: 1px 7px;
  border-radius: 999px;
  background: linear-gradient(135deg, #ff6a2b, #e53935);
  color: #fff;
  font-size: 11px;
  font-weight: 700;
}

.line-origin {
  margin-left: 6px;
  color: #b3a8a0;
  text-decoration: line-through;
}

.seckill-note {
  color: #c1693c;
  font-size: 12px;
  line-height: 1.5;
}

.warn-tag {
  align-self: flex-start;
  padding: 1px 8px;
  border-radius: 6px;
  background: #fff1e8;
  color: #d9531e;
  font-size: 12px;
  font-weight: 600;
}

.line-subtotal {
  color: #f4511e;
  font-size: 16px;
  font-weight: 700;
  flex: 0 0 auto;
}

.invalid-alert {
  margin-top: 10px;
}

.summary-card {
  position: sticky;
  top: 88px;
  padding: 22px;
}

.summary-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin-top: 14px;
  color: #6f645d;
  font-size: 14px;
}

.summary-divider {
  margin: 16px 0 4px;
  border-top: 1px dashed #ecdcd2;
}

.summary-total {
  align-items: baseline;
  color: #2c2320;
  font-weight: 600;
}

.total-price {
  color: #f4511e;
  font-size: 26px;
  font-weight: 800;
}

.submit-btn {
  width: 100%;
  margin-top: 18px;
}

.summary-tip {
  margin: 12px 0 0;
  color: #a39891;
  font-size: 12px;
  line-height: 1.7;
}

.coupon-empty {
  padding: 10px 2px;
  color: #9a8f88;
  font-size: 13px;
}

.coupon-link {
  color: #f4511e;
  font-weight: 600;
}

.coupon-rule-tip {
  margin: -4px 0 12px;
  color: #a39891;
  font-size: 12px;
  line-height: 1.6;
}

.coupon-options {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 10px;
}

.coupon-option {
  display: flex;
  align-items: center;
  gap: 10px;
  width: 100%;
  padding: 12px 14px;
  border: 1px solid #f0e2d8;
  border-radius: 14px;
  background: #fff;
  color: #4a3d36;
  font-family: inherit;
  text-align: left;
  cursor: pointer;
  transition: all 0.16s ease;
}

.coupon-option:hover:not(.disabled) {
  border-color: #f6a37f;
}

.coupon-option.active {
  border-color: #f4511e;
  background: #fff4ee;
  box-shadow: inset 0 0 0 1px #f4511e;
}

.coupon-option.disabled {
  background: #faf7f5;
  color: #a39891;
  cursor: not-allowed;
}

.option-radio {
  position: relative;
  flex: 0 0 auto;
  width: 16px;
  height: 16px;
  border: 1.5px solid #d8c8bd;
  border-radius: 50%;
  background: #fff;
}

.coupon-option.active .option-radio {
  border-color: #f4511e;
}

.coupon-option.active .option-radio::after {
  content: '';
  position: absolute;
  inset: 3px;
  border-radius: 50%;
  background: #f4511e;
}

.coupon-option.stackable .option-radio {
  border-radius: 4px;
}

.coupon-option.stackable.active .option-radio::after {
  border-radius: 2px;
}

.coupon-title {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 5px;
  min-width: 0;
}

.coupon-title strong {
  min-width: 0;
}

.coupon-tag {
  flex: 0 0 auto;
  padding: 1px 6px;
  border-radius: 999px;
  background: #f5f0ec;
  color: #8a7f78;
  font-size: 10px;
  font-style: normal;
  font-weight: 700;
  line-height: 1.5;
}

.coupon-tag.stackable-tag {
  background: #eef8f1;
  color: #2e8b57;
}

.coupon-tag.exclusive-tag {
  background: #fff0e7;
  color: #d9531e;
}

.coupon-option-main {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.coupon-option-main strong {
  color: #2c2320;
  font-size: 13.5px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.coupon-option.disabled .coupon-option-main strong {
  color: #a39891;
}

.coupon-option-main small {
  color: #9a8f88;
  font-size: 11.5px;
  line-height: 1.45;
}

.coupon-unusable-tip {
  color: #c48b74;
}

.coupon-option-amount {
  flex: 0 0 auto;
  color: #e24a17;
  font-size: 15px;
  font-weight: 800;
}

.coupon-option.disabled .coupon-option-amount {
  color: #b5aaa3;
}

.coupon-summary-name {
  max-width: 190px;
  overflow: hidden;
  color: #d9531e;
  font-weight: 600;
  text-align: right;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.summary-applied-coupons {
  display: flex;
  flex-direction: column;
  gap: 6px;
  margin-top: 8px;
  padding: 9px 11px;
  border-radius: 10px;
  background: #fffaf7;
  border: 1px solid #f4e7de;
}

.summary-applied-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  color: #6f645d;
  font-size: 12.5px;
}

.summary-applied-name {
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.summary-applied-row .discount-text {
  flex: 0 0 auto;
}

.discount-text {
  color: #e24a17;
  font-weight: 700;
}

@media (max-width: 620px) {
  .coupon-options {
    grid-template-columns: 1fr;
  }
}

@media (max-width: 900px) {
  .checkout-grid {
    grid-template-columns: 1fr;
  }

  .summary-card {
    position: static;
  }
}
</style>
