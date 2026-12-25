<script setup lang="ts">
import { computed } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { useAuthStore } from '../stores/auth'
import { confirmDialog } from '../utils/dialog'
import { firstChar } from '../utils/format'

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()

const pageTitle = computed(() => (typeof route.meta.title === 'string' ? route.meta.title : '管理后台'))

const menuItems = [
  { path: '/admin/dashboard', label: '数据看板' },
  { path: '/admin/orders', label: '订单管理' },
  { path: '/admin/products', label: '商品管理' },
  { path: '/admin/categories', label: '分类管理' },
  { path: '/admin/reviews', label: '评价管理' },
]

async function handleLogout() {
  const ok = await confirmDialog('确定退出管理后台吗？', '退出登录', 'warning')
  if (!ok) return
  await auth.logout()
  ElMessage.success('已退出登录')
  await router.replace({ name: 'login' })
}
</script>

<template>
  <div class="admin-layout">
    <aside class="admin-sidebar">
      <router-link :to="{ name: 'admin-dashboard' }" class="admin-brand">
        <span class="admin-brand-bolt">⚡</span>
        <span class="admin-brand-text">
          <strong>FlashMall</strong>
          <small>管理后台</small>
        </span>
      </router-link>

      <el-menu :default-active="route.path" router class="admin-menu">
        <el-menu-item v-for="item in menuItems" :key="item.path" :index="item.path">
          <span class="menu-dot"></span>
          <span>{{ item.label }}</span>
        </el-menu-item>
      </el-menu>

      <div class="admin-sidebar-foot">
        <span>FlashMall Admin</span>
        <small>简洁高效 · 运营工作台</small>
      </div>
    </aside>

    <div class="admin-body">
      <header class="admin-header">
        <div class="admin-heading">
          <span class="admin-crumb">管理后台</span>
          <span class="admin-sep">/</span>
          <h1>{{ pageTitle }}</h1>
        </div>
        <div class="admin-header-actions">
          <el-button plain round size="small" @click="router.push('/')">返回商城</el-button>
          <div class="admin-user">
            <span class="avatar">{{ firstChar(auth.displayName) }}</span>
            <span class="admin-user-info">
              <strong>{{ auth.displayName }}</strong>
              <small>管理员</small>
            </span>
          </div>
          <el-button text type="danger" @click="handleLogout">退出登录</el-button>
        </div>
      </header>

      <main class="admin-main">
        <router-view />
      </main>
    </div>
  </div>
</template>
