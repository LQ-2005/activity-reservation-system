import type { ApplicationStatus, ApprovalStatus, ChangeStatus } from './types'

export const applicationStatusLabels: Record<ApplicationStatus, string> = {
  DRAFT: '草稿',
  PENDING_APPROVAL: '待审批',
  NEEDS_CHANGE: '需补正',
  CONFLICT_PENDING: '冲突待处理',
  CONFIRMED: '已确认',
  IN_PROGRESS: '执行中',
  COMPLETED: '已完成',
  REJECTED: '已驳回',
  CANCELLED: '已取消',
}

export const approvalStatusLabels: Record<ApprovalStatus, string> = {
  PENDING: '待审批',
  APPROVED: '已批准',
  NEEDS_CHANGE: '需补正',
  REJECTED: '已驳回',
  CANCELLED: '已失效',
}

export const changeStatusLabels: Record<ChangeStatus, string> = {
  PENDING: '变更待审批',
  NEEDS_CHANGE: '变更需补正',
  REJECTED: '变更已驳回',
  EFFECTIVE: '变更已生效',
  FAILED: '变更处理失败',
}

export function formatDateTime(value: string | null | undefined) {
  if (!value) return '—'
  return new Intl.DateTimeFormat('zh-CN', {
    year: 'numeric',
    month: '2-digit',
    day: '2-digit',
    hour: '2-digit',
    minute: '2-digit',
    hour12: false,
  }).format(new Date(value))
}

export function toLocalInput(date: Date) {
  const offset = date.getTimezoneOffset() * 60_000
  return new Date(date.getTime() - offset).toISOString().slice(0, 16)
}
