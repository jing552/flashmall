<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage } from 'element-plus'
import { adminGetOrderApi, adminListOrdersApi, adminShipOrderApi } from '../../api/admin'
import { ApiError, getErrorMessage } from '../../api/http'
import ProductImage from '../../components/ProductImage.vue'
import { confirmDialog } from '../../utils/dialog'
import {
  formatDateTime,
  formatMoney,
  ORDER_STATUS_OPTIONS,
  orderStatusClass,
  orderStatusLabel,
} from '../../utils/format'
import type { OrderView } from '../../types'

const PAGE_SIZE = 10
const route = useRoute()
const initialStatus =
  typeof route.query.status === 'string' &&
  ORDER_STATUS_OPTIONS.some((option) => option.value === route.query.status)
    ? route.query.status
    : ''

const filters = reactive({
  status: initialStatus,
  keyword: '',
})
const applied = reactive({
  status: initialStatus,
  keyword: '',
})

const orders = ref<OrderView[]>([])
const total = ref(0)
const page = ref(1)
const loading = ref(false)
const loaded = ref(false)
const errorMessage = ref('')
const shippingId = ref<number | null>(null)

const detailVisible = ref(false)
const detailLoading = ref(false)
const detailOrder = ref<OrderView | null>(null)
const detailError = ref('')

let requestSeq = 0

