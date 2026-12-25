<script setup lang="ts">
import { useRouter } from 'vue-router'
import ChatWorkspace from '../components/ChatWorkspace.vue'

const router = useRouter()
</script>

<template>
  <div class="messages-view page-container">
    <div class="page-heading">
      <div>
        <h1>我的消息</h1>
        <p>与卖家实时沟通商品咨询、订单相关问题</p>
      </div>
      <el-button round @click="router.push({ name: 'home' })">继续逛逛</el-button>
    </div>
    <ChatWorkspace mode="buyer" />
  </div>
</template>

<style scoped>
.messages-view {
  padding-top: 22px;
  padding-bottom: 28px;
}
</style>
