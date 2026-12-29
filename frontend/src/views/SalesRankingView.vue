<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { listProductsApi } from '../api/catalog'
import { ApiError, getErrorMessage } from '../api/http'
import ProductImage from '../components/ProductImage.vue'
import { useAuthStore } from '../stores/auth'
import { useCartStore } from '../stores/cart'
import { hasMultipleActiveSkus } from '../utils/product'
import { formatMoney, salesTierLabel } from '../utils/format'
import type { Product } from '../types'

const RANKING_SIZE = 10

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()
const cart = useCartStore()

const products = ref<Product[]>([])
const loading = ref(true)
const errorMessage = ref('')
const addingId = ref<number | null>(null)

async function loadRanking() {
  loading.value = true
  errorMessage.value = ''
  try {
    const result = await listProductsApi({
      page: 1,
      size: RANKING_SIZE,
      sort: 'sales_desc',
    })
    products.value = result.records
  } catch (error) {
    products.value = []
    errorMessage.value = getErrorMessage(error, '销量榜加载失败，请稍后重试')
  } finally {
    loading.value = false
  }
}

onMounted(() => {
  void loadRanking()
})

function goDetail(id: number) {
  void router.push({ name: 'product-detail', params: { id: String(id) } })
}

async function quickAdd(product: Product) {
  if (addingId.value !== null) return
  if (hasMultipleActiveSkus(product.skus)) {
    goDetail(product.id)
    return
  }
  if (auth.isAdmin) {
    ElMessage.info('管理员账号仅支持浏览商品')
    return
  }
  if (!auth.isLoggedIn) {
    ElMessage.info('请先登录后再加入购物车')
    await router.push({ name: 'login', query: { redirect: route.fullPath } })
    return
  }
  if (product.stock <= 0) return
  addingId.value = product.id
  try {
    await cart.addItem(product.id, 1)
    ElMessage.success(`已将「${product.name}」加入购物车`)
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '加入购物车失败，请稍后重试'))
    if (error instanceof ApiError && error.status === 409) {
      await loadRanking()
    }
  } finally {
    addingId.value = null
  }
}
</script>

<template>
  <div class="ranking-view page-container">
    <div class="ranking-hero fm-card">
      <div>
        <span class="ranking-kicker">🔥 人气排行</span>
        <h1>销量榜 TOP 10</h1>
        <p>按累计销量精选的人气好物，点击商品进入详情页查看并购买</p>
      </div>
      <el-button round @click="router.push({ name: 'home' })">返回商城</el-button>
    </div>

    <div v-if="loading" class="ranking-list">
      <div v-for="index in 5" :key="index" class="fm-card ranking-row skeleton-row">
        <el-skeleton animated :rows="2" />
      </div>
    </div>

    <div v-else-if="errorMessage" class="state-card error-state">
      <div class="state-icon">⚠️</div>
      <h3>销量榜加载失败</h3>
      <p>{{ errorMessage }}</p>
      <el-button type="primary" round @click="loadRanking">重新加载</el-button>
    </div>

    <div v-else-if="products.length === 0" class="state-card empty-state">
      <div class="state-icon">🏆</div>
      <h3>暂无上榜商品</h3>
      <p>去商城逛逛，发现更多人气好物吧</p>
      <el-button type="primary" round @click="router.push({ name: 'home' })">返回商城</el-button>
    </div>

    <div v-else class="ranking-list">
      <article
        v-for="(product, index) in products"
        :key="product.id"
        class="fm-card ranking-row"
        :class="{ 'top-three': index < 3 }"
        @click="goDetail(product.id)"
      >
        <div class="ranking-rank" :class="`rank-${index + 1}`">
          {{ index + 1 }}
        </div>

        <div class="ranking-thumb">
          <ProductImage :src="product.imageUrl" :alt="product.name" />
          <span v-if="product.stock <= 0" class="ranking-soldout">暂时缺货</span>
        </div>

        <div class="ranking-info">
          <div class="ranking-meta">
            <span class="ranking-cat">{{ product.categoryName || '未分类' }}</span>
            <router-link
              v-if="product.shopId && product.shopName"
              :to="{ name: 'shop-home', params: { id: String(product.shopId) } }"
              class="ranking-shop ranking-shop-link"
              @click.stop
            >
              🏪 {{ product.shopName }}
            </router-link>
            <span v-else-if="product.shopName" class="ranking-shop">🏪 {{ product.shopName }}</span>
          </div>
          <h2>{{ product.name }}</h2>
          <p>{{ product.description || '暂无商品描述' }}</p>
        </div>

        <div class="ranking-price-col">
          <div class="ranking-price">{{ formatMoney(product.price) }}</div>
          <span class="ranking-stock" :class="{ soldout: product.stock <= 0 }">
            {{ product.stock > 0 ? salesTierLabel(product.salesCount) : '暂时缺货' }}
          </span>
        </div>

        <div class="ranking-actions">
          <el-button
            type="primary"
            round
            :loading="addingId === product.id"
            :disabled="auth.isAdmin || product.stock <= 0 || addingId !== null"
            @click.stop="quickAdd(product)"
          >
            {{ auth.isAdmin ? '仅浏览' : product.stock <= 0 ? '已售罄' : '加入购物车' }}
          </el-button>
          <el-button round @click.stop="goDetail(product.id)">查看详情</el-button>
        </div>
      </article>
    </div>
  </div>
</template>

<style scoped>
.ranking-view {
  padding-top: 22px;
  padding-bottom: 32px;
}

