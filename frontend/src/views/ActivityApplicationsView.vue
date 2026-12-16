<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { RouterLink, useRouter } from 'vue-router'
import { api } from '../api'
import { describeScenario, scopes } from '../scenario'
import { roleLabels } from '../session'
import {
  applicationStatusLabels,
  approvalStatusLabels,
  changeStatusLabels,
  formatDateTime,
  toLocalInput,
} from '../format'
import type {
  ApplicationView,
  ChangeRequestView,
  CreateWaitlistDraftRequest,
  CreateWaitlistRequest,
  ResourceView,
  WaitlistStatus,
  WaitlistView,
} from '../types'

const router = useRouter()
const applications = ref<ApplicationView[]>([])
const resources = ref<ResourceView[]>([])
const changes = ref<ChangeRequestView[]>([])
const waitlists = ref<WaitlistView[]>([])
const activeSection = ref<'applications' | 'waitlist'>('applications')
const selected = ref<ApplicationView | null>(null)
const participation = ref('')
const announcement = computed(() => {
  const item = selected.value
  if (!item || item.status !== 'CONFIRMED' || item.scenario.openScope === 'INTERNAL') return ''
  const venue = item.demands.find(d => d.resourceType === 'VENUE')
  return [item.title, formatDateTime(item.startsAt) + ' 至 ' + formatDateTime(item.endsAt),
    venue ? resourceLabel(venue.resourceKey) : '', scopes[item.scenario.openScope],
    participation.value.trim()].filter(Boolean).join('\n')
})
function exportAnnouncement() {
  if (!announcement.value) return
  const link = document.createElement('a')
  link.href = URL.createObjectURL(new Blob([announcement.value], { type: 'text/plain;charset=utf-8' }))
  link.download = '活动公告.txt'
  link.click()
  setTimeout(() => URL.revokeObjectURL(link.href), 1000)
}
const cancelTarget = ref<ApplicationView | null>(null)
const loading = ref(true)
const error = ref('')
const notice = ref('')
const waitlistModalOpen = ref(false)
const convertTarget = ref<WaitlistView | null>(null)
const waitlistSubmitting = ref(false)
const waitlistForm = ref({
  startsAt: '',
  endsAt: '',
  participantCount: 40,
  venueCode: '',
  equipmentQuantities: {} as Record<string, number>,
})
const waitlistDraftForm = ref({
  title: '',
  purpose: '',
})

const waitlistStatusLabels: Record<WaitlistStatus, string> = {
  WAITING: '候补中',
  NOTIFIED: '资源可用',
  CONVERTED: '已转申请',
  EXPIRED: '已过期',
  CLOSED: '已关闭',
  CANCELLED: '已取消',
}

const orderedApplications = computed(() =>
  [...applications.value].sort(
    (left, right) => new Date(right.createdAt).getTime() - new Date(left.createdAt).getTime(),
  ),
)
const waitingLists = computed(() => waitlists.value)
const resourceNames = computed(() =>
  new Map(resources.value.map((resource) => [resource.key, resource.name])),
)
const venueResources = computed(() =>
  resources.value.filter((resource) => resource.type === 'VENUE'),
)
const equipmentResources = computed(() =>
  resources.value.filter((resource) => resource.type === 'EQUIPMENT'),
)
const latestChanges = computed(() => {
  const result = new Map<string, ChangeRequestView>()
  for (const change of changes.value) {
    if (!result.has(change.applicationId)) {
      result.set(change.applicationId, change)
    }
  }
  return result
})

function resourceLabel(resourceKey: string) {
  const name = resourceNames.value.get(resourceKey)
  if (name) return name
  const [type, code] = resourceKey.split(':', 2)
  return type === 'VENUE' ? `场地 ${code}` : `设备 ${code}`
}

