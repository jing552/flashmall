<script setup lang="ts">
import { nextTick, onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import {
  adminCreateAiKnowledgeDocApi,
  adminDeleteAiKnowledgeDocApi,
  adminGetAiKnowledgeDocApi,
  adminGetAiStatsApi,
  adminListAiFeedbackApi,
  adminListAiKnowledgeDocsApi,
  adminListAiKnowledgeLogsApi,
  adminReindexAiKnowledgeApi,
  adminRunAiKnowledgeEvalApi,
  adminSetAiKnowledgeDocStatusApi,
  adminSyncProductKnowledgeApi,
  adminUpdateAiKnowledgeDocApi,
} from '../../api/aiKnowledge'
import { getErrorMessage } from '../../api/http'
import { confirmDialog } from '../../utils/dialog'
import { formatDateTime } from '../../utils/format'
import type {
  AiAdminFeedbackRow,
  AiAdminStats,
  AiKnowledgeDoc,
  AiKnowledgeDocPayload,
  AiKnowledgeEvalReport,
  AiKnowledgeRetrievalLog,
} from '../../types'

const PAGE_SIZE = 10

const docTypeOptions = [
  { value: 'PLATFORM_FAQ', label: '平台 FAQ' },
  { value: 'AFTER_SALES_RULE', label: '售后规则' },
  { value: 'PRODUCT_DESCRIPTION', label: '商品说明' },
]

const docTypeLabels: Record<string, string> = {
  PLATFORM_FAQ: '平台 FAQ',
  AFTER_SALES_RULE: '售后规则',
  PRODUCT_DESCRIPTION: '商品说明',
}

const filters = reactive({ docType: '', status: '', keyword: '' })
const applied = reactive({ docType: '', status: '', keyword: '' })
const docs = ref<AiKnowledgeDoc[]>([])
const total = ref(0)
const page = ref(1)
const loading = ref(false)
const loaded = ref(false)
const errorMessage = ref('')
const statusBusyId = ref<number | null>(null)
const reindexing = ref(false)

const dialogVisible = ref(false)
const dialogMode = ref<'create' | 'edit'>('create')
const editingId = ref<number | null>(null)
const saving = ref(false)
const form = reactive({
  docType: 'PLATFORM_FAQ',
  title: '',
  content: '',
  productId: undefined as number | undefined,
  sourceUrl: '',
  isTemplate: false,
})

let requestSeq = 0

async function loadDocs() {
  const seq = ++requestSeq
  if (docs.value.length === 0) loaded.value = false
  loading.value = true
  errorMessage.value = ''
  try {
    const result = await adminListAiKnowledgeDocsApi({
      page: page.value,
      size: PAGE_SIZE,
      ...(applied.docType ? { docType: applied.docType } : {}),
      ...(applied.status ? { status: applied.status } : {}),
      ...(applied.keyword ? { keyword: applied.keyword } : {}),
    })
    if (seq !== requestSeq) return
    docs.value = result.records
    total.value = result.total
    loaded.value = true
    if (result.records.length === 0 && result.total > 0 && page.value > 1) {
      page.value = Math.max(1, Math.ceil(result.total / PAGE_SIZE))
      void loadDocs()
    }
  } catch (error) {
    if (seq !== requestSeq) return
    docs.value = []
    total.value = 0
    loaded.value = true
    errorMessage.value = getErrorMessage(error, '知识库加载失败，请稍后重试')
  } finally {
    if (seq === requestSeq) loading.value = false
  }
}

const stats = ref<AiAdminStats | null>(null)
const statsLoading = ref(false)

async function loadStats() {
  statsLoading.value = true
  try {
    stats.value = await adminGetAiStatsApi(7)
  } catch {
    stats.value = null
  } finally {
    statsLoading.value = false
  }
}

onMounted(() => {
  void loadDocs()
  void loadStats()
})

function handleSearch() {
  applied.docType = filters.docType
  applied.status = filters.status
  applied.keyword = filters.keyword.trim()
  page.value = 1
  void loadDocs()
}

function handleReset() {
  filters.docType = ''
  filters.status = ''
  filters.keyword = ''
  applied.docType = ''
  applied.status = ''
  applied.keyword = ''
  page.value = 1
  void loadDocs()
}

function handlePageChange(next: number) {
  page.value = next
  void loadDocs()
}

function openCreate() {
  dialogMode.value = 'create'
  editingId.value = null
  Object.assign(form, {
    docType: 'PLATFORM_FAQ',
    title: '',
    content: '',
    productId: undefined,
    sourceUrl: '',
    isTemplate: false,
  })
  dialogVisible.value = true
  void nextTick()
}

async function openEdit(doc: AiKnowledgeDoc) {
  try {
    const detail = await adminGetAiKnowledgeDocApi(doc.id)
    dialogMode.value = 'edit'
    editingId.value = detail.id
    Object.assign(form, {
      docType: detail.docType,
      title: detail.title,
      content: detail.content,
      productId: detail.productId ?? undefined,
      sourceUrl: detail.sourceUrl ?? '',
      isTemplate: Boolean(detail.template),
    })
    dialogVisible.value = true
    void nextTick()
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '读取文档失败，请稍后重试'))
  }
}

