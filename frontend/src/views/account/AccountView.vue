<script setup lang="ts">
import { computed } from 'vue'
import { useRoute } from 'vue-router'
import { useAuthStore } from '../../stores/auth'
import { firstChar } from '../../utils/format'

const route = useRoute()
const auth = useAuthStore()

const roleLabel = computed(() => {
  if (auth.isAdmin) return '管理员'
  if (auth.isSeller) return '卖家'
  return '普通用户'
})

const allMenus = [
  { name: 'account-profile', label: '个人资料', icon: '👤', desc: '账号、昵称与登录密码', buyerOnly: false },
  { name: 'account-addresses', label: '收货地址', icon: '📍', desc: '常用收货信息', buyerOnly: true },
  { name: 'account-favorites', label: '我的收藏', icon: '❤️', desc: '心愿单商品', buyerOnly: true },
  { name: 'account-coupons', label: '我的优惠券', icon: '🎟️', desc: '查看可用与历史优惠券', buyerOnly: true },
  { name: 'account-points', label: '我的积分', icon: '⭐', desc: '积分余额、签到、转盘与兑换', buyerOnly: true },
  {
    name: 'account-seller-application',
    label: '卖家资格',
    icon: '🏪',
    desc: '申请开店或进入卖家后台',
    buyerOnly: true,
  },
]

const menus = computed(() => allMenus.filter((menu) => !auth.isAdmin || !menu.buyerOnly))
const pageSubtitle = computed(() =>
  auth.isAdmin
    ? '管理个人资料与登录密码'
    : '管理个人资料、收货地址、收藏商品、优惠券、积分与卖家资格',
)
</script>

<template>
  <div class="account-view page-container">
    <div class="page-heading">
      <div>
        <h1>个人中心</h1>
        <p>{{ pageSubtitle }}</p>
      </div>
    </div>

    <div class="account-grid">
      <aside class="fm-card account-side">
        <div class="account-user">
          <span class="account-avatar">{{ firstChar(auth.displayName) }}</span>
          <div class="account-user-info">
            <strong>{{ auth.displayName }}</strong>
            <span>@{{ auth.user?.username }} · {{ roleLabel }}</span>
          </div>
        </div>
        <nav class="account-menu">
          <router-link
            v-for="menu in menus"
            :key="menu.name"
            :to="{ name: menu.name }"
            class="account-menu-item"
            :class="{ active: route.name === menu.name }"
          >
            <span class="menu-icon">{{ menu.icon }}</span>
            <span class="menu-text">
              <strong>{{ menu.label }}</strong>
              <small>{{ menu.desc }}</small>
            </span>
          </router-link>
        </nav>
      </aside>

      <section class="account-main">
        <router-view />
      </section>
    </div>
  </div>
</template>

<style scoped>
.account-view {
  padding-top: 24px;
}

.account-grid {
  display: grid;
  grid-template-columns: 240px minmax(0, 1fr);
  align-items: start;
  gap: 20px;
}

.account-side {
  position: sticky;
  top: 88px;
  padding: 18px 14px;
}

.account-user {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 4px 6px 16px;
  border-bottom: 1px solid #f3ebe5;
}

.account-avatar {
  display: inline-grid;
  place-items: center;
  flex: 0 0 auto;
  width: 42px;
  height: 42px;
  border-radius: 50%;
  background: linear-gradient(135deg, #ff8a56, #f4511e);
  color: #fff;
  font-size: 17px;
  font-weight: 700;
}

.account-user-info {
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.account-user-info strong {
  color: #2c2320;
  font-size: 15px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.account-user-info span {
  color: #9a8f88;
  font-size: 12px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.account-menu {
  display: flex;
  flex-direction: column;
  gap: 6px;
  padding-top: 14px;
}

.account-menu-item {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 10px 12px;
  border-radius: 12px;
  color: #5c4a40;
  transition: all 0.18s ease;
}

.account-menu-item:hover {
  background: #fff6f1;
  color: #f4511e;
}

.account-menu-item.active {
  background: linear-gradient(135deg, #ff6a2b, #f4511e);
  color: #fff;
  box-shadow: 0 6px 16px rgba(244, 81, 30, 0.24);
}

.menu-icon {
  flex: 0 0 auto;
  font-size: 17px;
  line-height: 1;
}

.menu-text {
  display: flex;
  flex-direction: column;
  gap: 1px;
  min-width: 0;
}

.menu-text strong {
  font-size: 14px;
  font-weight: 700;
}

.menu-text small {
  font-size: 11px;
  opacity: 0.72;
}

.account-main {
  min-width: 0;
}

@media (max-width: 860px) {
  .account-grid {
    grid-template-columns: 1fr;
  }

  .account-side {
    position: static;
    padding: 14px;
  }

  .account-user {
    padding-bottom: 12px;
  }

  .account-menu {
    flex-direction: row;
    flex-wrap: wrap;
    padding-top: 12px;
  }

  .account-menu-item {
    flex: 1 1 150px;
    padding: 9px 12px;
  }

  .menu-text small {
    display: none;
  }
}
</style>
