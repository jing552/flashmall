<script setup lang="ts">
import { nextTick, onMounted, reactive, ref } from 'vue'
import { ElMessage, type FormInstance, type FormRules } from 'element-plus'
import {
  adminApproveSellerApplicationApi,
  adminCreateSellerApi,
  adminListSellerApplicationsApi,
  adminListSellersApi,
  adminRejectSellerApplicationApi,
} from '../../api/admin'
import { getErrorMessage } from '../../api/http'
import { confirmDialog } from '../../utils/dialog'
import { formatDateTime } from '../../utils/format'
import type { SellerApplicationView, SellerView } from '../../types'

const PAGE_SIZE = 10
const activeTab = ref<'applications' | 'sellers'>('applications')

// ---------- 开店申请 ----------
const appStatus = ref('PENDING')
const appKeyword = ref('')
const appAppliedKeyword = ref('')
const applications = ref<SellerApplicationView[]>([])
const appTotal = ref(0)
const appPage = ref(1)
const appLoading = ref(false)
const appLoaded = ref(false)
const appError = ref('')
const appActingId = ref<number | null>(null)
let appSeq = 0

const applicationStatusOptions = [
  { value: 'PENDING', label: '待审核' },
  { value: 'APPROVED', label: '已通过' },
  { value: 'REJECTED', label: '已驳回' },
  { value: 'ALL', label: '全部' },
]

function asApplication(row: unknown): SellerApplicationView {
  return row as SellerApplicationView
}

function applicationStatusLabel(status: string): string {
  if (status === 'PENDING') return '待审核'
  if (status === 'APPROVED') return '已通过'
  if (status === 'REJECTED') return '已驳回'
  return status
}

function applicationStatusType(status: string): 'warning' | 'success' | 'danger' | 'info' {
  if (status === 'PENDING') return 'warning'
  if (status === 'APPROVED') return 'success'
  if (status === 'REJECTED') return 'danger'
  return 'info'
}

async function loadApplications() {
  const seq = ++appSeq
  if (applications.value.length === 0) appLoaded.value = false
  appLoading.value = true
  appError.value = ''
  try {
    const result = await adminListSellerApplicationsApi({
      page: appPage.value,
      size: PAGE_SIZE,
      ...(appStatus.value !== 'ALL' ? { status: appStatus.value } : {}),
      ...(appAppliedKeyword.value ? { keyword: appAppliedKeyword.value } : {}),
    })
    if (seq !== appSeq) return
    applications.value = result.records
    appTotal.value = result.total
    appLoaded.value = true
    if (result.records.length === 0 && result.total > 0 && appPage.value > 1) {
      appPage.value = Math.max(1, Math.ceil(result.total / PAGE_SIZE))
      void loadApplications()
    }
  } catch (error) {
    if (seq !== appSeq) return
    applications.value = []
    appTotal.value = 0
    appLoaded.value = true
    appError.value = getErrorMessage(error, '开店申请加载失败，请稍后重试')
  } finally {
    if (seq === appSeq) appLoading.value = false
  }
}

function handleAppSearch() {
  appAppliedKeyword.value = appKeyword.value.trim()
  appPage.value = 1
  void loadApplications()
}

function handleAppReset() {
  appKeyword.value = ''
  appAppliedKeyword.value = ''
  appPage.value = 1
  void loadApplications()
}

function handleAppStatusChange() {
  appPage.value = 1
  void loadApplications()
}

function handleAppPageChange(nextPage: number) {
  appPage.value = nextPage
  void loadApplications()
}

async function handleApprove(row: SellerApplicationView) {
  if (appActingId.value !== null) return
  const ok = await confirmDialog(
    `确认通过「${row.shopName}」的开店申请吗？通过后该账号将获得卖家资格，并可继续在商城购物。`,
    '通过开店申请',
    'success',
  )
  if (!ok) return
  appActingId.value = row.id
  try {
    await adminApproveSellerApplicationApi(row.id)
    ElMessage.success('开店申请已通过，卖家资格已开通')
    await Promise.all([loadApplications(), loadSellers()])
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '审核操作失败，请稍后重试'))
  } finally {
    appActingId.value = null
  }
}

