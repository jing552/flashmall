<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { listProductsApi } from '../api/catalog'
import type { ProductSort } from '../api/catalog'
import { getErrorMessage } from '../api/http'
import ProductCard from '../components/ProductCard.vue'
import type { Product } from '../types'

const PAGE_SIZE = 12
const SORT_OPTIONS: Array<{ value: ProductSort; label: string }> = [
  { value: 'default', label: '综合排序' },
  { value: 'sales_desc', label: '销量优先' },
  { value: 'newest', label: '新品优先' },
  { value: 'price_asc', label: '价格从低到高' },
  { value: 'price_desc', label: '价格从高到低' },
]
const SORT_VALUES = new Set<string>(SORT_OPTIONS.map((item) => item.value))

const route = useRoute()
const router = useRouter()

const products = ref<Product[]>([])
const total = ref(0)
const loading = ref(false)
const errorMessage = ref('')
const priceMinInput = ref('')
const priceMaxInput = ref('')

let requestSeq = 0

const keyword = computed(() => (typeof route.query.keyword === 'string' ? route.query.keyword.trim() : ''))
const page = computed(() => {
  const value = Number(route.query.page)
  return Number.isInteger(value) && value > 0 ? value : 1
})
const sort = computed<ProductSort>(() => {
  const value = typeof route.query.sort === 'string' ? route.query.sort : ''
  return SORT_VALUES.has(value) ? (value as ProductSort) : 'default'
})

function parsePrice(value: unknown): number | null {
  if (typeof value !== 'string' || value.trim() === '') return null
  const number = Number(value)
  return Number.isFinite(number) && number >= 0 ? number : null
}

const minPrice = computed<number | null>(() => parsePrice(route.query.minPrice))
const maxPrice = computed<number | null>(() => parsePrice(route.query.maxPrice))
const inStockOnly = computed(
  () => route.query.inStockOnly === '1' || route.query.inStockOnly === 'true',
)

const hasToolbarFilter = computed(
  () =>
    sort.value !== 'default' ||
    minPrice.value !== null ||
    maxPrice.value !== null ||
    inStockOnly.value,
)

async function loadProducts() {
  const seq = ++requestSeq
  if (!keyword.value) {
    products.value = []
    total.value = 0
    loading.value = false
    errorMessage.value = ''
    return
  }
  loading.value = true
  errorMessage.value = ''
  try {
    const result = await listProductsApi({
      page: page.value,
      size: PAGE_SIZE,
      keyword: keyword.value,
      ...(sort.value !== 'default' ? { sort: sort.value } : {}),
      ...(minPrice.value !== null ? { minPrice: minPrice.value } : {}),
      ...(maxPrice.value !== null ? { maxPrice: maxPrice.value } : {}),
      ...(inStockOnly.value ? { inStockOnly: true } : {}),
    })
    if (seq !== requestSeq) return
    products.value = result.records
    total.value = result.total
  } catch (error) {
    if (seq !== requestSeq) return
    products.value = []
    total.value = 0
    errorMessage.value = getErrorMessage(error, '搜索结果加载失败，请稍后重试')
  } finally {
    if (seq === requestSeq) loading.value = false
  }
}

watch(
  () => route.query,
  () => {
    if (route.name === 'search') {
      void loadProducts()
    }
  },
  { immediate: true },
)

watch(
  [minPrice, maxPrice],
  ([min, max]) => {
    priceMinInput.value = min === null ? '' : String(min)
    priceMaxInput.value = max === null ? '' : String(max)
  },
  { immediate: true },
)

interface SearchQueryPatch {
  sort?: ProductSort
  minPrice?: number | null
  maxPrice?: number | null
  inStockOnly?: boolean
  page?: number
}

function updateQuery(patch: SearchQueryPatch) {
  const nextSort = patch.sort !== undefined ? patch.sort : sort.value
  const nextMinPrice = patch.minPrice !== undefined ? patch.minPrice : minPrice.value
  const nextMaxPrice = patch.maxPrice !== undefined ? patch.maxPrice : maxPrice.value
  const nextInStockOnly = patch.inStockOnly !== undefined ? patch.inStockOnly : inStockOnly.value
  const nextPage = patch.page !== undefined ? patch.page : 1
  const query: Record<string, string> = {}
  if (keyword.value) query.keyword = keyword.value
  if (nextSort !== 'default') query.sort = nextSort
  if (nextMinPrice !== null) query.minPrice = String(nextMinPrice)
  if (nextMaxPrice !== null) query.maxPrice = String(nextMaxPrice)
  if (nextInStockOnly) query.inStockOnly = '1'
  if (nextPage > 1) query.page = String(nextPage)
  router.push({ name: 'search', query })
}

