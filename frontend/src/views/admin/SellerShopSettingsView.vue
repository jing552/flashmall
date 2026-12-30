<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { ElMessage, type FormInstance, type FormRules } from 'element-plus'
import { getErrorMessage } from '../../api/http'
import { getSellerShopSettingsApi, updateSellerShopSettingsApi } from '../../api/returns'
import ImageUploadField from '../../components/ImageUploadField.vue'

const loading = ref(false)
const saving = ref(false)
const errorMessage = ref('')
const formRef = ref<FormInstance>()
const form = reactive({
  shopName: '',
  logoUrl: '',
  description: '',
  announcement: '',
  returnAddress: '',
  lowStockThreshold: 10,
})

const rules: FormRules = {
  logoUrl: [{ max: 500, message: 'Logo 地址不能超过 500 个字符', trigger: 'blur' }],
  description: [{ max: 255, message: '店铺简介不能超过 255 个字符', trigger: 'blur' }],
  announcement: [{ max: 500, message: '店铺公告不能超过 500 个字符', trigger: 'blur' }],
  returnAddress: [{ max: 255, message: '退货地址不能超过 255 个字符', trigger: 'blur' }],
  lowStockThreshold: [{ required: true, message: '请填写库存预警阈值', trigger: 'blur' }],
}

async function loadSettings() {
  loading.value = true
  errorMessage.value = ''
  try {
    const data = await getSellerShopSettingsApi()
    form.shopName = data.shopName || ''
    form.logoUrl = data.logoUrl || ''
    form.description = data.description || ''
    form.announcement = data.announcement || ''
    form.returnAddress = data.returnAddress || ''
    form.lowStockThreshold = Number(data.lowStockThreshold ?? 10)
  } catch (error) {
    errorMessage.value = getErrorMessage(error, '店铺设置加载失败，请稍后重试')
  } finally {
    loading.value = false
  }
}

async function saveSettings() {
  if (saving.value) return
  const valid = await formRef.value?.validate().catch(() => false)
  if (!valid) return
  saving.value = true
  try {
    const data = await updateSellerShopSettingsApi({
      logoUrl: form.logoUrl.trim(),
      description: form.description.trim(),
      announcement: form.announcement.trim(),
      returnAddress: form.returnAddress.trim(),
      lowStockThreshold: Number(form.lowStockThreshold),
    })
    form.shopName = data.shopName || form.shopName
    form.logoUrl = data.logoUrl || ''
    form.description = data.description || ''
    form.announcement = data.announcement || ''
    form.returnAddress = data.returnAddress || ''
    form.lowStockThreshold = Number(data.lowStockThreshold ?? 10)
    ElMessage.success('店铺设置已保存')
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '保存店铺设置失败，请稍后重试'))
  } finally {
    saving.value = false
  }
}

onMounted(() => {
  void loadSettings()
})
</script>

<template>
  <div class="admin-page">
    <div class="admin-page-head">
      <div>
        <h2>店铺设置</h2>
        <p>维护店铺 Logo、简介、公告、退货地址与库存预警阈值；买家可在店铺主页看到 Logo、简介与公告</p>
      </div>
      <el-button round :loading="loading" @click="loadSettings">刷新</el-button>
    </div>

    <div v-if="errorMessage" class="state-card error-state compact">
      <p>{{ errorMessage }}</p>
      <el-button type="primary" round @click="loadSettings">重新加载</el-button>
    </div>

    <div v-else class="fm-card shop-settings-card">
      <div v-if="loading" class="table-loading">
        <el-skeleton animated :rows="6" />
      </div>
      <el-form
        v-else
        ref="formRef"
        :model="form"
        :rules="rules"
        label-width="110px"
        class="shop-settings-form"
        @submit.prevent
      >
        <el-form-item label="店铺名称">
          <el-input :model-value="form.shopName" disabled />
        </el-form-item>
        <el-form-item label="店铺 Logo" prop="logoUrl">
          <ImageUploadField
            v-model="form.logoUrl"
            placeholder="选填，上传图片或填写可访问的 Logo 图片地址"
          />
        </el-form-item>
        <el-form-item label="店铺简介" prop="description">
          <el-input
            v-model="form.description"
            type="textarea"
            :rows="3"
            maxlength="255"
            show-word-limit
            placeholder="介绍店铺主营品类与特色"
          />
        </el-form-item>
        <el-form-item label="店铺公告" prop="announcement">
          <el-input
            v-model="form.announcement"
            type="textarea"
            :rows="3"
            maxlength="500"
            show-word-limit
            placeholder="展示在店铺主页顶部的公告，例如发货时间、活动说明等"
          />
        </el-form-item>
        <el-form-item label="退货地址" prop="returnAddress">
          <el-input
            v-model="form.returnAddress"
            type="textarea"
            :rows="2"
            maxlength="255"
            show-word-limit
            placeholder="买家退货申请通过后看到的寄回地址"
          />
        </el-form-item>
        <el-form-item label="库存预警阈值" prop="lowStockThreshold">
          <el-input-number
            v-model="form.lowStockThreshold"
            :min="0"
            :max="9999"
            :precision="0"
            controls-position="right"
            style="width: 180px"
          />
          <span class="settings-hint">SKU 库存小于等于该值时，会在消息通知中提醒补货，并在商品列表标记低库存</span>
        </el-form-item>
        <el-form-item>
          <el-button type="primary" round :loading="saving" data-testid="seller-shop-save" @click="saveSettings">
            保存设置
          </el-button>
        </el-form-item>
      </el-form>
    </div>
  </div>
</template>

<style scoped>
.shop-settings-card {
  padding: 20px;
  max-width: 820px;
}

.shop-settings-form {
  display: flex;
  flex-direction: column;
}

.settings-hint {
  margin-left: 12px;
  color: #9a877c;
  font-size: 12px;
  line-height: 1.5;
}
</style>
