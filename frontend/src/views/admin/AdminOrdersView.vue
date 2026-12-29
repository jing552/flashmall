<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { useRoute } from 'vue-router'
import { adminGetOrderApi, adminListOrdersApi } from '../../api/admin'
import { getErrorMessage } from '../../api/http'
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
        <p>查询全部订单与各店铺发货进度；商城订单由卖家发货，平台仅管理积分兑换奖品发货</p>
      </div>
    </div>

    <div class="admin-readonly-notice">
      <span>ℹ️</span>
      <span>本页为只读视图：普通订单由各店铺卖家独立发货，买家按店铺确认收货；管理员仅需在「积分管理 → 兑换记录」中处理积分兑换奖品的发货。</span>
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
            <el-table-column label="金额" width="130" align="right">
              <template #default="{ row }">
                <div class="order-info-cell align-right">
                  <span class="price-text">{{ formatMoney(row.totalAmount) }}</span>
                  <span v-if="Number(row.refundedAmount ?? 0) > 0" class="refund-note">
                    已退 {{ formatMoney(row.refundedAmount) }}
                  </span>
                </div>
              </template>
            </el-table-column>
            <el-table-column label="店铺发货进度" min-width="210">
              <template #default="{ row }">
                <div class="suborder-summary">
                  <span v-for="sub in row.subOrders" :key="sub.id" class="suborder-chip">
                    {{ sub.shopName }} · {{ orderStatusLabel(sub.status) }}
                  </span>
                  <span v-if="!row.subOrders?.length" class="muted">—</span>
                </div>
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
            <el-table-column label="操作" width="110" fixed="right">
              <template #default="{ row }">
                <el-button link type="primary" @click="openDetail(row as OrderView)">查看详情</el-button>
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
          <div v-if="Number(detailOrder.refundedAmount ?? 0) > 0" class="drawer-row">
            <span>已退款</span>
            <strong class="refund-note">{{ formatMoney(detailOrder.refundedAmount) }}</strong>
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
          <h4>店铺发货单</h4>
          <div v-for="sub in detailOrder.subOrders" :key="sub.id" class="drawer-suborder">
            <div class="drawer-suborder-head">
              <strong>{{ sub.shopName }}</strong>
              <span class="status-pill" :class="orderStatusClass(sub.status)">
                {{ orderStatusLabel(sub.status) }}
              </span>
            </div>
            <div class="drawer-suborder-meta">
              <span>发货单 {{ sub.subOrderNo }}</span>
              <span>本店实收 {{ formatMoney(sub.totalAmount) }}</span>
              <span v-if="Number(sub.refundedAmount ?? 0) > 0" class="refund-note">
                已退款 {{ formatMoney(sub.refundedAmount) }}
              </span>
              <span v-if="sub.shippedAt">发货 {{ formatDateTime(sub.shippedAt) }}</span>
              <span v-if="sub.logisticsCompany || sub.logisticsNo">
                物流 {{ sub.logisticsCompany }} {{ sub.logisticsNo }}
              </span>
              <span v-if="sub.completedAt">完成 {{ formatDateTime(sub.completedAt) }}</span>
            </div>
            <div v-for="item in sub.items" :key="item.id" class="drawer-suborder-item">
              <span>
                {{ item.productName }} × {{ item.quantity }}
                <template v-if="Number(item.refundedQuantity ?? 0) > 0">（已退 {{ item.refundedQuantity }} 件）</template>
              </span>
              <strong>{{ formatMoney(item.subtotal) }}</strong>
            </div>
          </div>
          <p v-if="!detailOrder.subOrders?.length" class="muted">暂无发货单信息</p>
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

.refund-note {
  color: #c2410c;
  font-size: 11.5px;
  font-weight: 600;
}

.order-info-cell {
  display: flex;
  flex-direction: column;
  gap: 3px;
}

.order-info-cell.align-right {
  align-items: flex-end;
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

.admin-readonly-notice {
  display: flex;
  align-items: flex-start;
  gap: 8px;
  padding: 10px 14px;
  margin-bottom: 16px;
  border-radius: 12px;
  background: #fff8f2;
  border: 1px solid #f5e3d6;
  color: #8a6a55;
  font-size: 12.5px;
  line-height: 1.6;
}

.suborder-summary {
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.suborder-chip {
  display: inline-block;
  width: fit-content;
  max-width: 100%;
  padding: 2px 8px;
  border-radius: 999px;
  background: #fff4ee;
  color: #b84b1e;
  font-size: 11.5px;
  line-height: 1.5;
  word-break: break-word;
}

.drawer-suborder {
  padding: 8px 0;
  border-bottom: 1px solid #f1e8e2;
}

.drawer-suborder:last-child {
  border-bottom: none;
}

.drawer-suborder-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  font-size: 13px;
  color: #3a302b;
}

.drawer-suborder-meta {
  display: flex;
  flex-wrap: wrap;
  gap: 4px 12px;
  margin: 6px 0;
  color: #9a8f88;
  font-size: 11.5px;
}

.drawer-suborder-item {
  display: flex;
  justify-content: space-between;
  gap: 10px;
  padding: 3px 0;
  color: #5f544e;
  font-size: 12px;
}

.drawer-suborder-item strong {
  color: #3a302b;
}
</style>
