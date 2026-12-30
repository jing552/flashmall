import { createRouter, createWebHistory, type RouteRecordRaw } from 'vue-router'
import { ElMessage } from 'element-plus'
import { useAuthStore } from '../stores/auth'

const routes: RouteRecordRaw[] = [
  {
    path: '/',
    component: () => import('../layouts/StoreLayout.vue'),
    children: [
      {
        path: '',
        name: 'home',
        component: () => import('../views/HomeView.vue'),
        meta: { title: '首页' },
      },
      {
        path: 'products/:id',
        name: 'product-detail',
        component: () => import('../views/ProductDetailView.vue'),
        meta: { title: '商品详情' },
      },
      {
        path: 'shops',
        name: 'shop-list',
        component: () => import('../views/ShopListView.vue'),
        meta: { title: '店铺列表' },
      },
      {
        path: 'shops/:id',
        name: 'shop-home',
        component: () => import('../views/ShopHomeView.vue'),
        meta: { title: '店铺主页' },
      },
      {
        path: 'sales-ranking',
        name: 'sales-ranking',
        component: () => import('../views/SalesRankingView.vue'),
        meta: { title: '销量榜' },
      },
      {
        path: 'campaign/year-end',
        name: 'campaign-year-end',
        component: () => import('../views/CampaignView.vue'),
        meta: { title: '年终好物节' },
      },
      {
        path: 'seckill',
        name: 'seckill',
        component: () => import('../views/SeckillView.vue'),
        meta: { title: '限时秒杀' },
      },
      {
        path: 'search',
        name: 'search',
        component: () => import('../views/SearchResultsView.vue'),
        meta: { title: '搜索结果' },
      },
      {
        path: 'categories',
        name: 'categories',
        component: () => import('../views/CategoryView.vue'),
        meta: { title: '商品分类' },
      },
      {
        path: 'messages',
        name: 'messages',
        component: () => import('../views/MessagesView.vue'),
        meta: { title: '我的消息', requiresAuth: true, requiresBuyer: true },
      },
      {
        path: 'notifications',
        name: 'notifications',
        component: () => import('../views/NotificationsView.vue'),
        meta: { title: '消息通知', requiresAuth: true },
      },
      {
        path: 'cart',
        name: 'cart',
        component: () => import('../views/CartView.vue'),
        meta: { title: '购物车', requiresAuth: true, requiresBuyer: true },
      },
      {
        path: 'checkout',
        name: 'checkout',
        component: () => import('../views/CheckoutView.vue'),
        meta: { title: '确认订单', requiresAuth: true, requiresBuyer: true },
      },
      {
        path: 'orders',
        name: 'orders',
        component: () => import('../views/OrderListView.vue'),
        meta: { title: '我的订单', requiresAuth: true, requiresBuyer: true },
      },
      {
        path: 'orders/:id',
        name: 'order-detail',
        component: () => import('../views/OrderDetailView.vue'),
        meta: { title: '订单详情', requiresAuth: true, requiresBuyer: true },
      },
      {
        path: 'account',
        component: () => import('../views/account/AccountView.vue'),
        meta: { requiresAuth: true },
        children: [
          { path: '', redirect: { name: 'account-profile' } },
          {
            path: 'profile',
            name: 'account-profile',
            component: () => import('../views/account/AccountProfileView.vue'),
            meta: { title: '个人资料', requiresAuth: true },
          },
          {
            path: 'addresses',
            name: 'account-addresses',
            component: () => import('../views/account/AddressBookView.vue'),
            meta: { title: '收货地址', requiresAuth: true, requiresBuyer: true },
          },
          {
            path: 'favorites',
            name: 'account-favorites',
            component: () => import('../views/account/FavoritesView.vue'),
            meta: { title: '我的收藏', requiresAuth: true, requiresBuyer: true },
          },
          {
            path: 'coupons',
            name: 'account-coupons',
            component: () => import('../views/account/AccountCouponsView.vue'),
            meta: { title: '我的优惠券', requiresAuth: true, requiresBuyer: true },
          },
          {
            path: 'points',
            name: 'account-points',
            component: () => import('../views/account/PointsView.vue'),
            meta: { title: '我的积分', requiresAuth: true, requiresBuyer: true },
          },
          {
            path: 'seller-application',
            name: 'account-seller-application',
            component: () => import('../views/account/SellerApplicationView.vue'),
            meta: { title: '卖家资格', requiresAuth: true, requiresBuyer: true },
          },
        ],
      },
    ],
  },
  {
    path: '/login',
    name: 'login',
    component: () => import('../views/auth/LoginView.vue'),
    meta: { title: '登录' },
  },
  {
    path: '/login/buyer',
    redirect: (to) => ({ name: 'login', query: to.query }),
  },
  {
    path: '/login/seller',
    redirect: (to) => ({ name: 'login', query: to.query }),
  },
  {
    path: '/register',
    name: 'register',
    component: () => import('../views/auth/RegisterView.vue'),
    meta: { title: '注册账号' },
  },
  {
    path: '/forgot-password',
    name: 'forgot-password',
    component: () => import('../views/auth/ForgotPasswordView.vue'),
    meta: { title: '找回密码' },
  },
  {
    path: '/seller',
    component: () => import('../layouts/AdminLayout.vue'),
    meta: { requiresAuth: true, requiresSeller: true },
    children: [
      { path: '', redirect: { name: 'seller-products' } },
      {
        path: 'products',
        name: 'seller-products',
        component: () => import('../views/admin/AdminProductsView.vue'),
        meta: { title: '商品管理', requiresSeller: true },
      },
      {
        path: 'orders',
        name: 'seller-orders',
        component: () => import('../views/admin/SellerOrdersView.vue'),
        meta: { title: '店铺订单', requiresSeller: true },
      },
      {
        path: 'returns',
        name: 'seller-returns',
        component: () => import('../views/admin/SellerReturnsView.vue'),
        meta: { title: '退货管理', requiresSeller: true },
      },
      {
        path: 'ai-rule',
        name: 'seller-ai-rule',
        component: () => import('../views/admin/SellerAiRuleView.vue'),
        meta: { title: '售后规则', requiresSeller: true },
      },
      {
        path: 'reviews',
        name: 'seller-reviews',
        component: () => import('../views/admin/AdminReviewsView.vue'),
        meta: { title: '评价回复', requiresSeller: true },
      },
      {
        path: 'chat',
        name: 'seller-chat',
        component: () => import('../views/admin/SellerChatView.vue'),
        meta: { title: '聊天消息', requiresSeller: true },
      },
      {
        path: 'shop',
        name: 'seller-shop',
        component: () => import('../views/admin/SellerShopSettingsView.vue'),
        meta: { title: '店铺设置', requiresSeller: true },
      },
      {
        path: 'notifications',
        name: 'seller-notifications',
        component: () => import('../views/NotificationsView.vue'),
        meta: { title: '消息通知', requiresSeller: true },
      },
    ],
  },
  {
    path: '/admin',
    component: () => import('../layouts/AdminLayout.vue'),
    meta: { requiresAuth: true, requiresAdmin: true },
    children: [
      {
        path: '',
        redirect: { name: 'admin-dashboard' },
      },
      {
        path: 'dashboard',
        name: 'admin-dashboard',
        component: () => import('../views/admin/AdminDashboardView.vue'),
        meta: { title: '数据看板' },
      },
      {
        path: 'orders',
        name: 'admin-orders',
        component: () => import('../views/admin/AdminOrdersView.vue'),
        meta: { title: '订单管理' },
      },
      {
        path: 'returns',
        name: 'admin-returns',
        component: () => import('../views/admin/AdminReturnsView.vue'),
        meta: { title: '退货管理' },
      },
      {
        path: 'products',
        name: 'admin-products',
        component: () => import('../views/admin/AdminProductsView.vue'),
        meta: { title: '商品管理' },
      },
      {
        path: 'categories',
        name: 'admin-categories',
        component: () => import('../views/admin/AdminCategoriesView.vue'),
        meta: { title: '分类管理' },
      },
      {
        path: 'reviews',
        name: 'admin-reviews',
        component: () => import('../views/admin/AdminReviewsView.vue'),
        meta: { title: '评价管理' },
      },
      {
        path: 'sellers',
        name: 'admin-sellers',
        component: () => import('../views/admin/AdminSellersView.vue'),
        meta: { title: '卖家管理' },
      },
      {
        path: 'contents',
        name: 'admin-site-contents',
        component: () => import('../views/admin/AdminSiteContentsView.vue'),
        meta: { title: '内容运营' },
      },
      {
        path: 'coupons',
        name: 'admin-coupons',
        component: () => import('../views/admin/AdminCouponsView.vue'),
        meta: { title: '优惠券管理' },
      },
      {
        path: 'seckill',
        name: 'admin-seckill',
        component: () => import('../views/admin/AdminSeckillView.vue'),
        meta: { title: '秒杀活动' },
      },
      {
        path: 'points',
        name: 'admin-points',
        component: () => import('../views/admin/AdminPointsView.vue'),
        meta: { title: '积分管理' },
      },
      {
        path: 'ai-knowledge',
        name: 'admin-ai-knowledge',
        component: () => import('../views/admin/AdminAiKnowledgeView.vue'),
        meta: { title: 'AI 知识库' },
      },
      {
        path: 'notifications',
        name: 'admin-notifications',
        component: () => import('../views/NotificationsView.vue'),
        meta: { title: '消息通知' },
      },
    ],
  },
  { path: '/:pathMatch(.*)*', redirect: '/' },
]

