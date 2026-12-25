<script setup lang="ts">
import { computed, reactive, ref, watch } from 'vue'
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

watch(
  () => route.query.username,
  (value) => {
    if (typeof value === 'string') {
      form.username = value
    }
  },
)

const redirectQuery = computed<Record<string, string>>(() => {
  const query: Record<string, string> = {}
  const redirect = route.query.redirect
  if (typeof redirect === 'string' && redirect) {
    query.redirect = redirect
  }
  return query
})

function homeForRole(role: string): string {
  return role === 'ADMIN' ? '/admin/dashboard' : '/'
}

function resolveRedirect(role: string): string {
  const raw = typeof route.query.redirect === 'string' ? route.query.redirect : ''
  const safe =
    raw.startsWith('/') &&
    !raw.startsWith('//') &&
    !raw.startsWith('/login') &&
    !raw.startsWith('/register')
  if (!safe) return homeForRole(role)
  if (raw.startsWith('/admin') && role !== 'ADMIN') return homeForRole(role)
  if (raw.startsWith('/seller') && role !== 'SELLER' && role !== 'ADMIN') {
    return role === 'USER' ? '/account/seller-application' : homeForRole(role)
  }
  return raw
}

async function submit() {
  if (loading.value) return
  const valid = await formRef.value?.validate().catch(() => false)
  if (!valid) return
  loading.value = true
  try {
    await auth.login({ username: form.username.trim(), password: form.password })
    const role = auth.user?.role ?? 'USER'
    ElMessage.success('登录成功')
    await router.replace(resolveRedirect(role))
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
          <span class="auth-kicker">统一账号 · 买卖皆可</span>
          <h1>一个账号<br />逛商城，也开店铺</h1>
          <p>
            登录后即可购物下单、管理订单与收藏；想经营店铺，可以在个人中心申请卖家资格，审核通过后直接进入卖家后台。
          </p>
          <ul class="auth-points">
            <li>购物车、订单、收藏与消息全部保留</li>
            <li>买家可在线提交开店申请</li>
            <li>审核通过后同一账号进入卖家后台</li>
          </ul>
        </div>
        <span class="auth-hero-foot">高并发电商全栈作品集 · 模拟支付</span>
      </section>

      <section class="auth-panel">
        <div class="auth-form-head">
          <h2>登录 FlashMall</h2>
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
          <span>管理员账号登录后将自动进入平台管理后台。</span>
        </div>

        <router-link :to="{ name: 'home' }" class="auth-back-link">← 先回商城逛逛</router-link>
      </section>
    </div>
  </div>
</template>
