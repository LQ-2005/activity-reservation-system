<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { api } from '../api'
import { changeStatusLabels, formatDateTime } from '../format'
import { describeScenario } from '../scenario'
import { roleLabels } from '../session'
import type {
  ApplicationView,
  ChangeApprovalView,
  ChangeRequestView,
  ResourceView,
  TaskView,
} from '../types'

const tasks = ref<TaskView[]>([])
const changeItems = ref<ChangeApprovalView[]>([])
const resources = ref<ResourceView[]>([])
const reasons = reactive<Record<string, string>>({})
const error = ref('')
const notice = ref('')
const loading = ref(false)
const resourceNames = computed(() =>
  new Map(resources.value.map((resource) => [resource.key, resource.name])),
)

function resourceLabel(resourceKey: string) {
  const name = resourceNames.value.get(resourceKey)
  if (name) return name
  const [type, code] = resourceKey.split(':', 2)
  return type === 'VENUE' ? `场地 ${code}` : `设备 ${code}`
}

function calendarLink(task: TaskView) {
  return {
    path: '/resources',
    query: {
      tab: 'managed',
      resourceKey: task.resourceKey,
      startsAt: task.activityStartsAt,
      endsAt: task.activityEndsAt,
    },
  }
}

async function load() {
  loading.value = true
  error.value = ''
  notice.value = ''
  try {
    const [taskData, resourceData, changeData] = await Promise.all([
      api.get<TaskView[]>('/approval-tasks/inbox'),
      api.get<ResourceView[]>('/resources'),
      api.get<ChangeApprovalView[]>('/change-requests/inbox'),
    ])
    tasks.value = taskData
    resources.value = resourceData
    changeItems.value = changeData
  } catch (exception) {
    error.value = exception instanceof Error ? exception.message : '审批收件箱载入失败'
  } finally {
    loading.value = false
  }
}

function resourceName(resourceKey: string | null, fallback?: string | null) {
  if (!resourceKey) return '无'
  return fallback || resourceNames.value.get(resourceKey) || resourceLabel(resourceKey)
}

function quantityLabel(quantity: number | null) {
  return quantity == null ? '' : ` × ${quantity}`
}

function oldChangeValue(item: ChangeApprovalView) {
  if (item.itemType === 'SAFETY') return `${item.oldResourceName} · ${item.oldQuantity} 人 · ${formatDateTime(item.oldStartsAt)}`
  if (item.itemType === 'TIME') {
    return `${formatDateTime(item.oldStartsAt)} 至 ${formatDateTime(item.oldEndsAt)}`
  }
  if (item.oldQuantity == null && item.oldResourceName == null) return '无'
  return `${resourceName(item.resourceKey, item.oldResourceName)}${quantityLabel(item.oldQuantity)}`
}

function newChangeValue(item: ChangeApprovalView) {
  if (item.itemType === 'SAFETY') return `${item.newResourceName} · ${item.newQuantity} 人 · ${formatDateTime(item.newStartsAt)}`
  if (item.itemType === 'TIME') {
    return `${formatDateTime(item.newStartsAt)} 至 ${formatDateTime(item.newEndsAt)}`
  }
  if (item.newResourceName == null && item.newQuantity == null) return '不再使用'
  return `${resourceName(item.resourceKey, item.newResourceName)}${quantityLabel(item.newQuantity)}`
}

function changeItemTitle(item: ChangeApprovalView) {
  return {
    SAFETY: '变更安全保障复核',
    TIME: '活动时段变更',
    VENUE: '场地变更',
    EQUIPMENT: '设备变更',
  }[item.itemType]
}

async function decide(task: TaskView, decision: 'APPROVE' | 'REJECT' | 'NEEDS_CHANGE') {
  error.value = ''
  notice.value = ''
  const reason = reasons[task.id]?.trim() || (decision === 'APPROVE' ? '符合使用规则' : '')
  try {
    const result = await api.post<ApplicationView>(`/approval-tasks/${task.id}/decision`, { decision, reason })
    notice.value = `已处理 ${resourceLabel(task.resourceKey)}，活动当前状态为 ${result.status}。`
    await load()
  } catch (exception) {
    error.value = exception instanceof Error ? exception.message : '审批失败'
  }
}

async function decideChange(
  item: ChangeApprovalView,
  decision: 'APPROVE' | 'REJECT' | 'NEEDS_CHANGE',
) {
  error.value = ''
  notice.value = ''
  const reason = reasons[item.itemId]?.trim() || (decision === 'APPROVE' ? '符合使用规则' : '')
  try {
    const result = await api.post<ChangeRequestView>(
      `/change-requests/items/${item.itemId}/decision`,
      { decision, reason },
    )
    notice.value = `已处理 ${changeItemTitle(item)}，${changeStatusLabels[result.status]}。`
    await load()
  } catch (exception) {
    error.value = exception instanceof Error ? exception.message : '变更审批失败'
  }
}

