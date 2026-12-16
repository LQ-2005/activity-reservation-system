<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { api } from '../api'
import {
  applicationStatusLabels,
  approvalStatusLabels,
  changeStatusLabels,
  formatDateTime,
  toLocalInput,
} from '../format'
import CampusPanel from '../components/CampusPanel.vue'
import { roleLabels } from '../session'
import type {
  ActorRole,
  AdminAsset,
  AdminMaintenance,
  AdminOverview,
  AdminResource,
  AdminResourceRequest,
  AdminRuleResponse,
  AdminUser,
  ApprovalHistoryView,
  CreateMaintenanceRequest,
  OperationAuditView,
  ResourceType,
  StatusHistoryView,
  UpdateAssetRequest,
  UpdatePermissionsRequest,
} from '../types'

type AdminTab = 'campus' | 'resources' | 'maintenance' | 'permissions' | 'audit' | 'statistics'
type AuditTab = 'status' | 'approvals' | 'operations'

const activeTab = ref<AdminTab>('resources')
const activeAuditTab = ref<AuditTab>('status')
const loading = ref(true)
const error = ref('')
const notice = ref('')

const overview = ref<AdminOverview | null>(null)
const resources = ref<AdminResource[]>([])
const assets = ref<AdminAsset[]>([])
const maintenanceTasks = ref<AdminMaintenance[]>([])
const users = ref<AdminUser[]>([])
const ruleVersion = ref(0)
const impactedBookings = ref(0)
const ruleScope = ref('')
const statusHistory = ref<StatusHistoryView[]>([])
const approvalHistory = ref<ApprovalHistoryView[]>([])
const auditLog = ref<OperationAuditView[]>([])

const resourceFilter = ref<'ALL' | ResourceType>('ALL')
const resourceKeyword = ref('')
const resourceModalOpen = ref(false)
const editingResourceKey = ref<string | null>(null)
const resourceForm = reactive({
  type: 'VENUE' as ResourceType,
  code: '',
  name: '',
  location: '',
  capacity: 40,
  openingTime: '08:00',
  closingTime: '22:00',
  physicalQuantity: 1,
  maintenanceCount: 0,
  active: true,
})
const ruleForm = reactive({
  cancelDeadlineMinutes: 120,
  checkInOpenMinutesBefore: 30,
  checkInCloseMinutesAfter: 15,
  equipmentReturnGraceMinutes: 30,
  setupBufferMinutes: 0,
  cleanupBufferMinutes: 0,
  minimumNoticeMinutes: 0,
  maximumAdvanceDays: 90,
})
const editingUser = ref<AdminUser | null>(null)
const permissionForm = reactive({
  roles: [] as ActorRole[],
  allVenues: false,
  allEquipment: false,
  venueKeys: [] as string[],
  equipmentKeys: [] as string[],
})
const permissionResourceSearch = ref('')
const assetFilterEquipment = ref('')
const assetFilterState = ref('')
const assetKeyword = ref('')
const assetModalOpen = ref(false)
const editingAsset = ref<AdminAsset | null>(null)
const assetForm = reactive({
  state: 'AVAILABLE',
  currentLocation: '',
  notes: '',
})
const maintenanceModalOpen = ref(false)
const maintenanceForm = reactive({
  assetId: '',
  maintenanceType: 'PREVENTIVE' as AdminMaintenance['maintenanceType'],
  startsAt: '',
  endsAt: '',
  description: '',
})

const maintenanceTypeLabels: Record<string, string> = {
  PREVENTIVE: '预防性保养',
  REPAIR: '维修',
  INSPECTION: '检查',
  RETIREMENT: '停用处置',
}

const maintenanceStatusLabels: Record<string, string> = {
  PLANNED: '计划中',
  IN_PROGRESS: '维护中',
  COMPLETED: '已完成',
  CANCELLED: '已取消',
}

const roleOptions: ActorRole[] = [
  'ACTIVITY_OWNER',
  'VENUE_APPROVER',
  'ACTIVITY_REVIEWER',
  'SAFETY_REVIEWER',
  'EQUIPMENT_ADMIN',
  'SYSTEM_ADMIN',
]

const actionLabels: Record<string, string> = {
  COURSE_ADDED: '录入教务排课',
  COURSE_REMOVED: '移除教务排课',
  CAMPUS_SYNC: '更新校园数据来源',
  CAMPUS_REVIEW: '人工核对预约冲突',
  APPLICATION_CREATED: '创建活动申请',
  APPLICATION_REVISED: '修改活动申请',
  APPLICATION_SUBMITTED: '提交活动申请',
  APPROVAL_APPROVED: '审批通过',
  APPROVAL_NEEDS_CHANGE: '要求补正',
  APPROVAL_REJECTED: '驳回申请',
  APPLICATION_CONFIRMED: '活动整单确认',
  APPLICATION_CONFLICT_PENDING: '活动进入冲突待处理',
  APPLICATION_CANCELLED: '取消活动申请',
  ACTIVITY_CHECKED_IN: '活动签到',
  EQUIPMENT_CHECKED_OUT: '设备借出',
  EQUIPMENT_RETURNED: '设备归还',
  ACTIVITY_COMPLETED: '活动完成',
  AUTO_CANCEL_NO_SHOW: '未到场自动取消',
  CHANGE_SUBMITTED: '提交活动变更',
  CHANGE_ITEM_APPROVED: '变更项审批通过',
  CHANGE_NEEDS_CHANGE: '变更要求补正',
  CHANGE_REJECTED: '变更被驳回',
  CHANGE_EFFECTIVE: '变更生效',
  CHANGE_FAILED: '变更失败',
  BOOKING_RULE_UPDATED: '更新预约规则',
  RESOURCE_CREATED: '新增资源',
  RESOURCE_UPDATED: '编辑资源',
  USER_PERMISSIONS_UPDATED: '修改用户权限',
}

const loanStatusLabels: Record<string, string> = {
  PENDING_CHECKOUT: '待借出',
  CHECKED_OUT: '借出中',
  RETURNED: '已归还',
  OVERDUE: '已逾期',
  EXCEPTION: '异常待处理',
  CANCELLED: '已取消',
}

const assetStateLabels: Record<string, string> = {
  AVAILABLE: '可借',
  RESERVED: '已预留',
  LOANED: '已借出',
  MAINTENANCE: '维护中',
  BROKEN: '已损坏',
  MISSING: '缺失',
  RETIRED: '已停用',
}

const returnConditionLabels: Record<string, string> = {
  GOOD: '完好',
  DAMAGED: '损坏',
  MISSING: '缺失',
  INCOMPLETE: '配件不全',
}

const filteredResources = computed(() => {
  const keyword = resourceKeyword.value.trim().toLowerCase()
  return resources.value.filter((item) => {
    if (resourceFilter.value !== 'ALL' && item.type !== resourceFilter.value) return false
    if (!keyword) return true
    return `${item.name} ${item.code} ${item.location ?? ''}`.toLowerCase().includes(keyword)
  })
})

const maxUsage = computed(
  () =>
    Math.max(
      1,
      ...(overview.value?.resourceUsage.map((item) => item.bookingCount + item.loanCount) ?? [1]),
    ),
)