async function submitDoc() {
  if (saving.value) return
  const title = form.title.trim()
  const content = form.content.trim()
  if (!title) {
    ElMessage.warning('请填写文档标题')
    return
  }
  if (!content) {
    ElMessage.warning('请填写文档内容')
    return
  }
  if (form.docType === 'PRODUCT_DESCRIPTION' && !form.productId) {
    ElMessage.warning('商品说明必须填写商品 ID')
    return
  }
  const payload: AiKnowledgeDocPayload = {
    docType: form.docType,
    title,
    content,
    sourceUrl: form.sourceUrl.trim(),
    isTemplate: form.docType === 'AFTER_SALES_RULE' ? form.isTemplate : false,
    ...(form.docType === 'PRODUCT_DESCRIPTION' && form.productId
      ? { productId: Number(form.productId) }
      : {}),
  }
  saving.value = true
  try {
    if (dialogMode.value === 'create') {
      await adminCreateAiKnowledgeDocApi(payload)
      ElMessage.success('知识文档已创建并自动生成向量索引')
      page.value = 1
    } else {
      if (editingId.value === null) return
      await adminUpdateAiKnowledgeDocApi(editingId.value, payload)
      ElMessage.success('知识文档已更新并重新索引')
    }
    dialogVisible.value = false
    await loadDocs()
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '保存知识文档失败，请稍后重试'))
  } finally {
    saving.value = false
  }
}

async function toggleStatus(doc: AiKnowledgeDoc) {
  if (statusBusyId.value !== null) return
  statusBusyId.value = doc.id
  try {
    const nextStatus = doc.status === 'ENABLED' ? 'DISABLED' : 'ENABLED'
    await adminSetAiKnowledgeDocStatusApi(doc.id, nextStatus)
    ElMessage.success(nextStatus === 'ENABLED' ? '文档已启用' : '文档已停用')
    await loadDocs()
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '修改状态失败，请稍后重试'))
  } finally {
    statusBusyId.value = null
  }
}

async function removeDoc(doc: AiKnowledgeDoc) {
  const ok = await confirmDialog(
    `确定删除「${doc.title}」吗？删除后会同时清理该文档的分块向量索引。`,
    '删除知识文档',
    'warning',
  )
  if (!ok) return
  try {
    await adminDeleteAiKnowledgeDocApi(doc.id)
    ElMessage.success('知识文档已删除')
    await loadDocs()
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '删除知识文档失败，请稍后重试'))
  }
}

async function handleReindex() {
  if (reindexing.value) return
  reindexing.value = true
  try {
    const result = await adminReindexAiKnowledgeApi()
    ElMessage.success(`已重建 ${result.indexed} 篇文档的向量索引`)
    await loadDocs()
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '重建索引失败，请稍后重试'))
  } finally {
    reindexing.value = false
  }
}

const syncingProducts = ref(false)

