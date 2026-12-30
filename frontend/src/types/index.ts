export interface ApiResponse<T = unknown> {
  code: number
  message: string
  data: T
}

export interface PageResult<T> {
  records: T[]
  total: number
  page: number
  size: number
}

export interface UserInfo {
  id: number
  username: string
  phone?: string
  nickname: string
  role: string
  shopId?: number
}

export interface AuthResponse {
  accessToken: string
  refreshToken: string
  tokenType: string
  expiresIn: number
  user: UserInfo
}

export interface Category {
  id: number
  name: string
  sortOrder: number
}

export interface SkuSpec {
  name: string
  value: string
}

export interface ProductSku {
  id: number
  productId: number
  specs: SkuSpec[]
  specSummary: string
  price: number
  stock: number
  imageUrl?: string
  enabled: boolean
}

export interface Product {
  id: number
  categoryId: number
  categoryName?: string
  shopId?: number
  shopName?: string
  name: string
  description?: string
  imageUrl?: string
  price: number
  stock: number
  salesCount?: number
  status: string
  createdAt?: string
  updatedAt?: string
  skus?: ProductSku[]
}

export interface ShopPublicView {
  id: number
  name: string
  description: string
  logoUrl?: string
  announcement?: string
  productCount: number
}

export interface InventoryView {
  productId: number
  stock: number
}

export interface SkuStockView {
  productId: number
  skuId: number
  stock: number
  totalStock: number
}

export interface CartItemView {
  id: number
  productId: number
  skuId: number
  shopId?: number
  shopName?: string
  name: string
  skuName: string
  imageUrl?: string
  price: number
  stock: number
  quantity: number
  subtotal: number
  onSale: boolean
  stockEnough: boolean
}

export interface CartView {
  items: CartItemView[]
  totalQuantity: number
  totalAmount: number
}

export type OrderStatus = 'PENDING_PAYMENT' | 'PAID' | 'SHIPPED' | 'COMPLETED' | 'CANCELLED'

export interface OrderItemView {
  id: number
  productId: number
  skuId: number
  productName: string
  skuName?: string
  imageUrl?: string
  unitPrice: number
  quantity: number
  subtotal: number
  reviewed: boolean
  subOrderId?: number
  subOrderNo?: string
  shopId?: number
  shopName?: string
  subOrderStatus?: OrderStatus | string
  refundedQuantity?: number
  returnableQuantity?: number
}

export interface OrderSubOrderView {
  id: number
  subOrderNo: string
  shopId: number
  shopName: string
  status: OrderStatus | string
  originalAmount: number
  discountAmount: number
  totalAmount: number
  refundedAmount?: number
  paidAt?: string
  shippedAt?: string
  logisticsCompany?: string
  logisticsNo?: string
  receivedAt?: string
  completedAt?: string
  cancelledAt?: string
  items: OrderItemView[]
}

export type CouponScopeType = 'ALL' | 'CATEGORY' | 'PRODUCT' | 'SHOP'

export interface OrderCouponView {
  userCouponId: number
  couponId?: number
  couponName: string
  discountAmount: number
}

export interface OrderView {
  id: number
  orderNo: string
  userId: number
  username?: string
  status: OrderStatus | string
  originalAmount?: number
  discountAmount?: number
  totalAmount: number
  couponName?: string
  userCouponId?: number
  seckillActivityId?: number
  seckillName?: string
  receiverName: string
  receiverPhone: string
  receiverAddress: string
  createdAt: string
  paidAt?: string
  shippedAt?: string
  completedAt?: string
  cancelledAt?: string
  cancelReason?: string
  items: OrderItemView[]
  coupons?: OrderCouponView[]
  subOrders: OrderSubOrderView[]
  refundedAmount?: number
}

export type OrderReturnStatus =
  | 'PENDING_REVIEW'
  | 'APPROVED'
  | 'RETURNING'
  | 'COMPLETED'
  | 'REJECTED'
  | 'CANCELLED'