const permissionVenues = computed(() => {
  const keyword = permissionResourceSearch.value.trim().toLowerCase()
  return resources.value.filter((resource) => {
    if (resource.type !== 'VENUE') return false
    if (!keyword) return true
    return `${resource.name} ${resource.code} ${resource.location ?? ''}`
      .toLowerCase()
      .includes(keyword)
  })
})

const permissionEquipment = computed(() => {
  const keyword = permissionResourceSearch.value.trim().toLowerCase()
  return resources.value.filter((resource) => {
    if (resource.type !== 'EQUIPMENT') return false
    if (!keyword) return true
    return `${resource.name} ${resource.code} ${resource.location ?? ''}`
      .toLowerCase()
      .includes(keyword)
  })
})

const equipmentResources = computed(() =>
  resources.value.filter((item) => item.type === 'EQUIPMENT'),
)

const filteredAssets = computed(() => {
  const keyword = assetKeyword.value.trim().toLowerCase()
  return assets.value.filter((asset) => {
    if (assetFilterEquipment.value && asset.equipmentKey !== assetFilterEquipment.value) {
      return false
    }
    if (assetFilterState.value && asset.state !== assetFilterState.value) return false
    if (!keyword) return true
    return `${asset.assetCode} ${asset.equipmentName} ${asset.serialNumber ?? ''}`
      .toLowerCase()
      .includes(keyword)
  })
})

async function loadInitial() {
  loading.value = true
  error.value = ''
  try {
    const [overviewData, resourceData, ruleData] = await Promise.all([
      api.get<AdminOverview>('/admin/overview'),
      api.get<AdminResource[]>('/admin/resources'),
      api.get<AdminRuleResponse>('/admin/rules'),
    ])
    overview.value = overviewData
    resources.value = resourceData
    applyRule(ruleData)
  } catch (exception) {
    error.value = exception instanceof Error ? exception.message : '管理数据载入失败'
  } finally {
    loading.value = false
  }
}

function applyRule(response: AdminRuleResponse) {
  ruleVersion.value = response.rule.version
  impactedBookings.value = response.impactedBookings
  ruleScope.value = response.rule.resourceKey ?? ''
  Object.assign(ruleForm, {
    cancelDeadlineMinutes: response.rule.cancelDeadlineMinutes,
    checkInOpenMinutesBefore: response.rule.checkInOpenMinutesBefore,
    checkInCloseMinutesAfter: response.rule.checkInCloseMinutesAfter,
    equipmentReturnGraceMinutes: response.rule.equipmentReturnGraceMinutes,
    setupBufferMinutes: response.rule.setupBufferMinutes,
    cleanupBufferMinutes: response.rule.cleanupBufferMinutes,
    minimumNoticeMinutes: response.rule.minimumNoticeMinutes,
    maximumAdvanceDays: response.rule.maximumAdvanceDays,
  })
}

async function switchTab(tab: AdminTab) {
  activeTab.value = tab
  error.value = ''
  if (tab === 'permissions' && !users.value.length) {
    await loadUsers()
  } else if (tab === 'maintenance' && !assets.value.length) {
    await loadMaintenanceData()
  } else if (tab === 'audit') {
    await loadAudit(activeAuditTab.value)
  }
}

function openCreateResource() {
  editingResourceKey.value = null
  Object.assign(resourceForm, {
    type: 'VENUE',
    code: '',
    name: '',
    location: '',
    capacity: 40,
    openingTime: '08:00',
    closingTime: '22:00',
    physicalQuantity: 1,
    maintenanceCount: 0,
    active: true,
  })
  resourceModalOpen.value = true
}

function openEditResource(resource: AdminResource) {
  editingResourceKey.value = resource.key
  Object.assign(resourceForm, {
    type: resource.type,
    code: resource.code,
    name: resource.name,
    location: resource.location ?? '',
    capacity: resource.capacity ?? 40,
    openingTime: resource.openingTime ?? '08:00',
    closingTime: resource.closingTime ?? '22:00',
    physicalQuantity: resource.physicalQuantity,
    maintenanceCount: resource.maintenanceCount,
    active: resource.active,
  })
  resourceModalOpen.value = true
}

function resourcePayload(): AdminResourceRequest {
  return {
    type: resourceForm.type,
    code: resourceForm.code.trim(),
    name: resourceForm.name.trim(),
    location: resourceForm.location.trim(),
    capacity: resourceForm.type === 'VENUE' ? resourceForm.capacity : null,
    openingTime: resourceForm.type === 'VENUE' ? resourceForm.openingTime : null,
    closingTime: resourceForm.type === 'VENUE' ? resourceForm.closingTime : null,
    physicalQuantity: resourceForm.type === 'EQUIPMENT' ? resourceForm.physicalQuantity : 1,
    maintenanceCount: resourceForm.type === 'EQUIPMENT' ? resourceForm.maintenanceCount : 0,
    imageUrl: null,
    active: resourceForm.active,
  }
}

function resourceRequestFrom(resource: AdminResource, active: boolean): AdminResourceRequest {
  return {
    type: resource.type,
    code: resource.code,
    name: resource.name,
    location: resource.location ?? '',
    capacity: resource.capacity,
    openingTime: resource.openingTime,
    closingTime: resource.closingTime,
    physicalQuantity: resource.physicalQuantity,
    maintenanceCount: resource.maintenanceCount,
    imageUrl: null,
    active,
  }
}

async function toggleResourceActive(resource: AdminResource) {
  error.value = ''
  notice.value = ''
  try {
    await api.put<AdminResource>(
      `/admin/resources/${resource.type}/${encodeURIComponent(resource.code)}`,
      resourceRequestFrom(resource, !resource.active),
    )
    notice.value = resource.active
      ? `“${resource.name}”已停用，不再参与查询、申请和规划。`
      : `“${resource.name}”已重新启用。`
    await refreshResourceData()
  } catch (exception) {
    error.value = exception instanceof Error ? exception.message : '资源状态修改失败'
  }
}

async function saveResource() {
  error.value = ''
  notice.value = ''
  try {
    if (editingResourceKey.value) {
      const resource = resources.value.find((item) => item.key === editingResourceKey.value)
      if (!resource) throw new Error('资源不存在')
      await api.put<AdminResource>(
        `/admin/resources/${resource.type}/${encodeURIComponent(resource.code)}`,
        resourcePayload(),
      )
      notice.value = '资源信息已更新。'
    } else {
      await api.post<AdminResource>('/admin/resources', resourcePayload())
      notice.value = '资源已新增。'
    }
    resourceModalOpen.value = false
    await refreshResourceData()
  } catch (exception) {
    error.value = exception instanceof Error ? exception.message : '资源保存失败'
  }
}

async function refreshResourceData() {
  const [overviewData, resourceData] = await Promise.all([
    api.get<AdminOverview>('/admin/overview'),
    api.get<AdminResource[]>('/admin/resources'),
  ])
  overview.value = overviewData
  resources.value = resourceData
}