async function load() {
  loading.value = true
  error.value = ''
  try {
    const [applicationData, resourceData, changeData, waitlistData] = await Promise.all([
      api.get<ApplicationView[]>('/applications/mine'),
      api.get<ResourceView[]>('/resources'),
      api.get<ChangeRequestView[]>('/change-requests/mine'),
      api.get<WaitlistView[]>('/waitlists/mine'),
    ])
    applications.value = applicationData
    resources.value = resourceData
    changes.value = changeData
    waitlists.value = waitlistData
  } catch (exception) {
    error.value = exception instanceof Error ? exception.message : '申请列表加载失败'
  } finally {
    loading.value = false
  }
}

function canCancel(application: ApplicationView) {
  return ['DRAFT', 'PENDING_APPROVAL', 'NEEDS_CHANGE', 'CONFLICT_PENDING', 'CONFIRMED']
    .includes(application.status)
}

function canEdit(application: ApplicationView) {
  return ['DRAFT', 'NEEDS_CHANGE', 'CONFLICT_PENDING'].includes(application.status)
}

function canChange(application: ApplicationView) {
  const latest = latestChanges.value.get(application.id)
  return application.status === 'CONFIRMED' && latest?.status !== 'PENDING'
}

function changeTone(status: ChangeRequestView['status']) {
  if (status === 'EFFECTIVE') return 'APPROVED'
  return status
}

function openCancelConfirmation(application: ApplicationView) {
  selected.value = null
  cancelTarget.value = application
}

async function confirmCancel() {
  const application = cancelTarget.value
  if (!application) return
  error.value = ''
  notice.value = ''
  try {
    await api.post<ApplicationView>(`/applications/${application.id}/cancel`)
    cancelTarget.value = null
    selected.value = null
    notice.value = '活动申请已取消，相关资源和审批任务已释放。'
    await load()
  } catch (exception) {
    cancelTarget.value = null
    error.value = exception instanceof Error ? exception.message : '取消失败'
  }
}

function waitlistTone(status: WaitlistStatus) {
  if (status === 'WAITING') return 'PENDING'
  if (status === 'NOTIFIED') return 'IN_PROGRESS'
  if (status === 'CONVERTED') return 'APPROVED'
  return 'REJECTED'
}

function openWaitlistModal() {
  error.value = ''
  notice.value = ''
  const start = new Date()
  start.setDate(start.getDate() + 1)
  start.setHours(14, 0, 0, 0)
  const end = new Date(start)
  end.setHours(16, 0, 0, 0)
  waitlistForm.value = {
    startsAt: toLocalInput(start),
    endsAt: toLocalInput(end),
    participantCount: 40,
    venueCode: '',
    equipmentQuantities: Object.fromEntries(
      equipmentResources.value.map((resource) => [resource.code, 0]),
    ),
  }
  waitlistModalOpen.value = true
}

async function submitWaitlist() {
  if (!waitlistForm.value.venueCode) {
    error.value = '请选择候补场地'
    return
  }
  if (new Date(waitlistForm.value.endsAt).getTime() <= new Date(waitlistForm.value.startsAt).getTime()) {
    error.value = '结束时间必须晚于开始时间'
    return
  }
  const equipment = equipmentResources.value
    .filter((resource) => (waitlistForm.value.equipmentQuantities[resource.code] ?? 0) > 0)
    .map((resource) => ({
      resourceType: 'EQUIPMENT' as const,
      resourceCode: resource.code,
      quantity: waitlistForm.value.equipmentQuantities[resource.code],
    }))
  waitlistSubmitting.value = true
  error.value = ''
  notice.value = ''
  try {
    await api.post<WaitlistView>('/waitlists', {
      startsAt: waitlistForm.value.startsAt,
      endsAt: waitlistForm.value.endsAt,
      participantCount: waitlistForm.value.participantCount,
      demands: [
        {
          resourceType: 'VENUE',
          resourceCode: waitlistForm.value.venueCode,
          quantity: 1,
        },
        ...equipment,
      ],
    } satisfies CreateWaitlistRequest)
    waitlistModalOpen.value = false
    notice.value = '已加入候补，资源释放后系统会通知您。'
    activeSection.value = 'waitlist'
    await load()
  } catch (exception) {
    error.value = exception instanceof Error ? exception.message : '候补提交失败'
  } finally {
    waitlistSubmitting.value = false
  }
}

