<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, type FormInstance, type FormRules } from 'element-plus'
import { getErrorMessage } from '../../api/http'
import { changePasswordApi, getUserProfileApi, updateUserProfileApi } from '../../api/user'
import { useAuthStore } from '../../stores/auth'
import { firstChar, formatDateTime } from '../../utils/format'
import type { UserProfile } from '../../types'

const router = useRouter()
const auth = useAuthStore()

const profile = ref<UserProfile | null>(null)
const loading = ref(true)
const errorMessage = ref('')

const nicknameFormRef = ref<FormInstance>()
const nicknameForm = reactive({ nickname: '' })
const savingProfile = ref(false)
const nicknameRules: FormRules = {
  nickname: [
    { required: true, whitespace: true, message: '请输入昵称', trigger: 'blur' },
    { max: 50, message: '昵称不能超过 50 个字符，请精简一下', trigger: 'blur' },
  ],
}

const passwordFormRef = ref<FormInstance>()
const passwordForm = reactive({ oldPassword: '', newPassword: '', confirmPassword: '' })
const savingPassword = ref(false)
const passwordRules: FormRules = {
  oldPassword: [{ required: true, message: '请输入原密码', trigger: 'blur' }],
  newPassword: [
    { required: true, message: '请输入新密码', trigger: 'blur' },
    { min: 6, max: 64, message: '新密码请设置为 6-64 个字符', trigger: 'blur' },
  ],
  confirmPassword: [
    {
      validator: (_rule, value, callback) => {
        if (!value) callback(new Error('请再次输入新密码'))
        else if (value !== passwordForm.newPassword) callback(new Error('两次输入的新密码不一致，请重新核对'))
        else callback()
      },
      trigger: 'blur',
    },
  ],
}

const roleLabel = computed(() => {
  if (profile.value?.role === 'ADMIN') return '管理员'
  if (profile.value?.role === 'SELLER') return '卖家'
  return '普通用户'
})

async function loadProfile() {
  loading.value = true
  errorMessage.value = ''
  try {
    const data = await getUserProfileApi()
    profile.value = data
    nicknameForm.nickname = data.nickname
  } catch (error) {
    errorMessage.value = getErrorMessage(error, '个人资料加载失败，请稍后重试')
  } finally {
    loading.value = false
  }
}

onMounted(() => {
  void loadProfile()
})

async function saveProfile() {
  if (savingProfile.value) return
  const valid = await nicknameFormRef.value?.validate().catch(() => false)
  if (!valid) return
  savingProfile.value = true
  try {
    const data = await updateUserProfileApi({ nickname: nicknameForm.nickname.trim() })
    profile.value = data
    nicknameForm.nickname = data.nickname
    await auth.restoreProfile()
    ElMessage.success('个人资料已更新')
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '保存失败，请稍后重试'))
  } finally {
    savingProfile.value = false
  }
}

async function savePassword() {
  if (savingPassword.value) return
  const valid = await passwordFormRef.value?.validate().catch(() => false)
  if (!valid) return
  savingPassword.value = true
  try {
    await changePasswordApi({
      oldPassword: passwordForm.oldPassword,
      newPassword: passwordForm.newPassword,
    })
    const username = profile.value?.username ?? ''
    ElMessage.success({ message: '密码修改成功，请使用新密码重新登录', duration: 3500 })
    passwordForm.oldPassword = ''
    passwordForm.newPassword = ''
    passwordForm.confirmPassword = ''
    await auth.logout()
    await router.replace({ name: 'login', query: username ? { username } : {} })
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '修改密码失败，请稍后重试'))
  } finally {
    savingPassword.value = false
  }
}
</script>

