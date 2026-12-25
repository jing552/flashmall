<script setup lang="ts">
import { nextTick, onMounted, reactive, ref } from 'vue'
import { ElMessage, type FormInstance, type FormRules } from 'element-plus'
import { getErrorMessage } from '../../api/http'
import {
  createAddressApi,
  deleteAddressApi,
  listAddressesApi,
  setDefaultAddressApi,
  updateAddressApi,
} from '../../api/user'
import { confirmDialog } from '../../utils/dialog'
import type { AddressPayload, AddressView } from '../../types'

const addresses = ref<AddressView[]>([])
const loading = ref(false)
const loaded = ref(false)
const errorMessage = ref('')
const actingId = ref<number | null>(null)

let requestSeq = 0

async function loadAddresses(showLoading = true) {
  const seq = ++requestSeq
  if (showLoading) {
    loading.value = true
  }
  errorMessage.value = ''
  try {
    const data = await listAddressesApi()
    if (seq !== requestSeq) return
    addresses.value = data
    loaded.value = true
  } catch (error) {
    if (seq !== requestSeq) return
    addresses.value = []
    loaded.value = true
    errorMessage.value = getErrorMessage(error, '收货地址加载失败，请稍后重试')
  } finally {
    if (seq === requestSeq) loading.value = false
  }
}

onMounted(() => {
  void loadAddresses()
})

const dialogVisible = ref(false)
const dialogMode = ref<'create' | 'edit'>('create')
const editingId = ref<number | null>(null)
const saving = ref(false)
const formRef = ref<FormInstance>()
const form = reactive({
  receiverName: '',
  receiverPhone: '',
  receiverAddress: '',
  tag: '',
  isDefault: false,
})

const rules: FormRules = {
  receiverName: [
    { required: true, whitespace: true, message: '请输入收货人姓名', trigger: 'blur' },
    { max: 50, message: '收货人姓名不能超过 50 个字符，请精简一下', trigger: 'blur' },
  ],
  receiverPhone: [
    { required: true, message: '请输入联系电话', trigger: 'blur' },
    {
      pattern: /^[0-9+\- ]{6,20}$/,
      message: '请填写正确的联系电话（6-20 位数字、+、- 或空格）',
      trigger: 'blur',
    },
  ],
  receiverAddress: [
    { required: true, whitespace: true, message: '请输入收货地址', trigger: 'blur' },
    { max: 255, message: '收货地址不能超过 255 个字符，请精简一下', trigger: 'blur' },
  ],
  tag: [{ max: 20, message: '地址标签不能超过 20 个字符，请精简一下', trigger: 'blur' }],
}

function openCreate() {
  dialogMode.value = 'create'
  editingId.value = null
  form.receiverName = ''
  form.receiverPhone = ''
  form.receiverAddress = ''
  form.tag = ''
  form.isDefault = false
  dialogVisible.value = true
  nextTick(() => formRef.value?.clearValidate())
}

function openEdit(address: AddressView) {
  dialogMode.value = 'edit'
  editingId.value = address.id
  form.receiverName = address.receiverName
  form.receiverPhone = address.receiverPhone
  form.receiverAddress = address.receiverAddress
  form.tag = address.tag ?? ''
  form.isDefault = address.isDefault
  dialogVisible.value = true
  nextTick(() => formRef.value?.clearValidate())
}

async function saveAddress() {
  if (saving.value) return
  const valid = await formRef.value?.validate().catch(() => false)
  if (!valid) return
  const payload: AddressPayload = {
    receiverName: form.receiverName.trim(),
    receiverPhone: form.receiverPhone.trim(),
    receiverAddress: form.receiverAddress.trim(),
    tag: form.tag.trim(),
    isDefault: form.isDefault,
  }
  saving.value = true
  try {
    if (dialogMode.value === 'create') {
      await createAddressApi(payload)
      ElMessage.success('收货地址已添加')
    } else {
      if (editingId.value === null) return
      await updateAddressApi(editingId.value, payload)
      ElMessage.success('收货地址已更新')
    }
    dialogVisible.value = false
    await loadAddresses(false)
  } catch (error) {
    ElMessage.error(
      getErrorMessage(error, dialogMode.value === 'create' ? '添加地址失败，请稍后重试' : '更新地址失败，请稍后重试'),
    )
  } finally {
    saving.value = false
  }
}

async function handleSetDefault(address: AddressView) {
  if (actingId.value !== null) return
  actingId.value = address.id
  try {
    await setDefaultAddressApi(address.id)
    ElMessage.success('已设为默认收货地址')
    await loadAddresses(false)
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '设置默认地址失败，请稍后重试'))
  } finally {
    actingId.value = null
  }
}

async function handleDelete(address: AddressView) {
  if (actingId.value !== null) return
  const ok = await confirmDialog(
    `确定删除收货地址「${address.receiverName} ${address.receiverAddress}」吗？`,
    '删除收货地址',
    'warning',
  )
  if (!ok) return
  actingId.value = address.id
  try {
    await deleteAddressApi(address.id)
    ElMessage.success('收货地址已删除')
    await loadAddresses(false)
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '删除地址失败，请稍后重试'))
  } finally {
    actingId.value = null
  }
}
</script>

