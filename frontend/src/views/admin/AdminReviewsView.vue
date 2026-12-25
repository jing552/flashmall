<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage } from 'element-plus'
import {
  adminDeleteReviewReplyApi,
  adminListProductsApi,
  adminListReviewsApi,
  adminReplyReviewApi,
} from '../../api/admin'
import {
  sellerDeleteReviewReplyApi,
  sellerListProductsApi,
  sellerListReviewsApi,
  sellerReplyReviewApi,
} from '../../api/seller'
import { getErrorMessage } from '../../api/http'
import { confirmDialog } from '../../utils/dialog'
import { formatDateTime } from '../../utils/format'
import type { AdminReview, Product } from '../../types'

type ReplyFilter = '' | 'true' | 'false'

const PAGE_SIZE = 10
const route = useRoute()
const isSellerMode = computed(() => route.path.startsWith('/seller'))

const products = ref<Product[]>([])
const ratingOptions = [
  { value: 5, label: '5 星' },
  { value: 4, label: '4 星' },
  { value: 3, label: '3 星' },
  { value: 2, label: '2 星' },
  { value: 1, label: '1 星' },
]
const replyOptions: Array<{ value: ReplyFilter; label: string }> = [
  { value: '', label: '全部回复状态' },
  { value: 'false', label: '待回复' },
  { value: 'true', label: '已回复' },
]

function parseReplyQuery(value: unknown): ReplyFilter {
  if (value === 'true' || value === '1') return 'true'
  if (value === 'false' || value === '0') return 'false'
  return ''
}

const initialReplied = parseReplyQuery(route.query.replied)

const filters = reactive<{
  productId: number | '' | undefined
  rating: number | '' | undefined
  replied: ReplyFilter
  keyword: string
}>({
  productId: '',
  rating: '',
  replied: initialReplied,
  keyword: '',
})
const applied = reactive<{
  productId: number | '' | undefined
  rating: number | '' | undefined
  replied: ReplyFilter
  keyword: string
}>({
  productId: '',
  rating: '',
  replied: initialReplied,
  keyword: '',
})

const reviews = ref<AdminReview[]>([])
const total = ref(0)
const page = ref(1)
const loading = ref(false)
const loaded = ref(false)
const errorMessage = ref('')

const replyVisible = ref(false)
const replySaving = ref(false)
const replyTarget = ref<AdminReview | null>(null)
const replyContent = ref('')
const deletingId = ref<number | null>(null)

let requestSeq = 0

function normalizeNumber(value: number | '' | undefined): number | undefined {
  return typeof value === 'number' ? value : undefined
}

function normalizeReplied(value: ReplyFilter): boolean | undefined {
  if (value === 'true') return true
  if (value === 'false') return false
  return undefined
}

async function loadProductOptions() {
  const all: Product[] = []
  try {
    for (let index = 0; index < 10; index += 1) {
      const params = { page: index + 1, size: 100 }
      const result = isSellerMode.value
        ? await sellerListProductsApi(params)
        : await adminListProductsApi(params)
      all.push(...result.records)
      if (all.length >= result.total || result.records.length < 100) break
    }
    products.value = all
  } catch {
    products.value = []
  }
}

async function loadReviews() {
  const seq = ++requestSeq
  if (reviews.value.length === 0) loaded.value = false
  loading.value = true
  errorMessage.value = ''
  try {
    const productId = normalizeNumber(applied.productId)
    const rating = normalizeNumber(applied.rating)
    const replied = normalizeReplied(applied.replied)
    const params = {
      page: page.value,
      size: PAGE_SIZE,
      ...(productId !== undefined ? { productId } : {}),
      ...(rating !== undefined ? { rating } : {}),
      ...(replied !== undefined ? { replied } : {}),
      ...(applied.keyword ? { keyword: applied.keyword } : {}),
    }
    const result = isSellerMode.value
      ? await sellerListReviewsApi(params)
      : await adminListReviewsApi(params)
    if (seq !== requestSeq) return
    reviews.value = result.records
    total.value = result.total
    loaded.value = true
    if (result.records.length === 0 && result.total > 0 && page.value > 1) {
      page.value = Math.max(1, Math.ceil(result.total / PAGE_SIZE))
      void loadReviews()
    }
  } catch (error) {
    if (seq !== requestSeq) return
    reviews.value = []
    total.value = 0
    loaded.value = true
    errorMessage.value = getErrorMessage(error, '评价加载失败，请稍后重试')
  } finally {
    if (seq === requestSeq) loading.value = false
  }
}

onMounted(() => {
  void loadProductOptions()
  void loadReviews()
})

watch(
  () => route.path,
  () => {
    page.value = 1
    void loadProductOptions()
    void loadReviews()
  },
)

