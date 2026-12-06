import type { ActivityStatus, ApprovalStatus, OpenScope, RiskLevel } from './types'

export const activityStatuses: Record<ActivityStatus, string> = {
  DRAFT: '草稿',
  PENDING_APPROVAL: '待审批',
  NEEDS_INFO: '要求补充',
  REJECTED: '已驳回',
  APPROVAL_PASSED: '审批通过',
  CONFLICT: '资源冲突',
  CONFIRMED: '已确认',
}

export const approvalStatuses: Record<ApprovalStatus, string> = {
  PENDING: '待审批',
  APPROVED: '已批准',
  REJECTED: '已驳回',
  NEEDS_INFO: '要求补充',
}

export const approvalRoles = {
  VENUE_MANAGER: '场地管理员',
  EQUIPMENT_MANAGER: '设备管理员',
  SECURITY_MANAGER: '安全保障管理员',
}

export const approvalTypes = { VENUE: '场地', EQUIPMENT: '设备', SECURITY: '安全保障' }
export const commitmentStatuses = { CONFIRMED: '已确认', RELEASED: '已释放' }
export const openScopes: Record<OpenScope, string> = {
  INTERNAL: '组织内部',
  CAMPUS: '校内开放',
  PUBLIC: '对外开放',
}
export const riskLevels: Record<RiskLevel, string> = { LOW: '低', MEDIUM: '中', HIGH: '高' }

export function labelFor(labels: Record<string, string>, value: string) {
  return Object.prototype.hasOwnProperty.call(labels, value)
    ? labels[value]
    : `未知（${value || '无值'}）`
}

export function formatTime(value: string) {
  return new Date(value).toLocaleString('zh-CN', { hour12: false })
}
