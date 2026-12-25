<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { listCategoriesApi, listProductsApi } from '../api/catalog'
import type { ProductSort } from '../api/catalog'
import { listPublicSiteContentsApi } from '../api/content'
import { ApiError, getErrorMessage } from '../api/http'
import ProductImage from '../components/ProductImage.vue'
import { useAuthStore } from '../stores/auth'
import { useCartStore } from '../stores/cart'
import { formatMoney } from '../utils/format'
import type { Category, Product, SiteContent } from '../types'

const PAGE_SIZE = 10
const HOT_PAGE_SIZE = 4
const HISTORY_KEY = 'flashmall_search_history'
const HISTORY_LIMIT = 8

const SORT_OPTIONS: Array<{ value: ProductSort; label: string }> = [
  { value: 'default', label: '综合排序' },
  { value: 'sales_desc', label: '销量优先' },
  { value: 'newest', label: '新品优先' },
  { value: 'price_asc', label: '价格从低到高' },
  { value: 'price_desc', label: '价格从高到低' },
]
const SORT_VALUES = new Set<string>(SORT_OPTIONS.map((item) => item.value))
const HOT_KEYWORDS = ['机械键盘', '耳机', '咖啡', '台灯', '双肩包', '跑鞋']

interface TopicEntry {
  title: string
  subtitle: string
  emoji: string
  categoryName: string
  keyword: string
  tone: string
}

interface BannerSlide extends TopicEntry {
  eyebrow: string
  highlight: string
  description: string
  actionLabel: string
  accent: string
  theme: string
}

const BANNERS: BannerSlide[] = [
  {
    eyebrow: '数码焕新季',
    title: '听见好声音',
    subtitle: '',
    highlight: '效率再升级',
    description: '机械键盘、降噪耳机与便携充电宝，一键焕新你的桌面。',
    actionLabel: '逛数码好物',
    categoryName: '数码',
    keyword: '耳机',
    emoji: '🎧',
    accent: '⌨️',
    tone: 'tone-orange',
    theme: 'banner-digital',
  },
  {
    eyebrow: '居家生活美学',
    title: '把日子过成',
    subtitle: '',
    highlight: '喜欢的样子',
    description: '北欧台灯、纯棉四件套与桌面收纳，让家更有温度。',
    actionLabel: '布置我的家',
    categoryName: '家居生活',
    keyword: '台灯',
    emoji: '🛋️',
    accent: '💡',
    tone: 'tone-green',
    theme: 'banner-home',
  },
  {
    eyebrow: '午后充电计划',
    title: '一本书',
    subtitle: '',
    highlight: '一杯好咖啡',
    description: '精品挂耳咖啡、高山乌龙茶与精选图书，慢下来充充电。',
    actionLabel: '开启慢时光',
    categoryName: '食品饮料',
    keyword: '咖啡',
    emoji: '☕',
    accent: '📖',
    tone: 'tone-brown',
    theme: 'banner-coffee',
  },
]

const TOPICS: TopicEntry[] = [
  {
    title: '数码焕新',
    subtitle: '键盘 · 耳机 · 充电',
    emoji: '🎧',
    categoryName: '数码',
    keyword: '耳机',
    tone: 'tone-orange',
  },
  {
    title: '居家好物',
    subtitle: '台灯 · 床品 · 收纳',
    emoji: '🏠',
    categoryName: '家居生活',
    keyword: '台灯',
    tone: 'tone-green',
  },
  {
    title: '穿搭出行',
    subtitle: '跑鞋 · 双肩包',
    emoji: '👟',
    categoryName: '服饰鞋包',
    keyword: '跑鞋',
    tone: 'tone-blue',
  },
  {
    title: '咖啡茶饮',
    subtitle: '挂耳咖啡 · 乌龙茶',
    emoji: '☕',
    categoryName: '食品饮料',
    keyword: '咖啡',
    tone: 'tone-brown',
  },
]

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()
const cart = useCartStore()

const categories = ref<Category[]>([])
const categoriesLoading = ref(true)
const categoriesError = ref('')
const dynamicBanners = ref<SiteContent[]>([])
const products = ref<Product[]>([])
const total = ref(0)
const loading = ref(false)
const errorMessage = ref('')
const addingId = ref<number | null>(null)
const hotProducts = ref<Product[]>([])
const priceMinInput = ref('')
const priceMaxInput = ref('')
const searchHistory = ref<string[]>(readHistory())