async function loadOrders() {
  const seq = ++requestSeq
  if (orders.value.length === 0) loaded.value = false
  loading.value = true
  errorMessage.value = ''
  try {
    const result = await adminListOrdersApi({
      page: page.value,
      size: PAGE_SIZE,
      ...(applied.status ? { status: applied.status } : {}),
      ...(applied.keyword ? { keyword: applied.keyword } : {}),
    })
    if (seq !== requestSeq) return
    orders.value = result.records
    total.value = result.total
    loaded.value = true
    if (result.records.length === 0 && result.total > 0 && page.value > 1) {
      page.value = Math.max(1, Math.ceil(result.total / PAGE_SIZE))
      void loadOrders()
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

onMounted(() => {
  void loadOrders()
})

function handleSearch() {
  applied.status = filters.status ?? ''
  applied.keyword = filters.keyword.trim()
  page.value = 1
  void loadOrders()
}

function handleReset() {
  filters.status = ''
  filters.keyword = ''
  applied.status = ''
  applied.keyword = ''
  page.value = 1
  void loadOrders()
}

function handlePageChange(nextPage: number) {
  page.value = nextPage
  void loadOrders()
}

async function handleShip(order: OrderView) {
  if (shippingId.value !== null) return
  const ok = await confirmDialog(
    `确认为订单 ${order.orderNo} 发货吗？发货后用户即可确认收货。`,
    '订单发货',
    'info',
  )
  if (!ok) return
  shippingId.value = order.id
  try {
    await adminShipOrderApi(order.id)
    ElMessage.success('发货成功')
    await loadOrders()
    if (detailVisible.value && detailOrder.value?.id === order.id) {
      await loadDetail(order.id)
    }
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '发货失败'))
    if (error instanceof ApiError && error.status === 409) {
      await loadOrders()
      if (detailVisible.value && detailOrder.value?.id === order.id) {
        await loadDetail(order.id)
      }
    }
  } finally {
    shippingId.value = null
  }
}

async function loadDetail(id: number) {
  detailLoading.value = true
  detailError.value = ''
  try {
    detailOrder.value = await adminGetOrderApi(id)
  } catch (error) {
    detailError.value = getErrorMessage(error, '订单详情加载失败，请稍后重试')
  } finally {
    detailLoading.value = false
  }
}

function openDetail(order: OrderView) {
  detailOrder.value = order
  detailError.value = ''
  detailVisible.value = true
  void loadDetail(order.id)
}

function retryDetail() {
  if (detailOrder.value) {
    void loadDetail(detailOrder.value.id)
  }
}
</script>

<template>
  <div class="admin-page">
    <div class="admin-page-head">
      <div>
        <h2>订单管理</h2>
        <p>查询全部订单、查看订单详情，并为已支付订单发货</p>
      </div>
    </div>

    <div class="fm-card admin-filter-card">
      <el-form :inline="true" class="filter-form" @submit.prevent>
        <el-form-item label="订单状态">
          <el-select v-model="filters.status" placeholder="全部状态" clearable style="width: 150px">
            <el-option
              v-for="option in ORDER_STATUS_OPTIONS"
              :key="option.value"
              :label="option.label"
              :value="option.value"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="订单号">
          <el-input
            v-model="filters.keyword"
            placeholder="输入订单号关键字"
            clearable
            style="width: 220px"
            @keyup.enter="handleSearch"
          />
        </el-form-item>
        <el-form-item>
          <el-button type="primary" @click="handleSearch">查询</el-button>
          <el-button @click="handleReset">重置</el-button>
        </el-form-item>
      </el-form>
    </div>

    <div v-if="errorMessage" class="state-card error-state compact">
      <div class="state-icon">⚠️</div>
      <h3>订单加载失败</h3>
      <p>{{ errorMessage }}</p>
      <el-button type="primary" round @click="loadOrders">重新加载</el-button>
    </div>

    <div v-else class="fm-card admin-table-card">
      <div v-if="loading && !loaded" class="table-loading">
        <el-skeleton animated :rows="6" />
      </div>
      <template v-else>
        <div class="table-scroll">
          <el-table v-loading="loading" :data="orders" empty-text="暂无订单数据" style="width: 100%">
            <el-table-column label="订单号" min-width="200">
              <template #default="{ row }">
                <span class="order-no-text">{{ row.orderNo }}</span>
              </template>
            </el-table-column>
            <el-table-column label="用户" min-width="130">
              <template #default="{ row }">{{ row.username || '—' }}</template>
            </el-table-column>
            <el-table-column label="金额" width="115" align="right">
              <template #default="{ row }">
                <span class="price-text">{{ formatMoney(row.totalAmount) }}</span>
              </template>
            </el-table-column>
            <el-table-column label="状态" width="105" align="center">
              <template #default="{ row }">
                <span class="status-pill" :class="orderStatusClass(row.status)">
                  {{ orderStatusLabel(row.status) }}
                </span>
              </template>
            </el-table-column>
            <el-table-column label="下单时间" min-width="170">
              <template #default="{ row }">{{ formatDateTime(row.createdAt) }}</template>
            </el-table-column>
            <el-table-column label="操作" width="180" fixed="right">
              <template #default="{ row }">
                <el-button link type="primary" @click="openDetail(row as OrderView)">查看详情</el-button>
                <el-button
                  v-if="row.status === 'PAID'"
                  type="primary"
                  size="small"
                  round
                  :loading="shippingId === row.id"
                  :disabled="shippingId !== null"
                  @click="handleShip(row as OrderView)"
                >
                  发货
                </el-button>
              </template>
            </el-table-column>
          </el-table>
        </div>

        <div v-if="total > 0" class="admin-pagination">
          <span class="muted">共 {{ total }} 条订单</span>
          <el-pagination
            background
            layout="prev, pager, next"
            :total="total"
            :page-size="PAGE_SIZE"
            :current-page="page"
            @current-change="handlePageChange"
          />
        </div>
      </template>
    </div>

    <el-drawer v-model="detailVisible" title="订单详情" size="520px">
      <div v-if="detailLoading" class="drawer-state">
        <el-skeleton animated :rows="7" />
      </div>
      <div v-else-if="detailError" class="state-card error-state compact">
        <p>{{ detailError }}</p>
        <el-button type="primary" round @click="retryDetail">重试</el-button>
      </div>
      <div v-else-if="detailOrder" class="drawer-detail">
        <div class="drawer-block">
          <div class="drawer-row">
            <span>订单号</span>
            <strong>{{ detailOrder.orderNo }}</strong>
          </div>
          <div class="drawer-row">
            <span>订单状态</span>
            <span class="status-pill" :class="orderStatusClass(detailOrder.status)">
              {{ orderStatusLabel(detailOrder.status) }}
            </span>
          </div>
          <div class="drawer-row">
            <span>下单用户</span>
            <span>{{ detailOrder.username || '—' }}</span>
          </div>
          <div class="drawer-row">
            <span>订单金额</span>
            <strong class="price-text">{{ formatMoney(detailOrder.totalAmount) }}</strong>
          </div>
          <div class="drawer-row">
            <span>下单时间</span>
            <span>{{ formatDateTime(detailOrder.createdAt) }}</span>
          </div>
          <div v-if="detailOrder.paidAt" class="drawer-row">
            <span>支付时间</span>
            <span>{{ formatDateTime(detailOrder.paidAt) }}</span>
          </div>
          <div v-if="detailOrder.shippedAt" class="drawer-row">
            <span>发货时间</span>
            <span>{{ formatDateTime(detailOrder.shippedAt) }}</span>
          </div>
          <div v-if="detailOrder.completedAt" class="drawer-row">
            <span>完成时间</span>
            <span>{{ formatDateTime(detailOrder.completedAt) }}</span>
          </div>
          <div v-if="detailOrder.cancelledAt" class="drawer-row">
            <span>取消时间</span>
            <span>{{ formatDateTime(detailOrder.cancelledAt) }}</span>
          </div>
          <div v-if="detailOrder.cancelReason" class="drawer-row">
            <span>取消原因</span>
            <span>{{ detailOrder.cancelReason }}</span>
          </div>
        </div>

        <div class="drawer-block">
          <h4>收货信息</h4>
          <div class="drawer-row">
            <span>收货人</span>
            <span>{{ detailOrder.receiverName }}</span>
          </div>
          <div class="drawer-row">
            <span>联系电话</span>
            <span>{{ detailOrder.receiverPhone }}</span>
          </div>
          <div class="drawer-row">
            <span>收货地址</span>
            <span>{{ detailOrder.receiverAddress }}</span>
          </div>
        </div>

        <div class="drawer-block">
          <h4>商品明细</h4>
          <div v-for="item in detailOrder.items" :key="item.id" class="drawer-item">
            <div class="drawer-item-thumb">
              <ProductImage :src="item.imageUrl" :alt="item.productName" />
            </div>
            <div class="drawer-item-info">
              <strong>{{ item.productName }}</strong>
              <span>{{ formatMoney(item.unitPrice) }} × {{ item.quantity }}</span>
            </div>
            <span class="drawer-item-subtotal">{{ formatMoney(item.subtotal) }}</span>
          </div>
        </div>

        <div v-if="detailOrder.status === 'PAID'" class="drawer-actions">
          <el-button
            type="primary"
            round
            :loading="shippingId === detailOrder.id"
            :disabled="shippingId !== null"
            @click="handleShip(detailOrder)"
          >
            确认发货
          </el-button>
        </div>
      </div>
    </el-drawer>
  </div>
</template>

<style scoped>
.order-no-text {
  font-family: 'Consolas', 'Courier New', monospace;
  font-size: 13px;
  color: #3a302b;
  font-weight: 600;
}

.price-text {
  color: #f4511e;
  font-weight: 700;
}

.drawer-detail {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.drawer-block {
  padding: 14px 16px;
  border-radius: 12px;
  background: #faf7f4;
}

.drawer-block h4 {
  margin: 0 0 10px;
  font-size: 14px;
  color: #3a302b;
}

.drawer-row {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 16px;
  padding: 6px 0;
  font-size: 13px;
  line-height: 1.6;
}

.drawer-row > span:first-child {
  flex: 0 0 70px;
  color: #9a8f88;
}

.drawer-row > :last-child {
  flex: 1;
  text-align: right;
  color: #3a302b;
  word-break: break-word;
}

.drawer-item {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 8px 0;
  border-bottom: 1px solid #f1e8e2;
}

.drawer-item:last-child {
  border-bottom: none;
}

.drawer-item-thumb {
  flex: 0 0 46px;
  width: 46px;
  height: 46px;
  border-radius: 8px;
  overflow: hidden;
}

.drawer-item-info {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.drawer-item-info strong {
  font-size: 13px;
  color: #3a302b;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.drawer-item-info span {
  font-size: 12px;
  color: #9a8f88;
}

.drawer-item-subtotal {
  font-size: 13px;
  font-weight: 700;
  color: #3a302b;
}

.drawer-actions {
  display: flex;
  justify-content: flex-end;
}
</style>
