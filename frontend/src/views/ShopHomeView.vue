<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { getShopApi, listCategoriesApi, listProductsApi } from '../api/catalog'
import type { ProductSort } from '../api/catalog'
import { getErrorMessage } from '../api/http'
import ProductCard from '../components/ProductCard.vue'
import type { Category, Product, ShopPublicView } from '../types'

const PAGE_SIZE = 12
const SORT_OPTIONS: Array<{ value: ProductSort; label: string }> = [
  { value: 'default', label: '综合排序' },
  { value: 'sales_desc', label: '销量优先' },
  { value: 'newest', label: '新品优先' },
  { value: 'price_asc', label: '价格从低到高' },
  { value: 'price_desc', label: '价格从高到低' },
]

const route = useRoute()
const router = useRouter()

const shopId = computed<number | null>(() => {
  const value = Number(route.params.id)
  return Number.isInteger(value) && value > 0 && String(value) === String(route.params.id) ? value : null
})

const shop = ref<ShopPublicView | null>(null)
const shopLoading = ref(true)
const shopError = ref('')
let shopSeq = 0

const products = ref<Product[]>([])
const total = ref(0)
const page = ref(1)
const sort = ref<ProductSort>('default')
const categories = ref<Category[]>([])
const categoryId = ref<number | null>(null)
const keywordInput = ref('')
const keyword = ref('')
const hasFilters = computed(
  () => categoryId.value !== null || keyword.value !== '' || sort.value !== 'default',
)
const productsLoading = ref(false)
const productsLoaded = ref(false)
const productsError = ref('')
let productSeq = 0

async function loadCategories() {
  try {
    categories.value = await listCategoriesApi()
  } catch {
    categories.value = []
  }
}

onMounted(() => {
  void loadCategories()
})

async function loadShop(id: number) {
  const seq = ++shopSeq
  shopLoading.value = true
  shopError.value = ''
  shop.value = null
  try {
    const result = await getShopApi(id)
    if (seq !== shopSeq) return
    shop.value = result
  } catch (error) {
    if (seq !== shopSeq) return
    shopError.value = getErrorMessage(error, '店铺信息加载失败，请稍后重试')
  } finally {
    if (seq === shopSeq) shopLoading.value = false
  }
}

async function loadProducts(id: number, targetPage: number) {
  const seq = ++productSeq
  productsLoading.value = true
  productsError.value = ''
  try {
    const result = await listProductsApi({
      page: targetPage,
      size: PAGE_SIZE,
      shopId: id,
      ...(categoryId.value !== null ? { categoryId: categoryId.value } : {}),
      ...(keyword.value ? { keyword: keyword.value } : {}),
      ...(sort.value !== 'default' ? { sort: sort.value } : {}),
    })
    if (seq !== productSeq) return
    if (result.records.length === 0 && result.total > 0 && targetPage > 1) {
      const lastPage = Math.max(1, Math.ceil(result.total / PAGE_SIZE))
      if (lastPage !== targetPage) {
        await loadProducts(id, lastPage)
        return
      }
    }
    products.value = result.records
    total.value = result.total
    page.value = targetPage
    productsLoaded.value = true
  } catch (error) {
    if (seq !== productSeq) return
    productsError.value = getErrorMessage(error, '店铺商品加载失败，请稍后重试')
  } finally {
    if (seq === productSeq) productsLoading.value = false
  }
}

function refreshAll() {
  const id = shopId.value
  if (id === null) {
    shop.value = null
    shopLoading.value = false
    shopError.value = '店铺不存在'
    products.value = []
    total.value = 0
    productsLoading.value = false
    productsLoaded.value = true
    productsError.value = ''
    return
  }
  sort.value = 'default'
  categoryId.value = null
  keywordInput.value = ''
  keyword.value = ''
  products.value = []
  total.value = 0
  page.value = 1
  productsLoaded.value = false
  void loadShop(id)
  void loadProducts(id, 1)
}

watch(shopId, refreshAll, { immediate: true })

function handleSortChange(value: ProductSort) {
  if (value === sort.value) return
  sort.value = value
  const id = shopId.value
  if (id !== null) void loadProducts(id, 1)
}

function handleCategoryChange() {
  const id = shopId.value
  if (id !== null) void loadProducts(id, 1)
}

function searchProducts() {
  keyword.value = keywordInput.value.trim()
  const id = shopId.value
  if (id !== null) void loadProducts(id, 1)
}

function resetFilters() {
  sort.value = 'default'
  categoryId.value = null
  keywordInput.value = ''
  keyword.value = ''
  const id = shopId.value
  if (id !== null) void loadProducts(id, 1)
}