onMounted(load)
</script>

<template>
  <section>
    <div v-if="error" class="alert error">{{ error }}</div>
    <div v-if="notice" class="alert success">{{ notice }}</div>
    <div v-if="!tasks.length && !changeItems.length && !loading" class="empty">
      当前没有待审批任务。
    </div>

    <div class="list">
      <article v-for="task in tasks" :key="task.id" class="card">
        <div class="card-body">
          <div class="list-row" style="padding: 0; border: 0">
            <div>
              <h3>{{ task.applicationTitle }}</h3>
              <div class="approval-meta">
                <span>活动时间</span>
                <strong>
                  {{ formatDateTime(task.activityStartsAt) }}
                  至
                  {{ formatDateTime(task.activityEndsAt) }}
                </strong>
                <span>发起人</span>
                <strong>{{ task.ownerName }}</strong>
                <span>活动场景</span><strong>{{ describeScenario(task.scenario) }} · {{ task.participantCount }} 人</strong>
                <span>主办组织</span><strong>{{ task.organizingUnit }}</strong>
                <span>活动用途</span><strong>{{ task.purpose }}</strong>
                <span>审批依据</span><strong>{{ task.basis }}</strong>
                <span>审批资源</span>
                <strong>{{ resourceLabel(task.resourceKey) }}</strong>
                <span>时段状态</span>
                <strong>
                  <span class="status" :class="task.availabilityOk ? 'APPROVED' : 'REJECTED'">
                    {{ task.availabilityMessage }}
                  </span>
                  <RouterLink v-if="task.requiredRole === 'VENUE_APPROVER' || task.requiredRole === 'EQUIPMENT_ADMIN'" class="calendar-link" :to="calendarLink(task)">
                    查看日程
                  </RouterLink>
                </strong>
              </div>
            </div>
            <span class="tag">{{ roleLabels[task.requiredRole] }}</span>
          </div>
          <div class="field" style="margin-top: 16px">
            <label>审批意见</label>
            <textarea v-model="reasons[task.id]" placeholder="批准可选填；驳回或要求补正时必须填写原因" />
          </div>
          <div class="actions" style="margin-top: 14px">
            <button class="button success" @click="decide(task, 'APPROVE')">批准</button>
            <button class="button secondary" @click="decide(task, 'NEEDS_CHANGE')">要求补正</button>
            <button class="button danger" @click="decide(task, 'REJECT')">驳回</button>
          </div>
        </div>
      </article>
    </div>

    <template v-if="changeItems.length">
      <h3 class="inbox-section-title">活动变更审批</h3>
      <div class="list">
        <article v-for="item in changeItems" :key="item.itemId" class="card">
          <div class="card-body">
            <div class="list-row" style="padding: 0; border: 0">
              <div>
                <h3>{{ item.applicationTitle }} · {{ changeItemTitle(item) }}</h3>
                <div class="approval-meta">
                  <span>发起人</span>
                  <strong>{{ item.ownerName }}</strong>
                  <span>提交时间</span>
                  <strong>{{ formatDateTime(item.requestedAt) }}</strong>
                  <span>变更内容</span>
                  <strong>{{ oldChangeValue(item) }} → {{ newChangeValue(item) }}</strong>
                  <span>时段状态</span>
                  <strong>
                    <span class="status" :class="item.availabilityOk ? 'APPROVED' : 'REJECTED'">
                      {{ item.availabilityMessage }}
                    </span>
                  </strong>
                </div>
              </div>
              <span class="tag">{{ roleLabels[item.requiredRole] }}</span>
            </div>
            <div class="field" style="margin-top: 16px">
              <label>审批意见</label>
              <textarea
                v-model="reasons[item.itemId]"
                placeholder="批准可选填；驳回或要求补正时必须填写原因"
              />
            </div>
            <div class="actions" style="margin-top: 14px">
              <button class="button success" @click="decideChange(item, 'APPROVE')">批准</button>
              <button class="button secondary" @click="decideChange(item, 'NEEDS_CHANGE')">
                要求补正
              </button>
              <button class="button danger" @click="decideChange(item, 'REJECT')">驳回</button>
            </div>
          </div>
        </article>
      </div>
    </template>
  </section>
</template>

<style scoped>
.inbox-section-title {
  margin: 28px 0 12px;
  color: var(--navy);
}
</style>
