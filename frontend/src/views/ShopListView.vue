<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { listShopsApi } from '../api/catalog'
import { getErrorMessage } from '../api/http'
import type { ShopPublicView } from '../types'

const router = useRouter()
const shops = ref<ShopPublicView[]>([])
const loading = ref(false)
const loaded = ref(false)
const errorMessage = ref('')
const keywordInput = ref('')
const keyword = ref('')
let requestSeq = 0

async function loadShops() {
  const seq = ++requestSeq
  loading.value = true
  errorMessage.value = ''
  try {
    const result = await listShopsApi(keyword.value)
    if (seq !== requestSeq) return
    shops.value = result
    loaded.value = true
  } catch (error) {
    if (seq !== requestSeq) return
    shops.value = []
    errorMessage.value = getErrorMessage(error, '店铺列表加载失败，请稍后重试')
    loaded.value = true
  } finally {
    if (seq === requestSeq) loading.value = false
  }
}

function searchShops() {
  keyword.value = keywordInput.value.trim()
  void loadShops()
}

function resetSearch() {
  keywordInput.value = ''
  keyword.value = ''
  void loadShops()
}

onMounted(() => {
  void loadShops()
})
</script>

<template>
  <div class="shop-list-view page-container">
    <div class="shop-list-hero fm-card">
      <div>
        <span class="shop-list-kicker">🏪 店铺列表</span>
        <h1>发现精选店铺</h1>
        <p>查看平台各店铺简介与在售商品，进入店铺主页逛更多好物</p>
      </div>
      <el-button round @click="router.push({ name: 'home' })">返回首页</el-button>
    </div>

    <div class="shop-list-toolbar fm-card">
      <el-input
        v-model="keywordInput"
        class="shop-search-input"
        placeholder="搜索店铺名称或简介"
        clearable
        @keyup.enter="searchShops"
        @clear="searchShops"
      />
      <el-button type="primary" round @click="searchShops">搜索店铺</el-button>
      <el-button v-if="keyword" round @click="resetSearch">重置</el-button>
    </div>

    <div v-if="errorMessage" class="state-card error-state">
      <div class="state-icon">⚠️</div>
      <h3>店铺列表加载失败</h3>
      <p>{{ errorMessage }}</p>
      <el-button type="primary" round @click="loadShops">重新加载</el-button>
    </div>

    <div v-else-if="loading && !loaded" class="shop-list-grid">
      <div v-for="index in 6" :key="index" class="fm-card shop-list-card shop-list-skeleton">
        <el-skeleton animated :rows="4" />
      </div>
    </div>

    <div v-else-if="shops.length === 0" class="state-card empty-state">
      <div class="state-icon">🏪</div>
      <h3>{{ keyword ? '没有找到相关店铺' : '暂无店铺' }}</h3>
      <p>{{ keyword ? '换个关键词再试试，或查看全部店铺' : '平台店铺正在筹备中，敬请期待' }}</p>
      <el-button v-if="keyword" type="primary" round @click="resetSearch">查看全部店铺</el-button>
    </div>

    <div v-else v-loading="loading" class="shop-list-grid">
      <router-link
        v-for="shop in shops"
        :key="shop.id"
        :to="{ name: 'shop-home', params: { id: String(shop.id) } }"
        class="fm-card shop-list-card"
      >
        <div class="shop-card-head">
          <span class="shop-list-icon">🏪</span>
          <div class="shop-card-title">
            <h2>{{ shop.name }}</h2>
            <span>{{ shop.productCount }} 件在售商品</span>
          </div>
        </div>
        <p class="shop-card-desc">{{ shop.description || '这家店铺还没有填写简介' }}</p>
        <span class="shop-card-link">进入店铺主页 ›</span>
      </router-link>
    </div>
  </div>
</template>

<style scoped>
.shop-list-view {
  padding-top: 22px;
  padding-bottom: 32px;
}

.shop-list-hero {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  padding: 20px 24px;
  margin-bottom: 16px;
  background:
    radial-gradient(circle at 90% 20%, rgba(255, 173, 92, 0.22), transparent 38%),
    linear-gradient(120deg, #fff8f2 0%, #fff 62%);
}

.shop-list-kicker {
  display: inline-flex;
  padding: 3px 10px;
  border-radius: 999px;
  background: #fff0e5;
  color: #d9531e;
  font-size: 12px;
  font-weight: 700;
}

.shop-list-hero h1 {
  margin: 8px 0 4px;
  color: #2c2320;
  font-size: 24px;
  line-height: 1.35;
}

.shop-list-hero p {
  margin: 0;
  color: #9a8f88;
  font-size: 13px;
}

.shop-list-toolbar {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 10px;
  padding: 12px 16px;
  margin-bottom: 18px;
}

.shop-search-input {
  width: 300px;
  max-width: 100%;
}

.shop-list-grid {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 16px;
  min-height: 120px;
}

.shop-list-card {
  display: flex;
  flex-direction: column;
  gap: 12px;
  padding: 18px;
  color: inherit;
  text-decoration: none;
  transition: transform 0.18s ease, box-shadow 0.18s ease;
}

.shop-list-card:hover {
  transform: translateY(-3px);
  box-shadow: 0 12px 28px rgba(120, 70, 40, 0.12);
}

.shop-card-head {
  display: flex;
  align-items: center;
  gap: 12px;
}

.shop-list-icon {
  flex: 0 0 48px;
  display: grid;
  place-items: center;
  width: 48px;
  height: 48px;
  border-radius: 14px;
  background: linear-gradient(135deg, #fff0e5, #ffe2d1);
  font-size: 24px;
}

.shop-card-title {
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 3px;
}

.shop-card-title h2 {
  margin: 0;
  color: #2c2320;
  font-size: 17px;
  line-height: 1.4;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.shop-card-title span {
  color: #d9531e;
  font-size: 12px;
  font-weight: 700;
}

.shop-card-desc {
  margin: 0;
  min-height: 42px;
  color: #8a7f78;
  font-size: 13px;
  line-height: 1.6;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}

.shop-card-link {
  margin-top: auto;
  color: #d9531e;
  font-size: 12.5px;
  font-weight: 700;
}

.shop-list-skeleton {
  cursor: default;
}

@media (max-width: 1000px) {
  .shop-list-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}

@media (max-width: 640px) {
  .shop-list-grid {
    grid-template-columns: 1fr;
  }

  .shop-list-hero {
    align-items: flex-start;
    flex-direction: column;
    padding: 18px;
  }
}
</style>
