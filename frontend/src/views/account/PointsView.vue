<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import {
  checkInPointsApi,
  confirmPointsRedemptionApi,
  getPointsOverviewApi,
  listMyPointsRedemptionsApi,
  listPointsLedgerApi,
  listPointsRewardsApi,
  redeemPointsRewardApi,
  spinPointsGameApi,
} from '../../api/points'
import { getErrorMessage } from '../../api/http'
import { listAddressesApi } from '../../api/user'
import { confirmDialog } from '../../utils/dialog'
import { formatDateTime } from '../../utils/format'
import type {
  AddressView,
  PointsLedgerView,
  PointsOverview,
  PointsRedemptionView,
  PointsRewardView,
} from '../../types'

const PAGE_SIZE = 10
const REDEMPTION_PAGE_SIZE = 5
const WHEEL_TURNS = 4
const WHEEL_DURATION = 1250

const overview = ref<PointsOverview | null>(null)
const overviewLoading = ref(true)
const overviewError = ref('')
const checkinBusy = ref(false)
const spinning = ref(false)
const spinningIndex = ref<number | null>(null)
const wheelRotation = ref(0)

const ledger = ref<PointsLedgerView[]>([])
const ledgerTotal = ref(0)
const ledgerPage = ref(1)
const ledgerLoading = ref(false)
const ledgerLoaded = ref(false)
const ledgerError = ref('')
let ledgerSeq = 0

const activeTab = ref<'earn' | 'exchange'>('earn')
const rewards = ref<PointsRewardView[]>([])
const rewardsLoading = ref(false)
const rewardsLoaded = ref(false)
const rewardsError = ref('')
let rewardsSeq = 0
const redemptions = ref<PointsRedemptionView[]>([])
const redemptionTotal = ref(0)
const redemptionPage = ref(1)
const redemptionsLoading = ref(false)
const redemptionsLoaded = ref(false)
const redemptionsError = ref('')
let redemptionsSeq = 0

const redeemDialogVisible = ref(false)
const redeemReward = ref<PointsRewardView | null>(null)
const redeemSubmitting = ref(false)
const confirmingRedemptionId = ref<number | null>(null)
const addresses = ref<AddressView[]>([])
const addressesLoaded = ref(false)
const redeemForm = reactive({
  addressId: null as number | null,
  receiverName: '',
  receiverPhone: '',
  receiverAddress: '',
})

const checkinDays = computed(() => {
  const checkin = overview.value?.checkin
  if (!checkin) return []
  return checkin.rewards.map((points, index) => {
    const day = index + 1
    const done = checkin.checkedToday ? day <= checkin.cycleDay : day < checkin.cycleDay
    const current = day === checkin.cycleDay
    return {
      day,
      points,
      done,
      current,
      available: !checkin.checkedToday && current,
    }
  })
})

const gameRewards = computed(() => overview.value?.game.rewards ?? [])
const gameRewardRange = computed(() => {
  const rewards = gameRewards.value
  if (!rewards.length) return ''
  return `${Math.min(...rewards)}–${Math.max(...rewards)}`
})

const wheelLabels = computed(() => {
  const rewards = gameRewards.value
  const count = rewards.length || 1
  const step = 360 / count
  return rewards.map((value, index) => {
    const radians = ((index * step - 90) * Math.PI) / 180
    return {
      value,
      index,
      style: {
        left: `${50 + Math.cos(radians) * 35}%`,
        top: `${50 + Math.sin(radians) * 35}%`,
      },
    }
  })
})

const wheelDiscStyle = computed(() => {
  const rewards = gameRewards.value
  if (!rewards.length) return { transform: `rotate(${wheelRotation.value}deg)` }
  const step = 360 / rewards.length
  const stops = rewards
    .map((_, index) => {
      const color = index % 2 === 0 ? '#fff4ee' : '#ffd8bf'
      return `${color} ${index * step}deg ${(index + 1) * step}deg`
    })
    .join(', ')
  return {
    background: `conic-gradient(${stops})`,
    transform: `rotate(${wheelRotation.value}deg)`,
  }
})

function bizLabel(type: string): string {
  if (type === 'ORDER_REWARD') return '购物奖励'
  if (type === 'CHECKIN') return '每日签到'
  if (type === 'GAME_SPIN') return '幸运转盘'
  if (type === 'POINTS_EXCHANGE') return '积分兑换'
  if (type === 'ADMIN_ADJUST') return '管理员调整'
  return '积分变动'
}

function redemptionStatusLabel(status: string): string {
  if (status === 'COMPLETED') return '已发放'
  if (status === 'PENDING_SHIPMENT') return '待发货'
  if (status === 'SHIPPED') return '已发货'
  if (status === 'RECEIVED') return '已完成'
  return status
}

function rewardTypeLabel(type: string): string {
  return type === 'COUPON' ? '优惠券' : '实物奖励'
}

function limitText(reward: PointsRewardView): string {
  if (reward.limitPeriod === 'NONE') return '不限兑换次数'
  const period = reward.limitPeriod === 'WEEKLY' ? '每周' : '每日'
  const current = reward.limitPeriod === 'WEEKLY' ? '本周' : '今日'
  return `${period}限兑 ${reward.perUserLimit} 次 · ${current}已兑 ${reward.periodRedeemedCount ?? 0} 次`
}

