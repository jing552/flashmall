<script setup lang="ts">
import { computed, nextTick, onMounted, reactive, ref } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage, type FormInstance, type FormRules } from 'element-plus'
import {
  adminCreateProductApi,
  adminGetProductApi,
  adminListProductsApi,
  adminUpdateProductApi,
  adminUpdateProductStatusApi,
  adminUpdateSkuInventoryApi,
} from '../../api/admin'
import {
  sellerBatchAdjustStockApi,
  sellerBatchUpdateProductStatusApi,
  sellerCreateProductApi,
  sellerGetProductApi,
  sellerListProductsApi,
  sellerUpdateProductApi,
  sellerUpdateProductStatusApi,
  sellerUpdateSkuInventoryApi,
} from '../../api/seller'
import { listCategoriesApi } from '../../api/catalog'
import { getErrorMessage } from '../../api/http'
import { getSellerShopSettingsApi } from '../../api/returns'
import ImageUploadField from '../../components/ImageUploadField.vue'
import ProductImage from '../../components/ProductImage.vue'
import { confirmDialog } from '../../utils/dialog'
import { formatDateTime, formatMoney, productStatusClass, productStatusLabel } from '../../utils/format'
import type { SkuPayload } from '../../api/admin'
import type { Category, Product, ProductSku } from '../../types'

const PAGE_SIZE = 10
const MAX_SKUS = 50
const route = useRoute()
const isSellerMode = computed(() => route.path.startsWith('/seller'))

const categories = ref<Category[]>([])
const filters = reactive<{ categoryId: number | '' | undefined; status: string; keyword: string }>({
  categoryId: '',
  status: '',
  keyword: '',
})
const applied = reactive<{ categoryId: number | '' | undefined; status: string; keyword: string }>({
  categoryId: '',
  status: '',
  keyword: '',
})

const products = ref<Product[]>([])
const total = ref(0)
const page = ref(1)
const loading = ref(false)
const loaded = ref(false)
const errorMessage = ref('')
const statusBusyId = ref<number | null>(null)
const lowStockThreshold = ref(10)
const selectedIds = ref<number[]>([])
const productTableRef = ref<{ clearSelection: () => void } | null>(null)
const batchStockVisible = ref(false)
const batchStockSaving = ref(false)
const batchStockMode = ref<'INCREASE' | 'DECREASE' | 'SET'>('INCREASE')
const batchStockValue = ref(0)

let requestSeq = 0

function handleSelectionChange(rows: Product[]): void {
  selectedIds.value = rows.map((row) => row.id)
}

function clearSelection(): void {
  productTableRef.value?.clearSelection()
  selectedIds.value = []
}

function isLowStock(product: Product): boolean {
  if (!isSellerMode.value) return false
  return (product.skus ?? []).some(
    (sku) => sku.enabled && Number(sku.stock) <= lowStockThreshold.value,
  )
}

async function loadShopSettings(): Promise<void> {
  if (!isSellerMode.value) return
  try {
    const settings = await getSellerShopSettingsApi()
    lowStockThreshold.value = Number(settings.lowStockThreshold ?? 10)
  } catch {
    // 预警阈值加载失败时沿用默认值，不阻塞商品列表
  }
}

function normalizeCategoryId(value: number | '' | undefined): number | undefined {
  return typeof value === 'number' ? value : undefined
}

async function loadCategories() {
  try {
    categories.value = await listCategoriesApi()
  } catch {
    categories.value = []
  }
}

async function loadProducts() {
  const seq = ++requestSeq
  if (products.value.length === 0) loaded.value = false
  loading.value = true
  errorMessage.value = ''
  try {
    const categoryId = normalizeCategoryId(applied.categoryId)
    const query = {
      page: page.value,
      size: PAGE_SIZE,
      ...(categoryId !== undefined ? { categoryId } : {}),
      ...(applied.status ? { status: applied.status } : {}),
      ...(applied.keyword ? { keyword: applied.keyword } : {}),
    }
    const result = isSellerMode.value
      ? await sellerListProductsApi(query)
      : await adminListProductsApi(query)
    if (seq !== requestSeq) return
    products.value = result.records
    total.value = result.total
    loaded.value = true
    if (result.records.length === 0 && result.total > 0 && page.value > 1) {
      page.value = Math.max(1, Math.ceil(result.total / PAGE_SIZE))
      void loadProducts()
    }
  } catch (error) {
    if (seq !== requestSeq) return
    products.value = []
    total.value = 0
    loaded.value = true
    errorMessage.value = getErrorMessage(error, '商品加载失败，请稍后重试')
  } finally {
    if (seq === requestSeq) loading.value = false
  }
}

onMounted(() => {
  void loadCategories()
  void loadShopSettings()
  void loadProducts()
})

function handleSearch() {
  applied.categoryId = filters.categoryId
  applied.status = filters.status ?? ''
  applied.keyword = filters.keyword.trim()
  page.value = 1
  void loadProducts()
}