<template>
  <div class="address-view">
    <div class="panel-head">
      <div>
        <h2>收货地址</h2>
        <p class="muted">最多可保存 20 个常用收货地址，结算时可直接选择</p>
      </div>
      <el-button type="primary" round @click="openCreate">+ 新增地址</el-button>
    </div>

    <div v-if="errorMessage" class="state-card error-state compact">
      <div class="state-icon">⚠️</div>
      <h3>收货地址加载失败</h3>
      <p>{{ errorMessage }}</p>
      <el-button type="primary" round @click="loadAddresses()">重新加载</el-button>
    </div>

    <div v-else-if="loading && !loaded" class="fm-card panel-card">
      <el-skeleton animated :rows="5" />
    </div>

    <div v-else-if="addresses.length === 0" class="state-card empty-state">
      <div class="state-icon">📍</div>
      <h3>还没有收货地址</h3>
      <p>添加常用地址后，下单结算时可以一键选择</p>
      <el-button type="primary" round @click="openCreate">新增地址</el-button>
    </div>

    <div v-else v-loading="loading" class="address-grid">
      <article
        v-for="address in addresses"
        :key="address.id"
        class="fm-card address-card"
        :class="{ 'is-default': address.isDefault }"
      >
        <div class="address-top">
          <div class="address-person">
            <strong>{{ address.receiverName }}</strong>
            <span>{{ address.receiverPhone }}</span>
          </div>
          <div class="address-badges">
            <span v-if="address.isDefault" class="default-badge">默认地址</span>
            <span v-if="address.tag" class="tag-badge">{{ address.tag }}</span>
          </div>
        </div>
        <p class="address-text">{{ address.receiverAddress }}</p>
        <div class="address-actions">
          <el-button
            v-if="!address.isDefault"
            size="small"
            round
            plain
            type="primary"
            :loading="actingId === address.id"
            :disabled="actingId !== null"
            @click="handleSetDefault(address)"
          >
            设为默认
          </el-button>
          <span v-else class="default-hint">✓ 结算时优先使用</span>
          <div class="address-actions-right">
            <el-button size="small" round :disabled="actingId !== null" @click="openEdit(address)">编辑</el-button>
            <el-button
              size="small"
              round
              plain
              type="danger"
              :loading="actingId === address.id"
              :disabled="actingId !== null"
              @click="handleDelete(address)"
            >
              删除
            </el-button>
          </div>
        </div>
      </article>
    </div>

    <el-dialog
      v-model="dialogVisible"
      :title="dialogMode === 'create' ? '新增收货地址' : '编辑收货地址'"
      width="560px"
      :close-on-click-modal="false"
      :show-close="!saving"
    >
      <el-form ref="formRef" :model="form" :rules="rules" label-position="top" @submit.prevent>
        <div class="dialog-row">
          <el-form-item label="收货人" prop="receiverName">
            <el-input v-model="form.receiverName" maxlength="50" placeholder="请输入收货人姓名" />
          </el-form-item>
          <el-form-item label="联系电话" prop="receiverPhone">
            <el-input v-model="form.receiverPhone" maxlength="20" placeholder="手机号或联系电话" />
          </el-form-item>
        </div>
        <el-form-item label="收货地址" prop="receiverAddress">
          <el-input
            v-model="form.receiverAddress"
            type="textarea"
            :rows="3"
            maxlength="255"
            show-word-limit
            resize="none"
            placeholder="请输入省市区及详细地址"
          />
        </el-form-item>
        <el-form-item label="地址标签（选填）" prop="tag">
          <el-input v-model="form.tag" maxlength="20" placeholder="如：家、公司、学校" />
        </el-form-item>
        <el-form-item label="设为默认地址">
          <el-switch v-model="form.isDefault" />
          <span class="form-tip">默认地址会在结算页优先展示</span>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button :disabled="saving" @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="saveAddress">
          {{ dialogMode === 'create' ? '保存地址' : '保存修改' }}
        </el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.address-view {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.panel-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
}

.panel-head h2 {
  margin: 0;
  color: #2c2320;
  font-size: 19px;
}

.panel-head p {
  margin: 5px 0 0;
}

.panel-card {
  padding: 22px;
}

.address-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 14px;
  min-height: 80px;
}

.address-card {
  display: flex;
  flex-direction: column;
  gap: 10px;
  padding: 18px 18px 14px;
  border-width: 1px;
  transition: border-color 0.18s ease, box-shadow 0.18s ease;
}

.address-card.is-default {
  border-color: #f7b59c;
  box-shadow: 0 6px 18px rgba(244, 81, 30, 0.08);
}

.address-top {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 8px;
}

.address-person {
  display: flex;
  align-items: baseline;
  flex-wrap: wrap;
  gap: 6px 10px;
  min-width: 0;
}

.address-person strong {
  color: #2c2320;
  font-size: 15px;
}

.address-person span {
  color: #8a7f78;
  font-size: 13px;
}

.address-badges {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px;
  flex: 0 0 auto;
}

.default-badge,
.tag-badge {
  padding: 2px 8px;
  border-radius: 999px;
  font-size: 11px;
  font-weight: 700;
  white-space: nowrap;
}

.default-badge {
  background: linear-gradient(135deg, #ff7a2f, #f4511e);
  color: #fff;
}

.tag-badge {
  background: #fff3ec;
  color: #d9531e;
}

.address-text {
  margin: 0;
  flex: 1;
  color: #5c4a40;
  font-size: 14px;
  line-height: 1.7;
  word-break: break-word;
}

.address-actions {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 8px;
  padding-top: 10px;
  border-top: 1px dashed #f0e5de;
}

.address-actions-right {
  display: flex;
  align-items: center;
  gap: 6px;
  margin-left: auto;
}

.address-actions .el-button + .el-button {
  margin-left: 0;
}

.default-hint {
  color: #4b9a5c;
  font-size: 12px;
  font-weight: 600;
}

.dialog-row {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 12px;
}

.form-tip {
  margin-left: 10px;
  color: #9a8f88;
  font-size: 12px;
}

@media (max-width: 760px) {
  .address-grid {
    grid-template-columns: 1fr;
  }

  .dialog-row {
    grid-template-columns: 1fr;
    gap: 0;
  }
}
</style>
