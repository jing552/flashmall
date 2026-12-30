<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { ElMessage, type FormInstance, type FormRules } from 'element-plus'
import { ApiError, getErrorMessage } from '../../api/http'
import {
  sellerExportOrdersApi,
  sellerListOrdersApi,
  sellerOrderStatsApi,
  sellerShipOrderApi,
} from '../../api/seller'
import { formatDateTime, formatMoney, ORDER_STATUS_OPTIONS, orderStatusClass, orderStatusLabel } from '../../utils/format'
import type { SellerOrderStatsView, SellerOrderView } from '../../types'

const PAGE_SIZE = 10
const statusOptions = ORDER_STATUS_OPTIONS
const filterStatus = ref('')
const keyword = ref('')
const appliedStatus = ref('')
const appliedKeyword = ref('')
const orders = ref<SellerOrderView[]>([])
const total = ref(0)
const page = ref(1)
const loading = ref(false)
const loaded = ref(false)
const errorMessage = ref('')
const stats = ref<SellerOrderStatsView | null>(null)
const statsLoading = ref(false)
const statsError = ref('')
const shippingId = ref<number | null>(null)
const exporting = ref(false)
const shipDialogVisible = ref(false)
const shipTarget = ref<SellerOrderView | null>(null)
const shipFormRef = ref<FormInstance>()
const shipForm = reactive({
  logisticsCompany: '',
  logisticsNo: '',
})
const shipRules: FormRules = {
  logisticsCompany: [
    { required: true, message: '请填写物流公司', trigger: 'blur' },
    { max: 100, message: '物流公司不能超过 100 个字符', trigger: 'blur' },
  ],
  logisticsNo: [
    { required: true, message: '请填写物流单号', trigger: 'blur' },
    { max: 100, message: '物流单号不能超过 100 个字符', trigger: 'blur' },
  ],
}
let requestSeq = 0
let statsSeq = 0

function shortTime(value?: string): string {
  return value ? formatDateTime(value).slice(0, 16) : '—'
}

async function loadStats() {
  const seq = ++statsSeq
  statsLoading.value = true
  statsError.value = ''
  try {
    const result = await sellerOrderStatsApi()
    if (seq !== statsSeq) return
    stats.value = result
  } catch (error) {
    if (seq !== statsSeq) return
    statsError.value = getErrorMessage(error, '经营数据加载失败，请稍后重试')
  } finally {
    if (seq === statsSeq) statsLoading.value = false
  }
}

async function loadOrders() {
  const seq = ++requestSeq
  if (orders.value.length === 0) loaded.value = false
  loading.value = true
  errorMessage.value = ''
  try {
    const result = await sellerListOrdersApi({
      page: page.value,
      size: PAGE_SIZE,
      ...(appliedStatus.value ? { status: appliedStatus.value } : {}),
      ...(appliedKeyword.value ? { keyword: appliedKeyword.value } : {}),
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
    errorMessage.value = getErrorMessage(error, '店铺订单加载失败，请稍后重试')
  } finally {
    if (seq === requestSeq) loading.value = false
  }
}

function searchOrders() {
  appliedStatus.value = filterStatus.value
  appliedKeyword.value = keyword.value.trim()
  page.value = 1
  void loadOrders()
}

function resetOrders() {
  filterStatus.value = ''
  keyword.value = ''
  appliedStatus.value = ''
  appliedKeyword.value = ''
  page.value = 1
  void loadOrders()
}

function changePage(nextPage: number) {
  if (nextPage === page.value) return
  page.value = nextPage
  void loadOrders()
}

async function exportOrders() {
  if (exporting.value) return
  exporting.value = true
  try {
    const file = await sellerExportOrdersApi({
      ...(appliedStatus.value ? { status: appliedStatus.value } : {}),
      ...(appliedKeyword.value ? { keyword: appliedKeyword.value } : {}),
    })
    const blob = new Blob(['\uFEFF' + file.content.replace(/^\uFEFF/, '')], {
      type: 'text/csv;charset=utf-8;',
    })
    const url = URL.createObjectURL(blob)
    const link = document.createElement('a')
    link.href = url
    link.download = file.filename || 'seller-orders.csv'
    document.body.appendChild(link)
    link.click()
    link.remove()
    URL.revokeObjectURL(url)
    ElMessage.success('订单已导出')
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '导出订单失败，请稍后重试'))
  } finally {
    exporting.value = false
  }
}

