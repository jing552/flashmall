<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { getProductApi } from '../api/catalog'
import { startConversationApi } from '../api/chat'
import { listCampaignCouponsApi } from '../api/coupon'
import { ApiError, getErrorMessage } from '../api/http'
import { listProductReviewsApi } from '../api/review'
import { listSeckillActivitiesApi } from '../api/seckill'
import { addFavoriteApi, getFavoriteStatusApi, removeFavoriteApi } from '../api/user'
import ProductImage from '../components/ProductImage.vue'
import { useAuthStore } from '../stores/auth'
import { useCartStore } from '../stores/cart'
import { formatDateTime, formatMoney } from '../utils/format'
import type { CouponView, Product, ProductReviewsView, ProductSku, SeckillActivityView, SkuSpec } from '../types'

const REVIEW_PAGE_SIZE = 5

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()
const cart = useCartStore()

const productId = computed(() => Number(route.params.id))
const product = ref<Product | null>(null)
const loading = ref(true)
const errorMessage = ref('')
const notFound = ref(false)
const quantity = ref(1)
const adding = ref(false)
const favorited = ref(false)
const favoriteLoading = ref(false)
const contacting = ref(false)
const selectedSkuId = ref<number | null>(null)
const selectedSpecs = ref<Record<string, string>>({})
const productSeckillActivities = ref<SeckillActivityView[]>([])
const campaignCoupons = ref<CouponView[]>([])

const reviews = ref<ProductReviewsView | null>(null)
const reviewPage = ref(1)
const reviewsLoading = ref(false)
const reviewsError = ref('')
let reviewSeq = 0

