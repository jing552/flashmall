<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { listCategoriesApi, listProductsApi } from '../api/catalog'
import type { ProductSort } from '../api/catalog'
import { getErrorMessage } from '../api/http'
import ProductCard from '../components/ProductCard.vue'
import type { Category, Product } from '../types'

const PAGE_SIZE = 12
const SORT_OPTIONS: Array<{ value: ProductSort; label: string }> = [
  { value: 'default', label: '综合排序' },
  { value: 'sales_desc', label: '销量优先' },
  { value: 'newest', label: '新品优先' },
  { value: 'price_asc', label: '价格从低到高' },
  { value: 'price_desc', label: '价格从高到低' },
]
const SORT_VALUES = new Set<string>(SORT_OPTIONS.map((item) => item.value))
const CATEGORY_ICONS: Record<string, string> = {
  数码: '📱',
  家居生活: '🏠',
  服饰鞋包: '👟',
  食品饮料: '☕',
  图书文创: '📚',
  家用电器: '🔌',
  美妆个护: '💄',
  运动户外: '🏃',
  母婴玩具: '🧸',
  汽车用品: '🚗',
}

const route = useRoute()
const router = useRouter()

const categories = ref<Category[]>([])
const categoriesLoading = ref(true)
const categoriesError = ref('')
const products = ref<Product[]>([])
const total = ref(0)
const page = ref(1)
const loading = ref(false)
const loadingMore = ref(false)
const errorMessage = ref('')
const priceMinInput = ref('')
const priceMaxInput = ref('')

let requestSeq = 0

const activeCategoryId = computed<number | null>(() => {
  const value = Number(route.query.categoryId)
  return Number.isInteger(value) && value > 0 ? value : null
})
const activeCategory = computed(
  () => categories.value.find((category) => category.id === activeCategoryId.value) ?? null,
)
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
const heading = computed(() => activeCategory.value?.name || '全部商品')
const hasToolbarFilter = computed(
  () =>
    sort.value !== 'default' ||
    minPrice.value !== null ||
    maxPrice.value !== null ||
    inStockOnly.value,
)
const canLoadMore = computed(() => products.value.length < total.value)

async function loadCategories() {
  categoriesLoading.value = true
  categoriesError.value = ''
  try {
    categories.value = await listCategoriesApi()
  } catch (error) {
    categoriesError.value = getErrorMessage(error, '分类加载失败，请稍后重试')
  } finally {
    categoriesLoading.value = false
  }
}

function buildQuery(pageNumber: number) {
  return {
    page: pageNumber,
    size: PAGE_SIZE,
    ...(activeCategoryId.value ? { categoryId: activeCategoryId.value } : {}),
    ...(sort.value !== 'default' ? { sort: sort.value } : {}),
    ...(minPrice.value !== null ? { minPrice: minPrice.value } : {}),
    ...(maxPrice.value !== null ? { maxPrice: maxPrice.value } : {}),
    ...(inStockOnly.value ? { inStockOnly: true } : {}),
  }
}

async function loadProducts(reset = true) {
  if (!reset && (loading.value || loadingMore.value || !canLoadMore.value)) {
    return
  }
  if (reset) {
    const seq = ++requestSeq
    loading.value = true
    loadingMore.value = false
    errorMessage.value = ''
    page.value = 1
    try {
      const result = await listProductsApi(buildQuery(1))
      if (seq !== requestSeq) return
      products.value = result.records
      total.value = result.total
    } catch (error) {
      if (seq !== requestSeq) return
      products.value = []
      total.value = 0
      errorMessage.value = getErrorMessage(error, '商品加载失败，请稍后重试')
    } finally {
      if (seq === requestSeq) loading.value = false
    }
    return
  }

  const seq = requestSeq
  loadingMore.value = true
  const nextPage = page.value + 1
  try {
    const result = await listProductsApi(buildQuery(nextPage))
    if (seq !== requestSeq) return
    products.value = [...products.value, ...result.records]
    total.value = result.total
    page.value = nextPage
  } catch (error) {
    if (seq === requestSeq) {
      ElMessage.error(getErrorMessage(error, '加载更多失败，请稍后重试'))
    }
  } finally {
    if (seq === requestSeq) loadingMore.value = false
  }
}

