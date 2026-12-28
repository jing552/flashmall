<script setup lang="ts">
import { computed, nextTick, onMounted, reactive, ref } from 'vue'
import { ElMessage, type FormInstance } from 'element-plus'
import { adminListProductsApi } from '../../api/admin'
import { adminListCouponsApi } from '../../api/coupon'
import {
  adminAdjustPointsApi,
  adminCreatePointsRewardApi,
  adminGetPointsRulesApi,
  adminListPointsRedemptionsApi,
  adminListPointsRewardsApi,
  adminShipPointsRedemptionApi,
  adminUpdatePointsRewardApi,
  adminUpdatePointsRewardStatusApi,
  adminUpdatePointsRulesApi,
  type PointsRewardSavePayload,
} from '../../api/points'
import { getErrorMessage } from '../../api/http'
import { confirmDialog } from '../../utils/dialog'
import { formatDateTime } from '../../utils/format'
import type { AdminPointsRedemptionView, AdminPointsRewardView } from '../../types'

const PAGE_SIZE = 10
type AdminTab = 'rewards' | 'redemptions' | 'rules' | 'adjust'
const activeTab = ref<AdminTab>('rewards')

function shortTime(value?: string): string {
  return value ? formatDateTime(value).slice(0, 16) : '—'
}

function rewardTypeLabel(type: string): string {
  return type === 'COUPON' ? '优惠券' : '实物奖励'
}

function rewardLimitLabel(row: AdminPointsRewardView): string {
  if (row.limitPeriod === 'NONE') return '不限次数'
  const period = row.limitPeriod === 'WEEKLY' ? '每周' : '每日'
  return `${period} ${row.perUserLimit} 次`
}

function redemptionStatusLabel(status: string): string {
  if (status === 'COMPLETED') return '已发放'
  if (status === 'PENDING_SHIPMENT') return '待发货'
  if (status === 'SHIPPED') return '已发货'
  if (status === 'RECEIVED') return '已完成'
  return status
}

// ---------- 兑换奖励 ----------
const rewardFilters = reactive({
  status: '',
  rewardType: '',
  keyword: '',
})
const rewardApplied = reactive({
  status: '',
  rewardType: '',
  keyword: '',
})
const rewards = ref<AdminPointsRewardView[]>([])
const rewardTotal = ref(0)
const rewardPage = ref(1)
const rewardsLoading = ref(false)
const rewardsLoaded = ref(false)
const rewardError = ref('')
const rewardStatusBusyId = ref<number | null>(null)
let rewardRequestSeq = 0

async function loadRewards() {
  const seq = ++rewardRequestSeq
  if (rewards.value.length === 0) rewardsLoaded.value = false
  rewardsLoading.value = true
  rewardError.value = ''
  try {
    const result = await adminListPointsRewardsApi({
      page: rewardPage.value,
      size: PAGE_SIZE,
      ...(rewardApplied.status ? { status: rewardApplied.status } : {}),
      ...(rewardApplied.rewardType ? { rewardType: rewardApplied.rewardType } : {}),
      ...(rewardApplied.keyword ? { keyword: rewardApplied.keyword } : {}),
    })
    if (seq !== rewardRequestSeq) return
    rewards.value = result.records
    rewardTotal.value = result.total
    rewardsLoaded.value = true
    if (result.records.length === 0 && result.total > 0 && rewardPage.value > 1) {
      rewardPage.value = Math.max(1, Math.ceil(result.total / PAGE_SIZE))
      void loadRewards()
    }
  } catch (error) {
    if (seq !== rewardRequestSeq) return
    rewards.value = []
    rewardTotal.value = 0
    rewardsLoaded.value = true
    rewardError.value = getErrorMessage(error, '兑换奖励加载失败，请稍后重试')
  } finally {
    if (seq === rewardRequestSeq) rewardsLoading.value = false
  }
}

function searchRewards() {
  rewardApplied.status = rewardFilters.status
  rewardApplied.rewardType = rewardFilters.rewardType
  rewardApplied.keyword = rewardFilters.keyword.trim()
  rewardPage.value = 1
  void loadRewards()
}

function resetRewards() {
  rewardFilters.status = ''
  rewardFilters.rewardType = ''
  rewardFilters.keyword = ''
  rewardApplied.status = ''
  rewardApplied.rewardType = ''
  rewardApplied.keyword = ''
  rewardPage.value = 1
  void loadRewards()
}

function changeRewardPage(nextPage: number) {
  rewardPage.value = nextPage
  void loadRewards()
}