async function saveRules() {
  error.value = ''
  notice.value = ''
  try {
    const scopeQuery = ruleScope.value ? `?resourceKey=${encodeURIComponent(ruleScope.value)}` : ''
    const result = await api.put<AdminRuleResponse>(`/admin/rules${scopeQuery}`, { ...ruleForm })
    applyRule(result)
    ruleScope.value = result.rule.resourceKey ?? ''
    notice.value =
      `${ruleScope.value ? '资源规则' : '全局规则'}已保存为版本 ${result.rule.version}，当前涉及 ${result.impactedBookings} 项未来已确认活动。`
  } catch (exception) {
    error.value = exception instanceof Error ? exception.message : '预约规则保存失败'
  }
}

async function loadRuleScope(resourceKey: string) {
  error.value = ''
  try {
    const query = resourceKey ? `?resourceKey=${encodeURIComponent(resourceKey)}` : ''
    const response = await api.get<AdminRuleResponse>(`/admin/rules${query}`)
    applyRule(response)
    ruleScope.value = response.rule.resourceKey ?? ''
  } catch (exception) {
    error.value = exception instanceof Error ? exception.message : '预约规则加载失败'
  }
}

async function loadUsers() {
  try {
    users.value = await api.get<AdminUser[]>('/admin/users')
  } catch (exception) {
    error.value = exception instanceof Error ? exception.message : '用户权限加载失败'
  }
}

async function loadMaintenanceData() {
  try {
    const [assetData, maintenanceData] = await Promise.all([
      api.get<AdminAsset[]>('/admin/assets'),
      api.get<AdminMaintenance[]>('/admin/maintenance'),
    ])
    assets.value = assetData
    maintenanceTasks.value = maintenanceData
  } catch (exception) {
    error.value = exception instanceof Error ? exception.message : '设备维护数据加载失败'
  }
}

function openEditAsset(asset: AdminAsset) {
  editingAsset.value = asset
  Object.assign(assetForm, {
    state: asset.state,
    currentLocation: asset.currentLocation ?? '',
    notes: asset.notes ?? '',
  })
  assetModalOpen.value = true
}

async function saveAsset() {
  if (!editingAsset.value) return
  error.value = ''
  notice.value = ''
  try {
    await api.put<AdminAsset>(`/admin/assets/${editingAsset.value.id}`, {
      state: assetForm.state,
      currentLocation: assetForm.currentLocation,
      notes: assetForm.notes,
    } satisfies UpdateAssetRequest)
    notice.value = `设备 ${editingAsset.value.assetCode} 的状态已更新。`
    assetModalOpen.value = false
    await loadMaintenanceData()
    await refreshResourceData()
  } catch (exception) {
    error.value = exception instanceof Error ? exception.message : '设备状态修改失败'
  }
}

function openCreateMaintenance(asset?: AdminAsset) {
  const startsAt = new Date()
  const endsAt = new Date(startsAt.getTime() + 60 * 60 * 1000)
  Object.assign(maintenanceForm, {
    assetId: asset?.id ?? '',
    maintenanceType: 'PREVENTIVE' as AdminMaintenance['maintenanceType'],
    startsAt: toLocalInput(startsAt),
    endsAt: toLocalInput(endsAt),
    description: '',
  })
  maintenanceModalOpen.value = true
}

async function saveMaintenance() {
  error.value = ''
  notice.value = ''
  try {
    await api.post<AdminMaintenance>('/admin/maintenance', {
      assetId: maintenanceForm.assetId,
      maintenanceType: maintenanceForm.maintenanceType,
      startsAt: maintenanceForm.startsAt,
      endsAt: maintenanceForm.endsAt || null,
      description: maintenanceForm.description,
    } satisfies CreateMaintenanceRequest)
    notice.value = '维护任务已创建。'
    maintenanceModalOpen.value = false
    await loadMaintenanceData()
  } catch (exception) {
    error.value = exception instanceof Error ? exception.message : '维护任务创建失败'
  }
}

async function updateMaintenanceStatus(
  item: AdminMaintenance,
  status: 'IN_PROGRESS' | 'COMPLETED' | 'CANCELLED',
) {
  error.value = ''
  notice.value = ''
  try {
    await api.put<AdminMaintenance>(`/admin/maintenance/${item.id}/status`, { status })
    notice.value = `维护任务已更新为“${maintenanceStatusLabels[status]}”。`
    await loadMaintenanceData()
    await refreshResourceData()
  } catch (exception) {
    error.value = exception instanceof Error ? exception.message : '维护状态修改失败'
  }
}

function openPermissions(user: AdminUser) {
  editingUser.value = user
  permissionForm.roles = [...user.roles]
  permissionForm.allVenues = user.allVenues
  permissionForm.allEquipment = user.allEquipment
  permissionForm.venueKeys = [...user.venueKeys]
  permissionForm.equipmentKeys = [...user.equipmentKeys]
  permissionResourceSearch.value = ''
}

function togglePermissionRole(role: ActorRole) {
  const index = permissionForm.roles.indexOf(role)
  if (index >= 0) {
    if (permissionForm.roles.length === 1) return
    permissionForm.roles.splice(index, 1)
  } else {
    permissionForm.roles.push(role)
  }
}

function toggleVenueKey(resourceKey: string) {
  if (permissionForm.allVenues) return
  const index = permissionForm.venueKeys.indexOf(resourceKey)
  if (index >= 0) permissionForm.venueKeys.splice(index, 1)
  else permissionForm.venueKeys.push(resourceKey)
}

function toggleEquipmentKey(resourceKey: string) {
  if (permissionForm.allEquipment) return
  const index = permissionForm.equipmentKeys.indexOf(resourceKey)
  if (index >= 0) permissionForm.equipmentKeys.splice(index, 1)
  else permissionForm.equipmentKeys.push(resourceKey)
}

async function savePermissions() {
  if (!editingUser.value) return
  error.value = ''
  notice.value = ''
  try {
    await api.put<AdminUser>(
      `/admin/users/${encodeURIComponent(editingUser.value.userId)}/permissions`,
      {
        roles: permissionForm.roles,
        allVenues: permissionForm.allVenues,
        allEquipment: permissionForm.allEquipment,
        venueKeys: permissionForm.venueKeys,
        equipmentKeys: permissionForm.equipmentKeys,
      } satisfies UpdatePermissionsRequest,
    )
    notice.value = `已更新 ${editingUser.value.displayName} 的角色和资源范围。`
    editingUser.value = null
    await loadUsers()
  } catch (exception) {
    error.value = exception instanceof Error ? exception.message : '权限保存失败'
  }
}

async function loadAudit(tab: AuditTab) {
  activeAuditTab.value = tab
  try {
    if (tab === 'status' && !statusHistory.value.length) {
      statusHistory.value = await api.get<StatusHistoryView[]>('/admin/status-history?limit=100')
    } else if (tab === 'approvals' && !approvalHistory.value.length) {
      approvalHistory.value = await api.get<ApprovalHistoryView[]>(
        '/admin/approval-history?limit=100',
      )
    } else if (tab === 'operations' && !auditLog.value.length) {
      auditLog.value = await api.get<OperationAuditView[]>('/admin/audit-log?limit=100')
    }
  } catch (exception) {
    error.value = exception instanceof Error ? exception.message : '审计记录加载失败'
  }
}

function resourceNameByKey(resourceKey: string) {
  return resources.value.find((item) => item.key === resourceKey)?.name ?? resourceKey
}