function handleReset() {
  filters.categoryId = ''
  filters.status = ''
  filters.keyword = ''
  applied.categoryId = ''
  applied.status = ''
  applied.keyword = ''
  page.value = 1
  void loadProducts()
}

function handlePageChange(nextPage: number) {
  page.value = nextPage
  void loadProducts()
}

// ---------- 新增 / 编辑商品（含多规格 SKU） ----------
interface SpecGroupForm {
  name: string
  values: string
}

interface SkuFormRow {
  key: string
  specs: Array<{ name: string; value: string }>
  price: number | undefined
  stock: number | undefined
  imageUrl: string
}

const productDialogVisible = ref(false)
const productMode = ref<'create' | 'edit'>('create')
const editingId = ref<number | null>(null)
const savingProduct = ref(false)
const productFormRef = ref<FormInstance>()

const productForm = reactive<{
  categoryId: number | undefined
  name: string
  description: string
  imageUrl: string
}>({
  categoryId: undefined,
  name: '',
  description: '',
  imageUrl: '',
})

const specGroups = ref<SpecGroupForm[]>([])
const specGroupsDirty = ref(false)
const skuRows = ref<SkuFormRow[]>([])

const productRules = computed<FormRules>(() => ({
  categoryId: [{ required: true, message: '请选择商品分类', trigger: 'change' }],
  name: [
    { required: true, whitespace: true, message: '请输入商品名称', trigger: 'blur' },
    { max: 120, message: '商品名称不能超过 120 个字符', trigger: 'blur' },
  ],
  imageUrl: [{ max: 500, message: '图片地址不能超过 500 个字符', trigger: 'blur' }],
  description: [{ max: 2000, message: '商品描述不能超过 2000 个字符', trigger: 'blur' }],
}))

function skuKey(specs: Array<{ name: string; value: string }>): string {
  return [...specs]
    .sort((left, right) => left.name.localeCompare(right.name, 'zh-Hans-CN'))
    .map((spec) => `${spec.name}=${spec.value}`)
    .join('\u001f')
}

function parseGroupValues(raw: string): string[] {
  const seen = new Set<string>()
  const values: string[] = []
  for (const part of raw.split(/[,，、\n]/)) {
    const value = part.trim()
    if (value && !seen.has(value)) {
      seen.add(value)
      values.push(value)
    }
  }
  return values
}

function skuToFormRow(sku: ProductSku): SkuFormRow {
  const specs = (sku.specs ?? []).map((spec) => ({ name: spec.name, value: spec.value }))
  return {
    key: skuKey(specs),
    specs,
    price: Number(sku.price),
    stock: Number(sku.stock),
    imageUrl: sku.imageUrl ?? '',
  }
}

function deriveSpecGroups(rows: SkuFormRow[]): SpecGroupForm[] {
  const groups: Array<{ name: string; values: string[] }> = []
  const index = new Map<string, number>()
  for (const row of rows) {
    for (const spec of row.specs) {
      let groupIndex = index.get(spec.name)
      if (groupIndex === undefined) {
        groupIndex = groups.length
        index.set(spec.name, groupIndex)
        groups.push({ name: spec.name, values: [] })
      }
      if (!groups[groupIndex].values.includes(spec.value)) {
        groups[groupIndex].values.push(spec.value)
      }
    }
  }
  return groups.map((group) => ({ name: group.name, values: group.values.join(', ') }))
}

function skuRowLabel(row: SkuFormRow): string {
  if (row.specs.length === 0) return '默认规格'
  return row.specs.map((spec) => `${spec.name}：${spec.value}`).join(' / ')
}

function markSpecGroupsDirty() {
  specGroupsDirty.value = true
}

function addSpecGroup() {
  if (specGroups.value.length >= 5) {
    ElMessage.warning('单个商品最多设置 5 个规格属性，请精简一下')
    return
  }
  specGroups.value.push({ name: '', values: '' })
  specGroupsDirty.value = true
}

function removeSpecGroup(index: number) {
  specGroups.value.splice(index, 1)
  specGroupsDirty.value = true
}