function handleSearch() {
  applied.productId = filters.productId
  applied.rating = filters.rating
  applied.replied = filters.replied
  applied.keyword = filters.keyword.trim()
  page.value = 1
  void loadReviews()
}

function handleReset() {
  filters.productId = ''
  filters.rating = ''
  filters.replied = ''
  filters.keyword = ''
  applied.productId = ''
  applied.rating = ''
  applied.replied = ''
  applied.keyword = ''
  page.value = 1
  void loadReviews()
}

function handlePageChange(nextPage: number) {
  page.value = nextPage
  void loadReviews()
}

function openReply(review: AdminReview) {
  replyTarget.value = review
  replyContent.value = review.replyContent ?? ''
  replyVisible.value = true
}

async function submitReply() {
  const target = replyTarget.value
  if (!target || replySaving.value) return
  const content = replyContent.value.trim()
  if (!content) {
    ElMessage.warning('请输入回复内容')
    return
  }
  if (content.length > 500) {
    ElMessage.warning('回复内容不能超过 500 个字符')
    return
  }
  const isEdit = Boolean(target.replyContent)
  replySaving.value = true
  try {
    if (isSellerMode.value) {
      await sellerReplyReviewApi(target.id, content)
    } else {
      await adminReplyReviewApi(target.id, content)
    }
    ElMessage.success(isEdit ? '回复已更新' : '回复已发布')
    replyVisible.value = false
    await loadReviews()
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '回复保存失败，请稍后重试'))
  } finally {
    replySaving.value = false
  }
}

async function handleDeleteReply(review: AdminReview) {
  if (!review.replyContent || deletingId.value !== null) return
  const confirmed = await confirmDialog(
    '确定删除这条商家回复吗？删除后买家将在商品详情中看不到该回复。',
    '删除回复',
    'warning',
  )
  if (!confirmed) return
  deletingId.value = review.id
  try {
    if (isSellerMode.value) {
      await sellerDeleteReviewReplyApi(review.id)
    } else {
      await adminDeleteReviewReplyApi(review.id)
    }
    ElMessage.success('回复已删除')
    await loadReviews()
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '删除回复失败，请稍后重试'))
  } finally {
    deletingId.value = null
  }
}
</script>