function actorLabel(actorId: string, actorName: string) {
  if (actorId === 'system:no-show') return '系统自动任务'
  return actorName || actorId
}

function statusTransition(
  before: unknown,
  after: unknown,
  labels: Record<string, string>,
) {
  const beforeValue = typeof before === 'string' ? labels[before] ?? before : null
  const afterValue = typeof after === 'string' ? labels[after] ?? after : null
  if (beforeValue && afterValue) return `${beforeValue} → ${afterValue}`
  if (afterValue) return `初始状态：${afterValue}`
  if (beforeValue) return beforeValue
  return null
}

function auditSummary(item: OperationAuditView) {
  if (item.action === 'EQUIPMENT_CHECKED_OUT') {
    const count = item.afterState?.assetCount
    return typeof count === 'number' ? `已借出 ${count} 件设备` : '设备已借出'
  }
  if (item.action === 'EQUIPMENT_RETURNED') {
    const transition = statusTransition(
      item.beforeState?.status,
      item.afterState?.status,
      loanStatusLabels,
    )
    const assetState =
      typeof item.afterState?.assetState === 'string'
        ? assetStateLabels[item.afterState.assetState] ?? item.afterState.assetState
        : null
    const condition =
      typeof item.metadata?.condition === 'string'
        ? returnConditionLabels[item.metadata.condition] ?? item.metadata.condition
        : null
    return [transition, assetState ? `设备${assetState}` : null, condition ? `验收：${condition}` : null]
      .filter(Boolean)
      .join(' · ')
  }
  const taskTransition = statusTransition(
    item.beforeState?.taskStatus,
    item.afterState?.taskStatus,
    approvalStatusLabels,
  )
  if (taskTransition) return taskTransition
  const labels = item.action.startsWith('CHANGE_')
    ? changeStatusLabels
    : applicationStatusLabels
  const transition = statusTransition(
    item.beforeState?.status,
    item.afterState?.status,
    labels,
  )
  if (transition) return transition
  if (typeof item.metadata?.reason === 'string') return item.metadata.reason
  return '操作已完成'
}

function usageWidth(value: number) {
  return `${Math.max(4, Math.min(100, Math.round((value / maxUsage.value) * 100)))}%`
}

onMounted(loadInitial)
</script>

