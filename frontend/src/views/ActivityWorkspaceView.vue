<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { api } from '../api'
import { activityTypes, scopes, risks, describeScenario } from '../scenario'
import { currentUser } from '../session'
import type { Scenario } from '../types'
import { formatDateTime, toLocalInput } from '../format'
import type {
  ActivityTemplateView,
  ApplicationView,
  CreateTemplateRequest,
  ResourceView,
} from '../types'

const route = useRoute()
const router = useRouter()
const venues = ref<ResourceView[]>([])
const equipment = ref<ResourceView[]>([])
const quantities = reactive<Record<string, number>>({})
const equipmentDraft = ref<Record<string, number>>({})
const venueDraft = ref('')
const venueSearch = ref('')
const equipmentSearch = ref('')
const venueModalOpen = ref(false)
const equipmentModalOpen = ref(false)
const submitConfirmOpen = ref(false)
const loading = ref(false)
const pageLoading = ref(true)
const error = ref('')
const notice = ref('')
const templates = ref<ActivityTemplateView[]>([])
const templateModalOpen = ref(false)
const saveTemplateModalOpen = ref(false)
const templateLoading = ref(false)
const templateForm = reactive({
  name: '',
  description: '',
})

const isEditing = computed(() => route.name === 'activity-edit')
const isChanging = computed(() => route.name === 'activity-change')
const applicationId = computed(() => String(route.params.id ?? ''))
const selectedVenue = computed(() =>
  venues.value.find((item) => item.code === form.venueCode),
)
const selectedEquipment = computed(() =>
  equipment.value
    .filter((item) => (quantities[item.code] ?? 0) > 0)
    .map((item) => ({ ...item, selectedQuantity: quantities[item.code] ?? 0 })),
)
const timeReady = computed(() =>
  Boolean(form.startsAt && form.endsAt)
  && new Date(form.endsAt).getTime() > new Date(form.startsAt).getTime(),
)
const filteredVenues = computed(() => {
  const keyword = venueSearch.value.trim().toLowerCase()
  if (!keyword) return venues.value
  return venues.value.filter((item) =>
    `${item.name} ${item.location} ${item.code}`.toLowerCase().includes(keyword),
  )
})
const filteredEquipment = computed(() => {
  const keyword = equipmentSearch.value.trim().toLowerCase()
  if (!keyword) return equipment.value
  return equipment.value.filter((item) =>
    `${item.name} ${item.code}`.toLowerCase().includes(keyword),
  )
})
const canApplyVenue = computed(() => {
  const venue = venues.value.find((item) => item.code === venueDraft.value)
  return Boolean(venue && venue.availableQuantity > 0)
})

const contacts = ref<{ id: string; name: string; department: string }[]>([])
const scenario = reactive<Scenario>({
  activityType: 'OTHER', openScope: 'INTERNAL', riskLevel: 'LOW',
  expectedAudience: '组织成员', onsiteId: '',
})
const organizingUnit = ref(currentUser.value?.department ?? '')
const form = reactive({
  title: '',
  purpose: '',
  participantCount: 40,
  startsAt: '',
  endsAt: '',
  venueCode: '',
})

async function loadResources() {
  const resources = await api.get<ResourceView[]>('/resources')
  venues.value = resources.filter((item) => item.type === 'VENUE')
  equipment.value = resources.filter((item) => item.type === 'EQUIPMENT')
  for (const item of equipment.value) {
    quantities[item.code] ??= 0
  }
}

async function refreshResourcesForTime() {
  if (!timeReady.value) return
  const query = new URLSearchParams({
    startsAt: form.startsAt,
    endsAt: form.endsAt,
  })
  if (isChanging.value) {
    query.set('excludeApplicationId', applicationId.value)
  }
  const resources = await api.get<ResourceView[]>(`/resources?${query.toString()}`)
  venues.value = resources.filter((item) => item.type === 'VENUE')
  equipment.value = resources.filter((item) => item.type === 'EQUIPMENT')
}

