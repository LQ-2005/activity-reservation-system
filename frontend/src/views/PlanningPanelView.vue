<script setup lang="ts">
import { computed, nextTick, onMounted, reactive, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { api } from '../api'
import type {
  AgentCandidate,
  AgentPlanResponse,
  AgentSelectionResponse,
  CandidateResponse,
  ResourceView,
} from '../types'

const router = useRouter()
const venues = ref<ResourceView[]>([])
const equipment = ref<ResourceView[]>([])
const quantities = reactive<Record<string, number>>({})
const result = ref<CandidateResponse | null>(null)
const planningMode = ref<'form' | 'agent'>('form')
const agentInput = ref('')
const agentSessionId = ref<string | null>(null)
const agentResult = ref<AgentPlanResponse | null>(null)
const agentLoading = ref(false)
const agentMessageList = ref<HTMLElement | null>(null)
const agentMessages = ref<AgentChatMessage[]>([
  {
    id: 'agent-welcome',
    role: 'assistant',
    content: '告诉我活动的时间、人数和场地或设备需求，后续可以直接回复修改。',
  },
])
const error = ref('')
const loading = ref(false)
const venueModalOpen = ref(false)
const equipmentModalOpen = ref(false)
const venueDraft = ref('')
const venueSearch = ref('')
const equipmentDraft = ref<Record<string, number>>({})
const equipmentSearch = ref('')

interface AgentChatMessage {
  id: string
  role: 'user' | 'assistant'
  content: string
}

const tomorrow = new Date()
tomorrow.setDate(tomorrow.getDate() + 1)
const date = tomorrow.toISOString().slice(0, 10)
const form = reactive({
  date,
  startsAt: '14:00',
  endsAt: '16:00',
  participants: 40,
  venueCode: '',
})

const selectedVenue = computed(() =>
  venues.value.find((item) => item.code === form.venueCode),
)

const selectedEquipment = computed(() =>
  equipment.value
    .filter((item) => (quantities[item.code] ?? 0) > 0)
    .map((item) => ({ ...item, selectedQuantity: quantities[item.code] ?? 0 })),
)

const agentPlanRows = computed(() => {
  const conditions = agentResult.value?.conditions
  const startsAt = conditions?.startsAt?.slice(0, 5) ?? ''
  const endsAt = conditions?.endsAt?.slice(0, 5) ?? ''
  const time = startsAt && endsAt ? `${startsAt}–${endsAt}` : '待补充'
  const participants =
    conditions?.participants && conditions.participants > 0
      ? `${conditions.participants} 人`
      : '待补充'
  const venueCode = conditions?.preferredVenueCode ?? ''
  const venueName = venues.value.find((item) => item.code === venueCode)?.name
  const venueText = venueCode ? venueName || venueCode : conditions ? '不限' : '未指定'
  const equipmentText = conditions?.equipment.length
    ? conditions.equipment
        .map((requirement) => {
          const name =
            equipment.value.find((item) => item.code === requirement.code)?.name ??
            requirement.code
          return `${name} × ${requirement.quantity}`
        })
        .join('、')
    : conditions
      ? '无'
      : '未指定'
  return [
    {
      label: '日期',
      value: conditions?.date ?? '待补充',
      pending: !conditions?.date,
    },
    {
      label: '时间',
      value: time,
      pending: !startsAt || !endsAt,
    },
    {
      label: '人数',
      value: participants,
      pending: !conditions?.participants || conditions.participants <= 0,
    },
    { label: '场地', value: venueText, pending: false },
    { label: '设备', value: equipmentText, pending: false },
  ]
})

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

async function loadEquipment() {
  try {
    const resources = await api.get<ResourceView[]>('/resources')
    venues.value = resources.filter((item) => item.type === 'VENUE')
    equipment.value = resources.filter((item) => item.type === 'EQUIPMENT')
    for (const item of equipment.value) quantities[item.code] ??= 0
  } catch (exception) {
    error.value = exception instanceof Error ? exception.message : '设备目录载入失败'
  }
}

async function refreshResourcesForTime() {
  if (!form.date || !form.startsAt || !form.endsAt) return
  const startsAt = `${form.date}T${form.startsAt}`
  const endsAt = `${form.date}T${form.endsAt}`
  if (new Date(endsAt).getTime() <= new Date(startsAt).getTime()) return
  const query = new URLSearchParams({ startsAt, endsAt })
  const resources = await api.get<ResourceView[]>(`/resources?${query.toString()}`)
  venues.value = resources.filter((item) => item.type === 'VENUE')
  equipment.value = resources.filter((item) => item.type === 'EQUIPMENT')
}

async function openVenueModal() {
  error.value = ''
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
  form.venueCode = venueDraft.value
  venueModalOpen.value = false
}

function clearVenue() {
  form.venueCode = ''
}

async function openEquipmentModal() {
  error.value = ''
  try {
    await refreshResourcesForTime()
    equipmentDraft.value = Object.fromEntries(
      equipment.value.map((item) => [item.code, quantities[item.code] ?? 0]),
    )
    equipmentSearch.value = ''
    equipmentModalOpen.value = true
  } catch (exception) {
    error.value = exception instanceof Error ? exception.message : '设备状态加载失败'
  }
}

function toggleEquipment(code: string, checked: boolean) {
  equipmentDraft.value[code] = checked
    ? Math.max(1, Number(equipmentDraft.value[code] ?? 0))
    : 0
}

function applyEquipment() {
  for (const item of equipment.value) {
    quantities[item.code] = Math.max(
      0,
      Number(equipmentDraft.value[item.code] ?? 0),
    )
  }
  equipmentModalOpen.value = false
}

function removeEquipment(code: string) {
  quantities[code] = 0
}

async function findCandidates() {
  error.value = ''
  result.value = null
  loading.value = true
  try {
    const params = new URLSearchParams({
      date: form.date,
      startsAt: form.startsAt,
      endsAt: form.endsAt,
      participants: String(form.participants),
    })
    for (const item of selectedEquipment.value) {
      params.append('equipment', `${item.code}:${item.selectedQuantity}`)
    }
    if (form.venueCode) params.set('venueCode', form.venueCode)
    result.value = await api.get<CandidateResponse>(`/planning/candidates?${params.toString()}`)
  } catch (exception) {
    error.value = exception instanceof Error ? exception.message : '候选生成失败'
  } finally {
    loading.value = false
  }
}

function useCandidate(candidate: CandidateResponse['candidates'][number]) {
  const selectedEquipment = candidate.equipment
    .filter((item) => item.requested > 0)
    .map((item) => `${item.code}:${item.requested}`)
    .join(',')
  router.push({
    name: 'activity-new',
    query: {
      venueCode: candidate.venueCode,
      date: form.date,
      startsAt: form.startsAt,
      endsAt: form.endsAt,
      participants: String(form.participants),
      equipment: selectedEquipment,
    },
  })
}

async function scrollAgentToBottom() {
  await nextTick()
  if (agentMessageList.value) {
    agentMessageList.value.scrollTop = agentMessageList.value.scrollHeight
  }
}

function resetAgentConversation() {
  agentSessionId.value = null
  agentResult.value = null
  agentInput.value = ''
  error.value = ''
  agentMessages.value = [
    {
      id: `agent-${Date.now()}`,
      role: 'assistant',
      content: '告诉我活动的时间、人数和场地或设备需求，后续可以直接回复修改。',
    },
  ]
}

async function sendAgentMessage() {
  const message = agentInput.value.trim()
  if (!message || agentLoading.value) return
  error.value = ''
  agentInput.value = ''
  agentMessages.value.push({
    id: `user-${Date.now()}-${Math.random().toString(36).slice(2, 7)}`,
    role: 'user',
    content: message,
  })
  await scrollAgentToBottom()
  agentLoading.value = true
  try {
    agentResult.value = await api.post<AgentPlanResponse>('/agent/plan', {
      sessionId: agentSessionId.value ?? undefined,
      message,
    })
    agentSessionId.value = agentResult.value.sessionId
    agentMessages.value.push({
      id: `assistant-${Date.now()}-${Math.random().toString(36).slice(2, 7)}`,
      role: 'assistant',
      content:
        agentResult.value.reply?.trim() ||
        (agentResult.value.complete
          ? '当前规划已更新。'
          : '请继续补充活动信息。'),
    })
  } catch (exception) {
    error.value = exception instanceof Error ? exception.message : '智能规划失败'
  } finally {
    agentLoading.value = false
    await scrollAgentToBottom()
  }
}

async function useAgentCandidate(candidate: AgentCandidate) {
  if (!agentResult.value) return
  error.value = ''
  agentLoading.value = true
  try {
    const selected = await api.post<AgentSelectionResponse>(
      `/agent/sessions/${agentResult.value.sessionId}/candidates/${candidate.snapshotId}/select`,
    )
    const conditions = selected.conditions
    const selectedEquipment = conditions.equipment
      .map((item) => `${item.code}:${item.quantity}`)
      .join(',')
    await router.push({
      name: 'activity-new',
      query: {
        venueCode: selected.candidate.venueCode,
        date: conditions.date ?? '',
        startsAt: conditions.startsAt?.slice(0, 5) ?? '',
        endsAt: conditions.endsAt?.slice(0, 5) ?? '',
        participants: String(conditions.participants ?? ''),
        equipment: selectedEquipment,
      },
    })
  } catch (exception) {
    error.value = exception instanceof Error ? exception.message : '候选方案采用失败'
  } finally {
    agentLoading.value = false
  }
}

onMounted(loadEquipment)

watch(
  () => [form.date, form.startsAt, form.endsAt],
  async () => {
    try {
      await refreshResourcesForTime()
    } catch {
      // Keep the last loaded resource snapshot until the next explicit query.
    }
  },
)
</script>

<template>
  <section>
    <div class="planning-tabs">
      <button :class="{ active: planningMode === 'form' }" @click="planningMode = 'form'">
        条件规划
      </button>
      <button :class="{ active: planningMode === 'agent' }" @click="planningMode = 'agent'">
        自然语言规划
      </button>
    </div>

    <div v-if="error" class="alert error">{{ error }}</div>

    <template v-if="planningMode === 'form'">
    <div class="card">
      <div class="card-body">
        <div class="form-grid">
          <div class="field">
            <label>日期</label>
            <input v-model="form.date" type="date" />
          </div>
          <div class="field">
            <label>参与人数</label>
            <input v-model.number="form.participants" type="number" min="1" />
          </div>
          <div class="field">
            <label>开始时间</label>
            <input v-model="form.startsAt" type="time" />
          </div>
          <div class="field">
            <label>结束时间</label>
            <input v-model="form.endsAt" type="time" />
          </div>
        </div>
      </div>
    </div>

    <div class="card equipment-section">
      <div class="section-header">
        <h3>原场地（可选）</h3>
        <button class="select-trigger compact" type="button" @click="openVenueModal">
          {{ selectedVenue ? '更换原场地' : '选择原场地' }}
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
            {{ selectedVenue.availableQuantity > 0 ? '当前可用' : '当前不可用，将推荐替代场地' }}
          </span>
          <button class="remove-link" type="button" @click="clearVenue">移除</button>
        </div>
      </div>
    </div>

    <div class="card equipment-section">
      <div class="section-header">
        <h3>设备</h3>
        <button
          class="add-icon"
          type="button"
          aria-label="添加设备"
          title="添加设备"
          @click="openEquipmentModal"
        >
          +
        </button>
      </div>
      <div v-if="selectedEquipment.length" class="selected-resource-list">
        <div
          v-for="item in selectedEquipment"
          :key="item.key"
          class="selected-resource-row"
        >
          <div>
            <strong>{{ item.name }}</strong>
            <small>{{ item.availabilityMessage }}</small>
          </div>
          <input
            v-model.number="quantities[item.code]"
            class="quantity"
            type="number"
            min="1"
          />
          <button class="remove-link" type="button" @click="removeEquipment(item.code)">
            移除
          </button>
        </div>
      </div>
    </div>

    <div class="form-actions">
      <button class="button" :disabled="loading" @click="findCandidates">
        {{ loading ? '正在查询…' : '查找可用方案' }}
      </button>
    </div>

    <div v-if="venueModalOpen" class="modal-backdrop" @click.self="venueModalOpen = false">
      <article class="modal-card selection-modal">
        <header class="modal-header">
          <h2>选择原场地</h2>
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
            <input v-model="venueDraft" type="radio" :value="venue.code" />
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
          <button class="button" :disabled="!venueDraft" @click="applyVenue">确定</button>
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

    <div v-if="result" style="margin-top: 20px">
      <div class="alert info">{{ result.readOnlyNotice }}</div>
      <div v-if="result.candidates.length" class="grid three">
        <article v-for="candidate in result.candidates" :key="candidate.venueKey" class="card">
          <div class="card-body">
            <div class="list-row" style="padding: 0; border: 0">
              <div>
                <h3>{{ candidate.venueName }}</h3>
                <p>{{ candidate.capacity }} 人 · {{ candidate.venueCode }}</p>
              </div>
              <span class="status" :class="candidate.equipmentFeasible ? 'CONFIRMED' : 'CONFLICT_PENDING'">
                {{ candidate.equipmentFeasible ? '可组合' : '设备不足' }}
              </span>
            </div>
            <div class="list" style="margin-top: 14px">
              <div v-for="item in candidate.equipment" :key="item.code" class="list-row">
                <span>{{ item.name }}</span>
                <span class="mono">{{ item.requested }} / {{ item.available }}</span>
              </div>
            </div>
            <p>{{ candidate.explanation }}</p>
            <div class="actions" style="margin-top: 14px">
              <button
                class="button"
                :disabled="!candidate.equipmentFeasible"
                @click="useCandidate(candidate)"
              >
                用此方案创建申请
              </button>
              <span class="tag">{{ candidate.doorAccess ? '可进入' : '无进入权限' }}</span>
            </div>
          </div>
        </article>
      </div>
      <div v-else class="empty">没有同时满足人数、时间和资源库存的候选。</div>
    </div>
    </template>

    <template v-else>
      <div class="agent-workspace">
        <section class="card agent-chat">
          <header class="agent-chat-header">
            <strong>活动规划对话</strong>
            <button
              v-if="agentMessages.length > 1 || agentResult"
              class="agent-reset"
              type="button"
              @click="resetAgentConversation"
            >
              新对话
            </button>
          </header>
          <div ref="agentMessageList" class="agent-message-list">
            <div
              v-for="message in agentMessages"
              :key="message.id"
              class="agent-message"
              :class="message.role"
            >
              <div class="agent-bubble">{{ message.content }}</div>
            </div>
            <div v-if="agentLoading" class="agent-message assistant">
              <div class="agent-bubble agent-typing">正在调整方案…</div>
            </div>
          </div>
          <form class="agent-composer" @submit.prevent="sendAgentMessage">
            <textarea
              v-model="agentInput"
              rows="2"
              placeholder="输入或继续修改，例如：把时间改到下午3点，人数改成40人"
              @keydown.enter.exact.prevent="sendAgentMessage"
            />
            <button
              class="button agent-send"
              type="submit"
              :disabled="agentLoading || !agentInput.trim()"
            >
              发送
            </button>
          </form>
        </section>

        <aside class="agent-plan-panel">
          <section class="card agent-plan-card">
            <header class="agent-panel-heading">
              <h3>当前规划</h3>
              <span v-if="agentResult" class="tag">实时更新</span>
            </header>
            <dl class="agent-plan-list">
              <div
                v-for="row in agentPlanRows"
                :key="row.label"
                :class="{ pending: row.pending }"
              >
                <dt>{{ row.label }}</dt>
                <dd>{{ row.value }}</dd>
              </div>
            </dl>
          </section>

          <section class="card agent-candidates-card">
            <header class="agent-panel-heading">
              <h3>推荐方案</h3>
              <span
                v-if="agentResult?.candidates.length"
                class="tag"
              >
                {{ agentResult.candidates.length }} 个
              </span>
            </header>
            <div
              v-if="agentResult?.candidates.length"
              class="agent-candidate-list"
            >
              <article
                v-for="candidate in agentResult.candidates"
                :key="candidate.snapshotId"
                class="agent-candidate"
              >
                <div class="agent-candidate-top">
                  <div>
                    <strong>{{ candidate.venueName }}</strong>
                    <small>{{ candidate.venueCode }} · {{ candidate.capacity }} 人</small>
                  </div>
                  <span
                    class="status"
                    :class="candidate.eligible ? 'CONFIRMED' : 'CONFLICT_PENDING'"
                  >
                    {{ candidate.eligible ? '可组合' : '设备不足' }}
                  </span>
                </div>
                <div
                  v-if="candidate.equipment.length"
                  class="agent-candidate-equipment"
                >
                  <div
                    v-for="item in candidate.equipment"
                    :key="item.code"
                  >
                    <span>{{ item.name }}</span>
                    <span class="mono">{{ item.requested }} / {{ item.available }}</span>
                  </div>
                </div>
                <p>{{ candidate.explanation }}</p>
                <button
                  class="button"
                  :disabled="!candidate.eligible || agentLoading"
                  @click="useAgentCandidate(candidate)"
                >
                  填入申请
                </button>
              </article>
            </div>
            <div
              v-else-if="agentResult?.notice"
              class="agent-plan-empty"
            >
              {{ agentResult.notice }}
            </div>
            <div
              v-else-if="agentResult && !agentResult.complete"
              class="agent-plan-empty"
            >
              继续在对话中补充缺失信息。
            </div>
            <div
              v-else-if="agentResult"
              class="agent-plan-empty"
            >
              当前条件下没有可用方案。
            </div>
            <div
              v-else
              class="agent-plan-empty"
            >
              发送消息后，这里会实时显示可用方案。
            </div>
          </section>
        </aside>
      </div>
    </template>
  </section>
</template>

<style scoped>
.planning-tabs {
  display: flex;
  gap: 6px;
  width: fit-content;
  margin-bottom: 16px;
  padding: 5px;
  border-radius: 12px;
  background: #edf1f7;
}

.planning-tabs button {
  padding: 9px 16px;
  border: 0;
  border-radius: 9px;
  color: #66758a;
  background: transparent;
  font: inherit;
  font-weight: 650;
  cursor: pointer;
}

.planning-tabs button.active {
  color: #1f3655;
  background: white;
  box-shadow: 0 3px 12px rgba(21, 45, 78, 0.09);
}

.agent-workspace {
  display: grid;
  grid-template-columns: minmax(0, 1.12fr) minmax(330px, 0.88fr);
  gap: 18px;
  align-items: start;
}

.agent-chat {
  display: flex;
  min-height: 580px;
  flex-direction: column;
  overflow: hidden;
}

.agent-chat-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 15px 18px;
  border-bottom: 1px solid var(--line);
  background: white;
}