const rewardDialogVisible = ref(false)
const rewardDialogMode = ref<'create' | 'edit'>('create')
const editingRewardId = ref<number | null>(null)
const editingRewardExchanged = ref(0)
const rewardSaving = ref(false)
const rewardFormRef = ref<FormInstance>()
const rewardForm = reactive<{
  name: string
  rewardType: 'COUPON' | 'PRODUCT'
  targetId: number | undefined
  description: string
  pointsCost: number
  stock: number
  perUserLimit: number
  limitPeriod: 'NONE' | 'DAILY' | 'WEEKLY'
  sortOrder: number
}>({
  name: '',
  rewardType: 'COUPON',
  targetId: undefined,
  description: '',
  pointsCost: 100,
  stock: 10,
  perUserLimit: 1,
  limitPeriod: 'DAILY',
  sortOrder: 0,
})
type TargetOption = { id: number; name: string; description?: string }
const targetOptions = ref<TargetOption[]>([])
const targetLoading = ref(false)
let targetSeq = 0
const targetLocked = computed(() => rewardDialogMode.value === 'edit' && editingRewardExchanged.value > 0)

async function loadTargetOptions(keyword = '') {
  const type = rewardForm.rewardType
  const seq = ++targetSeq
  targetLoading.value = true
  const selected = targetOptions.value.find((item) => item.id === rewardForm.targetId)
  try {
    const trimmed = keyword.trim()
    let options: TargetOption[] = []
    if (type === 'COUPON') {
      const result = await adminListCouponsApi({
        page: 1,
        size: 50,
        ...(trimmed ? { keyword: trimmed } : {}),
      })
      options = result.records.map((item) => ({
        id: item.id,
        name: item.name,
        description: item.description || '',
      }))
    } else {
      const result = await adminListProductsApi({
        page: 1,
        size: 50,
        ...(trimmed ? { keyword: trimmed } : {}),
      })
      options = result.records.map((item) => ({
        id: item.id,
        name: item.name,
        description: item.description || '',
      }))
    }
    if (seq !== targetSeq) return
    targetOptions.value =
      selected && !options.some((item) => item.id === selected.id) ? [selected, ...options] : options
  } catch {
    // 保留已加载选项
  } finally {
    if (seq === targetSeq) targetLoading.value = false
  }
}

function handleRewardTypeChange() {
  rewardForm.targetId = undefined
  targetOptions.value = []
  void loadTargetOptions('')
}

function handleTargetChange(targetId: number) {
  const target = targetOptions.value.find((item) => item.id === targetId)
  if (!target) return
  if (!rewardForm.name.trim()) rewardForm.name = target.name
  if (!rewardForm.description.trim() && target.description) {
    rewardForm.description = target.description.slice(0, 255)
  }
}

function openCreateReward() {
  rewardDialogMode.value = 'create'
  editingRewardId.value = null
  editingRewardExchanged.value = 0
  Object.assign(rewardForm, {
    name: '',
    rewardType: 'COUPON',
    targetId: undefined,
    description: '',
    pointsCost: 100,
    stock: 10,
    perUserLimit: 1,
    limitPeriod: 'DAILY',
    sortOrder: 0,
  })
  targetOptions.value = []
  rewardDialogVisible.value = true
  nextTick(() => rewardFormRef.value?.clearValidate())
  void loadTargetOptions('')
}

function openEditReward(reward: AdminPointsRewardView) {
  rewardDialogMode.value = 'edit'
  editingRewardId.value = reward.id
  editingRewardExchanged.value = reward.exchangedCount
  const type: 'COUPON' | 'PRODUCT' = reward.rewardType === 'PRODUCT' ? 'PRODUCT' : 'COUPON'
  const targetId = type === 'COUPON' ? reward.couponId : reward.productId
  Object.assign(rewardForm, {
    name: reward.name,
    rewardType: type,
    targetId,
    description: reward.description,
    pointsCost: reward.pointsCost,
    stock: reward.stock,
    perUserLimit: reward.perUserLimit,
    limitPeriod: reward.limitPeriod === 'NONE' || reward.limitPeriod === 'WEEKLY'
      ? reward.limitPeriod : 'DAILY',
    sortOrder: reward.sortOrder,
  })
  targetOptions.value =
    targetId !== undefined && targetId !== null
      ? [{ id: targetId, name: reward.targetName || '当前目标' }]
      : []
  rewardDialogVisible.value = true
  nextTick(() => rewardFormRef.value?.clearValidate())
  void loadTargetOptions('')
}

