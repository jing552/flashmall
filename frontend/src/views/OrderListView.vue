<script setup lang="ts">
import { computed, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { ApiError, getErrorMessage } from '../api/http'
import { cancelOrderApi, confirmSubOrderApi, listOrdersApi, payOrderApi } from '../api/order'
import { confirmPointsRedemptionApi, listMyPointsRedemptionsApi } from '../api/points'
import { cancelReturnApi, listMyReturnsApi, shipReturnApi } from '../api/returns'
import ProductImage from '../components/ProductImage.vue'
import ReviewDialog from '../components/ReviewDialog.vue'
import { useCartStore } from '../stores/cart'
import { confirmDialog } from '../utils/dialog'
import {
  formatDateTime,
  formatMoney,
  ORDER_STATUS_OPTIONS,
  orderStatusClass,
  orderStatusLabel,
  RETURN_STATUS_OPTIONS,
  returnStatusClass,
  returnStatusLabel,
  returnTypeLabel,
} from '../utils/format'
import type {
  OrderItemView,
  OrderReturnView,
  OrderSubOrderView,
  OrderView,
  PointsRedemptionView,
} from '../types'

const PAGE_SIZE = 5

const route = useRoute()
const router = useRouter()
const cart = useCartStore()

const statusTabs = [
  { value: '', label: '全部' },
  ...ORDER_STATUS_OPTIONS.map((option) => ({ value: option.value as string, label: option.label })),
]

const activeStatus = computed(() => {
  const value = route.query.status
  return typeof value === 'string' && ORDER_STATUS_OPTIONS.some((option) => option.value === value)
    ? value
    : ''
})

const currentPage = computed(() => {
  const value = Number(route.query.page)
  return Number.isInteger(value) && value > 0 ? value : 1
})

const orders = ref<OrderView[]>([])
const total = ref(0)
const loading = ref(false)
const loaded = ref(false)
const errorMessage = ref('')
const actingKey = ref('')
const reorderingId = ref<number | null>(null)

type OrderSection = 'mall' | 'points' | 'returns'
const activeSection = ref<OrderSection>(route.query.section === 'returns' ? 'returns' : 'mall')
const pointRedemptions = ref<PointsRedemptionView[]>([])
const pointTotal = ref(0)
const pointPage = ref(1)
const pointLoading = ref(false)
const pointLoaded = ref(false)
const pointError = ref('')
const confirmingRedemptionId = ref<number | null>(null)
let pointRequestSeq = 0

const returns = ref<OrderReturnView[]>([])
const returnTotal = ref(0)
const returnPage = ref(1)
const returnStatusFilter = ref('')
const returnLoading = ref(false)
const returnLoaded = ref(false)
const returnError = ref('')
const returnActingId = ref<number | null>(null)
const shipDialogVisible = ref(false)
const shipTarget = ref<OrderReturnView | null>(null)
const shipSubmitting = ref(false)
const shipForm = reactive({
  logisticsCompany: '顺丰速运',
  logisticsNo: '',
})
const shipCompanyOptions = ['顺丰速运', '中通快递', '圆通速递', '韵达快递', '申通快递', '京东物流', '其他']
const returnDetailVisible = ref(false)
const returnDetail = ref<OrderReturnView | null>(null)
let returnRequestSeq = 0

function openReturnDetail(item: OrderReturnView) {
  returnDetail.value = item
  returnDetailVisible.value = true
}

function returnTimeline(item: OrderReturnView): Array<{ label: string; time: string; desc?: string }> {
  const steps: Array<{ label: string; time: string; desc?: string }> = [
    {
      label: '提交申请',
      time: item.createdAt,
      desc: `${returnTypeLabel(item.returnType)} · ${item.quantity} 件 · 预计退款 ${formatMoney(item.refundAmount)}`,
    },
  ]
  if (item.reviewedAt) {
    steps.push({
      label: item.status === 'REJECTED' ? '卖家拒绝申请' : '卖家审核通过',
      time: item.reviewedAt,
      desc: item.rejectReason ? `拒绝原因：${item.rejectReason}` : item.returnAddress ? `退货地址：${item.returnAddress}` : '',
    })
  }
  if (item.returnedAt) {
    steps.push({
      label: '买家寄回商品',
      time: item.returnedAt,
      desc: `${item.returnLogisticsCompany} ${item.returnLogisticsNo}`.trim(),
    })
  }
  if (item.completedAt) {
    steps.push({
      label: item.returnType === 'REFUND_ONLY' ? '仅退款完成' : '确认收货并退款',
      time: item.completedAt,
      desc: `退款 ${formatMoney(item.refundAmount)} 已原路退回（模拟退款）${item.pointsDeducted > 0 ? `，扣回 ${item.pointsDeducted} 积分` : ''}`,
    })
  }
  if (item.cancelledAt) {
    steps.push({
      label: item.autoClosed ? '超时自动关闭' : '撤销申请',
      time: item.cancelledAt,
      desc: item.autoClosed ? '卖家超时未审核，系统自动关闭申请' : '买家主动撤销申请',
    })
  }
  return steps.sort((left, right) => new Date(left.time).getTime() - new Date(right.time).getTime())
}

function redemptionTypeLabel(type: string): string {
  return type === 'COUPON' ? '优惠券奖励' : '实物奖励'
}

function redemptionStatusLabel(status: string): string {
  if (status === 'COMPLETED') return '已发放'
  if (status === 'PENDING_SHIPMENT') return '待发货'
  if (status === 'SHIPPED') return '已发货'
  if (status === 'RECEIVED') return '已完成'
  return status
}

const reviewVisible = ref(false)
const reviewOrderId = ref(0)
const reviewItem = ref<OrderItemView | null>(null)

let requestSeq = 0

function buildQuery(status: string, page: number): Record<string, string> {
  const query: Record<string, string> = {}
  if (status) query.status = status
  if (page > 1) query.page = String(page)
  return query
}

async function loadOrders() {
  const seq = ++requestSeq
  if (orders.value.length === 0) loaded.value = false
  loading.value = true
  errorMessage.value = ''
  try {
    const result = await listOrdersApi({
      page: currentPage.value,
      size: PAGE_SIZE,
      ...(activeStatus.value ? { status: activeStatus.value } : {}),
    })
    if (seq !== requestSeq) return
    orders.value = result.records
    total.value = result.total
    loaded.value = true
    if (result.records.length === 0 && result.total > 0 && currentPage.value > 1) {
      const lastPage = Math.max(1, Math.ceil(result.total / PAGE_SIZE))
      if (lastPage !== currentPage.value) {
        void router.replace({ name: 'orders', query: buildQuery(activeStatus.value, lastPage) })
      }
    }
  } catch (error) {
    if (seq !== requestSeq) return
    orders.value = []
    total.value = 0
    loaded.value = true
    errorMessage.value = getErrorMessage(error, '订单加载失败，请稍后重试')
  } finally {
    if (seq === requestSeq) loading.value = false
  }
}

watch(
  () => [route.query.status, route.query.page],
  () => {
    void loadOrders()
  },
  { immediate: true },
)

function changeStatus(status: string) {
  if (status === activeStatus.value && currentPage.value === 1) return
  void router.push({ name: 'orders', query: buildQuery(status, 1) })
}

function selectSection(section: OrderSection) {
  if (activeSection.value === section) {
    if (section === 'returns') void loadReturns(returnPage.value)
    return
  }
  activeSection.value = section
  if (section === 'points') {
    void loadPointRedemptions(pointPage.value)
  } else if (section === 'returns') {
    void loadReturns(returnPage.value)
  }
  if (route.query.section) {
    void router.replace({ name: 'orders' })
  }
}

watch(
  () => route.query.section,
  (value) => {
    if (value === 'returns') {
      const alreadyReturns = activeSection.value === 'returns'
      activeSection.value = 'returns'
      if (!alreadyReturns || !returnLoaded.value) {
        void loadReturns(returnPage.value)
      }
    }
  },
  { immediate: true },
)

async function loadReturns(page = returnPage.value) {
  const seq = ++returnRequestSeq
  if (returns.value.length === 0) returnLoaded.value = false
  returnLoading.value = true
  returnError.value = ''
  try {
    const result = await listMyReturnsApi({
      page,
      size: PAGE_SIZE,
      ...(returnStatusFilter.value ? { status: returnStatusFilter.value } : {}),
    })
    if (seq !== returnRequestSeq) return
    returns.value = result.records
    returnTotal.value = result.total
    returnPage.value = page
    returnLoaded.value = true
    if (result.records.length === 0 && result.total > 0 && page > 1) {
      const lastPage = Math.max(1, Math.ceil(result.total / PAGE_SIZE))
      if (lastPage !== page) {
        void loadReturns(lastPage)
      }
    }
  } catch (error) {
    if (seq !== returnRequestSeq) return
    returns.value = []
    returnTotal.value = 0
    returnLoaded.value = true
    returnError.value = getErrorMessage(error, '退货记录加载失败，请稍后重试')
  } finally {
    if (seq === returnRequestSeq) returnLoading.value = false
  }
}

function changeReturnFilter() {
  returnPage.value = 1
  void loadReturns(1)
}

function handleReturnPageChange(page: number) {
  if (page === returnPage.value) return
  void loadReturns(page)
  window.scrollTo({ top: 0, behavior: 'smooth' })
}

async function handleCancelReturn(item: OrderReturnView) {
  if (returnActingId.value !== null) return
  const ok = await confirmDialog(
    `确认撤销退货申请 ${item.returnNo} 吗？撤销后需重新申请。`,
    '撤销退货申请',
    'warning',
  )
  if (!ok) return
  returnActingId.value = item.id
  try {
    await cancelReturnApi(item.id)
    ElMessage.success('退货申请已撤销')
    await loadReturns(returnPage.value)
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '撤销退货申请失败，请稍后重试'))
    await loadReturns(returnPage.value)
  } finally {
    returnActingId.value = null
  }
}

