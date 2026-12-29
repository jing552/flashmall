<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import type { UploadFile, UploadRequestOptions, UploadUserFile } from 'element-plus'
import { ApiError, getErrorMessage } from '../api/http'
import { cancelOrderApi, confirmSubOrderApi, getOrderApi, payOrderApi } from '../api/order'
import { applyReturnApi, listReturnReasonsApi, uploadReturnEvidenceApi } from '../api/returns'
import ProductImage from '../components/ProductImage.vue'
import ReviewDialog from '../components/ReviewDialog.vue'
import { useCartStore } from '../stores/cart'
import { confirmDialog } from '../utils/dialog'
import {
  formatDateTime,
  formatMoney,
  orderStatusClass,
  orderStatusLabel,
  RETURN_REASON_OPTIONS,
} from '../utils/format'
import type { OrderItemView, OrderSubOrderView, OrderView } from '../types'

const route = useRoute()
const router = useRouter()
const cart = useCartStore()

const orderId = computed(() => Number(route.params.id))
const order = ref<OrderView | null>(null)
const loading = ref(true)
const errorMessage = ref('')
const notFound = ref(false)
const acting = ref<string>('')
const reordering = ref(false)
const reviewVisible = ref(false)
const reviewItem = ref<OrderItemView | null>(null)
const returnVisible = ref(false)
const returnSubmitting = ref(false)
const returnTarget = ref<{
  itemId: number
  productName: string
  maxQuantity: number
  returnType: 'RETURN_REFUND' | 'REFUND_ONLY'
} | null>(null)
const returnReasons = ref<string[]>([...RETURN_REASON_OPTIONS])
const evidenceFiles = ref<UploadUserFile[]>([])
const evidenceUrls = ref<string[]>([])
const returnForm = reactive({
  quantity: 1,
  reason: RETURN_REASON_OPTIONS[0],
  description: '',
})

let requestSeq = 0

onMounted(async () => {
  try {
    const reasons = await listReturnReasonsApi()
    if (reasons.length > 0) returnReasons.value = reasons.map((item) => item.label)
  } catch {
    // 原因配置加载失败时使用内置原因兜底
  }
})

const stepActive = computed(() => {
  if (!order.value) return 0
  switch (order.value.status) {
    case 'PENDING_PAYMENT':
      return 1
    case 'PAID':
      return 2
    case 'SHIPPED':
      return 3
    case 'COMPLETED':
      return 4
    case 'CANCELLED':
      return 1
    default:
      return 0
  }
})

const isCancelled = computed(() => order.value?.status === 'CANCELLED')
const canReorder = computed(
  () => order.value?.status === 'COMPLETED' || order.value?.status === 'CANCELLED',
)
const hasPartialShipment = computed(
  () =>
    order.value?.status === 'PAID' &&
    (order.value?.subOrders ?? []).some(
      (sub) => sub.status === 'SHIPPED' || sub.status === 'COMPLETED',
    ),
)
const headStatusLabel = computed(() =>
  hasPartialShipment.value ? '部分发货' : orderStatusLabel(order.value?.status ?? ''),
)
const headStatusClass = computed(() =>
  hasPartialShipment.value ? 'status-shipped' : orderStatusClass(order.value?.status ?? ''),
)
function canReviewItem(item: OrderItemView): boolean {
  return item.subOrderStatus === 'COMPLETED' || order.value?.status === 'COMPLETED'
}

function canApplyReturn(item: OrderItemView): boolean {
  return (
    (item.subOrderStatus === 'PAID' ||
      item.subOrderStatus === 'SHIPPED' ||
      item.subOrderStatus === 'COMPLETED') &&
    (item.returnableQuantity ?? 0) > 0
  )
}

function openReturnDialog(item: OrderItemView) {
  if (!order.value) return
  const returnType = item.subOrderStatus === 'PAID' ? 'REFUND_ONLY' : 'RETURN_REFUND'
  returnTarget.value = {
    itemId: item.id,
    productName: item.productName,
    maxQuantity: Math.max(1, item.returnableQuantity ?? item.quantity),
    returnType,
  }
  returnForm.quantity = returnType === 'REFUND_ONLY' ? (item.returnableQuantity ?? item.quantity) : 1
  returnForm.reason = returnReasons.value[0] ?? RETURN_REASON_OPTIONS[0]
  returnForm.description = ''
  evidenceFiles.value = []
  evidenceUrls.value = []
  returnVisible.value = true
}