async function submitReward() {
  if (rewardSaving.value) return
  if (!rewardForm.name.trim()) {
    ElMessage.warning('请填写奖励名称')
    return
  }
  if (!rewardForm.targetId) {
    ElMessage.warning(rewardForm.rewardType === 'COUPON' ? '请选择兑换的优惠券' : '请选择兑换的商品')
    return
  }
  if (!rewardForm.pointsCost || rewardForm.pointsCost < 1) {
    ElMessage.warning('请填写大于 0 的所需积分')
    return
  }
  const payload: PointsRewardSavePayload = {
    name: rewardForm.name.trim(),
    rewardType: rewardForm.rewardType,
    couponId: rewardForm.rewardType === 'COUPON' ? Number(rewardForm.targetId) : null,
    productId: rewardForm.rewardType === 'PRODUCT' ? Number(rewardForm.targetId) : null,
    description: rewardForm.description.trim(),
    pointsCost: Number(rewardForm.pointsCost),
    stock: Number(rewardForm.stock),
    perUserLimit: Number(rewardForm.perUserLimit),
    limitPeriod: rewardForm.limitPeriod,
    sortOrder: Number(rewardForm.sortOrder),
  }
  rewardSaving.value = true
  try {
    if (rewardDialogMode.value === 'create') {
      await adminCreatePointsRewardApi(payload)
      ElMessage.success('兑换奖励已创建')
      rewardPage.value = 1
    } else {
      if (editingRewardId.value === null) return
      await adminUpdatePointsRewardApi(editingRewardId.value, payload)
      ElMessage.success('兑换奖励已更新')
    }
    rewardDialogVisible.value = false
    await loadRewards()
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '保存失败，请稍后重试'))
  } finally {
    rewardSaving.value = false
  }
}

async function toggleRewardStatus(reward: AdminPointsRewardView) {
  if (rewardStatusBusyId.value !== null) return
  const nextStatus = reward.status === 'ENABLED' ? 'DISABLED' : 'ENABLED'
  const ok = await confirmDialog(
    nextStatus === 'DISABLED'
      ? `确定停用「${reward.name}」吗？停用后买家暂时无法兑换。`
      : `确定启用「${reward.name}」吗？启用后将重新出现在积分兑换中。`,
    nextStatus === 'DISABLED' ? '停用奖励' : '启用奖励',
    'warning',
  )
  if (!ok) return
  rewardStatusBusyId.value = reward.id
  try {
    await adminUpdatePointsRewardStatusApi(reward.id, nextStatus)
    ElMessage.success(nextStatus === 'ENABLED' ? '兑换奖励已启用' : '兑换奖励已停用')
    await loadRewards()
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '修改状态失败，请稍后重试'))
  } finally {
    rewardStatusBusyId.value = null
  }
}

// ---------- 兑换记录 ----------
const redemptionFilters = reactive({ status: '', keyword: '' })
const redemptionApplied = reactive({ status: '', keyword: '' })
const redemptions = ref<AdminPointsRedemptionView[]>([])
const redemptionTotal = ref(0)
const redemptionPage = ref(1)
const redemptionsLoading = ref(false)
const redemptionsLoaded = ref(false)
const redemptionError = ref('')
const shippingId = ref<number | null>(null)
let redemptionRequestSeq = 0

async function loadRedemptions() {
  const seq = ++redemptionRequestSeq
  if (redemptions.value.length === 0) redemptionsLoaded.value = false
  redemptionsLoading.value = true
  redemptionError.value = ''
  try {
    const result = await adminListPointsRedemptionsApi({
      page: redemptionPage.value,
      size: PAGE_SIZE,
      ...(redemptionApplied.status ? { status: redemptionApplied.status } : {}),
      ...(redemptionApplied.keyword ? { keyword: redemptionApplied.keyword } : {}),
    })
    if (seq !== redemptionRequestSeq) return
    redemptions.value = result.records
    redemptionTotal.value = result.total
    redemptionsLoaded.value = true
    if (result.records.length === 0 && result.total > 0 && redemptionPage.value > 1) {
      redemptionPage.value = Math.max(1, Math.ceil(result.total / PAGE_SIZE))
      void loadRedemptions()
    }
  } catch (error) {
    if (seq !== redemptionRequestSeq) return
    redemptions.value = []
    redemptionTotal.value = 0
    redemptionsLoaded.value = true
    redemptionError.value = getErrorMessage(error, '兑换记录加载失败，请稍后重试')
  } finally {
    if (seq === redemptionRequestSeq) redemptionsLoading.value = false
  }
}

function searchRedemptions() {
  redemptionApplied.status = redemptionFilters.status
  redemptionApplied.keyword = redemptionFilters.keyword.trim()
  redemptionPage.value = 1
  void loadRedemptions()
}

function resetRedemptions() {
  redemptionFilters.status = ''
  redemptionFilters.keyword = ''
  redemptionApplied.status = ''
  redemptionApplied.keyword = ''
  redemptionPage.value = 1
  void loadRedemptions()
}

function changeRedemptionPage(nextPage: number) {
  redemptionPage.value = nextPage
  void loadRedemptions()
}

