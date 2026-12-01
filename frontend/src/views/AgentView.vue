<script setup lang="ts">
import { ref } from 'vue'
import { api } from '../api/client'
import type { AgentPlan } from '../types'

const description = ref('12 月 10 日晚 18:00 举办技术讲座，60 人参加，需要投影仪和音响。')
const result = ref<AgentPlan | null>(null)
const error = ref('')

async function plan() {
  error.value = ''
  try {
    result.value = await api.plan(description.value)
  } catch (cause) {
    error.value = cause instanceof Error ? cause.message : String(cause)
  }
}
</script>

<template>
  <section class="page">
    <header class="page-header">
      <div>
        <h1>Agent 只读规划</h1>
        <p class="muted">
          Agent 只生成候选建议和申请草稿，不能提交、审批、取消或写入资源占用。
        </p>
      </div>
    </header>

    <div class="grid-two">
      <div class="card">
        <label>
          活动需求描述
          <textarea v-model="description"></textarea>
        </label>
        <div class="actions">
          <button @click="plan">生成候选</button>
        </div>
      </div>

      <div class="card">
        <div v-if="error" class="message error">{{ error }}</div>
        <template v-if="result">
          <span class="status">{{ result.mode }}</span>
          <p>{{ result.message }}</p>
          <div v-for="candidate in result.candidates" :key="candidate.venueId" class="list-item">
            <strong>{{ candidate.venueId }}</strong>
            <div class="meta">
              <span>容量 {{ candidate.venueCapacity }} 人</span>
              <span>{{ candidate.equipmentRequired ? '需要设备审批' : '不需要设备' }}</span>
            </div>
          </div>
          <p v-for="warning in result.warnings" :key="warning" class="muted">{{ warning }}</p>
        </template>
        <div v-else class="empty">输入活动需求后生成只读候选方案</div>
      </div>
    </div>
  </section>
</template>