function generateSkus(): boolean {
  const parsedGroups: Array<{ name: string; values: string[] }> = []
  const names = new Set<string>()
  for (const group of specGroups.value) {
    const name = group.name.trim()
    const values = parseGroupValues(group.values)
    if (!name && values.length === 0) continue
    if (!name || values.length === 0) {
      ElMessage.warning('请填写完整的规格属性名称和规格值')
      return false
    }
    if (names.has(name)) {
      ElMessage.warning('规格属性名称不能重复，请调整')
      return false
    }
    names.add(name)
    parsedGroups.push({ name, values })
  }

  if (parsedGroups.length === 0) {
    if (skuRows.value.length === 1 && skuRows.value[0].specs.length === 0) {
      specGroupsDirty.value = false
      return true
    }
    const previous = skuRows.value[0]
    skuRows.value = [
      {
        key: '',
        specs: [],
        price: previous?.price,
        stock: previous?.stock ?? 0,
        imageUrl: previous?.imageUrl ?? '',
      },
    ]
    specGroupsDirty.value = false
    return true
  }

  let generated: Array<{ specs: Array<{ name: string; value: string }>; key: string }> = [
    { specs: [], key: '' },
  ]
  for (const group of parsedGroups) {
    const next: typeof generated = []
    for (const combo of generated) {
      for (const value of group.values) {
        const specs = [...combo.specs, { name: group.name, value }]
        next.push({ specs, key: skuKey(specs) })
      }
    }
    generated = next
  }
  if (generated.length > MAX_SKUS) {
    ElMessage.warning(`规格组合超过 ${MAX_SKUS} 个，请减少规格值后再试`)
    return false
  }

  const existingByKey = new Map(skuRows.value.map((row) => [row.key, row]))
  const fallbackPrice = skuRows.value.find((row) => row.price != null)?.price
  skuRows.value = generated.map((combo) => {
    const previous = existingByKey.get(combo.key)
    if (previous) {
      return {
        ...previous,
        key: combo.key,
        specs: combo.specs,
        imageUrl: previous.imageUrl ?? '',
      }
    }
    return {
      key: combo.key,
      specs: combo.specs,
      price: fallbackPrice,
      stock: 0,
      imageUrl: '',
    }
  })
  specGroupsDirty.value = false
  return true
}

function openCreate() {
  productMode.value = 'create'
  editingId.value = null
  const presetCategoryId = normalizeCategoryId(applied.categoryId)
  Object.assign(productForm, {
    categoryId: presetCategoryId,
    name: '',
    description: '',
    imageUrl: '',
  })
  specGroups.value = []
  specGroupsDirty.value = false
  skuRows.value = [{ key: '', specs: [], price: undefined, stock: undefined, imageUrl: '' }]
  productDialogVisible.value = true
  nextTick(() => productFormRef.value?.clearValidate())
}

function openEdit(product: Product) {
  productMode.value = 'edit'
  editingId.value = product.id
  Object.assign(productForm, {
    categoryId: product.categoryId,
    name: product.name,
    description: product.description ?? '',
    imageUrl: product.imageUrl ?? '',
  })
  const rows = (product.skus ?? []).filter((sku) => sku.enabled).map(skuToFormRow)
  skuRows.value =
    rows.length > 0
      ? rows
      : [
          {
            key: '',
            specs: [],
            price: Number(product.price),
            stock: Number(product.stock),
            imageUrl: '',
          },
        ]
  specGroups.value = deriveSpecGroups(rows)
  specGroupsDirty.value = false
  productDialogVisible.value = true
  nextTick(() => productFormRef.value?.clearValidate())
}

async function saveProduct() {
  if (savingProduct.value) return
  const valid = await productFormRef.value?.validate().catch(() => false)
  if (!valid) return
  if (productForm.categoryId === undefined) return
  if (specGroupsDirty.value && !generateSkus()) return
  if (skuRows.value.length === 0) {
    ElMessage.warning('请至少设置一个商品规格')
    return
  }
  if (skuRows.value.length > MAX_SKUS) {
    ElMessage.warning(`每个商品最多设置 ${MAX_SKUS} 个规格，请精简一下`)
    return
  }
  for (const row of skuRows.value) {
    if (row.price == null || !Number.isFinite(Number(row.price)) || Number(row.price) < 0.01) {
      ElMessage.warning(`请填写「${skuRowLabel(row)}」的价格（需大于 0）`)
      return
    }
    if (row.stock == null || !Number.isFinite(Number(row.stock)) || Number(row.stock) < 0) {
      ElMessage.warning(`请填写「${skuRowLabel(row)}」的库存（不能小于 0）`)
      return
    }
  }
  const skus: SkuPayload[] = skuRows.value.map((row) => ({
    specs: row.specs.map((spec) => ({ name: spec.name, value: spec.value })),
    price: Number(row.price),
    stock: Number(row.stock),
    imageUrl: row.imageUrl.trim(),
  }))
  const minPrice = Math.min(...skus.map((sku) => sku.price))
  const totalStock = skus.reduce((sum, sku) => sum + sku.stock, 0)
  const common = {
    categoryId: productForm.categoryId,
    name: productForm.name.trim(),
    description: productForm.description.trim(),
    imageUrl: productForm.imageUrl.trim(),
    price: minPrice,
    skus,
  }
  savingProduct.value = true
  try {
    if (productMode.value === 'create') {
      const createPayload = { ...common, stock: totalStock }
      if (isSellerMode.value) {
        await sellerCreateProductApi(createPayload)
      } else {
        await adminCreateProductApi(createPayload)
      }
      ElMessage.success({ message: '商品已创建（默认下架），请上架后才会在前台展示', duration: 4000 })
    } else {
      if (editingId.value === null) return
      if (isSellerMode.value) {
        await sellerUpdateProductApi(editingId.value, common)
      } else {
        await adminUpdateProductApi(editingId.value, common)
      }
      ElMessage.success('商品信息与规格已更新')
    }
    productDialogVisible.value = false
    await loadProducts()
  } catch (error) {
    ElMessage.error(getErrorMessage(error, productMode.value === 'create' ? '创建商品失败' : '更新商品失败'))
  } finally {
    savingProduct.value = false
  }
}

