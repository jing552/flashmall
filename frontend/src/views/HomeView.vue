<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { listCategoriesApi, listProductsApi } from '../api/catalog'
import { ApiError, getErrorMessage } from '../api/http'
import ProductImage from '../components/ProductImage.vue'
import { useAuthStore } from '../stores/auth'
import { useCartStore } from '../stores/cart'
import { formatMoney } from '../utils/format'
import type { Category, Product } from '../types'

const PAGE_SIZE = 10

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()
const cart = useCartStore()

const categories = ref<Category[]>([])
const categoriesLoading = ref(true)
const categoriesError = ref('')
const products = ref<Product[]>([])
const total = ref(0)
const loading = ref(false)
const errorMessage = ref('')
const addingId = ref<number | null>(null)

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

const activeCategory = computed(
  () => categories.value.find((category) => category.id === activeCategoryId.value) ?? null,
)

const heading = computed(() => {
  if (keyword.value) return `“${keyword.value}” 的搜索结果`
  if (activeCategory.value) return activeCategory.value.name
  return '精选好物'
})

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

onMounted(() => {
  void loadCategories()
})

function updateQuery(patch: { categoryId?: number | null; page?: number }) {
  const nextCategoryId = patch.categoryId !== undefined ? patch.categoryId : activeCategoryId.value
  const nextPage = patch.page !== undefined ? patch.page : 1
  const query: Record<string, string> = {}
  if (nextCategoryId) query.categoryId = String(nextCategoryId)
  if (keyword.value) query.keyword = keyword.value
  if (nextPage > 1) query.page = String(nextPage)
  router.push({ name: 'home', query })
}

function selectCategory(categoryId: number | null) {
  if (categoryId === activeCategoryId.value && page.value === 1) return
  updateQuery({ categoryId, page: 1 })
}

function handlePageChange(nextPage: number) {
  updateQuery({ page: nextPage })
  window.scrollTo({ top: 0, behavior: 'smooth' })
}

function resetFilters() {
  router.push({ name: 'home' })
}

function goDetail(id: number) {
  router.push({ name: 'product-detail', params: { id: String(id) } })
}

async function quickAdd(product: Product) {
  if (addingId.value !== null) return
  if (!auth.isLoggedIn) {
    ElMessage.info('请先登录后再加入购物车')
    await router.push({ name: 'login', query: { redirect: route.fullPath } })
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
    }
  } finally {
    addingId.value = null
  }
}
</script>

<template>
  <div class="home-view page-container">
    <section class="hero">
      <div class="hero-content">
        <span class="hero-badge">⚡ 闪电好物 · 限时精选</span>
        <h1>好物不等待，<span>一键闪购</span></h1>
        <p>精选日常好物，价格透明、库存实时，像闪电一样快速下单。</p>
        <div class="hero-points">
          <span>✓ 正品好物</span>
          <span>✓ 极速下单</span>
          <span>✓ 30 分钟安心支付</span>
        </div>
      </div>
      <div class="hero-art" aria-hidden="true">
        <div class="hero-circle circle-one"></div>
        <div class="hero-circle circle-two"></div>
        <div class="hero-bolt">⚡</div>
      </div>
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

    <section class="products-section">
      <div class="section-head">
        <div>
          <h2>{{ heading }}</h2>
          <p v-if="!errorMessage">共 {{ total }} 件商品</p>
        </div>
        <el-button
          v-if="activeCategoryId || keyword || page > 1"
          text
          type="primary"
          @click="resetFilters"
        >
          查看全部商品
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
        <p>换个关键词或分类试试吧</p>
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
              <span class="product-cat">{{ product.categoryName || '未分类' }}</span>
              <h3 class="product-name">{{ product.name }}</h3>
              <p class="product-desc">{{ product.description || '暂无商品描述' }}</p>
              <div class="product-footer">
                <div class="product-price-wrap">
                  <span class="product-price">{{ formatMoney(product.price) }}</span>
                  <span v-if="product.stock > 0" class="stock-hint">库存 {{ product.stock }}</span>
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
  padding-top: 24px;
}

.hero {
  position: relative;
  overflow: hidden;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 24px;
  min-height: 220px;
  padding: 36px 44px;
  margin-bottom: 20px;
  border-radius: 20px;
  background: linear-gradient(120deg, #ff6a2b 0%, #f4511e 48%, #d93a12 100%);
  color: #fff;
  box-shadow: 0 14px 32px rgba(244, 81, 30, 0.24);
}

.hero-content {
  position: relative;
  z-index: 1;
  max-width: 640px;
}

.hero-badge {
  display: inline-block;
  padding: 4px 12px;
  margin-bottom: 14px;
  border-radius: 999px;
  background: rgba(255, 255, 255, 0.18);
  font-size: 13px;
  font-weight: 600;
  letter-spacing: 0.3px;
}

.hero h1 {
  margin: 0 0 10px;
  font-size: 36px;
  line-height: 1.25;
  font-weight: 800;
  letter-spacing: 0.5px;
}

.hero h1 span {
  color: #ffe27a;
}

.hero p {
  margin: 0 0 18px;
  font-size: 15px;
  line-height: 1.7;
  color: rgba(255, 255, 255, 0.9);
}

.hero-points {
  display: flex;
  flex-wrap: wrap;
  gap: 10px 22px;
  font-size: 14px;
  color: rgba(255, 255, 255, 0.95);
}

.hero-art {
  position: relative;
  flex: 0 0 200px;
  height: 160px;
  display: grid;
  place-items: center;
}

.hero-circle {
  position: absolute;
  border-radius: 50%;
  background: rgba(255, 255, 255, 0.14);
}

.circle-one {
  width: 150px;
  height: 150px;
}

.circle-two {
  width: 92px;
  height: 92px;
  background: rgba(255, 255, 255, 0.2);
}

.hero-bolt {
  position: relative;
  font-size: 72px;
  line-height: 1;
  filter: drop-shadow(0 8px 14px rgba(150, 35, 0, 0.35));
}

.category-bar {
  display: flex;
  align-items: flex-start;
  gap: 16px;
  padding: 16px 20px;
  margin-bottom: 24px;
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

.section-head {
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 16px;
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

.product-cat {
  display: inline-block;
  padding: 2px 8px;
  border-radius: 6px;
  background: #fff1ea;
  color: #d9531e;
  font-size: 12px;
  font-weight: 600;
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
}

@media (max-width: 820px) {
  .hero {
    padding: 26px 24px;
    min-height: 0;
  }

  .hero h1 {
    font-size: 28px;
  }

  .hero-art {
    display: none;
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
}

@media (max-width: 520px) {
  .product-grid {
    grid-template-columns: 1fr;
  }

  .product-thumb {
    aspect-ratio: 16 / 9;
  }
}
</style>