async function handleSyncProducts() {
  if (syncingProducts.value) return
  const ok = await confirmDialog(
    '将为所有在售商品补齐缺失的商品说明知识文档，并更新已变更的内容；生成向量索引会调用当前 Embedding 服务（真实环境可能消耗 Token）。确定继续吗？',
    '同步在售商品知识',
    'info',
  )
  if (!ok) return
  syncingProducts.value = true
  try {
    const result = await adminSyncProductKnowledgeApi()
    ElMessage.success(
      `同步完成：在售商品 ${result.totalOnSale} 个，新增 ${result.created} 篇、更新 ${result.updated} 篇、跳过 ${result.skipped} 篇，已索引 ${result.indexed} 篇`,
    )
    page.value = 1
    await Promise.all([loadDocs(), loadStats()])
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '同步商品知识失败，请稍后重试'))
  } finally {
    syncingProducts.value = false
  }
}

const feedbackVisible = ref(false)
const feedbackLoading = ref(false)
const feedbackError = ref('')
const feedbackRows = ref<AiAdminFeedbackRow[]>([])

async function openFeedback() {
  feedbackVisible.value = true
  feedbackLoading.value = true
  feedbackError.value = ''
  try {
    feedbackRows.value = await adminListAiFeedbackApi(100)
  } catch (error) {
    feedbackRows.value = []
    feedbackError.value = getErrorMessage(error, '加载用户反馈失败，请稍后重试')
  } finally {
    feedbackLoading.value = false
  }
}

const evalVisible = ref(false)
const evalLoading = ref(false)
const evalError = ref('')
const evalReport = ref<AiKnowledgeEvalReport | null>(null)

async function runEval() {
  evalVisible.value = true
  evalLoading.value = true
  evalError.value = ''
  try {
    evalReport.value = await adminRunAiKnowledgeEvalApi()
  } catch (error) {
    evalReport.value = null
    evalError.value = getErrorMessage(error, '运行检索评估失败，请稍后重试')
  } finally {
    evalLoading.value = false
  }
}

const logsVisible = ref(false)
const logsLoading = ref(false)
const logsError = ref('')
const logs = ref<AiKnowledgeRetrievalLog[]>([])

async function openLogs() {
  logsVisible.value = true
  logsLoading.value = true
  logsError.value = ''
  try {
    logs.value = await adminListAiKnowledgeLogsApi(50)
  } catch (error) {
    logs.value = []
    logsError.value = getErrorMessage(error, '加载检索日志失败，请稍后重试')
  } finally {
    logsLoading.value = false
  }
}

function scoreText(value?: number | null): string {
  return value === null || value === undefined ? '—' : Number(value).toFixed(3)
}
</script>