<template>
  <section class="admin-page">
    <div v-if="error" class="alert error">{{ error }}</div>
    <div v-if="notice" class="alert success">{{ notice }}</div>

    <div class="admin-summary-grid">
      <article class="card stat admin-summary-card">
        <span>场地</span>
        <strong>{{ overview?.venueCount ?? '—' }}</strong>
      </article>
      <article class="card stat admin-summary-card blue">
        <span>设备类型</span>
        <strong>{{ overview?.equipmentTypeCount ?? '—' }}</strong>
      </article>
      <article class="card stat admin-summary-card amber">
        <span>待维护设备</span>
        <strong>{{ overview?.pendingMaintenance ?? '—' }}</strong>
      </article>
      <article class="card stat admin-summary-card green">
        <span>本月预约</span>
        <strong>{{ overview?.monthlyBookings ?? '—' }}</strong>
      </article>
    </div>

    <div class="admin-tabs" role="tablist" aria-label="系统管理内容">
      <button :class="{ active: activeTab === 'resources' }" @click="switchTab('resources')">
        资源与规则
      </button>
      <button :class="{ active: activeTab === 'campus' }" @click="switchTab('campus')">
        校园数据与排课
      </button>
      <button :class="{ active: activeTab === 'maintenance' }" @click="switchTab('maintenance')">
        设备维护
      </button>
      <button :class="{ active: activeTab === 'permissions' }" @click="switchTab('permissions')">
        权限管理
      </button>
      <button :class="{ active: activeTab === 'audit' }" @click="switchTab('audit')">
        审计记录
      </button>
      <button :class="{ active: activeTab === 'statistics' }" @click="switchTab('statistics')">
        使用统计
      </button>
    </div>

    <div v-if="loading" class="empty">正在加载…</div>

    <CampusPanel v-else-if="activeTab === 'campus'" :resources="resources" />
    <div v-else-if="activeTab === 'resources'" class="resource-rule-layout">
      <article class="card resource-panel">
        <div class="card-body">
          <div class="panel-heading">
            <div>
              <h3>资源目录</h3>
              <p>维护场地、设备类型、容量、库存和维护信息。</p>
            </div>
            <button class="button" @click="openCreateResource">+ 新增资源</button>
          </div>
          <div class="resource-toolbar">
            <div class="resource-filter-tabs">
              <button :class="{ active: resourceFilter === 'ALL' }" @click="resourceFilter = 'ALL'">
                全部
              </button>
              <button :class="{ active: resourceFilter === 'VENUE' }" @click="resourceFilter = 'VENUE'">
                场地
              </button>
              <button
                :class="{ active: resourceFilter === 'EQUIPMENT' }"
                @click="resourceFilter = 'EQUIPMENT'"
              >
                设备
              </button>
            </div>
            <input v-model="resourceKeyword" class="catalog-search" placeholder="搜索名称、位置或编号" />
          </div>
          <div class="admin-table-wrap">
            <table class="admin-table">
              <thead>
                <tr>
                  <th>资源</th>
                  <th>类型</th>
                  <th>状态</th>
                  <th>数量</th>
                  <th>下次维护</th>
                  <th></th>
                </tr>
              </thead>
              <tbody>
                <tr v-for="resource in filteredResources" :key="resource.key">
                  <td>
                    <strong>{{ resource.name }}</strong>
                    <small>{{ resource.location || '未设置位置' }}</small>
                  </td>
                  <td>
                    {{ resource.type === 'VENUE' ? '场地' : '设备' }}
                    <small v-if="resource.type === 'VENUE'">{{ resource.capacity }} 人</small>
                  </td>
                  <td>
                    <span class="status" :class="resource.statusLabel === '停用' ? 'REJECTED' : 'APPROVED'">
                      {{ resource.statusLabel }}
                    </span>
                  </td>
                  <td>
                    <template v-if="resource.type === 'VENUE'">
                      {{ resource.openingTime }}–{{ resource.closingTime }}
                    </template>
                    <template v-else>
                      可借 {{ resource.availableQuantity }} / {{ resource.physicalQuantity }}
                    </template>
                  </td>
                  <td>{{ formatDateTime(resource.nextMaintenanceAt) }}</td>
                  <td>
                    <div class="table-actions">
                      <button class="text-button" @click="openEditResource(resource)">编辑</button>
                      <button class="text-button danger-text" @click="toggleResourceActive(resource)">
                        {{ resource.active ? '停用' : '启用' }}
                      </button>
                    </div>
                  </td>
                </tr>
              </tbody>
            </table>
          </div>
        </div>
      </article>

      <article class="card rule-panel">
        <div class="card-body">
          <div class="panel-heading">
            <div>
              <h3>预约规则</h3>
              <p>{{ ruleScope ? '资源专属规则' : '全局默认规则' }} · 版本 {{ ruleVersion || '—' }}</p>
            </div>
          </div>
          <label class="rule-scope-field">
            <span>规则范围</span>
            <select v-model="ruleScope" @change="loadRuleScope(ruleScope)">
              <option value="">全局默认规则</option>
              <optgroup label="场地">
                <option
                  v-for="resource in resources.filter((item) => item.type === 'VENUE')"
                  :key="resource.key"
                  :value="resource.key"
                >
                  {{ resource.name }}
                </option>
              </optgroup>
              <optgroup label="设备">
                <option
                  v-for="resource in resources.filter((item) => item.type === 'EQUIPMENT')"
                  :key="resource.key"
                  :value="resource.key"
                >
                  {{ resource.name }}
                </option>
              </optgroup>
            </select>
          </label>
          <div class="rule-form">
            <label>
              <span>普通取消截止</span>
              <div class="rule-input"><input v-model.number="ruleForm.cancelDeadlineMinutes" type="number" min="0" /><em>分钟</em></div>
            </label>
            <label>
              <span>签到开放</span>
              <div class="rule-input"><input v-model.number="ruleForm.checkInOpenMinutesBefore" type="number" min="0" /><em>活动前分钟</em></div>
            </label>
            <label>
              <span>签到截止</span>
              <div class="rule-input"><input v-model.number="ruleForm.checkInCloseMinutesAfter" type="number" min="0" /><em>活动后分钟</em></div>
            </label>
            <label>
              <span>设备归还宽限</span>
              <div class="rule-input"><input v-model.number="ruleForm.equipmentReturnGraceMinutes" type="number" min="0" /><em>分钟</em></div>
            </label>
            <label>
              <span>布场缓冲</span>
              <div class="rule-input"><input v-model.number="ruleForm.setupBufferMinutes" type="number" min="0" /><em>分钟</em></div>
            </label>
            <label>
              <span>撤场缓冲</span>
              <div class="rule-input"><input v-model.number="ruleForm.cleanupBufferMinutes" type="number" min="0" /><em>分钟</em></div>
            </label>
            <label>
              <span>最少提前预约</span>
              <div class="rule-input"><input v-model.number="ruleForm.minimumNoticeMinutes" type="number" min="0" /><em>分钟</em></div>
            </label>
            <label>
              <span>最多提前预约</span>
              <div class="rule-input"><input v-model.number="ruleForm.maximumAdvanceDays" type="number" min="1" /><em>天</em></div>
            </label>
          </div>
          <button class="button rule-save-button" @click="saveRules">保存并检查影响</button>
          <p class="impact-note">当前涉及 {{ impactedBookings }} 项未来已确认活动。</p>
        </div>
      </article>
    </div>

    <template v-else-if="activeTab === 'maintenance'">
      <div class="maintenance-layout">
        <article class="card">
          <div class="card-body">
            <div class="panel-heading">
              <div>
                <h3>设备实物</h3>
                <p>逐件查看设备状态、位置和维护任务。</p>
              </div>
              <button class="button" @click="openCreateMaintenance()">+ 维护任务</button>
            </div>
            <div class="maintenance-toolbar">
              <select v-model="assetFilterEquipment" aria-label="设备类型">
                <option value="">全部设备类型</option>
                <option v-for="item in equipmentResources" :key="item.key" :value="item.key">
                  {{ item.name }}
                </option>
              </select>
              <select v-model="assetFilterState" aria-label="设备状态">
                <option value="">全部状态</option>
                <option v-for="(label, state) in assetStateLabels" :key="state" :value="state">
                  {{ label }}
                </option>
              </select>
              <input v-model="assetKeyword" class="catalog-search" placeholder="搜索设备编号或名称" />
            </div>
            <div class="admin-table-wrap maintenance-assets-table">
              <table class="admin-table">
                <thead>
                  <tr>
                    <th>实物编号</th>
                    <th>设备类型</th>
                    <th>状态</th>
                    <th>位置</th>
                    <th></th>
                  </tr>
                </thead>
                <tbody>
                  <tr v-for="asset in filteredAssets" :key="asset.id">
                    <td>
                      <strong>{{ asset.assetCode }}</strong>
                      <small>{{ asset.serialNumber || '无序列号' }}</small>
                    </td>
                    <td>{{ asset.equipmentName }}</td>
                    <td>
                      <span class="status" :class="asset.state === 'AVAILABLE' ? 'APPROVED' : 'NEEDS_CHANGE'">
                        {{ assetStateLabels[asset.state] || asset.state }}
                      </span>
                    </td>
                    <td>{{ asset.currentLocation || '—' }}</td>
                    <td>
                      <div class="table-actions">
                        <button class="text-button" @click="openEditAsset(asset)">修改</button>
                        <button class="text-button" @click="openCreateMaintenance(asset)">维护</button>
                      </div>
                    </td>
                  </tr>
                </tbody>
              </table>
            </div>
          </div>
        </article>

        <article class="card">
          <div class="card-body">
            <div class="panel-heading">
              <div>
                <h3>维护任务</h3>
                <p>维护开始后设备自动变为不可借。</p>
              </div>
            </div>
            <div v-if="!maintenanceTasks.length" class="empty">暂无维护任务。</div>
            <div class="maintenance-task-list">
              <div v-for="item in maintenanceTasks" :key="item.id" class="maintenance-task">
                <div class="maintenance-task-head">
                  <div>
                    <strong>{{ item.assetCode }} · {{ item.equipmentName }}</strong>
                    <span>{{ maintenanceTypeLabels[item.maintenanceType] || item.maintenanceType }}</span>
                  </div>
                  <span class="status" :class="item.status === 'COMPLETED' ? 'APPROVED' : item.status === 'CANCELLED' ? 'CANCELLED' : 'NEEDS_CHANGE'">
                    {{ maintenanceStatusLabels[item.status] || item.status }}
                  </span>
                </div>
                <small>
                  {{ formatDateTime(item.startsAt) }}
                  <template v-if="item.endsAt"> 至 {{ formatDateTime(item.endsAt) }}</template>
                </small>
                <p>{{ item.description || '无补充说明' }}</p>
                <div v-if="item.status === 'PLANNED'" class="actions">
                  <button class="button secondary" @click="updateMaintenanceStatus(item, 'IN_PROGRESS')">开始维护</button>
                  <button class="button danger" @click="updateMaintenanceStatus(item, 'CANCELLED')">取消</button>
                </div>
                <div v-else-if="item.status === 'IN_PROGRESS'" class="actions">
                  <button class="button success" @click="updateMaintenanceStatus(item, 'COMPLETED')">完成维护</button>
                  <button class="button danger" @click="updateMaintenanceStatus(item, 'CANCELLED')">取消</button>
                </div>
              </div>
            </div>
          </div>
        </article>
      </div>
    </template>

    <template v-else-if="activeTab === 'permissions'">
      <div class="list">
        <article v-for="user in users" :key="user.userId" class="card">
          <div class="card-body">
            <div class="list-row" style="padding: 0; border: 0">
              <div>
                <strong>{{ user.displayName }} · {{ user.username }}</strong>
                <p>{{ user.department }}</p>
                <div class="permission-tags">
                  <span v-for="role in user.roles" :key="role" class="tag">{{ roleLabels[role] }}</span>
                  <span v-if="user.allVenues" class="tag">全部场地</span>
                  <span v-if="user.allEquipment" class="tag">全部设备</span>
                  <span v-if="!user.allVenues && user.venueKeys.length" class="tag">
                    {{ user.venueKeys.length }} 个场地
                  </span>
                  <span v-if="!user.allEquipment && user.equipmentKeys.length" class="tag">
                    {{ user.equipmentKeys.length }} 类设备
                  </span>
                </div>
              </div>
              <button class="button secondary" @click="openPermissions(user)">编辑权限</button>
            </div>
          </div>
        </article>
      </div>
    </template>

    <template v-else-if="activeTab === 'audit'">
      <div class="audit-tabs">
        <button :class="{ active: activeAuditTab === 'status' }" @click="loadAudit('status')">状态历史</button>
        <button :class="{ active: activeAuditTab === 'approvals' }" @click="loadAudit('approvals')">审批历史</button>
        <button :class="{ active: activeAuditTab === 'operations' }" @click="loadAudit('operations')">操作审计</button>
      </div>

      <div v-if="activeAuditTab === 'status'" class="list">
        <div v-if="!statusHistory.length" class="empty">暂无状态历史。</div>
        <article v-for="item in statusHistory" :key="item.id" class="card">
          <div class="card-body">
            <div class="list-row" style="padding: 0; border: 0">
              <div>
                <strong>{{ item.applicationTitle }}</strong>
                <p>{{ item.fromStatus ? applicationStatusLabels[item.fromStatus] : '无' }} → {{ applicationStatusLabels[item.toStatus] }}</p>
                <small>{{ item.reason || '状态更新' }}</small>
              </div>
              <div class="audit-meta">
                <span>{{ actorLabel(item.actorId, item.actorName) }}</span>
                <small>{{ formatDateTime(item.occurredAt) }}</small>
              </div>
            </div>
          </div>
        </article>
      </div>

      <div v-else-if="activeAuditTab === 'approvals'" class="list">
        <div v-if="!approvalHistory.length" class="empty">暂无审批历史。</div>
        <article v-for="item in approvalHistory" :key="item.id" class="card">
          <div class="card-body">
            <div class="list-row" style="padding: 0; border: 0">
              <div>
                <strong>{{ item.applicationTitle }} · {{ resourceNameByKey(item.resourceKey) }}</strong>
                <p>
                  <span class="tag">{{ item.recordType === 'CHANGE' ? '变更审批' : '初始审批' }}</span>
                  {{ item.recordType === 'CHANGE' ? '变更审批项' : `第 ${item.revision} 次记录` }} ·
                  <span class="status" :class="item.status">{{ approvalStatusLabels[item.status] }}</span>
                </p>
                <small>{{ item.basis }} · {{ item.reason || '无审批意见' }}</small>
              </div>
              <div class="audit-meta">
                <span>{{ item.decidedByName || '尚未处理' }}</span>
                <small>{{ formatDateTime(item.decidedAt || item.recordedAt) }}</small>
              </div>
            </div>
          </div>
        </article>
      </div>

      <div v-else class="list">
        <div v-if="!auditLog.length" class="empty">暂无操作审计记录。</div>
        <article v-for="item in auditLog" :key="item.id" class="card">
          <div class="card-body">
            <div class="list-row" style="padding: 0; border: 0">
              <div>
                <strong>{{ actionLabels[item.action] || item.action }}</strong>
                <p>{{ auditSummary(item) }}</p>
              </div>
              <div class="audit-meta">
                <span>{{ actorLabel(item.actorId, item.actorName) }}</span>
                <small>{{ formatDateTime(item.createdAt) }}</small>
              </div>
            </div>
          </div>
        </article>
      </div>
    </template>

    <template v-else>
      <div class="statistics-grid">
        <article class="card stat"><span>待审批任务</span><strong>{{ overview?.pendingApprovals ?? 0 }}</strong></article>
        <article class="card stat"><span>已确认活动</span><strong>{{ overview?.confirmedActivities ?? 0 }}</strong></article>
        <article class="card stat"><span>已完成活动</span><strong>{{ overview?.completedActivities ?? 0 }}</strong></article>
        <article class="card stat"><span>已取消活动</span><strong>{{ overview?.cancelledActivities ?? 0 }}</strong></article>
        <article class="card stat"><span>借出中设备</span><strong>{{ overview?.openLoans ?? 0 }}</strong></article>
        <article class="card stat"><span>归还异常</span><strong>{{ overview?.exceptionalLoans ?? 0 }}</strong></article>
      </div>
      <article class="card usage-card">
        <div class="card-body">
          <div class="panel-heading">
            <div>
              <h3>资源使用情况</h3>
              <p>根据资源承诺、借出和归还事实统计。</p>
            </div>
          </div>
          <div class="usage-list">
            <div v-for="item in overview?.resourceUsage ?? []" :key="item.resourceName" class="usage-row">
              <div class="usage-copy">
                <strong>{{ item.resourceName }}</strong>
                <span>{{ item.resourceType === 'VENUE' ? '场地' : '设备' }} · 预约 {{ item.bookingCount }} 次 · 借出 {{ item.loanCount }} 次</span>
              </div>
              <div class="usage-bar"><span :style="{ width: usageWidth(item.bookingCount + item.loanCount) }" /></div>
            </div>
          </div>
        </div>
      </article>
    </template>

    <div v-if="resourceModalOpen" class="modal-backdrop" @click.self="resourceModalOpen = false">
      <article class="modal-card admin-modal">
        <header class="modal-header">
          <h2>{{ editingResourceKey ? '编辑资源' : '新增资源' }}</h2>
          <button class="icon-close" @click="resourceModalOpen = false">×</button>
        </header>
        <div class="modal-body">
          <div class="form-grid">
            <div class="field">
              <label>资源类型</label>
              <select v-model="resourceForm.type" :disabled="Boolean(editingResourceKey)">
                <option value="VENUE">场地</option>
                <option value="EQUIPMENT">设备</option>
              </select>
            </div>
            <div class="field">
              <label>资源编号</label>
              <input v-model.trim="resourceForm.code" :disabled="Boolean(editingResourceKey)" placeholder="例如 C401" />
            </div>
            <div class="field full">
              <label>资源名称</label>
              <input v-model.trim="resourceForm.name" placeholder="请输入名称" />
            </div>
            <div class="field full">
              <label>位置</label>
              <input v-model.trim="resourceForm.location" placeholder="例如 C 教学楼" />
            </div>
            <template v-if="resourceForm.type === 'VENUE'">
              <div class="field">
                <label>容量</label>
                <input v-model.number="resourceForm.capacity" type="number" min="1" />
              </div>
              <div class="field">
                <label>开放时间</label>
                <input v-model="resourceForm.openingTime" type="time" />
              </div>
              <div class="field">
                <label>关闭时间</label>
                <input v-model="resourceForm.closingTime" type="time" />
              </div>
            </template>
            <template v-else>
              <div class="field">
                <label>实物数量</label>
                <input v-model.number="resourceForm.physicalQuantity" type="number" min="1" />
              </div>
              <div class="field">
                <label>维护数量</label>
                <input v-model.number="resourceForm.maintenanceCount" type="number" min="0" />
              </div>
            </template>
            <label class="resource-active-option field full">
              <input v-model="resourceForm.active" type="checkbox" />
              <span>允许预约使用（取消勾选后资源将停用）</span>
            </label>
          </div>
        </div>
        <footer class="modal-footer">
          <button class="button secondary" @click="resourceModalOpen = false">取消</button>
          <button class="button" @click="saveResource">保存</button>
        </footer>
      </article>
    </div>

    <div v-if="assetModalOpen && editingAsset" class="modal-backdrop" @click.self="assetModalOpen = false">
      <article class="modal-card admin-modal">
        <header class="modal-header">
          <h2>{{ editingAsset.assetCode }} · {{ editingAsset.equipmentName }}</h2>
          <button class="icon-close" @click="assetModalOpen = false">×</button>
        </header>
        <div class="modal-body">
          <div class="form-grid">
            <div class="field full">
              <label>设备状态</label>
              <select v-model="assetForm.state">
                <option value="AVAILABLE">可借</option>
                <option value="MAINTENANCE">维护中</option>
                <option value="BROKEN">已损坏</option>
                <option value="MISSING">缺失</option>
                <option value="RETIRED">已停用</option>
              </select>
            </div>
            <div class="field full">
              <label>当前位置</label>
              <input v-model.trim="assetForm.currentLocation" placeholder="设备当前存放位置" />
            </div>
            <div class="field full">
              <label>备注</label>
              <textarea v-model.trim="assetForm.notes" placeholder="设备状况或处理说明" />
            </div>
          </div>
        </div>
        <footer class="modal-footer">
          <button class="button secondary" @click="assetModalOpen = false">取消</button>
          <button class="button" @click="saveAsset">保存状态</button>
        </footer>
      </article>
    </div>

    <div v-if="maintenanceModalOpen" class="modal-backdrop" @click.self="maintenanceModalOpen = false">
      <article class="modal-card admin-modal">
        <header class="modal-header">
          <h2>新建维护任务</h2>
          <button class="icon-close" @click="maintenanceModalOpen = false">×</button>
        </header>
        <div class="modal-body">
          <div class="form-grid">
            <div class="field full">
              <label>设备实物</label>
              <select v-model="maintenanceForm.assetId">
                <option value="">请选择设备实物</option>
                <option
                  v-for="asset in assets.filter((item) => !item.activeLoan)"
                  :key="asset.id"
                  :value="asset.id"
                >
                  {{ asset.equipmentName }} · {{ asset.assetCode }}（{{ assetStateLabels[asset.state] }}）
                </option>
              </select>
            </div>
            <div class="field">
              <label>维护类型</label>
              <select v-model="maintenanceForm.maintenanceType">
                <option value="PREVENTIVE">预防性保养</option>
                <option value="REPAIR">维修</option>
                <option value="INSPECTION">检查</option>
                <option value="RETIREMENT">停用处置</option>
              </select>
            </div>
            <div class="field">
              <label>开始时间</label>
              <input v-model="maintenanceForm.startsAt" type="datetime-local" />
            </div>
            <div class="field">
              <label>结束时间</label>
              <input v-model="maintenanceForm.endsAt" type="datetime-local" />
            </div>
            <div class="field full">
              <label>维护说明</label>
              <textarea v-model.trim="maintenanceForm.description" placeholder="填写维护内容或故障说明" />
            </div>
          </div>
        </div>
        <footer class="modal-footer">
          <button class="button secondary" @click="maintenanceModalOpen = false">取消</button>
          <button class="button" :disabled="!maintenanceForm.assetId" @click="saveMaintenance">
            创建任务
          </button>
        </footer>
      </article>
    </div>

    <div v-if="editingUser" class="modal-backdrop" @click.self="editingUser = null">
      <article class="modal-card admin-modal">
        <header class="modal-header">
          <h2>{{ editingUser.displayName }} 的权限</h2>
          <button class="icon-close" @click="editingUser = null">×</button>
        </header>
        <div class="modal-body">
          <h3>角色</h3>
          <div class="permission-choice-grid">
            <button
              v-for="role in roleOptions"
              :key="role"
              class="permission-choice"
              :class="{ selected: permissionForm.roles.includes(role) }"
              @click="togglePermissionRole(role)"
            >
              {{ roleLabels[role] }}
            </button>
          </div>
          <h3 style="margin-top: 22px">资源管理范围</h3>
          <input
            v-model="permissionResourceSearch"
            class="selection-search"
            placeholder="搜索场地或设备"
          />
          <section class="permission-section">
            <label class="permission-scope">
              <input v-model="permissionForm.allVenues" type="checkbox" />
              <span>管理全部场地</span>
            </label>
            <div v-if="!permissionForm.allVenues" class="permission-resource-grid">
              <label
                v-for="resource in permissionVenues"
                :key="resource.key"
                class="permission-resource"
                :class="{ selected: permissionForm.venueKeys.includes(resource.key) }"
              >
                <input
                  type="checkbox"
                  :checked="permissionForm.venueKeys.includes(resource.key)"
                  @change="toggleVenueKey(resource.key)"
                />
                <span>
                  <strong>{{ resource.name }}</strong>
                  <small>{{ resource.location || resource.code }}</small>
                </span>
              </label>
            </div>
            <p v-else class="permission-all-note">已选择全部 {{ permissionVenues.length }} 个场地。</p>
          </section>
          <section class="permission-section">
            <label class="permission-scope">
              <input v-model="permissionForm.allEquipment" type="checkbox" />
              <span>管理全部设备</span>
            </label>
            <div v-if="!permissionForm.allEquipment" class="permission-resource-grid">
              <label
                v-for="resource in permissionEquipment"
                :key="resource.key"
                class="permission-resource"
                :class="{ selected: permissionForm.equipmentKeys.includes(resource.key) }"
              >
                <input
                  type="checkbox"
                  :checked="permissionForm.equipmentKeys.includes(resource.key)"
                  @change="toggleEquipmentKey(resource.key)"
                />
                <span>
                  <strong>{{ resource.name }}</strong>
                  <small>{{ resource.code }}</small>
                </span>
              </label>
            </div>
            <p v-else class="permission-all-note">已选择全部 {{ permissionEquipment.length }} 类设备。</p>
          </section>
        </div>
        <footer class="modal-footer">
          <button class="button secondary" @click="editingUser = null">取消</button>
          <button class="button" @click="savePermissions">保存权限</button>
        </footer>
      </article>
    </div>
  </section>
