<script setup lang="ts">
import { nextTick, onMounted, reactive, ref } from 'vue'
import { ElMessage, type FormInstance, type FormRules } from 'element-plus'
import { adminCreateCategoryApi, adminDeleteCategoryApi, adminUpdateCategoryApi } from '../../api/admin'
import { listCategoriesApi } from '../../api/catalog'
import { getErrorMessage } from '../../api/http'
import { confirmDialog } from '../../utils/dialog'
import type { Category } from '../../types'

const categories = ref<Category[]>([])
const loading = ref(false)
const loaded = ref(false)
const errorMessage = ref('')
const deletingId = ref<number | null>(null)

let requestSeq = 0

async function loadCategories() {
  const seq = ++requestSeq
  if (categories.value.length === 0) loaded.value = false
  loading.value = true
  errorMessage.value = ''
  try {
    const data = await listCategoriesApi()
    if (seq !== requestSeq) return
    categories.value = data
    loaded.value = true
  } catch (error) {
    if (seq !== requestSeq) return
    categories.value = []
    loaded.value = true
    errorMessage.value = getErrorMessage(error, '分类加载失败，请稍后重试')
  } finally {
    if (seq === requestSeq) loading.value = false
  }
}

onMounted(() => {
  void loadCategories()
})

const dialogVisible = ref(false)
const dialogMode = ref<'create' | 'edit'>('create')
const editingId = ref<number | null>(null)
const saving = ref(false)
const formRef = ref<FormInstance>()
const form = reactive<{ name: string; sortOrder: number | undefined }>({
  name: '',
  sortOrder: 0,
})

const rules: FormRules = {
  name: [
    { required: true, whitespace: true, message: '请输入分类名称', trigger: 'blur' },
    { max: 50, message: '分类名称不能超过 50 个字符', trigger: 'blur' },
  ],
  sortOrder: [
    { required: true, type: 'number', message: '请输入排序值', trigger: 'change' },
    { type: 'number', min: 0, max: 9999, message: '排序值需在 0 至 9999 之间', trigger: 'change' },
  ],
}

function openCreate() {
  dialogMode.value = 'create'
  editingId.value = null
  form.name = ''
  form.sortOrder = 0
  dialogVisible.value = true
  nextTick(() => formRef.value?.clearValidate())
}

function openEdit(category: Category) {
  dialogMode.value = 'edit'
  editingId.value = category.id
  form.name = category.name
  form.sortOrder = category.sortOrder
  dialogVisible.value = true
  nextTick(() => formRef.value?.clearValidate())
}

async function saveCategory() {
  if (saving.value) return
  const valid = await formRef.value?.validate().catch(() => false)
  if (!valid) return
  saving.value = true
  try {
    const payload = {
      name: form.name.trim(),
      sortOrder: Number(form.sortOrder ?? 0),
    }
    if (dialogMode.value === 'create') {
      await adminCreateCategoryApi(payload)
      ElMessage.success('分类已创建')
    } else {
      if (editingId.value === null) return
      await adminUpdateCategoryApi(editingId.value, payload)
      ElMessage.success('分类已更新')
    }
    dialogVisible.value = false
    await loadCategories()
  } catch (error) {
    ElMessage.error(getErrorMessage(error, dialogMode.value === 'create' ? '创建分类失败' : '更新分类失败'))
  } finally {
    saving.value = false
  }
}

async function handleDelete(category: Category) {
  if (deletingId.value !== null) return
  const ok = await confirmDialog(
    `确定删除分类「${category.name}」吗？该分类下存在商品时将无法删除。`,
    '删除分类',
    'warning',
  )
  if (!ok) return
  deletingId.value = category.id
  try {
    await adminDeleteCategoryApi(category.id)
    ElMessage.success('分类已删除')
    await loadCategories()
  } catch (error) {
    ElMessage.error({
      message: getErrorMessage(error, '删除分类失败，请稍后重试'),
      duration: 4000,
    })
  } finally {
    deletingId.value = null
  }
}
</script>

<template>
  <div class="admin-page">
    <div class="admin-page-head">
      <div>
        <h2>分类管理</h2>
        <p>维护商城商品分类与展示顺序，排序值越小越靠前</p>
      </div>
      <el-button type="primary" round @click="openCreate">+ 新增分类</el-button>
    </div>

    <div v-if="errorMessage" class="state-card error-state compact">
      <div class="state-icon">⚠️</div>
      <h3>分类加载失败</h3>
      <p>{{ errorMessage }}</p>
      <el-button type="primary" round @click="loadCategories">重新加载</el-button>
    </div>

    <div v-else class="fm-card admin-table-card">
      <div v-if="loading && !loaded" class="table-loading">
        <el-skeleton animated :rows="5" />
      </div>
      <template v-else>
        <div class="table-scroll">
          <el-table
            v-loading="loading"
            :data="categories"
            empty-text="暂无分类，点击右上角「新增分类」创建"
            style="width: 100%"
          >
            <el-table-column prop="sortOrder" label="排序值" width="110" align="center" />
            <el-table-column label="分类名称" min-width="220">
              <template #default="{ row }">
                <strong class="category-name">{{ row.name }}</strong>
              </template>
            </el-table-column>
            <el-table-column label="分类 ID" width="120" align="center">
              <template #default="{ row }">#{{ row.id }}</template>
            </el-table-column>
            <el-table-column label="操作" width="160" fixed="right">
              <template #default="{ row }">
                <el-button link type="primary" @click="openEdit(row as Category)">编辑</el-button>
                <el-button
                  link
                  type="danger"
                  :loading="deletingId === row.id"
                  :disabled="deletingId !== null"
                  @click="handleDelete(row as Category)"
                >
                  删除
                </el-button>
              </template>
            </el-table-column>
          </el-table>
        </div>
      </template>
    </div>

    <el-dialog
      v-model="dialogVisible"
      :title="dialogMode === 'create' ? '新增分类' : '编辑分类'"
      width="460px"
      :close-on-click-modal="false"
      :show-close="!saving"
    >
      <el-form ref="formRef" :model="form" :rules="rules" label-width="84px" @submit.prevent>
        <el-form-item label="分类名称" prop="name">
          <el-input v-model="form.name" maxlength="50" show-word-limit placeholder="请输入分类名称" />
        </el-form-item>
        <el-form-item label="排序值" prop="sortOrder">
          <el-input-number
            v-model="form.sortOrder"
            :min="0"
            :max="9999"
            :precision="0"
            :step="1"
            controls-position="right"
            style="width: 180px"
          />
          <span class="unit-text">越小越靠前</span>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button :disabled="saving" @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="saveCategory">
          {{ dialogMode === 'create' ? '创建分类' : '保存修改' }}
        </el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.category-name {
  color: #2c2320;
  font-size: 14px;
}

.unit-text {
  margin-left: 8px;
  color: #9a8f88;
  font-size: 13px;
}
</style>
