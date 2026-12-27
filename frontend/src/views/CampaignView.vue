<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { listRecommendationsApi } from '../api/catalog'
import { claimCouponApi, listCampaignCouponsApi } from '../api/coupon'
import { getErrorMessage } from '../api/http'
import ProductCard from '../components/ProductCard.vue'
import { useAuthStore } from '../stores/auth'
import type { CouponView, Product } from '../types'

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()

const coupons = ref<CouponView[]>([])
const loading = ref(true)
const errorMessage = ref('')
const claimingId = ref<number | null>(null)
const products = ref<Product[]>([])
const productsLoading = ref(true)

const claimedCount = computed(() => coupons.value.filter((item) => item.claimState === 'CLAIMED').length)

function formatDate(value?: string): string {
  return value ? value.replace('T', ' ').slice(0, 10) : '—'
}

function conditionText(coupon: CouponView): string {
  return Number(coupon.thresholdAmount) > 0 ? `满 ${Number(coupon.thresholdAmount)} 元可用` : '无门槛使用'
}

function buttonLabel(coupon: CouponView): string {
  if (claimingId.value === coupon.id) return '领取中...'
  if (coupon.claimState === 'CLAIMED') return '已领取'
  if (coupon.claimState === 'SOLD_OUT') return '已抢光'
  if (coupon.claimState === 'NOT_STARTED') return '未开始'
  if (coupon.claimState === 'ENDED') return '已结束'
  return '立即领取'
}

function canClaim(coupon: CouponView): boolean {
  return coupon.claimState === 'AVAILABLE' && claimingId.value === null
}

async function loadCoupons(silent = false) {
  const showLoading = !silent || coupons.value.length === 0
  if (showLoading) {
    loading.value = true
    errorMessage.value = ''
  }
  try {
    coupons.value = await listCampaignCouponsApi()
    errorMessage.value = ''
  } catch (error) {
    const message = getErrorMessage(error, '活动优惠券加载失败，请稍后重试')
    if (showLoading) {
      coupons.value = []
      errorMessage.value = message
    } else {
      ElMessage.error(message)
    }
  } finally {
    if (showLoading) loading.value = false
  }
}

async function loadProducts() {
  productsLoading.value = true
  try {
    products.value = await listRecommendationsApi([], 8)
  } catch {
    products.value = []
  } finally {
    productsLoading.value = false
  }
}

async function claim(coupon: CouponView) {
  if (!canClaim(coupon)) return
  if (!auth.isLoggedIn) {
    ElMessage.info('请先登录后领取优惠券')
    await router.push({ name: 'login', query: { redirect: route.fullPath } })
    return
  }
  claimingId.value = coupon.id
  try {
    await claimCouponApi(coupon.id)
    coupons.value = coupons.value.map((item) =>
      item.id === coupon.id ? { ...item, claimed: true, claimState: 'CLAIMED' } : item,
    )
    ElMessage.success('领取成功，可在「我的优惠券」中查看')
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '领取失败，请稍后重试'))
    // 失败时静默刷新状态，避免整块优惠券切换为骨架屏造成页面闪动
    await loadCoupons(true)
  } finally {
    claimingId.value = null
  }
}

function goUse() {
  if (auth.isLoggedIn) {
    void router.push({ name: 'account-coupons' })
  } else {
    void router.push({ name: 'home' })
  }
}

watch(
  () => auth.isLoggedIn,
  () => {
    void loadCoupons(true)
  },
)

onMounted(() => {
  void loadCoupons()
  void loadProducts()
})
</script>