async function loadTemplates() {
  templateLoading.value = true
  try {
    templates.value = await api.get<ActivityTemplateView[]>('/templates/mine')
  } catch (exception) {
    error.value = exception instanceof Error ? exception.message : '活动模板加载失败'
  } finally {
    templateLoading.value = false
  }
}

async function openTemplateModal() {
  error.value = ''
  templateModalOpen.value = true
  await loadTemplates()
}

async function applyTemplate(template: ActivityTemplateView) {
  error.value = ''
  notice.value = ''
  try {
    const used = await api.post<ActivityTemplateView>(`/templates/${template.id}/use`)
    form.title = used.name
    form.purpose = used.description ?? ''
    form.participantCount = used.participantCount
    const venue = used.resources.find((item) => item.resourceType === 'VENUE')
    form.venueCode = venue?.resourceCode ?? ''
    for (const key of Object.keys(quantities)) quantities[key] = 0
    for (const resource of used.resources) {
      if (resource.resourceType === 'EQUIPMENT') {
        quantities[resource.resourceCode] = resource.quantity
      }
    }
    templateModalOpen.value = false
    if (timeReady.value) {
      await refreshResourcesForTime()
    }
    notice.value = '已从模板填充，请确认活动时间和资源可用性后再提交。'
  } catch (exception) {
    error.value = exception instanceof Error ? exception.message : '模板应用失败'
  }
}

function openSaveTemplateModal() {
  error.value = ''
  notice.value = ''
  if (!form.venueCode) {
    error.value = '请先选择场地，再保存为活动模板'
    return
  }
  templateForm.name = form.title || ''
  templateForm.description = form.purpose || ''
  saveTemplateModalOpen.value = true
}

async function saveCurrentAsTemplate() {
  error.value = ''
  notice.value = ''
  if (!templateForm.name.trim()) {
    error.value = '请输入模板名称'
    return
  }
  const resources: CreateTemplateRequest['resources'] = [
    {
      resourceType: 'VENUE',
      resourceCode: form.venueCode,
      quantity: 1,
    },
    ...selectedEquipment.value.map((item) => ({
      resourceType: 'EQUIPMENT' as const,
      resourceCode: item.code,
      quantity: item.selectedQuantity,
    })),
  ]
  templateLoading.value = true
  try {
    await api.post<ActivityTemplateView>('/templates', {
      name: templateForm.name.trim(),
      description: templateForm.description.trim(),
      participantCount: form.participantCount,
      setupBufferMinutes: 0,
      cleanupBufferMinutes: 0,
      resources,
    } satisfies CreateTemplateRequest)
    saveTemplateModalOpen.value = false
    notice.value = '当前配置已保存为活动模板。'
    await loadTemplates()
  } catch (exception) {
    error.value = exception instanceof Error ? exception.message : '模板保存失败'
  } finally {
    templateLoading.value = false
  }
}

async function deactivateTemplate(templateId: string) {
  error.value = ''
  try {
    await api.delete<void>(`/templates/${templateId}`)
    await loadTemplates()
  } catch (exception) {
    error.value = exception instanceof Error ? exception.message : '模板停用失败'
  }
}

async function loadDraft() {
  const applications = await api.get<ApplicationView[]>('/applications/mine')
  const application = applications.find((item) => item.id === applicationId.value)
  const allowedStatuses = isChanging.value
    ? ['CONFIRMED']
    : ['DRAFT', 'NEEDS_CHANGE', 'CONFLICT_PENDING']
  if (!application || !allowedStatuses.includes(application.status)) {
    throw new Error('该申请不存在或当前状态不能编辑')
  }
  Object.assign(scenario, application.scenario)
  organizingUnit.value = application.organizingUnit
  form.title = application.title
  form.purpose = application.purpose
  form.participantCount = application.participantCount
  form.startsAt = toLocalInput(new Date(application.startsAt))
  form.endsAt = toLocalInput(new Date(application.endsAt))
  form.venueCode = application.demands.find((item) => item.resourceType === 'VENUE')?.resourceCode ?? ''
  for (const demand of application.demands) {
    if (demand.resourceType === 'EQUIPMENT') {
      quantities[demand.resourceCode] = demand.quantity
    }
  }
}

