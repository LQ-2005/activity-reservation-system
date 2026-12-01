import type {
  Activity,
  AgentPlan,
  Approval,
  ApprovalStatus,
  Commitment,
  CreateActivityPayload,
  Resource,
} from '../types'

const baseUrl = import.meta.env.VITE_API_BASE_URL ?? ''

async function request<T>(path: string, init?: RequestInit): Promise<T> {
  const response = await fetch(`${baseUrl}${path}`, {
    ...init,
    headers: {
      'Content-Type': 'application/json',
      ...(init?.headers ?? {}),
    },
  })

  if (!response.ok) {
    const body = await response.json().catch(() => null)
    throw new Error(body?.message ?? `HTTP ${response.status}`)
  }
  return response.json() as Promise<T>
}

export const api = {
  listActivities: () => request<Activity[]>('/api/activities'),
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
      body: JSON.stringify({ requestId: crypto.randomUUID() }),
    }),
  listResources: () => request<Resource[]>('/api/resources'),
  listApprovals: (assigneeRole: string, status: ApprovalStatus = 'PENDING') =>
    request<Approval[]>(
      `/api/approvals?assigneeRole=${encodeURIComponent(assigneeRole)}&status=${status}`,
    ),
  decideApproval: (id: string, decision: ApprovalStatus, comment: string) =>
    request(`/api/approvals/${id}/decision`, {
      method: 'POST',
      body: JSON.stringify({ decision, comment }),
    }),
  plan: (description: string) =>
    request<AgentPlan>('/api/agent/plan', {
      method: 'POST',
      body: JSON.stringify({ description }),
    }),
}