function handleSortChange(value: ProductSort) {
  if (value === sort.value) return
  updateQuery({ sort: value, page: 1 })
}

function normalizePriceInput(value: string): number | null | 'invalid' {
  const text = value.trim()
  if (!text) return null
  const number = Number(text)
  if (!Number.isFinite(number) || number < 0) return 'invalid'
  return Math.round(number * 100) / 100
}

function applyPriceFilter() {
  const min = normalizePriceInput(priceMinInput.value)
  const max = normalizePriceInput(priceMaxInput.value)
  if (min === 'invalid' || max === 'invalid') {
    ElMessage.warning('请输入有效的非负价格')
    return
  }
  if (min !== null && max !== null && min > max) {
    ElMessage.warning('最低价不能高于最高价，请重新设置')
    return
  }
  if (min === minPrice.value && max === maxPrice.value) return
  updateQuery({ minPrice: min, maxPrice: max, page: 1 })
}

function handleStockChange(value: string | number | boolean) {
  const next = Boolean(value)
  if (next === inStockOnly.value) return
  updateQuery({ inStockOnly: next, page: 1 })
}

function resetToolbarFilters() {
  updateQuery({
    sort: 'default',
    minPrice: null,
    maxPrice: null,
    inStockOnly: false,
    page: 1,
  })
}

function handlePageChange(nextPage: number) {
  updateQuery({ page: nextPage })
  window.scrollTo({ top: 0, behavior: 'smooth' })
}
</script>

<template>
  <div class="search-results-view page-container">
    <div class="search-hero fm-card">
      <div>
        <span class="search-kicker">🔍 搜索结果</span>
        <h1 v-if="keyword">“{{ keyword }}” 的搜索结果</h1>
        <h1 v-else>商品搜索</h1>
        <p v-if="keyword">共找到 {{ total }} 件相关商品，可继续筛选排序</p>
        <p v-else>在顶部搜索框输入商品名称开始搜索</p>
      </div>
      <el-button round @click="router.push({ name: 'home' })">返回首页</el-button>
    </div>

    <div v-if="!keyword" class="state-card empty-state">
      <div class="state-icon">🔍</div>
      <h3>还没有输入搜索关键词</h3>
      <p>在顶部搜索框输入商品名称，看看有没有你心仪的好物</p>
      <el-button type="primary" round @click="router.push({ name: 'home' })">去逛逛</el-button>
    </div>

    <template v-else>
      <div class="filter-toolbar fm-card">
        <div class="filter-group">
          <span class="filter-label">排序</span>
          <el-select class="sort-select" :model-value="sort" @change="handleSortChange">
            <el-option
              v-for="option in SORT_OPTIONS"
              :key="option.value"
              :label="option.label"
              :value="option.value"
            />
          </el-select>
        </div>
        <div class="filter-group">
          <span class="filter-label">价格</span>
          <el-input
            v-model="priceMinInput"
            class="price-input"
            placeholder="最低价"
            clearable
            @keyup.enter="applyPriceFilter"
          />
          <span class="price-sep">—</span>
          <el-input
            v-model="priceMaxInput"
            class="price-input"
            placeholder="最高价"
            clearable
            @keyup.enter="applyPriceFilter"
          />
          <el-button round @click="applyPriceFilter">确定</el-button>
        </div>
        <label class="stock-toggle">
          <el-switch :model-value="inStockOnly" @change="handleStockChange" />
          <span>仅看有货</span>
        </label>
        <el-button v-if="hasToolbarFilter" text type="primary" @click="resetToolbarFilters">
          重置筛选
        </el-button>
      </div>

      <div v-if="errorMessage" class="state-card error-state">
        <div class="state-icon">⚠️</div>
        <h3>搜索结果加载失败</h3>
        <p>{{ errorMessage }}</p>
        <el-button type="primary" round @click="loadProducts">重新加载</el-button>
      </div>

      <div v-else-if="loading && products.length === 0" class="product-grid">
        <div v-for="index in 8" :key="index" class="fm-card product-card skeleton-card">
          <el-skeleton animated>
            <template #template>
              <el-skeleton-item variant="image" class="skeleton-image" />
              <div class="skeleton-body">
                <el-skeleton-item variant="text" style="width: 35%" />
                <el-skeleton-item variant="h3" style="width: 85%" />
                <el-skeleton-item variant="text" style="width: 60%" />
                <el-skeleton-item variant="text" style="width: 45%; margin-top: 12px" />
              </div>
            </template>
          </el-skeleton>
        </div>
      </div>

      <div v-else-if="products.length === 0" class="state-card empty-state">
        <div class="state-icon">🔍</div>
        <h3>没有找到相关商品</h3>
        <p>换个关键词，或调整排序、价格区间与库存筛选再试试</p>
        <div class="empty-actions">
          <el-button v-if="hasToolbarFilter" type="primary" round @click="resetToolbarFilters">
            重置筛选
          </el-button>
          <el-button round @click="router.push({ name: 'home' })">返回首页</el-button>
        </div>
      </div>

      <template v-else>
        <div v-loading="loading" class="product-grid">
          <ProductCard
            v-for="product in products"
            :key="product.id"
            :product="product"
            @conflict="loadProducts"
          />
        </div>

        <div v-if="total > PAGE_SIZE" class="pagination-wrap">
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
    </template>
  </div>