<template>
  <div class="admin-page">
    <div class="admin-page-head">
      <div>
        <h2>{{ isSellerMode ? '评价回复' : '评价管理' }}</h2>
        <p v-if="isSellerMode">查看本店铺商品收到的买家评价，发布或编辑商家回复</p>
        <p v-else>查看用户评价、回复或编辑商家回复；回复会展示在商品详情的评价下方</p>
      </div>
    </div>

    <div class="fm-card admin-filter-card">
      <el-form :inline="true" class="filter-form" @submit.prevent>
        <el-form-item label="商品">
          <el-select
            v-model="filters.productId"
            placeholder="全部商品"
            clearable
            filterable
            style="width: 190px"
          >
            <el-option
              v-for="product in products"
              :key="product.id"
              :label="product.name"
              :value="product.id"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="评分">
          <el-select v-model="filters.rating" placeholder="全部评分" clearable style="width: 120px">
            <el-option
              v-for="option in ratingOptions"
              :key="option.value"
              :label="option.label"
              :value="option.value"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="回复状态">
          <el-select v-model="filters.replied" placeholder="全部回复状态" style="width: 150px">
            <el-option
              v-for="option in replyOptions"
              :key="option.value"
              :label="option.label"
              :value="option.value"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="关键字">
          <el-input
            v-model="filters.keyword"
            placeholder="评价内容 / 回复内容"
            clearable
            style="width: 200px"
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
      <h3>评价加载失败</h3>
      <p>{{ errorMessage }}</p>
      <el-button type="primary" round @click="loadReviews">重新加载</el-button>
    </div>

    <div v-else class="fm-card admin-table-card">
      <div v-if="loading && !loaded" class="table-loading">
        <el-skeleton animated :rows="6" />
      </div>
      <template v-else>
        <div class="table-scroll">
          <el-table v-loading="loading" :data="reviews" row-key="id" empty-text="暂无评价数据" style="width: 100%">
            <el-table-column label="商品" min-width="150">
              <template #default="{ row }">
                <strong class="review-product">{{ row.productName || `商品 #${row.productId}` }}</strong>
              </template>
            </el-table-column>
            <el-table-column label="评价用户" min-width="120">
              <template #default="{ row }">
                <div class="review-user">
                  <strong>{{ row.nickname || '—' }}</strong>
                  <span>@{{ row.username }}</span>
                </div>
              </template>
            </el-table-column>
            <el-table-column label="评分" width="120">
              <template #default="{ row }">
                <el-rate :model-value="row.rating" disabled size="small" />
              </template>
            </el-table-column>
            <el-table-column label="评价内容" min-width="190">
              <template #default="{ row }">
                <span class="review-content">{{ row.content }}</span>
              </template>
            </el-table-column>
            <el-table-column label="商家回复" min-width="230">
              <template #default="{ row }">
                <div v-if="row.replyContent" class="reply-cell">
                  <div class="reply-head">
                    <span class="reply-badge">已回复</span>
                    <span class="reply-time">{{ formatDateTime(row.repliedAt) }}</span>
                  </div>
                  <p class="reply-text">{{ row.replyContent }}</p>
                </div>
                <span v-else class="pending-reply">待回复</span>
              </template>
            </el-table-column>
            <el-table-column label="评价时间" min-width="156">
              <template #default="{ row }">{{ formatDateTime(row.createdAt) }}</template>
            </el-table-column>
            <el-table-column label="操作" width="164" fixed="right">
              <template #default="{ row }">
                <div class="row-actions">
                  <el-button link type="primary" @click="openReply(row as AdminReview)">
                    {{ row.replyContent ? '编辑回复' : '回复' }}
                  </el-button>
                  <el-button
                    v-if="row.replyContent"
                    link
                    type="danger"
                    :loading="deletingId === row.id"
                    :disabled="deletingId !== null"
                    @click="handleDeleteReply(row as AdminReview)"
                  >
                    删除回复
                  </el-button>
                </div>
              </template>
            </el-table-column>
          </el-table>
        </div>

        <div v-if="total > 0" class="admin-pagination">
          <span class="muted">共 {{ total }} 条评价</span>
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
      v-model="replyVisible"
      :title="replyTarget?.replyContent ? '编辑回复' : '回复评价'"
      width="560px"
      :close-on-click-modal="!replySaving"
      :show-close="!replySaving"
    >
      <div v-if="replyTarget" class="reply-dialog-body">
        <div class="reply-review-quote">
          <div class="quote-head">
            <strong>{{ replyTarget.nickname || '匿名用户' }}</strong>
            <span>{{ replyTarget.productName || `商品 #${replyTarget.productId}` }}</span>
          </div>
          <el-rate :model-value="replyTarget.rating" disabled size="small" />
          <p>{{ replyTarget.content }}</p>
        </div>
        <el-input
          v-model="replyContent"
          type="textarea"
          :rows="5"
          maxlength="500"
          show-word-limit
          resize="vertical"
          placeholder="输入商家回复内容，发布后会展示在商品详情的评价下方"
        />
        <p class="reply-dialog-tip">商家回复对所有访客可见，请保持友善、客观。</p>
      </div>
      <template #footer>
        <el-button :disabled="replySaving" @click="replyVisible = false">取消</el-button>
        <el-button type="primary" :loading="replySaving" @click="submitReply">
          {{ replyTarget?.replyContent ? '保存修改' : '发布回复' }}
        </el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.review-product {
  color: #2c2320;
  font-size: 14px;
}

.review-user {
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.review-user strong {
  color: #3a302b;
  font-size: 13px;
}

.review-user span {
  color: #9a8f88;
  font-size: 12px;
}

.review-content {
  display: block;
  color: #4a3d36;
  font-size: 13px;
  line-height: 1.7;
  white-space: pre-wrap;
  word-break: break-word;
}

.reply-cell {
  display: flex;
  flex-direction: column;
  gap: 4px;
  padding: 8px 10px;
  border: 1px solid #f7d9c8;
  border-radius: 10px;
  background: #fff8f3;
}

.reply-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.reply-badge {
  display: inline-block;
  padding: 1px 7px;
  border-radius: 999px;
  background: #fff1ea;
  color: #d9531e;
  font-size: 11px;
  font-weight: 700;
}

.reply-time {
  color: #b0a49c;
  font-size: 11px;
  white-space: nowrap;
}

.reply-text {
  margin: 0;
  color: #6b4331;
  font-size: 13px;
  line-height: 1.65;
  white-space: pre-wrap;
  word-break: break-word;
}

.pending-reply {
  display: inline-block;
  padding: 2px 9px;
  border-radius: 999px;
  background: #fff4e5;
  color: #d97706;
  font-size: 12px;
  font-weight: 600;
}

.row-actions {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 2px 10px;
}

.reply-dialog-body {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.reply-review-quote {
  padding: 12px 14px;
  border-radius: 12px;
  background: #faf7f4;
}

.quote-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  margin-bottom: 4px;
}

.quote-head strong {
  color: #3a302b;
  font-size: 13px;
}

.quote-head span {
  color: #9a8f88;
  font-size: 12px;
  text-align: right;
}

.reply-review-quote p {
  margin: 6px 0 0;
  color: #4a3d36;
  font-size: 13px;
  line-height: 1.7;
  white-space: pre-wrap;
  word-break: break-word;
}

.reply-dialog-tip {
  margin: 0;
  color: #9a8f88;
  font-size: 12px;
}
</style>
