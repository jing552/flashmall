<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { getErrorMessage } from '../api/http'
import { listSeckillActivitiesApi } from '../api/seckill'
import ProductImage from '../components/ProductImage.vue'
import { useAuthStore } from '../stores/auth'
import { formatDateTime, formatMoney } from '../utils/format'
import type { SeckillActivityView } from '../types'

const router = useRouter()
const auth = useAuthStore()

const activities = ref<SeckillActivityView[]>([])
const loading = ref(true)
const loaded = ref(false)
const errorMessage = ref('')
const now = ref(Date.now())
let timer: number | undefined
let reloadScheduled = false

const runningCount = computed(() => activities.value.filter((item) => item.status === 'RUNNING').length)

function parseTime(value?: string): number {
  if (!value) return 0
  const time = new Date(value).getTime()
  return Number.isFinite(time) ? time : 0
}

function statusMeta(activity: SeckillActivityView) {
  switch (activity.status) {
    case 'RUNNING':
      return { label: '进行中', className: 'is-running' }
    case 'UPCOMING':
      return { label: '即将开始', className: 'is-upcoming' }
    case 'SOLD_OUT':
      return { label: '已抢光', className: 'is-soldout' }
    default:
      return { label: '已结束', className: 'is-ended' }
  }
}

function countdownText(activity: SeckillActivityView): string {
  const target =
    activity.status === 'UPCOMING' ? parseTime(activity.startTime) : parseTime(activity.endTime)
  const diff = Math.max(0, target - now.value)
  if (diff <= 0) return '00:00:00'
  const totalSeconds = Math.floor(diff / 1000)
  const days = Math.floor(totalSeconds / 86400)
  const hours = Math.floor((totalSeconds % 86400) / 3600)
  const minutes = Math.floor((totalSeconds % 3600) / 60)
  const seconds = totalSeconds % 60
  const hms = [hours, minutes, seconds].map((value) => String(value).padStart(2, '0')).join(':')
  return days > 0 ? `${days} 天 ${hms}` : hms
}

function isOwnProduct(activity: SeckillActivityView): boolean {
  return Boolean(
    auth.isLoggedIn &&
      auth.user?.shopId &&
      activity.shopId &&
      Number(auth.user.shopId) === Number(activity.shopId),
  )
}

function actionDisabled(activity: SeckillActivityView): boolean {
  return (
    activity.status !== 'RUNNING' ||
    isOwnProduct(activity) ||
    (auth.isLoggedIn && !auth.isBuyer)
  )
}

function actionLabel(activity: SeckillActivityView): string {
  if (isOwnProduct(activity)) return '自有店铺商品'
  if (auth.isLoggedIn && !auth.isBuyer) return '仅限买家参与'
  if (activity.status === 'RUNNING') return '立即抢购'
  if (activity.status === 'UPCOMING') return '即将开始'
  if (activity.status === 'SOLD_OUT') return '已抢光'
  return '已结束'
}

async function loadActivities(silent = false) {
  if (!silent) {
    loading.value = true
    loaded.value = false
  }
  errorMessage.value = ''
  try {
    activities.value = await listSeckillActivitiesApi()
  } catch (error) {
    if (!silent) {
      activities.value = []
      errorMessage.value = getErrorMessage(error, '秒杀活动加载失败，请稍后重试')
    }
  } finally {
    loading.value = false
    loaded.value = true
    now.value = Date.now()
  }
}

function goBuy(activity: SeckillActivityView) {
  if (actionDisabled(activity)) return
  if (!auth.isLoggedIn) {
    ElMessage.info('请先登录后参与秒杀')
    void router.push({
      name: 'login',
      query: { redirect: `/checkout?seckillId=${activity.id}&quantity=1` },
    })
    return
  }
  void router.push({
    name: 'checkout',
    query: { seckillId: String(activity.id), quantity: '1' },
  })
}

function goProduct(activity: SeckillActivityView) {
  void router.push({ name: 'product-detail', params: { id: String(activity.productId) } })
}

function tick() {
  now.value = Date.now()
  const needReload = activities.value.some((activity) => {
    if (activity.status === 'UPCOMING') return now.value >= parseTime(activity.startTime)
    if (activity.status === 'RUNNING') return now.value >= parseTime(activity.endTime)
    return false
  })
  if (needReload && !reloadScheduled) {
    reloadScheduled = true
    window.setTimeout(() => {
      reloadScheduled = false
      void loadActivities(true)
    }, 300)
  }
}

