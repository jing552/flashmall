<script setup lang="ts">
import { computed, nextTick, onMounted, reactive, ref } from 'vue'
import { ElMessage, type FormInstance, type FormRules } from 'element-plus'
import { listProductsApi } from '../../api/catalog'
import { getErrorMessage } from '../../api/http'
import {
  adminCreateSeckillApi,
  adminListSeckillApi,
  adminUpdateSeckillApi,
  adminUpdateSeckillStatusApi,
  type SeckillSavePayload,
} from '../../api/seckill'
import ProductImage from '../../components/ProductImage.vue'
import { confirmDialog } from '../../utils/dialog'
import { formatDateTime, formatMoney } from '../../utils/format'
import type { AdminSeckillView, Product } from '../../types'

const PAGE_SIZE = 10

const filters = reactive<{ status: '' | 'ENABLED' | 'DISABLED'; keyword: string }>({
  status: '',
  keyword: '',
})
const applied = reactive<{ status: '' | 'ENABLED' | 'DISABLED'; keyword: string }>({
  status: '',
  keyword: '',
})

const activities = ref<AdminSeckillView[]>([])
const total = ref(0)
const page = ref(1)
const loading = ref(false)
const loaded = ref(false)
const errorMessage = ref('')
const statusBusyId = ref<number | null>(null)

const products = ref<Product[]>([])

let requestSeq = 0

function phaseMeta(phase: string): { label: string; className: string } {
  switch (phase) {
    case 'RUNNING':
      return { label: '进行中', className: 'phase-running' }
    case 'UPCOMING':
      return { label: '即将开始', className: 'phase-upcoming' }
    case 'SOLD_OUT':
      return { label: '已抢光', className: 'phase-soldout' }
    default:
      return { label: '已结束', className: 'phase-ended' }
  }
}

function formatShort(value?: string): string {
  return value ? formatDateTime(value).slice(0, 16) : '—'
}

async function loadActivities() {
  const seq = ++requestSeq
  if (activities.value.length === 0) loaded.value = false
  loading.value = true
  errorMessage.value = ''
  try {
    const result = await adminListSeckillApi({
      page: page.value,
      size: PAGE_SIZE,
      ...(applied.status ? { status: applied.status } : {}),
      ...(applied.keyword ? { keyword: applied.keyword } : {}),
    })
    if (seq !== requestSeq) return
    activities.value = result.records
    total.value = result.total
    loaded.value = true
    if (result.records.length === 0 && result.total > 0 && page.value > 1) {
      page.value = Math.max(1, Math.ceil(result.total / PAGE_SIZE))
      void loadActivities()
    }
  } catch (error) {
    if (seq !== requestSeq) return
    activities.value = []
    total.value = 0
    loaded.value = true
    errorMessage.value = getErrorMessage(error, '秒杀活动加载失败，请稍后重试')
  } finally {
    if (seq === requestSeq) loading.value = false
  }
}

async function loadProducts() {
  try {
    const result = await listProductsApi({ page: 1, size: 100, sort: 'newest' })
    products.value = result.records
  } catch {
    products.value = []
  }
}

onMounted(() => {
  void loadActivities()
  void loadProducts()
})

function handleSearch() {
  applied.status = filters.status
  applied.keyword = filters.keyword.trim()
  page.value = 1
  void loadActivities()
}

function handleReset() {
  filters.status = ''
  filters.keyword = ''
  applied.status = ''
  applied.keyword = ''
  page.value = 1
  void loadActivities()
}

function handlePageChange(nextPage: number) {
  page.value = nextPage
  void loadActivities()
}

// ---------- 新建 / 编辑 ----------
const dialogVisible = ref(false)
const dialogMode = ref<'create' | 'edit'>('create')
const editingId = ref<number | null>(null)
const editingClaimedCount = ref(0)
const saving = ref(false)
const formRef = ref<FormInstance>()

const form = reactive<{
  name: string
  productId: number | undefined
  skuId: number | undefined
  seckillPrice: number | undefined
  totalQuantity: number | undefined
  perUserLimit: number | undefined
  startTime: string
  endTime: string
  description: string
}>({
  name: '',
  productId: undefined,
  skuId: undefined,
  seckillPrice: undefined,
  totalQuantity: 20,
  perUserLimit: 1,
  startTime: '',
  endTime: '',
  description: '',
})