async function cancelWaitlist(item: WaitlistView) {
  error.value = ''
  notice.value = ''
  try {
    await api.post<WaitlistView>(`/waitlists/${item.id}/cancel`)
    notice.value = '候补申请已取消。'
    await load()
  } catch (exception) {
    error.value = exception instanceof Error ? exception.message : '取消候补失败'
  }
}

function openConvertDraft(item: WaitlistView) {
  convertTarget.value = item
  waitlistDraftForm.value = {
    title: '候补活动',
    purpose: '',
  }
}

async function createWaitlistDraft() {
  if (!convertTarget.value) return
  if (!waitlistDraftForm.value.title.trim() || !waitlistDraftForm.value.purpose.trim()) {
    error.value = '请填写活动名称和用途'
    return
  }
  waitlistSubmitting.value = true
  error.value = ''
  try {
    const draft = await api.post<ApplicationView>(
      `/waitlists/${convertTarget.value.id}/create-draft`,
      waitlistDraftForm.value satisfies CreateWaitlistDraftRequest,
    )
    convertTarget.value = null
    await router.push(`/workspace/${draft.id}/edit`)
  } catch (exception) {
    error.value = exception instanceof Error ? exception.message : '申请草稿创建失败'
  } finally {
    waitlistSubmitting.value = false
  }
}

onMounted(load)
</script>