async function applyPlanningPreset() {
  const venueCode = typeof route.query.venueCode === 'string' ? route.query.venueCode : ''
  const date = typeof route.query.date === 'string' ? route.query.date : ''
  const startsAt = typeof route.query.startsAt === 'string' ? route.query.startsAt : ''
  const endsAt = typeof route.query.endsAt === 'string' ? route.query.endsAt : ''
  const participants = Number(route.query.participants)
  const equipmentQuery = typeof route.query.equipment === 'string'
    ? route.query.equipment
    : ''
  if (!venueCode && !date) return
  form.venueCode = venueCode
  if (date && startsAt) form.startsAt = `${date}T${startsAt}`
  if (date && endsAt) form.endsAt = `${date}T${endsAt}`
  if (Number.isFinite(participants) && participants > 0) {
    form.participantCount = participants
  }
  for (const item of equipmentQuery.split(',').filter(Boolean)) {
    const [code, quantity] = item.split(':', 2)
    if (code && Number(quantity) > 0) {
      quantities[code] = Number(quantity)
    }
  }
  if (timeReady.value) {
    await refreshResourcesForTime()
  }
}

async function openVenueModal() {
  try {
    await refreshResourcesForTime()
    venueDraft.value = form.venueCode
    venueSearch.value = ''
    venueModalOpen.value = true
  } catch (exception) {
    error.value = exception instanceof Error ? exception.message : '场地状态加载失败'
  }
}

function applyVenue() {
  if (!venueDraft.value) return
  const venue = venues.value.find((item) => item.code === venueDraft.value)
  if (!venue || venue.availableQuantity < 1) return
  form.venueCode = venueDraft.value
  venueModalOpen.value = false
}

async function openEquipmentModal() {
  try {
    await refreshResourcesForTime()
    for (const item of equipment.value) {
      quantities[item.code] = Math.min(
        quantities[item.code] ?? 0,
        item.availableQuantity,
      )
    }
  } catch (exception) {
    error.value = exception instanceof Error ? exception.message : '设备状态加载失败'
    return
  }
  equipmentDraft.value = Object.fromEntries(
    equipment.value.map((item) => [item.code, quantities[item.code] ?? 0]),
  )
  equipmentSearch.value = ''
  equipmentModalOpen.value = true
}

function toggleEquipment(code: string, checked: boolean) {
  equipmentDraft.value[code] = checked
    ? Math.max(1, Number(equipmentDraft.value[code] ?? 0))
    : 0
}

function applyEquipment() {
  for (const item of equipment.value) {
    quantities[item.code] = Math.min(
      Number(equipmentDraft.value[item.code] ?? 0),
      item.availableQuantity,
    )
  }
  equipmentModalOpen.value = false
}

function removeEquipment(code: string) {
  quantities[code] = 0
}

function payload() {
  if (!form.title.trim()) {
    throw new Error('请输入活动名称')
  }
  if (!scenario.expectedAudience.trim()) throw new Error('请填写预计参与对象')
  if (!form.purpose.trim()) {
    throw new Error('请输入活动用途')
  }
  if (!form.venueCode) {
    throw new Error('请选择场地')
  }
  if (new Date(form.endsAt).getTime() <= new Date(form.startsAt).getTime()) {
    throw new Error('结束时间必须晚于开始时间')
  }
  if (selectedVenue.value && selectedVenue.value.availableQuantity < 1) {
    throw new Error('所选场地在当前时段不可用')
  }
  if (selectedEquipment.value.some((item) => item.selectedQuantity > item.availableQuantity)) {
    throw new Error('部分设备数量超过当前时段可用库存')
  }
  return {
    ...(isChanging.value ? {} : { scenario: { ...scenario } }),
    title: form.title,
    purpose: form.purpose,
    participantCount: form.participantCount,
    startsAt: form.startsAt,
    endsAt: form.endsAt,
    demands: [
      { resourceType: 'VENUE', resourceCode: form.venueCode, quantity: 1 },
      ...selectedEquipment.value.map((item) => ({
        resourceType: 'EQUIPMENT',
        resourceCode: item.code,
        quantity: item.selectedQuantity,
      })),
    ],
  }
}

