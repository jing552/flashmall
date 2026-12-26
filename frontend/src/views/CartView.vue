<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { getErrorMessage } from '../api/http'
import ProductImage from '../components/ProductImage.vue'
import { useCartStore } from '../stores/cart'
import { confirmDialog } from '../utils/dialog'
import { formatMoney } from '../utils/format'
import type { CartItemView } from '../types'

const router = useRouter()
const cart = useCartStore()

const errorMessage = ref('')
const updatingId = ref<number | null>(null)
const removingId = ref<number | null>(null)
const clearing = ref(false)

const selectedTotal = computed(() => {
  const cents = cart.selectedItems.reduce((sum, item) => sum + Math.round(Number(item.subtotal) * 100), 0)
  return cents / 100
})

const hasInvalidSelected = computed(() =>
  cart.selectedItems.some((item) => !item.onSale || !item.stockEnough || item.quantity > item.stock),
)

async function reloadCart() {
  errorMessage.value = ''
  try {
    await cart.fetchCart()
  } catch (error) {
    errorMessage.value = getErrorMessage(error, '购物车加载失败，请稍后重试')
  }
}

onMounted(() => {
  void reloadCart()
})

function maxQuantity(stock: number): number {
  return stock > 0 ? Math.min(stock, 9999) : 1
}

function toggleItem(skuId: number, value: unknown) {
  cart.toggleItem(skuId, Boolean(value))
}

function toggleAll(value: unknown) {
  cart.toggleAll(Boolean(value))
}

async function handleQuantityChange(item: CartItemView, raw: number | undefined) {
  if (updatingId.value !== null || removingId.value !== null || clearing.value) return
  const value = Number(raw)
  if (!Number.isFinite(value) || value === item.quantity) return
  updatingId.value = item.skuId
  try {
    await cart.updateItem(item.skuId, value)
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '修改数量失败，请稍后重试'))
    await cart.fetchCart().catch(() => undefined)
  } finally {
    updatingId.value = null
  }
}

async function handleRemove(item: CartItemView) {
  if (removingId.value !== null || updatingId.value !== null || clearing.value) return
  const ok = await confirmDialog(`确定从购物车移除「${item.name}」吗？`, '移除商品', 'warning')
  if (!ok) return
  removingId.value = item.skuId
  try {
    await cart.removeItem(item.skuId)
    ElMessage.success('商品已删除')
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '移除商品失败，请稍后重试'))
    await reloadCart()
  } finally {
    removingId.value = null
  }
}

async function handleClear() {
  if (clearing.value || cart.items.length === 0) return
  const ok = await confirmDialog('确定清空购物车吗？', '清空购物车', 'warning')
  if (!ok) return
  clearing.value = true
  try {
    await cart.clear()
    ElMessage.success('购物车已清空')
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '清空购物车失败，请稍后重试'))
    await reloadCart()
  } finally {
    clearing.value = false
  }
}

function goCheckout() {
  if (cart.selectedItems.length === 0 || hasInvalidSelected.value) return
  const skuIds = cart.selectedItems.map((item) => item.skuId).join(',')
  void router.push({ name: 'checkout', query: { skuIds } })
}
</script>