const activeSkus = computed<ProductSku[]>(() =>
  (product.value?.skus ?? []).filter((sku) => sku.enabled),
)
const selectedSku = computed<ProductSku | null>(() => {
  if (activeSkus.value.length === 0) return null
  return activeSkus.value.find((sku) => sku.id === selectedSkuId.value) ?? activeSkus.value[0]
})
const specGroups = computed<Array<{ name: string; values: string[] }>>(() => {
  const groups: Array<{ name: string; values: string[] }> = []
  const index = new Map<string, number>()
  for (const sku of activeSkus.value) {
    for (const spec of sku.specs ?? []) {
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
  return groups
})
const displayImage = computed(() => selectedSku.value?.imageUrl || product.value?.imageUrl || '')
const currentPrice = computed(() => selectedSku.value?.price ?? product.value?.price ?? 0)
const selectedSkuStock = computed(() => selectedSku.value?.stock ?? 0)
const maxQuantity = computed(() => Math.min(Math.max(selectedSkuStock.value, 1), 9999))
const isOwnShopProduct = computed(
  () => Boolean(product.value && auth.user?.shopId && product.value.shopId === auth.user.shopId),
)
const canBuy = computed(
  () =>
    Boolean(product.value && selectedSku.value) &&
    !auth.isAdmin &&
    !isOwnShopProduct.value &&
    selectedSkuStock.value > 0 &&
    quantity.value >= 1 &&
    quantity.value <= selectedSkuStock.value,
)
const selectedSkuLabel = computed(() => {
  const sku = selectedSku.value
  return sku && sku.specSummary && sku.specSummary !== '默认规格' ? `（${sku.specSummary}）` : ''
})
const averageRating = computed(() => Number(reviews.value?.averageRating ?? 0))

const seckillActivity = computed<SeckillActivityView | null>(() => {
  const sku = selectedSku.value
  if (!sku) return null
  return productSeckillActivities.value.find((activity) => activity.skuId === sku.id) ?? null
})

const applicableCampaignCoupons = computed(() => {
  const current = product.value
  if (!current) return []
  const categoryIds = new Set<number>()
  if (current.categoryId) categoryIds.add(current.categoryId)
  return campaignCoupons.value.filter((coupon) => {
    switch (coupon.scopeType) {
      case 'CATEGORY':
        return coupon.scopeId != null && categoryIds.has(Number(coupon.scopeId))
      case 'PRODUCT':
        return coupon.scopeId != null && Number(coupon.scopeId) === current.id
      case 'SHOP':
        return (
          coupon.scopeId != null &&
          current.shopId != null &&
          Number(coupon.scopeId) === Number(current.shopId)
        )
      default:
        return true
    }
  })
})

const couponSummary = computed(() =>
  applicableCampaignCoupons.value
    .slice(0, 3)
    .map((coupon) =>
      Number(coupon.thresholdAmount) > 0
        ? `满 ${Number(coupon.thresholdAmount)} 减 ${Number(coupon.discountAmount)}`
        : `无门槛减 ${Number(coupon.discountAmount)}`,
    )
    .join(' / '),
)

const seckillStateLabel = computed(() => {
  switch (seckillActivity.value?.status) {
    case 'RUNNING':
      return '进行中'
    case 'UPCOMING':
      return '即将开始'
    case 'SOLD_OUT':
      return '已抢光'
    default:
      return '已结束'
  }
})

const seckillActionLabel = computed(() => {
  const activity = seckillActivity.value
  if (!activity) return ''
  if (activity.status === 'RUNNING') {
    return auth.isLoggedIn && !auth.isBuyer ? '仅限买家参与' : '立即抢购'
  }
  if (activity.status === 'UPCOMING') return '查看秒杀专区'
  if (activity.status === 'SOLD_OUT') return '已抢光'
  return '查看秒杀专区'
})

const seckillActionDisabled = computed(
  () =>
    Boolean(seckillActivity.value) &&
    (seckillActivity.value?.status === 'SOLD_OUT' ||
      seckillActivity.value?.status === 'ENDED' ||
      (seckillActivity.value?.status === 'RUNNING' && auth.isLoggedIn && !auth.isBuyer)),
)

function specsToRecord(specs?: SkuSpec[]): Record<string, string> {
  const record: Record<string, string> = {}
  for (const spec of specs ?? []) record[spec.name] = spec.value
  return record
}

function initializeSelection(data: Product) {
  const skus = (data.skus ?? []).filter((sku) => sku.enabled)
  const preferred = skus.find((sku) => sku.id === selectedSkuId.value) ?? skus[0]
  selectedSkuId.value = preferred?.id ?? null
  selectedSpecs.value = specsToRecord(preferred?.specs)
  quantity.value = 1
}

function chooseSpec(name: string, value: string) {
  const candidates = activeSkus.value.filter((sku) =>
    (sku.specs ?? []).some((spec) => spec.name === name && spec.value === value),
  )
  if (candidates.length === 0) return
  const exact = candidates.find((sku) =>
    specGroups.value.every((group) =>
      (sku.specs ?? []).some(
        (spec) => spec.name === group.name && spec.value === selectedSpecs.value[group.name],
      ),
    ),
  )
  const otherValues = specGroups.value
    .filter((group) => group.name !== name)
    .map((group) => selectedSpecs.value[group.name])
    .filter(Boolean)
  const target =
    exact ??
    [...candidates].sort((left, right) => {
      const score = (sku: ProductSku) =>
        (sku.specs ?? []).filter(
          (spec) => spec.name !== name && otherValues.includes(spec.value),
        ).length
      return score(right) - score(left) || (right.stock > 0 ? 1 : 0) - (left.stock > 0 ? 1 : 0)
    })[0]
  selectedSkuId.value = target.id
  selectedSpecs.value = specsToRecord(target.specs)
  quantity.value = 1
}

function isSpecActive(name: string, value: string): boolean {
  return selectedSpecs.value[name] === value
}

function isSpecAvailable(name: string, value: string): boolean {
  return activeSkus.value.some((sku) =>
    (sku.specs ?? []).some((spec) => spec.name === name && spec.value === value),
  )
}

async function loadPromotions(id: number) {
  const [seckillResult, couponResult] = await Promise.allSettled([
    listSeckillActivitiesApi(),
    listCampaignCouponsApi(),
  ])
  if (productId.value !== id) return
  if (seckillResult.status === 'fulfilled') {
    const phaseRank: Record<string, number> = { RUNNING: 0, UPCOMING: 1, SOLD_OUT: 2, ENDED: 3 }
    productSeckillActivities.value = seckillResult.value
      .filter((activity) => activity.productId === id)
      .sort(
        (left, right) =>
          (phaseRank[left.status] ?? 9) - (phaseRank[right.status] ?? 9),
      )
  } else {
    productSeckillActivities.value = []
  }
  campaignCoupons.value = couponResult.status === 'fulfilled' ? couponResult.value : []
}

function goSeckill() {
  const activity = seckillActivity.value
  if (!activity || seckillActionDisabled.value) return
  if (activity.status === 'RUNNING') {
    void router.push({
      name: 'checkout',
      query: {
        seckillId: String(activity.id),
        skuId: String(activity.skuId),
        quantity: '1',
      },
    })
    return
  }
  void router.push({ name: 'seckill' })
}

async function loadReviews(page = reviewPage.value) {
  const id = productId.value
  const seq = ++reviewSeq
  reviewsLoading.value = true
  reviewsError.value = ''
  try {
    const result = await listProductReviewsApi(id, page, REVIEW_PAGE_SIZE)
    if (seq !== reviewSeq || productId.value !== id) return
    reviews.value = result
  } catch (error) {
    if (seq !== reviewSeq || productId.value !== id) return
    reviewsError.value = getErrorMessage(error, '评价加载失败，请稍后重试')
  } finally {
    if (seq === reviewSeq) reviewsLoading.value = false
  }
}

async function loadProduct() {
  const id = productId.value
  loading.value = true
  errorMessage.value = ''
  notFound.value = false
  product.value = null
  favorited.value = false
  selectedSkuId.value = null
  selectedSpecs.value = {}
  productSeckillActivities.value = []
  campaignCoupons.value = []
  reviews.value = null
  reviewPage.value = 1
  reviewSeq += 1
  reviewsError.value = ''
  if (!Number.isInteger(id) || id <= 0) {
    loading.value = false
    notFound.value = true
    errorMessage.value = '商品不存在或已下架'
    return
  }
  try {
    const data = await getProductApi(id)
    if (productId.value !== id) return
    product.value = data
    initializeSelection(data)
    void loadPromotions(id)
    void loadFavoriteStatus(id)
    void loadReviews(1)
  } catch (error) {
    if (productId.value !== id) return
    if (error instanceof ApiError && error.status === 404) {
      notFound.value = true
    }
    errorMessage.value = getErrorMessage(error, '商品加载失败，请稍后重试')
  } finally {
    if (productId.value === id) loading.value = false
  }
}

watch(
  productId,
  () => {
    void loadProduct()
  },
  { immediate: true },
)

function handleReviewPageChange(nextPage: number) {
  reviewPage.value = nextPage
  void loadReviews(nextPage)
}

async function loadFavoriteStatus(id: number) {
  if (!auth.isLoggedIn) return
  try {
    const result = await getFavoriteStatusApi(id)
    if (productId.value === id) favorited.value = result.favorited
  } catch {
    // 收藏状态获取失败不影响商品详情浏览
  }
}

function requireLogin(): boolean {
  if (auth.isLoggedIn) return true
  ElMessage.info('请先登录后再操作')
  void router.push({ name: 'login', query: { redirect: route.fullPath } })
  return false
}

async function toggleFavorite() {
  if (!product.value || favoriteLoading.value) return
  if (auth.isAdmin) {
    ElMessage.info('管理员账号仅支持浏览商品')
    return
  }
  if (!requireLogin()) return
  favoriteLoading.value = true
  try {
    const result = favorited.value
      ? await removeFavoriteApi(product.value.id)
      : await addFavoriteApi(product.value.id)
    favorited.value = result.favorited
    ElMessage.success(favorited.value ? '已加入收藏' : '已取消收藏')
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '收藏操作失败，请稍后重试'))
  } finally {
    favoriteLoading.value = false
  }
}

