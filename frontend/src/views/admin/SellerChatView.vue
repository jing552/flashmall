<script setup lang="ts">
import ChatWorkspace from '../../components/ChatWorkspace.vue'
</script>

<template>
  <div class="admin-page">
    <div class="admin-page-head">
      <div>
        <h2>聊天消息</h2>
        <p>实时接收买家咨询，回复内容会通过 WebSocket 推送到买家端</p>
      </div>
    </div>
    <ChatWorkspace mode="seller" />
  </div>
</template>