async function loadOverview(silent = false) {
  const showLoading = !silent || !overview.value
  if (showLoading) {
    overviewLoading.value = true
    overviewError.value = ''
  }
  try {
    overview.value = await getPointsOverviewApi()
    overviewError.value = ''
  } catch (error) {
    const message = getErrorMessage(error, '积分信息加载失败，请稍后重试')
    if (overview.value) {
      if (silent) ElMessage.error(message)
    } else {
      overviewError.value = message
    }
  } finally {
    if (showLoading) overviewLoading.value = false
  }
}

async function loadLedger(page = ledgerPage.value, silent = false) {
  const seq = ++ledgerSeq
  const showLoading = !silent || !ledgerLoaded.value
  if (showLoading) {
    ledgerLoading.value = true
    ledgerError.value = ''
  }
  try {
    const result = await listPointsLedgerApi({ page, size: PAGE_SIZE })
    if (seq !== ledgerSeq) return
    ledger.value = result.records
    ledgerTotal.value = result.total
    ledgerPage.value = page
    ledgerLoaded.value = true
    ledgerError.value = ''
  } catch (error) {
    if (seq !== ledgerSeq) return
    const message = getErrorMessage(error, '积分流水加载失败，请稍后重试')
    if (!ledgerLoaded.value) {
      ledgerError.value = message
    } else if (!silent) {
      ElMessage.error(message)
    }
  } finally {
    if (seq === ledgerSeq) ledgerLoading.value = false
  }
}

function handleLedgerPageChange(nextPage: number) {
  if (nextPage === ledgerPage.value) return
  void loadLedger(nextPage)
}

async function loadRewards(silent = false) {
  const seq = ++rewardsSeq
  const showLoading = !silent || !rewardsLoaded.value
  if (showLoading) {
    rewardsLoading.value = true
    rewardsError.value = ''
  }
  try {
    rewards.value = await listPointsRewardsApi()
    rewardsLoaded.value = true
    rewardsError.value = ''
  } catch (error) {
    if (seq !== rewardsSeq) return
    const message = getErrorMessage(error, '兑换奖励加载失败，请稍后重试')
    if (!rewardsLoaded.value) {
      rewardsError.value = message
    } else if (!silent) {
      ElMessage.error(message)
    }
  } finally {
    if (seq === rewardsSeq) rewardsLoading.value = false
  }
}

async function loadRedemptions(page = redemptionPage.value, silent = false) {
  const seq = ++redemptionsSeq
  const showLoading = !silent || !redemptionsLoaded.value
  if (showLoading) {
    redemptionsLoading.value = true
    redemptionsError.value = ''
  }
  try {
    const result = await listMyPointsRedemptionsApi({ page, size: REDEMPTION_PAGE_SIZE })
    if (seq !== redemptionsSeq) return
    redemptions.value = result.records
    redemptionTotal.value = result.total
    redemptionPage.value = page
    redemptionsLoaded.value = true
    redemptionsError.value = ''
  } catch (error) {
    if (seq !== redemptionsSeq) return
    const message = getErrorMessage(error, '兑换记录加载失败，请稍后重试')
    if (!redemptionsLoaded.value) {
      redemptionsError.value = message
    } else if (!silent) {
      ElMessage.error(message)
    }
  } finally {
    if (seq === redemptionsSeq) redemptionsLoading.value = false
  }
}

function handleRedemptionPageChange(nextPage: number) {
  if (nextPage === redemptionPage.value) return
  void loadRedemptions(nextPage)
}

function switchTab(tab: 'earn' | 'exchange') {
  activeTab.value = tab
  if (tab === 'exchange') {
    if (!rewardsLoaded.value) void loadRewards()
    if (!redemptionsLoaded.value) void loadRedemptions(1)
  }
}

function applyRedeemAddress(address: AddressView) {
  redeemForm.addressId = address.id
  redeemForm.receiverName = address.receiverName
  redeemForm.receiverPhone = address.receiverPhone
  redeemForm.receiverAddress = address.receiverAddress
}

function handleRedeemAddressChange(addressId: number) {
  const address = addresses.value.find((item) => item.id === addressId)
  if (address) applyRedeemAddress(address)
}

function useNewRedeemAddress() {
  redeemForm.addressId = null
  redeemForm.receiverName = ''
  redeemForm.receiverPhone = ''
  redeemForm.receiverAddress = ''
}

async function ensureAddresses() {
  if (addressesLoaded.value) return
  try {
    addresses.value = await listAddressesApi()
  } catch {
    addresses.value = []
  } finally {
    addressesLoaded.value = true
  }
}

function openRedeemDialog(reward: PointsRewardView) {
  if (!reward.available || reward.limitReached) return
  redeemReward.value = reward
  redeemForm.addressId = null
  redeemForm.receiverName = ''
  redeemForm.receiverPhone = ''
  redeemForm.receiverAddress = ''
  redeemDialogVisible.value = true
  if (reward.rewardType === 'PRODUCT') {
    void ensureAddresses().then(() => {
      if (redeemReward.value?.id !== reward.id || redeemForm.addressId !== null
          || redeemForm.receiverName || redeemForm.receiverPhone || redeemForm.receiverAddress) {
        return
      }
      if (addresses.value.length > 0) {
        const preferred = addresses.value.find((item) => item.isDefault) ?? addresses.value[0]
        applyRedeemAddress(preferred)
      }
    })
  }
}