</template>

<style scoped>
.admin-summary-grid {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 14px;
}

.admin-summary-card strong {
  color: #297a72;
}

.admin-summary-card.blue strong {
  color: #2e668f;
}

.admin-summary-card.amber strong {
  color: #a66a12;
}

.admin-summary-card.green strong {
  color: #2c7653;
}

.admin-tabs,
.audit-tabs {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin: 20px 0 16px;
  padding: 6px;
  border-radius: 13px;
  background: #edf1f7;
}

.admin-tabs button,
.audit-tabs button,
.resource-filter-tabs button {
  padding: 9px 16px;
  border: 0;
  border-radius: 9px;
  color: #66758a;
  background: transparent;
  font: inherit;
  font-weight: 650;
  cursor: pointer;
}

.admin-tabs button.active,
.audit-tabs button.active,
.resource-filter-tabs button.active {
  color: #1f3655;
  background: white;
  box-shadow: 0 3px 12px rgba(21, 45, 78, 0.09);
}

.audit-tabs {
  width: fit-content;
  margin-top: 0;
}

.resource-rule-layout {
  display: grid;
  grid-template-columns: minmax(0, 2fr) minmax(320px, 0.9fr);
  align-items: start;
  gap: 16px;
}

.maintenance-layout {
  display: grid;
  grid-template-columns: minmax(0, 1.25fr) minmax(330px, 0.75fr);
  align-items: start;
  gap: 16px;
}