watch(
  () => route.query,
  () => {
    if (route.name === 'categories') {
      void loadProducts(true)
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

function updateQuery(patch: {
  categoryId?: number | null
  sort?: ProductSort
  minPrice?: number | null
  maxPrice?: number | null
  inStockOnly?: boolean
}) {
  const nextCategoryId = patch.categoryId !== undefined ? patch.categoryId : activeCategoryId.value
  const nextSort = patch.sort !== undefined ? patch.sort : sort.value
  const nextMinPrice = patch.minPrice !== undefined ? patch.minPrice : minPrice.value
  const nextMaxPrice = patch.maxPrice !== undefined ? patch.maxPrice : maxPrice.value
  const nextInStockOnly = patch.inStockOnly !== undefined ? patch.inStockOnly : inStockOnly.value
  const query: Record<string, string> = {}
  if (nextCategoryId) query.categoryId = String(nextCategoryId)
  if (nextSort !== 'default') query.sort = nextSort
  if (nextMinPrice !== null) query.minPrice = String(nextMinPrice)
  if (nextMaxPrice !== null) query.maxPrice = String(nextMaxPrice)
  if (nextInStockOnly) query.inStockOnly = '1'
  router.push({ name: 'categories', query })
}

function selectCategory(categoryId: number | null) {
  if (categoryId === activeCategoryId.value) return
  updateQuery({ categoryId })
  window.scrollTo({ top: 0, behavior: 'smooth' })
}

function handleSortChange(value: ProductSort) {
  if (value === sort.value) return
  updateQuery({ sort: value })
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
  updateQuery({ minPrice: min, maxPrice: max })
}

function handleStockChange(value: string | number | boolean) {
  const next = Boolean(value)
  if (next === inStockOnly.value) return
  updateQuery({ inStockOnly: next })
}

function resetToolbarFilters() {
  updateQuery({
    sort: 'default',
    minPrice: null,
    maxPrice: null,
    inStockOnly: false,
  })
}

function handleScroll() {
  if (loading.value || loadingMore.value || !canLoadMore.value) return
  const remaining =
    document.documentElement.scrollHeight - window.scrollY - window.innerHeight
  if (remaining < 260) {
    void loadProducts(false)
  }
}

onMounted(() => {
  void loadCategories()
  window.addEventListener('scroll', handleScroll, { passive: true })
})

onBeforeUnmount(() => {
  window.removeEventListener('scroll', handleScroll)
})
</script>

<template>
  <div class="category-view page-container">
    <div class="category-hero fm-card">
      <div>
        <span class="category-kicker">🏷️ 商品分类</span>
        <h1>{{ heading }}</h1>
        <p>按分类挑选好物，向下滑动或点击按钮可加载更多商品</p>
      </div>
      <el-button round @click="router.push({ name: 'home' })">返回首页</el-button>
    </div>

    <div class="category-layout">
      <aside class="category-side fm-card">
        <div class="side-title">全部分类</div>
        <div v-if="categoriesLoading" class="side-state">分类加载中...</div>
        <div v-else-if="categoriesError" class="side-state error">
          {{ categoriesError }}
          <el-button link type="primary" @click="loadCategories">重试</el-button>
        </div>
        <nav v-else class="side-list">
          <button
            type="button"
            class="side-item"
            :class="{ active: activeCategoryId === null }"
            @click="selectCategory(null)"
          >
            <span class="side-icon">🧺</span>
            <span class="side-name">全部商品</span>
            <span class="side-arrow">→</span>
          </button>
          <button
            v-for="category in categories"
            :key="category.id"
            type="button"
            class="side-item"
            :class="{ active: activeCategoryId === category.id }"
            @click="selectCategory(category.id)"
          >
            <span class="side-icon">{{ CATEGORY_ICONS[category.name] || '🏷️' }}</span>
            <span class="side-name">{{ category.name }}</span>
            <span class="side-arrow">→</span>
          </button>
        </nav>
      </aside>

      <section class="category-main">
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
          <h3>商品加载失败</h3>
          <p>{{ errorMessage }}</p>
          <el-button type="primary" round @click="loadProducts(true)">重新加载</el-button>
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
          <h3>该分类下暂无商品</h3>
          <p>试试切换其他分类，或调整筛选条件</p>
          <div class="empty-actions">
            <el-button v-if="hasToolbarFilter" type="primary" round @click="resetToolbarFilters">
              重置筛选
            </el-button>
            <el-button round @click="selectCategory(null)">查看全部商品</el-button>
          </div>
        </div>

        <template v-else>
          <div v-loading="loading" class="product-grid">
            <ProductCard
              v-for="product in products"
              :key="product.id"
              :product="product"
              @conflict="loadProducts(true)"
            />
          </div>

          <div class="load-more-wrap">
            <el-button
              v-if="canLoadMore"
              round
              size="large"
              :loading="loadingMore"
              @click="loadProducts(false)"
            >
              加载更多
            </el-button>
            <span v-else class="load-more-tip">已经到底啦，去看看其他分类吧</span>
          </div>
        </template>
      </section>
    </div>
  </div>
</template>

<style scoped>
.category-view {
  padding-top: 22px;
  padding-bottom: 32px;
}

.category-hero {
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

.category-kicker {
  display: inline-flex;
  padding: 3px 10px;
  border-radius: 999px;
  background: #fff0e5;
  color: #d9531e;
  font-size: 12px;
  font-weight: 700;
}

.category-hero h1 {
  margin: 8px 0 4px;
  color: #2c2320;
  font-size: 24px;
  line-height: 1.3;
}

.category-hero p {
  margin: 0;
  color: #9a8f88;
  font-size: 13px;
}

.category-layout {
  display: grid;
  grid-template-columns: 210px minmax(0, 1fr);
  align-items: start;
  gap: 18px;
}

.category-side {
  position: sticky;
  top: 88px;
  min-width: 0;
  padding: 14px 12px;
}

.side-title {
  padding: 2px 8px 10px;
  color: #8a7f78;
  font-size: 12px;
  font-weight: 700;
}

.side-list {
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.side-item {
  display: flex;
  align-items: center;
  gap: 8px;
  width: 100%;
  padding: 9px 10px;
  border: none;
  border-radius: 11px;
  background: transparent;
  color: #5c4a40;
  font-size: 13.5px;
  font-weight: 600;
  text-align: left;
  cursor: pointer;
  transition: all 0.16s ease;
}

.side-item:hover {
  background: #fff6f1;
  color: #f4511e;
}

.side-item.active {
  background: linear-gradient(135deg, #ff6a2b, #f4511e);
  color: #fff;
  box-shadow: 0 6px 14px rgba(244, 81, 30, 0.24);
}

.side-icon {
  flex: 0 0 auto;
  font-size: 15px;
  line-height: 1;
}

.side-name {
  flex: 1;
  min-width: 0;
}

.side-arrow {
  color: #c5b8b0;
  font-size: 12px;
  transition: transform 0.16s ease, color 0.16s ease;
}

.side-item:hover .side-arrow,
.side-item.active .side-arrow {
  color: #fff;
  transform: translateX(2px);
}

.side-item:not(.active):hover .side-arrow {
  color: #f4511e;
}

.side-state {
  padding: 4px 8px 6px;
  color: #9a8f88;
  font-size: 12.5px;
}

.side-state.error {
  color: #d93a12;
}

.category-main {
  min-width: 0;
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
  gap: 16px;
  min-height: 120px;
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

.load-more-wrap {
  display: flex;
  align-items: center;
  justify-content: center;
  margin-top: 24px;
}

.load-more-tip {
  color: #9a8f88;
  font-size: 13px;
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
  .category-layout {
    grid-template-columns: minmax(0, 1fr);
  }

  .category-side {
    position: static;
    padding: 10px;
  }

  .side-title {
    padding: 0 4px 8px;
  }

  .side-list {
    flex-direction: row;
    overflow-x: auto;
    padding-bottom: 2px;
  }

  .side-item {
    flex: 0 0 auto;
    width: auto;
    white-space: nowrap;
  }

  .side-arrow {
    display: none;
  }

  .product-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }

  .stock-toggle {
    margin-left: 0;
  }
}

@media (max-width: 620px) {
  .category-hero {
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