async function submitRedeem() {
  const reward = redeemReward.value
  if (!reward || redeemSubmitting.value) return
  if (reward.rewardType === 'PRODUCT' && redeemForm.addressId === null) {
    if (!redeemForm.receiverName.trim() || !redeemForm.receiverPhone.trim() || !redeemForm.receiverAddress.trim()) {
      ElMessage.warning('请填写完整的收货信息')
      return
    }
  }
  redeemSubmitting.value = true
  try {
    const payload: {
      rewardId: number
      addressId?: number
      receiverName?: string
      receiverPhone?: string
      receiverAddress?: string
    } = { rewardId: reward.id }
    if (reward.rewardType === 'PRODUCT') {
      if (redeemForm.addressId !== null) {
        payload.addressId = redeemForm.addressId
      } else {
        payload.receiverName = redeemForm.receiverName.trim()
        payload.receiverPhone = redeemForm.receiverPhone.trim()
        payload.receiverAddress = redeemForm.receiverAddress.trim()
      }
    }
    const result = await redeemPointsRewardApi(payload)
    overview.value = result.overview
    redeemDialogVisible.value = false
    ElMessage.success(
      reward.rewardType === 'COUPON'
        ? '兑换成功，优惠券已发放至「我的优惠券」'
        : '兑换成功，奖品将在发货后送达',
    )
    await Promise.all([loadRewards(true), loadRedemptions(1, true), loadLedger(1, true)])
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '兑换失败，请稍后重试'))
    await Promise.allSettled([loadOverview(true), loadRewards(true), loadRedemptions(1, true)])
  } finally {
    redeemSubmitting.value = false
  }
}

async function confirmReceipt(item: PointsRedemptionView) {
  if (confirmingRedemptionId.value !== null) return
  const ok = await confirmDialog(
    `确认已收到「${item.rewardName}」吗？确认后兑换记录将标记为已完成。`,
    '确认收货',
    'info',
  )
  if (!ok) return
  confirmingRedemptionId.value = item.id
  try {
    await confirmPointsRedemptionApi(item.id)
    ElMessage.success('确认收货成功')
    await loadRedemptions(redemptionPage.value, true)
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '确认收货失败，请稍后重试'))
    await loadRedemptions(redemptionPage.value, true)
  } finally {
    confirmingRedemptionId.value = null
  }
}

async function checkIn() {
  if (checkinBusy.value || !overview.value || overview.value.checkin.checkedToday) return
  checkinBusy.value = true
  try {
    const result = await checkInPointsApi()
    overview.value = result.overview
    ElMessage.success(`签到成功，获得 ${result.points} 积分`)
    await loadLedger(1, true)
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '签到失败，请稍后重试'))
    await loadOverview(true)
  } finally {
    checkinBusy.value = false
  }
}

async function spin() {
  if (spinning.value || !overview.value || overview.value.game.remaining <= 0) return
  spinning.value = true
  spinningIndex.value = null
  try {
    const result = await spinPointsGameApi()
    overview.value = result.overview
    const count = gameRewards.value.length || 1
    const step = 360 / count
    const targetMod = (360 - result.rewardIndex * step) % 360
    const currentMod = ((wheelRotation.value % 360) + 360) % 360
    const delta = (targetMod - currentMod + 360) % 360
    spinningIndex.value = result.rewardIndex
    wheelRotation.value += 360 * WHEEL_TURNS + delta
    await new Promise((resolve) => setTimeout(resolve, WHEEL_DURATION))
    ElMessage.success(`抽中 ${result.rewardPoints} 积分`)
    await loadLedger(1, true)
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '抽奖失败，请稍后重试'))
    await loadOverview(true)
  } finally {
    spinning.value = false
  }
}

onMounted(() => {
  void loadOverview()
  void loadLedger(1)
})
</script>

