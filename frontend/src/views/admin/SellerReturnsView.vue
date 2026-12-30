<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { ApiError, getErrorMessage } from '../../api/http'
import {
  createReturnRejectTemplateApi,
  deleteReturnRejectTemplateApi,
  getSellerShopSettingsApi,
  listReturnRejectTemplatesApi,
  sellerApproveReturnApi,
  sellerListReturnsApi,
  sellerReceiveReturnApi,
  sellerRejectReturnApi,
  updateReturnRejectTemplateApi,
  updateSellerShopSettingsApi,
} from '../../api/returns'
import ProductImage from '../../components/ProductImage.vue'
import { confirmDialog } from '../../utils/dialog'
import {
  formatDateTime,
  formatMoney,
  RETURN_STATUS_OPTIONS,
  returnStatusClass,
  returnStatusLabel,
  returnTypeLabel,
} from '../../utils/format'
import type { OrderReturnView, ReturnRejectTemplateView } from '../../types'

const PAGE_SIZE = 10
const statusOptions = RETURN_STATUS_OPTIONS
const filterStatus = ref('')
const keyword = ref('')
const appliedStatus = ref('')
const appliedKeyword = ref('')
const returns = ref<OrderReturnView[]>([])
const total = ref(0)
const page = ref(1)
const loading = ref(false)
const loaded = ref(false)
const errorMessage = ref('')
const actingId = ref<number | null>(null)

const detailVisible = ref(false)
const detailReturn = ref<OrderReturnView | null>(null)
const rejectVisible = ref(false)
const rejectTarget = ref<OrderReturnView | null>(null)
const rejectReason = ref('')
const rejectSubmitting = ref(false)
const selectedTemplateId = ref<number | ''>('')
const shopReturnAddress = ref('')
const addressDialogVisible = ref(false)
const addressInput = ref('')
const addressSaving = ref(false)
const templates = ref<ReturnRejectTemplateView[]>([])
const templatesManageVisible = ref(false)
const newTemplateContent = ref('')
const templateSaving = ref(false)
const editingTemplateId = ref<number | null>(null)
const editingTemplateContent = ref('')

let requestSeq = 0

async function loadTemplates() {
  try {
    templates.value = await listReturnRejectTemplatesApi()
  } catch {
    // 快捷模板加载失败不阻塞退货列表
  }
}

function openTemplateManager() {
  templatesManageVisible.value = true
  editingTemplateId.value = null
  editingTemplateContent.value = ''
  void loadTemplates()
}

function applyTemplate(id: number | '') {
  if (id === '' || id === null || id === undefined) return
  const template = templates.value.find((item) => item.id === id)
  if (template) rejectReason.value = template.content
}

async function addTemplate() {
  const content = newTemplateContent.value.trim()
  if (!content) {
    ElMessage.warning('请填写常用拒绝原因内容')
    return
  }
  if (templateSaving.value) return
  templateSaving.value = true
  try {
    const created = await createReturnRejectTemplateApi(content)
    templates.value.push(created)
    newTemplateContent.value = ''
    ElMessage.success('常用拒绝原因已添加')
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '添加快捷原因失败，请稍后重试'))
  } finally {
    templateSaving.value = false
  }
}

function startEditTemplate(item: ReturnRejectTemplateView) {
  editingTemplateId.value = item.id
  editingTemplateContent.value = item.content
}

async function saveEditTemplate(item: ReturnRejectTemplateView) {
  const content = editingTemplateContent.value.trim()
  if (!content) {
    ElMessage.warning('请填写常用拒绝原因内容')
    return
  }
  if (templateSaving.value) return
  templateSaving.value = true
  try {
    const updated = await updateReturnRejectTemplateApi(item.id, content)
    const index = templates.value.findIndex((entry) => entry.id === item.id)
    if (index >= 0) templates.value[index] = updated
    editingTemplateId.value = null
    editingTemplateContent.value = ''
    ElMessage.success('常用拒绝原因已更新')
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '更新快捷原因失败，请稍后重试'))
  } finally {
    templateSaving.value = false
  }
}

