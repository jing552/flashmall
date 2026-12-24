<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { getHealth } from '../api/health'

type HealthState = 'checking' | 'up' | 'down'

const state = ref<HealthState>('checking')
const message = ref('正在检测后端服务…')

async function checkHealth() {
  state.value = 'checking'
  message.value = '正在检测后端服务…'
  try {
    const health = await getHealth()
    state.value = health.status === 'UP' ? 'up' : 'down'
    message.value = `${health.service} 后端状态：${health.status}`
  } catch {
    state.value = 'down'
    message.value = '后端暂不可用，请确认服务已启动（默认 http://localhost:18080）'
  }
}

onMounted(checkHealth)
</script>

<template>
  <main class="home">
    <el-card class="home-card" shadow="hover">
      <template #header>
        <div class="card-header">
          <span class="logo">⚡</span>
          <div>
            <h1>FlashMall</h1>
            <p>高并发电商系统 · 项目骨架</p>
          </div>
        </div>
      </template>

      <p class="desc">
        前后端分离 + 模块化单体，后续将接入商品、购物车、订单、模拟支付、取消订单与评价。
      </p>

      <div class="status">
        <el-tag :type="state === 'up' ? 'success' : state === 'down' ? 'danger' : 'info'">
          {{ state === 'up' ? '后端正常' : state === 'down' ? '连接失败' : '检测中' }}
        </el-tag>
        <span>{{ message }}</span>
      </div>

      <el-button type="primary" :loading="state === 'checking'" @click="checkHealth">
        重新检测
      </el-button>
    </el-card>
  </main>
</template>

<style scoped>
.home {
  min-height: 100vh;
  display: grid;
  place-items: center;
  padding: 24px;
}

.home-card {
  width: min(560px, 100%);
}

.card-header {
  display: flex;
  align-items: center;
  gap: 12px;
}

.logo {
  font-size: 32px;
}

h1 {
  margin: 0;
  font-size: 24px;
}

.card-header p {
  margin: 4px 0 0;
  color: #909399;
  font-size: 14px;
}

.desc {
  margin: 0 0 16px;
  color: #606266;
  line-height: 1.7;
}

.status {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 10px;
  margin-bottom: 16px;
  color: #606266;
  font-size: 14px;
}
</style>
