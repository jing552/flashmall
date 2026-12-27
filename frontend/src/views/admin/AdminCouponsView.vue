<script setup lang="ts">
import { computed, nextTick, onMounted, reactive, ref } from 'vue'
import { ElMessage, type FormInstance, type FormRules } from 'element-plus'
import { adminListProductsApi, adminListSellersApi } from '../../api/admin'
import { listCategoriesApi } from '../../api/catalog'
import {
  adminCreateCouponApi,
  adminListCouponsApi,
  adminUpdateCouponApi,
  adminUpdateCouponStatusApi,
  type CouponSavePayload,
} from '../../api/coupon'
import { getErrorMessage } from '../../api/http'
import { confirmDialog } from '../../utils/dialog'
import { formatDateTime } from '../../utils/format'
import type { AdminCouponView, Category, CouponScopeType, Product, SellerView } from '../../types'

const PAGE_SIZE = 10

type CouponFilterState = {
  status: '' | 'ENABLED' | 'DISABLED'
  keyword: string
  scopeType: '' | CouponScopeType
  stackable: '' | 'true' | 'false'
}

const filters = reactive<CouponFilterState>({
  status: '',
  keyword: '',
  scopeType: '',
  stackable: '',
})
const applied = reactive<CouponFilterState>({
  status: '',
  keyword: '',
  scopeType: '',
  stackable: '',
})

const coupons = ref<AdminCouponView[]>([])
const total = ref(0)
const page = ref(1)
const loading = ref(false)
const loaded = ref(false)
const errorMessage = ref('')
const statusBusyId = ref<number | null>(null)

let requestSeq = 0

function conditionText(coupon: { thresholdAmount: number; discountAmount: number }): string {
  return Number(coupon.thresholdAmount) > 0
    ? `满 ${Number(coupon.thresholdAmount)} 元减 ${Number(coupon.discountAmount)} 元`
    : `无门槛减 ${Number(coupon.discountAmount)} 元`
}

function formatShort(value?: string): string {
  return value ? formatDateTime(value).slice(0, 16) : '—'
}

async function loadCoupons() {
  const seq = ++requestSeq
  if (coupons.value.length === 0) loaded.value = false
  loading.value = true
  errorMessage.value = ''
  try {
    const result = await adminListCouponsApi({
      page: page.value,
      size: PAGE_SIZE,
      ...(applied.status ? { status: applied.status } : {}),
      ...(applied.keyword ? { keyword: applied.keyword } : {}),
      ...(applied.scopeType ? { scopeType: applied.scopeType } : {}),
      ...(applied.stackable ? { stackable: applied.stackable === 'true' } : {}),
    })
    if (seq !== requestSeq) return
    coupons.value = result.records
    total.value = result.total
    loaded.value = true
    if (result.records.length === 0 && result.total > 0 && page.value > 1) {
      page.value = Math.max(1, Math.ceil(result.total / PAGE_SIZE))
      void loadCoupons()
    }
  } catch (error) {
    if (seq !== requestSeq) return
    coupons.value = []
    total.value = 0
    loaded.value = true
    errorMessage.value = getErrorMessage(error, '优惠券列表加载失败，请稍后重试')
  } finally {
    if (seq === requestSeq) loading.value = false
  }
}

onMounted(() => {
  void loadCoupons()
})

function handleSearch() {
  applied.status = filters.status
  applied.keyword = filters.keyword.trim()
  applied.scopeType = filters.scopeType
  applied.stackable = filters.stackable
  page.value = 1
  void loadCoupons()
}

function handleReset() {
  filters.status = ''
  filters.keyword = ''
  filters.scopeType = ''
  filters.stackable = ''
  applied.status = ''
  applied.keyword = ''
  applied.scopeType = ''
  applied.stackable = ''
  page.value = 1
  void loadCoupons()
}

function handlePageChange(nextPage: number) {
  page.value = nextPage
  void loadCoupons()
}

// ---------- 新建 / 编辑 ----------
const dialogVisible = ref(false)
const dialogMode = ref<'create' | 'edit'>('create')
const editingId = ref<number | null>(null)
const saving = ref(false)
const formRef = ref<FormInstance>()

const categoryOptions = ref<Category[]>([])
const productOptions = ref<Product[]>([])
const shopOptions = ref<SellerView[]>([])
const categoryLoading = ref(false)
const productLoading = ref(false)
const shopLoading = ref(false)
const editingClaimedCount = ref(0)
let productSearchSeq = 0
let shopSearchSeq = 0