async function removeTemplate(item: ReturnRejectTemplateView) {
  const ok = await confirmDialog(`确定删除常用拒绝原因「${item.content}」吗？`, '删除快捷原因', 'warning')
  if (!ok) return
  try {
    await deleteReturnRejectTemplateApi(item.id)
    templates.value = templates.value.filter((entry) => entry.id !== item.id)
    if (selectedTemplateId.value === item.id) selectedTemplateId.value = ''
    if (editingTemplateId.value === item.id) editingTemplateId.value = null
    ElMessage.success('常用拒绝原因已删除')
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '删除快捷原因失败，请稍后重试'))
  }
}

async function loadShopSettings() {
  try {
    const result = await getSellerShopSettingsApi()
    shopReturnAddress.value = result.returnAddress || ''
  } catch {
    // 地址加载失败不阻塞退货列表
  }
}

function openAddressDialog() {
  addressInput.value = shopReturnAddress.value
  addressDialogVisible.value = true
}

async function saveReturnAddress() {
  if (addressSaving.value) return
  addressSaving.value = true
  try {
    const result = await updateSellerShopSettingsApi({ returnAddress: addressInput.value.trim() })
    shopReturnAddress.value = result.returnAddress || ''
    addressDialogVisible.value = false
    ElMessage.success('退货地址已保存')
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '保存退货地址失败，请稍后重试'))
  } finally {
    addressSaving.value = false
  }
}

function shortTime(value?: string): string {
  return value ? formatDateTime(value).slice(0, 16) : '—'
}

async function loadReturns() {
  const seq = ++requestSeq
  if (returns.value.length === 0) loaded.value = false
  loading.value = true
  errorMessage.value = ''
  try {
    const result = await sellerListReturnsApi({
      page: page.value,
      size: PAGE_SIZE,
      ...(appliedStatus.value ? { status: appliedStatus.value } : {}),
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
    if (detailVisible.value && detailReturn.value) {
      const fresh = result.records.find((item) => item.id === detailReturn.value?.id)
      if (fresh) detailReturn.value = fresh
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

function searchOrders() {
  appliedStatus.value = filterStatus.value
  appliedKeyword.value = keyword.value.trim()
  page.value = 1
  void loadReturns()
}

function resetOrders() {
  filterStatus.value = ''
  keyword.value = ''
  appliedStatus.value = ''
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

async function reloadAfterAction() {
  await loadReturns()
  if (detailVisible.value && detailReturn.value) {
    detailReturn.value = returns.value.find((item) => item.id === detailReturn.value?.id) ?? detailReturn.value
  }
}

async function handleApprove(item: OrderReturnView) {
  if (actingId.value !== null) return
  const refundOnly = item.returnType === 'REFUND_ONLY'
  const ok = await confirmDialog(
    refundOnly
      ? `确认同意仅退款申请 ${item.returnNo} 并退款 ${formatMoney(item.refundAmount)} 吗？同意后将直接完成模拟退款。`
      : `确认同意退货申请 ${item.returnNo} 吗？同意后买家可填写退货物流并寄回商品。`,
    refundOnly ? '同意仅退款' : '同意退货',
    'info',
  )
  if (!ok) return
  actingId.value = item.id
  try {
    const updated = await sellerApproveReturnApi(item.id)
    ElMessage.success(refundOnly ? '已同意仅退款，退款已完成' : '已同意退货申请')
    if (detailReturn.value?.id === item.id) detailReturn.value = updated
    await reloadAfterAction()
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '审核退货申请失败，请稍后重试'))
    if (error instanceof ApiError && error.status === 409) await reloadAfterAction()
  } finally {
    actingId.value = null
  }
}

function openReject(item: OrderReturnView) {
  rejectTarget.value = item
  rejectReason.value = ''
  selectedTemplateId.value = ''
  rejectVisible.value = true
  if (templates.value.length === 0) void loadTemplates()
}

async function submitReject() {
  if (!rejectTarget.value || rejectSubmitting.value) return
  const reason = rejectReason.value.trim()
  if (!reason) {
    ElMessage.warning('请填写拒绝原因')
    return
  }
  rejectSubmitting.value = true
  try {
    const updated = await sellerRejectReturnApi(rejectTarget.value.id, reason)
    ElMessage.success('已拒绝退货申请')
    rejectVisible.value = false
    if (detailReturn.value?.id === rejectTarget.value.id) detailReturn.value = updated
    await reloadAfterAction()
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '拒绝退货申请失败，请稍后重试'))
  } finally {
    rejectSubmitting.value = false
  }
}

async function handleReceive(item: OrderReturnView) {
  if (actingId.value !== null) return
  const ok = await confirmDialog(
    `确认已收到退货单 ${item.returnNo} 的退货商品并退款 ${formatMoney(item.refundAmount)} 吗？确认后将完成模拟退款、回补库存并扣回对应购物积分。`,
    '确认收货并退款',
    'info',
  )
  if (!ok) return
  actingId.value = item.id
  try {
    const updated = await sellerReceiveReturnApi(item.id)
    ElMessage.success(`退款已完成，退款金额 ${formatMoney(updated.refundAmount)}`)
    if (detailReturn.value?.id === item.id) detailReturn.value = updated
    await reloadAfterAction()
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '确认收货退款失败，请稍后重试'))
    if (error instanceof ApiError && error.status === 409) await reloadAfterAction()
  } finally {
    actingId.value = null
  }
}

