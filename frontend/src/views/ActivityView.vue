<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { api } from '../api/client'
import type {
  Activity,
  ActivityType,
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

const activities = ref<Activity[]>([])
const resources = ref<Resource[]>([])
const message = ref('')
const error = ref('')
const busy = ref(false)

async function load() {
  try {
    ;[activities.value, resources.value] = await Promise.all([
      api.listActivities(),
      api.listResources(),
    ])
  } catch (cause) {
    error.value = cause instanceof Error ? cause.message : String(cause)
  }
}

async function createActivity() {
  error.value = ''
  busy.value = true
  try {
    const payload: CreateActivityPayload = {
      ...form,
      startAt: new Date(form.startAt).toISOString(),
      endAt: new Date(form.endAt).toISOString(),
    }
    const activity = await api.createActivity(payload)
    message.value = `已创建申请 ${activity.id.slice(0, 8)}`
    await load()
  } catch (cause) {
    error.value = cause instanceof Error ? cause.message : String(cause)
  } finally {
    busy.value = false
  }
}

async function submit(activity: Activity) {
  error.value = ''
  try {
    await api.submitActivity(activity.id)
    message.value = '申请已提交并生成审批任务'
    await load()
  } catch (cause) {
    error.value = cause instanceof Error ? cause.message : String(cause)
  }
}

async function confirm(activity: Activity) {
  error.value = ''
  try {
    const commitment = await api.confirmActivity(activity.id)
    message.value = `资源已确认，承诺编号 ${commitment.id.slice(0, 8)}`
    await load()
  } catch (cause) {
    error.value = cause instanceof Error ? cause.message : String(cause)
    await load()
  }
}

onMounted(load)
</script>

<template>
  <section class="page">
    <header class="page-header">
      <div>
        <h1>活动与资源确认</h1>
        <p class="muted">创建申请、提交审批，并在全部审批通过后形成整单资源承诺。</p>
      </div>
      <button class="secondary" @click="load">刷新数据</button>
    </header>

    <div v-if="message" class="message">{{ message }}</div>
    <div v-if="error" class="message error">{{ error }}</div>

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
          <select v-model="form.venueId">
            <option
              v-for="resource in resources.filter((item) => item.resourceType === 'VENUE')"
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
            <option value="INTERNAL">组织内部</option>
            <option value="CAMPUS">校内开放</option>
            <option value="PUBLIC">对外开放</option>
          </select>
        </label>
        <label>
          风险等级
          <select v-model="form.riskLevel">
            <option value="LOW">低</option>
            <option value="MEDIUM">中</option>
            <option value="HIGH">高</option>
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
          <button :disabled="busy" type="submit">创建申请</button>
        </div>
      </form>

      <div>
        <div class="list">
          <article v-for="activity in activities" :key="activity.id" class="list-item">
            <header>
              <h3>{{ activity.title }}</h3>
              <span class="status" :class="activity.status.toLowerCase()">
                {{ activity.status }}
              </span>
            </header>
            <div class="meta">
              <span>{{ activity.venueId }}</span>
              <span>{{ activity.participantCount }} 人</span>
              <span>{{ new Date(activity.startAt).toLocaleString() }}</span>
              <span>{{ activity.riskLevel }} RISK</span>
            </div>
            <div class="actions">
              <button
                v-if="['DRAFT', 'NEEDS_INFO'].includes(activity.status)"
                @click="submit(activity)"
              >
                提交审批
              </button>
              <button
                v-if="activity.status === 'APPROVAL_PASSED'"
                :disabled="busy"
                @click="confirm(activity)"
              >
                整单确认
              </button>
              <code>{{ activity.id.slice(0, 8) }}</code>
            </div>
          </article>
          <div v-if="activities.length === 0" class="card empty">还没有活动申请</div>
        </div>
      </div>
    </div>
  </section>
</template>

