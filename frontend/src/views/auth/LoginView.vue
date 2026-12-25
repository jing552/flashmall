<script setup lang="ts">
import { computed, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, type FormInstance, type FormRules } from 'element-plus'
import { getErrorMessage } from '../../api/http'
import { useAuthStore } from '../../stores/auth'

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()

const loginMode = computed<'buyer' | 'seller'>(() =>
  route.meta.loginMode === 'seller' ? 'seller' : 'buyer',
)
const isSellerMode = computed(() => loginMode.value === 'seller')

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

watch(loginMode, () => {
  form.password = ''
  formRef.value?.clearValidate()
})

const redirectQuery = computed<Record<string, string>>(() => {
  const query: Record<string, string> = {}
  const redirect = route.query.redirect
  if (typeof redirect === 'string' && redirect) {
    query.redirect = redirect
  }
  return query
})

function resolveRedirect(role: string, mode: 'buyer' | 'seller'): string {
  const raw = typeof route.query.redirect === 'string' ? route.query.redirect : ''
  const safe =
    raw.startsWith('/') &&
    !raw.startsWith('//') &&
    !raw.startsWith('/login') &&
    !raw.startsWith('/register')
  if (safe) {
    if (mode === 'buyer' && (raw.startsWith('/admin') || raw.startsWith('/seller'))) {
      return '/'
    }
    if (raw.startsWith('/admin') && role !== 'ADMIN') return mode === 'seller' ? '/seller/products' : '/'
    if (raw.startsWith('/seller') && role !== 'SELLER' && role !== 'ADMIN') return '/'
    return raw
  }
  if (mode === 'seller') {
    return role === 'ADMIN' ? '/admin/dashboard' : '/seller/products'
  }
  return '/'
}

async function submit() {
  if (loading.value) return
  const valid = await formRef.value?.validate().catch(() => false)
  if (!valid) return
  loading.value = true
  try {
    await auth.login({ username: form.username.trim(), password: form.password })
    const role = auth.user?.role ?? ''
    if (!isSellerMode.value && role !== 'USER') {
      const username = form.username.trim()
      await auth.logout()
      ElMessage.warning(
        role === 'SELLER'
          ? '该账号为卖家账号，请从卖家登录入口登录'
          : '该账号为管理员账号，请从卖家登录入口登录',
      )
      await router.replace({ name: 'login-seller', query: { username } })
      return
    }
    if (isSellerMode.value && role !== 'SELLER' && role !== 'ADMIN') {
      const username = form.username.trim()
      await auth.logout()
      ElMessage.warning('该账号为买家账号，请从买家登录入口登录')
      await router.replace({ name: 'login-buyer', query: { username } })
      return
    }
    ElMessage.success('登录成功')
    await router.replace(resolveRedirect(role, loginMode.value))
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '登录失败，请检查用户名或密码'))
  } finally {
    loading.value = false
  }
}
</script>