<template>
  <div class="admin-page">
    <div class="admin-page-head">
      <div>
        <h2>AI 知识库</h2>
        <p>维护平台 FAQ、售后规则模板与商品说明，支持混合检索、重建索引、检索评估与日志查看</p>
      </div>
      <div class="head-actions">
        <el-button
          :loading="syncingProducts"
          data-testid="ai-kb-sync-products"
          @click="handleSyncProducts"
        >
          同步商品知识
        </el-button>
        <el-button :loading="reindexing" @click="handleReindex">重建索引</el-button>
        <el-button @click="runEval">检索评估</el-button>
        <el-button @click="openLogs">检索日志</el-button>
        <el-button data-testid="ai-kb-feedback" @click="openFeedback">用户反馈</el-button>
        <el-button type="primary" round data-testid="ai-kb-create-btn" @click="openCreate">
          + 新建文档
        </el-button>
      </div>
    </div>

    <div class="fm-card ai-stats-card" data-testid="ai-stats-card">
      <div class="stats-head">
        <strong>AI 运行概览（今日）</strong>
        <el-button link type="primary" :loading="statsLoading" @click="loadStats">刷新</el-button>
      </div>
      <div v-if="!stats" class="muted">暂无统计数据</div>
      <template v-else>
        <div class="stats-grid">
          <div class="stat-item">
            <span>今日会话</span>
            <strong>{{ stats.today.conversations }}</strong>
          </div>
          <div class="stat-item">
            <span>模型调用</span>
            <strong>{{ stats.today.modelCalls }}</strong>
            <small>成功 {{ stats.today.modelSuccess }} / 失败 {{ stats.today.modelFailed }}</small>
          </div>
          <div class="stat-item">
            <span>Token 消耗</span>
            <strong>{{ stats.today.totalTokens }}</strong>
            <small>输入 {{ stats.today.promptTokens }} / 输出 {{ stats.today.completionTokens }}</small>
          </div>
          <div class="stat-item">
            <span>平均模型耗时</span>
            <strong>{{ stats.today.avgLatencyMs }} ms</strong>
          </div>
          <div class="stat-item">
            <span>工具调用</span>
            <strong>{{ stats.today.toolCalls }}</strong>
            <small>失败 {{ stats.today.toolErrors }} / 平均 {{ stats.today.avgToolDurationMs }} ms</small>
          </div>
          <div class="stat-item">
            <span>确认动作</span>
            <strong>{{ stats.today.executedActions }} 已执行</strong>
            <small>待确认 {{ stats.today.pendingActions }} / 取消 {{ stats.today.rejectedActions }} / 过期 {{ stats.today.expiredActions }}</small>
          </div>
          <div class="stat-item">
            <span>知识检索</span>
            <strong>{{ stats.today.retrievalLogs }}</strong>
            <small>平均 {{ stats.today.avgRetrievalLatencyMs }} ms</small>
          </div>
          <div class="stat-item">
            <span>用户反馈</span>
            <strong>👍 {{ stats.today.feedbackUp }} / 👎 {{ stats.today.feedbackDown }}</strong>
            <small>今日点赞 / 点踩</small>
          </div>
        </div>
        <div v-if="stats.topTools.length > 0" class="stats-tools">
          <span class="muted">今日热门工具：</span>
          <span v-for="tool in stats.topTools" :key="tool.tool" class="tool-chip">
            {{ tool.tool }} ×{{ tool.calls }}（{{ tool.avgDurationMs }}ms）
          </span>
        </div>
      </template>
    </div>

    <div class="fm-card admin-filter-card">
      <el-form :inline="true" class="filter-form" @submit.prevent>
        <el-form-item label="文档类型">
          <el-select v-model="filters.docType" placeholder="全部类型" clearable style="width: 150px">
            <el-option
              v-for="option in docTypeOptions"
              :key="option.value"
              :label="option.label"
              :value="option.value"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="状态">
          <el-select v-model="filters.status" placeholder="全部状态" clearable style="width: 130px">
            <el-option label="启用中" value="ENABLED" />
            <el-option label="已停用" value="DISABLED" />
          </el-select>
        </el-form-item>
        <el-form-item label="关键字">
          <el-input
            v-model="filters.keyword"
            placeholder="标题 / 正文"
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
      <h3>知识库加载失败</h3>
      <p>{{ errorMessage }}</p>
      <el-button type="primary" round @click="loadDocs">重新加载</el-button>
    </div>

    <div v-else class="fm-card admin-table-card">
      <div v-if="loading && !loaded" class="table-loading">
        <el-skeleton animated :rows="6" />
      </div>
      <template v-else>
        <div class="table-scroll">
          <el-table v-loading="loading" :data="docs" empty-text="暂无知识文档" style="width: 100%">
            <el-table-column label="标题" min-width="240">
              <template #default="{ row }">
                <div class="doc-cell">
                  <strong>{{ row.title }}</strong>
                  <span>{{ row.sourceUrl || '—' }}</span>
                </div>
              </template>
            </el-table-column>
            <el-table-column label="类型" width="130">
              <template #default="{ row }">
                {{ docTypeLabels[row.docType] || row.docType }}
                <span v-if="row.template" class="template-tag">模板</span>
              </template>
            </el-table-column>
            <el-table-column label="关联" width="150">
              <template #default="{ row }">
                <span v-if="row.productId">商品 #{{ row.productId }}</span>
                <span v-else-if="row.shopId">店铺 #{{ row.shopId }}</span>
                <span v-else>{{ row.ownerType === 'PLATFORM' ? '平台' : row.ownerType }}</span>
              </template>
            </el-table-column>
            <el-table-column label="版本 / 分块" width="130" align="center">
              <template #default="{ row }">
                v{{ row.version }} / v{{ row.indexedVersion }} · {{ row.chunkCount }} 块
              </template>
            </el-table-column>
            <el-table-column label="状态" width="96" align="center">
              <template #default="{ row }">
                <span class="status-pill" :class="row.status === 'ENABLED' ? 'status-onsale' : 'status-offshelf'">
                  {{ row.status === 'ENABLED' ? '启用中' : '已停用' }}
                </span>
              </template>
            </el-table-column>
            <el-table-column label="更新时间" min-width="154">
              <template #default="{ row }">{{ formatDateTime(row.updatedAt) }}</template>
            </el-table-column>
            <el-table-column label="操作" width="190" fixed="right">
              <template #default="{ row }">
                <div class="row-actions">
                  <el-button link type="primary" @click="openEdit(row as AiKnowledgeDoc)">编辑</el-button>
                  <el-button
                    link
                    type="primary"
                    :loading="statusBusyId === row.id"
                    :disabled="statusBusyId !== null"
                    @click="toggleStatus(row as AiKnowledgeDoc)"
                  >
                    {{ row.status === 'ENABLED' ? '停用' : '启用' }}
                  </el-button>
                  <el-button link type="danger" @click="removeDoc(row as AiKnowledgeDoc)">删除</el-button>
                </div>
              </template>
            </el-table-column>
          </el-table>
        </div>
        <div v-if="total > 0" class="admin-pagination">
          <span class="muted">共 {{ total }} 篇文档</span>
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
      :title="dialogMode === 'create' ? '新建知识文档' : '编辑知识文档'"
      width="680px"
      :close-on-click-modal="false"
      :show-close="!saving"
    >
      <el-form label-width="96px" @submit.prevent>
        <el-form-item label="文档类型" required>
          <el-select v-model="form.docType" style="width: 220px">
            <el-option
              v-for="option in docTypeOptions"
              :key="option.value"
              :label="option.label"
              :value="option.value"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="标题" required>
          <el-input v-model="form.title" maxlength="200" show-word-limit placeholder="文档标题" />
        </el-form-item>
        <el-form-item v-if="form.docType === 'PRODUCT_DESCRIPTION'" label="商品 ID" required>
          <el-input-number v-model="form.productId" :min="1" :step="1" controls-position="right" />
        </el-form-item>
        <el-form-item v-if="form.docType === 'AFTER_SALES_RULE'" label="规则模板">
          <el-switch v-model="form.isTemplate" active-text="可作为店铺售后规则模板" />
        </el-form-item>
        <el-form-item label="正文" required>
          <el-input
            v-model="form.content"
            type="textarea"
            :rows="10"
            maxlength="50000"
            show-word-limit
            placeholder="支持多行文本；保存后自动分块并生成向量索引"
          />
        </el-form-item>
        <el-form-item label="来源链接">
          <el-input v-model="form.sourceUrl" maxlength="500" placeholder="留空则按文档类型生成默认来源链接" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button :disabled="saving" @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="submitDoc">保存</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="evalVisible" title="知识库检索评估" width="760px">
      <div v-if="evalLoading" class="table-loading">
        <el-skeleton animated :rows="5" />
      </div>
      <div v-else-if="evalError" class="state-card error-state compact">
        <p>{{ evalError }}</p>
      </div>
      <template v-else-if="evalReport">
        <div class="eval-summary">
          通过 <strong>{{ evalReport.passed }}</strong> / {{ evalReport.total }} 条评估用例，
          通过率 <strong>{{ (evalReport.passRate * 100).toFixed(1) }}%</strong>
        </div>
        <el-table :data="evalReport.cases" style="width: 100%">
          <el-table-column prop="query" label="问题" min-width="170" />
          <el-table-column prop="docType" label="知识类型" width="130" />
          <el-table-column prop="expectedTitleContains" label="期望标题包含" min-width="170" />
          <el-table-column label="结果" width="90" align="center">
            <template #default="{ row }">
              <span class="status-pill" :class="row.passed ? 'status-onsale' : 'status-offshelf'">
                {{ row.passed ? '通过' : '未通过' }}
              </span>
            </template>
          </el-table-column>
          <el-table-column label="耗时" width="80" align="right">
            <template #default="{ row }">{{ row.latencyMs }}ms</template>
          </el-table-column>
        </el-table>
      </template>
    </el-dialog>

    <el-dialog v-model="logsVisible" title="知识检索日志（最近 50 条）" width="900px">
      <div v-if="logsLoading" class="table-loading">
        <el-skeleton animated :rows="6" />
      </div>
      <div v-else-if="logsError" class="state-card error-state compact">
        <p>{{ logsError }}</p>
      </div>
      <template v-else>
        <el-table :data="logs" empty-text="暂无检索日志" max-height="460" style="width: 100%">
          <el-table-column prop="queryText" label="检索词" min-width="160" />
          <el-table-column prop="rewrittenQuery" label="改写后查询" min-width="220" show-overflow-tooltip />
          <el-table-column prop="docType" label="类型" width="130" />
          <el-table-column prop="hitCount" label="命中" width="70" align="center" />
          <el-table-column label="最高分" width="86" align="right">
            <template #default="{ row }">{{ scoreText(row.topScore) }}</template>
          </el-table-column>
          <el-table-column label="耗时" width="80" align="right">
            <template #default="{ row }">{{ row.latencyMs }}ms</template>
          </el-table-column>
          <el-table-column label="时间" width="156">
            <template #default="{ row }">{{ formatDateTime(row.createdAt) }}</template>
          </el-table-column>
        </el-table>
      </template>
    </el-dialog>

    <el-dialog v-model="feedbackVisible" title="AI 回答用户反馈（最近 100 条）" width="860px">
      <div v-if="feedbackLoading" class="table-loading">
        <el-skeleton animated :rows="6" />
      </div>
      <div v-else-if="feedbackError" class="state-card error-state compact">
        <p>{{ feedbackError }}</p>
      </div>
      <template v-else>
        <el-table :data="feedbackRows" empty-text="暂无用户反馈" max-height="460" style="width: 100%">
          <el-table-column label="评价" width="76" align="center">
            <template #default="{ row }">
              <span class="status-pill" :class="row.rating === 'UP' ? 'status-onsale' : 'status-offshelf'">
                {{ row.rating === 'UP' ? '👍 赞' : '👎 踩' }}
              </span>
            </template>
          </el-table-column>
          <el-table-column prop="reason" label="原因" width="150">
            <template #default="{ row }">{{ row.reason || '—' }}</template>
          </el-table-column>
          <el-table-column prop="comment" label="补充说明" min-width="180">
            <template #default="{ row }">{{ row.comment || '—' }}</template>
          </el-table-column>
          <el-table-column prop="messageContent" label="回答内容" min-width="240" show-overflow-tooltip />
          <el-table-column label="时间" width="150">
            <template #default="{ row }">{{ formatDateTime(row.updatedAt || row.createdAt) }}</template>
          </el-table-column>
        </el-table>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.head-actions {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.ai-stats-card {
  padding: 16px 18px;
  margin-bottom: 14px;
}

.stats-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 10px;
}

.stats-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(150px, 1fr));
  gap: 10px;
}

.stat-item {
  display: flex;
  flex-direction: column;
  gap: 3px;
  padding: 10px 12px;
  border: 1px solid #f3e4d9;
  border-radius: 10px;
  background: #fffdfb;
}

.stat-item span {
  color: #9a877c;
  font-size: 12px;
}

.stat-item strong {
  color: #2c2320;
  font-size: 16px;
}

.stat-item small {
  color: #a39085;
  font-size: 11px;
}

.stats-tools {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px;
  margin-top: 10px;
  font-size: 12px;
}

.tool-chip {
  padding: 2px 8px;
  border-radius: 999px;
  background: #fff4eb;
  color: #b4531c;
}

.doc-cell {
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.doc-cell span {
  color: #9a877c;
  font-size: 12px;
}

.template-tag {
  margin-left: 4px;
  padding: 1px 6px;
  border-radius: 999px;
  background: #fff1e6;
  color: #c24a14;
  font-size: 11px;
}

.eval-summary {
  margin-bottom: 12px;
  color: #5b4b42;
  font-size: 13px;
}
</style>