onMounted(() => {
  void loadActivities()
  timer = window.setInterval(tick, 1000)
})

onBeforeUnmount(() => {
  if (timer !== undefined) window.clearInterval(timer)
})
</script>

<template>
  <div class="seckill-view page-container">
    <section class="seckill-hero">
      <div class="hero-copy">
        <span class="hero-kicker">⚡ FlashMall 限时秒杀</span>
        <h1>限时特惠<br />手慢无</h1>
        <p>精选好物限量开抢，活动期间售完即止。每人限购数量以活动说明为准，抢到后请在 30 分钟内完成支付。</p>
        <div class="hero-actions">
          <el-button class="hero-btn" round size="large" @click="router.push({ name: 'categories' })">
            逛逛其他好物
          </el-button>
          <el-button
            class="hero-ghost-btn"
            round
            size="large"
            @click="router.push({ name: 'campaign-year-end' })"
          >
            去领优惠券
          </el-button>
        </div>
      </div>
      <div class="hero-art" aria-hidden="true">
        <span class="hero-clock">⏱</span>
        <span class="hero-spark">✦</span>
        <span class="hero-bolt">⚡</span>
      </div>
    </section>

    <section class="seckill-section">
      <div class="section-head">
        <div>
          <h2>正在开抢</h2>
          <p>
            {{ runningCount > 0 ? `当前有 ${runningCount} 场秒杀进行中` : '看看即将开始的场次，提前做好准备' }}
          </p>
        </div>
        <el-button text type="primary" @click="loadActivities()">刷新活动</el-button>
      </div>

      <div v-if="loading && !loaded" class="seckill-list">
        <div v-for="index in 2" :key="index" class="fm-card seckill-card skeleton-card">
          <el-skeleton animated :rows="4" />
        </div>
      </div>

      <div v-else-if="errorMessage" class="state-card error-state">
        <div class="state-icon">⚡</div>
        <h3>秒杀活动加载失败</h3>
        <p>{{ errorMessage }}</p>
        <el-button type="primary" round @click="loadActivities()">重新加载</el-button>
      </div>

      <div v-else-if="activities.length === 0" class="state-card empty-state">
        <div class="state-icon">⏱️</div>
        <h3>暂停场次正在筹备中</h3>
        <p>可以先逛逛其他好物，下一场秒杀马上就来</p>
        <el-button type="primary" round @click="router.push({ name: 'categories' })">去逛逛</el-button>
      </div>

      <div v-else class="seckill-list">
        <article
          v-for="activity in activities"
          :key="activity.id"
          class="seckill-card"
          :class="[statusMeta(activity).className]"
        >
          <button type="button" class="seckill-thumb" @click="goProduct(activity)">
            <ProductImage :src="activity.productImage" :alt="activity.productName" />
            <span class="phase-tag" :class="statusMeta(activity).className">
              {{ statusMeta(activity).label }}
            </span>
          </button>

          <div class="seckill-body">
            <div class="seckill-top">
              <span class="seckill-activity-name">{{ activity.name }}</span>
              <span class="limit-tag">每人限购 {{ activity.perUserLimit }} 件</span>
            </div>
            <button type="button" class="seckill-product-name" @click="goProduct(activity)">
              {{ activity.productName }}
            </button>
            <span v-if="activity.skuName && activity.skuName !== '默认规格'" class="seckill-sku-name">
              规格：{{ activity.skuName }}
            </span>
            <p v-if="activity.description" class="seckill-desc">{{ activity.description }}</p>

            <div class="price-row">
              <span class="seckill-price">
                <small>秒杀价</small>
                {{ formatMoney(activity.seckillPrice) }}
              </span>
              <span class="origin-price">{{ formatMoney(activity.productPrice) }}</span>
            </div>

            <div class="time-row">
              <span class="time-label">活动时间</span>
              <span>{{ formatDateTime(activity.startTime).slice(0, 16) }} 至 {{ formatDateTime(activity.endTime).slice(0, 16) }}</span>
            </div>

            <div class="seckill-foot">
              <div v-if="activity.status === 'RUNNING'" class="countdown is-running">
                <span>距结束</span>
                <strong>{{ countdownText(activity) }}</strong>
              </div>
              <div v-else-if="activity.status === 'UPCOMING'" class="countdown is-upcoming">
                <span>距开始</span>
                <strong>{{ countdownText(activity) }}</strong>
              </div>
              <div v-else-if="activity.status === 'SOLD_OUT'" class="countdown is-soldout">
                <strong>本场已抢光</strong>
              </div>
              <div v-else class="countdown is-ended">
                <strong>活动已结束</strong>
              </div>

              <el-button
                :type="activity.status === 'RUNNING' && !actionDisabled(activity) ? 'primary' : 'info'"
                round
                size="large"
                class="seckill-btn"
                :plain="activity.status !== 'RUNNING' || actionDisabled(activity)"
                :disabled="actionDisabled(activity)"
                @click="goBuy(activity)"
              >
                {{ actionLabel(activity) }}
              </el-button>
            </div>
          </div>
        </article>
      </div>
    </section>
  </div>
