<script setup lang="ts">
import { computed, nextTick, onMounted, reactive, ref } from 'vue'
import { ElMessage, type FormInstance, type FormRules } from 'element-plus'
import {
  adminCreateSiteContentApi,
  adminDeleteSiteContentApi,
  adminListSiteContentsApi,
  adminSetSiteContentStatusApi,
  adminUpdateSiteContentApi,
  type SiteContentPayload,
} from '../../api/content'
import { getErrorMessage } from '../../api/http'
import ProductImage from '../../components/ProductImage.vue'
import { confirmDialog } from '../../utils/dialog'
import { formatDateTime } from '../../utils/format'
import type { SiteContent } from '../../types'

const PAGE_SIZE = 10

const typeOptions: Array<{ value: SiteContentPayload['type']; label: string; desc: string }> = [
  { value: 'BANNER', label: '首页 Banner', desc: '展示在商城首页顶部轮播图' },
  { value: 'ANNOUNCEMENT', label: '顶部公告', desc: '展示在商城顶部公告条，点击查看全文' },
  { value: 'POPUP', label: '欢迎弹窗', desc: '买家进入商城时弹出，每天展示一次' },
]

const typeMeta: Record<string, { label: string; className: string; icon: string }> = {
  BANNER: { label: '首页 Banner', className: 'type-banner', icon: '🖼️' },
  ANNOUNCEMENT: { label: '顶部公告', className: 'type-announcement', icon: '📢' },
  POPUP: { label: '欢迎弹窗', className: 'type-popup', icon: '🎁' },
}

function metaOf(type: string) {
  return typeMeta[type] ?? { label: type, className: '', icon: '📄' }
}

const filters = reactive<{
  type: '' | SiteContentPayload['type']
  keyword: string
  enabled: '' | 'true' | 'false'
}>({
  type: '',
  keyword: '',
  enabled: '',
})
const applied = reactive<{
  type: '' | SiteContentPayload['type']
  keyword: string
  enabled: '' | 'true' | 'false'
}>({
  type: '',
  keyword: '',
  enabled: '',
})

const contents = ref<SiteContent[]>([])
const total = ref(0)
const page = ref(1)
const loading = ref(false)
const loaded = ref(false)
const errorMessage = ref('')
const statusBusyId = ref<number | null>(null)

let requestSeq = 0

async function loadContents() {
  const seq = ++requestSeq
  if (contents.value.length === 0) loaded.value = false
  loading.value = true
  errorMessage.value = ''
  try {
    const result = await adminListSiteContentsApi({
      page: page.value,
      size: PAGE_SIZE,
      ...(applied.type ? { type: applied.type } : {}),
      ...(applied.keyword ? { keyword: applied.keyword } : {}),
      ...(applied.enabled === 'true'
        ? { enabled: true }
        : applied.enabled === 'false'
          ? { enabled: false }
          : {}),
    })
    if (seq !== requestSeq) return
    contents.value = result.records
    total.value = result.total
    loaded.value = true
    if (result.records.length === 0 && result.total > 0 && page.value > 1) {
      page.value = Math.max(1, Math.ceil(result.total / PAGE_SIZE))
      void loadContents()
    }
  } catch (error) {
    if (seq !== requestSeq) return
    contents.value = []
    total.value = 0
    loaded.value = true
    errorMessage.value = getErrorMessage(error, '内容列表加载失败，请稍后重试')
  } finally {
    if (seq === requestSeq) loading.value = false
  }
}

onMounted(() => {
  void loadContents()
})

function handleSearch() {
  applied.type = filters.type
  applied.keyword = filters.keyword.trim()
  applied.enabled = filters.enabled
  page.value = 1
  void loadContents()
}

function handleReset() {
  filters.type = ''
  filters.keyword = ''
  filters.enabled = ''
  applied.type = ''
  applied.keyword = ''
  applied.enabled = ''
  page.value = 1
  void loadContents()
}

function handlePageChange(nextPage: number) {
  page.value = nextPage
  void loadContents()
}