// ---------- 调整规格库存 ----------
interface InventoryRow {
  skuId: number
  label: string
  price: number
  stock: number | undefined
  originalStock: number
}

const inventoryVisible = ref(false)
const inventoryProduct = ref<Product | null>(null)
const inventoryRows = ref<InventoryRow[]>([])
const inventoryLoading = ref(false)
const inventoryError = ref('')
const inventorySaving = ref(false)

async function loadInventoryRows(productId: number) {
  inventoryLoading.value = true
  inventoryError.value = ''
  try {
    const detail = isSellerMode.value
      ? await sellerGetProductApi(productId)
      : await adminGetProductApi(productId)
    if (inventoryProduct.value?.id !== productId) return
    inventoryProduct.value = detail
    inventoryRows.value = (detail.skus ?? [])
      .filter((sku) => sku.enabled)
      .map((sku) => ({
        skuId: sku.id,
        label: sku.specSummary || '默认规格',
        price: Number(sku.price),
        stock: Number(sku.stock),
        originalStock: Number(sku.stock),
      }))
  } catch (error) {
    if (inventoryProduct.value?.id === productId) {
      inventoryError.value = getErrorMessage(error, '规格库存加载失败，请稍后重试')
    }
  } finally {
    if (inventoryProduct.value?.id === productId) {
      inventoryLoading.value = false
    }
  }
}

async function openInventory(product: Product) {
  inventoryProduct.value = product
  inventoryRows.value = []
  inventoryVisible.value = true
  await loadInventoryRows(product.id)
}

function retryInventory() {
  if (inventoryProduct.value) {
    void loadInventoryRows(inventoryProduct.value.id)
  }
}

async function saveInventory() {
  if (!inventoryProduct.value || inventorySaving.value) return
  if (inventoryRows.value.length === 0) {
    ElMessage.warning('当前商品暂无可调整的规格')
    return
  }
  for (const row of inventoryRows.value) {
    if (row.stock == null || !Number.isFinite(Number(row.stock)) || Number(row.stock) < 0) {
      ElMessage.warning(`请填写「${row.label}」的正确库存（不能小于 0）`)
      return
    }
  }
  const changed = inventoryRows.value.filter((row) => Number(row.stock) !== row.originalStock)
  if (changed.length === 0) {
    ElMessage.info('规格库存没有变化')
    inventoryVisible.value = false
    return
  }
  inventorySaving.value = true
  try {
    for (const row of changed) {
      const stock = Number(row.stock)
      if (isSellerMode.value) {
        await sellerUpdateSkuInventoryApi(inventoryProduct.value.id, row.skuId, stock)
      } else {
        await adminUpdateSkuInventoryApi(inventoryProduct.value.id, row.skuId, stock)
      }
      row.originalStock = stock
    }
    ElMessage.success('规格库存已更新')
    inventoryVisible.value = false
    await loadProducts()
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '更新规格库存失败'))
    await loadInventoryRows(inventoryProduct.value.id).catch(() => undefined)
    await loadProducts()
  } finally {
    inventorySaving.value = false
  }
}

// ---------- 批量操作 ----------
async function handleBatchStatus(status: 'ON_SALE' | 'OFF_SHELF') {
  if (!isSellerMode.value || selectedIds.value.length === 0) return
  const label = status === 'ON_SALE' ? '上架' : '下架'
  const ok = await confirmDialog(
    `确定批量${label}选中的 ${selectedIds.value.length} 个商品吗？`,
    `批量${label}商品`,
    status === 'OFF_SHELF' ? 'warning' : 'info',
  )
  if (!ok) return
  try {
    const result = await sellerBatchUpdateProductStatusApi(selectedIds.value, status)
    ElMessage.success(`已${label} ${result.updated} 个商品`)
    clearSelection()
    await loadProducts()
  } catch (error) {
    ElMessage.error(getErrorMessage(error, `批量${label}商品失败`))
  }
}

function openBatchStock() {
  if (!isSellerMode.value || selectedIds.value.length === 0) return
  batchStockMode.value = 'INCREASE'
  batchStockValue.value = 10
  batchStockVisible.value = true
}

async function submitBatchStock() {
  if (batchStockSaving.value || selectedIds.value.length === 0) return
  const value = Number(batchStockValue.value)
  if (!Number.isFinite(value) || value < 0 || !Number.isInteger(value)) {
    ElMessage.warning('请填写正确的库存数值（不小于 0 的整数）')
    return
  }
  const modeLabel =
    batchStockMode.value === 'INCREASE'
      ? `每个启用规格库存 +${value}`
      : batchStockMode.value === 'DECREASE'
        ? `每个启用规格库存 -${value}（最低为 0）`
        : `每个启用规格库存统一设为 ${value}`
  const ok = await confirmDialog(
    `确定对选中的 ${selectedIds.value.length} 个商品执行：${modeLabel} 吗？`,
    '批量调整库存',
    'warning',
  )
  if (!ok) return
  batchStockSaving.value = true
  try {
    const result = await sellerBatchAdjustStockApi(
      selectedIds.value,
      batchStockMode.value,
      value,
    )
    ElMessage.success(
      `已处理 ${result.updatedProducts} 个商品，更新 ${result.updatedSkus} 个规格库存`,
    )
    batchStockVisible.value = false
    clearSelection()
    await loadProducts()
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '批量调整库存失败，请稍后重试'))
  } finally {
    batchStockSaving.value = false
  }
}