const rejectVisible = ref(false)
const rejectSaving = ref(false)
const rejectingApplication = ref<SellerApplicationView | null>(null)
const rejectFormRef = ref<FormInstance>()
const rejectForm = reactive({ reviewRemark: '' })
const rejectRules: FormRules = {
  reviewRemark: [
    { required: true, whitespace: true, message: '请填写驳回原因', trigger: 'blur' },
    { max: 255, message: '驳回原因不能超过 255 个字符，请精简一下', trigger: 'blur' },
  ],
}

function openReject(row: SellerApplicationView) {
  rejectingApplication.value = row
  rejectForm.reviewRemark = ''
  rejectVisible.value = true
  void nextTick(() => rejectFormRef.value?.clearValidate())
}

async function submitReject() {
  if (rejectSaving.value || !rejectingApplication.value) return
  const valid = await rejectFormRef.value?.validate().catch(() => false)
  if (!valid) return
  rejectSaving.value = true
  try {
    await adminRejectSellerApplicationApi(rejectingApplication.value.id, rejectForm.reviewRemark.trim())
    ElMessage.success('已驳回开店申请')
    rejectVisible.value = false
    await loadApplications()
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '驳回操作失败，请稍后重试'))
  } finally {
    rejectSaving.value = false
  }
}

// ---------- 卖家列表 ----------
const keyword = ref('')
const appliedKeyword = ref('')
const sellers = ref<SellerView[]>([])
const total = ref(0)
const page = ref(1)
const loading = ref(false)
const loaded = ref(false)
const errorMessage = ref('')

let requestSeq = 0

async function loadSellers() {
  const seq = ++requestSeq
  if (sellers.value.length === 0) loaded.value = false
  loading.value = true
  errorMessage.value = ''
  try {
    const result = await adminListSellersApi({
      page: page.value,
      size: PAGE_SIZE,
      ...(appliedKeyword.value ? { keyword: appliedKeyword.value } : {}),
    })
    if (seq !== requestSeq) return
    sellers.value = result.records
    total.value = result.total
    loaded.value = true
    if (result.records.length === 0 && result.total > 0 && page.value > 1) {
      page.value = Math.max(1, Math.ceil(result.total / PAGE_SIZE))
      void loadSellers()
    }
  } catch (error) {
    if (seq !== requestSeq) return
    sellers.value = []
    total.value = 0
    loaded.value = true
    errorMessage.value = getErrorMessage(error, '卖家列表加载失败，请稍后重试')
  } finally {
    if (seq === requestSeq) loading.value = false
  }
}

onMounted(() => {
  void loadApplications()
  void loadSellers()
})

function handleSearch() {
  appliedKeyword.value = keyword.value.trim()
  page.value = 1
  void loadSellers()
}

function handleReset() {
  keyword.value = ''
  appliedKeyword.value = ''
  page.value = 1
  void loadSellers()
}

function handlePageChange(nextPage: number) {
  page.value = nextPage
  void loadSellers()
}

// ---------- 新建卖家 ----------
const dialogVisible = ref(false)
const saving = ref(false)
const formRef = ref<FormInstance>()
const form = reactive({
  username: '',
  password: '',
  nickname: '',
  shopName: '',
  description: '',
})

const rules: FormRules = {
  username: [
    { required: true, message: '请输入卖家登录用户名', trigger: 'blur' },
    {
      pattern: /^[A-Za-z0-9_]{3,30}$/,
      message: '用户名需为 3-30 位字母、数字或下划线',
      trigger: 'blur',
    },
  ],
  password: [
    { required: true, message: '请输入初始密码', trigger: 'blur' },
    { min: 6, max: 64, message: '密码长度需为 6-64 个字符', trigger: 'blur' },
  ],
  nickname: [{ max: 50, message: '昵称不能超过 50 个字符，请精简一下', trigger: 'blur' }],
  shopName: [
    { required: true, whitespace: true, message: '请输入店铺名称', trigger: 'blur' },
    { max: 50, message: '店铺名称不能超过 50 个字符，请精简一下', trigger: 'blur' },
  ],
  description: [{ max: 255, message: '店铺简介不能超过 255 个字符，请精简一下', trigger: 'blur' }],
}