export interface OrderReturnView {
  id: number
  returnNo: string
  orderId: number
  orderNo: string
  subOrderId: number
  subOrderNo: string
  shopId: number
  shopName: string
  userId: number
  username: string
  orderItemId: number
  productId: number
  skuId: number
  productName: string
  skuName: string
  imageUrl?: string
  orderQuantity: number
  quantity: number
  refundAmount: number
  status: OrderReturnStatus | string
  returnType?: 'RETURN_REFUND' | 'REFUND_ONLY' | string
  returnAddress?: string
  autoClosed?: boolean
  reason: string
  description: string
  evidenceImages?: string[]
  rejectReason: string
  returnLogisticsCompany: string
  returnLogisticsNo: string
  pointsDeducted: number
  receiverName: string
  receiverPhone: string
  receiverAddress: string
  reviewedAt?: string
  rejectedAt?: string
  returnedAt?: string
  completedAt?: string
  cancelledAt?: string
  createdAt: string
  updatedAt: string
}

export interface SellerOrderItemView {
  id: number
  productId: number
  skuId?: number
  productName: string
  skuName: string
  imageUrl?: string
  unitPrice: number
  quantity: number
  subtotal: number
  refundedQuantity?: number
  shippableQuantity?: number
}

export interface SellerOrderView {
  id: number
  subOrderNo: string
  orderId: number
  orderNo: string
  status: OrderStatus | string
  originalAmount: number
  discountAmount: number
  ownAmount: number
  refundedAmount?: number
  netAmount?: number
  ownQuantity: number
  receiverName: string
  receiverPhone: string
  receiverAddress: string
  createdAt: string
  paidAt?: string
  shippedAt?: string
  logisticsCompany?: string
  logisticsNo?: string
  completedAt?: string
  cancelledAt?: string
  items: SellerOrderItemView[]
}

export interface SellerOrderStatsView {
  totalOrders: number
  pendingPaymentOrders: number
  pendingShipmentOrders: number
  shippedOrders: number
  completedOrders: number
  cancelledOrders: number
  totalSalesAmount: number
  todaySalesAmount: number
  refundAmount?: number
  refundRate?: number
}

export interface ReturnReasonView {
  id: number
  label: string
  sortOrder: number
  enabled: boolean
}

export interface SellerShopSettingsView {
  shopId: number
  shopName: string
  logoUrl: string
  description: string
  announcement: string
  returnAddress: string
  lowStockThreshold: number
}

export interface ReturnRejectTemplateView {
  id: number
  content: string
}

export interface CreateOrderResponse {
  id?: number
  orderNo: string
  status: string
}

export interface PaymentView {
  id: number
  paymentNo: string
  orderId: number
  orderNo: string
  amount: number
  channel: string
  status: string
  paidAt: string
}

export interface PublicReview {
  id: number
  productId: number
  nickname: string
  rating: number
  content: string
  createdAt: string
  replyContent?: string
  repliedAt?: string
}

export interface ProductReviewsView {
  averageRating: number
  reviewCount: number
  reviews: PageResult<PublicReview>
}

export interface UserProfile {
  id: number
  username: string
  phone?: string
  nickname: string
  role: string
  createdAt?: string
}

export interface AddressView {
  id: number
  receiverName: string
  receiverPhone: string
  receiverAddress: string
  tag?: string
  isDefault: boolean
  createdAt?: string
  updatedAt?: string
}

export interface AddressPayload {
  receiverName: string
  receiverPhone: string
  receiverAddress: string
  tag?: string
  isDefault?: boolean
}

export interface FavoriteView {
  id: number
  productId: number
  name: string
  categoryName?: string
  imageUrl?: string
  price: number
  stock: number
  skuCount: number
  salesCount: number
  onSale: boolean
  createdAt?: string
}

export interface FavoriteStatusView {
  productId: number
  favorited: boolean
}

export interface AdminReview {
  id: number
  orderId: number
  orderItemId: number
  productId: number
  productName?: string
  userId: number
  username: string
  nickname: string
  rating: number
  content: string
  createdAt: string
  replyContent?: string
  repliedAt?: string
}

export interface DailySalesPoint {
  date: string
  orderCount: number
  salesAmount: number
}

export interface TopProduct {
  productId: number
  name: string
  price: number
  salesCount: number
  stock: number
  status: string
}

