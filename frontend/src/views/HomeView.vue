<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { listCategoriesApi, listProductsApi, listRecommendationsApi } from '../api/catalog'
import { listPublicSiteContentsApi } from '../api/content'
import { listHotSearchApi } from '../api/search'
import { ApiError, getErrorMessage } from '../api/http'
import ProductCard from '../components/ProductCard.vue'
import ProductImage from '../components/ProductImage.vue'
import { useAuthStore } from '../stores/auth'
import { useCartStore } from '../stores/cart'
import { hasMultipleActiveSkus } from '../utils/product'
import { formatMoney } from '../utils/format'
import { HOT_KEYWORDS, readSearchHistory } from '../utils/searchHistory'
import type { Category, Product, SiteContent } from '../types'

const HOT_PAGE_SIZE = 3
const INITIAL_RECOMMENDATIONS = 8
const LOAD_MORE_STEP = 4
const MAX_RECOMMENDATIONS = 16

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

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()
const cart = useCartStore()

const dynamicBanners = ref<SiteContent[]>([])
const categories = ref<Category[]>([])
const hotProducts = ref<Product[]>([])
const recommendations = ref<Product[]>([])
const visibleCount = ref(INITIAL_RECOMMENDATIONS)
const loadingRecommendations = ref(true)
const recommendationError = ref('')
const hasSearchHistory = ref(false)
const addingId = ref<number | null>(null)

const recommendedProducts = computed(() => recommendations.value.slice(0, visibleCount.value))
const canLoadMore = computed(
  () =>
    visibleCount.value <
    Math.min(recommendations.value.length, MAX_RECOMMENDATIONS),
)
const recommendationSubtitle = computed(() =>
  hasSearchHistory.value ? '根据你的最近搜索与热门趋势精选' : '结合热门趋势为你精选',
)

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
  try {
    categories.value = await listCategoriesApi()
  } catch {
    categories.value = []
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

async function loadRecommendations() {
  loadingRecommendations.value = true
  recommendationError.value = ''
  try {
    const history = readSearchHistory()
    hasSearchHistory.value = history.length > 0
    let hotKeywords: string[] = [...HOT_KEYWORDS]
    try {
      const list = await listHotSearchApi(8)
      if (list.length > 0) hotKeywords = list
    } catch {
      // 热搜接口不可用时使用本地静态兜底词
    }
    const keywords = Array.from(new Set([...history, ...hotKeywords])).slice(0, 10)
    const data = await listRecommendationsApi(keywords, MAX_RECOMMENDATIONS)
    recommendations.value = data
    visibleCount.value = Math.min(INITIAL_RECOMMENDATIONS, data.length)
  } catch (error) {
    recommendations.value = []
    recommendationError.value = getErrorMessage(error, '推荐商品加载失败，请稍后重试')
  } finally {
    loadingRecommendations.value = false
  }
}

function loadMore() {
  visibleCount.value = Math.min(
    visibleCount.value + LOAD_MORE_STEP,
    recommendations.value.length,
    MAX_RECOMMENDATIONS,
  )
}

function goTopic(entry: Pick<TopicEntry, 'categoryName' | 'keyword'>) {
  const category = categories.value.find((item) => item.name === entry.categoryName)
  if (category) {
    void router.push({ name: 'categories', query: { categoryId: String(category.id) } })
  } else {
    void router.push({ name: 'search', query: { keyword: entry.keyword } })
  }
}

function goDetail(id: number) {
  void router.push({ name: 'product-detail', params: { id: String(id) } })
}

function goSalesRanking() {
  void router.push({ name: 'sales-ranking' })
}

function goCategories() {
  void router.push({ name: 'categories' })
}

async function quickAddHot(product: Product) {
  if (addingId.value !== null) return
  if (hasMultipleActiveSkus(product.skus)) {
    goDetail(product.id)
    return
  }
  if (auth.isAdmin) {
    ElMessage.info('管理员账号仅支持浏览商品')
    return
  }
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
    ElMessage.error(getErrorMessage(error, '加入购物车失败，请稍后重试'))
    if (error instanceof ApiError && error.status === 409) {
      await Promise.all([loadHotProducts(), loadRecommendations()])
    }
  } finally {
    addingId.value = null
  }
}