function openSubmitConfirmation() {
  error.value = ''
  try {
    payload()
    submitConfirmOpen.value = true
  } catch (exception) {
    error.value = exception instanceof Error ? exception.message : '请完善申请信息'
  }
}

async function confirmSubmit() {
  await persist(true)
}

async function persist(submit: boolean) {
  error.value = ''
  loading.value = true
  try {
    const body = payload()
    if (isChanging.value) {
      await api.post<unknown>(`/applications/${applicationId.value}/changes`, body)
      await router.push('/workspace')
      return
    }
    const saved = isEditing.value
      ? await api.put<ApplicationView>(`/applications/${applicationId.value}`, body)
      : await api.post<ApplicationView>('/applications', body)
    if (submit) {
      await api.post<ApplicationView>(`/applications/${saved.id}/submit`)
    }
    await router.push('/workspace')
  } catch (exception) {
    error.value = exception instanceof Error ? exception.message : '保存失败'
  } finally {
    loading.value = false
  }
}

onMounted(async () => {
  try {
    await loadResources()
    contacts.value = await api.get<typeof contacts.value>('/applications/contacts')
    if (!isEditing.value && !isChanging.value) {
      await applyPlanningPreset()
    }
    if (isEditing.value || isChanging.value) {
      await loadDraft()
      if (isChanging.value) {
        await refreshResourcesForTime()
      }
    }
    if (!isChanging.value) {
      await loadTemplates()
    }
  } catch (exception) {
    error.value = exception instanceof Error ? exception.message : '页面加载失败'
  } finally {
    pageLoading.value = false
  }
})

watch(
  () => [form.startsAt, form.endsAt],
  async () => {
    if (!timeReady.value) return
    try {
      await refreshResourcesForTime()
    } catch (exception) {
      error.value = exception instanceof Error ? exception.message : '资源状态加载失败'
    }
  },
)
</script>