<template>
  <div class="points-view">
    <div class="points-intro">
      <div>
        <h2>我的积分</h2>
        <p>购物支付、每日签到和幸运转盘都能获得积分，后续可用于兑换优惠券与精选奖品。</p>
      </div>
    </div>

    <div v-if="overviewLoading && !overview" class="points-loading">
      <div class="points-stat-grid">
        <div v-for="index in 3" :key="index" class="fm-card points-stat-card">
          <el-skeleton animated :rows="2" />
        </div>
      </div>
      <div class="fm-card points-loading-card"><el-skeleton animated :rows="5" /></div>
    </div>

    <div v-else-if="overviewError && !overview" class="fm-card state-card error-state">
      <div class="state-icon">⚠️</div>
      <h3>积分信息加载失败</h3>
      <p>{{ overviewError }}</p>
      <el-button type="primary" round @click="loadOverview()">重新加载</el-button>
    </div>

    <template v-else-if="overview">
      <div class="points-stat-grid">
        <div class="fm-card points-stat-card primary">
          <span class="stat-label">当前可用积分</span>
          <strong class="stat-value">{{ overview.balance }}</strong>
          <small>每消费 ¥1 可获得 {{ overview.orderPointsPerYuan }} 积分</small>
        </div>
        <div class="fm-card points-stat-card">
          <span class="stat-label">累计获得</span>
          <strong class="stat-value">{{ overview.totalEarned }}</strong>
          <small>购物返分、签到与抽奖积分合计</small>
        </div>
        <div class="fm-card points-stat-card">
          <span class="stat-label">累计使用</span>
          <strong class="stat-value">{{ overview.totalSpent }}</strong>
          <small>兑换优惠券与精选奖品消耗的积分</small>
        </div>
      </div>

      <div class="points-tabs">
        <button
          type="button"
          class="points-tab"
          :class="{ active: activeTab === 'earn' }"
          @click="switchTab('earn')"
        >
          赚积分
        </button>
        <button
          type="button"
          class="points-tab"
          :class="{ active: activeTab === 'exchange' }"
          @click="switchTab('exchange')"
        >
          积分兑换
        </button>
      </div>

      <template v-if="activeTab === 'earn'">
      <div class="points-action-grid">
        <section class="fm-card points-card">
          <div class="points-card-head">
            <div>
              <h3>每日签到</h3>
              <p>
                连续签到 {{ overview.checkin.streakDays }} 天 · 每 7 天一个周期，第 7 天额外奖励 20 积分
              </p>
            </div>
            <span class="points-chip">每日 1 次</span>
          </div>

          <div class="checkin-days">
            <div
              v-for="item in checkinDays"
              :key="item.day"
              class="checkin-day"
              :class="{ done: item.done, current: item.current, available: item.available }"
            >
              <span class="checkin-day-label">第 {{ item.day }} 天</span>
              <strong>+{{ item.points }}</strong>
              <small>{{ item.done ? '已签到' : item.available ? '今日可领' : '待解锁' }}</small>
            </div>
          </div>

          <div class="points-card-foot">
            <span class="points-hint">
              {{
                overview.checkin.checkedToday
                  ? '今日已签到，明天记得继续来哦'
                  : `今日签到可得 ${overview.checkin.todayPoints} 积分`
              }}
            </span>
            <el-button
              type="primary"
              round
              :loading="checkinBusy"
              :disabled="checkinBusy || overview.checkin.checkedToday"
              @click="checkIn"
            >
              {{ overview.checkin.checkedToday ? '今日已签到' : '立即签到' }}
            </el-button>
          </div>
        </section>

        <section class="fm-card points-card">
          <div class="points-card-head">
            <div>
              <h3>每日幸运转盘</h3>
              <p>每天可抽奖 {{ overview.game.dailyLimit }} 次，随机获得积分奖励</p>
            </div>
            <span class="points-chip">今日剩余 {{ overview.game.remaining }} 次</span>
          </div>

          <div class="wheel-stage">
            <div class="wheel-pointer" aria-hidden="true"></div>
            <div class="wheel-disc" :style="wheelDiscStyle">
              <span
                v-for="item in wheelLabels"
                :key="item.index"
                class="wheel-prize"
                :class="{ highlight: spinning && spinningIndex === item.index }"
                :style="item.style"
              >
                {{ item.value }}
              </span>
            </div>
            <div class="wheel-center">
              <span>积分</span>
            </div>
          </div>

          <div class="points-card-foot">
            <span class="points-hint">奖励范围 {{ gameRewardRange }} 积分，每日 0 点刷新次数</span>
            <el-button
              type="primary"
              round
              :loading="spinning"
              :disabled="spinning || overview.game.remaining <= 0"
              @click="spin"
            >
              {{
                spinning
                  ? '抽奖中...'
                  : overview.game.remaining > 0
                    ? '立即抽奖'
                    : '今日已抽完'
              }}
            </el-button>
          </div>
        </section>
      </div>

      <section class="fm-card points-ledger-card">
        <div class="points-card-head ledger-head">
          <div>
            <h3>积分流水</h3>
            <p>每一笔积分变动都会记录来源与变动后余额，共 {{ ledgerTotal }} 条</p>
          </div>
        </div>

        <div v-if="!ledgerLoaded && ledgerLoading" class="ledger-skeleton">
          <el-skeleton animated :rows="5" />
        </div>
        <div v-else-if="!ledgerLoaded && ledgerError" class="state-card error-state compact">
          <div class="state-icon">⚠️</div>
          <h3>积分流水加载失败</h3>
          <p>{{ ledgerError }}</p>
          <el-button type="primary" round @click="loadLedger(1)">重新加载</el-button>
        </div>
        <template v-else>
          <div v-loading="ledgerLoading" class="ledger-list">
            <div v-if="ledger.length === 0" class="ledger-empty">
              暂无积分流水，快去签到或下单赚取第一笔积分吧
            </div>
            <div v-for="item in ledger" :key="item.id" class="ledger-row">
              <div class="ledger-main">
                <span class="ledger-type">{{ bizLabel(item.bizType) }}</span>
                <strong>{{ item.description || bizLabel(item.bizType) }}</strong>
              </div>
              <div class="ledger-side">
                <strong class="ledger-change" :class="{ minus: item.changeAmount < 0 }">
                  {{ item.changeAmount > 0 ? '+' : '' }}{{ item.changeAmount }}
                </strong>
                <span class="ledger-balance">余额 {{ item.balanceAfter }}</span>
                <small>{{ formatDateTime(item.createdAt) }}</small>
              </div>
            </div>
          </div>
          <div v-if="ledgerTotal > PAGE_SIZE" class="points-pagination">
            <el-pagination
              background
              layout="prev, pager, next"
              :total="ledgerTotal"
              :page-size="PAGE_SIZE"
              :current-page="ledgerPage"
              @current-change="handleLedgerPageChange"
            />
          </div>
        </template>
      </section>
      </template>

      <template v-else>
        <section class="exchange-block">
          <div class="exchange-head">
            <div>
              <h3>积分兑换</h3>
              <p>积分可兑换优惠券或精选实物奖励，兑换后可在「我的兑换」查看进度</p>
            </div>
            <span class="points-chip">当前可用 {{ overview.balance }} 积分</span>
          </div>

          <div v-if="!rewardsLoaded && rewardsLoading" class="reward-grid">
            <div v-for="index in 3" :key="index" class="fm-card reward-card reward-skeleton">
              <el-skeleton animated :rows="4" />
            </div>
          </div>
          <div v-else-if="!rewardsLoaded && rewardsError" class="fm-card state-card error-state compact">
            <div class="state-icon">🎁</div>
            <h3>兑换奖励加载失败</h3>
            <p>{{ rewardsError }}</p>
            <el-button type="primary" round @click="loadRewards()">重新加载</el-button>
          </div>
          <div v-else-if="rewards.length === 0" class="fm-card state-card empty-state compact">
            <div class="state-icon">🎁</div>
            <h3>暂无兑换奖励</h3>
            <p>积分兑换奖品正在筹备中，敬请期待</p>
          </div>
          <div v-else v-loading="rewardsLoading" class="reward-grid">
            <article
              v-for="reward in rewards"
              :key="reward.id"
              class="fm-card reward-card"
              :class="{ soldout: !reward.available, reached: reward.limitReached }"
            >
              <div v-if="reward.rewardType === 'PRODUCT'" class="reward-media">
                <img v-if="reward.imageUrl" :src="reward.imageUrl" :alt="reward.name" loading="lazy" />
                <span v-else class="reward-placeholder">🎁</span>
              </div>
              <div v-else class="reward-media coupon-media">
                <span class="reward-ticket">🎟️</span>
              </div>
              <div class="reward-body">
                <span class="reward-type">{{ rewardTypeLabel(reward.rewardType) }}</span>
                <h4>{{ reward.name }}</h4>
                <p class="reward-desc">
                  {{
                    reward.description ||
                    (reward.rewardType === 'COUPON'
                      ? '兑换后自动发放至「我的优惠券」'
                      : '兑换后填写收货信息，等待发货')
                  }}
                </p>
                <div class="reward-foot">
                  <span class="reward-cost"><strong>{{ reward.pointsCost }}</strong> 积分</span>
                  <span class="reward-limit">{{ limitText(reward) }}</span>
                </div>
                <el-button
                  type="primary"
                  round
                  class="reward-btn"
                  :disabled="!reward.available || reward.limitReached"
                  @click="openRedeemDialog(reward)"
                >
                  {{
                    reward.limitReached
                      ? '已达兑换上限'
                      : !reward.available
                        ? '已兑完'
                        : '立即兑换'
                  }}
                </el-button>
              </div>
            </article>
          </div>
        </section>

        <section class="fm-card points-ledger-card redemption-card">
          <div class="points-card-head ledger-head">
            <div>
              <h3>我的兑换</h3>
              <p>兑换记录与发货进度，共 {{ redemptionTotal }} 条</p>
            </div>
          </div>

          <div v-if="!redemptionsLoaded && redemptionsLoading" class="ledger-skeleton">
            <el-skeleton animated :rows="4" />
          </div>
          <div v-else-if="!redemptionsLoaded && redemptionsError" class="state-card error-state compact">
            <div class="state-icon">📦</div>
            <h3>兑换记录加载失败</h3>
            <p>{{ redemptionsError }}</p>
            <el-button type="primary" round @click="loadRedemptions(1)">重新加载</el-button>
          </div>
          <template v-else>
            <div v-loading="redemptionsLoading" class="redemption-list">
              <div v-if="redemptions.length === 0" class="ledger-empty">
                暂无兑换记录，快去兑换心仪的优惠券或奖品吧
              </div>
              <div v-for="item in redemptions" :key="item.id" class="redemption-row">
                <div class="redemption-main">
                  <div class="redemption-title-row">
                    <span class="ledger-type">{{ rewardTypeLabel(item.rewardType) }}</span>
                    <strong>{{ item.rewardName }}</strong>
                    <span class="redemption-status" :class="`status-${item.status.toLowerCase()}`">
                      {{ redemptionStatusLabel(item.status) }}
                    </span>
                  </div>
                  <span class="redemption-time">{{ formatDateTime(item.createdAt) }}</span>
                  <span v-if="item.rewardType === 'PRODUCT'" class="redemption-address">
                    收货信息：{{ item.receiverName }} {{ item.receiverPhone }} · {{ item.receiverAddress }}
                  </span>
                  <span v-if="item.status === 'SHIPPED' && item.shippedAt" class="redemption-address">
                    发货时间：{{ formatDateTime(item.shippedAt) }}
                  </span>
                </div>
                <div class="redemption-side">
                  <div class="redemption-cost">-{{ item.pointsCost }} 积分</div>
                  <el-button
                    v-if="item.rewardType === 'PRODUCT' && item.status === 'SHIPPED'"
                    size="small"
                    round
                    type="primary"
                    plain
                    :loading="confirmingRedemptionId === item.id"
                    :disabled="confirmingRedemptionId !== null"
                    @click="confirmReceipt(item)"
                  >
                    确认收货
                  </el-button>
                </div>
              </div>
            </div>
            <div v-if="redemptionTotal > REDEMPTION_PAGE_SIZE" class="points-pagination">
              <el-pagination
                background
                layout="prev, pager, next"
                :total="redemptionTotal"
                :page-size="REDEMPTION_PAGE_SIZE"
                :current-page="redemptionPage"
                @current-change="handleRedemptionPageChange"
              />
            </div>
          </template>
        </section>
      </template>
    </template>

    <el-dialog
      v-model="redeemDialogVisible"
      :title="redeemReward ? `兑换${rewardTypeLabel(redeemReward.rewardType)}` : '积分兑换'"
      width="520px"
      :close-on-click-modal="false"
      :close-on-press-escape="!redeemSubmitting"
      :show-close="!redeemSubmitting"
    >
      <template v-if="redeemReward">
        <div class="redeem-summary">
          <div>
            <strong>{{ redeemReward.name }}</strong>
            <p>{{ redeemReward.description || rewardTypeLabel(redeemReward.rewardType) }}</p>
          </div>
          <span class="redeem-cost">{{ redeemReward.pointsCost }} 积分</span>
        </div>

        <div v-if="redeemReward.rewardType === 'PRODUCT'" class="redeem-address-block">
          <div v-if="addresses.length > 0" class="redeem-saved-address">
            <label class="redeem-label">选择收货地址</label>
            <div class="redeem-saved-row">
              <el-select
                v-model="redeemForm.addressId"
                placeholder="选择已保存的收货地址"
                style="flex: 1"
                @change="handleRedeemAddressChange"
              >
                <el-option
                  v-for="address in addresses"
                  :key="address.id"
                  :label="`${address.receiverName} ${address.receiverPhone} ${address.receiverAddress}`"
                  :value="address.id"
                />
              </el-select>
              <el-button text type="primary" @click="useNewRedeemAddress">使用新地址</el-button>
            </div>
          </div>
          <div v-if="redeemForm.addressId === null" class="redeem-address-form">
            <label class="redeem-label">{{ addresses.length > 0 ? '填写新收货地址' : '收货信息' }}</label>
            <el-input
              v-model="redeemForm.receiverName"
              maxlength="50"
              placeholder="请输入收货人姓名"
              class="redeem-field"
            />
            <el-input
              v-model="redeemForm.receiverPhone"
              maxlength="20"
              placeholder="请输入手机号或联系电话（6-20 位）"
              class="redeem-field"
            />
            <el-input
              v-model="redeemForm.receiverAddress"
              type="textarea"
              :rows="2"
              maxlength="255"
              placeholder="请输入省市区及详细地址"
              resize="none"
            />
          </div>
        </div>

        <p class="redeem-balance-tip">
          当前可用 {{ overview?.balance ?? 0 }} 积分，兑换后剩余
          {{ Math.max(0, (overview?.balance ?? 0) - redeemReward.pointsCost) }} 积分
        </p>
        <p v-if="redeemReward.rewardType === 'COUPON'" class="redeem-balance-tip">
          兑换成功后优惠券会自动发放到「我的优惠券」，可前往查看。
        </p>
      </template>
      <template #footer>
        <el-button :disabled="redeemSubmitting" @click="redeemDialogVisible = false">取消</el-button>
        <el-button
          type="primary"
          :loading="redeemSubmitting"
          :disabled="redeemSubmitting || !redeemReward || (overview?.balance ?? 0) < redeemReward.pointsCost"
          @click="submitRedeem"
        >
          确认兑换
        </el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.points-view {
  display: flex;
  flex-direction: column;
  gap: 18px;
  min-width: 0;
}