<template>
  <div class="campaign-view page-container">
    <section class="campaign-hero">
      <div class="campaign-hero-copy">
        <span class="campaign-kicker">FlashMall · 年终好物节</span>
        <h1>年终好物节<br />领券下单更划算</h1>
        <p>精选人气好物与限时优惠券，陪你温暖过冬。领券后可在结算页直接抵扣。</p>
        <div class="campaign-hero-actions">
          <el-button class="hero-btn" round size="large" @click="router.push({ name: 'categories' })">
            去逛好物
          </el-button>
          <el-button
            v-if="auth.isLoggedIn"
            class="hero-ghost-btn"
            round
            size="large"
            @click="router.push({ name: 'account-coupons' })"
          >
            我的优惠券
          </el-button>
          <el-button
            v-else
            class="hero-ghost-btn"
            round
            size="large"
            @click="router.push({ name: 'login', query: { redirect: route.fullPath } })"
          >
            登录领券
          </el-button>
        </div>
      </div>
      <div class="campaign-hero-art" aria-hidden="true">
        <span class="hero-ticket">¥</span>
        <span class="hero-spark">✦</span>
        <span class="hero-gift">🎁</span>
      </div>
    </section>

    <section class="coupon-section">
      <div class="section-head">
        <div>
          <h2>年终福利券</h2>
          <p>数量有限，领完即止{{ claimedCount > 0 ? ` · 已领取 ${claimedCount} 张` : '' }}</p>
        </div>
        <el-button v-if="auth.isLoggedIn" text type="primary" @click="goUse">
          查看我的优惠券 →
        </el-button>
      </div>

      <div v-if="loading" class="coupon-grid">
        <div v-for="index in 3" :key="index" class="fm-card coupon-card skeleton-coupon">
          <el-skeleton animated :rows="2" />
        </div>
      </div>

      <div v-else-if="errorMessage" class="state-card error-state">
        <div class="state-icon">🎟️</div>
        <h3>活动优惠券加载失败</h3>
        <p>{{ errorMessage }}</p>
        <el-button type="primary" round @click="loadCoupons()">重新加载</el-button>
      </div>

      <div v-else-if="coupons.length === 0" class="state-card empty-state">
        <div class="state-icon">🎟️</div>
        <h3>本轮优惠券已领完</h3>
        <p>更多活动敬请期待，先去逛逛好物吧</p>
        <el-button type="primary" round @click="router.push({ name: 'categories' })">去逛好物</el-button>
      </div>

      <div v-else class="coupon-grid">
        <article
          v-for="coupon in coupons"
          :key="coupon.id"
          class="coupon-card"
          :class="{ claimed: coupon.claimState === 'CLAIMED', disabled: !canClaim(coupon) && coupon.claimState !== 'CLAIMED' }"
        >
          <div class="coupon-amount">
            <span class="amount-symbol">¥</span>
            <strong>{{ Number(coupon.discountAmount).toFixed(0) }}</strong>
            <small>{{ Number(coupon.thresholdAmount) > 0 ? '满减券' : '无门槛' }}</small>
          </div>
          <div class="coupon-info">
            <h3>{{ coupon.name }}</h3>
            <p class="coupon-condition">{{ conditionText(coupon) }}</p>
            <p class="coupon-valid">
              范围：{{ coupon.scopeName || '全场通用' }}{{ coupon.excludeSeckill ? '（不含秒杀商品）' : '' }}
            </p>
            <p class="coupon-valid">
              {{ coupon.stackable ? '可叠加使用，每单最多同享 3 张' : '不可叠加，每单仅可单独使用' }}
            </p>
            <p class="coupon-valid">{{ formatDate(coupon.validStart) }} 至 {{ formatDate(coupon.validEnd) }} 可用</p>
            <p v-if="coupon.description" class="coupon-desc">{{ coupon.description }}</p>
          </div>
          <div class="coupon-action">
            <el-button
              v-if="coupon.claimState === 'CLAIMED'"
              round
              plain
              type="primary"
              @click="goUse"
            >
              去使用
            </el-button>
            <el-button
              v-else
              type="primary"
              round
              :loading="claimingId === coupon.id"
              :disabled="!canClaim(coupon)"
              @click="claim(coupon)"
            >
              {{ buttonLabel(coupon) }}
            </el-button>
          </div>
        </article>
      </div>
    </section>

    <section class="campaign-products">
      <div class="section-head">
        <div>
          <h2>活动精选好物</h2>
          <p>搭配优惠券一起下单更划算</p>
        </div>
        <el-button text type="primary" @click="router.push({ name: 'sales-ranking' })">
          查看销量榜 →
        </el-button>
      </div>
      <div v-if="productsLoading" class="product-grid">
        <div v-for="index in 8" :key="index" class="fm-card skeleton-card">
          <el-skeleton animated :rows="4" />
        </div>
      </div>
      <div v-else-if="products.length === 0" class="state-card empty-state">
        <div class="state-icon">🛍️</div>
        <h3>精选好物准备中</h3>
        <el-button type="primary" round @click="router.push({ name: 'categories' })">去分类页逛逛</el-button>
      </div>
      <div v-else class="product-grid">
        <ProductCard v-for="product in products" :key="product.id" :product="product" />
      </div>
    </section>
  </div>
</template>

<style scoped>
.campaign-view {
  padding-top: 22px;
  padding-bottom: 32px;
}