</template>

<style scoped>
.seckill-view {
  padding-top: 22px;
  padding-bottom: 36px;
}

.seckill-hero {
  position: relative;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 24px;
  min-height: 200px;
  padding: 28px 36px;
  margin-bottom: 24px;
  overflow: hidden;
  border-radius: 22px;
  background:
    radial-gradient(circle at 86% 20%, rgba(255, 230, 160, 0.35), transparent 36%),
    linear-gradient(120deg, #b3261e 0%, #e53935 46%, #ff7043 100%);
  color: #fff;
  box-shadow: 0 16px 36px rgba(180, 40, 25, 0.24);
}

.hero-copy {
  position: relative;
  z-index: 1;
  max-width: 650px;
}

.hero-kicker {
  display: inline-flex;
  padding: 4px 12px;
  border-radius: 999px;
  background: rgba(255, 255, 255, 0.2);
  font-size: 12px;
  font-weight: 700;
  letter-spacing: 0.4px;
}

.seckill-hero h1 {
  margin: 10px 0 8px;
  font-size: 32px;
  line-height: 1.25;
  font-weight: 800;
}

.seckill-hero p {
  margin: 0 0 16px;
  color: rgba(255, 255, 255, 0.92);
  font-size: 14px;
  line-height: 1.7;
}

.hero-actions {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
}

.seckill-hero .hero-btn {
  border-color: #fff;
  background: #fff;
  color: #c62828;
  font-weight: 700;
}

.seckill-hero .hero-ghost-btn {
  border-color: rgba(255, 255, 255, 0.65);
  background: rgba(255, 255, 255, 0.12);
  color: #fff;
  font-weight: 700;
}

.seckill-hero .hero-ghost-btn:hover,
.seckill-hero .hero-ghost-btn:focus {
  border-color: #fff;
  background: rgba(255, 255, 255, 0.24);
  color: #fff;
}

.hero-art {
  position: relative;
  flex: 0 0 200px;
  height: 150px;
}

.hero-clock {
  position: absolute;
  top: 10px;
  left: 34px;
  display: grid;
  place-items: center;
  width: 110px;
  height: 110px;
  border-radius: 50%;
  background: rgba(255, 255, 255, 0.94);
  font-size: 54px;
  box-shadow: 0 14px 28px rgba(110, 20, 10, 0.25);
  transform: rotate(-6deg);
}

.hero-bolt {
  position: absolute;
  right: 2px;
  bottom: 2px;
  font-size: 60px;
  line-height: 1;
  filter: drop-shadow(0 10px 16px rgba(90, 10, 5, 0.28));
  transform: rotate(8deg);
}

.hero-spark {
  position: absolute;
  top: 2px;
  right: 26px;
  color: #ffe27a;
  font-size: 28px;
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

.seckill-list {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.seckill-card {
  display: flex;
  align-items: stretch;
  overflow: hidden;
  border: 1px solid #f5d7ca;
  border-radius: 18px;
  background: #fff;
  box-shadow: 0 10px 24px rgba(120, 50, 30, 0.08);
  transition: transform 0.18s ease, box-shadow 0.18s ease;
}

.seckill-card:hover {
  transform: translateY(-2px);
  box-shadow: 0 14px 30px rgba(120, 50, 30, 0.13);
}

.seckill-card.is-soldout,
.seckill-card.is-ended {
  border-color: #eee5de;
}

.seckill-card.is-soldout .seckill-thumb :deep(.fm-image),
.seckill-card.is-ended .seckill-thumb :deep(.fm-image) {
  filter: grayscale(0.55);
  opacity: 0.82;
}

.seckill-thumb {
  position: relative;
  flex: 0 0 230px;
  width: 230px;
  min-height: 220px;
  padding: 0;
  border: none;
  background: #faf4ef;
  cursor: pointer;
  overflow: hidden;
}

.phase-tag {
  position: absolute;
  top: 12px;
  left: 12px;
  padding: 3px 10px;
  border-radius: 999px;
  color: #fff;
  font-size: 12px;
  font-weight: 700;
  box-shadow: 0 4px 10px rgba(0, 0, 0, 0.15);
}

.phase-tag.is-running {
  background: linear-gradient(135deg, #ff6a2b, #e53935);
}

.phase-tag.is-upcoming {
  background: #d99a1c;
}

.phase-tag.is-soldout,
.phase-tag.is-ended {
  background: #8f847d;
}

.seckill-body {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 6px;
  padding: 18px 22px;
}

.seckill-top {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
}

.seckill-activity-name {
  color: #c62828;
  font-size: 12px;
  font-weight: 700;
}

.limit-tag {
  padding: 2px 8px;
  border-radius: 999px;
  background: #fff1e8;
  color: #d9531e;
  font-size: 11px;
  font-weight: 600;
}

.seckill-product-name {
  align-self: flex-start;
  padding: 0;
  border: none;
  background: transparent;
  color: #2c2320;
  font-family: inherit;
  font-size: 19px;
  font-weight: 800;
  text-align: left;
  cursor: pointer;
}

.seckill-product-name:hover {
  color: #e53935;
}

.seckill-sku-name {
  align-self: flex-start;
  padding: 2px 8px;
  border-radius: 999px;
  background: #fff1e8;
  color: #c2410c;
  font-size: 11.5px;
  font-weight: 600;
  line-height: 1.5;
}

.seckill-desc {
  margin: 0;
  color: #8a7f78;
  font-size: 12.5px;
  line-height: 1.6;
}

.price-row {
  display: flex;
  align-items: baseline;
  gap: 10px;
  margin-top: 2px;
}

.seckill-price {
  display: inline-flex;
  align-items: baseline;
  gap: 6px;
  color: #e53935;
  font-size: 28px;
  font-weight: 800;
  line-height: 1.1;
}

.seckill-price small {
  padding: 2px 7px;
  border-radius: 999px;
  background: #ffe9e5;
  font-size: 11px;
  font-weight: 700;
}

.origin-price {
  color: #b3a8a0;
  font-size: 13px;
  text-decoration: line-through;
}

.time-row {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  color: #9a8f88;
  font-size: 12px;
}

.time-label {
  color: #7c716a;
  font-weight: 600;
}

.seckill-foot {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 10px;
  margin-top: auto;
  padding-top: 10px;
  border-top: 1px dashed #f0e2d8;
}

.countdown {
  display: inline-flex;
  align-items: baseline;
  gap: 6px;
  font-size: 12px;
  color: #8a7f78;
}

.countdown strong {
  font-size: 17px;
  font-weight: 800;
  letter-spacing: 0.4px;
  font-variant-numeric: tabular-nums;
}

.countdown.is-running strong {
  color: #e53935;
}

.countdown.is-upcoming strong {
  color: #c88412;
}

.countdown.is-soldout strong,
.countdown.is-ended strong {
  color: #8f847d;
}

.seckill-btn {
  min-width: 126px;
}

.skeleton-card {
  padding: 20px;
}

@media (max-width: 900px) {
  .hero-art {
    display: none;
  }
}

@media (max-width: 680px) {
  .seckill-hero {
    padding: 24px;
  }

  .seckill-hero h1 {
    font-size: 26px;
  }

  .seckill-card {
    flex-direction: column;
  }

  .seckill-thumb {
    flex-basis: auto;
    width: 100%;
    height: 190px;
    min-height: 0;
  }
}
</style>