async function handleRecommendationConflict() {
  await Promise.all([loadHotProducts(), loadRecommendations()])
}

onMounted(() => {
  void loadPublicBanners()
  void loadCategories()
  void loadHotProducts()
  void loadRecommendations()
})
</script>

<template>
  <div class="home-view page-container">
    <section class="banner-section" aria-label="商城专题">
      <el-carousel
        v-if="dynamicBanners.length > 0"
        height="200px"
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
      <el-carousel v-else height="200px" :interval="5200" arrow="hover" indicator-position="none">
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

    <section v-if="hotProducts.length > 0" class="hot-section">
      <div class="section-head">
        <div>
          <h2>热销榜</h2>
          <p>近期人气好物 · 按累计销量精选</p>
        </div>
        <el-button text type="primary" @click="goSalesRanking">
          查看完整榜单 →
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
            <div class="hot-meta">
              <span class="hot-cat">{{ product.categoryName || '未分类' }}</span>
            </div>
            <h3>{{ product.name }}</h3>
            <div class="hot-footer">
              <span class="hot-price">{{ formatMoney(product.price) }}</span>
              <el-button
                type="primary"
                size="small"
                round
                :loading="addingId === product.id"
                :disabled="auth.isAdmin || product.stock <= 0 || addingId !== null"
                @click.stop="quickAddHot(product)"
              >
                {{ auth.isAdmin ? '仅浏览' : product.stock <= 0 ? '已售罄' : '加入购物车' }}
              </el-button>
            </div>
          </div>
        </article>
      </div>
    </section>

    <section class="recommend-section">
      <div class="section-head">
        <div>
          <h2>为你推荐</h2>
          <p>{{ recommendationSubtitle }}</p>
        </div>
        <el-button text type="primary" @click="goCategories">
          查看全部分类 →
        </el-button>
      </div>

      <div v-if="loadingRecommendations" class="product-grid">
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

      <div v-else-if="recommendationError" class="state-card error-state">
        <div class="state-icon">⚠️</div>
        <h3>推荐商品加载失败</h3>
        <p>{{ recommendationError }}</p>
        <el-button type="primary" round @click="loadRecommendations">重新加载</el-button>
      </div>

      <div v-else-if="recommendations.length === 0" class="state-card empty-state">
        <div class="state-icon">🛍️</div>
        <h3>暂无推荐商品</h3>
        <p>去分类页看看其他好物吧</p>
        <el-button type="primary" round @click="goCategories">查看全部分类</el-button>
      </div>

      <template v-else>
        <div class="product-grid">
          <ProductCard
            v-for="product in recommendedProducts"
            :key="product.id"
            :product="product"
            @conflict="handleRecommendationConflict"
          />
        </div>

        <div class="load-more-wrap">
          <el-button v-if="canLoadMore" round size="large" @click="loadMore">
            加载更多好物
          </el-button>
          <template v-else>
            <span class="load-more-tip">已经到底啦，去分类页发现更多好物吧</span>
            <el-button round type="primary" plain @click="goCategories">查看全部分类</el-button>
          </template>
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
  gap: 20px;
  height: 100%;
  padding: 20px 36px;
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
  padding: 3px 11px;
  margin-bottom: 8px;
  border-radius: 999px;
  background: rgba(255, 255, 255, 0.18);
  font-size: 12px;
  font-weight: 600;
  letter-spacing: 0.3px;
}

.banner-copy h1 {
  margin: 0 0 6px;
  font-size: 28px;
  line-height: 1.25;
  font-weight: 800;
  letter-spacing: 0.5px;
}

.banner-copy h1 span {
  color: #ffe27a;
}