const selectedProduct = computed(() => products.value.find((item) => item.id === form.productId))
const selectedProductSkus = computed(() =>
  (selectedProduct.value?.skus ?? []).filter((sku) => sku.enabled),
)
const selectedSku = computed(() =>
  selectedProductSkus.value.find((sku) => sku.id === form.skuId),
)

function handleProductChange() {
  const firstSku = selectedProductSkus.value[0]
  form.skuId = firstSku?.id
  nextTick(() => formRef.value?.clearValidate(['skuId', 'seckillPrice', 'totalQuantity']))
}

const formRules: FormRules = {
  name: [
    { required: true, whitespace: true, message: '请输入秒杀活动名称', trigger: 'blur' },
    { max: 100, message: '活动名称不能超过 100 个字符，请精简一下', trigger: 'blur' },
  ],
  productId: [{ required: true, message: '请选择秒杀商品', trigger: 'change' }],
  skuId: [{ required: true, message: '请选择秒杀规格', trigger: 'change' }],
  seckillPrice: [
    { required: true, type: 'number', message: '请输入秒杀价', trigger: 'change' },
    { type: 'number', min: 0.01, message: '秒杀价必须大于 0', trigger: 'change' },
    {
      validator: (_rule, value: number, callback) => {
        const sku = selectedSku.value
        if (sku && Number(value) >= Number(sku.price)) {
          callback(new Error('秒杀价需低于规格原价，请调整'))
        } else {
          callback()
        }
      },
      trigger: 'change',
    },
  ],
  totalQuantity: [
    { required: true, type: 'number', message: '请输入秒杀数量', trigger: 'change' },
    { type: 'number', min: 1, max: 100000, message: '秒杀数量需在 1-100000 之间', trigger: 'change' },
    {
      validator: (_rule, value: number, callback) => {
        if (value < editingClaimedCount.value) {
          callback(new Error('秒杀数量不能小于已抢购数量，请调整'))
          return
        }
        const sku = selectedSku.value
        if (sku && dialogMode.value === 'create' && Number(value) > Number(sku.stock)) {
          callback(new Error('秒杀数量超过商品当前可售库存，请调整'))
          return
        }
        if (
          sku &&
          dialogMode.value === 'edit' &&
          Number(value) - editingClaimedCount.value > Number(sku.stock)
        ) {
          callback(new Error('秒杀数量超过商品当前可售库存，请调整'))
          return
        }
        callback()
      },
      trigger: 'change',
    },
  ],
  perUserLimit: [
    { required: true, type: 'number', message: '请输入每人限购数量', trigger: 'change' },
    { type: 'number', min: 1, max: 100, message: '每人限购数量需在 1-100 之间', trigger: 'change' },
    {
      validator: (_rule, value: number, callback) => {
        if (form.totalQuantity && Number(value) > Number(form.totalQuantity)) {
          callback(new Error('每人限购数量不能超过秒杀总量，请调整'))
        } else {
          callback()
        }
      },
      trigger: 'change',
    },
  ],
  startTime: [{ required: true, message: '请选择活动开始时间', trigger: 'change' }],
  endTime: [
    { required: true, message: '请选择活动结束时间', trigger: 'change' },
    {
      validator: (_rule, value: string, callback) => {
        if (form.startTime && value && value <= form.startTime) {
          callback(new Error('活动结束时间需晚于开始时间，请调整'))
        } else if (value && new Date(value).getTime() <= Date.now()) {
          callback(new Error('活动结束时间需晚于当前时间，请调整'))
        } else {
          callback()
        }
      },
      trigger: 'change',
    },
  ],
  description: [{ max: 255, message: '活动说明不能超过 255 个字符，请精简一下', trigger: 'blur' }],
}

function defaultRange() {
  const now = new Date()
  const pad = (value: number) => String(value).padStart(2, '0')
  const format = (date: Date) =>
    `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}T${pad(date.getHours())}:${pad(date.getMinutes())}:00`
  const endDate = new Date(now.getTime() + 24 * 60 * 60 * 1000)
  endDate.setHours(23, 59, 0, 0)
  return { start: format(now), end: format(endDate) }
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
    productId: undefined,
    skuId: undefined,
    seckillPrice: undefined,
    totalQuantity: 20,
    perUserLimit: 1,
    startTime: range.start,
    endTime: range.end,
    description: '',
  })
  dialogVisible.value = true
  if (products.value.length === 0) void loadProducts()
  nextTick(() => formRef.value?.clearValidate())
}