async function uploadEvidence(options: UploadRequestOptions) {
  try {
    const result = await uploadReturnEvidenceApi(options.file)
    return result
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '凭证图片上传失败，请稍后重试'))
    throw error
  }
}

function handleEvidenceSuccess(response: unknown, uploadFile: UploadFile) {
  const url = (response as { url?: string } | undefined)?.url
  if (url) {
    uploadFile.url = url
    if (!evidenceUrls.value.includes(url)) evidenceUrls.value.push(url)
  }
}

function handleEvidenceRemove(file: UploadFile) {
  const url = (file.response as { url?: string } | undefined)?.url || file.url
  if (url) evidenceUrls.value = evidenceUrls.value.filter((item) => item !== url)
}

async function submitReturn() {
  if (!order.value || !returnTarget.value || returnSubmitting.value) return
  const max = returnTarget.value.maxQuantity
  if (returnForm.quantity < 1 || returnForm.quantity > max) {
    ElMessage.warning(`申请数量需在 1-${max} 件之间`)
    return
  }
  returnSubmitting.value = true
  try {
    const refundOnly = returnTarget.value.returnType === 'REFUND_ONLY'
    await applyReturnApi(order.value.id, returnTarget.value.itemId, {
      quantity: returnForm.quantity,
      reason: returnForm.reason,
      description: returnForm.description.trim(),
      returnType: returnTarget.value.returnType,
      evidenceImages: evidenceUrls.value,
    })
    ElMessage.success(
      refundOnly ? '仅退款申请已提交，请等待卖家审核' : '退货申请已提交，请等待卖家审核',
    )
    returnVisible.value = false
    await loadOrder()
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '提交售后申请失败，请稍后重试'))
  } finally {
    returnSubmitting.value = false
  }
}

function goReturns() {
  void router.push({ name: 'orders', query: { section: 'returns' } })
}
const totalQuantity = computed(() =>
  (order.value?.items ?? []).reduce((sum, item) => sum + item.quantity, 0),
)
const cancelDescription = computed(() => {
  if (!order.value) return ''
  const reason = order.value.cancelReason || '订单已取消'
  const time = order.value.cancelledAt ? `，取消时间：${formatDateTime(order.value.cancelledAt)}` : ''
  return `${reason}${time}`
})

async function loadOrder() {
  const id = orderId.value
  const seq = ++requestSeq
  loading.value = true
  errorMessage.value = ''
  notFound.value = false
  if (!Number.isInteger(id) || id <= 0) {
    order.value = null
    notFound.value = true
    errorMessage.value = '订单不存在或无权查看'
    loading.value = false
    return
  }
  try {
    const data = await getOrderApi(id)
    if (seq !== requestSeq) return
    order.value = data
  } catch (error) {
    if (seq !== requestSeq) return
    if (error instanceof ApiError && error.status === 404) {
      notFound.value = true
      order.value = null
    }
    errorMessage.value = getErrorMessage(error, '订单加载失败，请稍后重试')
  } finally {
    if (seq === requestSeq) loading.value = false
  }
}

watch(
  orderId,
  () => {
    order.value = null
    void loadOrder()
  },
  { immediate: true },
)

async function handlePay() {
  if (!order.value || acting.value) return
  const current = order.value
  const ok = await confirmDialog(
    `确认支付 ${formatMoney(current.totalAmount)} 吗？`,
    '模拟支付',
    'info',
  )
  if (!ok) return
  acting.value = 'pay'
  try {
    await payOrderApi(current.id)
    ElMessage.success('支付成功')
    await loadOrder()
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '支付失败，请稍后重试'))
    if (error instanceof ApiError && error.status === 409) await loadOrder()
  } finally {
    acting.value = ''
  }
}

async function handleCancel() {
  if (!order.value || acting.value) return
  const current = order.value
  const ok = await confirmDialog(
    '确认取消订单吗？取消后不可恢复。',
    '取消订单',
    'warning',
  )
  if (!ok) return
  acting.value = 'cancel'
  try {
    const result = await cancelOrderApi(current.id)
    order.value = result
    ElMessage.success('订单已取消')
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '取消订单失败，请稍后重试'))
    if (error instanceof ApiError && error.status === 409) await loadOrder()
  } finally {
    acting.value = ''
  }
}