<template>
  <div class="cart-view page-container">
    <div class="page-heading">
      <div>
        <h1>我的购物车</h1>
        <p v-if="cart.items.length > 0">共 {{ cart.totalQuantity }} 件商品，勾选后即可结算</p>
      </div>
    </div>

    <div v-if="errorMessage" class="state-card error-state">
      <div class="state-icon">⚠️</div>
      <h3>购物车加载失败</h3>
      <p>{{ errorMessage }}</p>
      <el-button type="primary" round @click="reloadCart">重新加载</el-button>
    </div>

    <div v-else-if="!cart.loaded && cart.loading" class="state-card">
      <el-skeleton animated :rows="5" style="width: 100%" />
    </div>

    <div v-else-if="cart.items.length === 0" class="state-card empty-state">
      <div class="state-icon">🛒</div>
      <h3>购物车还是空的</h3>
      <p>去挑选几件心仪的好物吧</p>
      <el-button type="primary" round @click="router.push({ name: 'home' })">去逛逛</el-button>
    </div>

    <template v-else>
      <div class="fm-card cart-card">
        <div class="cart-toolbar">
          <el-checkbox
            :model-value="cart.allSelected"
            :indeterminate="cart.someSelected"
            @change="(value: unknown) => toggleAll(value)"
          >
            全选
          </el-checkbox>
          <span class="cart-selected-count">
            已选 {{ cart.selectedItems.length }} 种商品 / {{ cart.selectedQuantity }} 件
          </span>
          <el-button text type="danger" :loading="clearing" :disabled="clearing" @click="handleClear">
            清空购物车
          </el-button>
        </div>

        <div class="cart-items">
          <div
            v-for="item in cart.items"
            :key="item.skuId"
            class="cart-item"
            :class="{ 'is-invalid': !item.onSale || !item.stockEnough || item.quantity > item.stock }"
          >
            <el-checkbox
              :model-value="cart.isSelected(item.skuId)"
              :disabled="updatingId === item.skuId || removingId === item.skuId"
              @change="(value: unknown) => toggleItem(item.skuId, value)"
            />

            <router-link :to="{ name: 'product-detail', params: { id: String(item.productId) } }" class="cart-thumb">
              <ProductImage :src="item.imageUrl" :alt="item.name" />
            </router-link>

            <div class="cart-info">
              <router-link
                :to="{ name: 'product-detail', params: { id: String(item.productId) } }"
                class="cart-name"
              >
                {{ item.name }}
              </router-link>
              <span v-if="item.skuName && item.skuName !== '默认规格'" class="cart-sku">
                规格：{{ item.skuName }}
              </span>
              <div class="cart-tags">
                <span v-if="!item.onSale" class="warn-tag">商品已下架</span>
                <span v-else-if="item.stock <= 0" class="warn-tag">商品已售罄</span>
                <span v-else-if="!item.stockEnough || item.quantity > item.stock" class="warn-tag">
                  库存不足，请减少购买数量
                </span>
                <span v-else class="cart-stock">有货</span>
              </div>
            </div>

            <div class="cart-unit-price">{{ formatMoney(item.price) }}</div>

            <div class="cart-qty-wrap">
              <el-input-number
                :model-value="item.quantity"
                :min="1"
                :max="maxQuantity(item.stock)"
                :disabled="updatingId === item.skuId || removingId === item.skuId || clearing || !item.onSale || item.stock <= 0"
                size="small"
                @change="(value: number | undefined) => handleQuantityChange(item, value)"
              />
              <span class="cart-subtotal">{{ formatMoney(item.subtotal) }}</span>
            </div>

            <el-button
              text
              type="danger"
              :loading="removingId === item.skuId"
              :disabled="removingId !== null || updatingId !== null || clearing"
              @click="handleRemove(item)"
            >
              删除
            </el-button>
          </div>
        </div>
      </div>

      <div class="fm-card cart-settlement">
        <div class="settlement-summary">
          <span class="settlement-label">已选合计（{{ cart.selectedQuantity }} 件）：</span>
          <span class="settlement-total">{{ formatMoney(selectedTotal) }}</span>
        </div>
        <div class="settlement-actions">
          <span v-if="hasInvalidSelected" class="warn-text">
            部分商品状态有变化，请调整后再结算
          </span>
          <el-button
            type="primary"
            size="large"
            round
            :disabled="cart.selectedItems.length === 0 || hasInvalidSelected"
            @click="goCheckout"
          >
            去结算
          </el-button>
        </div>
      </div>
    </template>
  </div>
</template>

<style scoped>
.cart-view {
  padding-top: 24px;
}