// ---------- 新建 / 编辑 ----------
const dialogVisible = ref(false)
const dialogMode = ref<'create' | 'edit'>('create')
const editingId = ref<number | null>(null)
const saving = ref(false)
const formRef = ref<FormInstance>()
const form = reactive<{
  type: SiteContentPayload['type']
  title: string
  subtitle: string
  content: string
  imageUrl: string
  linkUrl: string
  linkText: string
  sortOrder: number | undefined
  enabled: boolean
  startAt: string
  endAt: string
}>({
  type: 'BANNER',
  title: '',
  subtitle: '',
  content: '',
  imageUrl: '',
  linkUrl: '',
  linkText: '',
  sortOrder: 0,
  enabled: true,
  startAt: '',
  endAt: '',
})

const currentTypeDesc = computed(
  () => typeOptions.find((item) => item.value === form.type)?.desc ?? '',
)

const formRules = computed<FormRules>(() => ({
  type: [{ required: true, message: '请选择内容类型', trigger: 'change' }],
  title: [
    { required: true, whitespace: true, message: '请输入标题', trigger: 'blur' },
    { max: 100, message: '标题不能超过 100 个字符', trigger: 'blur' },
  ],
  subtitle: [{ max: 150, message: '副标题不能超过 150 个字符', trigger: 'blur' }],
  content:
    form.type === 'BANNER'
      ? [{ max: 2000, message: '内容不能超过 2000 个字符', trigger: 'blur' }]
      : [
          { required: true, whitespace: true, message: '请输入公告/弹窗正文', trigger: 'blur' },
          { max: 2000, message: '内容不能超过 2000 个字符', trigger: 'blur' },
        ],
  imageUrl: [
    { max: 500, message: '图片地址不能超过 500 个字符', trigger: 'blur' },
    {
      validator: (_rule, value: string, callback) => {
        const text = (value ?? '').trim()
        if (!text || /^(\/|https?:\/\/)/.test(text)) callback()
        else callback(new Error('图片地址需以 /、http:// 或 https:// 开头'))
      },
      trigger: 'blur',
    },
  ],
  linkUrl: [
    { max: 255, message: '链接地址不能超过 255 个字符', trigger: 'blur' },
    {
      validator: (_rule, value: string, callback) => {
        const text = (value ?? '').trim()
        if (!text || /^(\/|https?:\/\/)/.test(text)) callback()
        else callback(new Error('链接需以 /、http:// 或 https:// 开头'))
      },
      trigger: 'blur',
    },
  ],
  linkText: [{ max: 30, message: '链接文字不能超过 30 个字符', trigger: 'blur' }],
  sortOrder: [
    { required: true, type: 'number', message: '请输入排序值', trigger: 'change' },
    { type: 'number', min: 0, max: 9999, message: '排序值需在 0-9999 之间', trigger: 'change' },
  ],
}))

function openCreate() {
  dialogMode.value = 'create'
  editingId.value = null
  Object.assign(form, {
    type: 'BANNER',
    title: '',
    subtitle: '',
    content: '',
    imageUrl: '',
    linkUrl: '',
    linkText: '',
    sortOrder: 0,
    enabled: true,
    startAt: '',
    endAt: '',
  })
  dialogVisible.value = true
  nextTick(() => formRef.value?.clearValidate())
}

function openEdit(content: SiteContent) {
  dialogMode.value = 'edit'
  editingId.value = content.id
  Object.assign(form, {
    type: (content.type as SiteContentPayload['type']) || 'BANNER',
    title: content.title,
    subtitle: content.subtitle ?? '',
    content: content.content ?? '',
    imageUrl: content.imageUrl ?? '',
    linkUrl: content.linkUrl ?? '',
    linkText: content.linkText ?? '',
    sortOrder: Number(content.sortOrder ?? 0),
    enabled: Boolean(content.enabled),
    startAt: content.startAt ? content.startAt.slice(0, 19) : '',
    endAt: content.endAt ? content.endAt.slice(0, 19) : '',
  })
  dialogVisible.value = true
  nextTick(() => formRef.value?.clearValidate())
}