function handleShip(row: SellerOrderView) {
  if (shippingId.value !== null) return
  shipTarget.value = row
  shipForm.logisticsCompany = ''
  shipForm.logisticsNo = ''
  shipDialogVisible.value = true
}

async function submitShip() {
  if (!shipTarget.value || shippingId.value !== null) return
  const valid = await shipFormRef.value?.validate().catch(() => false)
  if (!valid) return
  const target = shipTarget.value
  shippingId.value = target.id
  try {
    await sellerShipOrderApi(target.id, {
      logisticsCompany: shipForm.logisticsCompany.trim(),
      logisticsNo: shipForm.logisticsNo.trim(),
    })
    ElMessage.success('发货成功')
    shipDialogVisible.value = false
    await Promise.all([loadOrders(), loadStats()])
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '发货失败，请稍后重试'))
    if (error instanceof ApiError && error.status === 409) {
      await Promise.all([loadOrders(), loadStats()])
    }
  } finally {
    shippingId.value = null
  }
}

onMounted(() => {
  void loadStats()
  void loadOrders()
})
</script>

<template>
  <div class="admin-page">
    <div class="admin-page-head">
      <div>
        <h2>店铺订单</h2>
        <p>处理本店发货单、查看买家收货信息与销售统计</p>
      </div>
      <div class="head-actions">
        <el-button :loading="exporting" data-testid="seller-orders-export" @click="exportOrders">
          导出订单
        </el-button>
      </div>
    </div>

    <div class="seller-orders-notice">
      <span>ℹ️</span>
      <span>买家支付后由各店铺独立发货，买家按店铺分别确认收货；同一订单包含多个店铺商品时，各店铺只处理自己的发货单与金额。</span>
    </div>

    <div v-if="statsError" class="state-card error-state compact">
      <div class="state-icon">⚠️</div>
      <h3>经营数据加载失败</h3>
      <p>{{ statsError }}</p>
      <el-button type="primary" round @click="loadStats">重新加载</el-button>
    </div>
    <div v-else class="seller-stats-grid" v-loading="statsLoading">
      <div class="fm-card seller-stat-card primary">
        <span>全部发货单</span>
        <strong>{{ stats?.totalOrders ?? 0 }}</strong>
        <small>待支付 {{ stats?.pendingPaymentOrders ?? 0 }} · 已取消 {{ stats?.cancelledOrders ?? 0 }}</small>
      </div>
      <div class="fm-card seller-stat-card">
        <span>待发货订单</span>
        <strong>{{ stats?.pendingShipmentOrders ?? 0 }}</strong>
        <small>买家已支付，等待本店发货</small>
      </div>
      <div class="fm-card seller-stat-card">
        <span>累计销售额</span>
        <strong>{{ formatMoney(stats?.totalSalesAmount ?? 0) }}</strong>
        <small>
          已支付/已发货/已完成发货单净销售额（扣除退款）
          <template v-if="Number(stats?.refundAmount ?? 0) > 0">
            · 退款 {{ formatMoney(stats?.refundAmount) }} · 退款率 {{ Number(stats?.refundRate ?? 0).toFixed(2) }}%
          </template>
        </small>
      </div>
      <div class="fm-card seller-stat-card">
        <span>今日销售额</span>
        <strong>{{ formatMoney(stats?.todaySalesAmount ?? 0) }}</strong>
        <small>按支付时间统计的本店实收金额</small>
      </div>
    </div>

    <div class="fm-card admin-filter-card">
      <el-form :inline="true" class="filter-form" @submit.prevent>
        <el-form-item label="发货状态">
          <el-select v-model="filterStatus" placeholder="全部状态" clearable style="width: 150px">
            <el-option v-for="option in statusOptions" :key="option.value" :label="option.label" :value="option.value" />
          </el-select>
        </el-form-item>
        <el-form-item label="关键字">
          <el-input
            v-model="keyword"
            placeholder="发货单号 / 订单号 / 本店商品名称"
            clearable
            style="width: 240px"
            @keyup.enter="searchOrders"
          />
        </el-form-item>
        <el-form-item>
          <el-button type="primary" @click="searchOrders">查询</el-button>
          <el-button @click="resetOrders">重置</el-button>
        </el-form-item>
      </el-form>
    </div>

    <div v-if="errorMessage" class="state-card error-state compact">
      <div class="state-icon">⚠️</div>
      <h3>店铺订单加载失败</h3>
      <p>{{ errorMessage }}</p>
      <el-button type="primary" round @click="loadOrders">重新加载</el-button>
    </div>
    <div v-else class="fm-card admin-table-card">
      <div v-if="loading && !loaded" class="table-loading">
        <el-skeleton animated :rows="6" />
      </div>
      <template v-else>
        <div class="table-scroll">
          <el-table v-loading="loading" :data="orders" empty-text="暂无本店发货单" style="width: 100%">
            <el-table-column label="发货单信息" width="200">
              <template #default="{ row }">
                <div class="order-info-cell">
                  <strong>{{ row.subOrderNo }}</strong>
                  <span>订单 {{ row.orderNo }}</span>
                  <span>{{ shortTime(row.createdAt) }}</span>
                </div>
              </template>
            </el-table-column>
            <el-table-column label="本店商品" min-width="260">
              <template #default="{ row }">
                <div class="seller-order-products">
                  <div v-for="item in row.items" :key="item.id" class="seller-order-product">
                    <img v-if="item.imageUrl" :src="item.imageUrl" :alt="item.productName" class="seller-product-thumb" />
                    <span v-else class="seller-product-thumb placeholder">📦</span>
                    <div class="seller-product-info">
                      <strong>{{ item.productName }}</strong>
                      <span v-if="item.skuName && item.skuName !== '默认规格'">{{ item.skuName }}</span>
                      <span>{{ formatMoney(item.unitPrice) }} × {{ item.quantity }} = {{ formatMoney(item.subtotal) }}</span>
                      <span v-if="Number(item.refundedQuantity ?? 0) > 0" class="seller-refund-note">
                        已退 {{ item.refundedQuantity }} 件，剩余发货 {{ item.shippableQuantity ?? 0 }} 件
                      </span>
                    </div>
                  </div>
                </div>
              </template>
            </el-table-column>
            <el-table-column label="本店实收" width="125" align="right">
              <template #default="{ row }">
                <div class="order-info-cell">
                  <strong class="own-amount">{{ formatMoney(row.netAmount ?? row.ownAmount) }}</strong>
                  <span>共 {{ row.ownQuantity }} 件</span>
                  <span v-if="Number(row.discountAmount ?? 0) > 0">优惠 {{ formatMoney(row.discountAmount) }}</span>
                  <span v-if="Number(row.refundedAmount ?? 0) > 0" class="seller-refund-note">
                    已退款 {{ formatMoney(row.refundedAmount) }}
                  </span>
                </div>
              </template>
            </el-table-column>
            <el-table-column label="买家收货信息" width="200">
              <template #default="{ row }">
                <div class="receiver-cell">
                  <strong>{{ row.receiverName }} {{ row.receiverPhone }}</strong>
                  <span>{{ row.receiverAddress }}</span>
                </div>
              </template>
            </el-table-column>
            <el-table-column label="状态" width="100" align="center">
              <template #default="{ row }">
                <span class="status-pill" :class="orderStatusClass(row.status)">
                  {{ orderStatusLabel(row.status) }}
                </span>
              </template>
            </el-table-column>
            <el-table-column label="节点时间 / 物流" width="185">
              <template #default="{ row }">
                <div class="order-time-cell">
                  <span v-if="row.paidAt">支付 {{ shortTime(row.paidAt) }}</span>
                  <span v-if="row.shippedAt">发货 {{ shortTime(row.shippedAt) }}</span>
                  <span v-if="row.logisticsCompany || row.logisticsNo" class="logistics-text">
                    {{ row.logisticsCompany }} {{ row.logisticsNo }}
                  </span>
                  <span v-if="row.completedAt">完成 {{ shortTime(row.completedAt) }}</span>
                  <span v-if="!row.paidAt && !row.shippedAt && !row.completedAt" class="muted">—</span>
                </div>
              </template>
            </el-table-column>
            <el-table-column label="操作" width="110" fixed="right" align="center">
              <template #default="{ row }">
                <el-button
                  v-if="row.status === 'PAID' && Number(row.netAmount ?? row.ownAmount) > 0"
                  type="primary"
                  size="small"
                  round
                  :loading="shippingId === row.id"
                  :disabled="shippingId !== null"
                  @click="handleShip(row as SellerOrderView)"
                >
                  发货
                </el-button>
                <span v-else-if="row.status === 'PAID'" class="muted">已全额退款</span>
                <span v-else class="muted">—</span>
              </template>
            </el-table-column>
          </el-table>
        </div>
        <div v-if="total > 0" class="admin-pagination">
          <span class="muted">共 {{ total }} 条发货单</span>
          <el-pagination
            background
            layout="prev, pager, next"
            :total="total"
            :page-size="PAGE_SIZE"
            :current-page="page"
            @current-change="changePage"
          />
        </div>
      </template>
    </div>

    <el-dialog v-model="shipDialogVisible" title="订单发货" width="440px">
      <p v-if="shipTarget" class="ship-dialog-tip">
        发货单 <strong>{{ shipTarget.subOrderNo }}</strong>（订单 {{ shipTarget.orderNo }}），请填写物流信息，发货后买家可在订单详情查看。
      </p>
      <el-form ref="shipFormRef" :model="shipForm" :rules="shipRules" label-position="top" @submit.prevent>
        <el-form-item label="物流公司" prop="logisticsCompany">
          <el-input
            v-model="shipForm.logisticsCompany"
            placeholder="请输入物流公司，如：顺丰速运"
            maxlength="100"
          />
        </el-form-item>
        <el-form-item label="物流单号" prop="logisticsNo">
          <el-input
            v-model="shipForm.logisticsNo"
            placeholder="请输入物流单号"
            maxlength="100"
            @keyup.enter="submitShip"
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button round :disabled="shippingId !== null" @click="shipDialogVisible = false">取消</el-button>
        <el-button
          type="primary"
          round
          :loading="shippingId !== null"
          @click="submitShip"
        >
          确认发货
        </el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.head-actions {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.seller-orders-notice {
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

.seller-stats-grid {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 14px;
  margin-bottom: 16px;
  min-height: 110px;
}

.seller-stat-card {
  display: flex;
  flex-direction: column;
  gap: 6px;
  padding: 16px 18px;
}

.seller-stat-card.primary {
  background:
    radial-gradient(circle at 88% 16%, rgba(255, 173, 92, 0.22), transparent 40%),
    linear-gradient(120deg, #fff8f2 0%, #fff 68%);
}

.seller-stat-card span {
  color: #8a7f78;
  font-size: 12px;
  font-weight: 600;
}

.seller-stat-card strong {
  color: #2c2320;
  font-size: 24px;
  line-height: 1.2;
  font-weight: 800;
}

.seller-stat-card.primary strong {
  color: #f4511e;
}

.seller-stat-card small {
  color: #a39891;
  font-size: 11px;
  line-height: 1.5;
}

.order-info-cell {
  display: flex;
  flex-direction: column;
  gap: 3px;
  font-size: 12px;
  color: #9a8f88;
}

.order-info-cell strong {
  color: #3a302b;
  font-size: 13px;
  word-break: break-all;
}

.seller-refund-note {
  color: #c2410c !important;
  font-size: 11px;
}

.own-amount {
  color: #e24a17 !important;
  font-size: 14px !important;
}

.seller-order-products {
  display: flex;
  flex-direction: column;
  gap: 8px;
  padding: 4px 0;
}

.seller-order-product {
  display: flex;
  align-items: center;
  gap: 10px;
}

.seller-product-thumb {
  flex: 0 0 42px;
  width: 42px;
  height: 42px;
  border-radius: 8px;
  object-fit: cover;
  background: #fff5ee;
}

.seller-product-thumb.placeholder {
  display: grid;
  place-items: center;
  font-size: 18px;
}

.seller-product-info {
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 2px;
  font-size: 11.5px;
  color: #9a8f88;
}

.seller-product-info strong {
  color: #3a302b;
  font-size: 13px;
  font-weight: 600;
  word-break: break-word;
}

.receiver-cell {
  display: flex;
  flex-direction: column;
  gap: 3px;
  font-size: 12px;
  color: #6f645d;
  line-height: 1.5;
}

.receiver-cell strong {
  color: #3a302b;
  font-size: 12.5px;
  word-break: break-all;
}

.receiver-cell span {
  word-break: break-word;
}

.order-time-cell {
  display: flex;
  flex-direction: column;
  gap: 3px;
  color: #9a8f88;
  font-size: 11.5px;
  line-height: 1.5;
}

.logistics-text {
  color: #3a302b;
  word-break: break-all;
}

.ship-dialog-tip {
  margin: 0 0 14px;
  color: #7c716a;
  font-size: 13px;
  line-height: 1.6;
}

.ship-dialog-tip strong {
  color: #3a302b;
  word-break: break-all;
}

@media (max-width: 1100px) {
  .seller-stats-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}

@media (max-width: 640px) {
  .seller-stats-grid {
    grid-template-columns: 1fr;
  }
}
</style>