async function addToCart() {
  if (!product.value || !selectedSku.value || adding.value) return
  if (auth.isAdmin) {
    ElMessage.info('管理员账号仅支持浏览商品')
    return
  }
  if (!requireLogin()) return
  if (isOwnShopProduct.value) {
    ElMessage.warning('不能购买自己店铺的商品，请选择其他商品')
    return
  }
  if (!canBuy.value) {
    ElMessage.warning(
      selectedSkuStock.value <= 0 ? '当前规格已售罄，请选择其他规格' : '当前购买数量较多，请减少后再试',
    )
    return
  }
  adding.value = true
  try {
    await cart.addItem(product.value.id, quantity.value, selectedSku.value.id)
    ElMessage.success(`已将 ${quantity.value} 件「${product.value.name}${selectedSkuLabel.value}」加入购物车`)
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '加入购物车失败，请稍后重试'))
    if (error instanceof ApiError && error.status === 409) {
      void loadProduct()
    }
  } finally {
    adding.value = false
  }
}

function buyNow() {
  if (!product.value || !selectedSku.value) return
  if (auth.isAdmin) {
    ElMessage.info('管理员账号仅支持浏览商品')
    return
  }
  if (!requireLogin()) return
  if (isOwnShopProduct.value) {
    ElMessage.warning('不能购买自己店铺的商品，请选择其他商品')
    return
  }
  if (!canBuy.value) {
    ElMessage.warning(
      selectedSkuStock.value <= 0 ? '当前规格已售罄，请选择其他规格' : '当前购买数量较多，请减少后再试',
    )
    return
  }
  void router.push({
    name: 'checkout',
    query: {
      productId: String(product.value.id),
      skuId: String(selectedSku.value.id),
      quantity: String(quantity.value),
    },
  })
}

