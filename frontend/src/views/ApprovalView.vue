<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { api } from '../api/client'
import type { Activity, Approval, ApprovalStatus } from '../types'

const roles = ['VENUE_MANAGER', 'EQUIPMENT_MANAGER', 'SECURITY_MANAGER']
const role = ref('VENUE_MANAGER')
const approvals = ref<Approval[]>([])
const activities = ref<Record<string, Activity>>({})
const comment = ref('')
const error = ref('')
const message = ref('')

async function load() {
  error.value = ''
  try {
    approvals.value = await api.listApprovals(role.value)
    const uniqueIds = [...new Set(approvals.value.map((item) => item.applicationId))]
    const rows = await Promise.all(uniqueIds.map((id) => api.listActivities()))
    activities.value = Object.fromEntries(
      rows.flat().filter((item) => uniqueIds.includes(item.id)).map((item) => [item.id, item]),
    )
  } catch (cause) {
    error.value = cause instanceof Error ? cause.message : String(cause)
  }
}

async function decide(id: string, decision: ApprovalStatus) {
  error.value = ''
  try {
    await api.decideApproval(id, decision, comment.value)
    message.value = `审批结果已保存：${decision}`
    comment.value = ''
    await load()
  } catch (cause) {
    error.value = cause instanceof Error ? cause.message : String(cause)
  }
}

onMounted(load)
</script>

<template>
  <section class="page">
    <header class="page-header">
      <div>
        <h1>统一审批收件箱</h1>
        <p class="muted">切换审批角色，处理由活动性质、人数和资源类型生成的待办。</p>
      </div>
    </header>

    <div class="card" style="margin-bottom: 1rem">
      <div class="form-grid">
        <label>
          当前审批角色
          <select v-model="role" @change="load">
            <option v-for="item in roles" :key="item" :value="item">{{ item }}</option>
          </select>
        </label>
        <label>
          审批意见
          <input v-model="comment" placeholder="可选" />
        </label>
      </div>
    </div>

    <div v-if="message" class="message">{{ message }}</div>
    <div v-if="error" class="message error">{{ error }}</div>

    <div class="list">
      <article v-for="task in approvals" :key="task.id" class="list-item">
        <header>
          <h3>{{ activities[task.applicationId]?.title ?? task.applicationId.slice(0, 8) }}</h3>
          <span class="status">{{ task.approvalType }}</span>
        </header>
        <div class="meta">
          <span>申请 {{ task.applicationId.slice(0, 8) }}</span>
          <span>审批人 {{ task.assigneeRole }}</span>
          <span>{{ activities[task.applicationId]?.venueId }}</span>
        </div>
        <div class="actions">
          <button @click="decide(task.id, 'APPROVED')">批准</button>
          <button class="secondary" @click="decide(task.id, 'NEEDS_INFO')">要求补充</button>
          <button class="danger" @click="decide(task.id, 'REJECTED')">驳回</button>
        </div>
      </article>
      <div v-if="approvals.length === 0" class="card empty">当前角色没有待审批任务</div>
    </div>
  </section>
</template>