.agent-chat-header strong {
  color: var(--navy);
  font-size: 15px;
}

.agent-reset {
  padding: 4px 2px;
  border: 0;
  color: var(--blue);
  background: transparent;
  font-size: 13px;
  font-weight: 650;
}

.agent-message-list {
  display: flex;
  height: 472px;
  flex-direction: column;
  gap: 14px;
  overflow-y: auto;
  padding: 20px;
  background: #f8fafc;
}

.agent-message {
  display: flex;
  justify-content: flex-start;
}

.agent-message.user {
  justify-content: flex-end;
}

.agent-bubble {
  max-width: 82%;
  padding: 11px 14px;
  border: 1px solid var(--line);
  border-radius: 14px 14px 14px 4px;
  color: #24364d;
  background: white;
  box-shadow: 0 4px 14px rgba(20, 42, 68, 0.04);
  font-size: 14px;
  line-height: 1.65;
  white-space: pre-wrap;
}

.agent-message.user .agent-bubble {
  border-color: transparent;
  border-radius: 14px 14px 4px 14px;
  color: white;
  background: linear-gradient(135deg, var(--navy-2), var(--blue));
}

.agent-typing {
  color: var(--muted);
}

.agent-composer {
  display: flex;
  align-items: flex-end;
  gap: 10px;
  padding: 14px 16px;
  border-top: 1px solid var(--line);
  background: white;
}