async function contactSeller() {
  if (!product.value || contacting.value) return
  if (!auth.isLoggedIn) {
    ElMessage.info('请先登录后再联系卖家')
    await router.push({ name: 'login', query: { redirect: route.fullPath } })
    return
  }
  if (isOwnShopProduct.value) {
    ElMessage.info('这是你自己店铺的商品，无需联系自己哦')
    return
  }
  if (!auth.isBuyer) {
    ElMessage.info('当前账号无法联系卖家')
    return
  }
  contacting.value = true
  try {
    const conversation = await startConversationApi(product.value.id)
    await router.push({
      name: 'messages',
      query: { conversationId: String(conversation.id) },
    })
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '发起会话失败，请稍后重试'))
  } finally {
    contacting.value = false
  }
}
</script>

<template>
  <div class="product-detail-view page-container">
    <button type="button" class="back-link" @click="router.push({ name: 'home' })">
      ← 返回商品列表
    </button>

    <div v-if="loading" class="fm-card detail-card">
      <el-skeleton animated :rows="6" />
    </div>

    <div v-else-if="errorMessage || !product" class="state-card error-state">
      <div class="state-icon">{{ notFound ? '📦' : '⚠️' }}</div>
      <h3>{{ notFound ? '商品不存在或已下架' : '商品加载失败' }}</h3>
      <p>{{ notFound ? '该商品可能已下架，去看看其他好物吧' : errorMessage }}</p>
      <div class="state-actions">
        <el-button type="primary" round @click="router.push({ name: 'home' })">返回商城</el-button>
        <el-button v-if="!notFound" round @click="loadProduct">重新加载</el-button>
      </div>
    </div>

    <template v-else>
      <section class="fm-card detail-card">
        <div class="detail-image">
          <ProductImage :src="displayImage" :alt="product.name" />
        </div>

        <div class="detail-info">
          <div class="detail-badges">
            <span class="detail-cat">{{ product.categoryName || '未分类' }}</span>
            <router-link
              v-if="product.shopId && product.shopName"
              :to="{ name: 'shop-home', params: { id: String(product.shopId) } }"
              class="detail-shop detail-shop-link"
              :title="`进入「${product.shopName}」店铺主页`"
            >
              🏪 {{ product.shopName }} <span class="shop-arrow">›</span>
            </router-link>
            <span v-else-if="product.shopName" class="detail-shop">🏪 {{ product.shopName }}</span>
          </div>
          <h1 class="detail-name">{{ product.name }}</h1>
          <p class="detail-desc">{{ product.description || '暂无商品描述' }}</p>

          <div class="detail-price-box">
            <div class="detail-price">{{ formatMoney(currentPrice) }}</div>
            <span v-if="selectedSkuStock > 0" class="stock-ok">有货</span>
            <span v-else class="stock-empty">暂时缺货</span>
            <span v-if="activeSkus.length > 1" class="sku-count">{{ activeSkus.length }} 个规格可选</span>
            <span class="sales-count">已售 {{ product.salesCount ?? 0 }} 件</span>
          </div>

          <div v-if="seckillActivity || applicableCampaignCoupons.length > 0" class="detail-promos">
            <div v-if="seckillActivity" class="promo-banner seckill-banner">
              <span class="promo-badge">⚡ 限时秒杀</span>
              <div class="promo-info">
                <div class="promo-price-row">
                  <strong>{{ formatMoney(seckillActivity.seckillPrice) }}</strong>
                  <span class="promo-origin">{{ formatMoney(currentPrice) }}</span>
                  <span class="promo-state">{{ seckillStateLabel }}</span>
                </div>
                <span class="promo-desc">
                  {{ seckillActivity.name }} · 每人限购 {{ seckillActivity.perUserLimit }} 件
                </span>
              </div>
              <el-button
                type="primary"
                size="small"
                round
                :disabled="seckillActionDisabled"
                @click="goSeckill"
              >
                {{ seckillActionLabel }}
              </el-button>
            </div>

            <div v-if="applicableCampaignCoupons.length > 0" class="promo-banner coupon-banner">
              <span class="promo-badge">🎟️ 年终好物节</span>
              <div class="promo-info">
                <div class="promo-price-row">
                  <span class="promo-coupon-summary">领券下单更划算：{{ couponSummary }}</span>
                </div>
                <span class="promo-desc">全场通用，一单限用一张</span>
              </div>
              <el-button size="small" round @click="router.push({ name: 'campaign-year-end' })">
                去领券
              </el-button>
            </div>
          </div>

          <div v-if="auth.isAdmin" class="admin-browse-note">
            管理员账号仅支持浏览商品信息，暂不支持下单、收藏或联系卖家。
          </div>

          <template v-else>
            <div v-if="specGroups.length > 0" class="spec-selector">
              <div v-for="group in specGroups" :key="group.name" class="spec-group">
                <span class="spec-label">{{ group.name }}</span>
                <div class="spec-options">
                  <button
                    v-for="value in group.values"
                    :key="value"
                    type="button"
                    class="spec-option"
                    :class="{
                      active: isSpecActive(group.name, value),
                      unavailable: !isSpecAvailable(group.name, value),
                    }"
                    :disabled="!isSpecAvailable(group.name, value)"
                    @click="chooseSpec(group.name, value)"
                  >
                    {{ value }}
                  </button>
                </div>
              </div>
            </div>

            <div class="detail-buy-row">
              <span class="buy-label">购买数量</span>
              <el-input-number
                v-model="quantity"
                :min="1"
                :max="maxQuantity"
                :disabled="isOwnShopProduct || selectedSkuStock <= 0 || adding"
              />
              <span v-if="isOwnShopProduct" class="buy-limit own-shop-hint">
                这是你店铺的商品，暂不支持购买
              </span>
              <span v-else-if="!selectedSku" class="buy-limit own-shop-hint">
                当前商品暂无可选规格
              </span>
              <span v-else-if="selectedSkuStock <= 0" class="buy-limit own-shop-hint">
                当前规格暂时缺货，请选择其他规格
              </span>
              <span v-else class="buy-limit">数量有限，售完即止</span>
            </div>

            <div class="detail-actions">
              <el-button
                size="large"
                round
                class="action-btn"
                :loading="adding"
                :disabled="!canBuy || selectedSkuStock <= 0"
                @click="addToCart"
              >
                加入购物车
              </el-button>
              <el-button
                type="primary"
                size="large"
                round
                class="action-btn"
                :disabled="!canBuy || selectedSkuStock <= 0"
                @click="buyNow"
              >
                立即购买
              </el-button>
              <el-button
                size="large"
                round
                class="action-btn favorite-btn"
                :class="{ 'is-favorited': favorited }"
                :loading="favoriteLoading"
                @click="toggleFavorite"
              >
                {{ favorited ? '★ 已收藏' : '☆ 收藏' }}
              </el-button>
              <el-button
                v-if="!isOwnShopProduct"
                size="large"
                round
                class="action-btn contact-btn"
                :loading="contacting"
                @click="contactSeller"
              >
                💬 联系卖家
              </el-button>
            </div>
          </template>

          <ul class="detail-services">
            <li>✓ 模拟支付，下单后 30 分钟内完成支付</li>
            <li>✓ 库存实时校验，售罄商品不支持下单</li>
            <li>✓ 已完成订单可对商品进行评价</li>
          </ul>
        </div>
      </section>

      <section v-loading="reviewsLoading" class="fm-card reviews-card">
        <div class="reviews-head">
          <div>
            <h2>商品评价</h2>
            <p class="reviews-count">{{ reviews?.reviewCount ?? 0 }} 条评价</p>
          </div>
          <div v-if="(reviews?.reviewCount ?? 0) > 0" class="reviews-score">
            <span class="score-number">{{ averageRating.toFixed(1) }}</span>
            <div>
              <el-rate :model-value="averageRating" disabled allow-half />
              <span class="score-label">综合评分</span>
            </div>
          </div>
        </div>

        <div v-if="reviewsError" class="reviews-error">
          {{ reviewsError }}
          <el-button link type="primary" @click="loadReviews(reviewPage)">重试</el-button>
        </div>

        <div v-else-if="!reviews && reviewsLoading" class="reviews-loading">
          <el-skeleton animated :rows="3" />
        </div>

        <div v-else-if="!reviews || reviews.reviews.records.length === 0" class="reviews-empty">
          <div class="state-icon small">💬</div>
          <p>暂无评价，购买并完成订单后来说说感受吧</p>
        </div>

        <template v-else>
          <div class="review-list">
            <article v-for="review in reviews.reviews.records" :key="review.id" class="review-item">
              <div class="review-avatar">{{ (review.nickname || '匿').slice(0, 1).toUpperCase() }}</div>
              <div class="review-main">
                <div class="review-top">
                  <strong>{{ review.nickname || '匿名用户' }}</strong>
                  <span class="review-time">{{ formatDateTime(review.createdAt) }}</span>
                </div>
                <el-rate :model-value="review.rating" disabled size="small" />
                <p class="review-content">{{ review.content }}</p>
                <div v-if="review.replyContent" class="merchant-reply">
                  <div class="merchant-reply-head">
                    <span class="merchant-badge">商家回复</span>
                    <span v-if="review.repliedAt" class="merchant-time">
                      {{ formatDateTime(review.repliedAt) }}
                    </span>
                  </div>
                  <p>{{ review.replyContent }}</p>
                </div>
              </div>
            </article>
          </div>

          <div v-if="reviews.reviews.total > REVIEW_PAGE_SIZE" class="reviews-pagination">
            <el-pagination
              background
              small
              layout="prev, pager, next"
              :total="reviews.reviews.total"
              :page-size="REVIEW_PAGE_SIZE"
              :current-page="reviewPage"
              @current-change="handleReviewPageChange"
            />
          </div>
        </template>
      </section>
    </template>
  </div>