.points-intro h2 {
  margin: 0 0 6px;
  color: #2c2320;
  font-size: 22px;
}

.points-intro p {
  margin: 0;
  color: #9a8f88;
  font-size: 13px;
  line-height: 1.6;
}

.points-loading {
  display: flex;
  flex-direction: column;
  gap: 18px;
}

.points-loading-card {
  padding: 22px;
}

.points-stat-grid {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 14px;
}

.points-stat-card {
  display: flex;
  flex-direction: column;
  gap: 6px;
  padding: 18px 20px;
  min-width: 0;
}

.points-stat-card.primary {
  border: 1px solid #ffd9c2;
  background:
    radial-gradient(circle at 86% 18%, rgba(255, 224, 188, 0.6), transparent 40%),
    linear-gradient(135deg, #fff8f2, #fff1e6);
}

.stat-label {
  color: #8a7f78;
  font-size: 13px;
  font-weight: 600;
}

.stat-value {
  color: #e24a17;
  font-size: 32px;
  font-weight: 800;
  line-height: 1.1;
}

.stat-label + .stat-value {
  letter-spacing: 0.3px;
}

.points-stat-card:not(.primary) .stat-value {
  color: #2c2320;
  font-size: 26px;
}

.points-stat-card small {
  color: #a39891;
  font-size: 11.5px;
  line-height: 1.5;
}

.points-action-grid {
  display: grid;
  grid-template-columns: minmax(0, 1.35fr) minmax(0, 1fr);
  gap: 16px;
  align-items: stretch;
}

.points-card {
  display: flex;
  flex-direction: column;
  gap: 14px;
  padding: 18px 20px;
  min-width: 0;
}

.points-card-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
}

