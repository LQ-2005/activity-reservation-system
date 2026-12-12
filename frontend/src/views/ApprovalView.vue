<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { api, errorMessage } from '../api/client'
import { approvalRoles, approvalStatuses, approvalTypes, labelFor } from '../display'
import type { Activity, Approval, ApprovalDecision, ApprovalStatus } from '../types'
import { useQuery } from '../useQuery'

const role = ref('VENUE_MANAGER')
const status = ref<ApprovalStatus>('PENDING')
const comments = ref<Record<string, string>>({})
const pending = reactive(new Set<string>())
const actionError = ref('')
const message = ref('')
let roleVersion = 0

const tasks = useQuery<Approval[]>()
const activities = useQuery<Activity[]>()
const { data: approvals, loading, error } = tasks
const { loading: loadingActivities, error: activitiesError } = activities
const activityById = computed(() => new Map(activities.data.value?.map((item) => [item.id, item])))

function load() {
  const selectedRole = role.value
  const selectedStatus = status.value
  return tasks.run(() => api.listApprovals(selectedRole, selectedStatus))
}

function loadActivities() {
  return activities.run(api.listActivities)
}

watch(role, () => {
  roleVersion++
  comments.value = {}
  message.value = ''
  actionError.value = ''
}, { flush: 'sync' })

watch([role, status], () => {
  tasks.reset()
  void load()
}, { flush: 'sync' })

async function decide(task: Approval, decision: ApprovalDecision) {
  if (task.status !== 'PENDING' || pending.has(task.id)) return
  const version = roleVersion
  pending.add(task.id)
  message.value = ''
  actionError.value = ''
  try {
    const result = await api.decideApproval(task.id, decision, comments.value[task.id] ?? '')
    if (version === roleVersion) {
      message.value = `审批结果已保存：${labelFor(approvalStatuses, result.task.status)}`
      delete comments.value[task.id]
    }
  } catch (cause) {
    if (version === roleVersion) actionError.value = errorMessage(cause)
  } finally {
    if (role.value === task.assigneeRole) await load()
    pending.delete(task.id)
  }
}

onMounted(() => {
  void load()
  void loadActivities()
})
</script>

<template>
  <section class="page">
    <header class="page-header">
      <h1>审批工作区</h1>
      <button class="secondary" :disabled="loading" @click="load">刷新任务</button>
    </header>

    <div class="card form-grid workspace-filters">
      <label>
        当前审批角色
        <select v-model="role">
          <option v-for="(label, value) in approvalRoles" :key="value" :value="value">{{ label }}</option>
        </select>
      </label>
      <label>
        任务状态
        <select v-model="status">
          <option v-for="(label, value) in approvalStatuses" :key="value" :value="value">{{ label }}</option>
        </select>
      </label>
    </div>

    <div v-if="message" class="message" role="status">{{ message }}</div>
    <div v-if="actionError" class="message error" role="alert">{{ actionError }}</div>
    <p v-if="loadingActivities" role="status">正在读取活动名称和场地…</p>
    <div v-if="activitiesError" class="message error" role="alert">
      活动信息加载失败。{{ activitiesError }}
      <button class="secondary" @click="loadActivities">重试活动信息</button>
    </div>

    <p v-if="loading" role="status">正在加载审批任务…</p>
    <div v-else-if="error" class="message error" role="alert">
      {{ error }}
      <button class="secondary" @click="load">重试任务</button>
    </div>
    <div v-else class="list">
      <article v-for="task in approvals" :key="task.id" class="list-item">
        <header>
          <h3>{{ activityById.get(task.applicationId)?.title ?? `申请 ${task.applicationId}` }}</h3>
          <span class="status">{{ labelFor(approvalStatuses, task.status) }}</span>
        </header>
        <div class="meta">
          <span>{{ labelFor(approvalTypes, task.approvalType) }}审批</span>
          <span>{{ labelFor(approvalRoles, task.assigneeRole) }}</span>
          <span v-if="activityById.has(task.applicationId)">{{ activityById.get(task.applicationId)?.venueId }}</span>
        </div>
        <template v-if="task.status === 'PENDING'">
          <label class="task-comment">
            审批意见（可选）
            <input v-model="comments[task.id]" maxlength="500" :disabled="pending.has(task.id)" />
          </label>
          <div class="actions">
            <button :disabled="pending.has(task.id)" @click="decide(task, 'APPROVED')">批准</button>
            <button class="secondary" :disabled="pending.has(task.id)" @click="decide(task, 'NEEDS_INFO')">要求补充</button>
            <button class="danger" :disabled="pending.has(task.id)" @click="decide(task, 'REJECTED')">驳回</button>
          </div>
        </template>
        <p v-else class="saved-comment">审批意见：{{ task.comment || '未填写' }}</p>
      </article>
      <div v-if="approvals?.length === 0" class="card empty">
        当前角色没有「{{ labelFor(approvalStatuses, status) }}」任务
      </div>
    </div>
  </section>
</template>
