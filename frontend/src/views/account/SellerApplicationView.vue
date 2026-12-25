<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, type FormInstance, type FormRules } from 'element-plus'
import { getErrorMessage } from '../../api/http'
import { getMySellerApplicationApi, submitSellerApplicationApi } from '../../api/sellerApplication'
import { useAuthStore } from '../../stores/auth'
import { formatDateTime } from '../../utils/format'
import type { SellerApplicationView } from '../../types'

const router = useRouter()
const auth = useAuthStore()

const loading = ref(true)
const errorMessage = ref('')
const application = ref<SellerApplicationView | null>(null)
const refreshing = ref(false)
const submitting = ref(false)

const formRef = ref<FormInstance>()
const form = reactive({
  shopName: '',
  description: '',
})
const rules: FormRules = {
  shopName: [
    { required: true, whitespace: true, message: '请填写店铺名称', trigger: 'blur' },
    { max: 50, message: '店铺名称不能超过 50 个字符，请精简一下', trigger: 'blur' },
  ],
  description: [{ max: 255, message: '店铺简介不能超过 255 个字符，请精简一下', trigger: 'blur' }],
}

async function load(silent = false) {
  if (!silent) loading.value = true
  errorMessage.value = ''
  try {
    await auth.restoreProfile()
    const result = await getMySellerApplicationApi()
    application.value = result ?? null
    if (application.value?.status === 'REJECTED') {
      form.shopName = application.value.shopName
      form.description = application.value.description || ''
    }
  } catch (error) {
    errorMessage.value = getErrorMessage(error, '卖家资格信息加载失败，请稍后重试')
  } finally {
    loading.value = false
  }
}

onMounted(() => {
  void load()
})

async function refreshStatus() {
  if (refreshing.value) return
  refreshing.value = true
  await load(true)
  refreshing.value = false
  if (errorMessage.value) return
  if (auth.canAccessSeller) {
    ElMessage.success('卖家资格已开通，可以进入卖家后台了')
  } else if (application.value?.status === 'REJECTED') {
    ElMessage.warning('申请未通过，请查看原因后修改资料重新提交')
  } else {
    ElMessage.info('申请仍在审核中，请耐心等待')
  }
}

async function submit() {
  if (submitting.value) return
  const valid = await formRef.value?.validate().catch(() => false)
  if (!valid) return
  submitting.value = true
  try {
    const result = await submitSellerApplicationApi({
      shopName: form.shopName.trim(),
      description: form.description.trim() || undefined,
    })
    application.value = result
    ElMessage.success('开店申请已提交，请等待平台审核')
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '提交申请失败，请稍后重试'))
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <div class="seller-apply-view">
    <section class="fm-card apply-card">
      <div class="apply-head">
        <div>
          <span class="apply-kicker">🏪 卖家资格</span>
          <h2>申请开店，开启你的经营工作台</h2>
          <p>开通后同一个账号既能逛商城购物，也能进入卖家后台管理商品、评价与买家消息。</p>
        </div>
        <div class="apply-steps" aria-label="申请流程">
          <span>提交申请</span>
          <em>→</em>
          <span>平台审核</span>
          <em>→</em>
          <span>开通卖家后台</span>
        </div>
      </div>

      <div v-if="loading" class="apply-state">
        <el-skeleton animated :rows="4" />
      </div>

      <div v-else-if="errorMessage" class="state-card error-state compact">
        <div class="state-icon">⚠️</div>
        <h3>卖家资格信息加载失败</h3>
        <p>{{ errorMessage }}</p>
        <el-button type="primary" round @click="load()">重新加载</el-button>
      </div>

      <template v-else>
        <div v-if="auth.isAdmin" class="apply-note">
          管理员账号用于平台运营，无需申请卖家资格。
        </div>

        <div v-else-if="auth.canAccessSeller" class="apply-success">
          <div class="success-icon">🎉</div>
          <h3>你已开通卖家资格</h3>
          <p>
            店铺「{{ application?.shopName || '我的店铺' }}」已开通，现在可以进入卖家后台管理店铺，也可以随时回到商城继续购物。
          </p>
          <div class="apply-actions">
            <el-button type="primary" round size="large" @click="router.push({ name: 'seller-products' })">
              进入卖家后台
            </el-button>
            <el-button round size="large" @click="router.push({ name: 'home' })">
              继续逛商城
            </el-button>
          </div>
        </div>

        <div v-else-if="application?.status === 'PENDING'" class="apply-pending">
          <div class="pending-icon">⏳</div>
          <h3>开店申请审核中</h3>
          <p>平台管理员正在审核你的申请，审核结果会通过站内通知告知，请耐心等待。</p>
          <dl class="apply-detail">
            <div>
              <dt>申请店铺</dt>
              <dd>{{ application.shopName }}</dd>
            </div>
            <div>
              <dt>店铺简介</dt>
              <dd>{{ application.description || '暂未填写' }}</dd>
            </div>
            <div>
              <dt>提交时间</dt>
              <dd>{{ formatDateTime(application.createdAt) }}</dd>
            </div>
          </dl>
          <div class="apply-actions">
            <el-button type="primary" round :loading="refreshing" @click="refreshStatus">
              刷新审核状态
            </el-button>
            <el-button round @click="router.push({ name: 'home' })">先回商城逛逛</el-button>
          </div>
        </div>

        <template v-else>
          <div v-if="application?.status === 'REJECTED'" class="rejected-box">
            <strong>上次申请未通过</strong>
            <p>驳回原因：{{ application.reviewRemark || '资料需要进一步完善' }}</p>
            <p class="rejected-hint">
              审核时间：{{ application.reviewedAt ? formatDateTime(application.reviewedAt) : '—' }}，你可以修改店铺信息后重新提交申请。
            </p>
          </div>

          <el-form
            ref="formRef"
            :model="form"
            :rules="rules"
            label-position="top"
            class="apply-form"
            @submit.prevent
          >
            <el-form-item label="店铺名称" prop="shopName">
              <el-input
                v-model="form.shopName"
                size="large"
                maxlength="50"
                show-word-limit
                placeholder="例如：闪电优选店"
              />
            </el-form-item>
            <el-form-item label="店铺简介（选填）" prop="description">
              <el-input
                v-model="form.description"
                type="textarea"
                :rows="4"
                maxlength="255"
                show-word-limit
                placeholder="介绍一下你的主营品类与店铺特色，方便平台审核"
              />
            </el-form-item>
            <el-button
              type="primary"
              size="large"
              round
              class="apply-submit"
              :loading="submitting"
              @click="submit"
            >
              {{ application?.status === 'REJECTED' ? '重新提交开店申请' : '提交开店申请' }}
            </el-button>
          </el-form>
        </template>
      </template>
    </section>
  </div>
