<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { ElMessage, type FormInstance, type FormRules } from 'element-plus'
import { adminCreateSellerApi, adminListSellersApi } from '../../api/admin'
import { getErrorMessage } from '../../api/http'
import { formatDateTime } from '../../utils/format'
import type { SellerView } from '../../types'

const PAGE_SIZE = 10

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
  nickname: [{ max: 50, message: '昵称不能超过 50 个字符', trigger: 'blur' }],
  shopName: [
    { required: true, whitespace: true, message: '请输入店铺名称', trigger: 'blur' },
    { max: 50, message: '店铺名称不能超过 50 个字符', trigger: 'blur' },
  ],
  description: [{ max: 255, message: '店铺简介不能超过 255 个字符', trigger: 'blur' }],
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
    ElMessage.success('卖家账号与店铺已创建，卖家可从卖家登录入口登录')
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
        <p>平台管理员创建卖家账号与店铺；卖家使用该账号从「卖家登录」入口进入卖家后台</p>
      </div>
      <el-button type="primary" round @click="openCreate">+ 新建卖家</el-button>
    </div>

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

    <el-dialog
      v-model="dialogVisible"
      title="新建卖家"
      width="560px"
      :close-on-click-modal="false"
      :show-close="!saving"
    >
      <div class="create-tip">
        创建后将同时生成卖家登录账号与所属店铺；卖家只能管理自己店铺的商品、评价与聊天消息。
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
  </div>
</template>

<style scoped>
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
</style>
