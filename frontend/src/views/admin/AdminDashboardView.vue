<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { adminDashboardOverviewApi } from '../../api/admin'
import { getErrorMessage } from '../../api/http'
import {
  formatDateTime,
  formatMoney,
  orderStatusClass,
  orderStatusLabel,
  productStatusClass,
  productStatusLabel,
} from '../../utils/format'
import type { DashboardOverview } from '../../types'

const router = useRouter()

const overview = ref<DashboardOverview | null>(null)
const loading = ref(true)
const errorMessage = ref('')

async function loadOverview() {
  loading.value = true
  errorMessage.value = ''
  try {
    overview.value = await adminDashboardOverviewApi()
  } catch (error) {
    errorMessage.value = getErrorMessage(error, '数据看板加载失败，请稍后重试')
  } finally {
    loading.value = false
  }
}

onMounted(() => {
  void loadOverview()
})

const statCards = computed(() => {
  const data = overview.value
  if (!data) return []
  return [
    {
      label: '今日销售额',
      value: formatMoney(data.todaySalesAmount),
      sub: `累计销售额 ${formatMoney(data.totalSalesAmount)}`,
      icon: '💰',
      tone: 'orange',
    },
    {
      label: '今日订单',
      value: String(data.todayOrders),
      sub: `累计 ${data.totalOrders} 单 · 待卖家发货 ${data.waitingShipOrders} 单`,
      icon: '🧾',
      tone: 'blue',
    },
    {
      label: '用户总数',
      value: String(data.totalUsers),
      sub: `今日新增 ${data.newUsersToday} 人`,
      icon: '👥',
      tone: 'green',
    },
    {
      label: '评价总数',
      value: String(data.totalReviews),
      sub: `待回复 ${data.pendingReplyReviews} 条 · 平均 ${Number(data.averageRating).toFixed(2)} 星`,
      icon: '💬',
      tone: 'brown',
    },
  ]
})

const hasTodo = computed(
  () =>
    (overview.value?.waitingShipOrders ?? 0) > 0 ||
    (overview.value?.pendingReplyReviews ?? 0) > 0,
)

const orderStatusRows = computed(() => {
  const data = overview.value
  if (!data) return []
  const rows = [
    { status: 'PENDING_PAYMENT', count: data.pendingPaymentOrders },
    { status: 'PAID', count: data.waitingShipOrders },
    { status: 'SHIPPED', count: data.shippedOrders },
    { status: 'COMPLETED', count: data.completedOrders },
    { status: 'CANCELLED', count: data.cancelledOrders },
  ]
  return rows.map((row) => ({
    ...row,
    label: orderStatusLabel(row.status),
    percent:
      data.totalOrders > 0 ? Math.round((row.count / data.totalOrders) * 1000) / 10 : 0,
  }))
})

const trendTotal = computed(() =>
  (overview.value?.salesTrend ?? []).reduce((sum, point) => sum + Number(point.salesAmount || 0), 0),
)

const maxTrendSales = computed(() =>
  Math.max(1, ...(overview.value?.salesTrend ?? []).map((point) => Number(point.salesAmount) || 0)),
)

const replyRate = computed(() => {
  const data = overview.value
  if (!data || data.totalReviews === 0) return 0
  return Math.round((data.repliedReviews / data.totalReviews) * 1000) / 10
})

function trendHeight(value: number): string {
  if (value <= 0) return '3px'
  return `${Math.max(8, Math.round((value / maxTrendSales.value) * 100))}%`
}

function shortDate(date: string): string {
  return date ? date.slice(5) : ''
}

function goOrders(status?: string) {
  router.push({
    name: 'admin-orders',
    ...(status ? { query: { status } } : {}),
  })
}

function goReviews(replied?: 'false' | 'true') {
  router.push({
    name: 'admin-reviews',
    ...(replied ? { query: { replied } } : {}),
  })
}

function goProducts() {
  router.push({ name: 'admin-products' })
}

function goReturns() {
  router.push({ name: 'admin-returns' })
}

const refundTrendTotal = computed(() =>
  (overview.value?.refundTrend ?? []).reduce((sum, point) => sum + Number(point.refundAmount || 0), 0),
)