function handlePageChange(nextPage: number) {
  if (nextPage === page.value) return
  const id = shopId.value
  if (id !== null) void loadProducts(id, nextPage)
  window.scrollTo({ top: 0, behavior: 'smooth' })
}

function reloadProducts() {
  const id = shopId.value
  if (id !== null) void loadProducts(id, page.value)
}
</script>

<template>
  <div class="shop-home-view page-container">
    <div v-if="shopLoading" class="shop-hero fm-card">
      <div class="shop-hero-icon">🏪</div>
      <div class="shop-hero-main">
        <el-skeleton animated :rows="3" />
      </div>
    </div>

    <div v-else-if="shopError" class="state-card error-state">
      <div class="state-icon">🏪</div>
      <h3>店铺主页加载失败</h3>
      <p>{{ shopError }}</p>
      <div class="empty-actions">
        <el-button v-if="shopId !== null" type="primary" round @click="refreshAll">重新加载</el-button>
        <el-button round @click="router.push({ name: 'home' })">返回首页</el-button>
      </div>
    </div>

    <template v-else-if="shop">
      <section class="shop-hero fm-card">
        <div v-if="shop.logoUrl" class="shop-hero-logo">
          <img :src="shop.logoUrl" :alt="shop.name" loading="lazy" />
        </div>
        <div v-else class="shop-hero-icon">🏪</div>
        <div class="shop-hero-main">
          <span class="shop-kicker">FlashMall 店铺</span>
          <h1 class="shop-home-name">{{ shop.name }}</h1>
          <p class="shop-home-desc">{{ shop.description || '这家店铺还没有填写简介' }}</p>
        </div>
        <div class="shop-hero-side">
          <span class="shop-stat">
            <strong>{{ productsLoaded ? total : '—' }}</strong>
            <small>在售商品</small>
          </span>
          <el-button round @click="router.push({ name: 'home' })">返回首页</el-button>
        </div>
      </section>

      <div v-if="shop.announcement" class="shop-announcement fm-card" data-testid="shop-announcement">
        <span class="shop-announcement-icon" aria-hidden="true">📢</span>
        <div>
          <strong>店铺公告</strong>
          <p>{{ shop.announcement }}</p>
        </div>
      </div>

      <div class="shop-products-head">
        <div>
          <h2>店铺商品</h2>
          <p>共 {{ productsLoaded ? total : '...' }} 件在售商品</p>
        </div>
      </div>

      <div class="shop-toolbar fm-card">
        <div class="shop-filter-group">
          <span class="sort-label">分类</span>
          <el-select
            v-model="categoryId"
            clearable
            placeholder="全部分类"
            style="width: 150px"
            @change="handleCategoryChange"
          >
            <el-option v-for="category in categories" :key="category.id" :label="category.name" :value="category.id" />
          </el-select>
          <span class="sort-label">搜索</span>
          <el-input
            v-model="keywordInput"
            class="shop-search-input"
            placeholder="搜索店内商品"
            clearable
            @keyup.enter="searchProducts"
            @clear="searchProducts"
          />
          <el-button type="primary" round @click="searchProducts">查询</el-button>
          <el-button v-if="hasFilters" round @click="resetFilters">重置</el-button>
        </div>
        <div class="shop-sort">
          <span class="sort-label">排序</span>
          <el-select :model-value="sort" style="width: 150px" @change="handleSortChange">
            <el-option
              v-for="option in SORT_OPTIONS"
              :key="option.value"
              :label="option.label"
              :value="option.value"
            />
          </el-select>
        </div>
      </div>

      <div v-if="productsError" class="state-card error-state compact">
        <div class="state-icon">⚠️</div>
        <h3>店铺商品加载失败</h3>
        <p>{{ productsError }}</p>
        <el-button type="primary" round @click="reloadProducts">重新加载</el-button>
      </div>

      <div v-else-if="!productsLoaded && productsLoading" class="product-grid">
        <div v-for="index in 8" :key="index" class="fm-card product-card shop-skeleton-card">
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
        <div class="state-icon">📦</div>
        <h3>{{ hasFilters ? '没有找到符合条件的商品' : '店铺暂无在售商品' }}</h3>
        <p>{{ hasFilters ? '换个分类或关键词再试试，或重置筛选查看全部商品' : '可以先看看其他店铺的好物，或稍后再来逛逛' }}</p>
        <el-button v-if="hasFilters" type="primary" round @click="resetFilters">重置筛选</el-button>
        <el-button v-else type="primary" round @click="router.push({ name: 'home' })">去逛逛</el-button>
      </div>

      <template v-else>
        <div v-loading="productsLoading" class="product-grid">
          <ProductCard
            v-for="product in products"
            :key="product.id"
            :product="product"
            @conflict="reloadProducts"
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
.shop-home-view {
  padding-top: 22px;
  padding-bottom: 32px;
}