export interface DashboardOverview {
  generatedAt: string
  totalUsers: number
  newUsersToday: number
  totalProducts: number
  onSaleProducts: number
  outOfStockProducts: number
  lowStockProducts: number
  totalOrders: number
  todayOrders: number
  pendingPaymentOrders: number
  waitingShipOrders: number
  shippedOrders: number
  completedOrders: number
  cancelledOrders: number
  totalSalesAmount: number
  todaySalesAmount: number
  totalReviews: number
  repliedReviews: number
  pendingReplyReviews: number
  averageRating: number
  salesTrend: DailySalesPoint[]
  topProducts: TopProduct[]
  todayReturnApplications: number
  pendingReturns: number
  completedReturns: number
  totalRefundAmount: number
  todayRefundAmount: number
  returnRate: number
  refundTrend: DailyRefundPoint[]
}

export interface DailyRefundPoint {
  date: string
  refundCount: number
  refundAmount: number
}

export interface SellerView {
  userId: number
  username: string
  nickname: string
  shopId: number
  shopName: string
  description: string
  status: string
  productCount: number
  createdAt: string
}

export interface CouponView {
  id: number
  name: string
  thresholdAmount: number
  discountAmount: number
  description?: string
  claimStart: string
  claimEnd: string
  validStart: string
  validEnd: string
  claimed: boolean
  claimState: 'AVAILABLE' | 'CLAIMED' | 'SOLD_OUT' | 'NOT_STARTED' | 'ENDED' | string
  scopeType: CouponScopeType
  scopeId?: number | null
  scopeName: string
  stackable: boolean
  excludeSeckill: boolean
}

export interface UserCouponView {
  id: number
  couponId: number
  name: string
  thresholdAmount: number
  discountAmount: number
  description?: string
  status: 'UNUSED' | 'LOCKED' | 'USED' | 'EXPIRED' | string
  validStart: string
  validEnd: string
  claimedAt: string
  usedAt?: string
  scopeType: CouponScopeType
  scopeId?: number | null
  scopeName: string
  stackable: boolean
  excludeSeckill: boolean
}

export interface CheckoutCouponView {
  userCouponId: number
  couponId: number
  name: string
  thresholdAmount: number
  discountAmount: number
  validEnd: string
  usable: boolean
  stackable: boolean
  scopeType: CouponScopeType
  scopeId?: number | null
  scopeName: string
  excludeSeckill: boolean
  eligibleAmount: number
  estimatedDiscount: number
  unusableReason?: string
}

export interface CheckoutCouponApplyView {
  userCouponId: number
  couponId: number
  couponName: string
  discountAmount: number
  shopId?: number
  shopName?: string
}

export interface CheckoutShopCouponSelection {
  shopId: number
  userCouponIds: number[]
}

export interface CheckoutShopCouponGroupView {
  shopId: number
  shopName: string
  originalAmount: number
  discountAmount: number
  payableAmount: number
  coupons: CheckoutCouponView[]
  appliedCoupons: CheckoutCouponApplyView[]
  selectedUserCouponIds: number[]
}

export interface PointsCheckinOverview {
  checkedToday: boolean
  streakDays: number
  cycleDay: number
  todayPoints: number
  rewards: number[]
}

export interface PointsGameOverview {
  dailyLimit: number
  playedToday: number
  remaining: number
  rewards: number[]
}

export interface PointsOverview {
  balance: number
  totalEarned: number
  totalSpent: number
  orderPointsPerYuan: number
  checkin: PointsCheckinOverview
  game: PointsGameOverview
}

export interface PointsLedgerView {
  id: number
  changeAmount: number
  balanceAfter: number
  bizType: 'ORDER_REWARD' | 'CHECKIN' | 'GAME_SPIN' | string
  description: string
  createdAt: string
}

export interface PointsActionView {
  points: number
  overview: PointsOverview
}

export interface PointsGameSpinView {
  rewardPoints: number
  rewardIndex: number
  overview: PointsOverview
}

export interface PointsRewardView {
  id: number
  name: string
  rewardType: 'COUPON' | 'PRODUCT' | string
  description: string
  imageUrl: string
  pointsCost: number
  perUserLimit: number
  limitPeriod: 'NONE' | 'DAILY' | 'WEEKLY' | string
  userRedeemedCount: number
  periodRedeemedCount: number
  available: boolean
  limitReached: boolean
}