</template>

<style scoped>
.product-detail-view {
  padding-top: 22px;
}

.back-link {
  margin-bottom: 14px;
  padding: 0;
  border: none;
  background: transparent;
  color: #8a7f78;
  font-size: 14px;
  cursor: pointer;
}

.back-link:hover {
  color: #f4511e;
}

.detail-card {
  display: grid;
  grid-template-columns: minmax(0, 440px) minmax(0, 1fr);
  gap: 32px;
  padding: 26px;
}

.detail-image {
  aspect-ratio: 1 / 1;
  overflow: hidden;
  border-radius: 16px;
  background: #f5ede7;
}

.detail-info {
  display: flex;
  flex-direction: column;
  min-width: 0;
}

.detail-badges {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
}

.detail-cat {
  align-self: flex-start;
  padding: 4px 12px;
  border-radius: 999px;
  background: #fff1ea;
  color: #d9531e;
  font-size: 13px;
  font-weight: 600;
}

.detail-shop {
  padding: 4px 12px;
  border-radius: 999px;
  background: #edf7f4;
  color: #2f7867;
  font-size: 13px;
  font-weight: 600;
}

.detail-shop-link {
  text-decoration: none;
  cursor: pointer;
  transition: background 0.16s ease, box-shadow 0.16s ease, transform 0.16s ease;
}