async function handleConfirmSubOrder(subOrder: OrderSubOrderView) {
  if (!order.value || acting.value) return
  const current = order.value
  const ok = await confirmDialog(
    `确认已收到「${subOrder.shopName}」的商品吗？确认后该店铺的发货单将完成。`,
    '确认收货',
    'info',
  )
  if (!ok) return
  acting.value = `confirm-${subOrder.id}`
  try {
    const result = await confirmSubOrderApi(current.id, subOrder.id)
    order.value = result
    ElMessage.success('确认收货成功')
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '确认收货失败，请稍后重试'))
    if (error instanceof ApiError && error.status === 409) await loadOrder()
  } finally {
    acting.value = ''
  }
}

async function handleReorder() {
  if (!order.value || reordering.value || acting.value) return
  reordering.value = true
  let added = 0
  const failedNames: string[] = []
  try {
    for (const item of order.value.items) {
      try {
        await cart.addItem(item.productId, item.quantity, item.skuId)
        added += 1
      } catch {
        const label = item.skuName && item.skuName !== '默认规格'
          ? `${item.productName}（${item.skuName}）`
          : item.productName
        failedNames.push(label)
      }
    }
    if (added === 0) {
      ElMessage.error('商品已下架或暂时缺货，请稍后再试')
      return
    }
    if (failedNames.length > 0) {
      ElMessage.warning({
        message: `部分商品暂时无法购买：${failedNames.join('、')}，其余已加入购物车`,
        duration: 4500,
      })
    } else {
      ElMessage.success('已重新加入购物车')
    }
    await router.push({ name: 'cart' })
  } finally {
    reordering.value = false
  }
}

function openReview(item: OrderItemView) {
  reviewItem.value = item
  reviewVisible.value = true
}

async function handleReviewed() {
  await loadOrder()
}
</script>