</template>

<style scoped>
.seller-apply-view {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.apply-card {
  padding: 26px 28px;
}

.apply-head {
  display: flex;
  justify-content: space-between;
  align-items: flex-start;
  gap: 20px;
  padding-bottom: 20px;
  border-bottom: 1px solid #f3ebe5;
}

.apply-kicker {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 4px 10px;
  border-radius: 999px;
  background: #fff3ec;
  color: #d84314;
  font-size: 12px;
  font-weight: 700;
}

.apply-head h2 {
  margin: 10px 0 6px;
  color: #2c2320;
  font-size: 22px;
}

.apply-head p {
  margin: 0;
  color: #8a7d75;
  font-size: 13.5px;
  line-height: 1.7;
  max-width: 560px;
}

.apply-steps {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px;
  padding: 8px 12px;
  border-radius: 12px;
  background: #fffaf7;
  color: #8a7d75;
  font-size: 12px;
  white-space: nowrap;
}

.apply-steps em {
  color: #d6c6bc;
  font-style: normal;
}

.apply-state {
  padding: 24px 0 8px;
}

.apply-note,
.rejected-box {
  margin-top: 20px;
  padding: 14px 16px;
  border-radius: 12px;
  border: 1px solid #f3d6c5;
  background: #fff8f3;
  color: #8a4a2c;
  font-size: 13.5px;
  line-height: 1.7;
}

.rejected-box strong {
  display: block;
  margin-bottom: 4px;
  color: #c63d12;
}

.rejected-box p {
  margin: 0;
}

.rejected-hint {
  margin-top: 4px !important;
  color: #a3735c;
  font-size: 12.5px;
}

.apply-form {
  max-width: 560px;
  margin-top: 22px;
}

.apply-submit {
  min-width: 190px;
  margin-top: 4px;
}

.apply-success,
.apply-pending {
  padding: 32px 10px 14px;
  text-align: center;
}

.success-icon,
.pending-icon {
  font-size: 42px;
  line-height: 1;
}

.apply-success h3,
.apply-pending h3 {
  margin: 14px 0 8px;
  color: #2c2320;
  font-size: 20px;
}

.apply-success p,
.apply-pending > p {
  margin: 0 auto;
  max-width: 520px;
  color: #8a7d75;
  font-size: 13.5px;
  line-height: 1.8;
}

.apply-detail {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 12px;
  margin: 22px auto 0;
  max-width: 620px;
  text-align: left;
}

.apply-detail div {
  padding: 12px 14px;
  border-radius: 12px;
  background: #fffaf7;
  border: 1px solid #f3ebe5;
}

.apply-detail dt {
  color: #a39891;
  font-size: 11.5px;
}

.apply-detail dd {
  margin: 4px 0 0;
  color: #2c2320;
  font-size: 13.5px;
  font-weight: 600;
  word-break: break-word;
}

.apply-actions {
  display: flex;
  justify-content: center;
  flex-wrap: wrap;
  gap: 10px;
  margin-top: 22px;
}

@media (max-width: 760px) {
  .apply-card {
    padding: 20px;
  }

  .apply-head {
    flex-direction: column;
  }

  .apply-detail {
    grid-template-columns: 1fr;
  }
}
</style>