.cart-card {
  padding: 6px 22px 8px;
}

.cart-toolbar {
  display: flex;
  align-items: center;
  gap: 14px;
  padding: 14px 0;
  border-bottom: 1px solid #f1e8e2;
}

.cart-selected-count {
  flex: 1;
  color: #9a8f88;
  font-size: 13px;
}

.cart-item {
  display: grid;
  grid-template-columns: 24px 84px minmax(0, 1fr) 100px 190px 64px;
  align-items: center;
  gap: 14px;
  padding: 18px 0;
  border-bottom: 1px solid #f5efeb;
}

.cart-item:last-child {
  border-bottom: none;
}

.cart-item.is-invalid .cart-thumb,
.cart-item.is-invalid .cart-name {
  opacity: 0.72;
}

.cart-thumb {
  width: 84px;
  height: 84px;
  border-radius: 12px;
  overflow: hidden;
  display: block;
}

.cart-info {
  min-width: 0;
}

.cart-name {
  display: block;
  color: #2c2320;
  font-size: 15px;
  font-weight: 600;
  line-height: 1.5;
  overflow: hidden;
  text-overflow: ellipsis;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
}

.cart-name:hover {
  color: #f4511e;
}

.cart-sku {
  display: block;
  margin-top: 3px;
  color: #9a8f88;
  font-size: 12px;
  line-height: 1.5;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.cart-tags {
  margin-top: 6px;
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  font-size: 12px;
}

.cart-stock {
  color: #9a8f88;
}

.warn-tag {
  padding: 1px 8px;
  border-radius: 6px;
  background: #fff1e8;
  color: #d9531e;
  font-weight: 600;
}

.cart-unit-price {
  color: #5c4a40;
  font-size: 14px;
  text-align: right;
}

.cart-qty-wrap {
  display: flex;
  flex-direction: column;
  align-items: flex-end;
  gap: 6px;
}

.cart-subtotal {
  color: #f4511e;
  font-size: 15px;
  font-weight: 700;
}

.cart-settlement {
  position: sticky;
  bottom: 16px;
  z-index: 5;
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 12px;
  margin-top: 18px;
  padding: 16px 22px;
  box-shadow: 0 10px 26px rgba(120, 70, 40, 0.12);
}

.settlement-summary {
  display: flex;
  align-items: baseline;
  flex-wrap: wrap;
  gap: 6px;
}

.settlement-label {
  color: #5c4a40;
  font-size: 14px;
}

.settlement-total {
  color: #f4511e;
  font-size: 26px;
  font-weight: 800;
}

.settlement-actions {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 12px;
}

.settlement-actions .el-button {
  min-width: 140px;
}

@media (max-width: 860px) {
  .cart-card {
    padding: 4px 14px 8px;
  }

  .cart-toolbar {
    flex-wrap: wrap;
    gap: 8px;
  }

  .cart-selected-count {
    flex: 1 1 100%;
    order: 3;
  }

  .cart-item {
    grid-template-columns: 24px 72px minmax(0, 1fr) auto;
    grid-template-areas:
      'check thumb info delete'
      'check thumb price price'
      'check thumb qty qty';
    gap: 8px 10px;
    align-items: start;
  }

  .cart-item > .el-checkbox {
    grid-area: check;
    align-self: center;
  }

  .cart-thumb {
    grid-area: thumb;
    width: 72px;
    height: 72px;
  }

  .cart-info {
    grid-area: info;
  }

  .cart-unit-price {
    grid-area: price;
    text-align: left;
    color: #9a8f88;
    font-size: 13px;
  }

  .cart-qty-wrap {
    grid-area: qty;
    flex-direction: row;
    align-items: center;
    justify-content: space-between;
  }

  .cart-item > .el-button {
    grid-area: delete;
  }

  .cart-settlement {
    position: static;
  }

  .settlement-actions {
    width: 100%;
    justify-content: flex-end;
  }
}
</style>