.maintenance-toolbar {
  display: grid;
  grid-template-columns: 190px 150px minmax(180px, 1fr);
  gap: 10px;
  margin: 16px 0 10px;
}

.maintenance-toolbar select {
  padding: 9px 10px;
  border: 1px solid #d8e0ea;
  border-radius: 9px;
  background: white;
  font: inherit;
}

.maintenance-assets-table {
  max-height: 560px;
  overflow: auto;
}

.maintenance-task-list {
  display: grid;
  gap: 12px;
  margin-top: 16px;
}

.maintenance-task {
  padding: 13px;
  border: 1px solid #e2e8f0;
  border-radius: 12px;
}

.maintenance-task-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 10px;
}

.maintenance-task-head div {
  display: grid;
  gap: 3px;
}

.maintenance-task-head span,
.maintenance-task small {
  color: #6d7b90;
  font-size: 12px;
}

.maintenance-task p {
  margin: 10px 0;
  color: #526279;
}

.maintenance-task .actions {
  margin-top: 10px;
}

.panel-heading {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 16px;
}

.panel-heading h3 {
  margin: 0 0 5px;
}

.panel-heading p,
.impact-note {
  margin: 0;
  color: #66758a;
  font-size: 13px;
}

.resource-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin: 16px 0 10px;
}