function openShipDialog(item: OrderReturnView) {
  shipTarget.value = item
  shipForm.logisticsCompany = '顺丰速运'
  shipForm.logisticsNo = ''
  shipDialogVisible.value = true
}

async function submitShipReturn() {
  if (!shipTarget.value || shipSubmitting.value) return
  const company = shipForm.logisticsCompany.trim()
  const no = shipForm.logisticsNo.trim()
  if (!company || !no) {
    ElMessage.warning('请填写退货物流公司和物流单号')
    return
  }
  shipSubmitting.value = true
  try {
    await shipReturnApi(shipTarget.value.id, { logisticsCompany: company, logisticsNo: no })
    ElMessage.success('退货物流已填写，请等待卖家确认收货退款')
    shipDialogVisible.value = false
    await loadReturns(returnPage.value)
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '填写退货物流失败，请稍后重试'))
  } finally {
    shipSubmitting.value = false
  }
}

async function loadPointRedemptions(page = pointPage.value) {
  const seq = ++pointRequestSeq
  if (pointRedemptions.value.length === 0) pointLoaded.value = false
  pointLoading.value = true
  pointError.value = ''
  try {
    const result = await listMyPointsRedemptionsApi({ page, size: PAGE_SIZE })
    if (seq !== pointRequestSeq) return
    pointRedemptions.value = result.records
    pointTotal.value = result.total
    pointPage.value = page
    pointLoaded.value = true
    if (result.records.length === 0 && result.total > 0 && page > 1) {
      const lastPage = Math.max(1, Math.ceil(result.total / PAGE_SIZE))
      if (lastPage !== page) {
        void loadPointRedemptions(lastPage)
      }
    }
  } catch (error) {
    if (seq !== pointRequestSeq) return
    pointRedemptions.value = []
    pointTotal.value = 0
    pointLoaded.value = true
    pointError.value = getErrorMessage(error, '兑换记录加载失败，请稍后重试')
  } finally {
    if (seq === pointRequestSeq) pointLoading.value = false
  }
}

