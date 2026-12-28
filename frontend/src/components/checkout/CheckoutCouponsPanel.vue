<script setup lang="ts">
import type { CheckoutCouponView } from '../../types'
import { formatDateTime, formatMoney } from '../../utils/format'

defineProps<{
  shopName: string
  shopSubtotal: number
  shopDiscount: number
  coupons: CheckoutCouponView[]
  selectedUserCouponIds: number[]
  loading: boolean
  applying: boolean
  maxStackable: number
}>()

const emit = defineEmits<{
  toggle: [coupon: CheckoutCouponView]
  clear: []
}>()

function formatCouponDate(value?: string): string {
  return value ? formatDateTime(value).slice(0, 10) : '—'
}
</script>

<template>
  <section class="fm-card checkout-card coupon-card">
    <div class="card-head">
      <div class="coupon-shop-title">
        <h2>{{ shopName }} · 优惠券</h2>
        <span class="coupon-shop-subtotal">
          本店小计 {{ formatMoney(shopSubtotal) }}
          <template v-if="shopDiscount > 0">，已优惠 {{ formatMoney(shopDiscount) }}</template>
        </span>
      </div>
      <router-link :to="{ name: 'campaign-year-end' }" class="manage-address">去领券中心</router-link>
    </div>
    <p class="coupon-rule-tip">
      每个店铺订单独立用券：可叠加券最多同享 {{ maxStackable }} 张，不可叠加券仅可单独使用；每张券按各自的适用范围和门槛独立计算。
    </p>

    <div v-if="loading && coupons.length === 0" class="coupon-empty">优惠券加载中...</div>
    <div v-else-if="coupons.length === 0" class="coupon-empty">
      本店暂无可用优惠券，
      <router-link :to="{ name: 'campaign-year-end' }" class="coupon-link">去领券中心看看</router-link>
    </div>
    <div v-else class="coupon-options">
      <button
        type="button"
        class="coupon-option none-option"
        :class="{ active: selectedUserCouponIds.length === 0 }"
        :disabled="applying"
        @click="emit('clear')"
      >
        <span class="option-radio"></span>
        <span class="coupon-option-main">
          <strong>本店不使用优惠券</strong>
          <small>保留优惠券，下次下单再用</small>
        </span>
      </button>
      <button
        v-for="coupon in coupons"
        :key="coupon.userCouponId"
        type="button"
        class="coupon-option"
        :class="{
          active: selectedUserCouponIds.includes(coupon.userCouponId),
          disabled: !coupon.usable,
          stackable: coupon.stackable,
        }"
        :disabled="!coupon.usable || applying"
        @click="emit('toggle', coupon)"
      >
        <span class="option-radio"></span>
        <span class="coupon-option-main">
          <span class="coupon-title">
            <strong>{{ coupon.name }}</strong>
            <em v-if="coupon.stackable" class="coupon-tag stackable-tag">可叠加</em>
            <em v-else class="coupon-tag exclusive-tag">不可叠加</em>
            <em v-if="coupon.excludeSeckill" class="coupon-tag">不含秒杀</em>
          </span>
          <small>
            {{ Number(coupon.thresholdAmount) > 0 ? `满 ${Number(coupon.thresholdAmount)} 元可用` : '无门槛使用' }}
            · {{ coupon.scopeName }}
            · 有效期至 {{ formatCouponDate(coupon.validEnd) }}
          </small>
          <small>本店适用商品金额 {{ formatMoney(coupon.eligibleAmount) }}</small>
          <small v-if="!coupon.usable" class="coupon-unusable-tip">
            {{ coupon.unusableReason || '当前店铺订单暂不可用' }}
          </small>
        </span>
        <span class="coupon-option-amount">
          -{{ formatMoney(coupon.usable ? coupon.estimatedDiscount : coupon.discountAmount) }}
        </span>
      </button>
    </div>
  </section>
</template>

<style scoped>
.card-head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 12px;
}

.coupon-shop-title {
  display: flex;
  align-items: baseline;
  flex-wrap: wrap;
  gap: 4px 10px;
  min-width: 0;
}

.card-head h2 {
  margin: 0;
  font-size: 18px;
  color: #2c2320;
}

.coupon-shop-subtotal {
  color: #9a8f88;
  font-size: 12px;
}

.manage-address {
  color: #f4511e;
  font-size: 13px;
  font-weight: 600;
  white-space: nowrap;
}

.manage-address:hover {
  text-decoration: underline;
}

.coupon-rule-tip {
  margin: -4px 0 12px;
  color: #a39891;
  font-size: 12px;
  line-height: 1.6;
}

.coupon-empty {
  padding: 10px 2px;
  color: #9a8f88;
  font-size: 13px;
}

.coupon-link {
  color: #f4511e;
  font-weight: 600;
}

.coupon-options {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 10px;
}

.coupon-option {
  display: flex;
  align-items: center;
  gap: 10px;
  width: 100%;
  padding: 12px 14px;
  border: 1px solid #f0e2d8;
  border-radius: 14px;
  background: #fff;
  color: #4a3d36;
  font-family: inherit;
  text-align: left;
  cursor: pointer;
  transition: all 0.16s ease;
}

.coupon-option:hover:not(.disabled) {
  border-color: #f6a37f;
}

.coupon-option.active {
  border-color: #f4511e;
  background: #fff4ee;
  box-shadow: inset 0 0 0 1px #f4511e;
}

.coupon-option.disabled {
  background: #faf7f5;
  color: #a39891;
  cursor: not-allowed;
}

.option-radio {
  position: relative;
  flex: 0 0 auto;
  width: 16px;
  height: 16px;
  border: 1.5px solid #d8c8bd;
  border-radius: 50%;
  background: #fff;
}

.coupon-option.active .option-radio {
  border-color: #f4511e;
}

.coupon-option.active .option-radio::after {
  content: '';
  position: absolute;
  inset: 3px;
  border-radius: 50%;
  background: #f4511e;
}

.coupon-option.stackable .option-radio {
  border-radius: 4px;
}

.coupon-option.stackable.active .option-radio::after {
  border-radius: 2px;
}

.coupon-title {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 5px;
  min-width: 0;
}

.coupon-title strong {
  min-width: 0;
}

.coupon-tag {
  flex: 0 0 auto;
  padding: 1px 6px;
  border-radius: 999px;
  background: #f5f0ec;
  color: #8a7f78;
  font-size: 10px;
  font-style: normal;
  font-weight: 700;
  line-height: 1.5;
}

.coupon-tag.stackable-tag {
  background: #eef8f1;
  color: #2e8b57;
}

.coupon-tag.exclusive-tag {
  background: #fff0e7;
  color: #d9531e;
}

.coupon-option-main {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.coupon-option-main strong {
  color: #2c2320;
  font-size: 13.5px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.coupon-option.disabled .coupon-option-main strong {
  color: #a39891;
}

.coupon-option-main small {
  color: #9a8f88;
  font-size: 11.5px;
  line-height: 1.45;
}

.coupon-unusable-tip {
  color: #c48b74;
}

.coupon-option-amount {
  flex: 0 0 auto;
  color: #e24a17;
  font-size: 15px;
  font-weight: 800;
}

.coupon-option.disabled .coupon-option-amount {
  color: #b5aaa3;
}

@media (max-width: 620px) {
  .coupon-options {
    grid-template-columns: 1fr;
  }

  .card-head {
    align-items: flex-start;
  }
}
</style>