const maxRefundTrend = computed(() =>
  Math.max(1, ...(overview.value?.refundTrend ?? []).map((point) => Number(point.refundAmount) || 0)),
)

function refundTrendHeight(value: number): string {
  if (value <= 0) return '3px'
  return `${Math.max(8, Math.round((value / maxRefundTrend.value) * 100))}%`
}
</script>

<template>
  <div class="admin-page dashboard-page">
    <div class="admin-page-head">
      <div>
        <h2>数据看板</h2>
        <p>快速掌握销售、订单、用户与评价的运营情况</p>
      </div>
      <div class="head-actions">
        <span v-if="overview" class="muted">更新于 {{ formatDateTime(overview.generatedAt) }}</span>
        <el-button round :loading="loading" @click="loadOverview">刷新数据</el-button>
      </div>
    </div>

    <div v-if="errorMessage && !overview" class="state-card error-state compact">
      <div class="state-icon">⚠️</div>
      <h3>看板加载失败</h3>
      <p>{{ errorMessage }}</p>
      <el-button type="primary" round @click="loadOverview">重新加载</el-button>
    </div>

    <div v-else-if="!overview && loading" class="fm-card dash-loading">
      <el-skeleton animated :rows="10" />
    </div>

    <template v-else-if="overview">
      <div v-if="errorMessage" class="refresh-warning">
        {{ errorMessage }}
        <el-button link type="primary" @click="loadOverview">重试</el-button>
      </div>

      <section v-if="hasTodo" class="todo-banner">
        <div class="todo-text">
          <strong>待处理事项</strong>
          <div class="todo-items">
            <span v-if="overview.waitingShipOrders > 0">
              🚚 {{ overview.waitingShipOrders }} 笔已支付订单待卖家发货
            </span>
            <span v-if="overview.pendingReplyReviews > 0">
              💬 {{ overview.pendingReplyReviews }} 条评价待回复
            </span>
          </div>
        </div>
        <div class="todo-actions">
          <el-button
            v-if="overview.waitingShipOrders > 0"
            round
            size="small"
            @click="goOrders('PAID')"
          >
            查看订单
          </el-button>
          <el-button
            v-if="overview.pendingReplyReviews > 0"
            round
            size="small"
            @click="goReviews('false')"
          >
            去回复
          </el-button>
        </div>
      </section>

      <section class="stat-grid">
        <article
          v-for="card in statCards"
          :key="card.label"
          class="fm-card stat-card"
          :class="`tone-${card.tone}`"
        >
          <div class="stat-icon">{{ card.icon }}</div>
          <div class="stat-main">
            <span class="stat-label">{{ card.label }}</span>
            <strong class="stat-value">{{ card.value }}</strong>
            <span class="stat-sub">{{ card.sub }}</span>
          </div>
        </article>
      </section>

      <section class="dash-grid">
        <article class="fm-card dash-panel">
          <div class="panel-head">
            <div>
              <h3>近 7 日销售趋势</h3>
              <p>按支付时间统计已支付 / 已发货 / 已完成订单</p>
            </div>
            <div class="panel-highlight">
              <span>7 日销售额</span>
              <strong>{{ formatMoney(trendTotal) }}</strong>
            </div>
          </div>

          <div class="trend-chart" role="img" aria-label="近 7 日销售趋势柱状图">
            <div
              v-for="(point, index) in overview.salesTrend"
              :key="point.date"
              class="trend-col"
              :title="`${point.date}：${formatMoney(point.salesAmount)}，${point.orderCount} 单`"
            >
              <div class="trend-value">
                {{ Number(point.salesAmount) > 0 ? `¥${Math.round(Number(point.salesAmount))}` : '—' }}
              </div>
              <div class="trend-track">
                <div
                  class="trend-bar"
                  :class="{
                    active: Number(point.salesAmount) > 0,
                    today: index === overview.salesTrend.length - 1,
                  }"
                  :style="{ height: trendHeight(Number(point.salesAmount)) }"
                ></div>
              </div>
              <span class="trend-date">
                {{ index === overview.salesTrend.length - 1 ? '今天' : shortDate(point.date) }}
              </span>
              <span class="trend-orders">{{ point.orderCount }} 单</span>
            </div>
          </div>
        </article>

        <article class="fm-card dash-panel">
          <div class="panel-head">
            <div>
              <h3>订单状态分布</h3>
              <p>全部订单按当前状态统计</p>
            </div>
            <el-button text type="primary" @click="goOrders()">订单管理 →</el-button>
          </div>

          <div class="status-list">
            <button
              v-for="row in orderStatusRows"
              :key="row.status"
              type="button"
              class="status-row"
              @click="goOrders(row.status)"
            >
              <span class="status-pill" :class="orderStatusClass(row.status)">{{ row.label }}</span>
              <div class="status-bar-wrap">
                <div
                  class="status-bar"
                  :class="orderStatusClass(row.status)"
                  :style="{ width: `${row.percent}%` }"
                ></div>
              </div>
              <strong class="status-count">{{ row.count }}</strong>
              <span class="status-percent">{{ row.percent }}%</span>
            </button>
          </div>

          <div class="status-foot">
            <span>订单总数</span>
            <strong>{{ overview.totalOrders }} 单</strong>
          </div>
        </article>
      </section>

      <section class="dash-grid">
        <article class="fm-card dash-panel">
          <div class="panel-head">
            <div>
              <h3>热销商品 Top 5</h3>
              <p>按商品累计销量排序</p>
            </div>
            <el-button text type="primary" @click="goProducts()">商品管理 →</el-button>
          </div>

          <div v-if="overview.topProducts.length === 0" class="dash-empty">暂无商品数据</div>
          <div v-else class="top-list">
            <div
              v-for="(item, index) in overview.topProducts"
              :key="item.productId"
              class="top-row"
            >
              <span class="top-rank" :class="{ top: index < 3 }">{{ index + 1 }}</span>
              <div class="top-info">
                <strong>{{ item.name }}</strong>
                <span>{{ formatMoney(item.price) }} · 库存 {{ item.stock }} 件</span>
              </div>
              <div class="top-sales">
                <strong>{{ item.salesCount }}</strong>
                <span>已售</span>
              </div>
              <span class="status-pill" :class="productStatusClass(item.status)">
                {{ productStatusLabel(item.status) }}
              </span>
            </div>
          </div>
        </article>

        <article class="fm-card dash-panel">
          <div class="panel-head">
            <div>
              <h3>商品与评价概况</h3>
              <p>库存与评价回复健康度</p>
            </div>
          </div>

          <div class="overview-list">
            <div class="overview-row">
              <span>商品总数</span>
              <strong>{{ overview.totalProducts }}</strong>
            </div>
            <div class="overview-row">
              <span>在售商品</span>
              <strong class="green">{{ overview.onSaleProducts }}</strong>
            </div>
            <div class="overview-row">
              <span>已下架商品</span>
              <strong>{{ overview.totalProducts - overview.onSaleProducts }}</strong>
            </div>
            <div class="overview-row">
              <span>缺货商品</span>
              <strong :class="{ danger: overview.outOfStockProducts > 0 }">
                {{ overview.outOfStockProducts }}
              </strong>
            </div>
            <div class="overview-row">
              <span>低库存商品（≤10 件）</span>
              <strong :class="{ warn: overview.lowStockProducts > 0 }">
                {{ overview.lowStockProducts }}
              </strong>
            </div>
            <div class="overview-divider"></div>
            <div class="overview-row">
              <span>评价回复率</span>
              <strong>{{ replyRate }}%</strong>
            </div>
            <div class="overview-row">
              <span>已回复 / 待回复</span>
              <strong>{{ overview.repliedReviews }} / {{ overview.pendingReplyReviews }}</strong>
            </div>
            <div class="overview-row">
              <span>平均评分</span>
              <strong class="orange">{{ Number(overview.averageRating).toFixed(2) }} 星</strong>
            </div>
          </div>

          <div class="overview-actions">
            <el-button round @click="goReviews('false')">处理待回复评价</el-button>
            <el-button round @click="goProducts()">查看商品管理</el-button>
          </div>
        </article>
      </section>

      <section class="fm-card dash-panel refund-dashboard-panel">
        <div class="panel-head">
          <div>
            <h3>售后退货与退款</h3>
            <p>退货率 = 有已完成退款的订单数 / 已支付订单数；退款金额按完成退款时间统计</p>
          </div>
          <div class="panel-highlight">
            <span>近 7 日退款</span>
            <strong>{{ formatMoney(refundTrendTotal) }}</strong>
          </div>
        </div>

        <div class="refund-summary-grid">
          <div class="refund-summary-item">
            <span>今日退款金额</span>
            <strong>{{ formatMoney(overview.todayRefundAmount) }}</strong>
            <small>今日新增申请 {{ overview.todayReturnApplications }} 笔</small>
          </div>
          <div class="refund-summary-item">
            <span>累计退款金额</span>
            <strong>{{ formatMoney(overview.totalRefundAmount) }}</strong>
            <small>已完成退款 {{ overview.completedReturns }} 笔</small>
          </div>
          <div class="refund-summary-item">
            <span>待审核售后</span>
            <strong :class="{ warn: overview.pendingReturns > 0 }">{{ overview.pendingReturns }}</strong>
            <small>由对应店铺卖家处理</small>
          </div>
          <div class="refund-summary-item">
            <span>退货率</span>
            <strong>{{ Number(overview.returnRate ?? 0).toFixed(2) }}%</strong>
            <small>已完成退款订单 / 已支付订单</small>
          </div>
        </div>

        <div class="trend-chart refund-trend-chart" role="img" aria-label="近 7 日退款金额趋势柱状图">
          <div
            v-for="(point, index) in overview.refundTrend"
            :key="point.date"
            class="trend-col"
            :title="`${point.date}：退款 ${formatMoney(point.refundAmount)}，${point.refundCount} 笔`"
          >
            <div class="trend-value">
              {{ Number(point.refundAmount) > 0 ? `¥${Math.round(Number(point.refundAmount))}` : '—' }}
            </div>
            <div class="trend-track">
              <div
                class="trend-bar refund-bar"
                :class="{
                  active: Number(point.refundAmount) > 0,
                  today: index === overview.refundTrend.length - 1,
                }"
                :style="{ height: refundTrendHeight(Number(point.refundAmount)) }"
              ></div>
            </div>
            <span class="trend-date">
              {{ index === overview.refundTrend.length - 1 ? '今天' : shortDate(point.date) }}
            </span>
            <span class="trend-orders">{{ point.refundCount }} 笔</span>
          </div>
        </div>
        <div class="refund-panel-actions">
          <el-button round @click="goReturns()">查看退货管理</el-button>
        </div>
      </section>
    </template>
  </div>