.banner-copy p {
  margin: 0 0 12px;
  font-size: 13px;
  line-height: 1.55;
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
  flex: 0 0 190px;
  height: 150px;
  display: grid;
  place-items: center;
}

.banner-orb {
  position: absolute;
  border-radius: 50%;
  background: rgba(255, 255, 255, 0.14);
}

.orb-one {
  width: 136px;
  height: 136px;
}

.orb-two {
  width: 80px;
  height: 80px;
  right: 10px;
  bottom: 6px;
  background: rgba(255, 255, 255, 0.2);
}

.banner-emoji {
  position: relative;
  z-index: 1;
  font-size: 70px;
  line-height: 1;
  filter: drop-shadow(0 10px 16px rgba(30, 14, 4, 0.28));
  transform: rotate(-6deg);
}

.banner-accent {
  position: absolute;
  right: 8px;
  bottom: 4px;
  z-index: 2;
  font-size: 32px;
  line-height: 1;
  filter: drop-shadow(0 6px 10px rgba(30, 14, 4, 0.22));
  transform: rotate(8deg);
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

/* ---------- 热销榜 ---------- */
.hot-section {
  margin-bottom: 20px;
}

.hot-grid {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 14px;
}

.hot-card {
  display: flex;
  align-items: stretch;
  min-height: 116px;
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
  flex: 0 0 38%;
  min-width: 112px;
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
  top: 8px;
  left: 8px;
  z-index: 1;
  padding: 2px 8px;
  border-radius: 999px;
  background: rgba(44, 35, 32, 0.76);
  color: #fff;
  font-size: 10px;
  font-weight: 800;
  letter-spacing: 0.3px;
  backdrop-filter: blur(4px);
}

.hot-rank.top {
  background: linear-gradient(135deg, #ff7a33, #f4511e);
  box-shadow: 0 4px 10px rgba(244, 81, 30, 0.3);
}

.hot-body {
  display: flex;
  flex: 1;
  flex-direction: column;
  min-width: 0;
  padding: 10px 12px;
}

.hot-body h3 {
  margin: 4px 0 8px;
  overflow: hidden;
  color: #2c2320;
  font-size: 14px;
  line-height: 1.4;
  white-space: nowrap;
  text-overflow: ellipsis;
}

.hot-meta {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.hot-cat {
  color: #d9531e;
  font-size: 11px;
  font-weight: 600;
}

.hot-footer {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  margin-top: auto;
}

.hot-price {
  color: #f4511e;
  font-size: 17px;
  font-weight: 800;
  line-height: 1.2;
}

.hot-footer :deep(.el-button) {
  padding: 5px 10px;
  font-size: 12px;
}

/* ---------- 为你推荐 ---------- */
.recommend-section {
  margin-bottom: 10px;
}

.product-grid {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 18px;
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
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 10px;
  margin-top: 24px;
}

.load-more-tip {
  color: #9a8f88;
  font-size: 13px;
}

@media (max-width: 1080px) {
  .product-grid {
    grid-template-columns: repeat(3, minmax(0, 1fr));
  }
}

@media (max-width: 820px) {
  .banner-slide {
    padding: 18px 24px;
  }

  .banner-copy h1 {
    font-size: 24px;
  }

  .banner-art {
    flex-basis: 150px;
  }

  .banner-emoji {
    font-size: 56px;
  }

  .banner-accent {
    font-size: 26px;
  }

  .product-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }

  .hot-grid {
    grid-template-columns: 1fr;
  }
}

@media (max-width: 620px) {
  .banner-slide {
    padding: 16px 20px;
  }

  .banner-copy h1 {
    font-size: 22px;
  }

  .banner-copy p {
    margin-bottom: 10px;
    font-size: 12.5px;
    line-height: 1.5;
  }

  .banner-art {
    display: none;
  }
}

@media (max-width: 520px) {
  .product-grid,
  .hot-grid {
    grid-template-columns: 1fr;
  }
}
</style>
