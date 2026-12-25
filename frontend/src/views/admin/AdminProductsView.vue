<script setup lang="ts">
import { computed, nextTick, onMounted, reactive, ref } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage, type FormInstance, type FormRules } from 'element-plus'
import {
  adminCreateProductApi,
  adminGetInventoryApi,
  adminListProductsApi,
  adminUpdateInventoryApi,
  adminUpdateProductApi,
  adminUpdateProductStatusApi,
} from '../../api/admin'
import {
  sellerCreateProductApi,
  sellerGetInventoryApi,
  sellerListProductsApi,
  sellerUpdateInventoryApi,
  sellerUpdateProductApi,
  sellerUpdateProductStatusApi,
} from '../../api/seller'
import { listCategoriesApi } from '../../api/catalog'
import { getErrorMessage } from '../../api/http'
import ProductImage from '../../components/ProductImage.vue'
import { confirmDialog } from '../../utils/dialog'
import { formatDateTime, formatMoney, productStatusClass, productStatusLabel } from '../../utils/format'
import type { Category, Product } from '../../types'

const PAGE_SIZE = 10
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

let requestSeq = 0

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

// ---------- 新增 / 编辑商品 ----------
const productDialogVisible = ref(false)
const productMode = ref<'create' | 'edit'>('create')
const editingId = ref<number | null>(null)
const savingProduct = ref(false)
const productFormRef = ref<FormInstance>()

interface ProductFormState {
  categoryId: number | undefined
  name: string
  description: string
  imageUrl: string
  price: number | undefined
  stock: number | undefined
}

const productForm = reactive<ProductFormState>({
  categoryId: undefined,
  name: '',
  description: '',
  imageUrl: '',
  price: undefined,
  stock: undefined,
})

const productRules = computed<FormRules>(() => {
  const base: FormRules = {
    categoryId: [{ required: true, message: '请选择商品分类', trigger: 'change' }],
    name: [
      { required: true, whitespace: true, message: '请输入商品名称', trigger: 'blur' },
      { max: 120, message: '商品名称不能超过 120 个字符', trigger: 'blur' },
    ],
    price: [
      { required: true, type: 'number', message: '请输入商品价格', trigger: 'change' },
      { type: 'number', min: 0.01, max: 99999999.99, message: '价格需在 0.01 至 99999999.99 之间', trigger: 'change' },
    ],
    imageUrl: [{ max: 500, message: '图片地址不能超过 500 个字符', trigger: 'blur' }],
    description: [{ max: 2000, message: '商品描述不能超过 2000 个字符', trigger: 'blur' }],
  }
  if (productMode.value === 'create') {
    return {
      ...base,
      stock: [
        { required: true, type: 'number', message: '请输入初始库存', trigger: 'change' },
        { type: 'number', min: 0, max: 99999999, message: '库存需在 0 至 99999999 之间', trigger: 'change' },
      ],
    }
  }
  return base
})

function openCreate() {
  productMode.value = 'create'
  editingId.value = null
  const presetCategoryId = normalizeCategoryId(applied.categoryId)
  Object.assign(productForm, {
    categoryId: presetCategoryId,
    name: '',
    description: '',
    imageUrl: '',
    price: undefined,
    stock: undefined,
  })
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
    price: Number(product.price),
    stock: undefined,
  })
  productDialogVisible.value = true
  nextTick(() => productFormRef.value?.clearValidate())
}

async function saveProduct() {
  if (savingProduct.value) return
  const valid = await productFormRef.value?.validate().catch(() => false)
  if (!valid) return
  if (productForm.categoryId === undefined || productForm.price == null) return
  const categoryId = productForm.categoryId
  const price = Number(productForm.price)
  const common = {
    categoryId,
    name: productForm.name.trim(),
    description: productForm.description.trim(),
    imageUrl: productForm.imageUrl.trim(),
    price,
  }
  savingProduct.value = true
  try {
    if (productMode.value === 'create') {
      if (productForm.stock == null) return
      if (isSellerMode.value) {
        await sellerCreateProductApi({ ...common, stock: Number(productForm.stock) })
      } else {
        await adminCreateProductApi({ ...common, stock: Number(productForm.stock) })
      }
      ElMessage.success({ message: '商品已创建（默认下架），请上架后才会在前台展示', duration: 4000 })
    } else {
      if (editingId.value === null) return
      if (isSellerMode.value) {
        await sellerUpdateProductApi(editingId.value, common)
      } else {
        await adminUpdateProductApi(editingId.value, common)
      }
      ElMessage.success('商品信息已更新')
    }
    productDialogVisible.value = false
    await loadProducts()
  } catch (error) {
    ElMessage.error(getErrorMessage(error, productMode.value === 'create' ? '创建商品失败' : '更新商品失败'))
  } finally {
    savingProduct.value = false
  }
}

// ---------- 调整库存 ----------
const inventoryVisible = ref(false)
const inventoryProduct = ref<Product | null>(null)
const inventoryLoading = ref(false)
const inventoryError = ref('')
const inventorySaving = ref(false)
const inventoryFormRef = ref<FormInstance>()
const inventoryForm = reactive<{ stock: number | undefined }>({ stock: undefined })
const inventoryRules: FormRules = {
  stock: [
    { required: true, type: 'number', message: '请输入调整后的库存', trigger: 'change' },
    { type: 'number', min: 0, max: 99999999, message: '库存需在 0 至 99999999 之间', trigger: 'change' },
  ],
}