onMounted(() => {
  void loadShopSettings()
  void loadTemplates()
  void loadReturns()
})
</script>

<template>
  <div class="admin-page">
    <div class="admin-page-head">
      <div>
        <h2>退货管理</h2>
        <p>处理本店铺的退货退款与未发货仅退款申请：审核、等待买家寄回、确认收货并完成模拟退款</p>
      </div>
      <div class="head-actions">
        <span class="return-address-hint">
          {{ shopReturnAddress ? `当前退货地址：${shopReturnAddress}` : '尚未设置退货地址' }}
        </span>
        <el-button round data-testid="seller-reject-templates-btn" @click="openTemplateManager">
          常用拒绝原因
        </el-button>
        <el-button round @click="openAddressDialog">退货地址设置</el-button>
      </div>
    </div>

    <div class="seller-returns-notice">
      <span>↩️</span>
      <span>未发货订单可申请「仅退款」，同意后直接完成模拟退款；已发货/已完成订单可申请「退货退款」，同意后买家填写退货物流，本店确认收到退货后完成模拟退款。退款会自动回补库存、回退销量、扣回对应购物积分，退货寄回地址以申请时店铺设置为准。</span>
    </div>

    <div class="fm-card admin-filter-card">
      <el-form :inline="true" class="filter-form" @submit.prevent>
        <el-form-item label="退货状态">
          <el-select v-model="filterStatus" placeholder="全部状态" clearable style="width: 150px">
            <el-option v-for="option in statusOptions" :key="option.value" :label="option.label" :value="option.value" />
          </el-select>
        </el-form-item>
        <el-form-item label="关键字">
          <el-input
            v-model="keyword"
            placeholder="退货单号 / 订单号 / 商品名称"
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
            <el-table-column label="退货单信息" width="205">
              <template #default="{ row }">
                <div class="order-info-cell">
                  <strong>{{ row.returnNo }}</strong>
                  <span>{{ returnTypeLabel(row.returnType) }} · 订单 {{ row.orderNo }}</span>
                  <span>{{ shortTime(row.createdAt) }}</span>
                </div>
              </template>
            </el-table-column>
            <el-table-column label="退货商品" min-width="260">
              <template #default="{ row }">
                <div class="return-product-cell">
                  <div class="return-thumb">
                    <ProductImage :src="row.imageUrl" :alt="row.productName" />
                  </div>
                  <div class="return-product-info">
                    <strong>{{ row.productName }}</strong>
                    <span v-if="row.skuName && row.skuName !== '默认规格'">{{ row.skuName }}</span>
                    <span>申请 {{ row.quantity }} / 购买 {{ row.orderQuantity }} 件</span>
                  </div>
                </div>
              </template>
            </el-table-column>
            <el-table-column label="退款金额" width="120" align="right">
              <template #default="{ row }">
                <div class="order-info-cell align-right">
                  <strong class="own-amount">{{ formatMoney(row.refundAmount) }}</strong>
                  <span v-if="row.pointsDeducted > 0">扣回 {{ row.pointsDeducted }} 积分</span>
                </div>
              </template>
            </el-table-column>
            <el-table-column label="买家" width="130">
              <template #default="{ row }">
                <div class="order-info-cell">
                  <strong>{{ row.username || '—' }}</strong>
                  <span>{{ row.receiverName || '—' }}</span>
                </div>
              </template>
            </el-table-column>
            <el-table-column label="状态" width="112" align="center">
              <template #default="{ row }">
                <span class="status-pill" :class="returnStatusClass(row.status)">
                  {{ returnStatusLabel(row.status) }}
                </span>
                <span v-if="row.autoClosed" class="auto-closed-note">系统自动关闭</span>
              </template>
            </el-table-column>
            <el-table-column label="操作" width="245" fixed="right">
              <template #default="{ row }">
                <el-button link type="primary" @click="openDetail(row as OrderReturnView)">详情</el-button>
                <el-button
                  v-if="row.status === 'PENDING_REVIEW'"
                  type="primary"
                  size="small"
                  round
                  :loading="actingId === row.id"
                  :disabled="actingId !== null"
                  @click="handleApprove(row as OrderReturnView)"
                >
                  {{ row.returnType === 'REFUND_ONLY' ? '同意退款' : '同意' }}
                </el-button>
                <el-button
                  v-if="row.status === 'PENDING_REVIEW'"
                  size="small"
                  round
                  :disabled="actingId !== null"
                  @click="openReject(row as OrderReturnView)"
                >
                  拒绝
                </el-button>
                <el-button
                  v-if="row.status === 'RETURNING'"
                  type="primary"
                  size="small"
                  round
                  :loading="actingId === row.id"
                  :disabled="actingId !== null"
                  @click="handleReceive(row as OrderReturnView)"
                >
                  确认收货退款
                </el-button>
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
            <span>订单 / 发货单</span>
            <span>{{ detailReturn.orderNo }} / {{ detailReturn.subOrderNo }}</span>
          </div>
          <div class="drawer-row">
            <span>店铺</span>
            <span>{{ detailReturn.shopName }}</span>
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

        <div v-if="detailReturn.status === 'PENDING_REVIEW' || detailReturn.status === 'RETURNING'" class="drawer-actions">
          <template v-if="detailReturn.status === 'PENDING_REVIEW'">
            <el-button round :disabled="actingId !== null" @click="openReject(detailReturn)">拒绝</el-button>
            <el-button
              type="primary"
              round
              :loading="actingId === detailReturn.id"
              :disabled="actingId !== null"
              @click="handleApprove(detailReturn)"
            >
              {{ detailReturn.returnType === 'REFUND_ONLY' ? '同意并退款' : '同意退货' }}
            </el-button>
          </template>
          <el-button
            v-else
            type="primary"
            round
            :loading="actingId === detailReturn.id"
            :disabled="actingId !== null"
            @click="handleReceive(detailReturn)"
          >
            确认收货并退款 {{ formatMoney(detailReturn.refundAmount) }}
          </el-button>
        </div>
      </div>
    </el-drawer>

    <el-dialog v-model="rejectVisible" title="拒绝售后申请" width="440px">
      <template v-if="rejectTarget">
        <p class="reject-tip">{{ returnTypeLabel(rejectTarget.returnType) }} · {{ rejectTarget.returnNo }} · {{ rejectTarget.productName }}</p>
        <el-select
          v-model="selectedTemplateId"
          clearable
          placeholder="选择常用拒绝原因快速填入（可选）"
          style="width: 100%; margin-bottom: 10px"
          data-testid="seller-reject-template-select"
          @change="applyTemplate"
        >
          <el-option
            v-for="item in templates"
            :key="item.id"
            :label="item.content"
            :value="item.id"
          />
        </el-select>
        <el-input
          v-model="rejectReason"
          type="textarea"
          :rows="3"
          maxlength="200"
          show-word-limit
          placeholder="请填写拒绝原因（必填）"
        />
      </template>
      <template #footer>
        <el-button round :disabled="rejectSubmitting" @click="rejectVisible = false">取消</el-button>
        <el-button type="primary" round :loading="rejectSubmitting" @click="submitReject">确认拒绝</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="templatesManageVisible" title="常用拒绝原因管理" width="560px">
      <p class="reject-tip">最多保存 20 条本店常用拒绝原因，拒绝售后申请时可一键填入拒绝原因输入框。</p>
      <div class="template-add-row">
        <el-input
          v-model="newTemplateContent"
          maxlength="200"
          show-word-limit
          placeholder="输入新的常用拒绝原因"
          data-testid="seller-reject-template-input"
          @keyup.enter="addTemplate"
        />
        <el-button
          type="primary"
          round
          :loading="templateSaving"
          data-testid="seller-reject-template-add"
          @click="addTemplate"
        >
          添加
        </el-button>
      </div>
      <div v-if="templates.length === 0" class="template-empty">暂无常用拒绝原因</div>
      <div v-else class="template-list">
        <div v-for="item in templates" :key="item.id" class="template-row">
          <template v-if="editingTemplateId === item.id">
            <el-input v-model="editingTemplateContent" maxlength="200" style="flex: 1" />
            <el-button type="primary" size="small" round :loading="templateSaving" @click="saveEditTemplate(item)">
              保存
            </el-button>
            <el-button size="small" round @click="editingTemplateId = null">取消</el-button>
          </template>
          <template v-else>
            <span class="template-content">{{ item.content }}</span>
            <el-button link type="primary" @click="startEditTemplate(item)">编辑</el-button>
            <el-button link type="danger" @click="removeTemplate(item)">删除</el-button>
          </template>
        </div>
      </div>
    </el-dialog>

    <el-dialog v-model="addressDialogVisible" title="店铺退货地址设置" width="460px">
      <p class="reject-tip">买家退货申请通过后会看到此退货寄回地址，请填写完整的收件人、电话与地址。</p>
      <el-input
        v-model="addressInput"
        type="textarea"
        :rows="3"
        maxlength="255"
        show-word-limit
        placeholder="例如：张三 13800138000 上海市浦东新区示例路 1 号"
      />
      <template #footer>
        <el-button round :disabled="addressSaving" @click="addressDialogVisible = false">取消</el-button>
        <el-button type="primary" round :loading="addressSaving" @click="saveReturnAddress">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.template-add-row {
  display: flex;
  gap: 8px;
  margin-bottom: 12px;
}