let requestSeq = 0

const activeCategoryId = computed<number | null>(() => {
  const value = Number(route.query.categoryId)
  return Number.isInteger(value) && value > 0 ? value : null
})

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

const activeCategory = computed(
  () => categories.value.find((category) => category.id === activeCategoryId.value) ?? null,
)

const heading = computed(() => {
  if (keyword.value) return `“${keyword.value}” 的搜索结果`
  if (activeCategory.value) return activeCategory.value.name
  return '精选好物'
})

const hasAnyFilter = computed(
  () =>
    Boolean(
      activeCategoryId.value ||
        keyword.value ||
        sort.value !== 'default' ||
        minPrice.value !== null ||
        maxPrice.value !== null ||
        inStockOnly.value ||
        page.value > 1,
    ),
)

const hasToolbarFilter = computed(
  () =>
    sort.value !== 'default' ||
    minPrice.value !== null ||
    maxPrice.value !== null ||
    inStockOnly.value,
)

const isDefaultLanding = computed(
  () =>
    activeCategoryId.value === null &&
    !keyword.value &&
    page.value === 1 &&
    sort.value === 'default' &&
    minPrice.value === null &&
    maxPrice.value === null &&
    !inStockOnly.value,
)

const showHotSection = computed(() => hotProducts.value.length > 0 && isDefaultLanding.value)

function readHistory(): string[] {
  try {
    const raw = localStorage.getItem(HISTORY_KEY)
    const parsed: unknown = raw ? JSON.parse(raw) : []
    if (!Array.isArray(parsed)) return []
    return parsed
      .filter((item): item is string => typeof item === 'string' && item.trim().length > 0)
      .slice(0, HISTORY_LIMIT)
  } catch {
    return []
  }
}

function persistHistory() {
  try {
    localStorage.setItem(HISTORY_KEY, JSON.stringify(searchHistory.value))
  } catch {
    // 本地存储不可用时仅保留当前会话内的搜索历史
  }
}

function rememberSearch(value: string) {
  const term = value.trim()
  if (!term) return
  searchHistory.value = [
    term,
    ...searchHistory.value.filter((item) => item !== term),
  ].slice(0, HISTORY_LIMIT)
  persistHistory()
}

function clearHistory() {
  searchHistory.value = []
  persistHistory()
  ElMessage.success('已清空搜索历史')
}

async function loadPublicBanners() {
  try {
    dynamicBanners.value = await listPublicSiteContentsApi('BANNER')
  } catch {
    dynamicBanners.value = []
  }
}

function dynamicBannerStyle(banner: SiteContent): Record<string, string> | undefined {
  if (!banner.imageUrl) return undefined
  return {
    backgroundImage: `linear-gradient(90deg, rgba(28, 18, 12, 0.78) 0%, rgba(28, 18, 12, 0.44) 55%, rgba(28, 18, 12, 0.12) 100%), url(${banner.imageUrl})`,
  }
}

function openDynamicBanner(banner: SiteContent) {
  const link = (banner.linkUrl ?? '').trim()
  if (!link) return
  if (link.startsWith('http://') || link.startsWith('https://')) {
    window.open(link, '_blank', 'noopener,noreferrer')
  } else if (link.startsWith('/')) {
    void router.push(link)
  }
}

async function loadCategories() {
  categoriesLoading.value = true
  categoriesError.value = ''
  try {
    categories.value = await listCategoriesApi()
  } catch (error) {
    categoriesError.value = getErrorMessage(error, '分类加载失败')
  } finally {
    categoriesLoading.value = false
  }
}

async function loadHotProducts() {
  try {
    const result = await listProductsApi({
      page: 1,
      size: HOT_PAGE_SIZE,
      sort: 'sales_desc',
      inStockOnly: true,
    })
    hotProducts.value = result.records.filter((item) => item.stock > 0).slice(0, HOT_PAGE_SIZE)
  } catch {
    hotProducts.value = []
  }
}