<template>
  <section class="applications-page">
    <div v-if="error" class="alert error">{{ error }}</div>
    <div v-if="notice" class="alert success">{{ notice }}</div>
    <div class="workspace-tabs">
      <button :class="{ active: activeSection === 'applications' }" @click="activeSection = 'applications'">
        我的活动
      </button>
      <button :class="{ active: activeSection === 'waitlist' }" @click="activeSection = 'waitlist'">
        候补预约
        <span v-if="waitlists.some((item) => item.status === 'NOTIFIED')" class="waitlist-dot" />
      </button>
    </div>

    <div v-if="activeSection === 'applications' && !loading && !orderedApplications.length" class="empty">
      暂无活动申请，点击右下角加号创建申请。
    </div>

    <div v-if="activeSection === 'applications'" class="application-list">
      <article
        v-for="application in orderedApplications"
        :key="application.id"
        class="application-row"
      >
        <div class="application-main">
          <div class="application-title-line">
            <h3>{{ application.title }}</h3>
            <span class="status" :class="application.status">
              {{ applicationStatusLabels[application.status] }}
            </span>
            <span
              v-if="latestChanges.get(application.id)"
              class="status"
              :class="changeTone(latestChanges.get(application.id)!.status)"
            >
              {{ changeStatusLabels[latestChanges.get(application.id)!.status] }}
            </span>
          </div>
          <p>
            {{ formatDateTime(application.startsAt) }}
            至
            {{ formatDateTime(application.endsAt) }}
          </p>
          <small>创建于 {{ formatDateTime(application.createdAt) }}</small>
        </div>
        <div class="application-actions">
          <button class="button secondary" @click="participation = ''; selected = application">查看详情</button>
          <RouterLink
            v-if="canEdit(application)"
            class="button"
            :to="`/workspace/${application.id}/edit`"
          >
            {{ application.status === 'CONFLICT_PENDING' ? '调整并重提' : application.status === 'NEEDS_CHANGE' ? '补正' : '编辑' }}
          </RouterLink>
          <button v-else class="button" disabled title="只有草稿可以编辑">编辑</button>
          <button
            v-if="canCancel(application)"
            class="button danger subtle"
            @click="openCancelConfirmation(application)"
          >
            取消申请
          </button>
          <RouterLink
            v-if="canChange(application)"
            class="button secondary"
            :to="`/workspace/${application.id}/change`"
          >
            申请变更
          </RouterLink>
          <span
            v-else-if="latestChanges.get(application.id)?.status === 'PENDING'"
            class="status PENDING"
          >
            变更审批中
          </span>
        </div>
      </article>
    </div>

    <template v-if="activeSection === 'waitlist'">
      <div v-if="!waitingLists.length" class="empty">
        暂无候补申请，点击右下角加号加入候补。
      </div>
      <div class="application-list">
        <article v-for="item in waitingLists" :key="item.id" class="application-row">
          <div class="application-main">
            <div class="application-title-line">
              <h3>{{ item.resources.map((resource) => resource.resourceName).join(' · ') }}</h3>
              <span class="status" :class="waitlistTone(item.status)">
                {{ waitlistStatusLabels[item.status] }}
              </span>
            </div>
            <p>{{ formatDateTime(item.startsAt) }} 至 {{ formatDateTime(item.endsAt) }}</p>
            <small>参与人数 {{ item.participantCount }} 人 · 创建于 {{ formatDateTime(item.createdAt) }}</small>
            <p v-if="item.matchExpiresAt" class="waitlist-match-note">
              资源已释放，请在 {{ formatDateTime(item.matchExpiresAt) }} 前创建申请草稿。
            </p>
          </div>
          <div class="application-actions">
            <button
              v-if="['WAITING', 'NOTIFIED'].includes(item.status)"
              class="button"
              @click="openConvertDraft(item)"
            >
              创建申请草稿
            </button>
            <button
              v-if="['WAITING', 'NOTIFIED'].includes(item.status)"
              class="button danger subtle"
              @click="cancelWaitlist(item)"
            >
              取消候补
            </button>
          </div>
        </article>
      </div>
    </template>

    <RouterLink
      v-if="activeSection === 'applications'"
      to="/workspace/new"
      class="floating-add"
      aria-label="新建活动申请"
      title="新建活动申请"
    >
      +
    </RouterLink>
    <button
      v-else
      class="floating-add"
      aria-label="新建候补申请"
      title="新建候补申请"
      @click="openWaitlistModal"
    >
      +
    </button>

    <div v-if="selected" class="modal-backdrop" @click.self="selected = null">
      <article class="modal-card">
        <header class="modal-header">
          <div>
            <h2>{{ selected.title }}</h2>
            <span class="status" :class="selected.status">
              {{ applicationStatusLabels[selected.status] }}
            </span>
          </div>
          <button class="icon-close" aria-label="关闭" @click="selected = null">×</button>
        </header>

        <div class="modal-body">
          <dl class="detail-grid">
            <div>
              <dt>活动场景</dt>
              <dd>{{ describeScenario(selected.scenario) }}</dd>
            </div>
            <div><dt>主办组织</dt><dd>{{ selected.organizingUnit }}</dd></div>
            <div><dt>现场负责人</dt><dd>{{ selected.onsiteName }}</dd></div>
            <div v-if="selected.status === 'CONFLICT_PENDING'" class="full alert error">
              <dt>预约未确认</dt><dd>{{ selected.conflictReason }}。请调整申请或联系管理员核对后重提。</dd>
            </div>
            <div>
              <dt>活动时间</dt>
              <dd>{{ formatDateTime(selected.startsAt) }} 至 {{ formatDateTime(selected.endsAt) }}</dd>
            </div>
            <div>
              <dt>参与人数</dt>
              <dd>{{ selected.participantCount }} 人</dd>
            </div>
            <div class="full">
              <dt>活动用途</dt>
              <dd>{{ selected.purpose }}</dd>
            </div>
          </dl>

          <details v-if="announcement" class="announcement">
            <summary>生成活动公告</summary>
            <label class="field">公开参与说明
              <input v-model="participation" maxlength="300" placeholder="填写报名方式或参与须知" />
            </label>
            <p style="white-space:pre-wrap;overflow-wrap:anywhere">{{ announcement }}</p>
            <button class="button secondary" @click="exportAnnouncement">下载公告文本</button>
          </details>
          <details v-if="selected.sourceEvidence">
            <summary>最终校验时的校园数据来源</summary>
            <p v-for="source in selected.sourceEvidence.split('；')" :key="source">{{ source }}</p>
          </details>
          <h3>资源需求</h3>
          <div class="detail-list">
            <div v-for="demand in selected.demands" :key="demand.id">
              <span>{{ resourceLabel(demand.resourceKey) }}</span>
              <strong>× {{ demand.quantity }}</strong>
            </div>
          </div>

          <template v-if="selected.approvalTasks.length">
            <h3>审批进度</h3>
            <div class="detail-list">
              <div v-for="task in selected.approvalTasks" :key="task.id">
                <span>{{ roleLabels[task.requiredRole] }} · {{ resourceLabel(task.resourceKey) }}
                  <small style="display:block">{{ task.basis }}</small>
                </span>
                <span class="status" :class="task.status">
                  {{ approvalStatusLabels[task.status] }}
                </span>
              </div>
            </div>
          </template>
        </div>

        <footer class="modal-footer">
          <RouterLink
            v-if="canEdit(selected)"
            class="button"
            :to="`/workspace/${selected.id}/edit`"
          >
            {{ selected.status === 'NEEDS_CHANGE' ? '修改并重新提交' : '编辑申请' }}
          </RouterLink>
          <button
            v-if="canCancel(selected)"
            class="button danger"
            @click="openCancelConfirmation(selected)"
          >
            取消申请
          </button>
          <button class="button secondary" @click="selected = null">关闭</button>
        </footer>
      </article>
    </div>

    <div
      v-if="cancelTarget"
      class="modal-backdrop"
      @click.self="cancelTarget = null"
    >
      <article class="modal-card cancel-confirm-modal">
        <header class="modal-header">
          <h2>取消活动申请</h2>
          <button class="icon-close" aria-label="关闭" @click="cancelTarget = null">×</button>
        </header>
        <div class="modal-body cancel-confirm-copy">
          <p>
            确定取消“<strong>{{ cancelTarget.title }}</strong>”吗？
          </p>
          <p>取消后将释放该活动占用的资源，关联的待审批任务也会同步失效。此操作不能撤销。</p>
        </div>
        <footer class="modal-footer">
          <button class="button secondary" @click="cancelTarget = null">返回</button>
          <button class="button danger" @click="confirmCancel">确认取消</button>
        </footer>
      </article>
    </div>

    <div v-if="waitlistModalOpen" class="modal-backdrop" @click.self="waitlistModalOpen = false">
      <article class="modal-card waitlist-modal">
        <header class="modal-header">
          <h2>加入候补预约</h2>
          <button class="icon-close" aria-label="关闭" @click="waitlistModalOpen = false">×</button>
        </header>
        <div class="modal-body">
          <div v-if="error" class="alert error">{{ error }}</div>
          <div class="form-grid">
            <div class="field">
              <label>开始时间</label>
              <input v-model="waitlistForm.startsAt" type="datetime-local" />
            </div>
            <div class="field">
              <label>结束时间</label>
              <input v-model="waitlistForm.endsAt" type="datetime-local" />
            </div>
            <div class="field">
              <label>参与人数</label>
              <input v-model.number="waitlistForm.participantCount" type="number" min="1" />
            </div>
            <div class="field">
              <label>候补场地</label>
              <select v-model="waitlistForm.venueCode">
                <option value="">请选择场地</option>
                <option v-for="venue in venueResources" :key="venue.key" :value="venue.code">
                  {{ venue.name }} · {{ venue.location }}
                </option>
              </select>
            </div>
            <div class="field full">
              <label>候补设备数量</label>
              <div class="waitlist-equipment-grid">
                <label v-for="item in equipmentResources" :key="item.key">
                  <span>{{ item.name }}</span>
                  <input
                    v-model.number="waitlistForm.equipmentQuantities[item.code]"
                    type="number"
                    min="0"
                  />
                </label>
              </div>
            </div>
          </div>
        </div>
        <footer class="modal-footer">
          <button class="button secondary" @click="waitlistModalOpen = false">取消</button>
          <button class="button" :disabled="waitlistSubmitting" @click="submitWaitlist">
            {{ waitlistSubmitting ? '提交中…' : '加入候补' }}
          </button>
        </footer>
      </article>
    </div>

    <div v-if="convertTarget" class="modal-backdrop" @click.self="convertTarget = null">
      <article class="modal-card waitlist-convert-modal">
        <header class="modal-header">
          <h2>创建申请草稿</h2>
          <button class="icon-close" aria-label="关闭" @click="convertTarget = null">×</button>
        </header>
        <div class="modal-body">
          <div v-if="error" class="alert error">{{ error }}</div>
          <p class="waitlist-convert-note">
            将使用候补的 {{ formatDateTime(convertTarget.startsAt) }} 至
            {{ formatDateTime(convertTarget.endsAt) }}、{{ convertTarget.participantCount }} 人及资源条件。
          </p>
          <div class="form-grid">
            <div class="field full">
              <label>活动名称</label>
              <input v-model.trim="waitlistDraftForm.title" placeholder="请输入活动名称" />
            </div>
            <div class="field full">
              <label>活动用途</label>
              <textarea v-model.trim="waitlistDraftForm.purpose" placeholder="请输入活动内容与用途" />
            </div>
          </div>
        </div>
        <footer class="modal-footer">
          <button class="button secondary" @click="convertTarget = null">取消</button>
          <button class="button" :disabled="waitlistSubmitting" @click="createWaitlistDraft">
            {{ waitlistSubmitting ? '创建中…' : '创建申请草稿' }}
          </button>
        </footer>
      </article>
    </div>
  </section>