.points-card-head h3 {
  margin: 0 0 4px;
  color: #2c2320;
  font-size: 17px;
}

.points-card-head p {
  margin: 0;
  color: #9a8f88;
  font-size: 12px;
  line-height: 1.55;
}

.points-chip {
  flex: 0 0 auto;
  padding: 3px 9px;
  border-radius: 999px;
  background: #fff0e7;
  color: #d9531e;
  font-size: 11.5px;
  font-weight: 700;
  white-space: nowrap;
}

.checkin-days {
  display: grid;
  grid-template-columns: repeat(7, minmax(0, 1fr));
  gap: 8px;
}

.checkin-day {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 3px;
  padding: 10px 2px;
  border: 1px solid #f0e2d8;
  border-radius: 12px;
  background: #fffaf7;
  color: #8a7f78;
  min-width: 0;
}

.checkin-day-label {
  font-size: 10.5px;
  color: #a39891;
  white-space: nowrap;
}

.checkin-day strong {
  color: #c48b74;
  font-size: 14px;
  font-weight: 800;
}

.checkin-day small {
  font-size: 10px;
  color: #b3a8a0;
  white-space: nowrap;
}

.checkin-day.done {
  border-color: #ffd3bb;
  background: #fff2e8;
}

.checkin-day.done strong {
  color: #e24a17;
}

