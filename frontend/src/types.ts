export type ActorRole =
  | 'ACTIVITY_OWNER'
  | 'ACTIVITY_REVIEWER'
  | 'SAFETY_REVIEWER'
  | 'VENUE_APPROVER'
  | 'EQUIPMENT_ADMIN'
  | 'SYSTEM_ADMIN'

export type ResourceType = 'VENUE' | 'EQUIPMENT'

export type ApplicationStatus =
  | 'DRAFT'
  | 'PENDING_APPROVAL'
  | 'NEEDS_CHANGE'
  | 'CONFLICT_PENDING'
  | 'CONFIRMED'
  | 'IN_PROGRESS'
  | 'COMPLETED'
  | 'REJECTED'
  | 'CANCELLED'

export type ApprovalStatus =
  | 'PENDING'
  | 'APPROVED'
  | 'NEEDS_CHANGE'
  | 'REJECTED'
  | 'CANCELLED'

export type ChangeStatus =
  | 'PENDING'
  | 'NEEDS_CHANGE'
  | 'REJECTED'
  | 'EFFECTIVE'
  | 'FAILED'

export interface CampusUser {
  id: string
  name: string
  role: ActorRole
  roles: ActorRole[]
  department: string
  managedResourceKeys: string[]
}

export interface Bootstrap {
  version: string
  campusMode: string
  mockCampus: boolean
  deterministicPlanning: boolean
  authenticationScheme: string
  notice: string
}

export interface ResourceView {
  key: string
  type: ResourceType
  code: string
  name: string
  location: string
  capacity: number | null
  openingTime: string | null
  closingTime: string | null
  physicalQuantity: number
  availableQuantity: number
  doorEnabled: boolean
  availabilityMessage: string
  imageUrl: string
}

export interface DemandView {
  id: string
  resourceType: ResourceType
  resourceCode: string
  resourceKey: string
  quantity: number
  startsAt: string
  endsAt: string
}

export interface Scenario {
  activityType: 'RECRUITMENT' | 'LECTURE' | 'PERFORMANCE' | 'COMPETITION' | 'OTHER'
  openScope: 'INTERNAL' | 'CAMPUS' | 'PUBLIC'
  riskLevel: 'LOW' | 'MEDIUM' | 'HIGH'
  expectedAudience: string
  onsiteId: string
}

export interface TaskView {
  scenario: Scenario
  basis: string
  organizingUnit: string
  purpose: string
  participantCount: number
  id: string
  applicationId: string
  applicationTitle: string
  ownerId: string
  ownerName: string
  activityStartsAt: string
  activityEndsAt: string
  resourceKey: string
  resourceType: ResourceType
  requestedQuantity: number
  availabilityOk: boolean
  availableQuantity: number
  availabilityMessage: string
  requiredRole: ActorRole
  status: ApprovalStatus
  decidedBy: string | null
  reason: string | null
  createdAt: string
  decidedAt: string | null
}

export interface ApplicationView {
  scenario: Scenario
  organizingUnit: string
  onsiteName: string
  conflictReason: string | null
  sourceEvidence: string | null
  id: string
  ownerId: string
  ownerName: string
  title: string
  purpose: string
  participantCount: number
  startsAt: string
  endsAt: string
  status: ApplicationStatus
  version: number
  createdAt: string
  demands: DemandView[]
  approvalTasks: TaskView[]
  commitmentId: string | null
}

export interface Candidate {
  venueKey: string
  venueCode: string
  venueName: string
  capacity: number
  doorAccess: boolean
  equipmentFeasible: boolean
  equipment: Array<{
    code: string
    name: string
    requested: number
    available: number
  }>
  explanation: string
}

export interface CandidateResponse {
  mode: string
  readOnlyNotice: string
  candidates: Candidate[]
}

export interface CalendarEntry {
  state: 'CONFIRMED' | 'PENDING' | 'COURSE'
  applicationId: string
  applicationTitle: string
  ownerName: string
  resourceKey: string
  quantity: number
  startsAt: string
  endsAt: string
}

export interface ManagedResourceCalendar {
  resource: ResourceView
  entries: CalendarEntry[]
}

export interface ManagedCalendarResponse {
  startsAt: string
  endsAt: string
  resources: ManagedResourceCalendar[]
}

export type ReturnCondition = 'GOOD' | 'DAMAGED' | 'MISSING' | 'INCOMPLETE'

export interface FieldApplication {
  id: string
  ownerId: string
  ownerName: string
  title: string
  purpose: string
  participantCount: number
  startsAt: string
  endsAt: string
  status: ApplicationStatus
  version: number
}

export interface CheckInRecord {
  checkedInAt: string
  checkedInByName: string
  attendeeCount: number | null
  doorAccessGranted: boolean
  notes: string | null
}

export interface EquipmentAsset {
  id: string
  equipmentKey: string
  equipmentName: string
  assetCode: string
  serialNumber: string | null
  state: string
  currentLocation: string | null
  notes: string | null
}