async function openInventory(product: Product) {
  inventoryProduct.value = product
  inventoryForm.stock = undefined
  inventoryError.value = ''
  inventoryVisible.value = true
  inventoryLoading.value = true
  nextTick(() => inventoryFormRef.value?.clearValidate())
  try {
    const data = isSellerMode.value
      ? await sellerGetInventoryApi(product.id)
      : await adminGetInventoryApi(product.id)
    if (inventoryProduct.value?.id === product.id) {
      inventoryForm.stock = data.stock
    }
  } catch (error) {
    if (inventoryProduct.value?.id === product.id) {
      inventoryError.value = getErrorMessage(error, '库存加载失败，请稍后重试')
    }
  } finally {
    if (inventoryProduct.value?.id === product.id) {
      inventoryLoading.value = false
    }
  }
}

function retryInventory() {
  if (inventoryProduct.value) {
    void openInventory(inventoryProduct.value)
  }
}

async function saveInventory() {
  if (!inventoryProduct.value || inventorySaving.value) return
  const valid = await inventoryFormRef.value?.validate().catch(() => false)
  if (!valid) return
  if (inventoryForm.stock == null) return
  inventorySaving.value = true
  try {
    if (isSellerMode.value) {
      await sellerUpdateInventoryApi(inventoryProduct.value.id, Number(inventoryForm.stock))
    } else {
      await adminUpdateInventoryApi(inventoryProduct.value.id, Number(inventoryForm.stock))
    }
    ElMessage.success('库存已更新')
    inventoryVisible.value = false
    await loadProducts()
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '更新库存失败'))
  } finally {
    inventorySaving.value = false
  }
}

// ---------- 上架 / 下架 ----------
async function handleToggleStatus(product: Product) {
  if (statusBusyId.value !== null) return
  const nextStatus = product.status === 'ON_SALE' ? 'OFF_SHELF' : 'ON_SALE'
  const isOnSale = nextStatus === 'ON_SALE'
  const ok = await confirmDialog(
    isOnSale
      ? `确定上架商品「${product.name}」吗？上架后将在前台商城展示。`
      : `确定下架商品「${product.name}」吗？下架后前台将不可购买。`,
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
        <p v-if="isSellerMode">管理本店铺商品信息、库存与上下架状态；卖家上架商品可直接在前台展示</p>
        <p v-else>维护平台商品信息、库存与上下架状态；新建商品默认为下架</p>
      </div>
      <el-button type="primary" round @click="openCreate">+ 新增商品</el-button>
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
          <el-table v-loading="loading" :data="products" empty-text="暂无商品数据" style="width: 100%">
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
            <el-table-column label="价格" width="92" align="right">
              <template #default="{ row }">
                <span class="price-text">{{ formatMoney(row.price) }}</span>
              </template>
            </el-table-column>
            <el-table-column label="库存" width="76" align="center">
              <template #default="{ row }">
                <span :class="{ 'stock-zero': row.stock <= 0 }">{{ row.stock }}</span>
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
      width="620px"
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

        <el-form-item label="商品价格" prop="price">
          <el-input-number
            v-model="productForm.price"
            :min="0.01"
            :max="99999999.99"
            :precision="2"
            :step="1"
            controls-position="right"
            style="width: 220px"
          />
          <span class="unit-text">元</span>
        </el-form-item>

        <el-form-item v-if="productMode === 'create'" label="初始库存" prop="stock">
          <el-input-number
            v-model="productForm.stock"
            :min="0"
            :max="99999999"
            :precision="0"
            :step="1"
            controls-position="right"
            style="width: 220px"
          />
          <span class="unit-text">件</span>
        </el-form-item>

        <el-form-item label="图片地址" prop="imageUrl">
          <el-input v-model="productForm.imageUrl" maxlength="500" placeholder="选填，填入可访问的图片 URL" />
        </el-form-item>

        <el-form-item label="商品描述" prop="description">
          <el-input
            v-model="productForm.description"
            type="textarea"
            :rows="4"
            maxlength="2000"
            show-word-limit
            placeholder="选填，介绍商品卖点与规格"
          />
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

    <el-dialog
      v-model="inventoryVisible"
      title="调整库存"
      width="460px"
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
            <span>当前库存：{{ inventoryProduct?.stock ?? 0 }} 件</span>
          </div>
        </div>
        <el-form
          ref="inventoryFormRef"
          :model="inventoryForm"
          :rules="inventoryRules"
          label-position="top"
          @submit.prevent
        >
          <el-form-item label="调整后库存" prop="stock">
            <el-input-number
              v-model="inventoryForm.stock"
              :min="0"
              :max="99999999"
              :precision="0"
              :step="1"
              controls-position="right"
              style="width: 220px"
            />
            <span class="unit-text">件</span>
          </el-form-item>
        </el-form>
        <p class="form-hint">保存后库存将直接更新为输入值，适用于盘点或补货后的库存修正。</p>
      </template>
      <template #footer>
        <el-button :disabled="inventorySaving" @click="inventoryVisible = false">取消</el-button>
        <el-button
          type="primary"
          :loading="inventorySaving"
          :disabled="inventoryLoading || Boolean(inventoryError)"
          @click="saveInventory"
        >
          保存库存
        </el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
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

.price-text {
  color: #f4511e;
  font-weight: 700;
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

.dialog-loading {
  padding: 8px 0;
}

.shop-name-text {
  color: #5c4a40;
  font-size: 13px;
  font-weight: 600;
}
</style>