async function handleConfirmRedemption(item: PointsRedemptionView) {
  if (confirmingRedemptionId.value !== null) return
  const ok = await confirmDialog(
    `确认已收到「${item.rewardName}」吗？确认后兑换记录将标记为已完成。`,
    '确认收货',
    'info',
  )
  if (!ok) return
  confirmingRedemptionId.value = item.id
  try {
    await confirmPointsRedemptionApi(item.id)
    ElMessage.success('确认收货成功')
    await loadPointRedemptions(pointPage.value)
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '确认收货失败，请稍后重试'))
    await loadPointRedemptions(pointPage.value)
  } finally {
    confirmingRedemptionId.value = null
  }
}

function handlePointPageChange(page: number) {
  if (page === pointPage.value) return
  void loadPointRedemptions(page)
  window.scrollTo({ top: 0, behavior: 'smooth' })
}

function handlePageChange(page: number) {
  if (page === currentPage.value) return
  void router.push({ name: 'orders', query: buildQuery(activeStatus.value, page) })
  window.scrollTo({ top: 0, behavior: 'smooth' })
}

function orderTotalQuantity(order: OrderView): number {
  return order.items.reduce((sum, item) => sum + item.quantity, 0)
}

function orderHasPartialShipment(order: OrderView): boolean {
  return (
    order.status === 'PAID' &&
    order.subOrders.some((sub) => sub.status === 'SHIPPED' || sub.status === 'COMPLETED')
  )
}

function orderHeadStatusLabel(order: OrderView): string {
  return orderHasPartialShipment(order) ? '部分发货' : orderStatusLabel(order.status)
}

function orderHeadStatusClass(order: OrderView): string {
  return orderHasPartialShipment(order) ? 'status-shipped' : orderStatusClass(order.status)
}

function orderWaitingForShipment(order: OrderView): boolean {
  return (
    (order.status === 'PAID' || order.status === 'SHIPPED') &&
    order.subOrders.length > 0 &&
    order.subOrders.every((sub) => sub.status === 'PAID')
  )
}

function canReviewItem(order: OrderView, item: OrderItemView): boolean {
  return item.subOrderStatus === 'COMPLETED' || order.status === 'COMPLETED'
}

function goDetail(orderId: number) {
  void router.push({ name: 'order-detail', params: { id: String(orderId) } })
}

async function handlePay(order: OrderView) {
  if (actingKey.value) return
  const ok = await confirmDialog(
    `确认支付 ${formatMoney(order.totalAmount)} 吗？`,
    '模拟支付',
    'info',
  )
  if (!ok) return
  actingKey.value = `pay-${order.id}`
  try {
    await payOrderApi(order.id)
    ElMessage.success('支付成功')
    await loadOrders()
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '支付失败，请稍后重试'))
    if (error instanceof ApiError && error.status === 409) await loadOrders()
  } finally {
    actingKey.value = ''
  }
}

async function handleCancel(order: OrderView) {
  if (actingKey.value) return
  const ok = await confirmDialog(
    '确认取消订单吗？取消后不可恢复。',
    '取消订单',
    'warning',
  )
  if (!ok) return
  actingKey.value = `cancel-${order.id}`
  try {
    await cancelOrderApi(order.id)
    ElMessage.success('订单已取消')
    await loadOrders()
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '取消订单失败，请稍后重试'))
    if (error instanceof ApiError && error.status === 409) await loadOrders()
  } finally {
    actingKey.value = ''
  }
}

async function handleConfirmSubOrder(order: OrderView, subOrder: OrderSubOrderView) {
  if (actingKey.value) return
  const ok = await confirmDialog(
    `确认已收到「${subOrder.shopName}」的商品吗？确认后该店铺的发货单将完成。`,
    '确认收货',
    'info',
  )
  if (!ok) return
  actingKey.value = `confirm-${subOrder.id}`
  try {
    await confirmSubOrderApi(order.id, subOrder.id)
    ElMessage.success('确认收货成功')
    await loadOrders()
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '确认收货失败，请稍后重试'))
    if (error instanceof ApiError && error.status === 409) await loadOrders()
  } finally {
    actingKey.value = ''
  }
}