<template>
  <div class="order-detail-view page-container">
    <button type="button" class="back-link" @click="router.push({ name: 'orders' })">
      ← 返回我的订单
    </button>

    <div v-if="loading && !order" class="state-card">
      <el-skeleton animated :rows="7" style="width: 100%" />
    </div>

    <div v-else-if="!order" class="state-card error-state">
      <div class="state-icon">{{ notFound ? '🔍' : '⚠️' }}</div>
      <h3>{{ notFound ? '订单不存在或无权查看' : '订单加载失败' }}</h3>
      <p>{{ errorMessage }}</p>
      <div class="state-actions">
        <el-button type="primary" round @click="router.push({ name: 'orders' })">返回订单列表</el-button>
        <el-button v-if="!notFound" round @click="loadOrder">重新加载</el-button>
      </div>
    </div>

    <div v-else v-loading="loading" class="detail-content">
      <el-alert
        v-if="order.status === 'PENDING_PAYMENT'"
        type="warning"
        :closable="false"
        show-icon
        class="detail-alert"
        title="订单待支付"
        description="请在 30 分钟内完成支付，超时订单将自动取消并释放库存；支付完成后请等待商家发货。"
      />
      <el-alert
        v-if="isCancelled"
        type="error"
        :closable="false"
        show-icon
        class="detail-alert"
        title="订单已取消"
        :description="cancelDescription"
      />

      <section class="fm-card head-card">
        <div class="head-main">
          <div class="head-info">
            <span class="head-label">订单号</span>
            <strong class="head-no">{{ order.orderNo }}</strong>
            <span class="head-time">下单时间：{{ formatDateTime(order.createdAt) }}</span>
          </div>
          <span class="status-pill" :class="headStatusClass">
            {{ headStatusLabel }}
          </span>
        </div>
        <div
          v-if="order.status === 'PENDING_PAYMENT' || canReorder"
          class="head-actions"
        >
          <template v-if="order.status === 'PENDING_PAYMENT'">
            <el-button round :loading="acting === 'cancel'" :disabled="acting !== ''" @click="handleCancel">
              取消订单
            </el-button>
            <el-button
              type="primary"
              round
              :loading="acting === 'pay'"
              :disabled="acting !== ''"
              @click="handlePay"
            >
              去支付 {{ formatMoney(order.totalAmount) }}
            </el-button>
          </template>
          <el-button
            v-else-if="canReorder"
            type="primary"
            round
            :loading="reordering"
            :disabled="reordering || acting !== ''"
            @click="handleReorder"
          >
            再次购买
          </el-button>
        </div>
      </section>

      <section class="fm-card progress-card">
        <el-steps
          :active="stepActive"
          :process-status="isCancelled ? 'error' : 'process'"
          finish-status="success"
          align-center
        >
          <el-step title="提交订单" :description="formatDateTime(order.createdAt)" />
          <el-step
            title="支付订单"
            :description="isCancelled ? '订单已取消' : order.paidAt ? formatDateTime(order.paidAt) : '待支付'"
          />
          <el-step
            title="商家发货"
            :description="
              order.shippedAt
                ? formatDateTime(order.shippedAt)
                : hasPartialShipment
                  ? '部分店铺已发货'
                  : '待发货'
            "
          />
          <el-step
            title="确认收货"
            :description="order.completedAt ? formatDateTime(order.completedAt) : '待收货'"
          />
        </el-steps>
      </section>

      <div class="detail-grid">
        <section class="fm-card info-card">
          <h2>收货信息</h2>
          <dl class="info-list">
            <div>
              <dt>收货人</dt>
              <dd>{{ order.receiverName }}</dd>
            </div>
            <div>
              <dt>联系电话</dt>
              <dd>{{ order.receiverPhone }}</dd>
            </div>
            <div>
              <dt>收货地址</dt>
              <dd>{{ order.receiverAddress }}</dd>
            </div>
          </dl>
        </section>

        <section class="fm-card info-card">
          <h2>订单信息</h2>
          <dl class="info-list">
            <div>
              <dt>订单编号</dt>
              <dd>{{ order.orderNo }}</dd>
            </div>
            <div>
              <dt>订单状态</dt>
              <dd>{{ headStatusLabel }}</dd>
            </div>
            <div v-if="order.seckillName">
              <dt>秒杀活动</dt>
              <dd>{{ order.seckillName }}</dd>
            </div>
            <div>
              <dt>下单时间</dt>
              <dd>{{ formatDateTime(order.createdAt) }}</dd>
            </div>
            <div v-if="order.paidAt">
              <dt>支付时间</dt>
              <dd>{{ formatDateTime(order.paidAt) }}</dd>
            </div>
            <div v-if="order.shippedAt">
              <dt>发货时间</dt>
              <dd>{{ formatDateTime(order.shippedAt) }}</dd>
            </div>
            <div v-if="order.completedAt">
              <dt>完成时间</dt>
              <dd>{{ formatDateTime(order.completedAt) }}</dd>
            </div>
            <div v-if="order.cancelledAt">
              <dt>取消时间</dt>
              <dd>{{ formatDateTime(order.cancelledAt) }}</dd>
            </div>
            <div v-if="order.cancelReason">
              <dt>取消原因</dt>
              <dd>{{ order.cancelReason }}</dd>
            </div>
            <div v-if="Number(order.refundedAmount ?? 0) > 0">
              <dt>已退款</dt>
              <dd class="refund-amount">{{ formatMoney(order.refundedAmount) }}</dd>
            </div>
          </dl>
        </section>
      </div>

      <section class="fm-card items-card">
        <div class="items-head">
          <div>
            <h2>商品明细</h2>
            <span class="muted">
              共 {{ totalQuantity }} 件 · {{ order.subOrders.length }} 个店铺包裹
            </span>
          </div>
          <el-button size="small" round plain type="primary" @click="goReturns">退货记录</el-button>
        </div>

        <div v-for="sub in order.subOrders" :key="sub.id" class="detail-suborder">
          <div class="detail-suborder-head">
            <div class="detail-suborder-shop">
              <strong>{{ sub.shopName }}</strong>
              <span class="detail-sub-no">发货单 {{ sub.subOrderNo }}</span>
              <span v-if="Number(sub.refundedAmount ?? 0) > 0" class="refund-tag">
                已退 {{ formatMoney(sub.refundedAmount) }}
              </span>
            </div>
            <div class="detail-suborder-side">
              <span class="status-pill" :class="orderStatusClass(sub.status)">
                {{ orderStatusLabel(sub.status) }}
              </span>
              <el-button
                v-if="sub.status === 'SHIPPED'"
                type="primary"
                round
                size="small"
                :loading="acting === `confirm-${sub.id}`"
                :disabled="acting !== ''"
                @click="handleConfirmSubOrder(sub)"
              >
                确认收货
              </el-button>
            </div>
          </div>
          <div class="detail-suborder-meta">
            <span v-if="sub.paidAt">支付时间：{{ formatDateTime(sub.paidAt) }}</span>
            <span v-if="sub.shippedAt">发货时间：{{ formatDateTime(sub.shippedAt) }}</span>
            <span v-if="sub.logisticsCompany || sub.logisticsNo" class="sub-logistics">
              物流信息：{{ sub.logisticsCompany }} {{ sub.logisticsNo }}
            </span>
            <span v-if="sub.completedAt">完成时间：{{ formatDateTime(sub.completedAt) }}</span>
            <span v-if="sub.status === 'PAID'" class="muted">等待商家发货</span>
          </div>

          <div v-for="item in sub.items" :key="item.id" class="detail-item">
            <router-link
              :to="{ name: 'product-detail', params: { id: String(item.productId) } }"
              class="detail-thumb"
            >
              <ProductImage :src="item.imageUrl" :alt="item.productName" />
            </router-link>
            <div class="detail-item-info">
              <router-link
                :to="{ name: 'product-detail', params: { id: String(item.productId) } }"
                class="detail-item-name"
              >
                {{ item.productName }}
              </router-link>
              <span v-if="item.skuName && item.skuName !== '默认规格'" class="detail-item-sku">
                规格：{{ item.skuName }}
              </span>
              <span class="detail-item-meta">{{ formatMoney(item.unitPrice) }} × {{ item.quantity }}</span>
            </div>
            <div class="detail-item-side">
              <span class="detail-item-subtotal">{{ formatMoney(item.subtotal) }}</span>
              <span v-if="(item.refundedQuantity ?? 0) > 0" class="refund-tag">
                已退 {{ item.refundedQuantity }} 件
              </span>
              <span
                v-else-if="
                  (item.subOrderStatus === 'SHIPPED' || item.subOrderStatus === 'COMPLETED') &&
                  (item.returnableQuantity ?? 0) === 0
                "
                class="refund-tag"
              >
                退货处理中
              </span>
              <span
                v-else-if="item.subOrderStatus === 'PAID' && (item.returnableQuantity ?? 0) === 0"
                class="refund-tag"
              >
                退款处理中
              </span>
              <template v-if="canReviewItem(item)">
                <span v-if="item.reviewed" class="reviewed-tag">已评价</span>
                <el-button
                  v-else
                  size="small"
                  round
                  plain
                  type="primary"
                  :disabled="acting !== ''"
                  @click="openReview(item)"
                >
                  去评价
                </el-button>
              </template>
              <el-button
                v-if="canApplyReturn(item)"
                size="small"
                round
                plain
                :disabled="acting !== ''"
                @click="openReturnDialog(item)"
              >
                {{ item.subOrderStatus === 'PAID' ? '申请仅退款' : '申请退货' }}
              </el-button>
            </div>
          </div>

          <div class="detail-suborder-total">
            <span>
              本店小计 <strong>{{ formatMoney(sub.totalAmount) }}</strong>
            </span>
            <span v-if="Number(sub.discountAmount ?? 0) > 0" class="total-discount">
              已优惠 {{ formatMoney(sub.discountAmount) }}
            </span>
          </div>
        </div>

        <div class="items-total">
          <div class="total-lines">
            <span>商品金额 {{ formatMoney(order.originalAmount ?? order.totalAmount) }}</span>
            <div v-if="order.coupons && order.coupons.length > 0" class="total-discount coupon-discounts">
              <span class="coupon-discounts-total">
                优惠券抵扣合计 -{{ formatMoney(order.discountAmount ?? 0) }}
              </span>
              <span
                v-for="coupon in order.coupons"
                :key="coupon.userCouponId ?? coupon.couponName"
                class="coupon-discount-line"
              >
                {{ coupon.couponName || '优惠券' }} -{{ formatMoney(coupon.discountAmount) }}
              </span>
            </div>
            <span v-else-if="Number(order.discountAmount ?? 0) > 0" class="total-discount">
              优惠券{{ order.couponName ? `「${order.couponName}」` : '' }}
              -{{ formatMoney(order.discountAmount) }}
            </span>
          </div>
          <div class="total-pay">
            <span>实付金额</span>
            <strong>{{ formatMoney(order.totalAmount) }}</strong>
          </div>
        </div>
      </section>
    </div>

    <ReviewDialog
      v-model="reviewVisible"
      :order-id="orderId"
      :item="reviewItem"
      @submitted="handleReviewed"
    />

    <el-dialog
      v-model="returnVisible"
      :title="returnTarget?.returnType === 'REFUND_ONLY' ? '申请仅退款' : '申请退货退款'"
      width="480px"
    >
      <template v-if="returnTarget">
        <p class="return-target-tip">
          商品：<strong>{{ returnTarget.productName }}</strong>（最多可申请 {{ returnTarget.maxQuantity }} 件）。
          <template v-if="returnTarget.returnType === 'REFUND_ONLY'">
            订单尚未发货，退款金额按商品实付及优惠分摊计算，卖家同意后将直接完成模拟退款，无需寄回商品。
          </template>
          <template v-else>
            退款金额按商品实付及优惠分摊计算，卖家确认收到退货后完成模拟退款。
          </template>
        </p>
        <el-form label-position="top">
          <el-form-item :label="returnTarget.returnType === 'REFUND_ONLY' ? '退款数量' : '退货数量'">
            <el-input-number
              v-model="returnForm.quantity"
              :min="1"
              :max="returnTarget.maxQuantity"
            />
          </el-form-item>
          <el-form-item :label="returnTarget.returnType === 'REFUND_ONLY' ? '退款原因' : '退货原因'">
            <el-select v-model="returnForm.reason" style="width: 100%">
              <el-option v-for="reason in returnReasons" :key="reason" :label="reason" :value="reason" />
            </el-select>
          </el-form-item>
          <el-form-item label="补充说明">
            <el-input
              v-model="returnForm.description"
              type="textarea"
              :rows="3"
              maxlength="500"
              show-word-limit
              placeholder="选填，可补充问题描述"
            />
          </el-form-item>
          <el-form-item label="凭证图片（选填，最多 3 张）">
            <el-upload
              v-model:file-list="evidenceFiles"
              list-type="picture-card"
              accept="image/jpeg,image/png,image/webp,image/gif"
              :limit="3"
              :http-request="uploadEvidence"
              :on-success="handleEvidenceSuccess"
              :on-remove="handleEvidenceRemove"
            >
              +
            </el-upload>
          </el-form-item>
        </el-form>
      </template>
      <template #footer>
        <el-button round :disabled="returnSubmitting" @click="returnVisible = false">取消</el-button>
        <el-button type="primary" round :loading="returnSubmitting" @click="submitReturn">提交申请</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.order-detail-view {
  padding-top: 22px;
}

