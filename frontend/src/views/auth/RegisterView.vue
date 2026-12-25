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
      message: '用户名请设置为 3-30 位字母、数字或下划线',
      trigger: 'blur',
    },
  ],
  nickname: [{ max: 50, message: '昵称不能超过 50 个字符，请精简一下', trigger: 'blur' }],
  password: [
    { required: true, message: '请输入密码', trigger: 'blur' },
    { min: 6, max: 64, message: '密码请设置为 6-64 个字符', trigger: 'blur' },
  ],
  confirmPassword: [
    {
      validator: (_rule, value, callback) => {
        if (!value) {
          callback(new Error('请再次输入密码'))
        } else if (value !== form.password) {
          callback(new Error('两次输入的密码不一致，请重新核对'))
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
      name: 'login-buyer',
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
  <div class="auth-page">
    <div class="auth-shell">
      <section class="auth-hero">
        <router-link :to="{ name: 'home' }" class="auth-brand">
          <span class="auth-brand-bolt">⚡</span>
          <span>FlashMall</span>
        </router-link>
        <div class="auth-hero-body">
          <span class="auth-kicker">新用户注册</span>
          <h1>加入 FlashMall<br />开启闪电生活</h1>
          <p>注册一个账号，把心仪好物加入购物车，随时下单、支付并分享你的使用体验。</p>
          <ul class="auth-points">
            <li>手机号、邮箱无需填写，用户名即可注册</li>
            <li>登录状态保持 7 天，无需频繁登录</li>
            <li>支持商品评价与订单全流程管理</li>
          </ul>
        </div>
        <span class="auth-hero-foot">高并发电商全栈作品集 · 模拟支付</span>
      </section>

      <section class="auth-panel">
        <div class="auth-form-head">
          <h2>创建账号</h2>
          <p>
            已有账号？
            <router-link :to="{ name: 'login-buyer', query: redirectQuery }" class="auth-link">
              直接登录
            </router-link>
          </p>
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
            class="auth-submit"
            :loading="loading"
            @click="submit"
          >
            注册账号
          </el-button>
        </el-form>

        <div class="auth-tips">
          <p>注册成功后请使用新账号登录。</p>
          <router-link :to="{ name: 'home' }" class="auth-back-link">← 先回商城逛逛</router-link>
        </div>
      </section>
    </div>
  </div>
</template>