export interface FieldEquipmentGroup {
  resourceKey: string
  equipmentCode: string
  equipmentName: string
  requestedQuantity: number
  loanedQuantity: number
  returnedQuantity: number
  assets: EquipmentAsset[]
}

export interface EquipmentLoan {
  id: string
  assetId: string
  assetCode: string
  equipmentKey: string
  equipmentName: string
  borrowerName: string
  checkedOutByName: string
  checkedOutAt: string
  dueAt: string
  status: string
  notes: string | null
  returnedAt: string | null
  returnCondition: ReturnCondition | null
  accepted: boolean | null
  issueDescription: string | null
}

export interface AffectedReservation {
  applicationId: string
  title: string
  ownerName: string
  startsAt: string
  endsAt: string
  quantity: number
}

export interface FieldActivityDetail {
  dueAt: string
  onsiteName: string
  application: FieldApplication
  checkIn: CheckInRecord | null
  equipment: FieldEquipmentGroup[]
  loans: EquipmentLoan[]
  affectedReservations: AffectedReservation[]
  canCheckIn: boolean
  canCheckOut: boolean
  canComplete: boolean
  completionHint: string
}

export interface LoanReturnResult {
  activity: FieldActivityDetail
  affectedReservations: AffectedReservation[]
}

export interface ChangeItemView {
  id: string
  itemType: 'TIME' | 'VENUE' | 'EQUIPMENT' | 'SAFETY'
  oldResourceKey: string | null
  newResourceKey: string | null
  oldResourceName: string | null
  newResourceName: string | null
  oldQuantity: number | null
  newQuantity: number | null
  oldStartsAt: string | null
  oldEndsAt: string | null
  newStartsAt: string | null
  newEndsAt: string | null
  approvalStatus: ApprovalStatus
  requiredRole: ActorRole | null
  decidedBy: string | null
  decidedAt: string | null
}

export interface ChangeRequestView {
  id: string
  applicationId: string
  applicationTitle: string
  ownerId: string
  ownerName: string
  status: ChangeStatus
  reason: string | null
  proposedTitle: string
  proposedPurpose: string
  proposedParticipantCount: number
  proposedStartsAt: string
  proposedEndsAt: string
  requestedAt: string
  decidedAt: string | null
  items: ChangeItemView[]
}

export interface ChangeApprovalView {
  itemId: string
  changeRequestId: string
  applicationId: string
  applicationTitle: string
  ownerId: string
  ownerName: string
  itemType: 'TIME' | 'VENUE' | 'EQUIPMENT' | 'SAFETY'
  resourceKey: string
  requiredRole: ActorRole
  oldResourceName: string | null
  newResourceName: string | null
  oldQuantity: number | null
  newQuantity: number | null
  oldStartsAt: string | null
  oldEndsAt: string | null
  newStartsAt: string | null
  newEndsAt: string | null
  status: ApprovalStatus
  availabilityOk: boolean
  availabilityMessage: string
  requestedAt: string
}

export interface NotificationView {
  id: string
  eventType: string
  title: string
  body: string
  relatedApplicationId: string | null
  read: boolean
  createdAt: string
}

export interface UnreadCountView {
  unreadCount: number
}

export interface StatusHistoryView {
  id: string
  applicationId: string
  applicationTitle: string
  fromStatus: ApplicationStatus | null
  toStatus: ApplicationStatus
  actorId: string
  actorName: string
  reason: string | null
  occurredAt: string
}

export interface ApprovalHistoryView {
  basis: string
  id: string
  approvalTaskId: string
  applicationId: string
  applicationTitle: string
  resourceKey: string
  revision: number
  status: ApprovalStatus
  decidedBy: string | null
  decidedByName: string | null
  reason: string | null
  payloadVersion: number
  decidedAt: string | null
  recordedAt: string
  recordType: 'INITIAL' | 'CHANGE'
}

export interface OperationAuditView {
  id: number
  actorId: string
  actorName: string
  action: string
  aggregateType: string
  aggregateId: string
  beforeState: Record<string, unknown> | null
  afterState: Record<string, unknown> | null
  metadata: Record<string, unknown> | null
  createdAt: string
}

export interface ResourceUsageView {
  resourceName: string
  resourceType: ResourceType
  bookingCount: number
  allocatedQuantity: number
  loanCount: number
  exceptionCount: number
}

export interface AdminOverview {
  venueCount: number
  equipmentTypeCount: number
  pendingMaintenance: number
  monthlyBookings: number
  confirmedActivities: number
  completedActivities: number
  cancelledActivities: number
  openLoans: number
  exceptionalLoans: number
  pendingApprovals: number
  resourceUsage: ResourceUsageView[]
}

export interface AdminResource {
  key: string
  type: ResourceType
  code: string
  name: string
  location: string | null
  capacity: number | null
  openingTime: string | null
  closingTime: string | null
  physicalQuantity: number
  maintenanceCount: number
  availableQuantity: number
  active: boolean
  statusLabel: string
  imageUrl: string | null
  nextMaintenanceAt: string | null
}