async function submitContent() {
  if (saving.value) return
  const valid = await formRef.value?.validate().catch(() => false)
  if (!valid) return
  if (form.sortOrder == null) return
  if (form.startAt && form.endAt && form.startAt > form.endAt) {
    ElMessage.warning('开始时间不能晚于结束时间')
    return
  }
  const payload: SiteContentPayload = {
    type: form.type,
    title: form.title.trim(),
    subtitle: form.subtitle.trim(),
    content: form.type === 'BANNER' ? form.content.trim() : form.content.trim(),
    imageUrl: form.imageUrl.trim(),
    linkUrl: form.linkUrl.trim(),
    linkText: form.linkText.trim(),
    sortOrder: Number(form.sortOrder),
    enabled: form.enabled,
    startAt: form.startAt || null,
    endAt: form.endAt || null,
  }
  saving.value = true
  try {
    if (dialogMode.value === 'create') {
      await adminCreateSiteContentApi(payload)
      ElMessage.success('内容已创建')
      page.value = 1
    } else {
      if (editingId.value === null) return
      await adminUpdateSiteContentApi(editingId.value, payload)
      ElMessage.success('内容已更新')
    }
    dialogVisible.value = false
    await loadContents()
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '保存失败，请稍后重试'))
  } finally {
    saving.value = false
  }
}

async function handleToggleStatus(content: SiteContent) {
  if (statusBusyId.value !== null) return
  statusBusyId.value = content.id
  try {
    const nextEnabled = !content.enabled
    await adminSetSiteContentStatusApi(content.id, nextEnabled)
    ElMessage.success(nextEnabled ? '已启用，将在前台展示' : '已停用')
    await loadContents()
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '修改状态失败，请稍后重试'))
  } finally {
    statusBusyId.value = null
  }
}

async function handleDelete(content: SiteContent) {
  const ok = await confirmDialog(
    `确定删除「${content.title}」吗？删除后前台将不再展示该内容。`,
    '删除内容',
    'warning',
  )
  if (!ok) return
  try {
    await adminDeleteSiteContentApi(content.id)
    ElMessage.success('内容已删除')
    await loadContents()
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '删除失败，请稍后重试'))
  }
}
</script>