.shop-hero {
  display: flex;
  align-items: center;
  gap: 18px;
  padding: 22px 24px;
  margin-bottom: 20px;
  background:
    radial-gradient(circle at 90% 20%, rgba(255, 173, 92, 0.22), transparent 38%),
    linear-gradient(120deg, #fff8f2 0%, #fff 62%);
}

.shop-hero-icon {
  flex: 0 0 64px;
  display: grid;
  place-items: center;
  width: 64px;
  height: 64px;
  border-radius: 18px;
  background: linear-gradient(135deg, #fff0e5, #ffe2d1);
  font-size: 30px;
  box-shadow: inset 0 0 0 1px rgba(244, 81, 30, 0.08);
}

.shop-hero-logo {
  flex: 0 0 64px;
  width: 64px;
  height: 64px;
  border-radius: 18px;
  overflow: hidden;
  background: #fff;
  box-shadow: inset 0 0 0 1px rgba(244, 81, 30, 0.1);
}

.shop-hero-logo img {
  width: 100%;
  height: 100%;
  object-fit: cover;
  display: block;
}

.shop-announcement {
  display: flex;
  align-items: flex-start;
  gap: 10px;
  padding: 14px 18px;
  margin-bottom: 16px;
  background: #fffaf4;
  border: 1px solid #f5e3d6;
}

.shop-announcement-icon {
  font-size: 18px;
  line-height: 1.3;
}

.shop-announcement strong {
  color: #8a4b24;
  font-size: 13px;
}

.shop-announcement p {
  margin: 4px 0 0;
  color: #6b5a50;
  font-size: 13px;
  line-height: 1.6;
  white-space: pre-wrap;
  word-break: break-word;
}

.shop-hero-main {
  flex: 1;
  min-width: 0;
}

.shop-kicker {
  display: inline-flex;
  padding: 3px 10px;
  border-radius: 999px;
  background: #fff0e5;
  color: #d9531e;
  font-size: 12px;
  font-weight: 700;
}

.shop-home-name {
  margin: 8px 0 4px;
  color: #2c2320;
  font-size: 24px;
  line-height: 1.35;
  word-break: break-word;
}

.shop-home-desc {
  margin: 0;
  color: #8a7f78;
  font-size: 13px;
  line-height: 1.6;
  word-break: break-word;
}

.shop-hero-side {
  flex: 0 0 auto;
  display: flex;
  flex-direction: column;
  align-items: flex-end;
  gap: 10px;
}

.shop-stat {
  display: flex;
  align-items: baseline;
  gap: 5px;
  color: #9a8f88;
}

.shop-stat strong {
  color: #f4511e;
  font-size: 24px;
  font-weight: 800;
  line-height: 1;
}

.shop-stat small {
  font-size: 12px;
}

.shop-products-head {
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 12px;
  margin-bottom: 16px;
}

.shop-products-head h2 {
  margin: 0 0 4px;
  color: #2c2320;
  font-size: 19px;
}

.shop-products-head p {
  margin: 0;
  color: #9a8f88;
  font-size: 12.5px;
}

.shop-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 12px;
  padding: 12px 16px;
  margin-bottom: 18px;
}

.shop-filter-group {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
}

.shop-search-input {
  width: 220px;
  max-width: 100%;
}

.shop-sort {
  display: flex;
  align-items: center;
  gap: 8px;
}

.sort-label {
  color: #5c4a40;
  font-size: 13px;
  font-weight: 700;
  white-space: nowrap;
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

.empty-actions {
  display: flex;
  justify-content: center;
  flex-wrap: wrap;
  gap: 10px;
  margin-top: 14px;
}

.shop-skeleton-card {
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

@media (max-width: 1080px) {
  .product-grid {
    grid-template-columns: repeat(3, minmax(0, 1fr));
  }
}

@media (max-width: 820px) {
  .product-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }

  .shop-hero {
    flex-wrap: wrap;
  }

  .shop-hero-side {
    width: 100%;
    flex-direction: row;
    align-items: center;
    justify-content: space-between;
  }
}

@media (max-width: 620px) {
  .shop-hero {
    padding: 18px;
    align-items: flex-start;
  }

  .shop-hero-icon {
    flex-basis: 52px;
    width: 52px;
    height: 52px;
    border-radius: 14px;
    font-size: 24px;
  }

  .shop-hero-logo {
    flex-basis: 52px;
    width: 52px;
    height: 52px;
    border-radius: 14px;
  }
}

@media (max-width: 520px) {
  .product-grid {
    grid-template-columns: 1fr;
  }
}
</style>