.agent-composer textarea {
  min-height: 48px;
  max-height: 130px;
  flex: 1;
  resize: vertical;
  padding: 11px 12px;
  border: 1px solid var(--line);
  border-radius: 10px;
  outline: none;
  color: var(--navy);
  background: var(--soft);
  line-height: 1.5;
}

.agent-composer textarea:focus {
  border-color: var(--blue);
  box-shadow: 0 0 0 3px rgba(45, 108, 223, 0.11);
}

.agent-send {
  min-width: 72px;
  padding: 11px 16px;
}

.agent-plan-panel {
  position: sticky;
  top: 88px;
  display: grid;
  gap: 16px;
}

.agent-plan-card,
.agent-candidates-card {
  padding: 18px;
}

.agent-panel-heading {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  margin-bottom: 14px;
}

.agent-panel-heading h3 {
  margin: 0;
  color: var(--navy);
  font-size: 15px;
}

.agent-plan-list {
  display: grid;
  margin: 0;
}

.agent-plan-list > div {
  display: grid;
  grid-template-columns: 64px minmax(0, 1fr);
  gap: 10px;
  padding: 10px 0;
  border-bottom: 1px solid var(--line);
  font-size: 14px;
}

.agent-plan-list > div:last-child {
  border-bottom: 0;
  padding-bottom: 0;
}

