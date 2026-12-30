import { apiRequest } from './http'
import type {
  AiAdminFeedbackRow,
  AiAdminStats,
  AiKnowledgeDoc,
  AiKnowledgeDocPayload,
  AiKnowledgeEvalReport,
  AiKnowledgeRetrievalLog,
  AiSellerRuleView,
  PageResult,
} from '../types'

export function adminListAiKnowledgeDocsApi(params: {
  page?: number
  size?: number
  docType?: string
  status?: string
  keyword?: string
}): Promise<PageResult<AiKnowledgeDoc>> {
  return apiRequest<PageResult<AiKnowledgeDoc>>({
    url: '/admin/ai/knowledge/docs',
    method: 'get',
    params,
  })
}

export function adminGetAiKnowledgeDocApi(id: number): Promise<AiKnowledgeDoc> {
  return apiRequest<AiKnowledgeDoc>({
    url: `/admin/ai/knowledge/docs/${id}`,
    method: 'get',
  })
}

export function adminCreateAiKnowledgeDocApi(
  data: AiKnowledgeDocPayload,
): Promise<AiKnowledgeDoc> {
  return apiRequest<AiKnowledgeDoc>({
    url: '/admin/ai/knowledge/docs',
    method: 'post',
    data,
  })
}

export function adminUpdateAiKnowledgeDocApi(
  id: number,
  data: AiKnowledgeDocPayload,
): Promise<AiKnowledgeDoc> {
  return apiRequest<AiKnowledgeDoc>({
    url: `/admin/ai/knowledge/docs/${id}`,
    method: 'put',
    data,
  })
}

export function adminSetAiKnowledgeDocStatusApi(
  id: number,
  status: 'ENABLED' | 'DISABLED',
): Promise<AiKnowledgeDoc> {
  return apiRequest<AiKnowledgeDoc>({
    url: `/admin/ai/knowledge/docs/${id}/status`,
    method: 'patch',
    data: { status },
  })
}

export function adminDeleteAiKnowledgeDocApi(id: number): Promise<void> {
  return apiRequest<void>({
    url: `/admin/ai/knowledge/docs/${id}`,
    method: 'delete',
  })
}

export function adminReindexAiKnowledgeApi(): Promise<{ indexed: number }> {
  return apiRequest<{ indexed: number }>({
    url: '/admin/ai/knowledge/reindex',
    method: 'post',
  })
}

export interface AiProductKnowledgeSyncResult {
  created: number
  updated: number
  skipped: number
  indexed: number
  totalOnSale: number
}

export function adminSyncProductKnowledgeApi(): Promise<AiProductKnowledgeSyncResult> {
  return apiRequest<AiProductKnowledgeSyncResult>({
    url: '/admin/ai/knowledge/products/sync',
    method: 'post',
  })
}

export function adminListAiFeedbackApi(limit = 100): Promise<AiAdminFeedbackRow[]> {
  return apiRequest<AiAdminFeedbackRow[]>({
    url: '/admin/ai/feedback',
    method: 'get',
    params: { limit },
  })
}

export function adminListAiKnowledgeLogsApi(
  limit = 50,
): Promise<AiKnowledgeRetrievalLog[]> {
  return apiRequest<AiKnowledgeRetrievalLog[]>({
    url: '/admin/ai/knowledge/logs',
    method: 'get',
    params: { limit },
  })
}

export function adminRunAiKnowledgeEvalApi(): Promise<AiKnowledgeEvalReport> {
  return apiRequest<AiKnowledgeEvalReport>({
    url: '/admin/ai/knowledge/eval',
    method: 'get',
  })
}

export function adminGetAiStatsApi(days = 7): Promise<AiAdminStats> {
  return apiRequest<AiAdminStats>({
    url: '/admin/ai/stats',
    method: 'get',
    params: { days },
  })
}

export function getSellerAiRuleApi(): Promise<AiSellerRuleView> {
  return apiRequest<AiSellerRuleView>({
    url: '/seller/ai/knowledge/rule',
    method: 'get',
  })
}

export function updateSellerAiRuleApi(
  ruleDocId: number | null,
): Promise<AiSellerRuleView> {
  return apiRequest<AiSellerRuleView>({
    url: '/seller/ai/knowledge/rule',
    method: 'put',
    data: { ruleDocId },
  })
}