<template>
  <section class="application-form-page">
    <div v-if="error" class="alert error">{{ error }}</div>
    <div v-if="pageLoading" class="empty">正在加载…</div>

    <template v-else>
      <div v-if="!isChanging" class="template-toolbar">
        <div>
          <strong>活动模板</strong>
          <span>{{ templates.length ? `已保存 ${templates.length} 个模板` : '保存常用场地和设备组合' }}</span>
        </div>
        <div class="actions">
          <button class="button secondary" type="button" @click="openTemplateModal">
            从模板填充
          </button>
          <button class="button secondary" type="button" @click="openSaveTemplateModal">
            保存为模板
          </button>
        </div>
      </div>
      <div v-if="notice" class="alert success">{{ notice }}</div>

      <div class="card">
        <div class="card-body">
          <div class="form-grid">
            <div class="field full">
              <label>活动名称</label>
              <input v-model.trim="form.title" placeholder="请输入活动名称" />
            </div>
            <div class="field full">
              <label>活动用途</label>
              <textarea v-model.trim="form.purpose" placeholder="请输入活动内容与用途" />
            </div>
            <div class="field">
              <label for="activity-type">活动类型</label>
              <select id="activity-type" v-model="scenario.activityType" :disabled="isChanging">
                <option v-for="(label, key) in activityTypes" :key="key" :value="key">{{ label }}</option>
              </select>
            </div>
            <div class="field">
              <label for="open-scope">开放范围</label>
              <select id="open-scope" v-model="scenario.openScope" :disabled="isChanging">
                <option v-for="(label, key) in scopes" :key="key" :value="key">{{ label }}</option>
              </select>
            </div>
            <div class="field">
              <label for="risk">风险等级</label>
              <select id="risk" v-model="scenario.riskLevel" :disabled="isChanging">
                <option v-for="(label, key) in risks" :key="key" :value="key">{{ label }}</option>
              </select>
            </div>
            <div class="field">
              <label for="audience">预计参与对象</label>
              <input id="audience" v-model.trim="scenario.expectedAudience" maxlength="120" :disabled="isChanging" />
            </div>
            <div class="field">
              <label for="onsite">现场负责人</label>
              <select id="onsite" v-model="scenario.onsiteId" :disabled="isChanging">
                <option value="">活动发起人</option>
                <option v-for="person in contacts" :key="person.id" :value="person.id">
                  {{ person.name }} · {{ person.department }}
                </option>
              </select>
            </div>
            <div class="field">
              <label>主办组织</label>
              <input :value="organizingUnit" readonly />
            </div>
            <div class="field">
              <label>参与人数</label>
              <input v-model.number="form.participantCount" type="number" min="1" />
            </div>
            <div class="field">
              <label>开始时间</label>
              <input v-model="form.startsAt" type="datetime-local" />
            </div>
            <div class="field">
              <label>结束时间</label>
              <input v-model="form.endsAt" type="datetime-local" />
            </div>
          </div>
        </div>
      </div>

      <div class="card equipment-section">
        <div class="section-header">
          <h3>场地</h3>
          <button
            type="button"
            class="select-trigger compact"
            :disabled="!timeReady"
            title="请先填写活动时间"
            @click="openVenueModal"
          >
            {{ selectedVenue ? '更换场地' : '选择场地' }}
          </button>
        </div>
        <div v-if="selectedVenue" class="selected-resource-list">
          <div class="selected-resource-row">
            <div>
              <strong>{{ selectedVenue.name }}</strong>
              <small>{{ selectedVenue.location }} · {{ selectedVenue.capacity }} 人</small>
            </div>
            <span
              class="status"
              :class="selectedVenue.availableQuantity > 0 ? 'APPROVED' : 'REJECTED'"
            >
              {{ selectedVenue.availabilityMessage }}
            </span>
          </div>
        </div>
      </div>

      <div class="card equipment-section">
        <div class="section-header">
          <h3>设备</h3>
          <button
            type="button"
            class="add-icon"
            :disabled="!timeReady"
            title="请先填写活动时间"
            aria-label="添加设备"
            @click="openEquipmentModal"
          >
            +
          </button>
        </div>
        <div v-if="selectedEquipment.length" class="selected-resource-list">
          <div v-for="item in selectedEquipment" :key="item.key" class="selected-resource-row">
            <div>
              <strong>{{ item.name }}</strong>
              <small>{{ item.availabilityMessage }}</small>
            </div>
            <input
              v-model.number="quantities[item.code]"
              class="quantity"
              type="number"
              min="1"
              :max="item.availableQuantity"
            />
            <button type="button" class="remove-link" @click="removeEquipment(item.code)">移除</button>
          </div>
        </div>
      </div>

      <div class="form-actions">
        <button class="button secondary" @click="router.push('/workspace')">取消</button>
        <button
          v-if="!isChanging"
          class="button secondary"
          :disabled="loading"
          @click="persist(false)"
        >
          保存草稿
        </button>
        <button class="button" :disabled="loading" @click="openSubmitConfirmation">
          {{ loading ? '保存中…' : isChanging ? '提交变更申请' : '提交审批' }}
        </button>
      </div>
    </template>

    <div v-if="venueModalOpen" class="modal-backdrop" @click.self="venueModalOpen = false">
      <article class="modal-card selection-modal">
        <header class="modal-header">
          <h2>选择场地</h2>
          <button class="icon-close" aria-label="关闭" @click="venueModalOpen = false">×</button>
        </header>
        <div class="modal-body">
          <input v-model="venueSearch" class="selection-search" placeholder="搜索场地" />
          <label
            v-for="venue in filteredVenues"
            :key="venue.key"
            class="selection-option"
            :class="{ selected: venueDraft === venue.code }"
          >
            <input
              v-model="venueDraft"
              type="radio"
              :value="venue.code"
              :disabled="venue.availableQuantity < 1"
            />
            <span>
              <strong>{{ venue.name }}</strong>
              <small>{{ venue.location }} · {{ venue.capacity }} 人</small>
            </span>
            <span class="status" :class="venue.availableQuantity > 0 ? 'APPROVED' : 'REJECTED'">
              {{ venue.availabilityMessage }}
            </span>
          </label>
        </div>
        <footer class="modal-footer">
          <button class="button secondary" @click="venueModalOpen = false">取消</button>
          <button class="button" :disabled="!canApplyVenue" @click="applyVenue">确定</button>
        </footer>
      </article>
    </div>

    <div
      v-if="equipmentModalOpen"
      class="modal-backdrop"
      @click.self="equipmentModalOpen = false"
    >
      <article class="modal-card selection-modal">
        <header class="modal-header">
          <h2>选择设备</h2>
          <button class="icon-close" aria-label="关闭" @click="equipmentModalOpen = false">×</button>
        </header>
        <div class="modal-body">
          <input v-model="equipmentSearch" class="selection-search" placeholder="搜索设备" />
          <label
            v-for="item in filteredEquipment"
            :key="item.key"
            class="selection-option"
            :class="{ selected: (equipmentDraft[item.code] ?? 0) > 0 }"
          >
            <input
              type="checkbox"
              :checked="(equipmentDraft[item.code] ?? 0) > 0"
              :disabled="item.availableQuantity < 1"
              @change="toggleEquipment(item.code, ($event.target as HTMLInputElement).checked)"
            />
            <span>
              <strong>{{ item.name }}</strong>
              <small>{{ item.availabilityMessage }}</small>
            </span>
            <input
              v-if="(equipmentDraft[item.code] ?? 0) > 0"
              v-model.number="equipmentDraft[item.code]"
              class="quantity"
              type="number"
              min="1"
              :max="item.availableQuantity"
              @click.stop
            />
          </label>
        </div>
        <footer class="modal-footer">
          <button class="button secondary" @click="equipmentModalOpen = false">取消</button>
          <button class="button" @click="applyEquipment">确定</button>
        </footer>
      </article>
    </div>

    <div
      v-if="submitConfirmOpen"
      class="modal-backdrop"
      @click.self="submitConfirmOpen = false"
    >
      <article class="modal-card confirmation-modal">
        <header class="modal-header">
          <h2>{{ isChanging ? '确认变更内容' : '确认活动信息' }}</h2>
          <button class="icon-close" aria-label="关闭" @click="submitConfirmOpen = false">×</button>
        </header>
        <div class="modal-body">
          <dl class="detail-grid">
            <div class="full">
              <dt>活动名称</dt>
              <dd>{{ form.title }}</dd>
              <dt>活动场景</dt>
              <dd>{{ describeScenario(scenario) }}</dd>
              <dt>现场负责人</dt>
              <dd>{{ contacts.find(c => c.id === scenario.onsiteId)?.name ?? '活动发起人' }}</dd>
            </div>
            <div>
              <dt>活动时间</dt>
              <dd>
                {{ formatDateTime(form.startsAt) }}
                至
                {{ formatDateTime(form.endsAt) }}
              </dd>
            </div>
            <div>
              <dt>参与人数</dt>
              <dd>{{ form.participantCount }} 人</dd>
            </div>
            <div class="full">
              <dt>场地</dt>
              <dd>{{ selectedVenue?.name || '未选择场地' }}</dd>
            </div>
            <div class="full">
              <dt>设备</dt>
              <dd v-if="selectedEquipment.length" class="confirmation-equipment">
                <span v-for="item in selectedEquipment" :key="item.key">
                  {{ item.name }} × {{ item.selectedQuantity }}
                </span>
              </dd>
              <dd v-else>未选择设备</dd>
            </div>
            <div class="full">
              <dt>活动用途</dt>
              <dd>{{ form.purpose }}</dd>
            </div>
          </dl>
          <div v-if="error" class="alert error">{{ error }}</div>
        </div>
        <footer class="modal-footer">
          <button class="button secondary" :disabled="loading" @click="submitConfirmOpen = false">
            返回修改
          </button>
          <button class="button" :disabled="loading" @click="confirmSubmit">
            {{ loading ? '提交中…' : isChanging ? '确认提交变更' : '确认提交' }}
          </button>
        </footer>
      </article>
    </div>

    <div v-if="templateModalOpen" class="modal-backdrop" @click.self="templateModalOpen = false">
      <article class="modal-card selection-modal">
        <header class="modal-header">
          <h2>选择活动模板</h2>
          <button class="icon-close" aria-label="关闭" @click="templateModalOpen = false">×</button>
        </header>
        <div class="modal-body">
          <div v-if="error" class="alert error">{{ error }}</div>
          <div v-if="templateLoading" class="empty">正在加载模板…</div>
          <div v-else-if="!templates.length" class="empty">
            暂无活动模板。填写当前申请后可点击“保存为模板”。
          </div>
          <div v-else class="template-list">
            <article v-for="template in templates" :key="template.id" class="template-card">
              <div>
                <strong>{{ template.name }}</strong>
                <p>{{ template.description || '无模板说明' }}</p>
                <small>
                  默认 {{ template.participantCount }} 人 · 已使用 {{ template.usageCount }} 次
                </small>
                <div class="template-resources">
                  <span v-for="resource in template.resources" :key="resource.resourceKey" class="tag">
                    {{ resource.resourceName }} × {{ resource.quantity }}
                  </span>
                </div>
              </div>
              <div class="template-actions">
                <button class="button" type="button" @click="applyTemplate(template)">使用模板</button>
                <button
                  class="text-button danger-text"
                  type="button"
                  @click="deactivateTemplate(template.id)"
                >
                  停用
                </button>
              </div>
            </article>
          </div>
        </div>
        <footer class="modal-footer">
          <button class="button secondary" @click="templateModalOpen = false">关闭</button>
        </footer>
      </article>
    </div>

    <div
      v-if="saveTemplateModalOpen"
      class="modal-backdrop"
      @click.self="saveTemplateModalOpen = false"
    >
      <article class="modal-card selection-modal">
        <header class="modal-header">
          <h2>保存为活动模板</h2>
          <button class="icon-close" aria-label="关闭" @click="saveTemplateModalOpen = false">×</button>
        </header>
        <div class="modal-body">
          <div v-if="error" class="alert error">{{ error }}</div>
          <div class="form-grid">
            <div class="field full">
              <label>模板名称</label>
              <input v-model.trim="templateForm.name" placeholder="请输入模板名称" />
            </div>
            <div class="field full">
              <label>模板说明</label>
              <textarea v-model.trim="templateForm.description" placeholder="说明适用场景，选填" />
            </div>
          </div>
          <p class="template-save-hint">
            将保存当前参与人数、场地和设备数量。模板不保存活动时间，也不会复制审批结果或资源占用。
          </p>
        </div>
        <footer class="modal-footer">
          <button class="button secondary" @click="saveTemplateModalOpen = false">取消</button>
          <button class="button" :disabled="templateLoading" @click="saveCurrentAsTemplate">
            {{ templateLoading ? '保存中…' : '保存模板' }}
          </button>
        </footer>
      </article>
    </div>
  </section>
</template>

<style scoped>
.template-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  margin-bottom: 14px;
  padding: 13px 16px;
  border: 1px solid #e0e7ef;
  border-radius: 13px;
  background: #f8fafc;
}

.template-toolbar > div:first-child {
  display: grid;
  gap: 3px;
}

.template-toolbar span {
  color: #728096;
  font-size: 12px;
}

.template-list {
  display: grid;
  gap: 12px;
}

.template-card {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 18px;
  padding: 14px;
  border: 1px solid #e1e7ef;
  border-radius: 12px;
}

.template-card p {
  margin: 5px 0;
  color: #526279;
}

.template-card small {
  color: #778499;
}

.template-resources {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin-top: 10px;
}

.template-actions {
  display: grid;
  gap: 8px;
  min-width: 88px;
}

.danger-text {
  color: #b54747;
}

.template-save-hint {
  margin: 14px 0 0;
  color: #6e7c91;
  font-size: 13px;
  line-height: 1.7;
}

@media (max-width: 680px) {
  .template-toolbar,
  .template-card {
    align-items: stretch;
    flex-direction: column;
  }
}
</style>
