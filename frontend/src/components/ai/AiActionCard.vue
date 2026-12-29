<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import type { AiActionView } from '../../types'

const props = defineProps<{
  action: AiActionView
  busy?: boolean
}>()

const emit = defineEmits<{
  (event: 'confirm'): void
  (event: 'cancel'): void
}>()

const now = ref(Date.now())
let timer: number | undefined

const status = computed(() => props.action.status || 'PENDING')
const pending = computed(() => status.value === 'PENDING')
const expiresAtMs = computed(() => {
  if (!props.action.expiresAt) return null
  const time = new Date(props.action.expiresAt).getTime()
  return Number.isNaN(time) ? null : time
})
const remainingMs = computed(() => {
  if (!pending.value || expiresAtMs.value === null) return null
  return Math.max(0, expiresAtMs.value - now.value)
})
const expired = computed(() => pending.value && remainingMs.value === 0)
const effectiveStatus = computed(() => (expired.value ? 'EXPIRED' : status.value))
const statusLabel = computed(() => {
  switch (effectiveStatus.value) {
    case 'PENDING':
      return '待确认'
    case 'APPROVED':
      return '处理中'
    case 'EXECUTED':
      return '已执行'
    case 'REJECTED':
      return '已取消'
    case 'EXPIRED':
      return '已过期'
    case 'FAILED':
      return '执行失败'
    default:
      return effectiveStatus.value
  }
})
const countdownText = computed(() => {
  if (!pending.value || remainingMs.value === null || remainingMs.value <= 0) return ''
  const totalSeconds = Math.ceil(remainingMs.value / 1000)
  const minutes = Math.floor(totalSeconds / 60)
  const seconds = totalSeconds % 60
  return `剩余 ${minutes}:${String(seconds).padStart(2, '0')}`
})
const resultMessage = computed(() => props.action.result?.message || '')

onMounted(() => {
  timer = window.setInterval(() => {
    now.value = Date.now()
  }, 1000)
})

onBeforeUnmount(() => {
  if (timer !== undefined) window.clearInterval(timer)
})
</script>

<template>
  <div class="ai-action-card" :class="`status-${effectiveStatus.toLowerCase()}`" data-testid="ai-action-card">
    <div class="ai-card-head">
      <span class="ai-card-title">{{ action.card?.title || '操作确认' }}</span>
      <span class="ai-card-status" data-testid="ai-action-status">{{ statusLabel }}</span>
    </div>
    <p v-if="countdownText" class="ai-card-countdown" data-testid="ai-action-countdown">{{ countdownText }}</p>
    <p v-if="action.card?.summary" class="ai-card-summary">{{ action.card.summary }}</p>
    <dl v-if="action.card?.fields?.length" class="ai-card-fields">
      <div v-for="field in action.card.fields" :key="field.label" class="ai-card-field">
        <dt>{{ field.label }}</dt>
        <dd>{{ field.value }}</dd>
      </div>
    </dl>
    <p v-if="action.card?.warning" class="ai-card-warning">{{ action.card.warning }}</p>
    <p v-if="!pending && resultMessage" class="ai-card-result">{{ resultMessage }}</p>
    <div v-if="pending && !expired" class="ai-card-actions">
      <button
        type="button"
        class="ai-btn-cancel"
        data-testid="ai-cancel-btn"
        :disabled="busy"
        @click="emit('cancel')"
      >
        取消
      </button>
      <button
        type="button"
        class="ai-btn-confirm"
        data-testid="ai-confirm-btn"
        :disabled="busy"
        @click="emit('confirm')"
      >
        {{ busy ? '处理中...' : '全部确认' }}
      </button>
    </div>
  </div>
</template>

<style scoped>
.ai-action-card {
  width: 100%;
  box-sizing: border-box;
  padding: 12px 14px;
  border: 1px solid #f3d9c8;
  border-radius: 12px;
  background: #fffaf6;
  color: #2c2320;
}

.ai-card-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.ai-card-title {
  font-size: 14px;
  font-weight: 700;
}

.ai-card-status {
  flex: 0 0 auto;
  padding: 2px 8px;
  border-radius: 999px;
  background: #fff0e4;
  color: #c24a14;
  font-size: 11px;
  font-weight: 600;
}

.status-executed .ai-card-status {
  background: #eaf7ef;
  color: #1f7a45;
}

.status-rejected .ai-card-status,
.status-expired .ai-card-status {
  background: #f2f2f2;
  color: #777;
}

.status-failed .ai-card-status {
  background: #fdecec;
  color: #c0392b;
}

.ai-card-countdown {
  margin: 6px 0 0;
  color: #b05a12;
  font-size: 12px;
}

.ai-card-summary {
  margin: 8px 0 0;
  color: #5f5048;
  font-size: 13px;
  line-height: 1.6;
  word-break: break-word;
}

.ai-card-fields {
  margin: 10px 0 0;
  padding: 8px 10px;
  border-radius: 8px;
  background: #fff;
  border: 1px solid #f6e7dc;
}

.ai-card-field {
  display: flex;
  justify-content: space-between;
  gap: 12px;
  padding: 3px 0;
  font-size: 12px;
}

.ai-card-field dt {
  flex: 0 0 auto;
  color: #9a877c;
}

.ai-card-field dd {
  margin: 0;
  color: #3a2f29;
  font-weight: 600;
  text-align: right;
  word-break: break-all;
}

.ai-card-warning {
  margin: 8px 0 0;
  padding: 6px 8px;
  border-radius: 6px;
  background: #fff3e4;
  color: #b05a12;
  font-size: 12px;
  line-height: 1.5;
}

.ai-card-result {
  margin: 8px 0 0;
  color: #4a5a50;
  font-size: 12px;
  line-height: 1.6;
  word-break: break-word;
}

.ai-card-actions {
  display: flex;
  justify-content: flex-end;
  gap: 8px;
  margin-top: 12px;
}

.ai-btn-cancel,
.ai-btn-confirm {
  padding: 7px 16px;
  border-radius: 8px;
  font-size: 13px;
  font-weight: 600;
  cursor: pointer;
  transition: all 0.15s ease;
}

.ai-btn-cancel {
  border: 1px solid #e6d5ca;
  background: #fff;
  color: #6b5e56;
}

.ai-btn-cancel:hover:not(:disabled) {
  background: #f8f1ec;
}

.ai-btn-confirm {
  border: 1px solid #e2591f;
  background: linear-gradient(135deg, #f06a2b, #e2591f);
  color: #fff;
}

.ai-btn-confirm:hover:not(:disabled) {
  filter: brightness(1.04);
}

.ai-btn-cancel:disabled,
.ai-btn-confirm:disabled {
  opacity: 0.55;
  cursor: not-allowed;
}
</style>
