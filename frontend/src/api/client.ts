import type {
  Activity,
  AgentPlan,
  Approval,
  ApprovalDecision,
  ApprovalDecisionResponse,
  ApprovalStatus,
  Commitment,
  CreateActivityPayload,
  Resource,
} from '../types'

const baseUrl = import.meta.env.VITE_API_BASE_URL ?? ''

export class ApiError extends Error {
  constructor(
    message: string,
    public readonly status?: number,
    public readonly code?: string,
    public readonly fields?: Record<string, string>,
  ) {
    super(message)
    this.name = 'ApiError'
  }
}

const businessMessages: Record<string, string> = {
  APPROVAL_NOT_COMPLETE: '审批尚未全部通过，请刷新并查看审批进度。',
  RESERVATION_CONFLICT: '所选场地在该时段已被占用，资源确认失败。',
  APPROVAL_ALREADY_DECIDED: '该任务已经处理，请刷新任务列表。',
}

export function errorMessage(cause: unknown) {
  if (!(cause instanceof ApiError)) {
    return `操作失败：${cause instanceof Error ? cause.message : String(cause)}`
  }
  if (cause.status === undefined) return `网络请求失败，请检查服务连接后重试（${cause.message}）。`
  const details = [`HTTP ${cause.status}`, cause.code].filter(Boolean).join(' · ')
  const translated = cause.code && Object.prototype.hasOwnProperty.call(businessMessages, cause.code)
    ? businessMessages[cause.code]
    : `请求失败：${cause.message}`
  const fields = Object.entries(cause.fields ?? {}).map(([name, message]) => `${name}：${message}`)
  return `${translated}（${[details, ...fields].join(' · ')}）`
}

async function request<T>(path: string, init?: RequestInit): Promise<T> {
  let response: Response
  try {
    response = await fetch(`${baseUrl}${path}`, {
      ...init,
      headers: {
        'Content-Type': 'application/json',
        ...(init?.headers ?? {}),
      },
    })
  } catch (cause) {
    throw new ApiError(cause instanceof Error ? cause.message : String(cause))
  }

  const raw = await response.text().catch((cause: unknown) => {
    throw new ApiError(`读取响应失败：${String(cause)}`, response.status)
  })
  let body
  try {
    body = JSON.parse(raw)
  } catch {
    throw new ApiError(raw.trim().slice(0, 240) || '响应为空或格式无效', response.status)
  }
  if (!response.ok) {
    throw new ApiError(body?.message ?? response.statusText, response.status, body?.code, body?.fields)
  }
  return body as T
}

export const api = {
  listActivities: () => request<Activity[]>('/api/activities'),
  getActivity: (id: string) => request<Activity>(`/api/activities/${id}`),
  createActivity: (payload: CreateActivityPayload) =>
    request<Activity>('/api/activities', {
      method: 'POST',
      body: JSON.stringify(payload),
    }),
  submitActivity: (id: string) =>
    request<Activity>(`/api/activities/${id}/submit`, { method: 'POST' }),
  confirmActivity: (id: string) =>
    request<Commitment>(`/api/activities/${id}/confirm`, {
      method: 'POST',
    }),
  getCommitment: (id: string) => request<Commitment>(`/api/activities/${id}/commitment`),
  listResources: () => request<Resource[]>('/api/resources'),
  listApprovals: (assigneeRole: string, status?: ApprovalStatus) =>
    request<Approval[]>(
      `/api/approvals?assigneeRole=${encodeURIComponent(assigneeRole)}${status ? `&status=${status}` : ''}`,
    ),
  decideApproval: (id: string, decision: ApprovalDecision, comment: string) =>
    request<ApprovalDecisionResponse>(`/api/approvals/${id}/decision`, {
      method: 'POST',
      body: JSON.stringify({ decision, comment }),
    }),
  plan: (description: string) =>
    request<AgentPlan>('/api/agent/plan', {
      method: 'POST',
      body: JSON.stringify({ description }),
    }),
}

