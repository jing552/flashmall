<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { adminListSellersApi } from '../../api/admin'
import { getErrorMessage } from '../../api/http'
import {
  adminCreateReturnReasonApi,
  adminListReturnReasonsApi,
  adminListReturnsApi,
  adminUpdateReturnReasonApi,
} from '../../api/returns'
import ProductImage from '../../components/ProductImage.vue'
import {
  formatDateTime,
  formatMoney,
  RETURN_STATUS_OPTIONS,
  returnStatusClass,
  returnStatusLabel,
  returnTypeLabel,
} from '../../utils/format'
import type { OrderReturnView, ReturnReasonView } from '../../types'

const PAGE_SIZE = 10
const statusOptions = RETURN_STATUS_OPTIONS
const filterStatus = ref('')
const filterShopId = ref<number | undefined>(undefined)
const keyword = ref('')
const appliedStatus = ref('')
const appliedShopId = ref<number | undefined>(undefined)
const appliedKeyword = ref('')
const shops = ref<Array<{ shopId: number; shopName: string }>>([])
const returns = ref<OrderReturnView[]>([])
const total = ref(0)
const page = ref(1)
const loading = ref(false)
const loaded = ref(false)
const errorMessage = ref('')
const detailVisible = ref(false)
const detailReturn = ref<OrderReturnView | null>(null)

const reasonDialogVisible = ref(false)
const reasons = ref<ReturnReasonView[]>([])
const reasonsLoading = ref(false)
const reasonSaving = ref(false)
const editingReasonId = ref<number | null>(null)
const reasonForm = reactive({ label: '', sortOrder: 0, enabled: true })

let requestSeq = 0

async function loadShops() {
  try {
    const result = await adminListSellersApi({ page: 1, size: 100 })
    shops.value = result.records
      .filter((item) => item.shopId && item.shopName)
      .map((item) => ({ shopId: item.shopId as number, shopName: item.shopName }))
  } catch {
    // 店铺筛选加载失败不影响列表
  }
}

async function loadReturns() {
  const seq = ++requestSeq
  if (returns.value.length === 0) loaded.value = false
  loading.value = true
  errorMessage.value = ''
  try {
    const result = await adminListReturnsApi({
      page: page.value,
      size: PAGE_SIZE,
      ...(appliedStatus.value ? { status: appliedStatus.value } : {}),
      ...(appliedShopId.value ? { shopId: appliedShopId.value } : {}),
      ...(appliedKeyword.value ? { keyword: appliedKeyword.value } : {}),
    })
    if (seq !== requestSeq) return
    returns.value = result.records
    total.value = result.total
    loaded.value = true
    if (result.records.length === 0 && result.total > 0 && page.value > 1) {
      page.value = Math.max(1, Math.ceil(result.total / PAGE_SIZE))
      void loadReturns()
    }
  } catch (error) {
    if (seq !== requestSeq) return
    returns.value = []
    total.value = 0
    loaded.value = true
    errorMessage.value = getErrorMessage(error, '退货申请加载失败，请稍后重试')
  } finally {
    if (seq === requestSeq) loading.value = false
  }
}

function searchReturns() {
  appliedStatus.value = filterStatus.value
  appliedShopId.value = filterShopId.value
  appliedKeyword.value = keyword.value.trim()
  page.value = 1
  void loadReturns()
}

function resetReturns() {
  filterStatus.value = ''
  filterShopId.value = undefined
  keyword.value = ''
  appliedStatus.value = ''
  appliedShopId.value = undefined
  appliedKeyword.value = ''
  page.value = 1
  void loadReturns()
}

function changePage(nextPage: number) {
  if (nextPage === page.value) return
  page.value = nextPage
  void loadReturns()
}

function openDetail(item: OrderReturnView) {
  detailReturn.value = item
  detailVisible.value = true
}

async function loadReasons() {
  reasonsLoading.value = true
  try {
    reasons.value = await adminListReturnReasonsApi()
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '退货原因加载失败，请稍后重试'))
  } finally {
    reasonsLoading.value = false
  }
}

function openReasonDialog() {
  editingReasonId.value = null
  reasonForm.label = ''
  reasonForm.sortOrder = (reasons.value.at(-1)?.sortOrder ?? 0) + 1
  reasonForm.enabled = true
  reasonDialogVisible.value = true
  void loadReasons()
}

function editReason(item: ReturnReasonView) {
  editingReasonId.value = item.id
  reasonForm.label = item.label
  reasonForm.sortOrder = item.sortOrder
  reasonForm.enabled = item.enabled
}