<template>
  <div class="auth-page" :class="{ 'seller-mode': isSellerMode }">
    <div class="auth-shell">
      <section class="auth-hero">
        <router-link :to="{ name: 'home' }" class="auth-brand">
          <span class="auth-brand-bolt">⚡</span>
          <span>FlashMall</span>
        </router-link>
        <div class="auth-hero-body">
          <template v-if="isSellerMode">
            <span class="auth-kicker">卖家工作台</span>
            <h1>打理你的店铺<br />从 FlashMall 开始</h1>
            <p>上架商品、回复评价、与买家实时沟通，一站式经营你的店铺生意。</p>
            <ul class="auth-points">
              <li>多店铺独立经营与商品归属</li>
              <li>商品上架、库存调整与评价回复</li>
              <li>买家实时聊天与未读消息提醒</li>
            </ul>
          </template>
          <template v-else>
            <span class="auth-kicker">欢迎回来</span>
            <h1>继续你的<br />闪购之旅</h1>
            <p>登录后即可管理购物车、下单支付、查看订单与评价商品，好物不等待。</p>
            <ul class="auth-points">
              <li>购物车与订单实时同步</li>
              <li>30 分钟支付保障，超时自动取消</li>
              <li>已完成订单可评价晒单</li>
            </ul>
          </template>
        </div>
        <span class="auth-hero-foot">高并发电商全栈作品集 · {{ isSellerMode ? '卖家后台' : '模拟支付' }}</span>
      </section>

      <section class="auth-panel">
        <div class="login-entry-tabs" role="tablist" aria-label="登录入口">
          <router-link
            :to="{ name: 'login-buyer', query: redirectQuery }"
            class="login-entry-tab"
            :class="{ active: !isSellerMode }"
            role="tab"
            :aria-selected="!isSellerMode"
          >
            <span class="entry-tab-icon">🛍️</span>
            <span class="entry-tab-text">
              <strong>买家登录</strong>
              <small>进入商城购物</small>
            </span>
          </router-link>
          <router-link
            :to="{ name: 'login-seller', query: redirectQuery }"
            class="login-entry-tab"
            :class="{ active: isSellerMode }"
            role="tab"
            :aria-selected="isSellerMode"
          >
            <span class="entry-tab-icon">🏪</span>
            <span class="entry-tab-text">
              <strong>卖家登录</strong>
              <small>进入卖家后台</small>
            </span>
          </router-link>
        </div>

        <div class="auth-form-head">
          <h2>{{ isSellerMode ? '卖家登录' : '买家登录' }}</h2>
          <p v-if="isSellerMode">
            卖家账号由平台管理员创建，如需开店请联系平台管理员。
          </p>
          <p v-else>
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
              :placeholder="isSellerMode ? '请输入卖家账号用户名' : '请输入用户名'"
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
            {{ isSellerMode ? '登录卖家后台' : '登录商城' }}
          </el-button>
        </el-form>

        <div class="auth-tips">
          <span v-if="isSellerMode">卖家登录后进入商品、评价与聊天工作台。</span>
          <span v-else>管理员账号请从「卖家登录」入口进入后台。</span>
        </div>

        <div class="auth-links">
          <router-link v-if="isSellerMode" :to="{ name: 'login-buyer', query: redirectQuery }" class="auth-link">
            ← 我是买家，去买家登录
          </router-link>
          <router-link v-else :to="{ name: 'login-seller', query: redirectQuery }" class="auth-link">
            我是卖家，去卖家登录 →
          </router-link>
        </div>

        <router-link :to="{ name: 'home' }" class="auth-back-link">← 先回商城逛逛</router-link>
      </section>
    </div>
  </div>
</template>

<style scoped>
.login-entry-tabs {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 10px;
  margin-bottom: 20px;
}

.login-entry-tab {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 10px 12px;
  border: 1.5px solid #efe3db;
  border-radius: 14px;
  background: #fffaf7;
  color: #7c716a;
  transition: all 0.18s ease;
}

.login-entry-tab:hover {
  border-color: #f5bda7;
  color: #4a3d36;
}

.login-entry-tab.active {
  border-color: #f4511e;
  background: #fff3ec;
  color: #d84314;
  box-shadow: 0 4px 12px rgba(244, 81, 30, 0.12);
}

.entry-tab-icon {
  display: grid;
  place-items: center;
  flex: 0 0 34px;
  width: 34px;
  height: 34px;
  border-radius: 10px;
  background: #fff;
  font-size: 18px;
  line-height: 1;
}

.entry-tab-text {
  display: flex;
  flex-direction: column;
  gap: 1px;
  min-width: 0;
}

.entry-tab-text strong {
  font-size: 14px;
  line-height: 1.3;
}

.entry-tab-text small {
  color: #a39891;
  font-size: 11px;
  white-space: nowrap;
}

.auth-links {
  margin-top: 12px;
  text-align: center;
  font-size: 13px;
}

.seller-mode .auth-hero {
  background: linear-gradient(135deg, #2f7867 0%, #235f51 55%, #1b4a40 100%);
}

@media (max-width: 520px) {
  .login-entry-tab {
    padding: 8px 9px;
    gap: 7px;
  }

  .entry-tab-icon {
    flex-basis: 28px;
    width: 28px;
    height: 28px;
    font-size: 15px;
  }

  .entry-tab-text small {
    display: none;
  }
}
</style>