.ranking-hero {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  padding: 22px 26px;
  margin-bottom: 18px;
  background:
    radial-gradient(circle at 90% 20%, rgba(255, 173, 92, 0.28), transparent 38%),
    linear-gradient(120deg, #fff7f0 0%, #fff 60%);
}

.ranking-kicker {
  display: inline-flex;
  padding: 3px 10px;
  border-radius: 999px;
  background: #fff0e5;
  color: #d9531e;
  font-size: 12px;
  font-weight: 700;
}

.ranking-hero h1 {
  margin: 8px 0 4px;
  color: #2c2320;
  font-size: 26px;
  line-height: 1.25;
}

.ranking-hero p {
  margin: 0;
  color: #9a8f88;
  font-size: 13px;
}

.ranking-list {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.ranking-row {
  display: flex;
  align-items: center;
  gap: 16px;
  padding: 12px 18px;
  cursor: pointer;
  transition: transform 0.18s ease, box-shadow 0.18s ease, border-color 0.18s ease;
}

.ranking-row:hover {
  transform: translateY(-2px);
  border-color: #f5bda7;
  box-shadow: 0 12px 28px rgba(120, 70, 40, 0.12);
}

.ranking-row.top-three {
  border-color: #f6d5c2;
  background: linear-gradient(90deg, #fffaf6 0%, #ffffff 65%);
}

.skeleton-row {
  cursor: default;
  min-height: 108px;
}

.ranking-rank {
  display: grid;
  place-items: center;
  flex: 0 0 38px;
  width: 38px;
  height: 38px;
  border-radius: 12px;
  background: #f7f1ec;
  color: #9a8f88;
  font-size: 17px;
  font-weight: 800;
  font-variant-numeric: tabular-nums;
}

.ranking-rank.rank-1 {
  background: linear-gradient(135deg, #ffb347, #f4511e);
  color: #fff;
  box-shadow: 0 6px 14px rgba(244, 81, 30, 0.3);
}

.ranking-rank.rank-2 {
  background: linear-gradient(135deg, #a9bdd9, #6f88aa);
  color: #fff;
  box-shadow: 0 6px 14px rgba(111, 136, 170, 0.26);
}

.ranking-rank.rank-3 {
  background: linear-gradient(135deg, #e5b68d, #b97a46);
  color: #fff;
  box-shadow: 0 6px 14px rgba(185, 122, 70, 0.24);
}

.ranking-thumb {
  position: relative;
  flex: 0 0 132px;
  width: 132px;
  height: 94px;
  overflow: hidden;
  border-radius: 12px;
}

.ranking-thumb :deep(.fm-image img) {
  transition: transform 0.35s ease;
}

.ranking-row:hover .ranking-thumb :deep(.fm-image img) {
  transform: scale(1.05);
}

.ranking-soldout {
  position: absolute;
  inset: 0;
  display: grid;
  place-items: center;
  background: rgba(38, 28, 22, 0.55);
  color: #fff;
  font-size: 12px;
  font-weight: 700;
}

.ranking-info {
  flex: 1;
  min-width: 0;
}

.ranking-meta {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
  margin-bottom: 5px;
}

.ranking-cat {
  padding: 2px 8px;
  border-radius: 6px;
  background: #fff1ea;
  color: #d9531e;
  font-size: 11px;
  font-weight: 600;
}

.ranking-shop {
  color: #9a8f88;
  font-size: 11px;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.ranking-shop-link {
  text-decoration: none;
  cursor: pointer;
  transition: color 0.16s ease;
}

.ranking-shop-link:hover {
  color: #d9531e;
}

.ranking-info h2 {
  margin: 0 0 4px;
  color: #2c2320;
  font-size: 17px;
  line-height: 1.4;
  overflow: hidden;
  white-space: nowrap;
  text-overflow: ellipsis;
}

.ranking-info p {
  margin: 0;
  color: #9a8f88;
  font-size: 12.5px;
  line-height: 1.5;
  display: -webkit-box;
  overflow: hidden;
  -webkit-line-clamp: 1;
  -webkit-box-orient: vertical;
}

.ranking-price-col {
  flex: 0 0 96px;
  text-align: right;
}

.ranking-price {
  color: #f4511e;
  font-size: 20px;
  font-weight: 800;
  line-height: 1.2;
}

.ranking-stock {
  display: inline-block;
  margin-top: 3px;
  color: #9a8f88;
  font-size: 11.5px;
}

.ranking-stock.soldout {
  color: #c45656;
}

.ranking-actions {
  display: flex;
  flex: 0 0 auto;
  flex-direction: column;
  gap: 6px;
  width: 110px;
}

.ranking-actions :deep(.el-button) {
  width: 100%;
  margin: 0;
}

@media (max-width: 900px) {
  .ranking-row {
    flex-wrap: wrap;
    gap: 10px 12px;
    padding: 12px 14px;
  }

  .ranking-info {
    flex: 1 1 calc(100% - 220px);
  }

  .ranking-price-col {
    flex: 1;
    text-align: left;
  }

  .ranking-actions {
    flex-direction: row;
    width: auto;
  }

  .ranking-actions :deep(.el-button) {
    width: auto;
  }
}

@media (max-width: 620px) {
  .ranking-hero {
    flex-direction: column;
    align-items: flex-start;
    padding: 18px;
  }

  .ranking-thumb {
    flex-basis: 96px;
    width: 96px;
    height: 74px;
  }

  .ranking-info {
    flex: 1 1 calc(100% - 150px);
  }

  .ranking-info p {
    display: none;
  }

  .ranking-price-col {
    flex: 0 0 auto;
    margin-left: 60px;
  }

  .ranking-actions {
    flex: 1 1 100%;
    justify-content: flex-end;
  }
}
</style>
