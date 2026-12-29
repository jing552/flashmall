<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { getErrorMessage } from '../../api/http'
import { listFavoritesApi, removeFavoriteApi } from '../../api/user'
import ProductImage from '../../components/ProductImage.vue'
import { useCartStore } from '../../stores/cart'
import { formatDateTime, formatMoney, salesTierLabel } from '../../utils/format'
import type { FavoriteView } from '../../types'

const PAGE_SIZE = 6

const router = useRouter()
const cart = useCartStore()

const favorites = ref<FavoriteView[]>([])
const total = ref(0)
const page = ref(1)
const loading = ref(false)
const loaded = ref(false)
const errorMessage = ref('')
const actingKey = ref('')

let requestSeq = 0

async function loadFavorites(targetPage = page.value) {
  const seq = ++requestSeq
  page.value = targetPage
  loading.value = true
  errorMessage.value = ''
  try {
    const result = await listFavoritesApi({ page: targetPage, size: PAGE_SIZE })
    if (seq !== requestSeq) return
    favorites.value = result.records
    total.value = result.total
    loaded.value = true
    if (result.records.length === 0 && result.total > 0 && targetPage > 1) {
      const lastPage = Math.max(1, Math.ceil(result.total / PAGE_SIZE))
      if (lastPage !== targetPage) {
        void loadFavorites(lastPage)
      }
    }
  } catch (error) {
    if (seq !== requestSeq) return
    favorites.value = []
    total.value = 0
    loaded.value = true
    errorMessage.value = getErrorMessage(error, '收藏加载失败，请稍后重试')
  } finally {
    if (seq === requestSeq) loading.value = false
  }
}

onMounted(() => {
  void loadFavorites(1)
})

function handlePageChange(nextPage: number) {
  if (nextPage === page.value) return
  void loadFavorites(nextPage)
  window.scrollTo({ top: 0, behavior: 'smooth' })
}

async function handleRemove(item: FavoriteView) {
  if (actingKey.value) return
  actingKey.value = `remove-${item.productId}`
  try {
    await removeFavoriteApi(item.productId)
    ElMessage.success('已取消收藏')
    await loadFavorites(page.value)
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '取消收藏失败，请稍后重试'))
  } finally {
    actingKey.value = ''
  }
}

async function handleAddToCart(item: FavoriteView) {
  if (actingKey.value) return
  if (!item.onSale) {
    ElMessage.warning('该商品已下架，请看看其他好物吧')
    return
  }
  if (item.stock <= 0) {
    ElMessage.warning('该商品暂时缺货，请稍后再来看看')
    return
  }
  if ((item.skuCount ?? 0) > 1) {
    void router.push({ name: 'product-detail', params: { id: String(item.productId) } })
    return
  }
  actingKey.value = `cart-${item.productId}`
  try {
    await cart.addItem(item.productId, 1)
    ElMessage.success(`已将「${item.name}」加入购物车`)
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '加入购物车失败，请稍后重试'))
    await loadFavorites(page.value)
  } finally {
    actingKey.value = ''
  }
}
</script>