<template>
  <div class="profile-view">
    <div v-if="loading" class="fm-card panel-card">
      <el-skeleton animated :rows="5" />
    </div>

    <div v-else-if="errorMessage || !profile" class="state-card error-state compact">
      <div class="state-icon">⚠️</div>
      <h3>个人资料加载失败</h3>
      <p>{{ errorMessage }}</p>
      <el-button type="primary" round @click="loadProfile">重新加载</el-button>
    </div>

    <template v-else>
      <section class="fm-card panel-card profile-card">
        <div class="profile-head">
          <span class="profile-avatar">{{ firstChar(profile.nickname || profile.username) }}</span>
          <div class="profile-meta">
            <div class="profile-name-row">
              <h2>{{ profile.nickname }}</h2>
              <span class="role-tag">{{ roleLabel }}</span>
            </div>
            <p>
              账号：{{ profile.username }}
              <span v-if="profile.phone"> · 手机号：{{ profile.phone }}</span>
              <span v-if="profile.createdAt"> · 注册时间：{{ formatDateTime(profile.createdAt) }}</span>
            </p>
          </div>
        </div>

        <el-form
          ref="nicknameFormRef"
          :model="nicknameForm"
          :rules="nicknameRules"
          label-position="top"
          class="profile-form"
          @submit.prevent
        >
          <el-form-item label="昵称" prop="nickname">
            <el-input
              v-model="nicknameForm.nickname"
              size="large"
              maxlength="50"
              show-word-limit
              placeholder="请输入展示昵称（将显示在商品评价中）"
              @keyup.enter="saveProfile"
            />
          </el-form-item>
          <el-button type="primary" round :loading="savingProfile" @click="saveProfile">保存资料</el-button>
        </el-form>
      </section>

      <section class="fm-card panel-card">
        <div class="panel-title">
          <h2>修改密码</h2>
          <p>修改成功后需要使用新密码重新登录</p>
        </div>
        <el-form
          ref="passwordFormRef"
          :model="passwordForm"
          :rules="passwordRules"
          label-position="top"
          class="password-form"
          @submit.prevent
        >
          <el-form-item label="原密码" prop="oldPassword">
            <el-input
              v-model="passwordForm.oldPassword"
              size="large"
              type="password"
              show-password
              maxlength="64"
              autocomplete="current-password"
              placeholder="请输入当前登录密码"
            />
          </el-form-item>
          <el-form-item label="新密码" prop="newPassword">
            <el-input
              v-model="passwordForm.newPassword"
              size="large"
              type="password"
              show-password
              maxlength="64"
              autocomplete="new-password"
              placeholder="6-64 位新密码"
            />
          </el-form-item>
          <el-form-item label="确认新密码" prop="confirmPassword">
            <el-input
              v-model="passwordForm.confirmPassword"
              size="large"
              type="password"
              show-password
              maxlength="64"
              autocomplete="new-password"
              placeholder="请再次输入新密码"
              @keyup.enter="savePassword"
            />
          </el-form-item>
          <el-button type="primary" round :loading="savingPassword" @click="savePassword">修改密码</el-button>
        </el-form>
      </section>
    </template>
  </div>
</template>

<style scoped>
.profile-view {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.panel-card {
  padding: 22px 24px;
}

.profile-head {
  display: flex;
  align-items: center;
  gap: 14px;
  padding-bottom: 18px;
  margin-bottom: 6px;
  border-bottom: 1px solid #f3ebe5;
}

.profile-avatar {
  display: inline-grid;
  place-items: center;
  flex: 0 0 auto;
  width: 58px;
  height: 58px;
  border-radius: 50%;
  background: linear-gradient(135deg, #ff8a56, #f4511e);
  color: #fff;
  font-size: 24px;
  font-weight: 700;
}

.profile-meta {
  min-width: 0;
}

.profile-name-row {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
}

.profile-name-row h2 {
  margin: 0;
  color: #2c2320;
  font-size: 20px;
}

.role-tag {
  padding: 2px 9px;
  border-radius: 999px;
  background: #fff1e8;
  color: #d9531e;
  font-size: 12px;
  font-weight: 700;
}

.profile-meta p {
  margin: 6px 0 0;
  color: #9a8f88;
  font-size: 13px;
  line-height: 1.6;
}

.profile-form,
.password-form {
  max-width: 440px;
  margin-top: 14px;
}

.password-form {
  margin-top: 8px;
}

.panel-title h2 {
  margin: 0;
  color: #2c2320;
  font-size: 18px;
}

.panel-title p {
  margin: 5px 0 0;
  color: #9a8f88;
  font-size: 13px;
}

@media (max-width: 560px) {
  .panel-card {
    padding: 18px;
  }
}
</style>