async function shipRedemption(item: AdminPointsRedemptionView) {
  if (shippingId.value !== null) return
  const ok = await confirmDialog(
    `确定为「${item.rewardName}」发货吗？收货人：${item.receiverName}，${item.receiverPhone}，${item.receiverAddress}`,
    '确认发货',
    'warning',
  )
  if (!ok) return
  shippingId.value = item.id
  try {
    await adminShipPointsRedemptionApi(item.id)
    ElMessage.success('已标记为发货')
    await loadRedemptions()
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '发货失败，请稍后重试'))
  } finally {
    shippingId.value = null
  }
}

// ---------- 积分规则 ----------
const rulesLoading = ref(false)
const rulesSaving = ref(false)
const rulesError = ref('')
const rulesForm = reactive({
  orderPointsPerYuan: 1,
  gameDailyLimit: 1,
  checkinRewardsText: '5,5,5,5,5,5,20',
  gameRewardsText: '1,2,3,4,5,6,8,10',
})

async function loadRules() {
  rulesLoading.value = true
  rulesError.value = ''
  try {
    const data = await adminGetPointsRulesApi()
    rulesForm.orderPointsPerYuan = data.orderPointsPerYuan
    rulesForm.gameDailyLimit = data.gameDailyLimit
    rulesForm.checkinRewardsText = data.checkinRewards.join(',')
    rulesForm.gameRewardsText = data.gameRewards.join(',')
  } catch (error) {
    rulesError.value = getErrorMessage(error, '积分规则加载失败，请稍后重试')
  } finally {
    rulesLoading.value = false
  }
}

function parseRewardList(text: string, label: string): number[] | null {
  const parts = text
    .split(/[,，\s]+/)
    .map((part) => part.trim())
    .filter(Boolean)
  if (parts.length === 0) {
    ElMessage.warning(`请填写${label}`)
    return null
  }
  const values: number[] = []
  for (const part of parts) {
    const value = Number(part)
    if (!Number.isInteger(value) || value <= 0) {
      ElMessage.warning(`${label}请填写正整数，用英文逗号分隔`)
      return null
    }
    values.push(value)
  }
  return values
}

async function saveRules() {
  if (rulesSaving.value) return
  const checkinRewards = parseRewardList(rulesForm.checkinRewardsText, '签到奖励')
  if (!checkinRewards) return
  const gameRewards = parseRewardList(rulesForm.gameRewardsText, '转盘奖池')
  if (!gameRewards) return
  if (checkinRewards.length > 14) {
    ElMessage.warning('签到奖励周期最多 14 天')
    return
  }
  if (gameRewards.length > 12) {
    ElMessage.warning('转盘奖池最多 12 个奖项')
    return
  }
  rulesSaving.value = true
  try {
    const data = await adminUpdatePointsRulesApi({
      orderPointsPerYuan: Number(rulesForm.orderPointsPerYuan),
      checkinRewards,
      gameRewards,
      gameDailyLimit: Number(rulesForm.gameDailyLimit),
    })
    rulesForm.orderPointsPerYuan = data.orderPointsPerYuan
    rulesForm.gameDailyLimit = data.gameDailyLimit
    rulesForm.checkinRewardsText = data.checkinRewards.join(',')
    rulesForm.gameRewardsText = data.gameRewards.join(',')
    ElMessage.success('积分规则已保存')
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '保存失败，请稍后重试'))
  } finally {
    rulesSaving.value = false
  }
}

// ---------- 积分调整 ----------
const adjustForm = reactive({
  username: '',
  points: 0,
  reason: '',
})
const adjustSaving = ref(false)
const adjustResult = ref('')

async function submitAdjust() {
  if (adjustSaving.value) return
  const username = adjustForm.username.trim()
  if (!username) {
    ElMessage.warning('请填写用户账号')
    return
  }
  if (!adjustForm.points) {
    ElMessage.warning('调整积分不能为 0，请填写正数或负数')
    return
  }
  if (!adjustForm.reason.trim()) {
    ElMessage.warning('请填写调整原因')
    return
  }
  adjustSaving.value = true
  try {
    const result = await adminAdjustPointsApi({
      username,
      points: Number(adjustForm.points),
      reason: adjustForm.reason.trim(),
    })
    adjustResult.value = `已为 ${result.username} 调整 ${result.changeAmount > 0 ? '+' : ''}${result.changeAmount} 积分，当前余额 ${result.balance} 积分`
    ElMessage.success('积分调整成功')
    adjustForm.points = 0
    adjustForm.reason = ''
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '调整失败，请稍后重试'))
  } finally {
    adjustSaving.value = false
  }
}

function switchTab(tab: AdminTab) {
  activeTab.value = tab
  if (tab === 'rewards' && !rewardsLoaded.value) void loadRewards()
  if (tab === 'redemptions') void loadRedemptions()
  if (tab === 'rules') void loadRules()
}

onMounted(() => {
  void loadRewards()
})
</script>