export interface PointsRedemptionView {
  id: number
  rewardId: number
  rewardName: string
  rewardType: 'COUPON' | 'PRODUCT' | string
  pointsCost: number
  status: 'COMPLETED' | 'PENDING_SHIPMENT' | 'SHIPPED' | 'RECEIVED' | string
  receiverName: string
  receiverPhone: string
  receiverAddress: string
  shippedAt?: string
  createdAt: string
}

export interface PointsRedeemResult {
  redemption: PointsRedemptionView
  overview: PointsOverview
}

export interface AdminPointsRewardView {
  id: number
  name: string
  rewardType: 'COUPON' | 'PRODUCT' | string
  couponId?: number
  productId?: number
  targetName: string
  description: string
  imageUrl: string
  pointsCost: number
  stock: number
  exchangedCount: number
  perUserLimit: number
  limitPeriod: 'NONE' | 'DAILY' | 'WEEKLY' | string
  sortOrder: number
  status: string
  createdAt: string
  updatedAt: string
}

export interface AdminPointsRedemptionView extends PointsRedemptionView {
  userId: number
  username: string
  productId?: number
  couponId?: number
  userCouponId?: number
}

export interface PointsRulesView {
  orderPointsPerYuan: number
  checkinRewards: number[]
  gameRewards: number[]
  gameDailyLimit: number
}

export interface PointsAdjustView {
  username: string
  changeAmount: number
  balance: number
  totalEarned: number
  totalSpent: number
}

export interface CheckoutCouponPreviewView {
  coupons: CheckoutCouponView[]
  appliedCoupons: CheckoutCouponApplyView[]
  selectedUserCouponIds: number[]
  originalAmount: number
  discountAmount: number
  payableAmount: number
  maxStackable: number
  shopGroups: CheckoutShopCouponGroupView[]
}

export interface AdminCouponView {
  id: number
  name: string
  thresholdAmount: number
  discountAmount: number
  scopeType: CouponScopeType
  scopeId?: number | null
  scopeName: string
  stackable: boolean
  excludeSeckill: boolean
  totalQuantity: number
  claimedCount: number
  usedCount: number
  claimStart: string
  claimEnd: string
  validStart: string
  validEnd: string
  description?: string
  status: string
  createdAt: string
  updatedAt: string
}

export type SeckillPhase = 'UPCOMING' | 'RUNNING' | 'SOLD_OUT' | 'ENDED'

export interface SeckillActivityView {
  id: number
  name: string
  productId: number
  productName: string
  productImage?: string
  skuId: number
  skuName?: string
  shopId?: number
  shopName?: string
  productPrice: number
  seckillPrice: number
  perUserLimit: number
  startTime: string
  endTime: string
  description?: string
  status: SeckillPhase | string
}

export interface AdminSeckillView {
  id: number
  name: string
  productId: number
  productName: string
  productImage?: string
  skuId: number
  skuName?: string
  productPrice?: number
  seckillPrice: number
  totalQuantity: number
  claimedCount: number
  perUserLimit: number
  startTime: string
  endTime: string
  description?: string
  status: string
  phase: SeckillPhase | string
  createdAt: string
  updatedAt: string
}

export interface SellerApplicationView {
  id: number
  userId: number
  username: string
  nickname: string
  shopName: string
  description: string
  status: 'PENDING' | 'APPROVED' | 'REJECTED' | string
  reviewRemark?: string
  reviewedBy?: number
  reviewedAt?: string
  createdAt: string
}

export interface ChatConversation {
  id: number
  buyerId: number
  buyerUsername: string
  buyerNickname: string
  shopId: number
  shopName: string
  productId: number
  productName: string
  productImage?: string
  lastMessage: string
  lastMessageAt?: string
  unreadCount: number
  createdAt: string
}

export interface ChatMessage {
  id: number
  conversationId: number
  senderId: number
  senderRole: string
  content: string
  createdAt: string
  readAt?: string
}

export interface ChatEvent {
  type: 'MESSAGE' | 'READ'
  conversation: ChatConversation
  message?: ChatMessage
}

export interface NotificationItem {
  id: number
  type: string
  title: string
  content: string
  link: string
  bizId?: number
  read: boolean
  createdAt: string
  readAt?: string
}

export interface SiteContent {
  id: number
  type: 'BANNER' | 'ANNOUNCEMENT' | 'POPUP' | string
  title: string
  subtitle?: string
  content?: string
  imageUrl?: string
  linkUrl?: string
  linkText?: string
  sortOrder: number
  enabled: boolean
  startAt?: string
  endAt?: string
  createdAt?: string
  updatedAt?: string
}