.back-link {
  margin-bottom: 14px;
  padding: 0;
  border: none;
  background: transparent;
  color: #8a7f78;
  font-size: 14px;
  cursor: pointer;
}

.back-link:hover {
  color: #f4511e;
}

.detail-content {
  display: flex;
  flex-direction: column;
  gap: 16px;
  min-height: 200px;
}

.detail-alert {
  border-radius: 12px;
}

.head-card {
  padding: 20px 22px;
}

.head-main {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 12px;
}

.head-info {
  display: flex;
  align-items: baseline;
  flex-wrap: wrap;
  gap: 10px 14px;
}

.head-label {
  color: #9a8f88;
  font-size: 13px;
}

.head-no {
  color: #2c2320;
  font-size: 19px;
  letter-spacing: 0.3px;
}

.head-time {
  color: #9a8f88;
  font-size: 13px;
}

.head-actions {
  display: flex;
  justify-content: flex-end;
  flex-wrap: wrap;
  gap: 10px;
  margin-top: 16px;
  padding-top: 16px;
  border-top: 1px dashed #efe2da;
}

.progress-card {
  padding: 24px 18px 20px;
}

.detail-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 16px;
}

.info-card {
  padding: 20px 22px;
}

.info-card h2,
.items-head h2 {
  margin: 0 0 12px;
  font-size: 17px;
  color: #2c2320;
}

