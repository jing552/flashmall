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
  username: [{ required: true, message: '请输入账号或手机号', trigger: 'blur' }],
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
  if (raw.startsWith('/seller') && role !== 'SELLER') {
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
    ElMessage.error(getErrorMessage(error, '登录失败，请检查账号或密码'))
  } finally {
    loading.value = false
  }
}
</script>

<template>
  <div class="auth-page login-page">
    <section class="login-card">
      <router-link :to="{ name: 'home' }" class="login-brand">
        <span class="login-brand-bolt">⚡</span>
        <span>FlashMall</span>
      </router-link>

      <div class="login-head">
        <h1>登录</h1>
        <p>欢迎回到 FlashMall</p>
      </div>

      <el-form ref="formRef" :model="form" :rules="rules" label-position="top" @submit.prevent>
        <el-form-item label="账号 / 手机号" prop="username">
          <el-input
            v-model="form.username"
            size="large"
            placeholder="请输入账号或手机号"
            autocomplete="username"
            maxlength="50"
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
        <div class="login-helper">
          <router-link :to="{ name: 'forgot-password' }" class="login-link">忘记密码？</router-link>
        </div>
        <el-button
          type="primary"
          size="large"
          round
          class="login-submit"
          :loading="loading"
          @click="submit"
        >
          登录
        </el-button>
      </el-form>

      <div class="login-foot">
        <span>
          还没有账号？
          <router-link :to="{ name: 'register', query: redirectQuery }" class="login-link">
            立即注册
          </router-link>
        </span>
        <router-link :to="{ name: 'home' }" class="login-back">返回商城</router-link>
      </div>
    </section>
  </div>
</template>

<style scoped>
.login-card {
  width: min(400px, 100%);
  padding: 34px 34px 28px;
  border: 1px solid #f4e6dd;
  border-radius: 22px;
  background: #fff;
  box-shadow: 0 22px 54px rgba(120, 60, 30, 0.14);
}

.login-brand {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  color: #2c2320;
  font-size: 19px;
  font-weight: 800;
  letter-spacing: 0.3px;
}

.login-brand-bolt {
  display: grid;
  place-items: center;
  width: 34px;
  height: 34px;
  border-radius: 10px;
  background: linear-gradient(135deg, #ff7a2f, #f4511e);
  font-size: 18px;
}

.login-head {
  margin: 24px 0 18px;
}

.login-head h1 {
  margin: 0 0 6px;
  color: #2c2320;
  font-size: 24px;
}

.login-head p {
  margin: 0;
  color: #9a8f88;
  font-size: 13px;
}

.login-helper {
  display: flex;
  justify-content: flex-end;
  margin: -8px 0 14px;
  font-size: 13px;
}

.login-submit {
  width: 100%;
  height: 44px;
  margin-top: 4px;
  border: none !important;
  background: linear-gradient(135deg, #ff6a2b, #f4511e) !important;
  font-size: 15px;
  box-shadow: 0 8px 18px rgba(244, 81, 30, 0.25);
}

.login-foot {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 8px 12px;
  margin-top: 20px;
  color: #9a8f88;
  font-size: 13px;
}

.login-link {
  color: #f4511e;
  font-weight: 600;
}

.login-link:hover {
  text-decoration: underline;
}

.login-back {
  color: #7c716a;
  font-size: 13px;
}

.login-back:hover {
  color: #f4511e;
}
</style>