function openCreate() {
  Object.assign(form, {
    username: '',
    password: '',
    nickname: '',
    shopName: '',
    description: '',
  })
  dialogVisible.value = true
  formRef.value?.clearValidate()
}

async function submitCreate() {
  if (saving.value) return
  const valid = await formRef.value?.validate().catch(() => false)
  if (!valid) return
  saving.value = true
  try {
    await adminCreateSellerApi({
      username: form.username.trim(),
      password: form.password,
      nickname: form.nickname.trim() || undefined,
      shopName: form.shopName.trim(),
      description: form.description.trim() || undefined,
    })
    ElMessage.success('卖家账号与店铺已创建，卖家可从统一登录入口登录')
    dialogVisible.value = false
    page.value = 1
    await loadSellers()
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '创建卖家失败，请稍后重试'))
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <div class="admin-page">
    <div class="admin-page-head">
      <div>
        <h2>卖家管理</h2>
        <p>买家可在个人中心提交开店申请，管理员审核通过后自动开通卖家后台；卖家账号同时保留商城购物能力</p>
      </div>
      <el-button type="primary" round @click="openCreate">+ 新建卖家</el-button>
    </div>

    <el-tabs v-model="activeTab" class="seller-manage-tabs">
      <el-tab-pane label="开店申请" name="applications">
        <div class="fm-card admin-filter-card">
          <el-form :inline="true" class="filter-form" @submit.prevent>
            <el-form-item label="申请状态">
              <el-radio-group v-model="appStatus" @change="handleAppStatusChange">
                <el-radio-button
                  v-for="option in applicationStatusOptions"
                  :key="option.value"
                  :value="option.value"
                >
                  {{ option.label }}
                </el-radio-button>
              </el-radio-group>
            </el-form-item>
            <el-form-item label="关键字">
              <el-input
                v-model="appKeyword"
                placeholder="申请人 / 店铺名称"
                clearable
                style="width: 200px"
                @keyup.enter="handleAppSearch"
              />
            </el-form-item>
            <el-form-item>
              <el-button type="primary" @click="handleAppSearch">查询</el-button>
              <el-button @click="handleAppReset">重置</el-button>
            </el-form-item>
          </el-form>
        </div>

        <div v-if="appError" class="state-card error-state compact">
          <div class="state-icon">⚠️</div>
          <h3>开店申请加载失败</h3>
          <p>{{ appError }}</p>
          <el-button type="primary" round @click="loadApplications">重新加载</el-button>
        </div>

        <div v-else class="fm-card admin-table-card">
          <div v-if="appLoading && !appLoaded" class="table-loading">
            <el-skeleton animated :rows="6" />
          </div>
          <template v-else>
            <div class="table-scroll">
              <el-table v-loading="appLoading" :data="applications" empty-text="暂无开店申请" style="width: 100%">
                <el-table-column label="申请人" min-width="160">
                  <template #default="{ row }">
                    <div class="seller-user">
                      <strong>{{ row.nickname || '—' }}</strong>
                      <span>@{{ row.username }} · ID #{{ row.userId }}</span>
                    </div>
                  </template>
                </el-table-column>
                <el-table-column label="申请店铺" min-width="220">
                  <template #default="{ row }">
                    <div class="seller-shop">
                      <strong>{{ row.shopName }}</strong>
                      <span>{{ row.description || '暂无店铺简介' }}</span>
                    </div>
                  </template>
                </el-table-column>
                <el-table-column label="状态" width="100" align="center">
                  <template #default="{ row }">
                    <el-tag :type="applicationStatusType(row.status)" effect="light" round>
                      {{ applicationStatusLabel(row.status) }}
                    </el-tag>
                  </template>
                </el-table-column>
                <el-table-column label="申请时间" min-width="160">
                  <template #default="{ row }">{{ formatDateTime(row.createdAt) }}</template>
                </el-table-column>
                <el-table-column label="审核信息" min-width="200">
                  <template #default="{ row }">
                    <div v-if="row.status === 'PENDING'" class="muted">等待平台审核</div>
                    <div v-else class="seller-shop">
                      <span v-if="row.reviewRemark">原因：{{ row.reviewRemark }}</span>
                      <span>审核时间：{{ formatDateTime(row.reviewedAt) }}</span>
                    </div>
                  </template>
                </el-table-column>
                <el-table-column label="操作" width="170" align="center">
                  <template #default="{ row }">
                    <div v-if="row.status === 'PENDING'" class="app-actions">
                      <el-button
                        type="primary"
                        size="small"
                        round
                        :loading="appActingId === row.id"
                        :disabled="appActingId !== null"
                        @click="handleApprove(asApplication(row))"
                      >
                        通过
                      </el-button>
                      <el-button
                        type="danger"
                        plain
                        size="small"
                        round
                        :disabled="appActingId !== null"
                        @click="openReject(asApplication(row))"
                      >
                        驳回
                      </el-button>
                    </div>
                    <span v-else class="muted">已处理</span>
                  </template>
                </el-table-column>
              </el-table>
            </div>

            <div v-if="appTotal > 0" class="admin-pagination">
              <span class="muted">共 {{ appTotal }} 条申请</span>
              <el-pagination
                background
                layout="prev, pager, next"
                :total="appTotal"
                :page-size="PAGE_SIZE"
                :current-page="appPage"
                @current-change="handleAppPageChange"
              />
            </div>
          </template>
        </div>
      </el-tab-pane>

      <el-tab-pane label="卖家列表" name="sellers">
        <div class="fm-card admin-filter-card">
          <el-form :inline="true" class="filter-form" @submit.prevent>
            <el-form-item label="关键字">
              <el-input
                v-model="keyword"
                placeholder="卖家用户名 / 昵称"
                clearable
                style="width: 220px"
                @keyup.enter="handleSearch"
              />
            </el-form-item>
            <el-form-item>
              <el-button type="primary" @click="handleSearch">查询</el-button>
              <el-button @click="handleReset">重置</el-button>
            </el-form-item>
          </el-form>
        </div>

        <div v-if="errorMessage" class="state-card error-state compact">
          <div class="state-icon">⚠️</div>
          <h3>卖家列表加载失败</h3>
          <p>{{ errorMessage }}</p>
          <el-button type="primary" round @click="loadSellers">重新加载</el-button>
        </div>

        <div v-else class="fm-card admin-table-card">
          <div v-if="loading && !loaded" class="table-loading">
            <el-skeleton animated :rows="6" />
          </div>
          <template v-else>
            <div class="table-scroll">
              <el-table v-loading="loading" :data="sellers" empty-text="暂无卖家账号" style="width: 100%">
                <el-table-column label="店铺" min-width="200">
                  <template #default="{ row }">
                    <div class="seller-shop">
                      <strong>{{ row.shopName || '未创建店铺' }}</strong>
                      <span>{{ row.description || '暂无店铺简介' }}</span>
                    </div>
                  </template>
                </el-table-column>
                <el-table-column label="卖家账号" min-width="150">
                  <template #default="{ row }">
                    <div class="seller-user">
                      <strong>{{ row.nickname || '—' }}</strong>
                      <span>@{{ row.username }}</span>
                    </div>
                  </template>
                </el-table-column>
                <el-table-column label="店铺 ID" width="100" align="center">
                  <template #default="{ row }">
                    <span v-if="row.shopId">#{{ row.shopId }}</span>
                    <span v-else class="muted">—</span>
                  </template>
                </el-table-column>
                <el-table-column label="商品数" width="90" align="center">
                  <template #default="{ row }">{{ row.productCount }}</template>
                </el-table-column>
                <el-table-column label="状态" width="100" align="center">
                  <template #default>
                    <span class="status-pill status-onsale">营业中</span>
                  </template>
                </el-table-column>
                <el-table-column label="创建时间" min-width="160">
                  <template #default="{ row }">{{ formatDateTime(row.createdAt) }}</template>
                </el-table-column>
              </el-table>
            </div>

            <div v-if="total > 0" class="admin-pagination">
              <span class="muted">共 {{ total }} 位卖家</span>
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
        </div>
      </el-tab-pane>
    </el-tabs>

    <el-dialog
      v-model="dialogVisible"
      title="新建卖家"
      width="560px"
      :close-on-click-modal="false"
      :show-close="!saving"
    >
      <div class="create-tip">
        创建后将同时生成卖家登录账号与所属店铺；卖家使用统一登录入口登录，可管理自己店铺的商品、评价与聊天消息，也可以继续在商城购物。
      </div>
      <el-form ref="formRef" :model="form" :rules="rules" label-width="92px" @submit.prevent>
        <el-form-item label="登录用户名" prop="username">
          <el-input v-model="form.username" maxlength="30" placeholder="3-30 位字母、数字或下划线" />
        </el-form-item>
        <el-form-item label="初始密码" prop="password">
          <el-input
            v-model="form.password"
            type="password"
            show-password
            maxlength="64"
            placeholder="6-64 位密码，请告知卖家"
          />
        </el-form-item>
        <el-form-item label="卖家昵称" prop="nickname">
          <el-input v-model="form.nickname" maxlength="50" placeholder="选填，默认与用户名相同" />
        </el-form-item>
        <el-form-item label="店铺名称" prop="shopName">
          <el-input v-model="form.shopName" maxlength="50" show-word-limit placeholder="例如：闪电优选店" />
        </el-form-item>
        <el-form-item label="店铺简介" prop="description">
          <el-input
            v-model="form.description"
            type="textarea"
            :rows="3"
            maxlength="255"
            show-word-limit
            placeholder="选填，展示店铺经营特色"
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button :disabled="saving" @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="submitCreate">创建卖家</el-button>
      </template>
    </el-dialog>

    <el-dialog
      v-model="rejectVisible"
      title="驳回开店申请"
      width="520px"
      :close-on-click-modal="false"
      :show-close="!rejectSaving"
    >
      <div class="create-tip reject-tip">
        正在驳回「{{ rejectingApplication?.shopName }}」（申请人：{{ rejectingApplication?.nickname || rejectingApplication?.username }}）。请填写清晰的驳回原因，方便申请人修改后重新提交。
      </div>
      <el-form ref="rejectFormRef" :model="rejectForm" :rules="rejectRules" label-position="top" @submit.prevent>
        <el-form-item label="驳回原因" prop="reviewRemark">
          <el-input
            v-model="rejectForm.reviewRemark"
            type="textarea"
            :rows="3"
            maxlength="255"
            show-word-limit
            placeholder="例如：店铺名称与简介需要更清晰"
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button :disabled="rejectSaving" @click="rejectVisible = false">取消</el-button>
        <el-button type="danger" :loading="rejectSaving" @click="submitReject">确认驳回</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.seller-manage-tabs {
  margin-top: 4px;
}

.seller-manage-tabs :deep(.el-tabs__header) {
  margin-bottom: 14px;
}

.seller-shop,
.seller-user {
  display: flex;
  flex-direction: column;
  gap: 2px;
  min-width: 0;
}

.seller-shop strong,
.seller-user strong {
  color: #2c2320;
  font-size: 14px;
}

.seller-shop span,
.seller-user span {
  color: #9a8f88;
  font-size: 12px;
}

.seller-shop span {
  display: -webkit-box;
  overflow: hidden;
  line-height: 1.5;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
}

.app-actions {
  display: inline-flex;
  align-items: center;
  gap: 6px;
}

.create-tip {
  margin-bottom: 14px;
  padding: 10px 12px;
  border: 1px solid #f9d2be;
  border-radius: 10px;
  background: #fff8f3;
  color: #8a4a2c;
  font-size: 12.5px;
  line-height: 1.6;
}

.reject-tip {
  border-color: #f5c6c6;
  background: #fff5f5;
  color: #9b3434;
}
</style>