// ---------- 上架 / 下架 ----------
async function handleToggleStatus(product: Product) {
  if (statusBusyId.value !== null) return
  const nextStatus = product.status === 'ON_SALE' ? 'OFF_SHELF' : 'ON_SALE'
  const isOnSale = nextStatus === 'ON_SALE'
  const ok = await confirmDialog(
    isOnSale
      ? '确定上架该商品吗？上架后将在商城展示。'
      : '确定下架该商品吗？下架后买家将无法购买。',
    isOnSale ? '上架商品' : '下架商品',
    isOnSale ? 'info' : 'warning',
  )
  if (!ok) return
  statusBusyId.value = product.id
  try {
    if (isSellerMode.value) {
      await sellerUpdateProductStatusApi(product.id, nextStatus)
    } else {
      await adminUpdateProductStatusApi(product.id, nextStatus)
    }
    ElMessage.success(isOnSale ? '商品已上架' : '商品已下架')
    await loadProducts()
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '修改商品状态失败'))
  } finally {
    statusBusyId.value = null
  }
}
</script>

<template>
  <div class="admin-page">
    <div class="admin-page-head">
      <div>
        <h2>{{ isSellerMode ? '商品管理' : '商品管理' }}</h2>
        <p v-if="isSellerMode">管理本店铺商品信息、多规格 SKU、规格库存与上下架状态；卖家上架商品可直接在前台展示</p>
        <p v-else>维护平台商品信息、多规格 SKU、规格库存与上下架状态；新建商品默认为下架</p>
      </div>
      <div class="head-actions">
        <template v-if="isSellerMode">
          <el-button
            :disabled="selectedIds.length === 0"
            data-testid="seller-batch-on-sale"
            @click="handleBatchStatus('ON_SALE')"
          >
            批量上架{{ selectedIds.length ? `（${selectedIds.length}）` : '' }}
          </el-button>
          <el-button
            :disabled="selectedIds.length === 0"
            data-testid="seller-batch-off-shelf"
            @click="handleBatchStatus('OFF_SHELF')"
          >
            批量下架{{ selectedIds.length ? `（${selectedIds.length}）` : '' }}
          </el-button>
          <el-button
            :disabled="selectedIds.length === 0"
            data-testid="seller-batch-stock"
            @click="openBatchStock"
          >
            批量调库存
          </el-button>
        </template>
        <el-button type="primary" round @click="openCreate">+ 新增商品</el-button>
      </div>
    </div>

    <div class="fm-card admin-filter-card">
      <el-form :inline="true" class="filter-form" @submit.prevent>
        <el-form-item label="商品分类">
          <el-select v-model="filters.categoryId" placeholder="全部分类" clearable style="width: 150px">
            <el-option v-for="category in categories" :key="category.id" :label="category.name" :value="category.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="商品状态">
          <el-select v-model="filters.status" placeholder="全部状态" clearable style="width: 130px">
            <el-option label="在售" value="ON_SALE" />
            <el-option label="已下架" value="OFF_SHELF" />
          </el-select>
        </el-form-item>
        <el-form-item label="商品名称">
          <el-input
            v-model="filters.keyword"
            placeholder="输入商品名称关键字"
            clearable
            style="width: 200px"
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
      <h3>商品加载失败</h3>
      <p>{{ errorMessage }}</p>
      <el-button type="primary" round @click="loadProducts">重新加载</el-button>
    </div>

    <div v-else class="fm-card admin-table-card">
      <div v-if="loading && !loaded" class="table-loading">
        <el-skeleton animated :rows="6" />
      </div>
      <template v-else>
        <div class="table-scroll">
          <el-table
            ref="productTableRef"
            v-loading="loading"
            :data="products"
            row-key="id"
            empty-text="暂无商品数据"
            style="width: 100%"
            @selection-change="handleSelectionChange"
          >
            <el-table-column v-if="isSellerMode" type="selection" width="44" />
            <el-table-column label="商品" min-width="220">
              <template #default="{ row }">
                <div class="product-cell">
                  <div class="product-cell-thumb">
                    <ProductImage :src="row.imageUrl" :alt="row.name" />
                  </div>
                  <div class="product-cell-info">
                    <strong>{{ row.name }}</strong>
                    <span>{{ row.description || '暂无描述' }}</span>
                  </div>
                </div>
              </template>
            </el-table-column>
            <el-table-column label="分类" min-width="96">
              <template #default="{ row }">{{ row.categoryName || '—' }}</template>
            </el-table-column>
            <el-table-column v-if="!isSellerMode" label="所属店铺" min-width="130">
              <template #default="{ row }">
                <span class="shop-name-text">{{ row.shopName || '—' }}</span>
              </template>
            </el-table-column>
            <el-table-column label="价格 / 规格" width="126" align="right">
              <template #default="{ row }">
                <div class="price-cell">
                  <span class="price-text">{{ formatMoney(row.price) }}</span>
                  <small v-if="row.skus && row.skus.length > 0" class="sku-count-text">
                    {{ row.skus.length > 1 ? `${row.skus.length} 个规格` : '单规格' }}
                  </small>
                </div>
              </template>
            </el-table-column>
            <el-table-column label="库存" width="108" align="center">
              <template #default="{ row }">
                <div class="stock-cell">
                  <span :class="{ 'stock-zero': row.stock <= 0 }">{{ row.stock }}</span>
                  <el-tag
                    v-if="isLowStock(row as Product)"
                    size="small"
                    type="danger"
                    effect="plain"
                    data-testid="low-stock-tag"
                  >
                    低库存
                  </el-tag>
                </div>
              </template>
            </el-table-column>
            <el-table-column label="状态" width="88" align="center">
              <template #default="{ row }">
                <span class="status-pill" :class="productStatusClass(row.status)">
                  {{ productStatusLabel(row.status) }}
                </span>
              </template>
            </el-table-column>
            <el-table-column label="更新时间" min-width="150">
              <template #default="{ row }">{{ formatDateTime(row.updatedAt) }}</template>
            </el-table-column>
            <el-table-column label="操作" width="206" fixed="right">
              <template #default="{ row }">
                <el-button link type="primary" @click="openEdit(row as Product)">编辑</el-button>
                <el-button link type="primary" @click="openInventory(row as Product)">调整库存</el-button>
                <el-button
                  v-if="row.status === 'ON_SALE'"
                  size="small"
                  round
                  :loading="statusBusyId === row.id"
                  :disabled="statusBusyId !== null"
                  @click="handleToggleStatus(row as Product)"
                >
                  下架
                </el-button>
                <el-button
                  v-else
                  type="primary"
                  size="small"
                  round
                  :loading="statusBusyId === row.id"
                  :disabled="statusBusyId !== null"
                  @click="handleToggleStatus(row as Product)"
                >
                  上架
                </el-button>
              </template>
            </el-table-column>
          </el-table>
        </div>

        <div v-if="total > 0" class="admin-pagination">
          <span class="muted">共 {{ total }} 件商品</span>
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
      v-model="productDialogVisible"
      :title="productMode === 'create' ? '新增商品' : '编辑商品'"
      width="min(980px, 94vw)"
      :close-on-click-modal="false"
      :show-close="!savingProduct"
    >
      <el-form
        ref="productFormRef"
        :model="productForm"
        :rules="productRules"
        label-width="88px"
        @submit.prevent
      >
        <el-form-item label="商品分类" prop="categoryId">
          <el-select v-model="productForm.categoryId" placeholder="请选择分类" style="width: 100%">
            <el-option v-for="category in categories" :key="category.id" :label="category.name" :value="category.id" />
          </el-select>
          <div v-if="categories.length === 0" class="form-hint">
            暂无可选分类，请先到「分类管理」创建分类。
          </div>
        </el-form-item>

        <el-form-item label="商品名称" prop="name">
          <el-input v-model="productForm.name" maxlength="120" show-word-limit placeholder="请输入商品名称" />
        </el-form-item>

        <el-form-item label="商品主图" prop="imageUrl">
          <ImageUploadField
            v-model="productForm.imageUrl"
            placeholder="选填，填写图片地址或点击右侧上传图片"
          />
        </el-form-item>

        <el-form-item label="商品描述" prop="description">
          <el-input
            v-model="productForm.description"
            type="textarea"
            :rows="3"
            maxlength="2000"
            show-word-limit
            placeholder="选填，介绍商品卖点与规格"
          />
        </el-form-item>

        <el-form-item label="规格属性">
          <div class="spec-editor">
            <p class="form-hint spec-tip">
              选填。可添加多个属性（如「键位」填 86键, 68键；「颜色」填 黑色, 白色），点击「生成规格组合」后为每个组合设置价格与库存。
            </p>
            <div v-for="(group, index) in specGroups" :key="index" class="spec-group-row">
              <el-input
                v-model="group.name"
                maxlength="20"
                placeholder="属性名，如：颜色"
                style="width: 160px"
                @input="markSpecGroupsDirty"
              />
              <el-input
                v-model="group.values"
                maxlength="300"
                placeholder="属性值用逗号分隔，如：黑色, 白色"
                @input="markSpecGroupsDirty"
              />
              <el-button text type="danger" :disabled="savingProduct" @click="removeSpecGroup(index)">
                删除属性
              </el-button>
            </div>
            <div class="spec-editor-actions">
              <el-button size="small" round :disabled="savingProduct" @click="addSpecGroup">
                + 添加规格属性
              </el-button>
              <el-button size="small" type="primary" plain round :disabled="savingProduct" @click="generateSkus">
                生成规格组合
              </el-button>
              <span v-if="specGroupsDirty" class="dirty-hint">规格属性已修改，请点击「生成规格组合」</span>
              <span v-else-if="specGroups.length === 0" class="spec-empty-hint">不添加属性时按单个默认规格销售</span>
            </div>
          </div>
        </el-form-item>

        <el-form-item label="规格 SKU">
          <div class="sku-editor">
            <el-table :data="skuRows" size="small" border class="sku-table" empty-text="请先生成规格组合">
              <el-table-column label="规格组合" min-width="180">
                <template #default="{ row }">
                  <span class="sku-combo">{{ skuRowLabel(row as SkuFormRow) }}</span>
                </template>
              </el-table-column>
              <el-table-column label="价格（元）" width="150">
                <template #default="{ row }">
                  <el-input-number
                    v-model="row.price"
                    :min="0.01"
                    :max="99999999.99"
                    :precision="2"
                    :step="1"
                    :controls="false"
                    placeholder="价格"
                    style="width: 100%"
                  />
                </template>
              </el-table-column>
              <el-table-column label="库存（件）" width="130">
                <template #default="{ row }">
                  <el-input-number
                    v-model="row.stock"
                    :min="0"
                    :max="99999999"
                    :precision="0"
                    :step="1"
                    :controls="false"
                    placeholder="库存"
                    style="width: 100%"
                  />
                </template>
              </el-table-column>
              <el-table-column label="规格图片（选填）" min-width="200">
                <template #default="{ row }">
                  <ImageUploadField
                    v-model="row.imageUrl"
                    compact
                    placeholder="留空使用商品主图"
                  />
                </template>
              </el-table-column>
            </el-table>
            <p class="form-hint">
              共 {{ skuRows.length }} 个 SKU；商品售价将取启用规格中的最低价（当前最低价：{{
                skuRows.length > 0 && skuRows.some((row) => row.price != null)
                  ? formatMoney(Math.min(...skuRows.filter((row) => row.price != null).map((row) => Number(row.price))) || 0)
                  : '待填写'
              }}），总库存为各规格库存之和。
            </p>
          </div>
        </el-form-item>

        <el-alert
          v-if="productMode === 'create'"
          type="info"
          :closable="false"
          show-icon
          title="新建商品默认为下架状态，请在商品列表中点击「上架」后才会在前台展示。"
        />
      </el-form>
      <template #footer>
        <el-button :disabled="savingProduct" @click="productDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="savingProduct" @click="saveProduct">
          {{ productMode === 'create' ? '创建商品' : '保存修改' }}
        </el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="batchStockVisible" title="批量调整库存" width="440px">
      <p class="batch-stock-tip">
        将对选中的 <strong>{{ selectedIds.length }}</strong> 个商品下全部启用规格统一调整库存；每个规格独立计算，减少时最低为 0。
      </p>
      <el-form label-position="top" @submit.prevent>
        <el-form-item label="调整方式">
          <el-radio-group v-model="batchStockMode">
            <el-radio-button value="INCREASE">增加</el-radio-button>
            <el-radio-button value="DECREASE">减少</el-radio-button>
            <el-radio-button value="SET">统一设为</el-radio-button>
          </el-radio-group>
        </el-form-item>
        <el-form-item :label="batchStockMode === 'SET' ? '目标库存（每规格）' : '调整数量（每规格）'">
          <el-input-number
            v-model="batchStockValue"
            :min="0"
            :max="99999999"
            :precision="0"
            controls-position="right"
            style="width: 180px"
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button round :disabled="batchStockSaving" @click="batchStockVisible = false">取消</el-button>
        <el-button
          type="primary"
          round
          :loading="batchStockSaving"
          data-testid="seller-batch-stock-submit"
          @click="submitBatchStock"
        >
          确认调整
        </el-button>
      </template>
    </el-dialog>

    <el-dialog
      v-model="inventoryVisible"
      title="调整规格库存"
      width="min(620px, 94vw)"
      :close-on-click-modal="false"
      :show-close="!inventorySaving"
    >
      <div v-if="inventoryLoading" class="dialog-loading">
        <el-skeleton animated :rows="3" />
      </div>
      <div v-else-if="inventoryError" class="state-card error-state compact">
        <p>{{ inventoryError }}</p>
        <el-button type="primary" round @click="retryInventory">重新加载</el-button>
      </div>
      <template v-else>
        <div class="inventory-product">
          <div class="inventory-thumb">
            <ProductImage :src="inventoryProduct?.imageUrl" :alt="inventoryProduct?.name" />
          </div>
          <div class="inventory-info">
            <strong>{{ inventoryProduct?.name }}</strong>
            <span>当前总库存：{{ inventoryProduct?.stock ?? 0 }} 件 · 共 {{ inventoryRows.length }} 个规格</span>
          </div>
        </div>
        <el-empty v-if="inventoryRows.length === 0" description="暂无可调整的规格" :image-size="64" />
        <div v-else class="inventory-sku-list">
          <div v-for="row in inventoryRows" :key="row.skuId" class="inventory-sku-row">
            <div class="inventory-sku-info">
              <strong>{{ row.label }}</strong>
              <span>{{ formatMoney(row.price) }}</span>
            </div>
            <div class="inventory-sku-input">
              <el-input-number
                v-model="row.stock"
                :min="0"
                :max="99999999"
                :precision="0"
                :step="1"
                controls-position="right"
                style="width: 150px"
              />
              <span class="unit-text">件</span>
            </div>
          </div>
        </div>
        <p class="form-hint">每个规格独立管理库存；保存后仅更新修改过的规格，买家前台按规格实时校验库存。</p>
      </template>
      <template #footer>
        <el-button :disabled="inventorySaving" @click="inventoryVisible = false">取消</el-button>
        <el-button
          type="primary"
          :loading="inventorySaving"
          :disabled="inventoryLoading || Boolean(inventoryError) || inventoryRows.length === 0"
          @click="saveInventory"
        >
          保存库存
        </el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.head-actions {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
}

