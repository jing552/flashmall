<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { getSellerAiRuleApi, updateSellerAiRuleApi } from '../../api/aiKnowledge'
import { getErrorMessage } from '../../api/http'
import type { AiSellerRuleView } from '../../types'

const loading = ref(false)
const saving = ref(false)
const errorMessage = ref('')
const rule = ref<AiSellerRuleView | null>(null)
const selectedId = ref<number>(0)

async function loadRule() {
  loading.value = true
  errorMessage.value = ''
  try {
    rule.value = await getSellerAiRuleApi()
    selectedId.value = rule.value.selectedRuleDocId ?? 0
  } catch (error) {
    errorMessage.value = getErrorMessage(error, '售后规则加载失败，请稍后重试')
  } finally {
    loading.value = false
  }
}

onMounted(() => {
  void loadRule()
})

async function saveRule(ruleDocId: number | null) {
  if (saving.value) return
  saving.value = true
  try {
    rule.value = await updateSellerAiRuleApi(ruleDocId)
    selectedId.value = rule.value.selectedRuleDocId ?? 0
    ElMessage.success(ruleDocId ? '本店售后规则已保存' : '已恢复使用平台全部售后规则模板')
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '保存售后规则失败，请稍后重试'))
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <div class="admin-page">
    <div class="admin-page-head">
      <div>
        <h2>AI 售后规则</h2>
        <p>查看平台售后规则模板的具体内容，并选择本店优先使用的一条；AI 客服回答本店售后问题时将按所选模板检索</p>
      </div>
      <el-button :loading="loading" @click="loadRule">刷新</el-button>
    </div>

    <div v-if="errorMessage" class="state-card error-state compact">
      <p>{{ errorMessage }}</p>
      <el-button type="primary" round @click="loadRule">重新加载</el-button>
    </div>

    <div v-else class="fm-card rule-card">
      <div v-if="loading && !rule" class="table-loading">
        <el-skeleton animated :rows="4" />
      </div>
      <template v-else-if="rule">
        <div class="rule-shop">
          <strong>{{ rule.shopName }}</strong>
          <span>当前：{{ selectedId ? '已选择本店售后规则模板' : '未选择，使用平台全部模板' }}</span>
        </div>
        <el-radio-group v-model="selectedId" class="rule-list">
          <label class="rule-item" :class="{ active: selectedId === 0 }">
            <el-radio :value="0" />
            <span class="rule-text">
              <strong>不指定（平台全部模板）</strong>
              <small>AI 会参考平台所有售后规则模板回答本店问题</small>
            </span>
          </label>
          <label
            v-for="item in rule.templates"
            :key="item.id"
            class="rule-item"
            :class="{ active: selectedId === item.id }"
          >
            <el-radio :value="item.id" />
            <span class="rule-text">
              <strong>{{ item.title }}</strong>
              <span class="rule-content">{{ item.content }}</span>
            </span>
          </label>
        </el-radio-group>
        <div class="rule-actions">
          <el-button
            type="primary"
            :loading="saving"
            data-testid="seller-ai-rule-save"
            @click="saveRule(selectedId === 0 ? null : selectedId)"
          >
            保存选择
          </el-button>
        </div>
      </template>
    </div>
  </div>
</template>

<style scoped>
.rule-card {
  padding: 20px;
}

.rule-shop {
  display: flex;
  align-items: baseline;
  gap: 12px;
  margin-bottom: 16px;
}

.rule-shop span {
  color: #9a877c;
  font-size: 12px;
}

.rule-list {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 12px;
}

.rule-item {
  display: flex;
  align-items: flex-start;
  gap: 10px;
  height: 240px;
  padding: 14px;
  border: 1px solid #f0e2d8;
  border-radius: 10px;
  cursor: pointer;
  overflow: hidden;
}

.rule-item :deep(.el-radio) {
  height: auto;
  margin-top: 2px;
}

.rule-item.active {
  border-color: #f0a67c;
  background: #fff8f2;
}

.rule-text {
  display: flex;
  flex: 1;
  min-width: 0;
  height: 100%;
  flex-direction: column;
  gap: 6px;
}

.rule-text strong {
  flex-shrink: 0;
}

.rule-text small {
  color: #9a877c;
}

.rule-content {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  padding-right: 4px;
  color: #6b5a50;
  font-size: 13px;
  line-height: 1.7;
  white-space: pre-wrap;
}

@media (max-width: 960px) {
  .rule-list {
    grid-template-columns: 1fr;
  }

  .rule-item {
    height: 210px;
  }
}

.rule-actions {
  margin-top: 18px;
}
</style>
