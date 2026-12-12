export type ActivityStatus =
  | 'DRAFT'
  | 'PENDING_APPROVAL'
  | 'NEEDS_INFO'
  | 'REJECTED'
  | 'APPROVAL_PASSED'
  | 'CONFLICT'
  | 'CONFIRMED'

export type ApprovalStatus = 'PENDING' | 'APPROVED' | 'REJECTED' | 'NEEDS_INFO'
export type ApprovalDecision = Exclude<ApprovalStatus, 'PENDING'>
export type ActivityType = 'CLUB_RECRUITMENT' | 'LECTURE' | 'PERFORMANCE'
export type OpenScope = 'INTERNAL' | 'CAMPUS' | 'PUBLIC'
export type RiskLevel = 'LOW' | 'MEDIUM' | 'HIGH'

export interface Activity {
  id: string
  title: string
  activityType: ActivityType
  organizerRef: string
  participantCount: number
  openScope: OpenScope
  riskLevel: RiskLevel
  venueId: string
  requiresEquipment: boolean
  startAt: string
  endAt: string
  status: ActivityStatus
  policySnapshot: string
  createdAt: string
  updatedAt: string
}

export interface CreateActivityPayload {
  title: string
  activityType: ActivityType
  organizerRef: string
  participantCount: number
  openScope: OpenScope
  riskLevel: RiskLevel
  venueId: string
  requiresEquipment: boolean
  startAt: string
  endAt: string
}

export interface Resource {
  id: string
  name: string
  resourceType: 'VENUE' | 'EQUIPMENT'
  capacity: number | null
  status: 'AVAILABLE' | 'MAINTENANCE' | 'DISABLED'
  sourceSystem: string
  sourceVersion: string
  capturedAt: string
}

export interface Approval {
  id: string
  applicationId: string
  approvalType: 'VENUE' | 'EQUIPMENT' | 'SECURITY'
  assigneeRole: string
  status: ApprovalStatus
  comment: string | null
  createdAt: string
  decidedAt: string | null
}

export interface ApprovalDecisionResponse {
  task: Approval
  applicationStatus: ActivityStatus
}

export interface Commitment {
  id: string
  applicationId: string
  resourceId: string
  startAt: string
  endAt: string
  requestId: string
  status: 'CONFIRMED' | 'RELEASED'
  confirmedAt: string
}

export interface AgentPlan {
  mode: string
  message: string
  candidates: Array<{
    venueId: string
    venueCapacity: number
    equipmentRequired: boolean
  }>
  warnings: string[]
}