.info-list {
  margin: 0;
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.info-list > div {
  display: flex;
  gap: 12px;
  font-size: 14px;
  line-height: 1.65;
}

.info-list dt {
  flex: 0 0 70px;
  color: #9a8f88;
}

.info-list dd {
  margin: 0;
  color: #4a3d36;
  word-break: break-word;
}

.items-card {
  padding: 20px 22px;
}

.items-head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: 10px;
  margin-bottom: 6px;
}

.detail-suborder {
  margin-top: 10px;
  padding: 4px 14px 10px;
  border: 1px solid #f3e7de;
  border-radius: 14px;
  background: #fffdfb;
}

.detail-suborder-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 8px;
  padding: 10px 0 6px;
  border-bottom: 1px dashed #efe2da;
}

.detail-suborder-shop {
  display: flex;
  align-items: baseline;
  flex-wrap: wrap;
  gap: 8px;
  color: #2c2320;
  font-size: 14px;
}

.detail-sub-no {
  color: #9a8f88;
  font-size: 12px;
  font-weight: 400;
}

.refund-tag {
  display: inline-flex;
  width: fit-content;
  padding: 1px 8px;
  border-radius: 999px;
  background: #fff1e8;
  color: #c2410c;
  font-size: 11.5px;
  font-weight: 600;
  line-height: 1.6;
}

