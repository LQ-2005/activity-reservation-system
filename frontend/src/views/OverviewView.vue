<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { RouterLink } from 'vue-router'
import { api } from '../api'
import { currentUser } from '../session'
import type { ApplicationView, ResourceView, TaskView } from '../types'

const resources = ref<ResourceView[]>([])
const activities = ref<ApplicationView[]>([])
const tasks = ref<TaskView[]>([])
const loading = ref(true)
const error = ref('')

const greetName = computed(() => currentUser.value?.name ?? '')
const availableResourceCount = computed(
  () => resources.value.filter((item) => item.availableQuantity > 0).length,
)
const activeActivityCount = computed(
  () => activities.value.filter((item) => ['CONFIRMED', 'IN_PROGRESS'].includes(item.status)).length,
)

const quickActions = computed(() => {
  const roles = currentUser.value?.roles ?? []
  const actions: Array<{ to: string; title: string; text: string }> = []
  if (roles.includes('ACTIVITY_OWNER')) {
    actions.push(
      { to: '/workspace', title: '发起活动申请', text: '选择场地、设备和活动时间' },
      { to: '/workspace', title: '查看我的活动', text: '跟踪审批进度和资源确认' },
      { to: '/planning', title: '智能规划', text: '根据条件查找合适的资源方案' },
    )
  }
  if (roles.includes('ACTIVITY_REVIEWER') || roles.includes('SAFETY_REVIEWER') || roles.includes('VENUE_APPROVER') || roles.includes('EQUIPMENT_ADMIN')) {
    actions.push({ to: '/approvals', title: '处理审批', text: '查看待处理的资源申请' })
  }
  if (roles.includes('EQUIPMENT_ADMIN')) {
    actions.push({ to: '/field', title: '现场执行', text: '查看今天的设备交接任务' })
  }
  if (roles.includes('SYSTEM_ADMIN')) {
    actions.push({ to: '/admin', title: '系统管理', text: '管理资源和运行数据' })
  }
  return actions
})

onMounted(async () => {
  try {
    const [resourceData, activityData, taskData] = await Promise.all([
      api.get<ResourceView[]>('/resources'),
      api.get<ApplicationView[]>('/applications/mine'),
      api.get<TaskView[]>('/approval-tasks/inbox'),
    ])
    resources.value = resourceData
    activities.value = activityData
    tasks.value = taskData
  } catch (exception) {
    error.value = exception instanceof Error ? exception.message : '数据加载失败'
  } finally {
    loading.value = false
  }
})
</script>

<template>
  <section>
    <div class="page-heading">
      <div>
        <h2>你好，{{ greetName }}</h2>
        <p>查看活动进度、审批任务和可用资源。</p>
      </div>
    </div>

    <div v-if="error" class="alert error">{{ error }}</div>

    <div class="grid three" style="margin-bottom: 18px">
      <div class="card stat">
        <span>可用资源</span>
        <strong>{{ loading ? '—' : availableResourceCount }}</strong>
      </div>
      <div class="card stat">
        <span>待办审批</span>
        <strong>{{ loading ? '—' : tasks.length }}</strong>
      </div>
      <div class="card stat">
        <span>已确认活动</span>
        <strong>{{ loading ? '—' : activeActivityCount }}</strong>
      </div>
    </div>

    <h3 style="margin: 24px 0 12px; color: var(--navy)">快捷操作</h3>
    <div class="grid three">
      <RouterLink
        v-for="action in quickActions"
        :key="action.title"
        :to="action.to"
        class="card quick-action-card"
      >
        <div class="card-body">
          <h3>{{ action.title }}</h3>
          <p>{{ action.text }}</p>
        </div>
      </RouterLink>
    </div>
  </section>
</template>
