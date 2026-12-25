<script setup lang="ts">
import { reactive, ref, watch } from 'vue'
import { ElMessage, type FormInstance, type FormRules } from 'element-plus'
import { getErrorMessage } from '../api/http'
import { createReviewApi } from '../api/review'
import type { OrderItemView } from '../types'

const props = defineProps<{
  modelValue: boolean
  orderId: number
  item: OrderItemView | null
}>()

const emit = defineEmits<{
  'update:modelValue': [value: boolean]
  submitted: []
}>()

const formRef = ref<FormInstance>()
const form = reactive({
  rating: 5,
  content: '',
})
const submitting = ref(false)

const rules: FormRules = {
  rating: [
    { required: true, type: 'number', min: 1, max: 5, message: '请选择 1-5 星评分', trigger: 'change' },
  ],
  content: [
    { required: true, whitespace: true, message: '请填写评价内容', trigger: 'blur' },
    { max: 500, message: '评价内容不能超过 500 个字符，请精简一下', trigger: 'blur' },
  ],
}

watch(
  () => props.modelValue,
  (open) => {
    if (open) {
      form.rating = 5
      form.content = ''
      formRef.value?.clearValidate()
    }
  },
)

function handleVisibleChange(value: boolean) {
  if (!submitting.value) {
    emit('update:modelValue', value)
  }
}

async function submit() {
  if (submitting.value || !props.item) return
  const valid = await formRef.value?.validate().catch(() => false)
  if (!valid) return
  submitting.value = true
  try {
    await createReviewApi(props.orderId, props.item.id, {
      rating: form.rating,
      content: form.content.trim(),
    })
    ElMessage.success('评价成功')
    emit('submitted')
    emit('update:modelValue', false)
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '评价提交失败，请稍后重试'))
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <el-dialog
    :model-value="props.modelValue"
    :title="props.item ? `评价商品：${props.item.productName}` : '商品评价'"
    width="480px"
    :close-on-click-modal="!submitting"
    :close-on-press-escape="!submitting"
    :show-close="!submitting"
    @update:model-value="handleVisibleChange"
  >
    <el-form ref="formRef" :model="form" :rules="rules" label-position="top" @submit.prevent>
      <el-form-item label="商品评分" prop="rating">
        <el-rate
          v-model="form.rating"
          :max="5"
          show-text
          :texts="['很差', '较差', '一般', '满意', '非常棒']"
          size="large"
        />
      </el-form-item>
      <el-form-item label="评价内容" prop="content">
        <el-input
          v-model="form.content"
          type="textarea"
          :rows="5"
          maxlength="500"
          show-word-limit
          placeholder="说说这件商品的使用感受吧（不超过 500 字）"
        />
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button :disabled="submitting" @click="handleVisibleChange(false)">取消</el-button>
      <el-button type="primary" :loading="submitting" @click="submit">提交评价</el-button>
    </template>
  </el-dialog>
</template>