.campaign-hero {
  position: relative;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 24px;
  min-height: 210px;
  padding: 30px 38px;
  margin-bottom: 24px;
  overflow: hidden;
  border-radius: 22px;
  background:
    radial-gradient(circle at 88% 22%, rgba(255, 228, 164, 0.34), transparent 34%),
    linear-gradient(120deg, #d84314 0%, #f4511e 48%, #ff8a3d 100%);
  color: #fff;
  box-shadow: 0 16px 36px rgba(200, 70, 24, 0.24);
}

.campaign-hero-copy {
  position: relative;
  z-index: 1;
  max-width: 620px;
}

.campaign-kicker {
  display: inline-flex;
  padding: 4px 12px;
  border-radius: 999px;
  background: rgba(255, 255, 255, 0.18);
  font-size: 12px;
  font-weight: 700;
  letter-spacing: 0.4px;
}

.campaign-hero h1 {
  margin: 10px 0 8px;
  font-size: 32px;
  line-height: 1.25;
  font-weight: 800;
}

.campaign-hero p {
  margin: 0 0 18px;
  color: rgba(255, 255, 255, 0.9);
  font-size: 14px;
  line-height: 1.7;
}

.campaign-hero-actions {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
}

.campaign-hero .hero-btn {
  border-color: #fff;
  background: #fff;
  color: #d84314;
  font-weight: 700;
}

.campaign-hero .hero-ghost-btn {
  border-color: rgba(255, 255, 255, 0.65);
  background: rgba(255, 255, 255, 0.12);
  color: #fff;
  font-weight: 700;
}

.campaign-hero .hero-ghost-btn:hover,
.campaign-hero .hero-ghost-btn:focus {
  border-color: #fff;
  background: rgba(255, 255, 255, 0.24);
  color: #fff;
}

.campaign-hero-art {
  position: relative;
  flex: 0 0 210px;
  height: 160px;
}

.hero-ticket {
  position: absolute;
  top: 18px;
  left: 28px;
  display: grid;
  place-items: center;
  width: 116px;
  height: 86px;
  border-radius: 18px;
  background: rgba(255, 255, 255, 0.95);
  color: #f4511e;
  font-size: 46px;
  font-weight: 800;
  box-shadow: 0 14px 28px rgba(120, 40, 10, 0.25);
  transform: rotate(-8deg);
}

.hero-gift {
  position: absolute;
  right: 6px;
  bottom: 6px;
  font-size: 64px;
  line-height: 1;
  filter: drop-shadow(0 10px 16px rgba(90, 30, 5, 0.24));
  transform: rotate(8deg);
}

.hero-spark {
  position: absolute;
  top: 4px;
  right: 34px;
  font-size: 30px;
  color: #ffe27a;
}

.section-head {
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 14px;
}

.section-head h2 {
  margin: 0;
  color: #2c2320;
  font-size: 22px;
}

.section-head p {
  margin: 4px 0 0;
  color: #9a8f88;
  font-size: 13px;
}

.coupon-section {
  margin-bottom: 26px;
}

.coupon-grid {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 16px;
}

.coupon-card {
  display: flex;
  align-items: stretch;
  gap: 0;
  min-height: 150px;
  overflow: hidden;
  border: 1px solid #f6d8c7;
  border-radius: 18px;
  background: #fff;
  box-shadow: 0 10px 24px rgba(120, 70, 40, 0.08);
  transition: transform 0.18s ease, box-shadow 0.18s ease;
}

.coupon-card:hover {
  transform: translateY(-2px);
  box-shadow: 0 14px 30px rgba(120, 70, 40, 0.13);
}

.coupon-card.claimed {
  border-color: #f0d9cb;
  background: #fffdfb;
}

.coupon-card.disabled {
  opacity: 0.78;
}

.coupon-amount {
  display: flex;
  flex: 0 0 112px;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 2px;
  background: linear-gradient(160deg, #fff1e8, #ffd9c2);
  color: #e24a17;
}

.coupon-amount strong {
  font-size: 38px;
  line-height: 1;
  font-weight: 800;
}

.amount-symbol {
  margin-bottom: -4px;
  font-size: 16px;
  font-weight: 700;
}

.coupon-amount small {
  margin-top: 4px;
  padding: 2px 8px;
  border-radius: 999px;
  background: rgba(255, 255, 255, 0.68);
  color: #c35424;
  font-size: 11px;
  font-weight: 700;
}

.coupon-info {
  flex: 1;
  min-width: 0;
  padding: 14px 12px;
}

.coupon-info h3 {
  margin: 0 0 4px;
  overflow: hidden;
  color: #2c2320;
  font-size: 16px;
  white-space: nowrap;
  text-overflow: ellipsis;
}

.coupon-condition {
  margin: 0 0 4px;
  color: #d9531e;
  font-size: 12.5px;
  font-weight: 700;
}

.coupon-valid {
  margin: 0;
  color: #9a8f88;
  font-size: 11.5px;
  line-height: 1.5;
}

.coupon-desc {
  margin: 4px 0 0;
  overflow: hidden;
  color: #a39891;
  font-size: 11.5px;
  line-height: 1.5;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
}

.coupon-action {
  display: flex;
  align-items: center;
  padding: 0 14px 0 0;
}

.skeleton-coupon {
  display: block;
  padding: 16px;
}

.campaign-products .product-grid {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 18px;
}

.skeleton-card {
  padding: 14px;
}

@media (max-width: 1080px) {
  .coupon-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }

  .campaign-products .product-grid {
    grid-template-columns: repeat(3, minmax(0, 1fr));
  }
}

@media (max-width: 820px) {
  .campaign-hero {
    padding: 24px;
  }

  .campaign-hero-art {
    display: none;
  }

  .campaign-products .product-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}

@media (max-width: 620px) {
  .coupon-grid {
    grid-template-columns: 1fr;
  }

  .coupon-hero h1,
  .campaign-hero h1 {
    font-size: 26px;
  }
}

@media (max-width: 520px) {
  .campaign-products .product-grid {
    grid-template-columns: 1fr;
  }
}
</style>