.checkin-day.current {
  border-color: #f4511e;
  box-shadow: inset 0 0 0 1px #f4511e;
}

.checkin-day.available {
  background: #fff6f0;
}

.checkin-day.available small {
  color: #d9531e;
  font-weight: 700;
}

.points-card-foot {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 10px;
  margin-top: auto;
}

.points-hint {
  color: #9a8f88;
  font-size: 12px;
  line-height: 1.5;
}

.wheel-stage {
  position: relative;
  width: 196px;
  height: 196px;
  margin: 4px auto 0;
  flex: 0 0 auto;
}

.wheel-pointer {
  position: absolute;
  top: -2px;
  left: 50%;
  z-index: 4;
  width: 0;
  height: 0;
  border-left: 9px solid transparent;
  border-right: 9px solid transparent;
  border-top: 18px solid #e53935;
  transform: translateX(-50%);
  filter: drop-shadow(0 2px 2px rgba(0, 0, 0, 0.12));
}

.wheel-disc {
  position: absolute;
  inset: 8px;
  border-radius: 50%;
  border: 4px solid #fff;
  box-shadow:
    0 10px 24px rgba(228, 90, 38, 0.22),
    inset 0 0 0 2px #ffcfae;
  transition: transform 1.25s cubic-bezier(0.18, 0.82, 0.22, 1);
  will-change: transform;
}

.wheel-prize {
  position: absolute;
  display: inline-grid;
  place-items: center;
  width: 30px;
  height: 30px;
  border-radius: 50%;
  background: #fff;
  color: #c2410c;
  font-size: 12px;
  font-weight: 800;
  transform: translate(-50%, -50%);
  box-shadow: 0 2px 5px rgba(180, 80, 30, 0.16);
  transition: background 0.25s ease, color 0.25s ease, box-shadow 0.25s ease;
}

.wheel-prize.highlight {
  background: #f4511e;
  color: #fff;
  box-shadow: 0 0 0 4px rgba(244, 81, 30, 0.22);
}

.wheel-center {
  position: absolute;
  top: 50%;
  left: 50%;
  z-index: 3;
  display: grid;
  place-items: center;
  width: 54px;
  height: 54px;
  border-radius: 50%;
  background: linear-gradient(135deg, #ff8a56, #f4511e);
  color: #fff;
  font-size: 12px;
  font-weight: 800;
  transform: translate(-50%, -50%);
  box-shadow: 0 4px 12px rgba(220, 70, 25, 0.35);
}

.points-ledger-card {
  padding: 18px 20px;
  min-width: 0;
}

.ledger-head {
  margin-bottom: 10px;
}

.ledger-skeleton {
  padding: 8px 2px;
}

.ledger-list {
  min-height: 120px;
  display: flex;
  flex-direction: column;
}

.ledger-empty {
  padding: 30px 0 24px;
  color: #9a8f88;
  font-size: 13px;
  text-align: center;
}

.ledger-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 14px;
  padding: 12px 2px;
  border-bottom: 1px solid #f5efeb;
}

.ledger-row:last-child {
  border-bottom: none;
}

.ledger-main {
  display: flex;
  flex-direction: column;
  gap: 4px;
  min-width: 0;
}

.ledger-type {
  align-self: flex-start;
  padding: 1px 7px;
  border-radius: 999px;
  background: #fff0e7;
  color: #d9531e;
  font-size: 10.5px;
  font-weight: 700;
}

.ledger-main strong {
  color: #3f332d;
  font-size: 13px;
  font-weight: 600;
  line-height: 1.5;
  word-break: break-word;
}

.ledger-side {
  flex: 0 0 auto;
  display: flex;
  flex-direction: column;
  align-items: flex-end;
  gap: 2px;
}

.ledger-change {
  color: #e24a17;
  font-size: 16px;
  font-weight: 800;
}

.ledger-change.minus {
  color: #6f645d;
}

.ledger-balance {
  color: #8a7f78;
  font-size: 11.5px;
}

.ledger-side small {
  color: #b3a8a0;
  font-size: 11px;
}

.points-pagination {
  display: flex;
  justify-content: flex-end;
  padding-top: 12px;
  border-top: 1px solid #f5efeb;
}

.points-tabs {
  display: inline-flex;
  gap: 6px;
  align-self: flex-start;
  padding: 4px;
  border: 1px solid #f4e4d8;
  border-radius: 999px;
  background: #fffaf7;
}

.points-tab {
  padding: 7px 18px;
  border: none;
  border-radius: 999px;
  background: transparent;
  color: #8a7f78;
  font-family: inherit;
  font-size: 13px;
  font-weight: 600;
  cursor: pointer;
  transition: all 0.16s ease;
}

.points-tab:hover {
  color: #d9531e;
}

