<script setup lang="ts">
import { computed, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, type FormInstance, type FormRules } from 'element-plus'
import type { RegisterPayload } from '../../api/auth'
import { getErrorMessage } from '../../api/http'
import { useAuthStore } from '../../stores/auth'

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()

const formRef = ref<FormInstance>()
const form = reactive({
  username: '',
  nickname: '',
  password: '',
  confirmPassword: '',
})
const loading = ref(false)

const rules: FormRules = {
  username: [
    { required: true, message: '请输入用户名', trigger: 'blur' },
    {
      pattern: /^[A-Za-z0-9_]{3,30}$/,
      message: '用户名长度需为 3-30 位字母、数字或下划线',
      trigger: 'blur',
    },
  ],
  nickname: [{ max: 50, message: '昵称不能超过 50 个字符，请精简一下', trigger: 'blur' }],
  password: [
    { required: true, message: '请输入密码', trigger: 'blur' },
    { min: 6, max: 64, message: '密码长度需为 6-64 个字符', trigger: 'blur' },
  ],
  confirmPassword: [
    {
      validator: (_rule, value, callback) => {
        if (!value) {
          callback(new Error('请再次输入密码'))
        } else if (value !== form.password) {
          callback(new Error('两次输入的密码不一致，请重新输入'))
        } else {
          callback()
        }
      },
      trigger: 'blur',
    },
  ],
}

const redirectQuery = computed<Record<string, string>>(() => {
  const query: Record<string, string> = {}
  const redirect = route.query.redirect
  if (typeof redirect === 'string' && redirect) {
    query.redirect = redirect
  }
  return query
})

async function submit() {
  if (loading.value) return
  const valid = await formRef.value?.validate().catch(() => false)
  if (!valid) return
  loading.value = true
  try {
    const payload: RegisterPayload = {
      username: form.username.trim(),
      password: form.password,
    }
    const nickname = form.nickname.trim()
    if (nickname) payload.nickname = nickname
    await auth.register(payload)
    ElMessage.success('注册成功，请登录')
    await router.replace({
      name: 'login',
      query: { username: form.username.trim(), ...redirectQuery.value },
    })
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '注册失败，请稍后重试'))
  } finally {
    loading.value = false
  }
}
</script>

<template>
  <div class="auth-page register-page">
    <section class="register-card">
      <router-link :to="{ name: 'home' }" class="register-brand">
        <span class="register-brand-bolt">⚡</span>
        <span>FlashMall</span>
      </router-link>

      <div class="register-head">
        <h1>注册</h1>
        <p>创建一个 FlashMall 账号</p>
      </div>

      <el-form ref="formRef" :model="form" :rules="rules" label-position="top" @submit.prevent>
        <el-form-item label="用户名" prop="username">
          <el-input
            v-model="form.username"
            size="large"
            placeholder="3-30 位字母、数字或下划线"
            autocomplete="username"
            maxlength="30"
          />
        </el-form-item>
        <el-form-item label="昵称（选填）" prop="nickname">
          <el-input
            v-model="form.nickname"
            size="large"
            placeholder="展示在商品评价中，最多 50 个字符"
            maxlength="50"
          />
        </el-form-item>
        <el-form-item label="密码" prop="password">
          <el-input
            v-model="form.password"
            size="large"
            type="password"
            show-password
            placeholder="6-64 位密码"
            autocomplete="new-password"
            maxlength="64"
          />
        </el-form-item>
        <el-form-item label="确认密码" prop="confirmPassword">
          <el-input
            v-model="form.confirmPassword"
            size="large"
            type="password"
            show-password
            placeholder="请再次输入密码"
            autocomplete="new-password"
            maxlength="64"
            @keyup.enter="submit"
          />
        </el-form-item>
        <el-button
          type="primary"
          size="large"
          round
          class="register-submit"
          :loading="loading"
          @click="submit"
        >
          注册账号
        </el-button>
      </el-form>

      <div class="register-foot">
        <span>
          已有账号？
          <router-link :to="{ name: 'login', query: redirectQuery }" class="register-link">
            直接登录
          </router-link>
        </span>
        <router-link :to="{ name: 'home' }" class="register-back">返回商城</router-link>
      </div>
    </section>
  </div>
</template>

<style scoped>
.register-card {
  width: min(420px, 100%);
  padding: 32px 34px 26px;
  border: 1px solid #f4e6dd;
  border-radius: 22px;
  background: #fff;
  box-shadow: 0 22px 54px rgba(120, 60, 30, 0.14);
}

.register-brand {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  color: #2c2320;
  font-size: 19px;
  font-weight: 800;
  letter-spacing: 0.3px;
}

.register-brand-bolt {
  display: grid;
  place-items: center;
  width: 34px;
  height: 34px;
  border-radius: 10px;
  background: linear-gradient(135deg, #ff7a2f, #f4511e);
  font-size: 18px;
}

.register-head {
  margin: 20px 0 14px;
}

.register-head h1 {
  margin: 0 0 6px;
  color: #2c2320;
  font-size: 24px;
}

.register-head p {
  margin: 0;
  color: #9a8f88;
  font-size: 13px;
}

.register-submit {
  width: 100%;
  height: 44px;
  margin-top: 4px;
  border: none !important;
  background: linear-gradient(135deg, #ff6a2b, #f4511e) !important;
  font-size: 15px;
  box-shadow: 0 8px 18px rgba(244, 81, 30, 0.25);
}

.register-foot {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 8px 12px;
  margin-top: 18px;
  color: #9a8f88;
  font-size: 13px;
}

.register-link {
  color: #f4511e;
  font-weight: 600;
}

.register-link:hover {
  text-decoration: underline;
}

.register-back {
  color: #7c716a;
  font-size: 13px;
}

.register-back:hover {
  color: #f4511e;
}

:deep(.el-form-item) {
  margin-bottom: 16px;
}

@media (max-width: 560px) {
  .register-card {
    padding: 26px 22px 22px;
  }
}
</style>