.agent-plan-list dt {
  color: var(--muted);
}

.agent-plan-list dd {
  margin: 0;
  color: var(--navy);
  font-weight: 650;
  text-align: right;
  overflow-wrap: anywhere;
}

.agent-plan-list .pending dd {
  color: #98a4b2;
  font-weight: 500;
}

.agent-candidate-list {
  display: grid;
  gap: 12px;
}

.agent-candidate {
  padding: 14px;
  border: 1px solid var(--line);
  border-radius: 12px;
  background: var(--soft);
}

.agent-candidate-top {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 10px;
}

.agent-candidate-top strong {
  display: block;
  color: var(--navy);
  font-size: 14px;
}

.agent-candidate-top small {
  color: var(--muted);
  font-size: 12px;
}

.agent-candidate-equipment {
  display: grid;
  gap: 6px;
  margin: 11px 0;
  padding: 9px 10px;
  border: 1px solid var(--line);
  border-radius: 8px;
  background: white;
  font-size: 12px;
}

.agent-candidate-equipment > div {
  display: flex;
  justify-content: space-between;
  gap: 8px;
}

.agent-candidate p {
  margin: 10px 0;
  color: var(--muted);
  font-size: 13px;
  line-height: 1.55;
}

.agent-candidate .button {
  width: 100%;
}

.agent-plan-empty {
  padding: 28px 12px;
  border: 1px dashed var(--line);
  border-radius: 12px;
  color: var(--muted);
  font-size: 13px;
  line-height: 1.65;
  text-align: center;
}

@media (max-width: 1080px) {
  .agent-workspace {
    grid-template-columns: 1fr;
  }

  .agent-plan-panel {
    position: static;
  }

  .agent-message-list {
    height: 380px;
  }
}
</style>