.points-tab.active {
  background: linear-gradient(135deg, #ff7a2f, #f4511e);
  color: #fff;
  box-shadow: 0 4px 10px rgba(230, 80, 30, 0.24);
}

.exchange-block {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.exchange-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
}

.exchange-head h3 {
  margin: 0 0 4px;
  color: #2c2320;
  font-size: 17px;
}

.exchange-head p {
  margin: 0;
  color: #9a8f88;
  font-size: 12px;
  line-height: 1.55;
}

.reward-grid {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 16px;
}

.reward-card {
  display: flex;
  flex-direction: column;
  gap: 12px;
  padding: 14px;
  min-width: 0;
}

.reward-card.soldout,
.reward-card.reached {
  background: #fffdfb;
}

.reward-card.soldout .reward-media,
.reward-card.reached .reward-media {
  opacity: 0.72;
}

.reward-skeleton {
  display: block;
  min-height: 280px;
}

.reward-media {
  position: relative;
  display: grid;
  place-items: center;
  width: 100%;
  height: 146px;
  border-radius: 12px;
  overflow: hidden;
  background: #fff5ee;
}

.reward-media img {
  width: 100%;
  height: 100%;
  object-fit: cover;
  display: block;
}

.reward-media.coupon-media {
  background:
    radial-gradient(circle at 82% 18%, rgba(255, 255, 255, 0.35), transparent 36%),
    linear-gradient(135deg, #ff8a56, #f4511e);
}

.reward-ticket {
  font-size: 46px;
  filter: drop-shadow(0 4px 6px rgba(140, 50, 10, 0.22));
}

.reward-placeholder {
  font-size: 42px;
}

.reward-body {
  display: flex;
  flex-direction: column;
  gap: 7px;
  flex: 1;
  min-width: 0;
}

.reward-type {
  align-self: flex-start;
  padding: 1px 7px;
  border-radius: 999px;
  background: #fff0e7;
  color: #d9531e;
  font-size: 10.5px;
  font-weight: 700;
}

.reward-body h4 {
  margin: 0;
  color: #2c2320;
  font-size: 15px;
  line-height: 1.4;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.reward-desc {
  margin: 0;
  min-height: 34px;
  color: #9a8f88;
  font-size: 12px;
  line-height: 1.5;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}

.reward-foot {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  flex-wrap: wrap;
  margin-top: 2px;
}

.reward-cost {
  color: #d9531e;
  font-size: 12px;
}

.reward-cost strong {
  font-size: 20px;
  font-weight: 800;
}

.reward-limit {
  color: #a39891;
  font-size: 11px;
}

.reward-btn {
  width: 100%;
  margin-top: auto;
}

.reward-card.soldout .reward-btn,
.reward-card.reached .reward-btn {
  opacity: 0.75;
}

.redemption-card {
  margin-top: 0;
}

.redemption-list {
  min-height: 100px;
  display: flex;
  flex-direction: column;
}

.redemption-row {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 14px;
  padding: 13px 2px;
  border-bottom: 1px solid #f5efeb;
}

.redemption-row:last-child {
  border-bottom: none;
}

.redemption-main {
  display: flex;
  flex-direction: column;
  gap: 4px;
  min-width: 0;
}

.redemption-title-row {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px;
}

.redemption-title-row strong {
  color: #3f332d;
  font-size: 13px;
  font-weight: 600;
}

.redemption-status {
  padding: 1px 7px;
  border-radius: 999px;
  background: #f5f0ec;
  color: #8a7f78;
  font-size: 10.5px;
  font-weight: 700;
}

.redemption-status.status-completed {
  background: #eef8f1;
  color: #2e8b57;
}

.redemption-status.status-pending_shipment {
  background: #fff4e5;
  color: #c1693c;
}

.redemption-status.status-shipped {
  background: #eef4ff;
  color: #3f6fd8;
}

.redemption-time {
  color: #b3a8a0;
  font-size: 11px;
}

.redemption-address {
  color: #7c716a;
  font-size: 12px;
  line-height: 1.5;
  word-break: break-word;
}

.redemption-cost {
  flex: 0 0 auto;
  color: #e24a17;
  font-size: 14px;
  font-weight: 800;
}

.redemption-side {
  flex: 0 0 auto;
  display: flex;
  flex-direction: column;
  align-items: flex-end;
  gap: 6px;
}

.redemption-status.status-received {
  background: #eef8f1;
  color: #2e8b57;
}

.redeem-summary {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 14px;
  padding: 12px 14px;
  border-radius: 12px;
  background: #fff8f3;
  border: 1px solid #f4e4d8;
}

.redeem-summary strong {
  display: block;
  color: #2c2320;
  font-size: 14px;
  line-height: 1.5;
}

.redeem-summary p {
  margin: 4px 0 0;
  color: #9a8f88;
  font-size: 12px;
  line-height: 1.5;
}

.redeem-cost {
  flex: 0 0 auto;
  color: #e24a17;
  font-size: 17px;
  font-weight: 800;
  white-space: nowrap;
}

.redeem-address-block {
  margin-top: 14px;
}

.redeem-label {
  display: block;
  margin-bottom: 6px;
  color: #6f645d;
  font-size: 12px;
  font-weight: 600;
}

.redeem-saved-row {
  display: flex;
  align-items: center;
  gap: 8px;
}

.redeem-address-form {
  display: flex;
  flex-direction: column;
  gap: 8px;
  margin-top: 10px;
}

.redeem-field {
  width: 100%;
}

.redeem-balance-tip {
  margin: 12px 0 0;
  color: #9a8f88;
  font-size: 12px;
  line-height: 1.6;
}

@media (max-width: 1100px) {
  .reward-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}

@media (max-width: 900px) {
  .points-action-grid {
    grid-template-columns: 1fr;
  }
}

@media (max-width: 700px) {
  .points-stat-grid,
  .reward-grid {
    grid-template-columns: 1fr;
  }

  .checkin-days {
    grid-template-columns: repeat(4, minmax(0, 1fr));
  }
}
</style>
