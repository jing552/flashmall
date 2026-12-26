<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { ApiError, getErrorMessage } from '../api/http'
import { cancelOrderApi, confirmOrderApi, listOrdersApi, payOrderApi } from '../api/order'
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
} from '../utils/format'
import type { OrderItemView, OrderView } from '../types'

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

function handlePageChange(page: number) {
  if (page === currentPage.value) return
  void router.push({ name: 'orders', query: buildQuery(activeStatus.value, page) })
  window.scrollTo({ top: 0, behavior: 'smooth' })
}

function orderTotalQuantity(order: OrderView): number {
  return order.items.reduce((sum, item) => sum + item.quantity, 0)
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

async function handleConfirm(order: OrderView) {
  if (actingKey.value) return
  const ok = await confirmDialog(
    '确认已收到商品吗？确认后订单将完成。',
    '确认收货',
    'info',
  )
  if (!ok) return
  actingKey.value = `confirm-${order.id}`
  try {
    await confirmOrderApi(order.id)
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
        <p>查看订单状态，完成支付、确认收货与商品评价</p>
      </div>
    </div>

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
            <span class="status-pill" :class="orderStatusClass(order.status)">
              {{ orderStatusLabel(order.status) }}
            </span>
          </header>

          <div class="order-items">
            <div v-for="item in order.items" :key="item.id" class="order-item">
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
                <template v-if="order.status === 'COMPLETED'">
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
              <el-button
                v-else-if="order.status === 'SHIPPED'"
                type="primary"
                round
                size="small"
                :loading="actingKey === `confirm-${order.id}`"
                :disabled="actingKey !== ''"
                @click="handleConfirm(order)"
              >
                确认收货
              </el-button>
              <span v-else-if="order.status === 'PAID'" class="waiting-text">商家备货中，请耐心等待发货</span>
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

@media (max-width: 640px) {
  .order-head,
  .order-items,
  .order-foot {
    padding-left: 14px;
    padding-right: 14px;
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
</style>