function resetReasonForm() {
  editingReasonId.value = null
  reasonForm.label = ''
  reasonForm.sortOrder = (reasons.value.at(-1)?.sortOrder ?? 0) + 1
  reasonForm.enabled = true
}

async function saveReason() {
  if (reasonSaving.value) return
  const label = reasonForm.label.trim()
  if (!label) {
    ElMessage.warning('请填写退货原因')
    return
  }
  reasonSaving.value = true
  try {
    const payload = {
      label,
      sortOrder: Number(reasonForm.sortOrder) || 0,
      enabled: reasonForm.enabled,
    }
    if (editingReasonId.value) {
      await adminUpdateReturnReasonApi(editingReasonId.value, payload)
      ElMessage.success('退货原因已更新')
    } else {
      await adminCreateReturnReasonApi(payload)
      ElMessage.success('退货原因已新增')
    }
    await loadReasons()
    resetReasonForm()
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '保存退货原因失败，请稍后重试'))
  } finally {
    reasonSaving.value = false
  }
}

async function toggleReason(item: ReturnReasonView) {
  try {
    await adminUpdateReturnReasonApi(item.id, {
      label: item.label,
      sortOrder: item.sortOrder,
      enabled: !item.enabled,
    })
    await loadReasons()
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '更新退货原因失败，请稍后重试'))
  }
}

onMounted(() => {
  void loadShops()
  void loadReturns()
})
</script>