const ruleLocked = computed(() => dialogMode.value === 'edit' && editingClaimedCount.value > 0)

const scopeLabel = computed(() => {
  switch (form.scopeType) {
    case 'CATEGORY':
      return '适用分类'
    case 'PRODUCT':
      return '适用商品'
    case 'SHOP':
      return '适用店铺'
    default:
      return '适用范围'
  }
})

function productOptionLabel(item: Product): string {
  return item.shopName ? `${item.name}（${item.shopName}）` : item.name
}

function shopOptionLabel(item: SellerView): string {
  return item.shopName || item.username
}

async function loadCategories() {
  if (categoryOptions.value.length > 0) return
  categoryLoading.value = true
  try {
    categoryOptions.value = await listCategoriesApi()
  } catch {
    // 保留现有选项；分类选择失败时用户可重新打开弹窗重试
  } finally {
    categoryLoading.value = false
  }
}

async function searchProducts(keyword: string) {
  const seq = ++productSearchSeq
  productLoading.value = true
  try {
    const trimmed = keyword.trim()
    const result = await adminListProductsApi({
      page: 1,
      size: 50,
      ...(trimmed ? { keyword: trimmed } : {}),
    })
    if (seq !== productSearchSeq) return
    const selected = productOptions.value.find((item) => item.id === form.scopeId)
    const records = result.records
    productOptions.value =
      selected && !records.some((item) => item.id === selected.id) ? [selected, ...records] : records
  } catch {
    // 远程搜索失败时保留已加载选项
  } finally {
    if (seq === productSearchSeq) productLoading.value = false
  }
}

async function searchShops(keyword: string) {
  const seq = ++shopSearchSeq
  shopLoading.value = true
  try {
    const trimmed = keyword.trim()
    const result = await adminListSellersApi({
      page: 1,
      size: 50,
      ...(trimmed ? { keyword: trimmed } : {}),
    })
    if (seq !== shopSearchSeq) return
    const selected = shopOptions.value.find((item) => item.shopId === form.scopeId)
    const records = result.records
    shopOptions.value =
      selected && !records.some((item) => item.shopId === selected.shopId) ? [selected, ...records] : records
  } catch {
    // 远程搜索失败时保留已加载选项
  } finally {
    if (seq === shopSearchSeq) shopLoading.value = false
  }
}

async function loadScopeOptions() {
  await Promise.allSettled([loadCategories(), searchProducts(''), searchShops('')])
}

function ensureScopeOption(scopeType: CouponScopeType, scopeId?: number | null, scopeName?: string) {
  if (!scopeId) return
  if (scopeType === 'CATEGORY' && !categoryOptions.value.some((item) => item.id === scopeId)) {
    categoryOptions.value = [
      ...categoryOptions.value,
      { id: scopeId, name: (scopeName ?? '指定分类').replace(/^分类：/, ''), sortOrder: 0 },
    ]
  } else if (scopeType === 'PRODUCT' && !productOptions.value.some((item) => item.id === scopeId)) {
    productOptions.value = [
      {
        id: scopeId,
        categoryId: 0,
        name: (scopeName ?? '指定商品').replace(/^商品：/, ''),
        price: 0,
        stock: 0,
        status: '',
      },
      ...productOptions.value,
    ]
  } else if (scopeType === 'SHOP' && !shopOptions.value.some((item) => item.shopId === scopeId)) {
    shopOptions.value = [
      {
        userId: 0,
        username: '',
        nickname: '',
        shopId: scopeId,
        shopName: (scopeName ?? '指定店铺').replace(/^店铺：/, ''),
        description: '',
        status: '',
        productCount: 0,
        createdAt: '',
      },
      ...shopOptions.value,
    ]
  }
}

const form = reactive<{
  name: string
  thresholdAmount: number | undefined
  discountAmount: number | undefined
  scopeType: CouponScopeType
  scopeId: number | undefined
  stackable: boolean
  excludeSeckill: boolean
  totalQuantity: number | undefined
  claimStart: string
  claimEnd: string
  validStart: string
  validEnd: string
  description: string
}>({
  name: '',
  thresholdAmount: 0,
  discountAmount: undefined,
  scopeType: 'ALL',
  scopeId: undefined,
  stackable: false,
  excludeSeckill: false,
  totalQuantity: 100,
  claimStart: '',
  claimEnd: '',
  validStart: '',
  validEnd: '',
  description: '',
})