.template-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
  max-height: 320px;
  overflow-y: auto;
}

.template-row {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 10px 12px;
  border: 1px solid #f0e2d8;
  border-radius: 10px;
  background: #fffaf6;
}

.template-content {
  flex: 1;
  min-width: 0;
  color: #3a302b;
  font-size: 13px;
  line-height: 1.5;
  word-break: break-word;
}

.template-empty {
  padding: 24px 0;
  text-align: center;
  color: #9a877c;
  font-size: 13px;
}

.head-actions {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 10px;
}

.return-address-hint {
  max-width: 360px;
  color: #9a8f88;
  font-size: 12px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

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

.seller-returns-notice {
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

.order-info-cell.align-right {
  align-items: flex-end;
}

.order-info-cell strong {
  color: #3a302b;
  font-size: 13px;
  word-break: break-all;
}

.own-amount {
  color: #e24a17 !important;
  font-size: 14px !important;
}

.return-product-cell {
  display: flex;
  align-items: center;
  gap: 10px;
}

.return-thumb {
  flex: 0 0 44px;
  width: 44px;
  height: 44px;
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
  font-weight: 700;
}

.drawer-actions {
  display: flex;
  justify-content: flex-end;
  gap: 8px;
}

.reject-tip {
  margin: 0 0 12px;
  color: #6f645d;
  font-size: 13px;
  line-height: 1.6;
}

@media (max-width: 640px) {
  .head-actions {
    align-items: flex-start;
    flex-direction: column;
    width: 100%;
  }

  .return-address-hint {
    max-width: 100%;
    white-space: normal;
  }

  .evidence-row {
    flex-direction: column;
  }
}
</style>