<template>
  <div class="admin-page">
    <div class="admin-page-head">
      <div>
        <h2>内容运营</h2>
        <p>管理首页 Banner、顶部公告与欢迎弹窗，支持启停、排序和生效时间范围</p>
      </div>
      <el-button type="primary" round @click="openCreate">+ 新建内容</el-button>
    </div>

    <div class="fm-card admin-filter-card">
      <el-form :inline="true" class="filter-form" @submit.prevent>
        <el-form-item label="内容类型">
          <el-select v-model="filters.type" placeholder="全部类型" clearable style="width: 150px">
            <el-option
              v-for="option in typeOptions"
              :key="option.value"
              :label="option.label"
              :value="option.value"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="状态">
          <el-select v-model="filters.enabled" placeholder="全部状态" clearable style="width: 130px">
            <el-option label="启用中" value="true" />
            <el-option label="已停用" value="false" />
          </el-select>
        </el-form-item>
        <el-form-item label="关键字">
          <el-input
            v-model="filters.keyword"
            placeholder="标题 / 副标题 / 正文"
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
      <h3>内容列表加载失败</h3>
      <p>{{ errorMessage }}</p>
      <el-button type="primary" round @click="loadContents">重新加载</el-button>
    </div>

    <div v-else class="fm-card admin-table-card">
      <div v-if="loading && !loaded" class="table-loading">
        <el-skeleton animated :rows="6" />
      </div>
      <template v-else>
        <div class="table-scroll">
          <el-table v-loading="loading" :data="contents" empty-text="暂无内容配置" style="width: 100%">
            <el-table-column label="类型" width="120">
              <template #default="{ row }">
                <span class="content-type-tag" :class="metaOf(row.type).className">
                  {{ metaOf(row.type).icon }} {{ metaOf(row.type).label }}
                </span>
              </template>
            </el-table-column>
            <el-table-column label="内容" min-width="240">
              <template #default="{ row }">
                <div class="content-cell">
                  <strong>{{ row.title }}</strong>
                  <span>{{ row.subtitle || row.content || '—' }}</span>
                  <small v-if="row.startAt || row.endAt" class="content-time-range">
                    生效：{{ row.startAt ? formatDateTime(row.startAt) : '立即' }} ~
                    {{ row.endAt ? formatDateTime(row.endAt) : '长期' }}
                  </small>
                </div>
              </template>
            </el-table-column>
            <el-table-column label="图片" width="120">
              <template #default="{ row }">
                <div v-if="row.imageUrl" class="content-thumb">
                  <ProductImage :src="row.imageUrl" :alt="row.title" />
                </div>
                <span v-else class="muted">无图</span>
              </template>
            </el-table-column>
            <el-table-column label="跳转链接" min-width="170">
              <template #default="{ row }">
                <div v-if="row.linkUrl" class="content-link">
                  <strong>{{ row.linkText || '查看详情' }}</strong>
                  <span>{{ row.linkUrl }}</span>
                </div>
                <span v-else class="muted">—</span>
              </template>
            </el-table-column>
            <el-table-column label="排序" width="76" align="center">
              <template #default="{ row }">{{ row.sortOrder }}</template>
            </el-table-column>
            <el-table-column label="状态" width="96" align="center">
              <template #default="{ row }">
                <span class="status-pill" :class="row.enabled ? 'status-onsale' : 'status-offshelf'">
                  {{ row.enabled ? '启用中' : '已停用' }}
                </span>
              </template>
            </el-table-column>
            <el-table-column label="更新时间" min-width="154">
              <template #default="{ row }">{{ formatDateTime(row.updatedAt) }}</template>
            </el-table-column>
            <el-table-column label="操作" width="200" fixed="right">
              <template #default="{ row }">
                <div class="row-actions">
                  <el-button link type="primary" @click="openEdit(row as SiteContent)">编辑</el-button>
                  <el-button
                    link
                    type="primary"
                    :loading="statusBusyId === row.id"
                    :disabled="statusBusyId !== null"
                    @click="handleToggleStatus(row as SiteContent)"
                  >
                    {{ row.enabled ? '停用' : '启用' }}
                  </el-button>
                  <el-button link type="danger" @click="handleDelete(row as SiteContent)">删除</el-button>
                </div>
              </template>
            </el-table-column>
          </el-table>
        </div>

        <div v-if="total > 0" class="admin-pagination">
          <span class="muted">共 {{ total }} 条内容</span>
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
      :title="dialogMode === 'create' ? '新建内容' : '编辑内容'"
      width="640px"
      :close-on-click-modal="false"
      :show-close="!saving"
    >
      <el-form ref="formRef" :model="form" :rules="formRules" label-width="96px" @submit.prevent>
        <el-form-item label="内容类型" prop="type">
          <el-select v-model="form.type" style="width: 100%">
            <el-option
              v-for="option in typeOptions"
              :key="option.value"
              :label="option.label"
              :value="option.value"
            />
          </el-select>
          <div class="form-hint">{{ currentTypeDesc }}</div>
        </el-form-item>

        <el-form-item label="标题" prop="title">
          <el-input v-model="form.title" maxlength="100" show-word-limit placeholder="请输入展示标题" />
        </el-form-item>

        <el-form-item label="副标题" prop="subtitle">
          <el-input
            v-model="form.subtitle"
            maxlength="150"
            show-word-limit
            placeholder="选填，首页 Banner 副标题或说明"
          />
        </el-form-item>

        <el-form-item label="正文内容" prop="content">
          <el-input
            v-model="form.content"
            type="textarea"
            :rows="4"
            maxlength="2000"
            show-word-limit
            :placeholder="
              form.type === 'BANNER'
                ? '选填，Banner 已使用副标题与图片展示'
                : '必填，展示在公告详情或欢迎弹窗中'
            "
          />
        </el-form-item>

        <el-form-item label="图片地址" prop="imageUrl">
          <el-input
            v-model="form.imageUrl"
            maxlength="500"
            placeholder="选填，如 /demo-products/keyboard.jpg 或 https://..."
          />
          <div v-if="form.imageUrl" class="image-preview">
            <ProductImage :src="form.imageUrl" alt="图片预览" />
          </div>
        </el-form-item>

        <el-form-item label="链接地址" prop="linkUrl">
          <el-input
            v-model="form.linkUrl"
            maxlength="255"
            placeholder="选填，如 /products/1、/messages 或 https://..."
          />
        </el-form-item>

        <el-form-item label="链接文字" prop="linkText">
          <el-input v-model="form.linkText" maxlength="30" placeholder="选填，如 立即查看、去逛逛" />
        </el-form-item>

        <el-form-item label="排序值" prop="sortOrder">
          <el-input-number
            v-model="form.sortOrder"
            :min="0"
            :max="9999"
            :precision="0"
            controls-position="right"
            style="width: 180px"
          />
          <span class="form-hint inline">数字越小越靠前</span>
        </el-form-item>

        <el-form-item label="生效时间">
          <div class="time-range">
            <el-date-picker
              v-model="form.startAt"
              type="datetime"
              value-format="YYYY-MM-DDTHH:mm:ss"
              format="YYYY-MM-DD HH:mm"
              placeholder="开始时间（选填）"
              clearable
              style="width: 210px"
            />
            <span class="muted">至</span>
            <el-date-picker
              v-model="form.endAt"
              type="datetime"
              value-format="YYYY-MM-DDTHH:mm:ss"
              format="YYYY-MM-DD HH:mm"
              placeholder="结束时间（选填）"
              clearable
              style="width: 210px"
            />
          </div>
          <div class="form-hint">不填写表示立即生效并长期展示</div>
        </el-form-item>

        <el-form-item label="启用状态">
          <el-switch v-model="form.enabled" active-text="启用" inactive-text="停用" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button :disabled="saving" @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="submitContent">
          {{ dialogMode === 'create' ? '创建内容' : '保存修改' }}
        </el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.content-type-tag {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  padding: 3px 9px;
  border-radius: 999px;
  background: #f6f1ee;
  color: #7c716a;
  font-size: 12px;
  font-weight: 600;
  white-space: nowrap;
}