function handleScopeTypeChange() {
  form.scopeId = undefined
  formRef.value?.clearValidate('scopeId')
}

const formRules: FormRules = {
  name: [
    { required: true, whitespace: true, message: '请输入优惠券名称', trigger: 'blur' },
    { max: 100, message: '优惠券名称不能超过 100 个字符，请精简一下', trigger: 'blur' },
  ],
  thresholdAmount: [
    { required: true, type: 'number', message: '请输入使用门槛', trigger: 'change' },
    { type: 'number', min: 0, message: '使用门槛不能小于 0', trigger: 'change' },
  ],
  discountAmount: [
    { required: true, type: 'number', message: '请输入优惠金额', trigger: 'change' },
    { type: 'number', min: 0.01, message: '优惠金额必须大于 0', trigger: 'change' },
    {
      validator: (_rule, value: number, callback) => {
        const threshold = Number(form.thresholdAmount ?? 0)
        if (threshold > 0 && Number(value) >= threshold) {
          callback(new Error('满减券的优惠金额需小于使用门槛，请调整'))
        } else {
          callback()
        }
      },
      trigger: 'change',
    },
  ],
  scopeId: [
    {
      validator: (_rule, value: number | undefined, callback) => {
        if (form.scopeType !== 'ALL' && (!value || Number(value) <= 0)) {
          callback(new Error(`请选择${scopeLabel.value}`))
        } else {
          callback()
        }
      },
      trigger: 'change',
    },
  ],
  totalQuantity: [
    { required: true, type: 'number', message: '请输入发行数量', trigger: 'change' },
    { type: 'number', min: 1, max: 1000000, message: '发行数量需在 1-1000000 之间', trigger: 'change' },
  ],
  claimStart: [{ required: true, message: '请选择领取开始时间', trigger: 'change' }],
  claimEnd: [
    { required: true, message: '请选择领取结束时间', trigger: 'change' },
    {
      validator: (_rule, value: string, callback) => {
        if (form.claimStart && value && value < form.claimStart) {
          callback(new Error('领取结束时间不能早于领取开始时间，请调整'))
        } else {
          callback()
        }
      },
      trigger: 'change',
    },
  ],
  validStart: [{ required: true, message: '请选择使用开始时间', trigger: 'change' }],
  validEnd: [
    { required: true, message: '请选择使用结束时间', trigger: 'change' },
    {
      validator: (_rule, value: string, callback) => {
        if (form.validStart && value && value < form.validStart) {
          callback(new Error('使用结束时间不能早于使用开始时间，请调整'))
        } else if (form.claimEnd && value && form.claimEnd > value) {
          callback(new Error('使用结束时间不能早于领取结束时间，请调整'))
        } else {
          callback()
        }
      },
      trigger: 'change',
    },
  ],
  description: [{ max: 255, message: '优惠券说明不能超过 255 个字符，请精简一下', trigger: 'blur' }],
}

function defaultRange() {
  const now = new Date()
  const pad = (value: number) => String(value).padStart(2, '0')
  const format = (date: Date) =>
    `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())} ${pad(date.getHours())}:${pad(date.getMinutes())}:00`.replace(
      ' ',
      'T',
    )
  const start = format(now)
  const endDate = new Date(now.getTime() + 30 * 24 * 60 * 60 * 1000)
  endDate.setHours(23, 59, 0, 0)
  return { start, end: format(endDate) }
}

function toPickerValue(value?: string): string {
  return value ? value.slice(0, 19) : ''
}

function openCreate() {
  dialogMode.value = 'create'
  editingId.value = null
  editingClaimedCount.value = 0
  const range = defaultRange()
  Object.assign(form, {
    name: '',
    thresholdAmount: 0,
    discountAmount: undefined,
    scopeType: 'ALL',
    scopeId: undefined,
    stackable: false,
    excludeSeckill: false,
    totalQuantity: 100,
    claimStart: range.start,
    claimEnd: range.end,
    validStart: range.start,
    validEnd: range.end,
    description: '',
  })
  dialogVisible.value = true
  nextTick(() => formRef.value?.clearValidate())
  void loadScopeOptions()
}