.refund-amount {
  color: #c2410c !important;
  font-weight: 700;
}

.return-target-tip {
  margin: 0 0 14px;
  color: #6f645d;
  font-size: 13px;
  line-height: 1.7;
}

.detail-suborder-side {
  display: flex;
  align-items: center;
  gap: 8px;
}

.detail-suborder-meta {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px 14px;
  padding: 8px 0 0;
  color: #9a8f88;
  font-size: 12px;
}

.sub-logistics {
  color: #3a302b;
  font-weight: 600;
  word-break: break-all;
}

.detail-suborder-total {
  display: flex;
  align-items: center;
  justify-content: flex-end;
  flex-wrap: wrap;
  gap: 12px;
  padding: 8px 0 2px;
  color: #6f645d;
  font-size: 13px;
}

.detail-suborder-total strong {
  color: #e24a17;
  font-size: 15px;
}

.detail-item {
  display: flex;
  align-items: center;
  gap: 14px;
  padding: 14px 0;
  border-bottom: 1px solid #f5efeb;
}

.detail-thumb {
  flex: 0 0 68px;
  width: 68px;
  height: 68px;
  border-radius: 12px;
  overflow: hidden;
}

.detail-item-info {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 5px;
}

.detail-item-name {
  color: #2c2320;
  font-size: 15px;
  font-weight: 600;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.detail-item-name:hover {
  color: #f4511e;
}

.detail-item-sku {
  color: #c2410c;
  font-size: 12px;
  line-height: 1.5;
  word-break: break-word;
}

.detail-item-meta {
  color: #9a8f88;
  font-size: 13px;
}

.detail-item-side {
  flex: 0 0 auto;
  display: flex;
  flex-direction: column;
  align-items: flex-end;
  gap: 6px;
}

.detail-item-subtotal {
  color: #3a302b;
  font-size: 15px;
  font-weight: 700;
}

.reviewed-tag {
  padding: 1px 8px;
  border-radius: 6px;
  background: #eff8f0;
  color: #4b9a5c;
  font-size: 12px;
  font-weight: 600;
}

.items-total {
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 10px 18px;
  padding-top: 16px;
  color: #6f645d;
  font-size: 14px;
}

.total-lines {
  display: flex;
  flex-direction: column;
  gap: 4px;
  font-size: 13px;
}

.total-discount {
  color: #e24a17;
  font-weight: 600;
}

.coupon-discounts {
  display: flex;
  flex-direction: column;
  gap: 2px;
  font-weight: 500;
}

.coupon-discounts-total {
  font-weight: 700;
}

.coupon-discount-line {
  color: #b44a22;
}

.total-pay {
  display: flex;
  align-items: baseline;
  gap: 10px;
  margin-left: auto;
}

.items-total strong {
  color: #f4511e;
  font-size: 26px;
  font-weight: 800;
}

@media (max-width: 760px) {
  .detail-grid {
    grid-template-columns: 1fr;
  }

  .head-card,
  .info-card,
  .items-card {
    padding: 16px;
  }

  .progress-card {
    padding: 18px 6px 14px;
  }

  .head-actions {
    justify-content: flex-start;
  }
}
</style>