const router = createRouter({
  history: createWebHistory(import.meta.env.BASE_URL),
  routes,
  scrollBehavior: (_to, _from, savedPosition) => savedPosition ?? { top: 0 },
})

function homeForRole(role: string | undefined): string {
  if (role === 'ADMIN') return '/admin/dashboard'
  return '/'
}

router.afterEach((to) => {
  try {
    const productMatch = /^\/products\/(\d+)/.exec(to.path)
    const orderMatch = /^\/orders\/(\d+)/.exec(to.path)
    if (productMatch) {
      sessionStorage.setItem(
        'flashmall_ai_last_context',
        JSON.stringify({ productId: Number(productMatch[1]) }),
      )
    } else if (orderMatch) {
      sessionStorage.setItem(
        'flashmall_ai_last_context',
        JSON.stringify({ orderId: Number(orderMatch[1]) }),
      )
    }
  } catch {
    // 无法保存浏览上下文时不影响页面导航
  }
})

router.beforeEach(async (to) => {
  if (to.name === 'home') {
    if (typeof to.query.keyword === 'string' && to.query.keyword.trim().length > 0) {
      return { name: 'search', query: { keyword: to.query.keyword.trim() } }
    }
    if (typeof to.query.categoryId === 'string' && to.query.categoryId.trim().length > 0) {
      return { name: 'categories', query: { categoryId: to.query.categoryId.trim() } }
    }
  }
  const auth = useAuthStore()
  if (to.meta.requiresAuth && !auth.isLoggedIn) {
    return { name: 'login', query: { redirect: to.fullPath } }
  }
  if (to.meta.requiresAdmin && !auth.isAdmin) {
    if (auth.isLoggedIn) {
      ElMessage.warning('无权限访问平台管理后台')
    }
    return { path: homeForRole(auth.user?.role) }
  }
  if (to.meta.requiresSeller && !auth.canAccessSeller) {
    if (auth.isLoggedIn) {
      if (auth.isAdmin) {
        ElMessage.warning('管理员账号仅支持平台管理与浏览商城')
        return { name: 'admin-dashboard' }
      }
      await auth.restoreProfile()
      if (!auth.canAccessSeller) {
        ElMessage.warning('你还没有开通卖家资格，请先提交开店申请')
        return { name: 'account-seller-application' }
      }
    } else {
      return { name: 'login', query: { redirect: to.fullPath } }
    }
  }
  if (to.meta.requiresBuyer && !auth.isBuyer) {
    if (auth.isLoggedIn) {
      ElMessage.warning(
        auth.isAdmin ? '管理员账号仅支持平台管理与浏览商城' : '当前账号无法访问商城买家功能',
      )
    }
    return { path: homeForRole(auth.user?.role) }
  }
  if (to.name === 'login') {
    if (auth.isLoggedIn) {
      return homeForRole(auth.user?.role)
    }
    return true
  }
  if (to.name === 'register' && auth.isLoggedIn) {
    return homeForRole(auth.user?.role)
  }
  return true
})

router.afterEach((to) => {
  const title = typeof to.meta.title === 'string' ? to.meta.title : ''
  document.title = title ? `${title} · FlashMall` : 'FlashMall · 闪电好物'
})

export default router