function openEdit(activity: AdminSeckillView) {
  dialogMode.value = 'edit'
  editingId.value = activity.id
  editingClaimedCount.value = activity.claimedCount
  const matchedProduct = products.value.find((item) => item.id === activity.productId)
  const matchedSkuId = (matchedProduct?.skus ?? []).find((sku) => sku.id === activity.skuId)?.id
  Object.assign(form, {
    name: activity.name,
    productId: activity.productId,
    skuId: matchedSkuId ?? activity.skuId,
    seckillPrice: Number(activity.seckillPrice),
    totalQuantity: Number(activity.totalQuantity),
    perUserLimit: Number(activity.perUserLimit),
    startTime: toPickerValue(activity.startTime),
    endTime: toPickerValue(activity.endTime),
    description: activity.description ?? '',
  })
  dialogVisible.value = true
  if (products.value.length === 0) void loadProducts()
  nextTick(() => formRef.value?.clearValidate())
}

async function handleSubmit() {
  if (saving.value) return
  const valid = await formRef.value?.validate().catch(() => false)
  if (!valid) return
  if (!form.productId || !form.skuId) return
  const payload: SeckillSavePayload = {
    name: form.name.trim(),
    productId: form.productId,
    skuId: form.skuId,
    seckillPrice: Number(form.seckillPrice ?? 0),
    totalQuantity: Number(form.totalQuantity ?? 0),
    perUserLimit: Number(form.perUserLimit ?? 1),
    startTime: form.startTime,
    endTime: form.endTime,
    description: form.description.trim(),
  }
  saving.value = true
  try {
    if (dialogMode.value === 'create') {
      await adminCreateSeckillApi(payload)
      ElMessage.success('秒杀活动已创建')
      page.value = 1
    } else {
      if (editingId.value === null) return
      await adminUpdateSeckillApi(editingId.value, payload)
      ElMessage.success('秒杀活动已更新')
    }
    dialogVisible.value = false
    await loadActivities()
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '保存失败，请稍后重试'))
  } finally {
    saving.value = false
  }
}