<template>
  <div class="admin-page">
    <div class="admin-page-head">
      <div>
        <h2>退货管理</h2>
        <p>只读查看平台全部店铺售后申请与退款进度；退货由各店铺卖家审核处理</p>
      </div>
      <el-button round @click="openReasonDialog">退货原因配置</el-button>
    </div>

    <div class="admin-readonly-notice">
      <span>ℹ️</span>
      <span>本页为只读视图：退货申请的同意/拒绝与确认收货退款由对应店铺卖家在卖家后台处理，平台仅查看。</span>
    </div>

    <div class="fm-card admin-filter-card">
      <el-form :inline="true" class="filter-form" @submit.prevent>
        <el-form-item label="退货状态">
          <el-select v-model="filterStatus" placeholder="全部状态" clearable style="width: 150px">
            <el-option v-for="option in statusOptions" :key="option.value" :label="option.label" :value="option.value" />
          </el-select>
        </el-form-item>
        <el-form-item label="店铺">
          <el-select v-model="filterShopId" placeholder="全部店铺" clearable filterable style="width: 170px">
            <el-option v-for="shop in shops" :key="shop.shopId" :label="shop.shopName" :value="shop.shopId" />
          </el-select>
        </el-form-item>
        <el-form-item label="关键字">
          <el-input
            v-model="keyword"
            placeholder="退货单号 / 订单号 / 商品 / 店铺"
            clearable
            style="width: 230px"
            @keyup.enter="searchReturns"
          />
        </el-form-item>
        <el-form-item>
          <el-button type="primary" @click="searchReturns">查询</el-button>
          <el-button @click="resetReturns">重置</el-button>
        </el-form-item>
      </el-form>
    </div>

    <div v-if="errorMessage" class="state-card error-state compact">
      <div class="state-icon">⚠️</div>
      <h3>退货申请加载失败</h3>
      <p>{{ errorMessage }}</p>
      <el-button type="primary" round @click="loadReturns">重新加载</el-button>
    </div>
    <div v-else class="fm-card admin-table-card">
      <div v-if="loading && !loaded" class="table-loading">
        <el-skeleton animated :rows="6" />
      </div>
      <template v-else>
        <div class="table-scroll">
          <el-table v-loading="loading" :data="returns" empty-text="暂无退货申请" style="width: 100%">
            <el-table-column label="退货单号" min-width="190">
              <template #default="{ row }">
                <div class="order-info-cell">
                  <strong>{{ row.returnNo }}</strong>
                  <span>{{ returnTypeLabel(row.returnType) }} · 订单 {{ row.orderNo }}</span>
                </div>
              </template>
            </el-table-column>
            <el-table-column label="店铺" min-width="130">
              <template #default="{ row }">{{ row.shopName }}</template>
            </el-table-column>
            <el-table-column label="退货商品" min-width="220">
              <template #default="{ row }">
                <div class="return-product-cell">
                  <div class="return-thumb">
                    <ProductImage :src="row.imageUrl" :alt="row.productName" />
                  </div>
                  <div class="return-product-info">
                    <strong>{{ row.productName }}</strong>
                    <span>申请 {{ row.quantity }} / 购买 {{ row.orderQuantity }} 件</span>
                  </div>
                </div>
              </template>
            </el-table-column>
            <el-table-column label="退款金额" width="110" align="right">
              <template #default="{ row }">
                <span class="price-text">{{ formatMoney(row.refundAmount) }}</span>
              </template>
            </el-table-column>
            <el-table-column label="买家" min-width="120">
              <template #default="{ row }">{{ row.username || '—' }}</template>
            </el-table-column>
            <el-table-column label="状态" width="112" align="center">
              <template #default="{ row }">
                <span class="status-pill" :class="returnStatusClass(row.status)">
                  {{ returnStatusLabel(row.status) }}
                </span>
                <span v-if="row.autoClosed" class="auto-closed-note">系统自动关闭</span>
              </template>
            </el-table-column>
            <el-table-column label="操作" width="100" fixed="right">
              <template #default="{ row }">
                <el-button link type="primary" @click="openDetail(row as OrderReturnView)">查看详情</el-button>
              </template>
            </el-table-column>
          </el-table>
        </div>
        <div v-if="total > 0" class="admin-pagination">
          <span class="muted">共 {{ total }} 条退货申请</span>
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

    <el-drawer v-model="detailVisible" title="退货申请详情" size="560px">
      <div v-if="detailReturn" class="drawer-detail">
        <div class="drawer-block">
          <div class="drawer-row">
            <span>售后单号</span>
            <strong>{{ detailReturn.returnNo }}</strong>
          </div>
          <div class="drawer-row">
            <span>售后类型</span>
            <span>{{ returnTypeLabel(detailReturn.returnType) }}</span>
          </div>
          <div class="drawer-row">
            <span>售后状态</span>
            <span class="status-pill" :class="returnStatusClass(detailReturn.status)">
              {{ returnStatusLabel(detailReturn.status) }}
              <template v-if="detailReturn.autoClosed"> · 系统自动关闭</template>
            </span>
          </div>
          <div class="drawer-row">
            <span>店铺</span>
            <span>{{ detailReturn.shopName }}</span>
          </div>
          <div class="drawer-row">
            <span>订单 / 发货单</span>
            <span>{{ detailReturn.orderNo }} / {{ detailReturn.subOrderNo }}</span>
          </div>
          <div class="drawer-row">
            <span>退款金额</span>
            <strong class="price-text">{{ formatMoney(detailReturn.refundAmount) }}</strong>
          </div>
          <div class="drawer-row">
            <span>申请数量</span>
            <span>{{ detailReturn.quantity }} / 共购买 {{ detailReturn.orderQuantity }} 件</span>
          </div>
          <div class="drawer-row">
            <span>{{ detailReturn.returnType === 'REFUND_ONLY' ? '退款原因' : '退货原因' }}</span>
            <span>{{ detailReturn.reason }}</span>
          </div>
          <div v-if="detailReturn.description" class="drawer-row">
            <span>补充说明</span>
            <span>{{ detailReturn.description }}</span>
          </div>
          <div v-if="detailReturn.rejectReason" class="drawer-row">
            <span>拒绝原因</span>
            <span>{{ detailReturn.rejectReason }}</span>
          </div>
          <div v-if="detailReturn.returnAddress && detailReturn.returnType !== 'REFUND_ONLY'" class="drawer-row">
            <span>退货地址</span>
            <span>{{ detailReturn.returnAddress }}</span>
          </div>
          <div v-if="detailReturn.returnLogisticsNo" class="drawer-row">
            <span>退货物流</span>
            <span>{{ detailReturn.returnLogisticsCompany }} {{ detailReturn.returnLogisticsNo }}</span>
          </div>
          <div class="drawer-row">
            <span>申请时间</span>
            <span>{{ formatDateTime(detailReturn.createdAt) }}</span>
          </div>
          <div v-if="detailReturn.reviewedAt" class="drawer-row">
            <span>审核时间</span>
            <span>{{ formatDateTime(detailReturn.reviewedAt) }}</span>
          </div>
          <div v-if="detailReturn.returnedAt" class="drawer-row">
            <span>买家寄回时间</span>
            <span>{{ formatDateTime(detailReturn.returnedAt) }}</span>
          </div>
          <div v-if="detailReturn.completedAt" class="drawer-row">
            <span>退款完成时间</span>
            <span>{{ formatDateTime(detailReturn.completedAt) }}</span>
          </div>
          <div v-if="detailReturn.pointsDeducted > 0" class="drawer-row">
            <span>扣回积分</span>
            <span>{{ detailReturn.pointsDeducted }} 积分</span>
          </div>
        </div>

        <div class="drawer-block">
          <h4>售后商品</h4>
          <div class="return-product-cell">
            <div class="return-thumb">
              <ProductImage :src="detailReturn.imageUrl" :alt="detailReturn.productName" />
            </div>
            <div class="return-product-info">
              <strong>{{ detailReturn.productName }}</strong>
              <span v-if="detailReturn.skuName && detailReturn.skuName !== '默认规格'">{{ detailReturn.skuName }}</span>
              <span>申请 {{ detailReturn.quantity }} 件 / 购买 {{ detailReturn.orderQuantity }} 件</span>
            </div>
          </div>
          <div v-if="detailReturn.evidenceImages && detailReturn.evidenceImages.length > 0" class="evidence-row">
            <span>凭证图片</span>
            <div class="evidence-thumbs">
              <el-image
                v-for="url in detailReturn.evidenceImages"
                :key="url"
                :src="url"
                :preview-src-list="detailReturn.evidenceImages"
                fit="cover"
                class="evidence-thumb"
              />
            </div>
          </div>
        </div>

        <div class="drawer-block">
          <h4>买家与收货信息</h4>
          <div class="drawer-row">
            <span>买家账号</span>
            <span>{{ detailReturn.username || '—' }}</span>
          </div>
          <div class="drawer-row">
            <span>收货人</span>
            <span>{{ detailReturn.receiverName || '—' }}</span>
          </div>
          <div class="drawer-row">
            <span>联系电话</span>
            <span>{{ detailReturn.receiverPhone || '—' }}</span>
          </div>
          <div class="drawer-row">
            <span>收货地址</span>
            <span>{{ detailReturn.receiverAddress || '—' }}</span>
          </div>
        </div>
      </div>
    </el-drawer>

    <el-dialog v-model="reasonDialogVisible" title="退货原因配置" width="620px">
      <div v-loading="reasonsLoading" class="reason-config">
        <div class="reason-form-row">
          <el-input v-model="reasonForm.label" maxlength="100" placeholder="退货原因名称" style="flex: 1" />
          <el-input-number v-model="reasonForm.sortOrder" :min="0" :max="999" controls-position="right" style="width: 110px" />
          <el-switch v-model="reasonForm.enabled" active-text="启用" />
          <el-button type="primary" round :loading="reasonSaving" @click="saveReason">
            {{ editingReasonId ? '保存修改' : '新增原因' }}
          </el-button>
          <el-button v-if="editingReasonId" round @click="resetReasonForm">取消编辑</el-button>
        </div>
        <el-table :data="reasons" size="small" empty-text="暂无退货原因">
          <el-table-column prop="label" label="原因名称" min-width="220" />
          <el-table-column prop="sortOrder" label="排序" width="80" align="center" />
          <el-table-column label="状态" width="90" align="center">
            <template #default="{ row }">
              <el-switch :model-value="row.enabled" @change="toggleReason(row as ReturnReasonView)" />
            </template>
          </el-table-column>
          <el-table-column label="操作" width="90" align="center">
            <template #default="{ row }">
              <el-button link type="primary" @click="editReason(row as ReturnReasonView)">编辑</el-button>
            </template>
          </el-table-column>
        </el-table>
        <p class="reason-tip">停用后的原因不再出现在买家的售后申请下拉选项中，历史申请仍保留原原因文字。</p>
      </div>
    </el-dialog>
  </div>
