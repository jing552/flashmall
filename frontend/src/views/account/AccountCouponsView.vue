<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { getErrorMessage } from '../../api/http'
import { listMyCouponsApi } from '../../api/coupon'
import { formatDateTime } from '../../utils/format'
import type { UserCouponView } from '../../types'

type CouponTab = 'ALL' | 'UNUSED' | 'LOCKED' | 'USED' | 'EXPIRED'

const router = useRouter()
const coupons = ref<UserCouponView[]>([])
const loading = ref(true)
const errorMessage = ref('')
const activeTab = ref<CouponTab>('ALL')

const tabs: Array<{ value: CouponTab; label: string }> = [
  { value: 'ALL', label: '全部' },
  { value: 'UNUSED', label: '未使用' },
  { value: 'LOCKED', label: '使用中' },
  { value: 'USED', label: '已使用' },
  { value: 'EXPIRED', label: '已过期' },
]

const statusMeta: Record<string, { label: string; className: string }> = {
  UNUSED: { label: '未使用', className: 'is-unused' },
  LOCKED: { label: '使用中', className: 'is-locked' },
  USED: { label: '已使用', className: 'is-used' },
  EXPIRED: { label: '已过期', className: 'is-expired' },
}

function metaOf(status: string) {
  return statusMeta[status] ?? { label: status, className: 'is-expired' }
}

function formatDate(value?: string): string {
  return value ? formatDateTime(value).slice(0, 10) : '—'
}

function conditionText(coupon: UserCouponView): string {
  return Number(coupon.thresholdAmount) > 0
    ? `满 ${Number(coupon.thresholdAmount)} 元可用`
    : '无门槛使用'
}

const counts = computed(() => {
  const result: Record<CouponTab, number> = {
    ALL: coupons.value.length,
    UNUSED: 0,
    LOCKED: 0,
    USED: 0,
    EXPIRED: 0,
  }
  for (const coupon of coupons.value) {
    if (coupon.status in result) {
      result[coupon.status as CouponTab] += 1
    }
  }
  return result
})

const visibleCoupons = computed(() =>
  activeTab.value === 'ALL'
    ? coupons.value
    : coupons.value.filter((coupon) => coupon.status === activeTab.value),
)

async function loadCoupons() {
  loading.value = true
  errorMessage.value = ''
  try {
    coupons.value = await listMyCouponsApi()
  } catch (error) {
    coupons.value = []
    errorMessage.value = getErrorMessage(error, '优惠券加载失败，请稍后重试')
  } finally {
    loading.value = false
  }
}

onMounted(() => {
  void loadCoupons()
})
</script>

<template>
  <div class="account-coupons-view">
    <div class="panel-head">
      <div>
        <h2>我的优惠券</h2>
        <p class="muted">查看已领取的优惠券，下单时在结算页选择使用</p>
      </div>
      <el-button type="primary" round @click="router.push({ name: 'campaign-year-end' })">
        去领券中心
      </el-button>
    </div>

    <div class="coupon-tabs">
      <button
        v-for="tab in tabs"
        :key="tab.value"
        type="button"
        class="coupon-tab"
        :class="{ active: activeTab === tab.value }"
        @click="activeTab = tab.value"
      >
        {{ tab.label }}
        <span v-if="counts[tab.value] > 0" class="tab-count">{{ counts[tab.value] }}</span>
      </button>
    </div>

    <div v-if="errorMessage" class="state-card error-state compact">
      <div class="state-icon">🎟️</div>
      <h3>优惠券加载失败</h3>
      <p>{{ errorMessage }}</p>
      <el-button type="primary" round @click="loadCoupons">重新加载</el-button>
    </div>

    <div v-else-if="loading" class="coupon-list">
      <div v-for="index in 3" :key="index" class="fm-card coupon-card skeleton-card">
        <el-skeleton animated :rows="2" />
      </div>
    </div>

    <div v-else-if="visibleCoupons.length === 0" class="state-card empty-state">
      <div class="state-icon">🎟️</div>
      <h3>{{ coupons.length === 0 ? '还没有领取优惠券' : '这里暂时没有优惠券' }}</h3>
      <p>年终好物节优惠券限时发放，去活动页看看吧</p>
      <el-button type="primary" round @click="router.push({ name: 'campaign-year-end' })">
        去活动页领券
      </el-button>
    </div>

    <div v-else class="coupon-list">
      <article
        v-for="coupon in visibleCoupons"
        :key="coupon.id"
        class="coupon-card"
        :class="[metaOf(coupon.status).className, { disabled: coupon.status !== 'UNUSED' }]"
      >
        <div class="coupon-amount">
          <span class="amount-symbol">¥</span>
          <strong>{{ Number(coupon.discountAmount).toFixed(0) }}</strong>
          <small>{{ Number(coupon.thresholdAmount) > 0 ? '满减券' : '无门槛' }}</small>
        </div>
        <div class="coupon-info">
          <div class="coupon-title-row">
            <h3>{{ coupon.name }}</h3>
            <span class="coupon-status" :class="metaOf(coupon.status).className">
              {{ metaOf(coupon.status).label }}
            </span>
          </div>
          <p class="coupon-condition">{{ conditionText(coupon) }}</p>
          <p class="coupon-desc">
            范围：{{ coupon.scopeName || '全场通用' }}{{ coupon.excludeSeckill ? '（不含秒杀商品）' : '' }}
            · {{ coupon.stackable ? '可叠加（每单最多 3 张）' : '不可叠加（每单单独使用）' }}
          </p>
          <p class="coupon-valid">
            有效期：{{ formatDate(coupon.validStart) }} 至 {{ formatDate(coupon.validEnd) }}
          </p>
          <p v-if="coupon.description" class="coupon-desc">{{ coupon.description }}</p>
          <p v-if="coupon.status === 'USED' && coupon.usedAt" class="coupon-time">
            使用时间：{{ formatDateTime(coupon.usedAt) }}
          </p>
          <p v-else-if="coupon.status === 'LOCKED'" class="coupon-time">
            已锁定在待支付订单中，订单取消或超时后会返还
          </p>
        </div>
        <div v-if="coupon.status === 'UNUSED'" class="coupon-action">
          <el-button type="primary" round plain @click="router.push({ name: 'categories' })">
            去使用
          </el-button>
        </div>
      </article>
    </div>
  </div>