<template>
  <div class="favorites-view">
    <div class="panel-head">
      <div>
        <h2>我的收藏</h2>
        <p class="muted">共 {{ total }} 件心愿好物，喜欢就先收藏起来</p>
      </div>
      <el-button round @click="router.push({ name: 'home' })">去逛逛更多好物</el-button>
    </div>

    <div v-if="errorMessage" class="state-card error-state compact">
      <div class="state-icon">⚠️</div>
      <h3>收藏加载失败</h3>
      <p>{{ errorMessage }}</p>
      <el-button type="primary" round @click="loadFavorites(page)">重新加载</el-button>
    </div>

    <div v-else-if="loading && !loaded" class="fm-card panel-card">
      <el-skeleton animated :rows="5" />
    </div>

    <div v-else-if="favorites.length === 0" class="state-card empty-state">
      <div class="state-icon">❤️</div>
      <h3>还没有收藏商品</h3>
      <p>在商品详情页点击「收藏」，把心仪好物放进心愿单吧</p>
      <el-button type="primary" round @click="router.push({ name: 'home' })">去挑好物</el-button>
    </div>

    <template v-else>
      <div v-loading="loading" class="favorite-grid">
        <article v-for="item in favorites" :key="item.id" class="fm-card favorite-card">
          <router-link
            :to="{ name: 'product-detail', params: { id: String(item.productId) } }"
            class="favorite-thumb"
          >
            <ProductImage :src="item.imageUrl" :alt="item.name" />
            <span v-if="!item.onSale" class="state-mask">已下架</span>
            <span v-else-if="item.stock <= 0" class="state-mask">已售罄</span>
          </router-link>

          <div class="favorite-body">
            <span class="favorite-cat">{{ item.categoryName || '未分类' }}</span>
            <router-link
              :to="{ name: 'product-detail', params: { id: String(item.productId) } }"
              class="favorite-name"
            >
              {{ item.name }}
            </router-link>
            <div class="favorite-meta">
              <span class="favorite-price">{{ formatMoney(item.price) }}</span>
              <span v-if="!item.onSale" class="off-text">已下架</span>
              <span v-else-if="item.stock <= 0" class="off-text">暂时缺货</span>
              <span v-else class="stock-text">{{ salesTierLabel(item.salesCount) }}</span>
            </div>
            <span class="favorite-time">收藏于 {{ formatDateTime(item.createdAt) }}</span>

            <div class="favorite-actions">
              <el-button
                type="primary"
                size="small"
                round
                :loading="actingKey === `cart-${item.productId}`"
                :disabled="actingKey !== '' || !item.onSale || item.stock <= 0"
                @click="handleAddToCart(item)"
              >
                加入购物车
              </el-button>
              <el-button
                size="small"
                round
                plain
                :loading="actingKey === `remove-${item.productId}`"
                :disabled="actingKey !== ''"
                @click="handleRemove(item)"
              >
                取消收藏
              </el-button>
            </div>
          </div>
        </article>
      </div>

      <div v-if="total > PAGE_SIZE" class="favorite-pagination">
        <el-pagination
          background
          layout="prev, pager, next"
          :total="total"
          :page-size="PAGE_SIZE"
          :current-page="page"
          @current-change="handlePageChange"
        />
      </div>
    </template>
  </div>
</template>

<style scoped>
.favorites-view {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.panel-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
}

.panel-head h2 {
  margin: 0;
  color: #2c2320;
  font-size: 19px;
}

.panel-head p {
  margin: 5px 0 0;
}

.panel-card {
  padding: 22px;
}

.favorite-grid {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 16px;
  min-height: 80px;
}

.favorite-card {
  display: flex;
  flex-direction: column;
  overflow: hidden;
}

.favorite-thumb {
  position: relative;
  display: block;
  aspect-ratio: 4 / 3;
  overflow: hidden;
  background: #f5ede7;
}

.state-mask {
  position: absolute;
  inset: 0;
  display: grid;
  place-items: center;
  background: rgba(44, 35, 32, 0.52);
  color: #fff;
  font-size: 15px;
  font-weight: 700;
  letter-spacing: 1px;
}

.favorite-body {
  display: flex;
  flex-direction: column;
  gap: 6px;
  padding: 14px 15px 15px;
}

.favorite-cat {
  align-self: flex-start;
  padding: 2px 8px;
  border-radius: 6px;
  background: #fff1e8;
  color: #d9531e;
  font-size: 11px;
  font-weight: 700;
}

.favorite-name {
  color: #2c2320;
  font-size: 15px;
  font-weight: 700;
  line-height: 1.45;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
  min-height: 43px;
}

.favorite-name:hover {
  color: #f4511e;
}

.favorite-meta {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: 8px;
}

.favorite-price {
  color: #f4511e;
  font-size: 20px;
  font-weight: 800;
}

.stock-text {
  color: #8a7f78;
  font-size: 12px;
}

.off-text {
  color: #c45656;
  font-size: 12px;
  font-weight: 600;
}

.favorite-time {
  color: #aba19a;
  font-size: 11px;
}

.favorite-actions {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin-top: 6px;
}

.favorite-actions .el-button + .el-button {
  margin-left: 0;
}

.favorite-pagination {
  display: flex;
  justify-content: center;
  margin-top: 4px;
}

@media (max-width: 1000px) {
  .favorite-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}

@media (max-width: 600px) {
  .favorite-grid {
    grid-template-columns: 1fr;
  }
}
</style>