</template>

<style scoped>
.search-results-view {
  padding-top: 22px;
  padding-bottom: 32px;
}

.search-hero {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  padding: 20px 24px;
  margin-bottom: 18px;
  background:
    radial-gradient(circle at 90% 20%, rgba(255, 173, 92, 0.22), transparent 38%),
    linear-gradient(120deg, #fff8f2 0%, #fff 62%);
}

.search-kicker {
  display: inline-flex;
  padding: 3px 10px;
  border-radius: 999px;
  background: #fff0e5;
  color: #d9531e;
  font-size: 12px;
  font-weight: 700;
}

.search-hero h1 {
  margin: 8px 0 4px;
  color: #2c2320;
  font-size: 24px;
  line-height: 1.35;
  word-break: break-word;
}

.search-hero p {
  margin: 0;
  color: #9a8f88;
  font-size: 13px;
}

.filter-toolbar {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 12px 18px;
  padding: 12px 16px;
  margin-bottom: 16px;
}

.filter-group {
  display: flex;
  align-items: center;
  gap: 8px;
}

.filter-label {
  color: #5c4a40;
  font-size: 13px;
  font-weight: 700;
  white-space: nowrap;
}

.sort-select {
  width: 144px;
}

.price-input {
  width: 88px;
}

.price-sep {
  color: #c5b8b0;
}

.stock-toggle {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  margin-left: auto;
  color: #5c4a40;
  font-size: 13px;
  font-weight: 600;
  cursor: pointer;
  user-select: none;
}

.product-grid {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 18px;
  min-height: 120px;
}

.pagination-wrap {
  display: flex;
  justify-content: center;
  margin-top: 28px;
}

.skeleton-card {
  cursor: default;
}

.skeleton-image {
  width: 100%;
  height: 170px;
}

.skeleton-body {
  display: flex;
  flex-direction: column;
  gap: 10px;
  padding: 16px;
}

.empty-actions {
  display: flex;
  justify-content: center;
  flex-wrap: wrap;
  gap: 10px;
  margin-top: 14px;
}

@media (max-width: 1080px) {
  .product-grid {
    grid-template-columns: repeat(3, minmax(0, 1fr));
  }
}

@media (max-width: 820px) {
  .product-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }

  .stock-toggle {
    margin-left: 0;
  }
}

@media (max-width: 620px) {
  .search-hero {
    flex-direction: column;
    align-items: flex-start;
    padding: 18px;
  }

  .filter-toolbar {
    padding: 12px;
  }

  .filter-group {
    flex-wrap: wrap;
  }

  .price-input {
    width: 84px;
  }
}

@media (max-width: 520px) {
  .product-grid {
    grid-template-columns: 1fr;
  }
}
</style>