.detail-shop-link:hover {
  background: #dcf2eb;
  box-shadow: 0 2px 8px rgba(47, 120, 103, 0.18);
  transform: translateY(-1px);
}

.shop-arrow {
  margin-left: 2px;
  font-size: 14px;
  line-height: 1;
}

.detail-name {
  margin: 12px 0 10px;
  font-size: 28px;
  line-height: 1.35;
  color: #2c2320;
}

.detail-desc {
  margin: 0 0 18px;
  color: #7c716a;
  line-height: 1.8;
  white-space: pre-wrap;
  word-break: break-word;
}

.detail-price-box {
  display: flex;
  align-items: baseline;
  flex-wrap: wrap;
  gap: 12px;
  padding: 16px 20px;
  border-radius: 14px;
  background: linear-gradient(120deg, #fff4ec, #ffe9dc);
}

.detail-price {
  color: #f4511e;
  font-size: 34px;
  font-weight: 800;
  line-height: 1.1;
}

.stock-ok {
  color: #7a9a6d;
  font-size: 14px;
}

.stock-empty {
  color: #c45656;
  font-size: 14px;
  font-weight: 600;
}

.sales-count {
  margin-left: auto;
  padding: 3px 10px;
  border-radius: 999px;
  background: rgba(255, 255, 255, 0.78);
  color: #8a6a58;
  font-size: 13px;
  font-weight: 600;
}

.sku-count {
  padding: 3px 10px;
  border-radius: 999px;
  background: rgba(255, 255, 255, 0.78);
  color: #c2410c;
  font-size: 12px;
  font-weight: 600;
}

.spec-selector {
  display: flex;
  flex-direction: column;
  gap: 12px;
  margin-top: 16px;
  padding: 14px 16px;
  border: 1px solid #f3e5dc;
  border-radius: 14px;
  background: #fffdfb;
}

.spec-group {
  display: flex;
  align-items: flex-start;
  gap: 12px;
}

.spec-label {
  flex: 0 0 64px;
  padding-top: 6px;
  color: #7c6c62;
  font-size: 13px;
  font-weight: 600;
  line-height: 1.4;
  word-break: break-word;
}

.spec-options {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  flex: 1;
  min-width: 0;
}

.spec-option {
  padding: 6px 14px;
  border: 1px solid #eadbd1;
  border-radius: 999px;
  background: #fff;
  color: #5c4a40;
  font-size: 13px;
  line-height: 1.4;
  cursor: pointer;
  transition: all 0.16s ease;
  word-break: break-word;
}

.spec-option:hover:not(:disabled) {
  border-color: #f6a37f;
  color: #d9431a;
}

.spec-option.active {
  border-color: #f4511e;
  background: #fff1e8;
  color: #d9431a;
  font-weight: 700;
  box-shadow: inset 0 0 0 1px #f4511e;
}

.spec-option.unavailable {
  color: #c2b7af;
  background: #f8f5f2;
  border-style: dashed;
  cursor: not-allowed;
}

.detail-buy-row {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 12px;
  margin: 22px 0 18px;
}

.buy-label {
  font-size: 14px;
  color: #5c4a40;
  font-weight: 600;
}

.own-shop-hint {
  color: #d84314;
  font-weight: 600;
}

.buy-limit {
  font-size: 13px;
  color: #a39891;
}

.detail-promos {
  display: flex;
  flex-direction: column;
  gap: 8px;
  margin-top: 14px;
}

.promo-banner {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 10px 12px;
  padding: 10px 12px;
  border: 1px solid #f6dfd0;
  border-radius: 12px;
  background: #fffaf6;
}

.promo-banner.seckill-banner {
  border-color: #ffd6cb;
  background: linear-gradient(120deg, #fff5f1, #fffaf7);
}

.promo-badge {
  flex: 0 0 auto;
  padding: 3px 8px;
  border-radius: 999px;
  background: #fff0e7;
  color: #d9531e;
  font-size: 11.5px;
  font-weight: 700;
}

.seckill-banner .promo-badge {
  background: linear-gradient(135deg, #ff6a2b, #e53935);
  color: #fff;
}

.promo-info {
  flex: 1;
  min-width: 150px;
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.promo-price-row {
  display: flex;
  align-items: baseline;
  flex-wrap: wrap;
  gap: 8px;
}

.promo-price-row strong {
  color: #e53935;
  font-size: 19px;
  font-weight: 800;
  line-height: 1.2;
}

.promo-origin {
  color: #b3a8a0;
  font-size: 12px;
  text-decoration: line-through;
}

.promo-state {
  padding: 1px 7px;
  border-radius: 999px;
  background: #ffe9e5;
  color: #d93025;
  font-size: 11px;
  font-weight: 700;
}

.promo-coupon-summary {
  color: #c2410c;
  font-size: 12.5px;
  font-weight: 700;
  line-height: 1.5;
}

.promo-desc {
  color: #9a8f88;
  font-size: 11.5px;
  line-height: 1.5;
}

.admin-browse-note {
  margin: 22px 0 18px;
  padding: 12px 16px;
  border: 1px solid #f3dfd2;
  border-radius: 12px;
  background: #fff8f3;
  color: #8a6a58;
  font-size: 13px;
  line-height: 1.6;
}

.detail-actions {
  display: flex;
  flex-wrap: wrap;
  gap: 12px;
}

.action-btn {
  min-width: 150px;
}

.favorite-btn.is-favorited {
  border-color: #f4511e;
  background: #fff5ef;
  color: #f4511e;
}

.contact-btn {
  border-color: #2f7867;
  color: #2f7867;
}

.contact-btn:hover,
.contact-btn:focus {
  border-color: #235f51;
  background: #edf7f4;
  color: #235f51;
}

.detail-services {
  margin: 24px 0 0;
  padding: 16px 0 0;
  border-top: 1px dashed #efe2da;
  list-style: none;
  display: flex;
  flex-direction: column;
  gap: 8px;
  color: #8a7f78;
  font-size: 13px;
}

.reviews-card {
  margin-top: 20px;
  padding: 24px 26px;
}

.reviews-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 16px;
  margin-bottom: 14px;
}

.reviews-head h2 {
  margin: 0;
  font-size: 20px;
  color: #2c2320;
}

.reviews-count {
  margin: 4px 0 0;
  font-size: 13px;
  color: #9a8f88;
}

.reviews-score {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 8px 14px;
  border-radius: 12px;
  background: #fff7f2;
}

.score-number {
  font-size: 28px;
  font-weight: 800;
  color: #f4511e;
  line-height: 1;
}

.score-label {
  display: block;
  font-size: 12px;
  color: #9a8f88;
}

.reviews-error {
  padding: 14px 0;
  color: #d93a12;
  font-size: 14px;
}

.review-list {
  display: flex;
  flex-direction: column;
}

.review-item {
  display: flex;
  gap: 12px;
  padding: 16px 0;
  border-bottom: 1px solid #f3ece7;
}

.review-item:last-child {
  border-bottom: none;
}

.review-avatar {
  flex: 0 0 38px;
  width: 38px;
  height: 38px;
  border-radius: 50%;
  display: grid;
  place-items: center;
  background: linear-gradient(135deg, #ff8a56, #f4511e);
  color: #fff;
  font-weight: 700;
}

.review-main {
  flex: 1;
  min-width: 0;
}

.review-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  margin-bottom: 4px;
}

.review-top strong {
  color: #3a302b;
  font-size: 14px;
}

.review-time {
  font-size: 12px;
  color: #aba19a;
}

.review-content {
  margin: 6px 0 0;
  color: #5c4a40;
  font-size: 14px;
  line-height: 1.75;
  white-space: pre-wrap;
  word-break: break-word;
}

.merchant-reply {
  margin-top: 10px;
  padding: 10px 12px;
  border: 1px solid #f7d9c8;
  border-radius: 10px;
  background: #fff8f3;
}

.merchant-reply-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  margin-bottom: 4px;
}

.merchant-badge {
  display: inline-block;
  padding: 2px 8px;
  border-radius: 999px;
  background: linear-gradient(135deg, #ff7a33, #f4511e);
  color: #fff;
  font-size: 11px;
  font-weight: 700;
  letter-spacing: 0.2px;
}

.merchant-time {
  color: #b0a49c;
  font-size: 11px;
}

.merchant-reply p {
  margin: 0;
  color: #6b4331;
  font-size: 13px;
  line-height: 1.7;
  white-space: pre-wrap;
  word-break: break-word;
}

.reviews-empty {
  padding: 26px 0 14px;
  text-align: center;
  color: #9a8f88;
  font-size: 14px;
}

.reviews-pagination {
  display: flex;
  justify-content: flex-end;
  margin-top: 14px;
}

@media (max-width: 860px) {
  .detail-card {
    grid-template-columns: 1fr;
    gap: 22px;
    padding: 18px;
  }

  .detail-image {
    max-height: 360px;
    aspect-ratio: 4 / 3;
  }

  .detail-name {
    font-size: 24px;
  }

  .detail-price {
    font-size: 28px;
  }

  .action-btn {
    flex: 1;
    min-width: 130px;
  }

  .reviews-card {
    padding: 18px;
  }

  .reviews-head {
    flex-direction: column;
  }
}
</style>