</template>

<style scoped>
.account-coupons-view {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.panel-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 12px;
}

.panel-head h2 {
  margin: 0 0 4px;
  color: #2c2320;
  font-size: 20px;
}

.panel-head .muted {
  margin: 0;
  color: #9a8f88;
  font-size: 13px;
}

.coupon-tabs {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.coupon-tab {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 7px 14px;
  border: 1px solid #f0e2d8;
  border-radius: 999px;
  background: #fff;
  color: #6f645d;
  font-family: inherit;
  font-size: 13px;
  font-weight: 600;
  cursor: pointer;
  transition: all 0.16s ease;
}

.coupon-tab:hover {
  border-color: #f5b08f;
  color: #d9531e;
}

.coupon-tab.active {
  border-color: #f4511e;
  background: #fff4ee;
  color: #d9531e;
}

.tab-count {
  padding: 0 6px;
  border-radius: 999px;
  background: #ffe6d9;
  color: #d9531e;
  font-size: 11px;
  line-height: 1.6;
}

.coupon-list {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.coupon-card {
  display: flex;
  align-items: stretch;
  overflow: hidden;
  border: 1px solid #f6d8c7;
  border-radius: 16px;
  background: #fff;
  box-shadow: 0 8px 20px rgba(120, 70, 40, 0.06);
}

.coupon-card.disabled {
  border-color: #eee5de;
  background: #fdfbfa;
}

.coupon-card.disabled .coupon-amount {
  background: linear-gradient(160deg, #f4efeb, #e9e1db);
  color: #8f847d;
}

.coupon-amount {
  display: flex;
  flex: 0 0 118px;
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
  color: inherit;
  font-size: 11px;
  font-weight: 700;
}

.coupon-info {
  flex: 1;
  min-width: 0;
  padding: 14px 16px;
}

.coupon-title-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
}

.coupon-info h3 {
  margin: 0;
  overflow: hidden;
  color: #2c2320;
  font-size: 16px;
  white-space: nowrap;
  text-overflow: ellipsis;
}

.coupon-status {
  flex: 0 0 auto;
  padding: 2px 9px;
  border-radius: 999px;
  font-size: 11px;
  font-weight: 700;
}

.coupon-status.is-unused {
  background: #fff0e7;
  color: #d9531e;
}

.coupon-status.is-locked {
  background: #fff4e5;
  color: #d97706;
}

.coupon-status.is-used {
  background: #eaf8ee;
  color: #2f9a55;
}

.coupon-status.is-expired {
  background: #f3f1f0;
  color: #7c818a;
}

.coupon-condition {
  margin: 4px 0;
  color: #d9531e;
  font-size: 12.5px;
  font-weight: 700;
}

.coupon-card.disabled .coupon-condition {
  color: #8f847d;
}

.coupon-valid,
.coupon-time {
  margin: 0;
  color: #9a8f88;
  font-size: 12px;
  line-height: 1.6;
}

.coupon-desc {
  margin: 4px 0 0;
  color: #a39891;
  font-size: 12px;
  line-height: 1.55;
}

.coupon-action {
  display: flex;
  align-items: center;
  padding: 0 16px 0 0;
}

.skeleton-card {
  padding: 16px;
}

@media (max-width: 620px) {
  .coupon-amount {
    flex-basis: 96px;
  }

  .coupon-action {
    padding-right: 10px;
  }
}
</style>
