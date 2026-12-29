<script setup lang="ts">
import { ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { ApiError, getErrorMessage } from '../api/http'
import { useAuthStore } from '../stores/auth'
import { useCartStore } from '../stores/cart'
import { formatMoney, salesTierLabel } from '../utils/format'
import { hasMultipleActiveSkus } from '../utils/product'
import type { Product } from '../types'
import ProductImage from './ProductImage.vue'

const props = defineProps<{
  product: Product
}>()

const emit = defineEmits<{
  conflict: []
}>()

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()
const cart = useCartStore()
const adding = ref(false)

function goDetail() {
  void router.push({ name: 'product-detail', params: { id: String(props.product.id) } })
}

async function quickAdd() {
  if (adding.value) return
  if (hasMultipleActiveSkus(props.product.skus)) {
    goDetail()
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
  if (props.product.stock <= 0) return
  adding.value = true
  try {
    await cart.addItem(props.product.id, 1)
    ElMessage.success(`已将「${props.product.name}」加入购物车`)
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '加入购物车失败，请稍后重试'))
    if (error instanceof ApiError && error.status === 409) {
      emit('conflict')
    }
  } finally {
    adding.value = false
  }
}
</script>

<template>
  <article class="fm-card product-card" @click="goDetail">
    <div class="product-thumb">
      <ProductImage :src="product.imageUrl" :alt="product.name" />
      <span v-if="product.stock <= 0" class="sold-out-mask">已售罄</span>
    </div>
    <div class="product-body">
      <div class="product-meta">
        <span class="product-cat">{{ product.categoryName || '未分类' }}</span>
        <span class="stock-label" :class="{ soldout: product.stock <= 0 }">
          {{ product.stock > 0 ? salesTierLabel(product.salesCount) : '暂时缺货' }}
        </span>
      </div>
      <h3 class="product-name">{{ product.name }}</h3>
      <p class="product-desc">{{ product.description || '暂无商品描述' }}</p>
      <div class="product-footer">
        <span class="product-price">{{ formatMoney(product.price) }}</span>
        <el-button
          type="primary"
          size="small"
          round
          :loading="adding"
          :disabled="auth.isAdmin || product.stock <= 0 || adding"
          @click.stop="quickAdd"
        >
          {{ auth.isAdmin ? '仅浏览' : product.stock <= 0 ? '已售罄' : '加入购物车' }}
        </el-button>
      </div>
    </div>
  </article>
</template>

<style scoped>
.product-card {
  overflow: hidden;
  cursor: pointer;
  transition: transform 0.18s ease, box-shadow 0.18s ease;
}

.product-card:hover {
  transform: translateY(-3px);
  box-shadow: 0 12px 28px rgba(120, 70, 40, 0.12);
}

.product-thumb {
  position: relative;
  aspect-ratio: 4 / 3;
  overflow: hidden;
}

.product-thumb :deep(.fm-image img) {
  transition: transform 0.35s ease;
}

.product-card:hover .product-thumb :deep(.fm-image img) {
  transform: scale(1.045);
}

.sold-out-mask {
  position: absolute;
  inset: 0;
  display: grid;
  place-items: center;
  background: rgba(38, 28, 22, 0.5);
  color: #fff;
  font-size: 16px;
  font-weight: 700;
  letter-spacing: 2px;
}

.product-body {
  padding: 14px 16px 16px;
}

.product-meta {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.product-cat {
  display: inline-block;
  padding: 2px 8px;
  border-radius: 6px;
  background: #fff1ea;
  color: #d9531e;
  font-size: 12px;
  font-weight: 600;
}

.stock-label {
  color: #9a8f88;
  font-size: 12px;
  white-space: nowrap;
}

.stock-label.soldout {
  color: #c45656;
}

.product-name {
  margin: 8px 0 4px;
  color: #2c2320;
  font-size: 16px;
  line-height: 1.45;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}

.product-desc {
  margin: 0 0 12px;
  min-height: 38px;
  color: #9a8f88;
  font-size: 13px;
  line-height: 1.5;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}

.product-footer {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.product-price {
  color: #f4511e;
  font-size: 20px;
  font-weight: 800;
  line-height: 1.2;
}

@media (max-width: 520px) {
  .product-thumb {
    aspect-ratio: 16 / 9;
  }
}
</style>