export interface AiConfig {
  enabled: boolean
  welcome: string
}

export interface AiConversation {
  conversationNo: string
  title: string
  lastMessageAt?: string
  createdAt: string
  updatedAt: string
}

export interface AiActionField {
  label: string
  value: string
}

export interface AiActionCard {
  type: string
  title: string
  summary: string
  fields: AiActionField[]
  warning?: string | null
}

export interface AiActionView {
  actionNo: string
  status: 'PENDING' | 'APPROVED' | 'EXECUTED' | 'REJECTED' | 'EXPIRED' | 'FAILED' | string
  card: AiActionCard
  expiresAt?: string | null
  result?: { message?: string } | null
}

export interface AiMessageFeedback {
  messageId?: number
  rating: 'UP' | 'DOWN'
  reason?: string
  comment?: string
  updatedAt?: string
}

export interface AiHandoff {
  productId: number
  shopId: number
  shopName: string
}

export interface AiMessage {
  id: number
  role: 'USER' | 'ASSISTANT' | string
  messageType: 'TEXT' | 'ACTION_CARD' | string
  content: string
  metadata?: {
    links?: AiLink[]
    actionNo?: string
    elapsedMs?: number
    handoff?: AiHandoff
  } | null
  action?: AiActionView | null
  feedback?: AiMessageFeedback | null
  createdAt: string
}

export interface AiLink {
  title: string
  url: string
}

export interface AiKnowledgeDoc {
  id: number
  docType: string
  ownerType: string
  shopId?: number | null
  productId?: number | null
  title: string
  content: string
  sourceUrl: string
  template: boolean
  status: string
  version: number
  indexedVersion: number
  chunkCount: number
  createdAt?: string
  updatedAt?: string
}

export interface AiKnowledgeDocPayload {
  docType: string
  ownerType?: string
  shopId?: number | null
  productId?: number | null
  title: string
  content: string
  sourceUrl?: string
  isTemplate?: boolean
  status?: string
}

export interface AiKnowledgeRetrievalLog {
  id: number
  queryText: string
  rewrittenQuery?: string | null
  docType?: string | null
  hitCount: number
  topScore?: number | null
  latencyMs: number
  embeddingProvider?: string | null
  embeddingModel?: string | null
  hitsJson?: string | null
  createdAt?: string
}

export interface AiKnowledgeEvalCaseResult {
  query: string
  docType?: string | null
  expectedTitleContains?: string | null
  hitTitles: string[]
  passed: boolean
  latencyMs: number
  error?: string | null
}

export interface AiKnowledgeEvalReport {
  total: number
  passed: number
  passRate: number
  cases: AiKnowledgeEvalCaseResult[]
}

export interface AiSellerRuleTemplate {
  id: number
  title: string
  content: string
}

export interface AiSellerRuleView {
  shopId: number
  shopName: string
  selectedRuleDocId?: number | null
  templates: AiSellerRuleTemplate[]
}

export interface AiAdminStatsToday {
  conversations: number
  userMessages: number
  assistantMessages: number
  modelCalls: number
  modelSuccess: number
  modelFailed: number
  promptTokens: number
  completionTokens: number
  totalTokens: number
  avgLatencyMs: number
  toolCalls: number
  toolErrors: number
  avgToolDurationMs: number
  pendingActions: number
  executedActions: number
  rejectedActions: number
  expiredActions: number
  failedActions: number
  retrievalLogs: number
  avgRetrievalLatencyMs: number
  feedbackUp: number
  feedbackDown: number
}

export interface AiAdminFeedbackRow {
  id: number
  messageId: number
  conversationId: number
  rating: string
  reason: string
  comment: string
  messageContent: string
  createdAt?: string
  updatedAt?: string
}

export interface AiAdminStatsDaily {
  date: string
  calls: number
  tokens: number
  success: number
  failed: number
  avgLatencyMs: number
}

export interface AiAdminStatsTool {
  tool: string
  calls: number
  errors: number
  avgDurationMs: number
}

export interface AiAdminStats {
  today: AiAdminStatsToday
  daily: AiAdminStatsDaily[]
  topTools: AiAdminStatsTool[]
}