<template>
  <div class="admin-page">
    <div class="admin-page-head">
      <div>
        <h2>积分管理</h2>
        <p>维护积分兑换奖励、处理实物兑换发货、配置积分规则与手动调整用户积分</p>
      </div>
    </div>

    <div class="points-admin-tabs">
      <button
        type="button"
        class="points-admin-tab"
        :class="{ active: activeTab === 'rewards' }"
        @click="switchTab('rewards')"
      >
        兑换奖励
      </button>
      <button
        type="button"
        class="points-admin-tab"
        :class="{ active: activeTab === 'redemptions' }"
        @click="switchTab('redemptions')"
      >
        兑换记录
      </button>
      <button
        type="button"
        class="points-admin-tab"
        :class="{ active: activeTab === 'rules' }"
        @click="switchTab('rules')"
      >
        积分规则
      </button>
      <button
        type="button"
        class="points-admin-tab"
        :class="{ active: activeTab === 'adjust' }"
        @click="switchTab('adjust')"
      >
        积分调整
      </button>
    </div>

    <!-- 兑换奖励 -->
    <template v-if="activeTab === 'rewards'">
      <div class="fm-card admin-filter-card">
        <el-form :inline="true" class="filter-form" @submit.prevent>
          <el-form-item label="状态">
            <el-select v-model="rewardFilters.status" placeholder="全部状态" clearable style="width: 130px">
              <el-option label="启用中" value="ENABLED" />
              <el-option label="已停用" value="DISABLED" />
            </el-select>
          </el-form-item>
          <el-form-item label="奖励类型">
            <el-select v-model="rewardFilters.rewardType" placeholder="全部类型" clearable style="width: 130px">
              <el-option label="优惠券" value="COUPON" />
              <el-option label="实物奖励" value="PRODUCT" />
            </el-select>
          </el-form-item>
          <el-form-item label="关键字">
            <el-input
              v-model="rewardFilters.keyword"
              placeholder="奖励名称"
              clearable
              style="width: 180px"
              @keyup.enter="searchRewards"
            />
          </el-form-item>
          <el-form-item>
            <el-button type="primary" @click="searchRewards">查询</el-button>
            <el-button @click="resetRewards">重置</el-button>
            <el-button type="primary" plain @click="openCreateReward">+ 新建奖励</el-button>
          </el-form-item>
        </el-form>
      </div>

      <div v-if="rewardError" class="state-card error-state compact">
        <div class="state-icon">⚠️</div>
        <h3>兑换奖励加载失败</h3>
        <p>{{ rewardError }}</p>
        <el-button type="primary" round @click="loadRewards">重新加载</el-button>
      </div>
      <div v-else class="fm-card admin-table-card">
        <div v-if="rewardsLoading && !rewardsLoaded" class="table-loading">
          <el-skeleton animated :rows="6" />
        </div>
        <template v-else>
          <div class="table-scroll">
            <el-table v-loading="rewardsLoading" :data="rewards" empty-text="暂无兑换奖励，点击右上角新建" style="width: 100%">
              <el-table-column label="奖励" min-width="200">
                <template #default="{ row }">
                  <div class="reward-cell">
                    <strong>{{ row.name }}</strong>
                    <span class="reward-cell-desc">{{ row.description || '—' }}</span>
                  </div>
                </template>
              </el-table-column>
              <el-table-column label="类型 / 兑换目标" min-width="160">
                <template #default="{ row }">
                  <div class="reward-target">
                    <span class="type-pill">{{ rewardTypeLabel(row.rewardType) }}</span>
                    <span>{{ row.targetName || '—' }}</span>
                  </div>
                </template>
              </el-table-column>
              <el-table-column label="所需积分" width="100" align="center">
                <template #default="{ row }">
                  <strong class="cost-text">{{ row.pointsCost }}</strong>
                </template>
              </el-table-column>
              <el-table-column label="库存 / 已兑" width="120" align="center">
                <template #default="{ row }">
                  <span>{{ row.stock }} / {{ row.exchangedCount }}</span>
                </template>
              </el-table-column>
              <el-table-column label="限兑规则" width="120" align="center">
                <template #default="{ row }">
                  {{ rewardLimitLabel(row as AdminPointsRewardView) }}
                </template>
              </el-table-column>
              <el-table-column label="状态" width="90" align="center">
                <template #default="{ row }">
                  <span class="status-pill" :class="row.status === 'ENABLED' ? 'status-onsale' : 'status-offshelf'">
                    {{ row.status === 'ENABLED' ? '启用中' : '已停用' }}
                  </span>
                </template>
              </el-table-column>
              <el-table-column label="操作" width="150" fixed="right">
                <template #default="{ row }">
                  <div class="row-actions">
                    <el-button link type="primary" @click="openEditReward(row as AdminPointsRewardView)">编辑</el-button>
                    <el-button
                      link
                      :type="row.status === 'ENABLED' ? 'danger' : 'primary'"
                      :loading="rewardStatusBusyId === row.id"
                      :disabled="rewardStatusBusyId !== null"
                      @click="toggleRewardStatus(row as AdminPointsRewardView)"
                    >
                      {{ row.status === 'ENABLED' ? '停用' : '启用' }}
                    </el-button>
                  </div>
                </template>
              </el-table-column>
            </el-table>
          </div>
          <div v-if="rewardTotal > 0" class="admin-pagination">
            <span class="muted">共 {{ rewardTotal }} 个兑换奖励</span>
            <el-pagination
              background
              layout="prev, pager, next"
              :total="rewardTotal"
              :page-size="PAGE_SIZE"
              :current-page="rewardPage"
              @current-change="changeRewardPage"
            />
          </div>
        </template>
      </div>
    </template>

    <!-- 兑换记录 -->
    <template v-else-if="activeTab === 'redemptions'">
      <div class="fm-card admin-filter-card">
        <el-form :inline="true" class="filter-form" @submit.prevent>
          <el-form-item label="状态">
            <el-select v-model="redemptionFilters.status" placeholder="全部状态" clearable style="width: 130px">
              <el-option label="已发放" value="COMPLETED" />
              <el-option label="待发货" value="PENDING_SHIPMENT" />
              <el-option label="已发货" value="SHIPPED" />
              <el-option label="已完成" value="RECEIVED" />
            </el-select>
          </el-form-item>
          <el-form-item label="关键字">
            <el-input
              v-model="redemptionFilters.keyword"
              placeholder="奖励名称 / 收货人 / 电话"
              clearable
              style="width: 220px"
              @keyup.enter="searchRedemptions"
            />
          </el-form-item>
          <el-form-item>
            <el-button type="primary" @click="searchRedemptions">查询</el-button>
            <el-button @click="resetRedemptions">重置</el-button>
          </el-form-item>
        </el-form>
      </div>

      <div v-if="redemptionError" class="state-card error-state compact">
        <div class="state-icon">⚠️</div>
        <h3>兑换记录加载失败</h3>
        <p>{{ redemptionError }}</p>
        <el-button type="primary" round @click="loadRedemptions">重新加载</el-button>
      </div>
      <div v-else class="fm-card admin-table-card">
        <div v-if="redemptionsLoading && !redemptionsLoaded" class="table-loading">
          <el-skeleton animated :rows="6" />
        </div>
        <template v-else>
          <div class="table-scroll">
            <el-table v-loading="redemptionsLoading" :data="redemptions" empty-text="暂无兑换记录" style="width: 100%">
              <el-table-column label="用户" width="140">
                <template #default="{ row }">
                  <span>{{ row.username || `用户 ${row.userId}` }}</span>
                </template>
              </el-table-column>
              <el-table-column label="奖励" min-width="180">
                <template #default="{ row }">
                  <div class="reward-cell">
                    <strong>{{ row.rewardName }}</strong>
                    <span class="reward-cell-desc">{{ rewardTypeLabel(row.rewardType) }} · {{ row.pointsCost }} 积分</span>
                  </div>
                </template>
              </el-table-column>
              <el-table-column label="收货信息" min-width="200">
                <template #default="{ row }">
                  <span v-if="row.rewardType === 'PRODUCT' && row.receiverAddress">
                    {{ row.receiverName }} {{ row.receiverPhone }} · {{ row.receiverAddress }}
                  </span>
                  <span v-else class="muted">优惠券已自动发放</span>
                </template>
              </el-table-column>
              <el-table-column label="状态" width="100" align="center">
                <template #default="{ row }">
                  <span class="redemption-pill" :class="`pill-${row.status.toLowerCase()}`">
                    {{ redemptionStatusLabel(row.status) }}
                  </span>
                </template>
              </el-table-column>
              <el-table-column label="兑换 / 发货时间" width="170">
                <template #default="{ row }">
                  <div class="time-cell">
                    <span>{{ shortTime(row.createdAt) }}</span>
                    <span v-if="row.shippedAt">发货 {{ shortTime(row.shippedAt) }}</span>
                  </div>
                </template>
              </el-table-column>
              <el-table-column label="操作" width="100" fixed="right">
                <template #default="{ row }">
                  <el-button
                    v-if="row.status === 'PENDING_SHIPMENT'"
                    link
                    type="primary"
                    :loading="shippingId === row.id"
                    :disabled="shippingId !== null"
                    @click="shipRedemption(row as AdminPointsRedemptionView)"
                  >
                    发货
                  </el-button>
                  <span v-else class="muted">—</span>
                </template>
              </el-table-column>
            </el-table>
          </div>
          <div v-if="redemptionTotal > 0" class="admin-pagination">
            <span class="muted">共 {{ redemptionTotal }} 条兑换记录</span>
            <el-pagination
              background
              layout="prev, pager, next"
              :total="redemptionTotal"
              :page-size="PAGE_SIZE"
              :current-page="redemptionPage"
              @current-change="changeRedemptionPage"
            />
          </div>
        </template>
      </div>
    </template>

    <!-- 积分规则 -->
    <template v-else-if="activeTab === 'rules'">
      <div v-if="rulesError" class="state-card error-state compact">
        <div class="state-icon">⚠️</div>
        <h3>积分规则加载失败</h3>
        <p>{{ rulesError }}</p>
        <el-button type="primary" round @click="loadRules">重新加载</el-button>
      </div>
      <div v-else v-loading="rulesLoading" class="fm-card points-admin-form-card">
        <div class="form-card-head">
          <div>
            <h3>积分获取规则</h3>
            <p>保存后立即生效并覆盖环境变量默认值；签到与转盘奖励用英文逗号分隔填写正整数。</p>
          </div>
        </div>
        <el-form label-width="150px" @submit.prevent>
          <el-form-item label="每元获得积分">
            <el-input-number v-model="rulesForm.orderPointsPerYuan" :min="0" :max="1000" :precision="0" controls-position="right" style="width: 180px" />
            <span class="form-hint inline">购物支付按实付金额 × 该数值向下取整发放</span>
          </el-form-item>
          <el-form-item label="签到奖励周期">
            <el-input v-model="rulesForm.checkinRewardsText" style="width: 360px" placeholder="如 5,5,5,5,5,5,20" />
            <span class="form-hint inline">按连续签到天数循环发放，最多 14 天</span>
          </el-form-item>
          <el-form-item label="转盘积分奖池">
            <el-input v-model="rulesForm.gameRewardsText" style="width: 360px" placeholder="如 1,2,3,4,5,6,8,10" />
            <span class="form-hint inline">服务端从奖池等概率抽取，最多 12 个奖项</span>
          </el-form-item>
          <el-form-item label="每日抽奖次数">
            <el-input-number v-model="rulesForm.gameDailyLimit" :min="1" :max="100" :precision="0" controls-position="right" style="width: 180px" />
            <span class="form-hint inline">每个用户每天可抽奖次数</span>
          </el-form-item>
          <el-form-item>
            <el-button type="primary" :loading="rulesSaving" @click="saveRules">保存规则</el-button>
            <el-button @click="loadRules">恢复当前配置</el-button>
          </el-form-item>
        </el-form>
      </div>
    </template>

    <!-- 积分调整 -->
    <template v-else>
      <div class="fm-card points-admin-form-card">
        <div class="form-card-head">
          <div>
            <h3>管理员手动调整积分</h3>
            <p>正数为增加积分，负数为扣减积分，调整会写入用户积分流水，原因必填。</p>
          </div>
        </div>
        <el-form label-width="110px" @submit.prevent>
          <el-form-item label="用户账号">
            <el-input v-model="adjustForm.username" maxlength="30" placeholder="请输入用户账号" style="width: 280px" />
          </el-form-item>
          <el-form-item label="调整积分">
            <el-input-number v-model="adjustForm.points" :min="-1000000" :max="1000000" :precision="0" controls-position="right" style="width: 180px" />
            <span class="form-hint inline">不能为 0，扣减时余额不足会失败</span>
          </el-form-item>
          <el-form-item label="调整原因">
            <el-input v-model="adjustForm.reason" maxlength="100" placeholder="如 活动补发 / 纠正发放" style="width: 360px" />
          </el-form-item>
          <el-form-item>
            <el-button type="primary" :loading="adjustSaving" @click="submitAdjust">确认调整</el-button>
          </el-form-item>
          <p v-if="adjustResult" class="adjust-result">{{ adjustResult }}</p>
        </el-form>
      </div>
    </template>

    <el-dialog
      v-model="rewardDialogVisible"
      :title="rewardDialogMode === 'create' ? '新建兑换奖励' : '编辑兑换奖励'"
      width="600px"
      :close-on-click-modal="false"
      :show-close="!rewardSaving"
    >
      <el-form ref="rewardFormRef" :model="rewardForm" label-width="108px" @submit.prevent>
        <el-form-item label="奖励类型" required>
          <el-select
            v-model="rewardForm.rewardType"
            style="width: 200px"
            :disabled="targetLocked"
            @change="handleRewardTypeChange"
          >
            <el-option label="优惠券" value="COUPON" />
            <el-option label="实物奖励" value="PRODUCT" />
          </el-select>
          <span v-if="targetLocked" class="form-hint inline">已有兑换记录，兑换目标已锁定</span>
        </el-form-item>
        <el-form-item :label="rewardForm.rewardType === 'COUPON' ? '兑换优惠券' : '兑换商品'" required>
          <el-select
            v-model="rewardForm.targetId"
            filterable
            remote
            reserve-keyword
            :remote-method="loadTargetOptions"
            :loading="targetLoading"
            :disabled="targetLocked"
            :placeholder="rewardForm.rewardType === 'COUPON' ? '搜索并选择优惠券' : '搜索并选择商品'"
            style="width: 380px"
            @change="handleTargetChange"
          >
            <el-option v-for="item in targetOptions" :key="item.id" :label="item.name" :value="item.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="奖励名称" required>
          <el-input v-model="rewardForm.name" maxlength="100" show-word-limit placeholder="如 满减券 / 精选奖品" style="width: 380px" />
        </el-form-item>
        <el-form-item label="所需积分" required>
          <el-input-number v-model="rewardForm.pointsCost" :min="1" :max="1000000" :precision="0" controls-position="right" style="width: 180px" />
        </el-form-item>
        <el-form-item label="兑换库存" required>
          <el-input-number v-model="rewardForm.stock" :min="0" :max="1000000" :precision="0" controls-position="right" style="width: 180px" />
          <span class="form-hint inline">剩余可兑换数量</span>
        </el-form-item>
        <el-form-item label="兑换频率" required>
          <el-select v-model="rewardForm.limitPeriod" style="width: 180px">
            <el-option label="不限制" value="NONE" />
            <el-option label="每日一次/多次" value="DAILY" />
            <el-option label="每周一次/多次" value="WEEKLY" />
          </el-select>
          <span class="form-hint inline">
            {{ rewardForm.limitPeriod === 'NONE' ? '不限制每用户兑换次数' : '按自然日/自然周重置额度' }}
          </span>
        </el-form-item>
        <el-form-item label="周期兑换次数" required>
          <el-input-number
            v-model="rewardForm.perUserLimit"
            :min="1"
            :max="100"
            :precision="0"
            :disabled="rewardForm.limitPeriod === 'NONE'"
            controls-position="right"
            style="width: 180px"
          />
          <span class="form-hint inline">每个周期内每用户最多兑换次数</span>
        </el-form-item>
        <el-form-item label="排序值">
          <el-input-number v-model="rewardForm.sortOrder" :min="0" :max="9999" :precision="0" controls-position="right" style="width: 180px" />
          <span class="form-hint inline">数值越小越靠前</span>
        </el-form-item>
        <el-form-item label="奖励说明">
          <el-input
            v-model="rewardForm.description"
            type="textarea"
            :rows="3"
            maxlength="255"
            show-word-limit
            placeholder="选填，展示在积分兑换奖励卡片上"
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button :disabled="rewardSaving" @click="rewardDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="rewardSaving" @click="submitReward">
          {{ rewardDialogMode === 'create' ? '创建奖励' : '保存修改' }}
        </el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.points-admin-tabs {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.points-admin-tab {
  padding: 8px 18px;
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

.points-admin-tab:hover {
  border-color: #f6a37f;
  color: #d9531e;
}

.points-admin-tab.active {
  border-color: #f4511e;
  background: #fff4ee;
  color: #d9531e;
  box-shadow: inset 0 0 0 1px #f4511e;
}

.reward-cell {
  display: flex;
  flex-direction: column;
  gap: 3px;
}

.reward-cell strong {
  color: #2c2320;
  font-size: 13.5px;
}

.reward-cell-desc {
  color: #9a8f88;
  font-size: 11.5px;
  line-height: 1.5;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.reward-target {
  display: flex;
  align-items: center;
  gap: 6px;
  flex-wrap: wrap;
  color: #5c4a40;
  font-size: 12.5px;
}

.type-pill,
.redemption-pill {
  display: inline-flex;
  padding: 1px 7px;
  border-radius: 999px;
  font-size: 10.5px;
  font-weight: 700;
  background: #fff0e7;
  color: #d9531e;
}

.redemption-pill.pill-completed {
  background: #eef8f1;
  color: #2e8b57;
}

.redemption-pill.pill-pending_shipment {
  background: #fff4e5;
  color: #c1693c;
}

.redemption-pill.pill-shipped {
  background: #eef4ff;
  color: #3f6fd8;
}

.redemption-pill.pill-received {
  background: #eef8f1;
  color: #2e8b57;
}

.cost-text {
  color: #e24a17;
  font-weight: 700;
}

.points-admin-form-card {
  padding: 22px 24px;
  max-width: 760px;
}

.form-card-head {
  margin-bottom: 18px;
}

.form-card-head h3 {
  margin: 0 0 4px;
  color: #2c2320;
  font-size: 17px;
}

.form-card-head p {
  margin: 0;
  color: #9a8f88;
  font-size: 12px;
  line-height: 1.6;
}

.adjust-result {
  margin: 4px 0 0 110px;
  padding: 10px 12px;
  border-radius: 10px;
  background: #fff5ef;
  color: #b84b1e;
  font-size: 13px;
  font-weight: 600;
}
</style>