function openEdit(coupon: AdminCouponView) {
  dialogMode.value = 'edit'
  editingId.value = coupon.id
  editingClaimedCount.value = Number(coupon.claimedCount ?? 0)
  const scopeType: CouponScopeType = coupon.scopeType ?? 'ALL'
  Object.assign(form, {
    name: coupon.name,
    thresholdAmount: Number(coupon.thresholdAmount),
    discountAmount: Number(coupon.discountAmount),
    scopeType,
    scopeId: coupon.scopeId ?? undefined,
    stackable: Boolean(coupon.stackable),
    excludeSeckill: Boolean(coupon.excludeSeckill),
    totalQuantity: Number(coupon.totalQuantity),
    claimStart: toPickerValue(coupon.claimStart),
    claimEnd: toPickerValue(coupon.claimEnd),
    validStart: toPickerValue(coupon.validStart),
    validEnd: toPickerValue(coupon.validEnd),
    description: coupon.description ?? '',
  })
  dialogVisible.value = true
  nextTick(() => formRef.value?.clearValidate())
  void loadScopeOptions().then(() => ensureScopeOption(scopeType, coupon.scopeId, coupon.scopeName))
}

async function handleSubmit() {
  if (saving.value) return
  const valid = await formRef.value?.validate().catch(() => false)
  if (!valid) return
  const payload: CouponSavePayload = {
    name: form.name.trim(),
    thresholdAmount: Number(form.thresholdAmount ?? 0),
    discountAmount: Number(form.discountAmount ?? 0),
    scopeType: form.scopeType,
    scopeId: form.scopeType === 'ALL' ? null : Number(form.scopeId),
    stackable: form.stackable,
    excludeSeckill: form.excludeSeckill,
    totalQuantity: Number(form.totalQuantity ?? 0),
    claimStart: form.claimStart,
    claimEnd: form.claimEnd,
    validStart: form.validStart,
    validEnd: form.validEnd,
    description: form.description.trim(),
  }
  saving.value = true
  try {
    if (dialogMode.value === 'create') {
      await adminCreateCouponApi(payload)
      ElMessage.success('优惠券已创建')
      page.value = 1
    } else {
      if (editingId.value === null) return
      await adminUpdateCouponApi(editingId.value, payload)
      ElMessage.success('优惠券已更新')
    }
    dialogVisible.value = false
    await loadCoupons()
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '保存失败，请稍后重试'))
  } finally {
    saving.value = false
  }
}

async function handleToggleStatus(coupon: AdminCouponView) {
  if (statusBusyId.value !== null) return
  const nextStatus = coupon.status === 'ENABLED' ? 'DISABLED' : 'ENABLED'
  const ok = await confirmDialog(
    nextStatus === 'DISABLED'
      ? `确定停用「${coupon.name}」吗？停用后买家将无法领取，已领取的优惠券仍可正常使用。`
      : `确定启用「${coupon.name}」吗？启用后将重新出现在领券页面。`,
    nextStatus === 'DISABLED' ? '停用优惠券' : '启用优惠券',
    'warning',
  )
  if (!ok) return
  statusBusyId.value = coupon.id
  try {
    await adminUpdateCouponStatusApi(coupon.id, nextStatus)
    ElMessage.success(nextStatus === 'ENABLED' ? '优惠券已启用' : '优惠券已停用')
    await loadCoupons()
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '修改状态失败，请稍后重试'))
  } finally {
    statusBusyId.value = null
  }
}
</script>