export interface AdminResourceRequest {
  type: ResourceType
  code: string
  name: string
  location: string
  capacity: number | null
  openingTime: string | null
  closingTime: string | null
  physicalQuantity: number
  maintenanceCount: number
  imageUrl: string | null
  active: boolean
}

export interface BookingRuleView {
  id: string | null
  resourceKey: string | null
  version: number
  cancelDeadlineMinutes: number
  checkInOpenMinutesBefore: number
  checkInCloseMinutesAfter: number
  equipmentReturnGraceMinutes: number
  setupBufferMinutes: number
  cleanupBufferMinutes: number
  minimumNoticeMinutes: number
  maximumAdvanceDays: number
  active: boolean
}

export interface AdminRuleResponse {
  rule: BookingRuleView
  impactedBookings: number
}

export interface AdminUser {
  userId: string
  username: string
  displayName: string
  department: string
  active: boolean
  roles: ActorRole[]
  allVenues: boolean
  allEquipment: boolean
  venueKeys: string[]
  equipmentKeys: string[]
  scopeCount: number
}

export interface UpdatePermissionsRequest {
  roles: ActorRole[]
  allVenues: boolean
  allEquipment: boolean
  venueKeys: string[]
  equipmentKeys: string[]
}

export interface AdminAsset {
  id: string
  equipmentKey: string
  equipmentName: string
  assetCode: string
  serialNumber: string | null
  state: string
  currentLocation: string | null
  notes: string | null
  activeLoan: boolean
}

export interface UpdateAssetRequest {
  state: string
  currentLocation: string
  notes: string
}

export interface AdminMaintenance {
  id: string
  assetId: string
  assetCode: string
  equipmentKey: string
  equipmentName: string
  maintenanceType: 'PREVENTIVE' | 'REPAIR' | 'INSPECTION' | 'RETIREMENT'
  status: 'PLANNED' | 'IN_PROGRESS' | 'COMPLETED' | 'CANCELLED'
  startsAt: string
  endsAt: string | null
  description: string | null
  handledBy: string | null
  createdBy: string
  createdAt: string
}

export interface CreateMaintenanceRequest {
  assetId: string
  maintenanceType: AdminMaintenance['maintenanceType']
  startsAt: string
  endsAt: string | null
  description: string
}

export interface TemplateResourceView {
  resourceType: ResourceType
  resourceCode: string
  resourceKey: string
  resourceName: string
  quantity: number
}

export interface ActivityTemplateView {
  id: string
  name: string
  description: string | null
  participantCount: number
  setupBufferMinutes: number
  cleanupBufferMinutes: number
  active: boolean
  usageCount: number
  createdAt: string
  resources: TemplateResourceView[]
}

export interface CreateTemplateRequest {
  name: string
  description: string
  participantCount: number
  setupBufferMinutes: number
  cleanupBufferMinutes: number
  resources: Array<{
    resourceType: ResourceType
    resourceCode: string
    quantity: number
  }>
}

export type WaitlistStatus =
  | 'WAITING'
  | 'NOTIFIED'
  | 'CONVERTED'
  | 'EXPIRED'
  | 'CLOSED'
  | 'CANCELLED'

export interface WaitlistResourceNeed {
  resourceKey: string
  resourceName: string
  quantity: number
}

export interface WaitlistView {
  id: string
  startsAt: string
  endsAt: string
  participantCount: number
  status: WaitlistStatus
  createdAt: string
  updatedAt: string
  expiresAt: string
  matchId: string | null
  matchStatus: string | null
  matchExpiresAt: string | null
  resources: WaitlistResourceNeed[]
}

export interface CreateWaitlistRequest {
  startsAt: string
  endsAt: string
  participantCount: number
  demands: Array<{
    resourceType: ResourceType
    resourceCode: string
    quantity: number
  }>
}

export interface CreateWaitlistDraftRequest {
  title: string
  purpose: string
}

export interface AgentExtractedConditions {
  date: string | null
  startsAt: string | null
  endsAt: string | null
  participants: number | null
  preferredVenueCode: string | null
  equipment: Array<{ code: string; quantity: number }>
}

export interface AgentCandidate {
  snapshotId: string
  venueKey: string
  venueCode: string
  venueName: string
  capacity: number
  doorAccess: boolean
  equipmentFeasible: boolean
  equipment: Array<{
    code: string
    name: string
    requested: number
    available: number
  }>
  explanation: string
  eligible: boolean
}

export interface AgentPlanResponse {
  sessionId: string
  mode: string
  complete: boolean
  reply: string
  notice: string | null
  questions: string[]
  conditions: AgentExtractedConditions
  candidates: AgentCandidate[]
  toolsUsed: string[]
  expiresAt: string
  candidateExpiresAt: string
}

export interface AgentSelectionResponse {
  mode: string
  conditions: AgentExtractedConditions
  candidate: AgentCandidate
  notice: string
}