</template>

<style scoped>
details { margin: 14px 0; overflow-wrap: anywhere }
summary { color: #31598e; cursor: pointer; margin-bottom: 10px }
.announcement { background: #f3f6fa; padding: 14px; border-radius: 10px }
.cancel-confirm-modal {
  width: min(480px, 100%);
}

.cancel-confirm-copy {
  display: grid;
  gap: 10px;
  color: #40516a;
  line-height: 1.7;
}

.cancel-confirm-copy p {
  margin: 0;
}

.workspace-tabs {
  display: flex;
  gap: 6px;
  width: fit-content;
  margin-bottom: 16px;
  padding: 5px;
  border-radius: 12px;
  background: #edf1f7;
}

.workspace-tabs button {
  position: relative;
  padding: 9px 16px;
  border: 0;
  border-radius: 9px;
  color: #66758a;
  background: transparent;
  font: inherit;
  font-weight: 650;
  cursor: pointer;
}

.workspace-tabs button.active {
  color: #1f3655;
  background: white;
  box-shadow: 0 3px 12px rgba(21, 45, 78, 0.09);
}

.waitlist-dot {
  position: absolute;
  top: 6px;
  right: 6px;
  width: 7px;
  height: 7px;
  border-radius: 50%;
  background: var(--coral);
}

.waitlist-match-note {
  color: #2d6cdf !important;
  font-weight: 650;
}

.waitlist-modal {
  width: min(760px, 100%);
}

.waitlist-equipment-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 8px;
  max-height: 210px;
  overflow: auto;
}

.waitlist-equipment-grid label {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 72px;
  align-items: center;
  gap: 8px;
  padding: 8px 10px;
  border: 1px solid #e1e7ef;
  border-radius: 9px;
}

.waitlist-equipment-grid input {
  padding: 7px;
  border: 1px solid #d8e0ea;
  border-radius: 7px;
}

.waitlist-convert-modal {
  width: min(540px, 100%);
}

.waitlist-convert-note {
  margin: 0 0 14px;
  color: #66758a;
  line-height: 1.7;
}

@media (max-width: 680px) {
  .waitlist-equipment-grid {
    grid-template-columns: 1fr;
  }
}
</style>
