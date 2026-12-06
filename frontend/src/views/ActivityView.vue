<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { api, errorMessage } from '../api/client'
import {
  activityStatuses, approvalRoles, approvalStatuses, approvalTypes, commitmentStatuses,
  formatTime, labelFor, openScopes, riskLevels,
} from '../display'
import { useQuery } from '../useQuery'
import type {
  Activity,
  ActivityType,
  Approval,
  Commitment,
  CreateActivityPayload,
  OpenScope,
  Resource,
  RiskLevel,
} from '../types'

function toLocalInput(date: Date) {
  const offset = date.getTimezoneOffset()
  return new Date(date.getTime() - offset * 60_000).toISOString().slice(0, 16)
}

const defaultStart = new Date()
defaultStart.setDate(defaultStart.getDate() + 3)
defaultStart.setHours(18, 0, 0, 0)
const defaultEnd = new Date(defaultStart)
defaultEnd.setHours(20, 0, 0, 0)

const form = reactive({
  title: '校园技术讲座',
  activityType: 'LECTURE' as ActivityType,
  organizerRef: 'club-demo',
  participantCount: 60,
  openScope: 'CAMPUS' as OpenScope,
  riskLevel: 'MEDIUM' as RiskLevel,
  venueId: 'V-A201',
  requiresEquipment: true,
  startAt: toLocalInput(defaultStart),
  endAt: toLocalInput(defaultEnd),
})

const route = useRoute()
const router = useRouter()
const selectedId = computed(() => typeof route.query.activity === 'string' ? route.query.activity : '')
const search = ref('')
const statusFilter = ref('')
const message = ref('')
const error = ref('')
const busy = ref(false)
const pending = reactive(new Set<string>())

const activityList = useQuery<Activity[]>()
const resourceList = useQuery<Resource[]>()
const activityDetail = useQuery<Activity>()
const approvalList = useQuery<Approval[]>()
const commitmentDetail = useQuery<Commitment>()
const { data: activities, loading: listLoading, error: listError } = activityList
const { data: resources, loading: resourcesLoading, error: resourcesError } = resourceList
const { data: detail, loading: detailLoading, error: detailError } = activityDetail
const { data: approvals, loading: approvalsLoading, error: approvalsError } = approvalList
const { data: commitment, loading: commitmentLoading, error: commitmentError } = commitmentDetail

const venues = computed(() => resources.value?.filter((item) => item.resourceType === 'VENUE') ?? [])
const filteredActivities = computed(() => {
  const name = search.value.trim().toLocaleLowerCase()
  return activities.value?.filter((item) =>
    item.title.toLocaleLowerCase().includes(name) &&
    (!statusFilter.value || item.status === statusFilter.value),
  ) ?? []
})

function venueName(id: string) {
  const venue = venues.value.find((item) => item.id === id)
  return venue ? `${venue.name}（${id}）` : id
}

function selectActivity(id?: string) {
  void router.replace({ query: { ...route.query, activity: id } })
}

function loadActivities() {
  return activityList.run(api.listActivities)
}

function loadResources() {
  return resourceList.run(api.listResources)
}

function loadDetail() {
  const id = selectedId.value
  return activityDetail.run(() => api.getActivity(id))
}

function loadApprovals() {
  const id = selectedId.value
  return approvalList.run(async () => {
    const rows = await Promise.all(Object.keys(approvalRoles).map((role) => api.listApprovals(role)))
    return rows.flat().filter((task) => task.applicationId === id)
  })
}

function loadCommitment() {
  const id = selectedId.value
  return commitmentDetail.run(() => api.getCommitment(id))
}

function refreshDetail() {
  void loadDetail()
  void loadApprovals()
  if (detail.value?.status === 'CONFIRMED') void loadCommitment()
}

watch(selectedId, (id) => {
  activityDetail.reset()
  approvalList.reset()
  commitmentDetail.reset()
  if (id) refreshDetail()
}, { immediate: true, flush: 'sync' })

watch(() => detail.value?.status, (status) => {
  if (status === 'CONFIRMED') void loadCommitment()
  else commitmentDetail.reset()
})

function load() {
  void loadActivities()
  void loadResources()
  if (selectedId.value) refreshDetail()
}

async function createActivity() {
  if (busy.value) return
  error.value = ''
  message.value = ''
  busy.value = true
  try {
    const payload: CreateActivityPayload = {
      ...form,
      startAt: new Date(form.startAt).toISOString(),
      endAt: new Date(form.endAt).toISOString(),
    }
    const activity = await api.createActivity(payload)
    message.value = `已创建申请 ${activity.id.slice(0, 8)}`
    await loadActivities()
  } catch (cause) {
    error.value = errorMessage(cause)
  } finally {
    busy.value = false
  }
}