</template>

<style scoped>
.dashboard-page {
  gap: 16px;
}

.head-actions {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 10px;
}

.head-actions .muted {
  font-size: 12px;
}

.dash-loading {
  padding: 24px;
}

.refresh-warning {
  display: flex;
  align-items: center;
  gap: 4px;
  padding: 10px 14px;
  border: 1px solid #f6d3c2;
  border-radius: 12px;
  background: #fff6f0;
  color: #b54a22;
  font-size: 13px;
}

.todo-banner {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 12px;
  padding: 14px 18px;
  border: 1px solid #f9d2be;
  border-radius: 16px;
  background: linear-gradient(120deg, #fff5ed, #ffe9dc);
}

.todo-text strong {
  color: #7a3619;
  font-size: 14px;
}

.todo-items {
  display: flex;
  flex-wrap: wrap;
  gap: 6px 18px;
  margin-top: 5px;
  color: #8a4a2c;
  font-size: 13px;
}

.todo-actions {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.stat-grid {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 14px;
}

.refund-dashboard-panel {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.refund-summary-grid {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 12px;
}

.refund-summary-item {
  display: flex;
  flex-direction: column;
  gap: 4px;
  padding: 12px 14px;
  border-radius: 12px;
  background: #faf7f4;
}

.refund-summary-item span {
  color: #8a7f78;
  font-size: 12px;
}

.refund-summary-item strong {
  color: #2c2320;
  font-size: 20px;
  font-weight: 800;
}

.refund-summary-item strong.warn {
  color: #c2410c;
}

.refund-summary-item small {
  color: #a39891;
  font-size: 11px;
}

.refund-bar {
  background: linear-gradient(180deg, #f97316, #dc2626);
}

.refund-panel-actions {
  display: flex;
  justify-content: flex-end;
}

@media (max-width: 900px) {
  .refund-summary-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}

@media (max-width: 560px) {
  .refund-summary-grid {
    grid-template-columns: 1fr;
  }
}

.stat-card {
  display: flex;
  align-items: flex-start;
  gap: 12px;
  padding: 16px;
  min-width: 0;
}

.stat-icon {
  display: grid;
  place-items: center;
  flex: 0 0 42px;
  width: 42px;
  height: 42px;
  border-radius: 12px;
  background: #fff1ea;
  font-size: 21px;
  line-height: 1;
}

.stat-card.tone-blue .stat-icon {
  background: #eaf2ff;
}

.stat-card.tone-green .stat-icon {
  background: #e9f6f1;
}

.stat-card.tone-brown .stat-icon {
  background: #f8eee5;
}

.stat-main {
  display: flex;
  flex-direction: column;
  min-width: 0;
}

.stat-label {
  color: #9a8f88;
  font-size: 13px;
  font-weight: 600;
}

.stat-value {
  margin: 2px 0 4px;
  color: #2c2320;
  font-size: 25px;
  font-weight: 800;
  line-height: 1.25;
  word-break: break-word;
}

.stat-sub {
  color: #9a8f88;
  font-size: 12px;
  line-height: 1.5;
  word-break: break-word;
}

.dash-grid {
  display: grid;
  grid-template-columns: minmax(0, 1.45fr) minmax(0, 1fr);
  gap: 16px;
}

.dash-panel {
  display: flex;
  flex-direction: column;
  min-width: 0;
  padding: 18px 20px;
}

.panel-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 10px;
  margin-bottom: 14px;
}

.panel-head h3 {
  margin: 0;
  color: #2c2320;
  font-size: 16px;
}

.panel-head p {
  margin: 4px 0 0;
  color: #9a8f88;
  font-size: 12px;
}

.panel-highlight {
  display: flex;
  flex-direction: column;
  align-items: flex-end;
  flex: 0 0 auto;
  gap: 2px;
  line-height: 1.25;
}

.panel-highlight span {
  color: #9a8f88;
  font-size: 11px;
}

.panel-highlight strong {
  color: #f4511e;
  font-size: 17px;
  font-weight: 800;
}

.trend-chart {
  display: flex;
  align-items: flex-end;
  gap: 10px;
  height: 220px;
  padding: 6px 4px 0;
}

.trend-col {
  display: flex;
  flex-direction: column;
  align-items: center;
  flex: 1;
  min-width: 0;
  height: 100%;
  gap: 6px;
}

.trend-value {
  color: #7c716a;
  font-size: 11px;
  white-space: nowrap;
}

.trend-track {
  display: flex;
  align-items: flex-end;
  justify-content: center;
  flex: 1;
  width: 100%;
  max-width: 34px;
  border-radius: 8px 8px 4px 4px;
  background: linear-gradient(180deg, #fbf5f0, #f7f1ec);
  overflow: hidden;
}

.trend-bar {
  width: 100%;
  border-radius: 8px 8px 4px 4px;
  background: #e7dcd4;
  transition: height 0.3s ease;
}

.trend-bar.active {
  background: linear-gradient(180deg, #ff9a66, #f4511e);
}

.trend-col:hover .trend-bar.active {
  background: linear-gradient(180deg, #ffb184, #e04413);
}

.trend-date {
  color: #7c716a;
  font-size: 12px;
  white-space: nowrap;
}

.trend-orders {
  color: #a39891;
  font-size: 11px;
  white-space: nowrap;
}

.status-list {
  display: flex;
  flex: 1;
  flex-direction: column;
  gap: 8px;
}

.status-row {
  display: grid;
  grid-template-columns: 72px minmax(0, 1fr) 36px 48px;
  align-items: center;
  gap: 8px;
  width: 100%;
  padding: 7px 4px;
  border: none;
  border-radius: 10px;
  background: transparent;
  text-align: left;
  cursor: pointer;
  transition: background 0.15s ease;
}

.status-row:hover {
  background: #faf6f3;
}

.status-row .status-pill {
  justify-self: start;
}

.status-bar-wrap {
  height: 8px;
  border-radius: 999px;
  background: #f4ede8;
  overflow: hidden;
}

.status-bar {
  height: 100%;
  border-radius: 999px;
  transition: width 0.3s ease;
}

.status-bar.status-pending {
  background: #f0b35a;
}

.status-bar.status-paid {
  background: #5b9cf0;
}

.status-bar.status-shipped {
  background: #8b74e8;
}

.status-bar.status-completed {
  background: #4fb777;
}

.status-bar.status-cancelled {
  background: #c9b8ae;
}

.status-count {
  color: #3a302b;
  font-size: 14px;
  text-align: right;
}

.status-percent {
  color: #9a8f88;
  font-size: 12px;
  text-align: right;
}

.status-foot {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-top: 12px;
  padding-top: 12px;
  border-top: 1px dashed #efe4dc;
  color: #8a7f78;
  font-size: 13px;
}

.status-foot strong {
  color: #3a302b;
}

.dash-empty {
  padding: 28px 0;
  color: #9a8f88;
  font-size: 13px;
  text-align: center;
}

.top-list {
  display: flex;
  flex-direction: column;
}

.top-row {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 9px 0;
  border-bottom: 1px solid #f4ede8;
}

.top-row:last-child {
  border-bottom: none;
}

.top-rank {
  display: grid;
  place-items: center;
  flex: 0 0 24px;
  width: 24px;
  height: 24px;
  border-radius: 8px;
  background: #f5efea;
  color: #8a7f78;
  font-size: 12px;
  font-weight: 800;
}

.top-rank.top {
  background: linear-gradient(135deg, #ff8a4c, #f4511e);
  color: #fff;
}

.top-info {
  display: flex;
  flex: 1;
  flex-direction: column;
  gap: 2px;
  min-width: 0;
}

.top-info strong {
  overflow: hidden;
  color: #3a302b;
  font-size: 13px;
  white-space: nowrap;
  text-overflow: ellipsis;
}

.top-info span {
  color: #9a8f88;
  font-size: 12px;
}

.top-sales {
  display: flex;
  flex-direction: column;
  align-items: flex-end;
  flex: 0 0 auto;
  line-height: 1.25;
}

.top-sales strong {
  color: #f4511e;
  font-size: 15px;
}

.top-sales span {
  color: #a39891;
  font-size: 11px;
}

.overview-list {
  display: flex;
  flex-direction: column;
}

.overview-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding: 8px 0;
  border-bottom: 1px solid #f7f1ec;
  color: #7c716a;
  font-size: 13px;
}

.overview-row strong {
  color: #3a302b;
  font-size: 14px;
}

.overview-row strong.green {
  color: #2f9a55;
}

.overview-row strong.orange {
  color: #f4511e;
}

.overview-row strong.danger {
  color: #d93a12;
}

.overview-row strong.warn {
  color: #d97706;
}

.overview-divider {
  height: 1px;
  margin: 6px 0;
  background: #efe4dc;
}

.overview-actions {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin-top: 14px;
}

@media (max-width: 1100px) {
  .stat-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }

  .dash-grid {
    grid-template-columns: 1fr;
  }
}

@media (max-width: 560px) {
  .stat-grid {
    grid-template-columns: 1fr;
  }

  .dash-panel {
    padding: 14px;
  }

  .trend-chart {
    gap: 4px;
  }

  .trend-value {
    font-size: 9px;
  }

  .trend-date {
    font-size: 11px;
  }

  .status-row {
    grid-template-columns: 68px minmax(0, 1fr) 30px 42px;
    gap: 6px;
  }
}
</style>