<template>
  <div class="admin-page">
    <div class="admin-page-head">
      <div>
        <h2>优惠券管理</h2>
        <p>创建与维护活动优惠券，管理发行数量、领取时间、使用有效期与启停状态</p>
      </div>
      <el-button type="primary" round @click="openCreate">+ 新建优惠券</el-button>
    </div>

    <div class="fm-card admin-filter-card">
      <el-form :inline="true" class="filter-form" @submit.prevent>
        <el-form-item label="状态">
          <el-select v-model="filters.status" placeholder="全部状态" clearable style="width: 140px">
            <el-option label="启用中" value="ENABLED" />
            <el-option label="已停用" value="DISABLED" />
          </el-select>
        </el-form-item>
        <el-form-item label="关键字">
          <el-input
            v-model="filters.keyword"
            placeholder="优惠券名称"
            clearable
            style="width: 180px"
            @keyup.enter="handleSearch"
          />
        </el-form-item>
        <el-form-item label="适用范围">
          <el-select v-model="filters.scopeType" placeholder="全部范围" clearable style="width: 140px">
            <el-option label="全场通用" value="ALL" />
            <el-option label="指定分类" value="CATEGORY" />
            <el-option label="指定商品" value="PRODUCT" />
            <el-option label="指定店铺" value="SHOP" />
          </el-select>
        </el-form-item>
        <el-form-item label="叠加属性">
          <el-select v-model="filters.stackable" placeholder="全部属性" clearable style="width: 140px">
            <el-option label="可叠加" value="true" />
            <el-option label="不可叠加" value="false" />
          </el-select>
        </el-form-item>
        <el-form-item>
          <el-button type="primary" @click="handleSearch">查询</el-button>
          <el-button @click="handleReset">重置</el-button>
        </el-form-item>
      </el-form>
    </div>

    <div v-if="errorMessage" class="state-card error-state compact">
      <div class="state-icon">⚠️</div>
      <h3>优惠券列表加载失败</h3>
      <p>{{ errorMessage }}</p>
      <el-button type="primary" round @click="loadCoupons">重新加载</el-button>
    </div>

    <div v-else class="fm-card admin-table-card">
      <div v-if="loading && !loaded" class="table-loading">
        <el-skeleton animated :rows="6" />
      </div>
      <template v-else>
        <div class="table-scroll">
          <el-table
            v-loading="loading"
            :data="coupons"
            empty-text="暂无优惠券，点击右上角新建"
            style="width: 100%"
          >
            <el-table-column label="优惠券" min-width="220">
              <template #default="{ row }">
                <div class="coupon-cell">
                  <strong>{{ row.name }}</strong>
                  <span class="coupon-face">{{ conditionText(row as AdminCouponView) }}</span>
                  <div class="coupon-tags">
                    <span class="coupon-tag scope-tag">{{ row.scopeName || '全场通用' }}</span>
                    <span class="coupon-tag" :class="{ 'stack-tag': row.stackable }">
                      {{ row.stackable ? '可叠加' : '不可叠加' }}
                    </span>
                    <span v-if="row.excludeSeckill" class="coupon-tag exclude-tag">排除秒杀</span>
                  </div>
                  <small v-if="row.description">{{ row.description }}</small>
                </div>
              </template>
            </el-table-column>
            <el-table-column label="发行 / 已领 / 已核销" width="170" align="center">
              <template #default="{ row }">
                <div class="stats-cell">
                  <span>{{ row.totalQuantity }}</span>
                  <span>{{ row.claimedCount }}</span>
                  <span>{{ row.usedCount }}</span>
                </div>
              </template>
            </el-table-column>
            <el-table-column label="领取时间" min-width="170">
              <template #default="{ row }">
                <div class="time-cell">
                  <span>{{ formatShort(row.claimStart) }}</span>
                  <span>至 {{ formatShort(row.claimEnd) }}</span>
                </div>
              </template>
            </el-table-column>
            <el-table-column label="使用有效期" min-width="170">
              <template #default="{ row }">
                <div class="time-cell">
                  <span>{{ formatShort(row.validStart) }}</span>
                  <span>至 {{ formatShort(row.validEnd) }}</span>
                </div>
              </template>
            </el-table-column>
            <el-table-column label="状态" width="96" align="center">
              <template #default="{ row }">
                <span class="status-pill" :class="row.status === 'ENABLED' ? 'status-onsale' : 'status-offshelf'">
                  {{ row.status === 'ENABLED' ? '启用中' : '已停用' }}
                </span>
              </template>
            </el-table-column>
            <el-table-column label="操作" width="140" fixed="right">
              <template #default="{ row }">
                <div class="row-actions">
                  <el-button link type="primary" @click="openEdit(row as AdminCouponView)">编辑</el-button>
                  <el-button
                    link
                    :type="row.status === 'ENABLED' ? 'danger' : 'primary'"
                    :loading="statusBusyId === row.id"
                    :disabled="statusBusyId !== null"
                    @click="handleToggleStatus(row as AdminCouponView)"
                  >
                    {{ row.status === 'ENABLED' ? '停用' : '启用' }}
                  </el-button>
                </div>
              </template>
            </el-table-column>
          </el-table>
        </div>

        <div v-if="total > 0" class="admin-pagination">
          <span class="muted">共 {{ total }} 张优惠券</span>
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

    <el-dialog
      v-model="dialogVisible"
      :title="dialogMode === 'create' ? '新建优惠券' : '编辑优惠券'"
      width="640px"
      :close-on-click-modal="false"
      :show-close="!saving"
    >
      <el-form ref="formRef" :model="form" :rules="formRules" label-width="112px" @submit.prevent>
        <el-alert
          v-if="ruleLocked"
          type="info"
          :closable="false"
          show-icon
          :title="`该优惠券已被领取 ${editingClaimedCount} 张，适用范围、叠加与秒杀设置已锁定；如需调整请新建优惠券`"
          class="rule-lock-alert"
        />
        <el-form-item label="优惠券名称" prop="name">
          <el-input v-model="form.name" maxlength="100" show-word-limit placeholder="如：满 100 减 15" />
        </el-form-item>

        <el-form-item label="使用门槛" prop="thresholdAmount">
          <el-input-number
            v-model="form.thresholdAmount"
            :min="0"
            :max="99999999"
            :precision="2"
            :step="10"
            controls-position="right"
            style="width: 190px"
          />
          <span class="form-hint inline">填 0 表示无门槛券，门槛按该券适用商品金额判断</span>
        </el-form-item>

        <el-form-item label="优惠金额" prop="discountAmount">
          <el-input-number
            v-model="form.discountAmount"
            :min="0.01"
            :max="99999999"
            :precision="2"
            :step="5"
            controls-position="right"
            style="width: 190px"
          />
          <span class="form-hint inline">满减券需小于使用门槛；实际抵扣不超过适用商品金额</span>
        </el-form-item>

        <el-form-item label="适用范围" prop="scopeType">
          <el-select
            v-model="form.scopeType"
            style="width: 190px"
            :disabled="ruleLocked"
            @change="handleScopeTypeChange"
          >
            <el-option label="全场通用" value="ALL" />
            <el-option label="指定分类" value="CATEGORY" />
            <el-option label="指定商品" value="PRODUCT" />
            <el-option label="指定店铺" value="SHOP" />
          </el-select>
          <span class="form-hint inline">仅该范围内的订单商品金额参与门槛判断</span>
        </el-form-item>

        <el-form-item v-if="form.scopeType !== 'ALL'" :label="scopeLabel" prop="scopeId">
          <el-select
            v-if="form.scopeType === 'CATEGORY'"
            v-model="form.scopeId"
            filterable
            :loading="categoryLoading"
            :disabled="ruleLocked"
            :placeholder="`请选择${scopeLabel}`"
            style="width: 360px"
          >
            <el-option v-for="item in categoryOptions" :key="item.id" :label="item.name" :value="item.id" />
          </el-select>
          <el-select
            v-else-if="form.scopeType === 'PRODUCT'"
            v-model="form.scopeId"
            filterable
            remote
            reserve-keyword
            :remote-method="searchProducts"
            :loading="productLoading"
            :disabled="ruleLocked"
            :placeholder="`搜索并选择${scopeLabel}`"
            style="width: 360px"
          >
            <el-option
              v-for="item in productOptions"
              :key="item.id"
              :label="productOptionLabel(item)"
              :value="item.id"
            />
          </el-select>
          <el-select
            v-else
            v-model="form.scopeId"
            filterable
            remote
            reserve-keyword
            :remote-method="searchShops"
            :loading="shopLoading"
            :disabled="ruleLocked"
            :placeholder="`搜索并选择${scopeLabel}`"
            style="width: 360px"
          >
            <el-option
              v-for="item in shopOptions"
              :key="item.shopId"
              :label="shopOptionLabel(item)"
              :value="item.shopId"
            />
          </el-select>
          <span class="form-hint inline">商品与店铺支持输入关键字远程搜索</span>
        </el-form-item>

        <el-form-item label="叠加设置">
          <el-checkbox v-model="form.stackable" :disabled="ruleLocked">可叠加使用</el-checkbox>
          <span class="form-hint inline">可叠加券最多同享 3 张；不勾选则每单仅可单独使用</span>
        </el-form-item>

        <el-form-item label="秒杀设置">
          <el-checkbox v-model="form.excludeSeckill" :disabled="ruleLocked">排除秒杀商品</el-checkbox>
          <span class="form-hint inline">勾选后秒杀订单不可使用该券</span>
        </el-form-item>

        <el-form-item label="发行数量" prop="totalQuantity">
          <el-input-number
            v-model="form.totalQuantity"
            :min="1"
            :max="1000000"
            :precision="0"
            controls-position="right"
            style="width: 190px"
          />
          <span class="form-hint inline">不能小于已领取数量</span>
        </el-form-item>

        <el-form-item label="领取时间" required>
          <div class="time-range">
            <el-form-item prop="claimStart" class="inline-form-item">
              <el-date-picker
                v-model="form.claimStart"
                type="datetime"
                value-format="YYYY-MM-DDTHH:mm:ss"
                format="YYYY-MM-DD HH:mm"
                placeholder="领取开始时间"
                style="width: 210px"
              />
            </el-form-item>
            <span class="muted">至</span>
            <el-form-item prop="claimEnd" class="inline-form-item">
              <el-date-picker
                v-model="form.claimEnd"
                type="datetime"
                value-format="YYYY-MM-DDTHH:mm:ss"
                format="YYYY-MM-DD HH:mm"
                placeholder="领取结束时间"
                style="width: 210px"
              />
            </el-form-item>
          </div>
        </el-form-item>

        <el-form-item label="使用有效期" required>
          <div class="time-range">
            <el-form-item prop="validStart" class="inline-form-item">
              <el-date-picker
                v-model="form.validStart"
                type="datetime"
                value-format="YYYY-MM-DDTHH:mm:ss"
                format="YYYY-MM-DD HH:mm"
                placeholder="使用开始时间"
                style="width: 210px"
              />
            </el-form-item>
            <span class="muted">至</span>
            <el-form-item prop="validEnd" class="inline-form-item">
              <el-date-picker
                v-model="form.validEnd"
                type="datetime"
                value-format="YYYY-MM-DDTHH:mm:ss"
                format="YYYY-MM-DD HH:mm"
                placeholder="使用结束时间"
                style="width: 210px"
              />
            </el-form-item>
          </div>
        </el-form-item>

        <el-form-item label="使用说明" prop="description">
          <el-input
            v-model="form.description"
            type="textarea"
            :rows="3"
            maxlength="255"
            show-word-limit
            placeholder="选填，如：全场通用，一单限用一张"
          />
        </el-form-item>
      </el-form>

      <template #footer>
        <el-button :disabled="saving" @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="handleSubmit">
          {{ dialogMode === 'create' ? '创建优惠券' : '保存修改' }}
        </el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.rule-lock-alert {
  margin-bottom: 14px;
  border-radius: 10px;
}