async function handleReorder(order: OrderView) {
  if (reorderingId.value !== null || actingKey.value) return
  reorderingId.value = order.id
  let added = 0
  const failedNames: string[] = []
  try {
    for (const item of order.items) {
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
    reorderingId.value = null
  }
}

function openReview(order: OrderView, item: OrderItemView) {
  reviewOrderId.value = order.id
  reviewItem.value = item
  reviewVisible.value = true
}

async function handleReviewed() {
  await loadOrders()
}
</script>

<template>
  <div class="orders-view page-container">
    <div class="page-heading">
      <div>
        <h1>我的订单</h1>
        <p>查看商城订单与积分兑换记录，完成支付、确认收货与商品评价</p>
      </div>
    </div>

    <div class="order-section-tabs">
      <button
        type="button"
        class="order-section-tab"
        :class="{ active: activeSection === 'mall' }"
        @click="selectSection('mall')"
      >
        商城订单
      </button>
      <button
        type="button"
        class="order-section-tab"
        :class="{ active: activeSection === 'points' }"
        @click="selectSection('points')"
      >
        积分兑换
      </button>
      <button
        type="button"
        class="order-section-tab"
        :class="{ active: activeSection === 'returns' }"
        @click="selectSection('returns')"
      >
        退货记录
      </button>
    </div>

    <template v-if="activeSection === 'mall'">
      <div class="order-tabs">
        <button
          v-for="tab in statusTabs"
          :key="tab.value"
          type="button"
          class="order-tab"
          :class="{ active: activeStatus === tab.value }"
          @click="changeStatus(tab.value)"
        >
          {{ tab.label }}
        </button>
      </div>

      <div v-if="errorMessage" class="state-card error-state">
      <div class="state-icon">⚠️</div>
      <h3>订单加载失败</h3>
      <p>{{ errorMessage }}</p>
      <el-button type="primary" round @click="loadOrders">重新加载</el-button>
    </div>

    <div v-else-if="loading && !loaded" class="state-card">
      <el-skeleton animated :rows="6" style="width: 100%" />
    </div>

    <div v-else-if="orders.length === 0" class="state-card empty-state">
      <div class="state-icon">📦</div>
      <h3>{{ activeStatus ? '该状态下暂无订单' : '还没有订单' }}</h3>
      <p>去挑选心仪的好物，开启你的第一笔订单吧</p>
      <el-button type="primary" round @click="router.push({ name: 'home' })">去逛逛</el-button>
    </div>

    <template v-else>
      <div v-loading="loading" class="order-list">
        <article v-for="order in orders" :key="order.id" class="fm-card order-card">
          <header class="order-head">
            <div class="order-head-left">
              <span class="order-no">{{ order.orderNo }}</span>
              <span class="order-time">下单时间：{{ formatDateTime(order.createdAt) }}</span>
            </div>
            <span class="status-pill" :class="orderHeadStatusClass(order)">
              {{ orderHeadStatusLabel(order) }}
            </span>
          </header>

          <div class="order-suborders">
            <section v-for="sub in order.subOrders" :key="sub.id" class="order-suborder">
              <div class="order-suborder-head">
                <div class="order-suborder-shop">
                  <strong>{{ sub.shopName }}</strong>
                  <span class="order-sub-no">发货单 {{ sub.subOrderNo }}</span>
                </div>
                <div class="order-suborder-side">
                  <span class="sub-status-pill" :class="orderStatusClass(sub.status)">
                    {{ orderStatusLabel(sub.status) }}
                  </span>
                  <el-button
                    v-if="sub.status === 'SHIPPED'"
                    type="primary"
                    round
                    size="small"
                    :loading="actingKey === `confirm-${sub.id}`"
                    :disabled="actingKey !== ''"
                    @click="handleConfirmSubOrder(order, sub)"
                  >
                    确认收货
                  </el-button>
                </div>
              </div>
              <div class="order-items">
                <div v-for="item in sub.items" :key="item.id" class="order-item">
                  <router-link
                    :to="{ name: 'product-detail', params: { id: String(item.productId) } }"
                    class="order-thumb"
                  >
                    <ProductImage :src="item.imageUrl" :alt="item.productName" />
                  </router-link>
                  <div class="order-item-info">
                    <router-link
                      :to="{ name: 'product-detail', params: { id: String(item.productId) } }"
                      class="order-item-name"
                    >
                      {{ item.productName }}
                    </router-link>
                    <span v-if="item.skuName && item.skuName !== '默认规格'" class="order-item-sku">
                      规格：{{ item.skuName }}
                    </span>
                    <span class="order-item-meta">{{ formatMoney(item.unitPrice) }} × {{ item.quantity }}</span>
                  </div>
                  <div class="order-item-side">
                    <span class="order-item-subtotal">{{ formatMoney(item.subtotal) }}</span>
                    <span v-if="(item.refundedQuantity ?? 0) > 0" class="reviewed-tag refund-tag-list">
                      已退 {{ item.refundedQuantity }} 件
                    </span>
                    <template v-if="canReviewItem(order, item)">
                      <span v-if="item.reviewed" class="reviewed-tag">已评价</span>
                      <el-button
                        v-else
                        size="small"
                        round
                        plain
                        type="primary"
                        :disabled="actingKey !== ''"
                        @click="openReview(order, item)"
                      >
                        去评价
                      </el-button>
                    </template>
                  </div>
                </div>
              </div>
              <div v-if="sub.shippedAt || sub.logisticsCompany || sub.logisticsNo" class="order-suborder-meta">
                <span v-if="sub.shippedAt">发货时间：{{ formatDateTime(sub.shippedAt) }}</span>
                <span v-if="sub.logisticsCompany || sub.logisticsNo" class="order-sub-logistics">
                  物流信息：{{ sub.logisticsCompany }} {{ sub.logisticsNo }}
                </span>
              </div>
              <div class="order-suborder-foot">
                <span>
                  本店共 {{ sub.items.reduce((sum, item) => sum + item.quantity, 0) }} 件，小计
                  <strong>{{ formatMoney(sub.totalAmount) }}</strong>
                </span>
                <span v-if="Number(sub.discountAmount ?? 0) > 0" class="order-suborder-discount">
                  已优惠 {{ formatMoney(sub.discountAmount) }}
                </span>
              </div>
            </section>
          </div>

          <div v-if="order.coupons && order.coupons.length > 0" class="order-coupon-list">
            <span
              v-for="coupon in order.coupons"
              :key="coupon.userCouponId ?? coupon.couponName"
              class="order-coupon-item"
            >
              {{ coupon.couponName || '优惠券' }}
              <strong>-{{ formatMoney(coupon.discountAmount) }}</strong>
            </span>
          </div>

          <footer class="order-foot">
            <div class="order-total">
              共 {{ orderTotalQuantity(order) }} 件商品，合计
              <strong>{{ formatMoney(order.totalAmount) }}</strong>
            </div>
            <div class="order-actions">
              <el-button round size="small" @click="goDetail(order.id)">查看详情</el-button>
              <el-button
                v-if="order.status === 'COMPLETED' || order.status === 'CANCELLED'"
                round
                size="small"
                :loading="reorderingId === order.id"
                :disabled="reorderingId !== null || actingKey !== ''"
                @click="handleReorder(order)"
              >
                再次购买
              </el-button>
              <template v-if="order.status === 'PENDING_PAYMENT'">
                <el-button
                  round
                  size="small"
                  :loading="actingKey === `cancel-${order.id}`"
                  :disabled="actingKey !== ''"
                  @click="handleCancel(order)"
                >
                  取消订单
                </el-button>
                <el-button
                  type="primary"
                  round
                  size="small"
                  :loading="actingKey === `pay-${order.id}`"
                  :disabled="actingKey !== ''"
                  @click="handlePay(order)"
                >
                  去支付
                </el-button>
              </template>
              <span v-else-if="orderWaitingForShipment(order)" class="waiting-text">
                商家备货中，请耐心等待发货
              </span>
            </div>
          </footer>
        </article>
      </div>

      <div v-if="total > PAGE_SIZE" class="pagination-wrap">
        <el-pagination
          background
          layout="prev, pager, next"
          :total="total"
          :page-size="PAGE_SIZE"
          :current-page="currentPage"
          @current-change="handlePageChange"
        />
      </div>
    </template>
    </template>

    <template v-else-if="activeSection === 'points'">
      <div v-if="pointError" class="state-card error-state">
        <div class="state-icon">⚠️</div>
        <h3>兑换记录加载失败</h3>
        <p>{{ pointError }}</p>
        <el-button type="primary" round @click="loadPointRedemptions(pointPage)">重新加载</el-button>
      </div>

      <div v-else-if="pointLoading && !pointLoaded" class="state-card">
        <el-skeleton animated :rows="6" style="width: 100%" />
      </div>

      <div v-else-if="pointRedemptions.length === 0" class="state-card empty-state">
        <div class="state-icon">🎁</div>
        <h3>还没有积分兑换记录</h3>
        <p>去积分中心兑换优惠券或精选好物吧</p>
        <el-button type="primary" round @click="router.push({ name: 'account-points' })">
          去积分兑换
        </el-button>
      </div>

      <template v-else>
        <div v-loading="pointLoading" class="order-list">
          <article
            v-for="item in pointRedemptions"
            :key="item.id"
            class="fm-card redemption-order-card"
          >
            <header class="order-head">
              <div class="order-head-left">
                <span class="order-no">积分兑换 · {{ redemptionTypeLabel(item.rewardType) }}</span>
                <span class="order-time">兑换时间：{{ formatDateTime(item.createdAt) }}</span>
              </div>
              <span
                class="redemption-order-status"
                :class="`is-${item.status.toLowerCase()}`"
              >
                {{ redemptionStatusLabel(item.status) }}
              </span>
            </header>

            <div class="redemption-order-body">
              <div class="redemption-order-icon">
                {{ item.rewardType === 'PRODUCT' ? '🎁' : '🎟️' }}
              </div>
              <div class="redemption-order-info">
                <strong>{{ item.rewardName }}</strong>
                <span v-if="item.rewardType === 'COUPON'" class="redemption-order-note">
                  优惠券已发放至「我的优惠券」，可前往查看使用
                </span>
                <template v-else>
                  <span class="redemption-order-note">
                    收货信息：{{ item.receiverName }} {{ item.receiverPhone }} · {{ item.receiverAddress }}
                  </span>
                  <span v-if="item.status === 'SHIPPED' && item.shippedAt" class="redemption-order-note">
                    发货时间：{{ formatDateTime(item.shippedAt) }}
                  </span>
                </template>
              </div>
              <div class="redemption-order-cost">-{{ item.pointsCost }} 积分</div>
            </div>

            <footer class="order-foot">
              <div class="order-total">
                共 1 件奖励，消耗 <strong>{{ item.pointsCost }} 积分</strong>
              </div>
              <div class="order-actions">
                <el-button
                  v-if="item.rewardType === 'COUPON'"
                  round
                  size="small"
                  @click="router.push({ name: 'account-coupons' })"
                >
                  查看优惠券
                </el-button>
                <el-button
                  v-else-if="item.rewardType === 'PRODUCT' && item.status === 'SHIPPED'"
                  type="primary"
                  round
                  size="small"
                  :loading="confirmingRedemptionId === item.id"
                  :disabled="confirmingRedemptionId !== null"
                  @click="handleConfirmRedemption(item)"
                >
                  确认收货
                </el-button>
                <span v-else-if="item.status === 'PENDING_SHIPMENT'" class="waiting-text">
                  等待发货，请耐心等待
                </span>
              </div>
            </footer>
          </article>
        </div>

        <div v-if="pointTotal > PAGE_SIZE" class="pagination-wrap">
          <el-pagination
            background
            layout="prev, pager, next"
            :total="pointTotal"
            :page-size="PAGE_SIZE"
            :current-page="pointPage"
            @current-change="handlePointPageChange"
          />
        </div>
      </template>
    </template>

    <template v-else>
      <div class="return-filter-row">
        <el-select
          v-model="returnStatusFilter"
          placeholder="全部退货状态"
          clearable
          style="width: 170px"
          @change="changeReturnFilter"
        >
          <el-option
            v-for="option in RETURN_STATUS_OPTIONS"
            :key="option.value"
            :label="option.label"
            :value="option.value"
          />
        </el-select>
        <el-button round :loading="returnLoading" @click="loadReturns(returnPage)">刷新</el-button>
      </div>

      <div v-if="returnError" class="state-card error-state">
        <div class="state-icon">⚠️</div>
        <h3>退货记录加载失败</h3>
        <p>{{ returnError }}</p>
        <el-button type="primary" round @click="loadReturns(returnPage)">重新加载</el-button>
      </div>

      <div v-else-if="returnLoading && !returnLoaded" class="state-card">
        <el-skeleton animated :rows="6" style="width: 100%" />
      </div>

      <div v-else-if="returns.length === 0" class="state-card empty-state">
        <div class="state-icon">↩️</div>
        <h3>还没有退货记录</h3>
        <p>在订单详情中可对已发货或已完成的商品申请退货退款</p>
        <el-button type="primary" round @click="selectSection('mall')">查看商城订单</el-button>
      </div>

      <template v-else>
        <div v-loading="returnLoading" class="order-list">
          <article v-for="item in returns" :key="item.id" class="fm-card redemption-order-card return-card">
            <header class="order-head">
              <div class="order-head-left">
                <span class="order-no">售后单 {{ item.returnNo }}</span>
                <span class="order-time">申请时间：{{ formatDateTime(item.createdAt) }}</span>
              </div>
              <div class="return-head-tags">
                <span class="return-type-tag">{{ returnTypeLabel(item.returnType) }}</span>
                <span class="status-pill" :class="returnStatusClass(item.status)">
                  {{ returnStatusLabel(item.status) }}
                </span>
              </div>
            </header>

            <div class="redemption-order-body">
              <div class="return-product-thumb">
                <ProductImage :src="item.imageUrl" :alt="item.productName" />
              </div>
              <div class="redemption-order-info">
                <strong>{{ item.productName }}</strong>
                <span v-if="item.skuName && item.skuName !== '默认规格'" class="redemption-order-note">
                  规格：{{ item.skuName }}
                </span>
                <span class="redemption-order-note">
                  {{ item.shopName }} · 订单 {{ item.orderNo }} · 申请 {{ item.quantity }} / {{ item.orderQuantity }} 件
                </span>
                <span class="redemption-order-note">
                  {{ item.returnType === 'REFUND_ONLY' ? '退款原因' : '退货原因' }}：{{ item.reason }}
                </span>
                <span v-if="item.description" class="redemption-order-note">补充说明：{{ item.description }}</span>
                <span v-if="item.rejectReason" class="redemption-order-note return-reject-reason">
                  拒绝原因：{{ item.rejectReason }}
                </span>
                <span
                  v-if="item.returnAddress && item.returnType !== 'REFUND_ONLY' && (item.status === 'APPROVED' || item.status === 'RETURNING')"
                  class="redemption-order-note return-address-note"
                >
                  退货寄回地址：{{ item.returnAddress }}
                </span>
                <span
                  v-if="item.returnLogisticsCompany || item.returnLogisticsNo"
                  class="redemption-order-note"
                >
                  退货物流：{{ item.returnLogisticsCompany }} {{ item.returnLogisticsNo }}
                  <template v-if="item.returnedAt">（{{ formatDateTime(item.returnedAt) }}）</template>
                </span>
                <span v-if="item.status === 'COMPLETED' && item.completedAt" class="redemption-order-note">
                  退款完成时间：{{ formatDateTime(item.completedAt) }}
                </span>
                <span v-if="item.status === 'CANCELLED' && item.autoClosed" class="redemption-order-note">
                  系统已超时自动关闭
                </span>
                <div v-if="item.evidenceImages && item.evidenceImages.length > 0" class="return-evidence-row">
                  <span class="return-evidence-label">凭证图片：</span>
                  <div class="return-evidence-thumbs">
                    <el-image
                      v-for="url in item.evidenceImages"
                      :key="url"
                      :src="url"
                      :preview-src-list="item.evidenceImages"
                      fit="cover"
                      class="return-evidence-thumb"
                    />
                  </div>
                </div>
              </div>
              <div class="redemption-order-cost">退 {{ formatMoney(item.refundAmount) }}</div>
            </div>

            <footer class="order-foot">
              <div class="order-total">
                退款金额 <strong>{{ formatMoney(item.refundAmount) }}</strong>
                <span v-if="item.status === 'COMPLETED'" class="return-done-note">
                  · 已原路退回（模拟退款）
                </span>
              </div>
              <div class="order-actions">
                <el-button
                  v-if="item.status === 'PENDING_REVIEW' || item.status === 'APPROVED'"
                  round
                  size="small"
                  :loading="returnActingId === item.id"
                  :disabled="returnActingId !== null"
                  @click="handleCancelReturn(item)"
                >
                  撤销申请
                </el-button>
                <el-button
                  v-if="item.status === 'APPROVED'"
                  type="primary"
                  round
                  size="small"
                  :disabled="returnActingId !== null"
                  @click="openShipDialog(item)"
                >
                  填写退货物流
                </el-button>
                <span v-if="item.status === 'PENDING_REVIEW'" class="waiting-text">等待卖家审核</span>
                <span v-if="item.status === 'RETURNING'" class="waiting-text">等待卖家确认收货退款</span>
                <el-button round size="small" @click="openReturnDetail(item)">查看详情</el-button>
                <el-button round size="small" @click="goDetail(item.orderId)">查看订单</el-button>
              </div>
            </footer>
          </article>
        </div>

        <div v-if="returnTotal > PAGE_SIZE" class="pagination-wrap">
          <el-pagination
            background
            layout="prev, pager, next"
            :total="returnTotal"
            :page-size="PAGE_SIZE"
            :current-page="returnPage"
            @current-change="handleReturnPageChange"
          />
        </div>
      </template>
    </template>

    <el-dialog v-model="shipDialogVisible" title="填写退货物流" width="440px">
      <template v-if="shipTarget">
        <p class="return-ship-tip">
          退货单 {{ shipTarget.returnNo }} · {{ shipTarget.productName }} × {{ shipTarget.quantity }}
        </p>
        <el-form label-position="top">
          <el-form-item label="物流公司">
            <el-select v-model="shipForm.logisticsCompany" filterable allow-create style="width: 100%">
              <el-option v-for="company in shipCompanyOptions" :key="company" :label="company" :value="company" />
            </el-select>
          </el-form-item>
          <el-form-item label="物流单号">
            <el-input v-model="shipForm.logisticsNo" maxlength="100" placeholder="请输入退货物流单号" />
          </el-form-item>
        </el-form>
      </template>
      <template #footer>
        <el-button round :disabled="shipSubmitting" @click="shipDialogVisible = false">取消</el-button>
        <el-button type="primary" round :loading="shipSubmitting" @click="submitShipReturn">提交</el-button>
      </template>
    </el-dialog>

    <el-drawer v-model="returnDetailVisible" title="售后详情" size="520px">
      <div v-if="returnDetail" class="return-detail-drawer">
        <div class="return-detail-card">
          <div class="return-detail-head">
            <div>
              <strong>{{ returnDetail.productName }}</strong>
              <span>售后单 {{ returnDetail.returnNo }}</span>
            </div>
            <strong class="return-detail-amount">{{ formatMoney(returnDetail.refundAmount) }}</strong>
          </div>
          <div class="return-detail-meta">
            <span>{{ returnTypeLabel(returnDetail.returnType) }} · {{ returnDetail.quantity }} 件</span>
            <span>{{ returnDetail.shopName }} · 订单 {{ returnDetail.orderNo }}</span>
            <span v-if="returnDetail.skuName && returnDetail.skuName !== '默认规格'">规格：{{ returnDetail.skuName }}</span>
            <span>原因：{{ returnDetail.reason }}</span>
            <span v-if="returnDetail.description">说明：{{ returnDetail.description }}</span>
            <span v-if="returnDetail.returnAddress && returnDetail.returnType !== 'REFUND_ONLY'" class="return-address-note">
              退货地址：{{ returnDetail.returnAddress }}
            </span>
            <span v-if="returnDetail.returnLogisticsCompany || returnDetail.returnLogisticsNo">
              退货物流：{{ returnDetail.returnLogisticsCompany }} {{ returnDetail.returnLogisticsNo }}
            </span>
            <span v-if="returnDetail.rejectReason" class="return-reject-reason">
              拒绝原因：{{ returnDetail.rejectReason }}
            </span>
          </div>
          <div v-if="returnDetail.evidenceImages && returnDetail.evidenceImages.length > 0" class="return-evidence-row">
            <span class="return-evidence-label">凭证图片：</span>
            <div class="return-evidence-thumbs">
              <el-image
                v-for="url in returnDetail.evidenceImages"
                :key="url"
                :src="url"
                :preview-src-list="returnDetail.evidenceImages"
                fit="cover"
                class="return-evidence-thumb"
              />
            </div>
          </div>
        </div>

        <div class="return-detail-card">
          <h4>处理进度</h4>
          <el-timeline>
            <el-timeline-item
              v-for="step in returnTimeline(returnDetail)"
              :key="step.label + step.time"
              :timestamp="formatDateTime(step.time)"
              placement="top"
              type="primary"
            >
              <strong>{{ step.label }}</strong>
              <p v-if="step.desc" class="timeline-desc">{{ step.desc }}</p>
            </el-timeline-item>
          </el-timeline>
        </div>
      </div>
    </el-drawer>

    <ReviewDialog
      v-model="reviewVisible"
      :order-id="reviewOrderId"
      :item="reviewItem"
      @submitted="handleReviewed"
    />
  </div>
</template>

<style scoped>
.orders-view {
  padding-top: 24px;
}

.order-section-tabs {
  display: inline-flex;
  gap: 4px;
  padding: 4px;
  margin-bottom: 18px;
  border: 1px solid #f4e4d8;
  border-radius: 999px;
  background: #fffaf7;
}

.order-section-tab {
  padding: 7px 20px;
  border: none;
  border-radius: 999px;
  background: transparent;
  color: #8a7f78;
  font-family: inherit;
  font-size: 13px;
  font-weight: 600;
  cursor: pointer;
  transition: all 0.16s ease;
}

.order-section-tab:hover {
  color: #d9531e;
}

.order-section-tab.active {
  background: linear-gradient(135deg, #ff7a2f, #f4511e);
  color: #fff;
  box-shadow: 0 4px 10px rgba(230, 80, 30, 0.24);
}

.return-filter-row {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 10px;
  margin-bottom: 16px;
}

.return-product-thumb {
  flex: 0 0 56px;
  width: 56px;
  height: 56px;
  display: grid;
  place-items: center;
  border-radius: 14px;
  overflow: hidden;
  background: #fff5ee;
  font-size: 24px;
}

.return-reject-reason {
  color: #c2410c;
}

.return-done-note {
  color: #2e8b57;
  font-size: 12px;
}

.return-ship-tip {
  margin: 0 0 12px;
  color: #6f645d;
  font-size: 13px;
  line-height: 1.6;
}

.refund-tag-list {
  background: #fff1e8;
  color: #c2410c;
}

.order-tabs {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin-bottom: 18px;
}

.order-tab {
  padding: 7px 18px;
  border: 1px solid #eedfd5;
  border-radius: 999px;
  background: #fff;
  color: #6f645d;
  font-size: 14px;
  cursor: pointer;
  transition: all 0.18s ease;
}

.order-tab:hover {
  border-color: #f4511e;
  color: #f4511e;
}

.order-tab.active {
  border-color: #f4511e;
  background: linear-gradient(135deg, #ff6a2b, #f4511e);
  color: #fff;
  box-shadow: 0 4px 12px rgba(244, 81, 30, 0.25);
}

.order-list {
  display: flex;
  flex-direction: column;
  gap: 16px;
  min-height: 80px;
}

.order-card {
  overflow: hidden;
}

.order-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 8px;
  padding: 14px 20px;
  background: #fffaf7;
  border-bottom: 1px solid #f3e9e2;
}

.order-head-left {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 14px;
}

.order-no {
  color: #3a302b;
  font-size: 14px;
  font-weight: 700;
  letter-spacing: 0.2px;
}

.order-time {
  color: #9a8f88;
  font-size: 13px;
}

.order-suborders {
  display: flex;
  flex-direction: column;
}

.order-suborder + .order-suborder {
  border-top: 1px dashed #f0e2d8;
}

.order-suborder-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 8px;
  padding: 10px 20px 0;
}

.order-suborder-shop {
  display: flex;
  align-items: baseline;
  flex-wrap: wrap;
  gap: 8px;
  color: #3a302b;
  font-size: 13px;
}

.order-sub-no {
  color: #9a8f88;
  font-size: 12px;
}

.order-suborder-side {
  display: flex;
  align-items: center;
  gap: 8px;
}

.sub-status-pill {
  padding: 2px 9px;
  border-radius: 999px;
  font-size: 12px;
  font-weight: 700;
}

.order-suborder-meta {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 4px 14px;
  padding: 0 20px 6px;
  color: #9a8f88;
  font-size: 12px;
}

.order-sub-logistics {
  color: #3a302b;
  font-weight: 600;
  word-break: break-all;
}

.order-suborder-foot {
  display: flex;
  align-items: center;
  justify-content: flex-end;
  flex-wrap: wrap;
  gap: 10px;
  padding: 0 20px 10px;
  color: #6f645d;
  font-size: 13px;
}

.order-suborder-foot strong {
  color: #3a302b;
}

.order-suborder-discount {
  color: #e24a17;
  font-weight: 600;
}

.order-items {
  padding: 4px 20px;
}

.order-coupon-list {
  display: flex;
  flex-wrap: wrap;
  gap: 6px 8px;
  padding: 0 20px 12px;
}

.order-coupon-item {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  max-width: 100%;
  padding: 3px 9px;
  border-radius: 999px;
  background: #fff4ee;
  color: #b84b1e;
  font-size: 12px;
  line-height: 1.5;
  word-break: break-all;
}

.order-coupon-item strong {
  color: #e24a17;
  font-weight: 700;
}

.order-item {
  display: flex;
  align-items: center;
  gap: 14px;
  padding: 14px 0;
  border-bottom: 1px solid #f6f0ec;
}

.order-item:last-child {
  border-bottom: none;
}

.order-thumb {
  flex: 0 0 64px;
  width: 64px;
  height: 64px;
  border-radius: 12px;
  overflow: hidden;
}

.order-item-info {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 5px;
}

.order-item-name {
  color: #2c2320;
  font-size: 15px;
  font-weight: 600;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.order-item-name:hover {
  color: #f4511e;
}

.order-item-sku {
  color: #c2410c;
  font-size: 12px;
  line-height: 1.5;
  word-break: break-word;
}

.order-item-meta {
  color: #9a8f88;
  font-size: 13px;
}

.order-item-side {
  flex: 0 0 auto;
  display: flex;
  flex-direction: column;
  align-items: flex-end;
  gap: 6px;
}

.order-item-subtotal {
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

.order-foot {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 12px;
  padding: 14px 20px;
  border-top: 1px solid #f3e9e2;
  background: #fffdfb;
}

.order-total {
  color: #6f645d;
  font-size: 14px;
}

.order-total strong {
  color: #f4511e;
  font-size: 20px;
  font-weight: 800;
  margin-left: 4px;
}

.order-actions {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
}

.order-actions .el-button + .el-button {
  margin-left: 0;
}

.waiting-text {
  color: #9a8f88;
  font-size: 13px;
}

.redemption-order-status {
  padding: 2px 9px;
  border-radius: 999px;
  background: #f5f0ec;
  color: #8a7f78;
  font-size: 11px;
  font-weight: 700;
}

.redemption-order-status.is-completed {
  background: #eef8f1;
  color: #2e8b57;
}

.redemption-order-status.is-pending_shipment {
  background: #fff4e5;
  color: #c1693c;
}

.redemption-order-status.is-shipped {
  background: #eef4ff;
  color: #3f6fd8;
}

.redemption-order-body {
  display: flex;
  align-items: flex-start;
  gap: 14px;
  padding: 16px 20px;
}

.redemption-order-icon {
  flex: 0 0 56px;
  display: grid;
  place-items: center;
  width: 56px;
  height: 56px;
  border-radius: 14px;
  background: #fff5ee;
  font-size: 26px;
}

.redemption-order-info {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 5px;
}

.redemption-order-info strong {
  color: #2c2320;
  font-size: 15px;
  line-height: 1.45;
  word-break: break-word;
}

.redemption-order-note {
  color: #8a7f78;
  font-size: 12.5px;
  line-height: 1.55;
  word-break: break-word;
}

.redemption-order-cost {
  flex: 0 0 auto;
  color: #e24a17;
  font-size: 15px;
  font-weight: 800;
  white-space: nowrap;
}

@media (max-width: 640px) {
  .order-head,
  .order-items,
  .order-foot,
  .order-suborder-head,
  .order-suborder-foot,
  .redemption-order-body {
    padding-left: 14px;
    padding-right: 14px;
  }

  .redemption-order-body {
    flex-wrap: wrap;
  }

  .order-foot {
    align-items: flex-start;
    flex-direction: column;
  }

  .order-thumb {
    flex-basis: 54px;
    width: 54px;
    height: 54px;
  }
}

.return-head-tags {
  display: inline-flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px;
}

.return-type-tag {
  padding: 2px 8px;
  border-radius: 999px;
  background: #fff4ee;
  color: #b84b1e;
  font-size: 11.5px;
  line-height: 1.5;
  font-weight: 600;
}

.return-address-note {
  color: #b45309;
}

.return-evidence-row {
  display: flex;
  align-items: flex-start;
  flex-wrap: wrap;
  gap: 6px;
  margin-top: 2px;
}

.return-evidence-label {
  color: #9a8f88;
  font-size: 12px;
  line-height: 44px;
}

.return-evidence-thumbs {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}

.return-evidence-thumb {
  width: 44px;
  height: 44px;
  border-radius: 8px;
  overflow: hidden;
  background: #fff5ee;
}

.return-detail-drawer {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.return-detail-card {
  padding: 14px 16px;
  border-radius: 12px;
  background: #faf7f4;
}

.return-detail-card h4 {
  margin: 0 0 12px;
  font-size: 14px;
  color: #3a302b;
}

.return-detail-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 10px;
}

.return-detail-head > div {
  display: flex;
  flex-direction: column;
  gap: 3px;
  min-width: 0;
}

.return-detail-head strong {
  color: #3a302b;
  font-size: 14px;
  word-break: break-word;
}

.return-detail-head span {
  color: #9a8f88;
  font-size: 12px;
  word-break: break-all;
}

.return-detail-amount {
  color: #e24a17 !important;
  font-size: 16px !important;
  white-space: nowrap;
}

.return-detail-meta {
  display: flex;
  flex-direction: column;
  gap: 5px;
  color: #6f645d;
  font-size: 12.5px;
  line-height: 1.6;
  word-break: break-word;
}

.timeline-desc {
  margin: 4px 0 0;
  color: #8a7f78;
  font-size: 12px;
  line-height: 1.6;
}

@media (max-width: 640px) {
  .return-head-tags {
    align-items: flex-end;
  }

  .return-detail-head {
    flex-direction: column;
  }
}
</style>
