<script setup lang="ts">
import { computed, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, type FormInstance, type FormRules } from 'element-plus'
import { getErrorMessage } from '../../api/http'
import { useAuthStore } from '../../stores/auth'

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()

const formRef = ref<FormInstance>()
const form = reactive({
  username: typeof route.query.username === 'string' ? route.query.username : '',
  password: '',
})
const loading = ref(false)

const rules: FormRules = {
  username: [{ required: true, message: '请输入用户名', trigger: 'blur' }],
  password: [{ required: true, message: '请输入密码', trigger: 'blur' }],
}

const redirectQuery = computed<Record<string, string>>(() => {
  const query: Record<string, string> = {}
  const redirect = route.query.redirect
  if (typeof redirect === 'string' && redirect) {
    query.redirect = redirect
  }
  return query
})

function resolveRedirect(role: string): string {
  const raw = typeof route.query.redirect === 'string' ? route.query.redirect : ''
  const safe =
    raw.startsWith('/') &&
    !raw.startsWith('//') &&
    !raw.startsWith('/login') &&
    !raw.startsWith('/register')
  if (safe) {
    if (raw.startsWith('/admin') && role !== 'ADMIN') return '/'
    return raw
  }
  return role === 'ADMIN' ? '/admin/dashboard' : '/'
}

async function submit() {
  if (loading.value) return
  const valid = await formRef.value?.validate().catch(() => false)
  if (!valid) return
  loading.value = true
  try {
    await auth.login({ username: form.username.trim(), password: form.password })
    ElMessage.success('登录成功')
    await router.replace(resolveRedirect(auth.user?.role ?? ''))
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '登录失败，请检查用户名或密码'))
  } finally {
    loading.value = false
  }
}
</script>

<template>
  <div class="auth-page">
    <div class="auth-shell">
      <section class="auth-hero">
        <router-link :to="{ name: 'home' }" class="auth-brand">
          <span class="auth-brand-bolt">⚡</span>
          <span>FlashMall</span>
        </router-link>
        <div class="auth-hero-body">
          <span class="auth-kicker">欢迎回来</span>
          <h1>继续你的<br />闪购之旅</h1>
          <p>登录后即可管理购物车、下单支付、查看订单与评价商品，好物不等待。</p>
          <ul class="auth-points">
            <li>购物车与订单实时同步</li>
            <li>30 分钟支付保障，超时自动取消</li>
            <li>已完成订单可评价晒单</li>
          </ul>
        </div>
        <span class="auth-hero-foot">高并发电商全栈作品集 · 模拟支付</span>
      </section>

      <section class="auth-panel">
        <div class="auth-form-head">
          <h2>用户登录</h2>
          <p>
            还没有账号？
            <router-link :to="{ name: 'register', query: redirectQuery }" class="auth-link">
              立即注册
            </router-link>
          </p>
        </div>

        <el-form ref="formRef" :model="form" :rules="rules" label-position="top" @submit.prevent>
          <el-form-item label="用户名" prop="username">
            <el-input
              v-model="form.username"
              size="large"
              placeholder="请输入用户名"
              autocomplete="username"
              maxlength="30"
            />
          </el-form-item>
          <el-form-item label="密码" prop="password">
            <el-input
              v-model="form.password"
              size="large"
              type="password"
              show-password
              placeholder="请输入密码"
              autocomplete="current-password"
              maxlength="64"
              @keyup.enter="submit"
            />
          </el-form-item>
          <el-button
            type="primary"
            size="large"
            round
            class="auth-submit"
            :loading="loading"
            @click="submit"
          >
            登录
          </el-button>
        </el-form>

        <div class="auth-tips">
          <p>管理员账号登录后将自动进入管理后台。</p>
          <router-link :to="{ name: 'home' }" class="auth-back-link">← 先回商城逛逛</router-link>
        </div>
      </section>
    </div>
  </div>
</template>
