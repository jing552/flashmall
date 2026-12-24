<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { adminListProductsApi, adminListReviewsApi } from '../../api/admin'
import { getErrorMessage } from '../../api/http'
import { formatDateTime } from '../../utils/format'
import type { AdminReview, Product } from '../../types'

const PAGE_SIZE = 10

const products = ref<Product[]>([])
const ratingOptions = [
  { value: 5, label: '5 星' },
  { value: 4, label: '4 星' },
  { value: 3, label: '3 星' },
  { value: 2, label: '2 星' },
  { value: 1, label: '1 星' },
]

const filters = reactive<{ productId: number | '' | undefined; rating: number | '' | undefined; keyword: string }>({
  productId: '',
  rating: '',
  keyword: '',
})
const applied = reactive<{ productId: number | '' | undefined; rating: number | '' | undefined; keyword: string }>({
  productId: '',
  rating: '',
  keyword: '',
})

const reviews = ref<AdminReview[]>([])
const total = ref(0)
const page = ref(1)
const loading = ref(false)
const loaded = ref(false)
const errorMessage = ref('')

let requestSeq = 0

function normalizeNumber(value: number | '' | undefined): number | undefined {
  return typeof value === 'number' ? value : undefined
}

async function loadProductOptions() {
  const all: Product[] = []
  try {
    for (let index = 0; index < 10; index += 1) {
      const result = await adminListProductsApi({ page: index + 1, size: 100 })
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
    const result = await adminListReviewsApi({
      page: page.value,
      size: PAGE_SIZE,
      ...(productId !== undefined ? { productId } : {}),
      ...(rating !== undefined ? { rating } : {}),
      ...(applied.keyword ? { keyword: applied.keyword } : {}),
    })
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

function handleSearch() {
  applied.productId = filters.productId
  applied.rating = filters.rating
  applied.keyword = filters.keyword.trim()
  page.value = 1
  void loadReviews()
}

function handleReset() {
  filters.productId = ''
  filters.rating = ''
  filters.keyword = ''
  applied.productId = ''
  applied.rating = ''
  applied.keyword = ''
  page.value = 1
  void loadReviews()
}

function handlePageChange(nextPage: number) {
  page.value = nextPage
  void loadReviews()
}
</script>

<template>
  <div class="admin-page">
    <div class="admin-page-head">
      <div>
        <h2>评价管理</h2>
        <p>查看用户对已完成订单商品的评价，可按商品、评分与关键字筛选</p>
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
            style="width: 200px"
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
          <el-select v-model="filters.rating" placeholder="全部评分" clearable style="width: 130px">
            <el-option
              v-for="option in ratingOptions"
              :key="option.value"
              :label="option.label"
              :value="option.value"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="关键字">
          <el-input
            v-model="filters.keyword"
            placeholder="评价内容 / 用户关键字"
            clearable
            style="width: 210px"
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
          <el-table v-loading="loading" :data="reviews" empty-text="暂无评价数据" style="width: 100%">
            <el-table-column label="商品" min-width="160">
              <template #default="{ row }">
                <strong class="review-product">{{ row.productName || `商品 #${row.productId}` }}</strong>
              </template>
            </el-table-column>
            <el-table-column label="评价用户" min-width="130">
              <template #default="{ row }">
                <div class="review-user">
                  <strong>{{ row.nickname || '—' }}</strong>
                  <span>@{{ row.username }}</span>
                </div>
              </template>
            </el-table-column>
            <el-table-column label="评分" width="140">
              <template #default="{ row }">
                <el-rate :model-value="row.rating" disabled size="small" />
              </template>
            </el-table-column>
            <el-table-column label="评价内容" min-width="200">
              <template #default="{ row }">
                <span class="review-content">{{ row.content }}</span>
              </template>
            </el-table-column>
            <el-table-column label="订单 ID" width="88" align="center">
              <template #default="{ row }">#{{ row.orderId }}</template>
            </el-table-column>
            <el-table-column label="评价时间" min-width="164">
              <template #default="{ row }">{{ formatDateTime(row.createdAt) }}</template>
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
</style>