async function handleToggleStatus(activity: AdminSeckillView) {
  if (statusBusyId.value !== null) return
  const nextStatus = activity.status === 'ENABLED' ? 'DISABLED' : 'ENABLED'
  const ok = await confirmDialog(
    nextStatus === 'DISABLED'
      ? `确定停用「${activity.name}」吗？停用后买家将无法参与秒杀，已下单的订单不受影响。`
      : `确定启用「${activity.name}」吗？启用后将重新展示在秒杀专区。`,
    nextStatus === 'DISABLED' ? '停用秒杀活动' : '启用秒杀活动',
    'warning',
  )
  if (!ok) return
  statusBusyId.value = activity.id
  try {
    await adminUpdateSeckillStatusApi(activity.id, nextStatus)
    ElMessage.success(nextStatus === 'ENABLED' ? '秒杀活动已启用' : '秒杀活动已停用')
    await loadActivities()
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
        <h2>秒杀活动</h2>
        <p>配置限时秒杀商品规格、秒杀价、限量数量与每人限购，秒杀名额由 Redis 原子预扣并由数据库兜底</p>
      </div>
      <el-button type="primary" round @click="openCreate">+ 新建秒杀活动</el-button>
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
            placeholder="活动名称"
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
      <h3>秒杀活动加载失败</h3>
      <p>{{ errorMessage }}</p>
      <el-button type="primary" round @click="loadActivities">重新加载</el-button>
    </div>

    <div v-else class="fm-card admin-table-card">
      <div v-if="loading && !loaded" class="table-loading">
        <el-skeleton animated :rows="6" />
      </div>
      <template v-else>
        <div class="table-scroll">
          <el-table
            v-loading="loading"
            :data="activities"
            empty-text="暂无秒杀活动，点击右上角新建"
            style="width: 100%"
          >
            <el-table-column label="活动" min-width="200">
              <template #default="{ row }">
                <div class="name-cell">
                  <div class="name-line">
                    <strong>{{ row.name }}</strong>
                    <span class="phase-tag" :class="phaseMeta(row.phase).className">
                      {{ phaseMeta(row.phase).label }}
                    </span>
                  </div>
                  <small v-if="row.description">{{ row.description }}</small>
                </div>
              </template>
            </el-table-column>
            <el-table-column label="秒杀商品" min-width="210">
              <template #default="{ row }">
                <div class="product-cell">
                  <div class="product-thumb">
                    <ProductImage :src="row.productImage" :alt="row.productName" />
                  </div>
                  <div class="product-info">
                    <strong>{{ row.productName || '—' }}</strong>
                    <span v-if="row.skuName && row.skuName !== '默认规格'" class="product-sku-name">
                      规格：{{ row.skuName }}
                    </span>
                    <span v-if="row.productPrice">原价 {{ formatMoney(row.productPrice) }}</span>
                  </div>
                </div>
              </template>
            </el-table-column>
            <el-table-column label="秒杀价" width="110" align="right">
              <template #default="{ row }">
                <span class="price-cell">{{ formatMoney(row.seckillPrice) }}</span>
              </template>
            </el-table-column>
            <el-table-column label="限量 / 已抢 / 限购" width="160" align="center">
              <template #default="{ row }">
                <div class="stats-cell">
                  <span>{{ row.totalQuantity }}</span>
                  <span>{{ row.claimedCount }}</span>
                  <span>{{ row.perUserLimit }}</span>
                </div>
              </template>
            </el-table-column>
            <el-table-column label="活动时间" min-width="170">
              <template #default="{ row }">
                <div class="time-cell">
                  <span>{{ formatShort(row.startTime) }}</span>
                  <span>至 {{ formatShort(row.endTime) }}</span>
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
                  <el-button link type="primary" @click="openEdit(row as AdminSeckillView)">编辑</el-button>
                  <el-button
                    link
                    :type="row.status === 'ENABLED' ? 'danger' : 'primary'"
                    :loading="statusBusyId === row.id"
                    :disabled="statusBusyId !== null"
                    @click="handleToggleStatus(row as AdminSeckillView)"
                  >
                    {{ row.status === 'ENABLED' ? '停用' : '启用' }}
                  </el-button>
                </div>
              </template>
            </el-table-column>
          </el-table>
        </div>

        <div v-if="total > 0" class="admin-pagination">
          <span class="muted">共 {{ total }} 场秒杀活动</span>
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
      :title="dialogMode === 'create' ? '新建秒杀活动' : '编辑秒杀活动'"
      width="640px"
      :close-on-click-modal="false"
      :show-close="!saving"
    >
      <el-form ref="formRef" :model="form" :rules="formRules" label-width="112px" @submit.prevent>
        <el-form-item label="活动名称" prop="name">
          <el-input v-model="form.name" maxlength="100" show-word-limit placeholder="如：机械键盘限时秒杀" />
        </el-form-item>

        <el-form-item label="秒杀商品" prop="productId">
          <el-select
            v-model="form.productId"
            filterable
            placeholder="请选择已上架商品"
            style="width: 100%"
            :disabled="dialogMode === 'edit' && editingClaimedCount > 0"
            @change="handleProductChange"
          >
            <el-option
              v-for="product in products"
              :key="product.id"
              :label="`${product.name}（${formatMoney(product.price)} 起）`"
              :value="product.id"
            />
          </el-select>
          <div v-if="products.length === 0" class="form-hint">暂无可选商品，请先到商品管理上架商品</div>
        </el-form-item>

        <el-form-item label="秒杀规格" prop="skuId">
          <el-select
            v-model="form.skuId"
            filterable
            placeholder="请选择秒杀规格"
            style="width: 100%"
            :disabled="!selectedProduct || (dialogMode === 'edit' && editingClaimedCount > 0)"
          >
            <el-option
              v-for="sku in selectedProductSkus"
              :key="sku.id"
              :label="`${sku.specSummary || '默认规格'}（${formatMoney(sku.price)}，库存 ${sku.stock} 件）`"
              :value="sku.id"
            />
          </el-select>
          <div v-if="selectedSku" class="form-hint">
            规格原价 {{ formatMoney(selectedSku.price) }}，当前规格库存 {{ selectedSku.stock }} 件
          </div>
          <div v-else-if="selectedProduct && selectedProductSkus.length === 0" class="form-hint">
            该商品暂无可售规格，请先到商品管理补充规格
          </div>
        </el-form-item>

        <el-form-item label="秒杀价" prop="seckillPrice">
          <el-input-number
            v-model="form.seckillPrice"
            :min="0.01"
            :max="99999999"
            :precision="2"
            :step="10"
            controls-position="right"
            style="width: 190px"
          />
          <span class="form-hint inline">需低于所选规格原价</span>
        </el-form-item>

        <el-form-item label="秒杀数量" prop="totalQuantity">
          <el-input-number
            v-model="form.totalQuantity"
            :min="1"
            :max="100000"
            :precision="0"
            controls-position="right"
            style="width: 190px"
          />
          <span class="form-hint inline">不超过所选规格可售库存</span>
        </el-form-item>

        <el-form-item label="每人限购" prop="perUserLimit">
          <el-input-number
            v-model="form.perUserLimit"
            :min="1"
            :max="100"
            :precision="0"
            controls-position="right"
            style="width: 190px"
          />
          <span class="form-hint inline">件，不能超过秒杀总量</span>
        </el-form-item>

        <el-form-item label="活动时间" required>
          <div class="time-range">
            <el-form-item prop="startTime" class="inline-form-item">
              <el-date-picker
                v-model="form.startTime"
                type="datetime"
                value-format="YYYY-MM-DDTHH:mm:ss"
                format="YYYY-MM-DD HH:mm"
                placeholder="活动开始时间"
                style="width: 210px"
              />
            </el-form-item>
            <span class="muted">至</span>
            <el-form-item prop="endTime" class="inline-form-item">
              <el-date-picker
                v-model="form.endTime"
                type="datetime"
                value-format="YYYY-MM-DDTHH:mm:ss"
                format="YYYY-MM-DD HH:mm"
                placeholder="活动结束时间"
                style="width: 210px"
              />
            </el-form-item>
          </div>
        </el-form-item>

        <el-form-item label="活动说明" prop="description">
          <el-input
            v-model="form.description"
            type="textarea"
            :rows="3"
            maxlength="255"
            show-word-limit
            placeholder="选填，如：数量有限，抢完即止"
          />
        </el-form-item>
      </el-form>

      <template #footer>
        <el-button :disabled="saving" @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="handleSubmit">
          {{ dialogMode === 'create' ? '创建活动' : '保存修改' }}
        </el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.table-loading {
  padding: 22px 8px;
}

.name-cell {
  display: flex;
  flex-direction: column;
  gap: 3px;
}

.name-line {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px;
}

.name-cell strong {
  color: #2c2320;
  font-size: 14px;
}

.name-cell small {
  color: #9a8f88;
  font-size: 11.5px;
  line-height: 1.5;
}

.phase-tag {
  padding: 1px 8px;
  border-radius: 999px;
  font-size: 11px;
  font-weight: 700;
  white-space: nowrap;
}

.phase-tag.phase-running {
  background: #ffe9e5;
  color: #d93025;
}

.phase-tag.phase-upcoming {
  background: #fff4e5;
  color: #c88412;
}

.phase-tag.phase-soldout {
  background: #f3f1f0;
  color: #8f847d;
}

.phase-tag.phase-ended {
  background: #f3f1f0;
  color: #7c818a;
}

.product-cell {
  display: flex;
  align-items: center;
  gap: 10px;
}

.product-thumb {
  flex: 0 0 42px;
  width: 42px;
  height: 42px;
  border-radius: 8px;
  overflow: hidden;
}

.product-info {
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.product-info strong {
  color: #2c2320;
  font-size: 13px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.product-info span {
  color: #9a8f88;
  font-size: 11.5px;
}

.product-info .product-sku-name {
  color: #c2410c;
  font-weight: 600;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.price-cell {
  color: #e53935;
  font-size: 14px;
  font-weight: 800;
}

.stats-cell {
  display: flex;
  justify-content: center;
  gap: 6px;
  color: #5c4a40;
  font-size: 13px;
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