.resource-filter-tabs {
  display: flex;
  gap: 4px;
  padding: 4px;
  border-radius: 10px;
  background: #f0f3f7;
}

.resource-filter-tabs button {
  padding: 7px 12px;
}

.admin-table-wrap {
  overflow-x: auto;
}

.admin-table {
  width: 100%;
  border-collapse: collapse;
}

.admin-table th,
.admin-table td {
  padding: 12px 10px;
  border-bottom: 1px solid #e8edf4;
  text-align: left;
  vertical-align: middle;
}

.admin-table th {
  color: #66758a;
  font-size: 12px;
  font-weight: 700;
}

.admin-table td strong,
.admin-table td small {
  display: block;
}

.admin-table td small {
  margin-top: 3px;
  color: #758399;
}

.text-button {
  border: 0;
  color: #2d6cdf;
  background: transparent;
  font: inherit;
  font-weight: 650;
  cursor: pointer;
}

.table-actions {
  display: flex;
  gap: 10px;
  white-space: nowrap;
}

.danger-text {
  color: #b54747;
}

.resource-active-option {
  display: flex !important;
  grid-template-columns: auto 1fr;
  align-items: center;
  gap: 9px !important;
  color: #40516a;
  font-weight: 650;
  cursor: pointer;
}

.resource-active-option input {
  width: 17px;
  height: 17px;
}

.rule-form {
  display: grid;
  gap: 14px;
  margin-top: 18px;
}

.rule-scope-field {
  display: grid;
  gap: 6px;
  margin-top: 16px;
  color: #66758a;
  font-size: 13px;
  font-weight: 650;
}

.rule-scope-field select {
  padding: 9px 10px;
  border: 1px solid #d8e0ea;
  border-radius: 9px;
  background: white;
  font: inherit;
}

.rule-form > label {
  display: grid;
  gap: 7px;
  color: #66758a;
  font-size: 13px;
  font-weight: 650;
}

.rule-input {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 0 12px;
  border: 1px solid #d8e0ea;
  border-radius: 10px;
  background: white;
}

.rule-input input {
  width: 100%;
  padding: 10px 0;
  border: 0;
  outline: 0;
  font: inherit;
  font-size: 15px;
}

.rule-input em {
  color: #7a879a;
  font-size: 12px;
  font-style: normal;
  white-space: nowrap;
}

.rule-save-button {
  width: 100%;
  margin-top: 18px;
}

.impact-note {
  margin-top: 10px;
  text-align: center;
}

.permission-tags {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin-top: 9px;
}

.audit-meta {
  display: grid;
  justify-items: end;
  gap: 5px;
  color: #66758a;
  white-space: nowrap;
}

.statistics-grid {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 14px;
}

.usage-card {
  margin-top: 16px;
}

.usage-list {
  display: grid;
  gap: 15px;
  margin-top: 18px;
}

.usage-row {
  display: grid;
  grid-template-columns: minmax(220px, 0.8fr) 1.2fr;
  align-items: center;
  gap: 18px;
}

.usage-copy {
  display: grid;
  gap: 3px;
}

.usage-copy span {
  color: #748196;
  font-size: 12px;
}

.usage-bar {
  height: 10px;
  overflow: hidden;
  border-radius: 999px;
  background: #edf1f6;
}

.usage-bar span {
  display: block;
  height: 100%;
  border-radius: inherit;
  background: linear-gradient(90deg, #2e668f, #297a72);
}

.admin-modal {
  width: min(680px, 100%);
}

.permission-choice-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 10px;
  margin-top: 12px;
}

.permission-choice {
  padding: 12px;
  border: 1px solid #d8e0ea;
  border-radius: 10px;
  color: #526279;
  background: white;
  font: inherit;
  font-weight: 650;
  cursor: pointer;
}

.permission-choice.selected {
  border-color: #2d6cdf;
  color: #2259bf;
  background: #eef4ff;
}

.permission-scope {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-top: 12px;
  color: #40516a;
  font-weight: 650;
}

.permission-section {
  margin-top: 14px;
  padding: 14px;
  border: 1px solid #e3e9f1;
  border-radius: 12px;
  background: #fafbfd;
}

.permission-resource-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 8px;
  max-height: 220px;
  margin-top: 12px;
  overflow: auto;
}

.permission-resource {
  display: grid;
  grid-template-columns: auto minmax(0, 1fr);
  align-items: center;
  gap: 8px;
  padding: 9px 10px;
  border: 1px solid #e1e7ef;
  border-radius: 9px;
  background: white;
  cursor: pointer;
}

.permission-resource.selected {
  border-color: #9db9ec;
  background: #f0f5ff;
}

.permission-resource span {
  display: grid;
  gap: 2px;
}

.permission-resource small {
  color: #768397;
}

.permission-all-note {
  margin: 10px 0 0;
  color: #2d6cdf;
  font-size: 13px;
  font-weight: 650;
}

@media (max-width: 1050px) {
  .admin-summary-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }

  .resource-rule-layout {
    grid-template-columns: 1fr;
  }

  .maintenance-layout {
    grid-template-columns: 1fr;
  }
}

@media (max-width: 680px) {
  .admin-tabs,
  .audit-tabs {
    overflow-x: auto;
  }

  .statistics-grid,
  .permission-choice-grid {
    grid-template-columns: 1fr;
  }

  .usage-row,
  .resource-toolbar,
  .maintenance-toolbar {
    grid-template-columns: 1fr;
    align-items: stretch;
    flex-direction: column;
  }
}
</style>