.stock-cell {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 4px;
}

.batch-stock-tip {
  margin: 0 0 14px;
  color: #6b5a50;
  font-size: 13px;
  line-height: 1.6;
}

.product-cell {
  display: flex;
  align-items: center;
  gap: 10px;
  min-width: 0;
}

.product-cell-thumb {
  flex: 0 0 48px;
  width: 48px;
  height: 48px;
  border-radius: 10px;
  overflow: hidden;
}

.product-cell-info {
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.product-cell-info strong {
  font-size: 14px;
  color: #2c2320;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.product-cell-info span {
  font-size: 12px;
  color: #9a8f88;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.price-cell {
  display: flex;
  flex-direction: column;
  align-items: flex-end;
  gap: 2px;
}

.price-text {
  color: #f4511e;
  font-weight: 700;
}

.sku-count-text {
  color: #9a8f88;
  font-size: 11px;
  line-height: 1.4;
}

.stock-zero {
  color: #d93a12;
  font-weight: 700;
}

.unit-text {
  margin-left: 8px;
  color: #9a8f88;
  font-size: 13px;
}

.form-hint {
  margin: 6px 0 0;
  color: #9a8f88;
  font-size: 12px;
  line-height: 1.6;
}

.spec-editor {
  width: 100%;
  padding: 12px;
  border: 1px solid #f1e8e2;
  border-radius: 12px;
  background: #fcfaf8;
}

.spec-tip {
  margin: 0 0 10px;
}

.spec-group-row {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 8px;
}

.spec-editor-actions {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
  margin-top: 4px;
}

.dirty-hint {
  color: #d9531e;
  font-size: 12px;
  font-weight: 600;
}

.spec-empty-hint {
  color: #9a8f88;
  font-size: 12px;
}

.sku-editor {
  width: 100%;
}

.sku-table {
  width: 100%;
  border-radius: 10px;
  overflow: hidden;
}

.sku-combo {
  color: #3a302b;
  font-size: 13px;
  font-weight: 600;
  line-height: 1.5;
  word-break: break-word;
}

.inventory-product {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 12px;
  margin-bottom: 16px;
  border-radius: 12px;
  background: #faf7f4;
}

.inventory-thumb {
  flex: 0 0 52px;
  width: 52px;
  height: 52px;
  border-radius: 10px;
  overflow: hidden;
}

.inventory-info {
  display: flex;
  flex-direction: column;
  gap: 3px;
  min-width: 0;
}

.inventory-info strong {
  color: #2c2320;
  font-size: 14px;
}

.inventory-info span {
  color: #9a8f88;
  font-size: 13px;
}

.inventory-sku-list {
  display: flex;
  flex-direction: column;
  gap: 10px;
  margin-bottom: 12px;
}

.inventory-sku-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding: 10px 12px;
  border: 1px solid #f1e8e2;
  border-radius: 10px;
  background: #fff;
}

.inventory-sku-info {
  display: flex;
  flex-direction: column;
  gap: 2px;
  min-width: 0;
}

.inventory-sku-info strong {
  color: #2c2320;
  font-size: 13px;
  line-height: 1.5;
  word-break: break-word;
}

.inventory-sku-info span {
  color: #f4511e;
  font-size: 12px;
  font-weight: 600;
}

.inventory-sku-input {
  flex: 0 0 auto;
  display: flex;
  align-items: center;
}

.dialog-loading {
  padding: 8px 0;
}

.shop-name-text {
  color: #5c4a40;
  font-size: 13px;
  font-weight: 600;
}

@media (max-width: 640px) {
  .spec-group-row {
    flex-wrap: wrap;
  }

  .inventory-sku-row {
    flex-wrap: wrap;
  }
}
</style>
