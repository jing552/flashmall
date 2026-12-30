<script setup lang="ts">
import { ref } from 'vue'
import { ElMessage, type UploadRequestOptions } from 'element-plus'
import { getErrorMessage } from '../api/http'
import { uploadImageApi } from '../api/upload'
import ProductImage from './ProductImage.vue'

const props = withDefaults(
  defineProps<{
    modelValue?: string
    placeholder?: string
    compact?: boolean
    preview?: boolean
  }>(),
  { modelValue: '', placeholder: '选填，填写或上传图片', compact: false, preview: true },
)

const emit = defineEmits<{
  'update:modelValue': [value: string]
}>()

const uploading = ref(false)

async function handleUpload(options: UploadRequestOptions) {
  if (uploading.value) return
  uploading.value = true
  try {
    const result = await uploadImageApi(options.file as File)
    emit('update:modelValue', result.url)
    ElMessage.success('图片已上传')
    options.onSuccess?.({ url: result.url })
  } catch (error) {
    const message = getErrorMessage(error, '图片上传失败，请稍后重试')
    ElMessage.error(message)
    options.onError?.(new Error(message) as never)
  } finally {
    uploading.value = false
  }
}
</script>

<template>
  <div class="image-upload-field" :class="{ compact: props.compact }">
    <div class="image-upload-control">
      <el-input
        :model-value="props.modelValue"
        maxlength="500"
        :placeholder="props.placeholder"
        @update:model-value="emit('update:modelValue', $event)"
      />
      <el-upload
        :show-file-list="false"
        accept="image/jpeg,image/png,image/webp,image/gif"
        :http-request="handleUpload"
        :disabled="uploading"
      >
        <el-button size="small" :loading="uploading">{{ props.compact ? '上传' : '上传图片' }}</el-button>
      </el-upload>
    </div>
    <div v-if="!props.compact && props.preview && props.modelValue" class="image-upload-preview">
      <ProductImage :src="props.modelValue" alt="图片预览" />
    </div>
  </div>
</template>

<style scoped>
.image-upload-field {
  display: flex;
  flex-direction: column;
  gap: 8px;
  width: 100%;
}

.image-upload-control {
  display: flex;
  align-items: center;
  gap: 8px;
}

.image-upload-control :deep(.el-input) {
  flex: 1;
}

.image-upload-preview {
  width: 96px;
  height: 96px;
  border-radius: 10px;
  overflow: hidden;
  border: 1px solid #f0e2d8;
  background: #fff8f2;
}

.image-upload-field.compact .image-upload-control {
  gap: 4px;
}

.image-upload-field.compact :deep(.el-button) {
  padding: 5px 8px;
}
</style>