async function loadProducts() {
  const seq = ++requestSeq
  loading.value = true
  errorMessage.value = ''
  try {
    const result = await listProductsApi({
      page: page.value,
      size: PAGE_SIZE,
      ...(activeCategoryId.value ? { categoryId: activeCategoryId.value } : {}),
      ...(keyword.value ? { keyword: keyword.value } : {}),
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
    errorMessage.value = getErrorMessage(error, '商品加载失败，请稍后重试')
  } finally {
    if (seq === requestSeq) loading.value = false
  }
}

watch(
  () => route.query,
  () => {
    if (route.name === 'home') {
      void loadProducts()
    }
  },
  { immediate: true },
)

watch(
  keyword,
  (value) => {
    if (route.name === 'home' && value) {
      rememberSearch(value)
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

onMounted(() => {
  void loadCategories()
  void loadPublicBanners()
  void loadHotProducts()
})

interface HomeQueryPatch {
  categoryId?: number | null
  page?: number
  sort?: ProductSort
  minPrice?: number | null
  maxPrice?: number | null
  inStockOnly?: boolean
}

function updateQuery(patch: HomeQueryPatch) {
  const nextCategoryId = patch.categoryId !== undefined ? patch.categoryId : activeCategoryId.value
  const nextPage = patch.page !== undefined ? patch.page : 1
  const nextSort = patch.sort !== undefined ? patch.sort : sort.value
  const nextMinPrice = patch.minPrice !== undefined ? patch.minPrice : minPrice.value
  const nextMaxPrice = patch.maxPrice !== undefined ? patch.maxPrice : maxPrice.value
  const nextInStockOnly = patch.inStockOnly !== undefined ? patch.inStockOnly : inStockOnly.value
  const query: Record<string, string> = {}
  if (nextCategoryId) query.categoryId = String(nextCategoryId)
  if (keyword.value) query.keyword = keyword.value
  if (nextSort !== 'default') query.sort = nextSort
  if (nextMinPrice !== null) query.minPrice = String(nextMinPrice)
  if (nextMaxPrice !== null) query.maxPrice = String(nextMaxPrice)
  if (nextInStockOnly) query.inStockOnly = '1'
  if (nextPage > 1) query.page = String(nextPage)
  router.push({ name: 'home', query })
}

function selectCategory(categoryId: number | null) {
  if (categoryId === activeCategoryId.value && page.value === 1) return
  updateQuery({ categoryId, page: 1 })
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
    ElMessage.warning('最低价不能高于最高价')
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

function resetFilters() {
  router.push({ name: 'home' })
}

function goTopic(entry: Pick<TopicEntry, 'categoryName' | 'keyword'>) {
  const category = categories.value.find((item) => item.name === entry.categoryName)
  if (category) {
    router.push({ name: 'home', query: { categoryId: String(category.id) } })
  } else {
    router.push({ name: 'home', query: { keyword: entry.keyword } })
  }
}

function searchByKeyword(term: string) {
  rememberSearch(term)
  router.push({ name: 'home', query: { keyword: term } })
}

function goDetail(id: number) {
  router.push({ name: 'product-detail', params: { id: String(id) } })
}

async function quickAdd(product: Product) {
  if (addingId.value !== null) return
  if (!auth.isLoggedIn) {
    ElMessage.info('请先登录后再加入购物车')
    await router.push({ name: 'login-buyer', query: { redirect: route.fullPath } })
    return
  }
  if (product.stock <= 0) return
  addingId.value = product.id
  try {
    await cart.addItem(product.id, 1)
    ElMessage.success(`已将「${product.name}」加入购物车`)
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '加入购物车失败'))
    if (error instanceof ApiError && error.status === 409) {
      void loadProducts()
      void loadHotProducts()
    }
  } finally {
    addingId.value = null
  }
}
</script>

<template>
  <div class="home-view page-container">
    <section class="banner-section" aria-label="商城专题">
      <el-carousel
        v-if="dynamicBanners.length > 0"
        height="244px"
        :interval="5200"
        arrow="hover"
        indicator-position="none"
      >
        <el-carousel-item v-for="banner in dynamicBanners" :key="`dynamic-${banner.id}`">
          <div
            class="banner-slide dynamic-banner"
            :class="{
              'has-image': Boolean(banner.imageUrl),
              clickable: Boolean(banner.linkUrl),
            }"
            :style="dynamicBannerStyle(banner)"
            @click="openDynamicBanner(banner)"
          >
            <div class="banner-copy">
              <span class="banner-eyebrow">FlashMall 精选专题</span>
              <h1>{{ banner.title }}</h1>
              <p v-if="banner.subtitle">{{ banner.subtitle }}</p>
              <el-button
                v-if="banner.linkUrl"
                class="banner-cta"
                round
                @click.stop="openDynamicBanner(banner)"
              >
                {{ banner.linkText || '立即查看' }} →
              </el-button>
            </div>
            <div v-if="!banner.imageUrl" class="banner-art" aria-hidden="true">
              <span class="banner-orb orb-one"></span>
              <span class="banner-orb orb-two"></span>
              <span class="banner-emoji">🛍️</span>
            </div>
          </div>
        </el-carousel-item>
      </el-carousel>
      <el-carousel v-else height="244px" :interval="5200" arrow="hover" indicator-position="none">
        <el-carousel-item v-for="banner in BANNERS" :key="banner.eyebrow">
          <div class="banner-slide" :class="banner.theme">
            <div class="banner-copy">
              <span class="banner-eyebrow">{{ banner.eyebrow }}</span>
              <h1>
                {{ banner.title }}<span>{{ banner.highlight }}</span>
              </h1>
              <p>{{ banner.description }}</p>
              <el-button class="banner-cta" round @click="goTopic(banner)">
                {{ banner.actionLabel }} →
              </el-button>
            </div>
            <div class="banner-art" aria-hidden="true">
              <span class="banner-orb orb-one"></span>
              <span class="banner-orb orb-two"></span>
              <span class="banner-emoji">{{ banner.emoji }}</span>
              <span class="banner-accent">{{ banner.accent }}</span>
            </div>
          </div>
        </el-carousel-item>
      </el-carousel>
    </section>

    <section class="category-bar fm-card">
      <span class="category-label">商品分类</span>
      <div v-if="categoriesLoading" class="category-loading">分类加载中...</div>
      <div v-else-if="categoriesError" class="category-error">
        {{ categoriesError }}
        <el-button link type="primary" @click="loadCategories">重试</el-button>
      </div>
      <div v-else class="category-list">
        <button
          type="button"
          class="category-chip"
          :class="{ active: activeCategoryId === null }"
          @click="selectCategory(null)"
        >
          全部
        </button>
        <button
          v-for="category in categories"
          :key="category.id"
          type="button"
          class="category-chip"
          :class="{ active: activeCategoryId === category.id }"
          @click="selectCategory(category.id)"
        >
          {{ category.name }}
        </button>
        <span v-if="categories.length === 0" class="muted">暂无分类</span>
      </div>
    </section>

    <section class="topics-section">
      <div class="topics-head">
        <h2>热门专题</h2>
        <span>按场景快速发现好物</span>
      </div>
      <div class="topic-grid">
        <button
          v-for="topic in TOPICS"
          :key="topic.title"
          type="button"
          class="topic-card"
          :class="topic.tone"
          @click="goTopic(topic)"
        >
          <span class="topic-emoji">{{ topic.emoji }}</span>
          <span class="topic-text">
            <strong>{{ topic.title }}</strong>
            <small>{{ topic.subtitle }}</small>
          </span>
          <span class="topic-arrow">→</span>
        </button>
      </div>
    </section>

    <section class="search-discovery fm-card" aria-label="搜索发现">
      <div class="discovery-row">
        <span class="discovery-label">🔥 热门搜索</span>
        <div class="discovery-chips">
          <button
            v-for="term in HOT_KEYWORDS"
            :key="term"
            type="button"
            class="discovery-chip"
            :class="{ active: keyword === term }"
            @click="searchByKeyword(term)"
          >
            {{ term }}
          </button>
        </div>
      </div>
      <div v-if="searchHistory.length > 0" class="discovery-row history-row">
        <span class="discovery-label">🕘 最近搜索</span>
        <div class="discovery-chips">
          <button
            v-for="term in searchHistory"
            :key="term"
            type="button"
            class="discovery-chip"
            :class="{ active: keyword === term }"
            @click="searchByKeyword(term)"
          >
            {{ term }}
          </button>
          <button type="button" class="clear-history" @click="clearHistory">清空历史</button>
        </div>
      </div>
    </section>

    <section v-if="showHotSection" class="hot-section">
      <div class="section-head">
        <div>
          <h2>热销推荐</h2>
          <p>大家都在买 · 按累计销量精选</p>
        </div>
        <el-button text type="primary" @click="updateQuery({ sort: 'sales_desc', page: 1 })">
          查看销量榜 →
        </el-button>
      </div>
      <div class="hot-grid">
        <article
          v-for="(product, index) in hotProducts"
          :key="`hot-${product.id}`"
          class="fm-card hot-card"
          @click="goDetail(product.id)"
        >
          <div class="hot-thumb">
            <ProductImage :src="product.imageUrl" :alt="product.name" />
            <span class="hot-rank" :class="{ top: index < 3 }">TOP {{ index + 1 }}</span>
          </div>
          <div class="hot-body">
            <h3>{{ product.name }}</h3>
            <div class="hot-meta">
              <span class="hot-cat">{{ product.categoryName || '未分类' }}</span>
              <span class="hot-sales">已售 {{ product.salesCount ?? 0 }} 件</span>
            </div>
            <div class="hot-footer">
              <span class="product-price">{{ formatMoney(product.price) }}</span>
              <el-button
                type="primary"
                size="small"
                round
                :loading="addingId === product.id"
                :disabled="product.stock <= 0 || addingId !== null"
                @click.stop="quickAdd(product)"
              >
                {{ product.stock <= 0 ? '已售罄' : '加入购物车' }}
              </el-button>
            </div>
          </div>
        </article>
      </div>
    </section>

    <section class="products-section">
      <div class="section-head">
        <div>
          <h2>{{ heading }}</h2>
          <p v-if="!errorMessage">共 {{ total }} 件商品</p>
        </div>
        <el-button v-if="hasAnyFilter" text type="primary" @click="resetFilters">
          查看全部商品
        </el-button>
      </div>

      <div class="filter-toolbar fm-card">
        <div class="filter-group">
          <span class="filter-label">排序</span>
          <el-select
            class="sort-select"
            :model-value="sort"
            @change="handleSortChange"
          >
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
        <p>调整排序、价格区间或库存筛选，换个关键词再试试</p>
        <el-button type="primary" round @click="resetFilters">查看全部商品</el-button>
      </div>

      <template v-else>
        <div v-loading="loading" class="product-grid">
          <article
            v-for="product in products"
            :key="product.id"
            class="fm-card product-card"
            @click="goDetail(product.id)"
          >
            <div class="product-thumb">
              <ProductImage :src="product.imageUrl" :alt="product.name" />
              <span v-if="product.stock <= 0" class="sold-out-mask">已售罄</span>
            </div>
            <div class="product-body">
              <div class="product-meta">
                <span class="product-cat">{{ product.categoryName || '未分类' }}</span>
                <span class="product-sales">已售 {{ product.salesCount ?? 0 }}</span>
              </div>
              <h3 class="product-name">{{ product.name }}</h3>
              <p class="product-desc">{{ product.description || '暂无商品描述' }}</p>
              <div class="product-footer">
                <div class="product-price-wrap">
                  <span class="product-price">{{ formatMoney(product.price) }}</span>
                  <span v-if="product.stock > 0" class="stock-hint">库存 {{ product.stock }}</span>
                  <span v-else class="stock-hint sold-out-hint">暂时缺货</span>
                </div>
                <el-button
                  type="primary"
                  size="small"
                  round
                  :loading="addingId === product.id"
                  :disabled="product.stock <= 0 || addingId !== null"
                  @click.stop="quickAdd(product)"
                >
                  {{ product.stock <= 0 ? '已售罄' : '加入购物车' }}
                </el-button>
              </div>
            </div>
          </article>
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
    </section>
  </div>
</template>

<style scoped>
.home-view {
  padding-top: 22px;
  padding-bottom: 28px;
}

/* ---------- Banner 轮播 ---------- */
.banner-section {
  margin-bottom: 18px;
  border-radius: 20px;
  overflow: hidden;
  box-shadow: 0 14px 32px rgba(120, 70, 40, 0.16);
}

.banner-slide {
  position: relative;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 24px;
  height: 100%;
  padding: 26px 42px;
  overflow: hidden;
  color: #fff;
}

.banner-digital {
  background: linear-gradient(120deg, #ff6a2b 0%, #f4511e 50%, #c93a0c 100%);
}

.banner-home {
  background: linear-gradient(120deg, #3f9a84 0%, #2f7d69 52%, #235f51 100%);
}

.banner-coffee {
  background: linear-gradient(120deg, #a8673f 0%, #854a2b 52%, #61331c 100%);
}

.dynamic-banner {
  background-color: #d84314;
  background-position: center;
  background-size: cover;
  background-repeat: no-repeat;
}

.dynamic-banner.clickable {
  cursor: pointer;
}

.dynamic-banner.has-image .banner-copy {
  max-width: 620px;
}

.dynamic-banner.has-image .banner-copy h1 {
  text-shadow: 0 4px 18px rgba(0, 0, 0, 0.28);
}

.banner-copy {
  position: relative;
  z-index: 1;
  max-width: 620px;
}

.banner-eyebrow {
  display: inline-block;
  padding: 4px 12px;
  margin-bottom: 10px;
  border-radius: 999px;
  background: rgba(255, 255, 255, 0.18);
  font-size: 12px;
  font-weight: 600;
  letter-spacing: 0.3px;
}

.banner-copy h1 {
  margin: 0 0 8px;
  font-size: 32px;
  line-height: 1.25;
  font-weight: 800;
  letter-spacing: 0.5px;
}

.banner-copy h1 span {
  color: #ffe27a;
}

.banner-copy p {
  margin: 0 0 16px;
  font-size: 14px;
  line-height: 1.7;
  color: rgba(255, 255, 255, 0.9);
}

.banner-slide .banner-cta {
  border-color: #fff;
  background: #fff;
  color: #c93a0c;
  font-weight: 700;
}

.banner-slide .banner-cta:hover,
.banner-slide .banner-cta:focus {
  border-color: #fff;
  background: #fff7f2;
  color: #b33308;
}

.banner-art {
  position: relative;
  flex: 0 0 210px;
  height: 170px;
  display: grid;
  place-items: center;
}

.banner-orb {
  position: absolute;
  border-radius: 50%;
  background: rgba(255, 255, 255, 0.14);
}

.orb-one {
  width: 156px;
  height: 156px;
}

.orb-two {
  width: 92px;
  height: 92px;
  right: 10px;
  bottom: 6px;
  background: rgba(255, 255, 255, 0.2);
}

.banner-emoji {
  position: relative;
  z-index: 1;
  font-size: 82px;
  line-height: 1;
  filter: drop-shadow(0 10px 16px rgba(30, 14, 4, 0.28));
  transform: rotate(-6deg);
}

.banner-accent {
  position: absolute;
  right: 8px;
  bottom: 4px;
  z-index: 2;
  font-size: 38px;
  line-height: 1;
  filter: drop-shadow(0 6px 10px rgba(30, 14, 4, 0.22));
  transform: rotate(8deg);
}

/* ---------- 分类 ---------- */
.category-bar {
  display: flex;
  align-items: flex-start;
  gap: 16px;
  padding: 14px 20px;
  margin-bottom: 20px;
}

.category-label {
  flex: 0 0 auto;
  padding-top: 7px;
  color: #8a7f78;
  font-size: 13px;
  font-weight: 600;
}

.category-list {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
}

.category-chip {
  padding: 7px 16px;
  border: 1px solid #f0e1d8;
  border-radius: 999px;
  background: #fffaf7;
  color: #5c4a40;
  font-size: 14px;
  cursor: pointer;
  transition: all 0.18s ease;
}

.category-chip:hover {
  border-color: #f4511e;
  color: #f4511e;
}

.category-chip.active {
  border-color: #f4511e;
  background: linear-gradient(135deg, #ff6a2b, #f4511e);
  color: #fff;
  box-shadow: 0 4px 12px rgba(244, 81, 30, 0.28);
}

.category-loading,
.category-error {
  padding-top: 6px;
  font-size: 14px;
  color: #8a7f78;
}

.category-error {
  color: #d93a12;
}

/* ---------- 热门专题 ---------- */
.topics-section {
  margin-bottom: 18px;
}

.topics-head {
  display: flex;
  align-items: baseline;
  gap: 10px;
  margin-bottom: 10px;
}

.topics-head h2 {
  margin: 0;
  font-size: 20px;
  color: #2c2320;
}

.topics-head span {
  font-size: 13px;
  color: #9a8f88;
}

.topic-grid {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 14px;
}

.topic-card {
  display: flex;
  align-items: center;
  gap: 12px;
  width: 100%;
  padding: 13px 15px;
  border: 1px solid var(--fm-border);
  border-radius: 16px;
  background: #fff;
  text-align: left;
  cursor: pointer;
  transition: transform 0.18s ease, box-shadow 0.18s ease, border-color 0.18s ease;
}

.topic-card:hover {
  transform: translateY(-2px);
  border-color: #f5bda7;
  box-shadow: 0 10px 22px rgba(120, 70, 40, 0.1);
}

.topic-emoji {
  display: grid;
  place-items: center;
  flex: 0 0 42px;
  width: 42px;
  height: 42px;
  border-radius: 12px;
  background: #fff1ea;
  font-size: 22px;
  line-height: 1;
}

.topic-card.tone-green .topic-emoji {
  background: #e9f6f1;
}

.topic-card.tone-blue .topic-emoji {
  background: #eaf2ff;
}

.topic-card.tone-brown .topic-emoji {
  background: #f8eee5;
}

.topic-text {
  display: flex;
  flex-direction: column;
  gap: 2px;
  flex: 1;
  min-width: 0;
}

.topic-text strong {
  font-size: 15px;
  color: #2c2320;
}

.topic-text small {
  overflow: hidden;
  color: #9a8f88;
  font-size: 12px;
  white-space: nowrap;
  text-overflow: ellipsis;
}

.topic-arrow {
  color: #c5b8b0;
  font-weight: 700;
  transition: transform 0.18s ease, color 0.18s ease;
}

.topic-card:hover .topic-arrow {
  color: #f4511e;
  transform: translateX(3px);
}

/* ---------- 搜索发现 ---------- */
.search-discovery {
  display: flex;
  flex-direction: column;
  gap: 10px;
  padding: 13px 18px;
  margin-bottom: 22px;
}

.discovery-row {
  display: flex;
  align-items: flex-start;
  gap: 12px;
}

.discovery-label {
  flex: 0 0 92px;
  padding-top: 5px;
  color: #5c4a40;
  font-size: 13px;
  font-weight: 700;
  white-space: nowrap;
}

.discovery-chips {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
}

.discovery-chip {
  padding: 4px 12px;
  border: 1px solid #f0e1d8;
  border-radius: 999px;
  background: #fffaf7;
  color: #5c4a40;
  font-size: 13px;
  cursor: pointer;
  transition: all 0.16s ease;
}

.discovery-chip:hover,
.discovery-chip.active {
  border-color: #f4511e;
  background: #fff3ec;
  color: #f4511e;
}

.history-row {
  padding-top: 10px;
  border-top: 1px dashed #f1e6df;
}

.clear-history {
  margin-left: 2px;
  padding: 4px 6px;
  border: none;
  background: transparent;
  color: #a39891;
  font-size: 12px;
  cursor: pointer;
}

.clear-history:hover {
  color: #f4511e;
}

/* ---------- 区块标题 ---------- */
.section-head {
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 14px;
}

.section-head h2 {
  margin: 0;
  font-size: 22px;
  color: #2c2320;
}

.section-head p {
  margin: 4px 0 0;
  font-size: 13px;
  color: #9a8f88;
}

/* ---------- 热销推荐 ---------- */
.hot-section {
  margin-bottom: 26px;
}

.hot-grid {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 16px;
}

.hot-card {
  overflow: hidden;
  cursor: pointer;
  transition: transform 0.18s ease, box-shadow 0.18s ease;
}

.hot-card:hover {
  transform: translateY(-3px);
  box-shadow: 0 12px 28px rgba(120, 70, 40, 0.12);
}

.hot-thumb {
  position: relative;
  aspect-ratio: 16 / 10;
  overflow: hidden;
}

.hot-thumb :deep(.fm-image img) {
  transition: transform 0.35s ease;
}

.hot-card:hover .hot-thumb :deep(.fm-image img) {
  transform: scale(1.05);
}

.hot-rank {
  position: absolute;
  top: 10px;
  left: 10px;
  z-index: 1;
  padding: 3px 9px;
  border-radius: 999px;
  background: rgba(44, 35, 32, 0.76);
  color: #fff;
  font-size: 11px;
  font-weight: 800;
  letter-spacing: 0.3px;
  backdrop-filter: blur(4px);
}

.hot-rank.top {
  background: linear-gradient(135deg, #ff7a33, #f4511e);
  box-shadow: 0 4px 10px rgba(244, 81, 30, 0.3);
}

.hot-body {
  padding: 12px 14px 14px;
}

.hot-body h3 {
  margin: 0 0 6px;
  overflow: hidden;
  color: #2c2320;
  font-size: 15px;
  line-height: 1.4;
  white-space: nowrap;
  text-overflow: ellipsis;
}

.hot-meta {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  margin-bottom: 10px;
}

.hot-cat {
  color: #d9531e;
  font-size: 12px;
  font-weight: 600;
}

.hot-sales {
  color: #9a8f88;
  font-size: 12px;
  white-space: nowrap;
}

.hot-footer {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

/* ---------- 筛选工具栏 ---------- */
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

/* ---------- 商品网格 ---------- */
.product-grid {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 18px;
  min-height: 120px;
}

.product-card {
  overflow: hidden;
  cursor: pointer;
  transition: transform 0.18s ease, box-shadow 0.18s ease;
}

.product-card:hover {
  transform: translateY(-3px);
  box-shadow: 0 12px 28px rgba(120, 70, 40, 0.12);
}

.product-thumb {
  position: relative;
  aspect-ratio: 4 / 3;
  overflow: hidden;
}

.product-thumb :deep(.fm-image img) {
  transition: transform 0.35s ease;
}

.product-card:hover .product-thumb :deep(.fm-image img) {
  transform: scale(1.045);
}

.sold-out-mask {
  position: absolute;
  inset: 0;
  display: grid;
  place-items: center;
  background: rgba(38, 28, 22, 0.5);
  color: #fff;
  font-size: 16px;
  font-weight: 700;
  letter-spacing: 2px;
}

.product-body {
  padding: 14px 16px 16px;
}

.product-meta {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.product-cat {
  display: inline-block;
  padding: 2px 8px;
  border-radius: 6px;
  background: #fff1ea;
  color: #d9531e;
  font-size: 12px;
  font-weight: 600;
}

.product-sales {
  color: #a39891;
  font-size: 12px;
  white-space: nowrap;
}

.product-name {
  margin: 8px 0 4px;
  font-size: 16px;
  line-height: 1.45;
  color: #2c2320;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}

.product-desc {
  margin: 0 0 12px;
  min-height: 38px;
  font-size: 13px;
  line-height: 1.5;
  color: #9a8f88;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}

.product-footer {
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  gap: 8px;
}

.product-price-wrap {
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.product-price {
  color: #f4511e;
  font-size: 20px;
  font-weight: 800;
  line-height: 1.2;
}

.stock-hint {
  font-size: 12px;
  color: #a39891;
}

.sold-out-hint {
  color: #c45656;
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

@media (max-width: 1080px) {
  .product-grid {
    grid-template-columns: repeat(3, minmax(0, 1fr));
  }

  .topic-grid,
  .hot-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}

@media (max-width: 820px) {
  .banner-slide {
    padding: 22px 26px;
  }

  .banner-copy h1 {
    font-size: 28px;
  }

  .banner-art {
    flex-basis: 170px;
  }

  .banner-emoji {
    font-size: 64px;
  }

  .banner-accent {
    font-size: 30px;
  }

  .product-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }

  .category-bar {
    flex-direction: column;
    gap: 8px;
  }

  .category-label {
    padding-top: 0;
  }

  .stock-toggle {
    margin-left: 0;
  }
}

@media (max-width: 620px) {
  .banner-slide {
    padding: 20px 22px;
  }

  .banner-copy h1 {
    font-size: 24px;
  }

  .banner-copy p {
    margin-bottom: 12px;
    font-size: 12.5px;
    line-height: 1.55;
  }

  .banner-art {
    display: none;
  }

  .discovery-row {
    flex-direction: column;
    gap: 6px;
  }

  .discovery-label {
    flex: none;
    padding-top: 0;
  }
}

@media (max-width: 520px) {
  .product-grid,
  .hot-grid {
    grid-template-columns: 1fr;
  }

  .product-thumb {
    aspect-ratio: 16 / 9;
  }

  .topics-head {
    flex-direction: column;
    gap: 2px;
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
</style>