</template>

<style scoped>
.auto-closed-note {
  display: block;
  margin-top: 4px;
  color: #b45309;
  font-size: 11px;
}

.evidence-row {
  display: flex;
  align-items: flex-start;
  gap: 10px;
  margin-top: 12px;
  font-size: 12px;
  color: #9a8f88;
}

.evidence-thumbs {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.evidence-thumb {
  width: 64px;
  height: 64px;
  border-radius: 8px;
  overflow: hidden;
  background: #fff5ee;
}

.reason-config {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.reason-form-row {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
}

.reason-tip {
  margin: 0;
  color: #9a8f88;
  font-size: 12px;
  line-height: 1.6;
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

.price-text {
  color: #f4511e;
  font-weight: 700;
}

.return-product-cell {
  display: flex;
  align-items: center;
  gap: 10px;
}

.return-thumb {
  flex: 0 0 42px;
  width: 42px;
  height: 42px;
  border-radius: 8px;
  overflow: hidden;
  background: #fff5ee;
}

.return-product-info {
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 2px;
  font-size: 11.5px;
  color: #9a8f88;
}

.return-product-info strong {
  color: #3a302b;
  font-size: 13px;
  font-weight: 600;
  word-break: break-word;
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
  flex: 0 0 86px;
  color: #9a8f88;
}

.drawer-row > :last-child {
  flex: 1;
  text-align: right;
  color: #3a302b;
  word-break: break-word;
}

.price-text {
  color: #f4511e !important;
}
</style>