.table-loading {
  padding: 22px 8px;
}

.coupon-cell {
  display: flex;
  flex-direction: column;
  gap: 3px;
}

.coupon-cell strong {
  color: #2c2320;
  font-size: 14px;
}

.coupon-face {
  color: #d9531e;
  font-size: 12.5px;
  font-weight: 700;
}

.coupon-tags {
  display: flex;
  flex-wrap: wrap;
  gap: 4px;
  margin: 1px 0;
}

.coupon-tag {
  padding: 1px 6px;
  border-radius: 999px;
  background: #f5f0ec;
  color: #8a7f78;
  font-size: 10.5px;
  font-weight: 700;
  line-height: 1.5;
}

.coupon-tag.scope-tag {
  background: #fff0e7;
  color: #b84b1e;
}

.coupon-tag.stack-tag {
  background: #eef8f1;
  color: #2e8b57;
}

.coupon-tag.exclude-tag {
  background: #f4effc;
  color: #6b4fa3;
}

.coupon-cell small {
  color: #9a8f88;
  font-size: 11.5px;
  line-height: 1.5;
}

.stats-cell {
  display: flex;
  justify-content: center;
  gap: 6px;
  font-size: 13px;
  color: #5c4a40;
  font-weight: 600;
}

.stats-cell span:not(:last-child)::after {
  content: '/';
  margin-left: 6px;
  color: #d9cdc5;
  font-weight: 400;
}

.time-cell {
  display: flex;
  flex-direction: column;
  gap: 2px;
  color: #5c4a40;
  font-size: 12px;
  line-height: 1.55;
}

.row-actions {
  display: flex;
  align-items: center;
  gap: 4px;
}

.form-hint {
  color: #9a8f88;
  font-size: 12px;
}

.form-hint.inline {
  margin-left: 10px;
}

.time-range {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
  width: 100%;
}

.inline-form-item {
  margin-bottom: 0;
}

.muted {
  color: #9a8f88;
  font-size: 13px;
}

.admin-pagination .muted {
  font-size: 12px;
}
</style>