async function changeActivity(activity: Activity, action: 'submit' | 'confirm') {
  if (pending.has(activity.id)) return
  pending.add(activity.id)
  error.value = ''
  message.value = ''
  try {
    if (action === 'submit') {
      await api.submitActivity(activity.id)
      message.value = '申请已提交'
    } else {
      const result = await api.confirmActivity(activity.id)
      message.value = `资源已确认，承诺编号 ${result.id}`
    }
  } catch (cause) {
    message.value = ''
    error.value = errorMessage(cause)
  } finally {
    if (selectedId.value === activity.id) refreshDetail()
    await loadActivities()
    pending.delete(activity.id)
  }
}

onMounted(() => {
  void loadActivities()
  void loadResources()
})
</script>

<template>
  <section class="page">
    <header class="page-header">
      <div>
        <h1>活动工作台</h1>
        <p class="muted">创建申请、提交审批，并在全部审批通过后形成整单资源承诺。</p>
      </div>
      <button class="secondary" :disabled="listLoading || resourcesLoading" @click="load">刷新数据</button>
    </header>

    <div v-if="message" class="message" role="status">{{ message }}</div>
    <div v-if="error" class="message error" role="alert">{{ error }}</div>

    <div class="grid-two">
      <form class="card form-grid" @submit.prevent="createActivity">
        <div class="span-2">
          <h2>新建活动申请</h2>
        </div>
        <label class="span-2">
          活动名称
          <input v-model="form.title" required maxlength="120" />
        </label>
        <label>
          活动类型
          <select v-model="form.activityType">
            <option value="CLUB_RECRUITMENT">社团招新</option>
            <option value="LECTURE">技术讲座</option>
            <option value="PERFORMANCE">演出或比赛</option>
          </select>
        </label>
        <label>
          组织者编号
          <input v-model="form.organizerRef" required />
        </label>
        <label>
          场地
          <select v-model="form.venueId" required>
            <option value="" disabled>请选择场地</option>
            <option
              v-for="resource in venues"
              :key="resource.id"
              :value="resource.id"
            >
              {{ resource.name }} · {{ resource.capacity }} 人
            </option>
          </select>
        </label>
        <label>
          参与人数
          <input v-model.number="form.participantCount" type="number" min="1" />
        </label>
        <label>
          开放范围
          <select v-model="form.openScope">
            <option v-for="(label, value) in openScopes" :key="value" :value="value">{{ label }}</option>
          </select>
        </label>
        <label>
          风险等级
          <select v-model="form.riskLevel">
            <option v-for="(label, value) in riskLevels" :key="value" :value="value">{{ label }}</option>
          </select>
        </label>
        <label>
          开始时间
          <input v-model="form.startAt" type="datetime-local" required />
        </label>
        <label>
          结束时间
          <input v-model="form.endAt" type="datetime-local" required />
        </label>
        <label class="span-2">
          <span>
            <input v-model="form.requiresEquipment" type="checkbox" style="width: auto" />
            需要投影、音响等设备
          </span>
        </label>
        <div class="actions span-2">
          <span v-if="resourcesLoading" role="status">正在加载场地…</span>
          <div v-else-if="resourcesError" class="message error" role="alert">
            场地加载失败。{{ resourcesError }}
            <button type="button" class="secondary" @click="loadResources">重试场地</button>
          </div>
          <span v-else-if="venues.length === 0">没有可选场地</span>
          <button :disabled="busy || resourcesLoading || !venues.some((venue) => venue.id === form.venueId)" type="submit">
            {{ busy ? '正在创建…' : '创建申请' }}
          </button>
        </div>
      </form>

      <div>
        <div class="card form-grid workspace-filters">
          <label>
            搜索活动名称
            <input v-model="search" type="search" />
          </label>
          <label>
            活动状态
            <select v-model="statusFilter">
              <option value="">全部状态</option>
              <option v-for="(label, value) in activityStatuses" :key="value" :value="value">{{ label }}</option>
            </select>
          </label>
        </div>
        <p v-if="listLoading" role="status">正在加载活动…</p>
        <div v-else-if="listError" class="message error" role="alert">
          {{ listError }}
          <button class="secondary" @click="loadActivities">重试活动列表</button>
        </div>
        <div v-else class="list">
          <article v-for="activity in filteredActivities" :key="activity.id" class="list-item">
            <header>
              <h3>{{ activity.title }}</h3>
              <span class="status" :class="activity.status.toLowerCase()">
                {{ labelFor(activityStatuses, activity.status) }}
              </span>
            </header>
            <div class="meta">
              <span>{{ venueName(activity.venueId) }}</span>
              <span>{{ activity.participantCount }} 人</span>
              <span>{{ formatTime(activity.startAt) }}</span>
            </div>
            <div class="actions">
              <button
                class="secondary"
                :aria-expanded="selectedId === activity.id"
                @click="selectActivity(selectedId === activity.id ? undefined : activity.id)"
              >
                {{ selectedId === activity.id ? '收起详情' : '查看详情' }}
              </button>
              <button
                v-if="['DRAFT', 'NEEDS_INFO'].includes(activity.status)"
                :disabled="pending.has(activity.id)"
                @click="changeActivity(activity, 'submit')"
              >
                {{ pending.has(activity.id) ? '正在提交…' : '提交审批' }}
              </button>
              <button
                v-if="activity.status === 'APPROVAL_PASSED'"
                :disabled="pending.has(activity.id)"
                @click="changeActivity(activity, 'confirm')"
              >
                {{ pending.has(activity.id) ? '正在确认…' : '整单确认' }}
              </button>
            </div>
          </article>
          <div v-if="activities?.length === 0" class="card empty">系统中还没有活动申请</div>
          <div v-else-if="activities && filteredActivities.length === 0" class="card empty">没有符合搜索或筛选条件的活动</div>
        </div>
      </div>
    </div>

    <section v-if="selectedId" class="card workspace-detail" aria-label="活动详情">
      <header class="page-header">
        <h2>活动详情<span v-if="detail"> · {{ detail.title }}</span></h2>
        <button class="secondary" @click="selectActivity()">关闭详情</button>
      </header>
      <p v-if="detailLoading" role="status">正在加载活动详情…</p>
      <div v-else-if="detailError" class="message error" role="alert">
        {{ detailError }}
        <button class="secondary" @click="loadDetail">重试活动详情</button>
      </div>
      <template v-else-if="detail">
        <dl class="detail-fields">
          <dt>活动状态</dt><dd>{{ labelFor(activityStatuses, detail.status) }}</dd>
          <dt>开始时间</dt><dd>{{ formatTime(detail.startAt) }}</dd>
          <dt>结束时间</dt><dd>{{ formatTime(detail.endAt) }}</dd>
          <dt>场地</dt><dd>{{ venueName(detail.venueId) }}</dd>
          <dt>参与人数</dt><dd>{{ detail.participantCount }} 人</dd>
          <dt>组织者</dt><dd>{{ detail.organizerRef }}</dd>
          <dt>开放范围</dt><dd>{{ labelFor(openScopes, detail.openScope) }}</dd>
          <dt>风险等级</dt><dd>{{ labelFor(riskLevels, detail.riskLevel) }}</dd>
          <dt>设备需求</dt><dd>{{ detail.requiresEquipment ? '需要设备' : '无需设备' }}</dd>
        </dl>

        <h3>审批任务</h3>
        <p v-if="approvalsLoading" role="status">正在加载审批任务…</p>
        <div v-else-if="approvalsError" class="message error" role="alert">
          {{ approvalsError }}
          <button class="secondary" @click="loadApprovals">重试审批任务</button>
        </div>
        <p v-else-if="approvals?.length === 0" class="muted">该活动暂无审批任务</p>
        <div v-else class="list">
          <article v-for="task in approvals" :key="task.id" class="list-item">
            <header>
              <h3>{{ labelFor(approvalRoles, task.assigneeRole) }}</h3>
              <span class="status">{{ labelFor(approvalStatuses, task.status) }}</span>
            </header>
            <p class="saved-comment">审批意见：{{ task.comment || '未填写' }}</p>
          </article>
        </div>

        <template v-if="detail.status === 'CONFIRMED'">
          <h3>资源承诺</h3>
          <p v-if="commitmentLoading" role="status">正在加载资源承诺…</p>
          <div v-else-if="commitmentError" class="message error" role="alert">
            {{ commitmentError }}
            <button class="secondary" @click="loadCommitment">重试资源承诺</button>
          </div>
          <dl v-else-if="commitment" class="detail-fields">
            <dt>承诺编号</dt><dd>{{ commitment.id }}</dd>
            <dt>资源</dt><dd>{{ venueName(commitment.resourceId) }}</dd>
            <dt>状态</dt><dd>{{ labelFor(commitmentStatuses, commitment.status) }}</dd>
            <dt>开始时间</dt><dd>{{ formatTime(commitment.startAt) }}</dd>
            <dt>结束时间</dt><dd>{{ formatTime(commitment.endAt) }}</dd>
            <dt>确认时间</dt><dd>{{ formatTime(commitment.confirmedAt) }}</dd>
            <dt>请求编号</dt><dd>{{ commitment.requestId }}</dd>
          </dl>
        </template>
      </template>
    </section>
  </section>
</template>