.content-type-tag.type-banner {
  background: #fff1e8;
  color: #d9531e;
}

.content-type-tag.type-announcement {
  background: #eaf2ff;
  color: #2f6fd6;
}

.content-type-tag.type-popup {
  background: #e9f6ee;
  color: #2f9a55;
}

.content-cell {
  display: flex;
  flex-direction: column;
  gap: 3px;
  min-width: 0;
}

.content-cell strong {
  overflow: hidden;
  color: #2c2320;
  font-size: 14px;
  white-space: nowrap;
  text-overflow: ellipsis;
}

.content-cell span {
  display: -webkit-box;
  overflow: hidden;
  color: #7c716a;
  font-size: 12px;
  line-height: 1.55;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  word-break: break-word;
}

.content-time-range {
  color: #a39891;
  font-size: 11px;
}

.content-thumb {
  width: 84px;
  height: 54px;
  border-radius: 9px;
  overflow: hidden;
  border: 1px solid #f0e6df;
}

.content-link {
  display: flex;
  flex-direction: column;
  gap: 2px;
  min-width: 0;
}

.content-link strong {
  color: #3a302b;
  font-size: 12px;
}

.content-link span {
  overflow: hidden;
  color: #9a8f88;
  font-family: 'Consolas', 'Courier New', monospace;
  font-size: 11px;
  white-space: nowrap;
  text-overflow: ellipsis;
}

.row-actions {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 2px 10px;
}

.form-hint {
  margin-top: 4px;
  color: #9a8f88;
  font-size: 12px;
  line-height: 1.5;
}

.form-hint.inline {
  margin-top: 0;
  margin-left: 10px;
}

.image-preview {
  width: 150px;
  height: 96px;
  margin-top: 8px;
  border: 1px solid #f0e6df;
  border-radius: 10px;
  overflow: hidden;
}

.time-range {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
}
</style>
