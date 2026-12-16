<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { api } from '../api'
import { formatDateTime } from '../format'
import type { AdminResource } from '../types'

const props = defineProps<{ resources: AdminResource[] }>()
const venues = computed(() => props.resources.filter(item => item.type === 'VENUE' && item.active))
const labels = { READY: '正常', STALE: '数据过期', OFFLINE: '不可用', INVALID: '映射异常' }
interface Source { code: string; label: string; state: keyof typeof labels; version: number; syncedAt: string }
interface Slot { venueKey: string; title: string; startsAt: string; endsAt: string }
interface Check { id: string; title: string; conflict: string; version: number }
const notes = reactive<Record<string, string>>({})
interface Snapshot { pending: Check[]; sources: Source[]; courses: (Slot & { id: string })[] }
const data = ref<Snapshot>({ pending: [], sources: [], courses: [] })
const form = reactive<Slot>({ venueKey: '', title: '', startsAt: '', endsAt: '' })
const busy = ref(false)
const error = ref('')
const notice = ref('')
const pending = ref('')
async function update(path?: string, body?: Slot | { version: number; note: string }) {
  if (busy.value) return
  busy.value = true
  error.value = notice.value = ''
  try {
    if (path) {
      await api.post('/admin/campus/' + path, body)
      notice.value = path.startsWith('review/') ? '核对意见已发送给申请人' : '校园数据已更新'
      if (path === 'courses') form.title = ''
      pending.value = ''
    }
    data.value = await api.get<Snapshot>('/admin/campus')
  } catch (e) {
    error.value = e instanceof Error ? e.message : '操作失败，请重试'
  } finally {
    busy.value = false
  }
}
onMounted(() => update())
</script>

<template>
  <div class="campus">
    <div v-if="error" role="alert" class="alert error">{{ error }}</div>
    <div v-if="notice" role="status" class="alert success">{{ notice }}</div>
    <article class="card"><div class="card-body">
      <div class="heading"><h3>校园数据来源</h3><button class="button secondary" :disabled="busy" @click="update()">刷新</button></div>
      <p>本地模拟数据每小时刷新。关键来源异常时仍可保存草稿、审批，最终确认会暂停，已有预约保持有效。</p>
      <div v-for="s in data.sources" :key="s.code" class="source">
        <div><strong>{{ s.label }}</strong> <small>v{{ s.version }}</small><br/><small>最近同步 {{ formatDateTime(s.syncedAt) }}</small></div>
        <span class="status" :class="s.state === 'READY' ? 'CONFIRMED' : 'REJECTED'">{{ labels[s.state] }}</span>
        <button class="button secondary" :disabled="busy" @click="update(s.code + '/state/READY')">{{ s.state === 'READY' ? '立即同步' : '恢复并同步' }}</button>
        <details><summary>模拟异常</summary>
          <div class="actions">
            <button v-for="fault in ['STALE','OFFLINE','INVALID'] as const" :key="fault" class="button secondary" :disabled="busy" @click="update(s.code + '/state/' + fault)">{{ labels[fault] }}</button>
          </div>
        </details>
      </div>
    </div></article>
    <article class="card"><div class="card-body">
      <h3>待核对预约 · {{ data.pending.length }}</h3>
      <p v-if="!data.pending.length">当前没有待核对的冲突。</p>
      <form v-for="item in data.pending" :key="item.id" class="source"
        @submit.prevent="update('review/' + item.id, { version: item.version, note: notes[item.id] })">
        <div><strong>{{ item.title }}</strong><p>{{ item.conflict }}</p></div>
        <label class="field">核对意见<input v-model.trim="notes[item.id]" maxlength="400" required placeholder="例如 请更换时段后重提" /></label>
        <button class="button secondary" :disabled="busy || !notes[item.id]">记录并通知申请人</button>
      </form>
    </div></article>
    <article class="card"><div class="card-body">
      <h3>教务排课</h3>
      <p>录入课程后，场地会在对应时段显示为已排课。系统保留已有正式预约，并在待审批活动确认时重新核对。</p>
      <form class="form-grid" @submit.prevent="update('courses', form)">
        <label class="field">课程名称<input v-model.trim="form.title" required maxlength="100" placeholder="例如 数据结构" /></label>
        <label class="field">场地<select v-model="form.venueKey" required><option value="" disabled>选择教室</option>
          <option v-for="v in venues" :key="v.key" :value="v.key">{{ v.name }}</option></select></label>
        <label class="field">开始时间<input v-model="form.startsAt" type="datetime-local" required /></label>
        <label class="field">结束时间<input v-model="form.endsAt" type="datetime-local" required /></label>
        <div><button class="button" :disabled="busy">录入课程</button></div>
      </form>
      <p v-if="!data.courses.length">尚未录入课程</p>
      <div v-for="c in data.courses" :key="c.id" class="source">
        <div><strong>{{ c.title }}</strong><br/>{{ resources.find(v => v.key === c.venueKey)?.name ?? c.venueKey }}</div>
        <span>{{ formatDateTime(c.startsAt) }} 至 {{ formatDateTime(c.endsAt) }}</span>
        <button v-if="pending !== c.id" class="button secondary" @click="pending = c.id">移除</button>
        <div v-else class="actions"><button class="button secondary" @click="pending = ''">取消</button>
          <button class="button danger" :disabled="busy" @click="update('courses/' + c.id + '/remove')">确认移除</button></div>
      </div>
    </div></article>
  </div>
</template>

<style scoped>
.campus { display: grid; gap: 16px }
.heading, .source { display:flex; align-items:center; justify-content:space-between; flex-wrap:wrap; gap:12px }
.source { padding: 16px 0; border-top: 1px solid #e2e8f0 }
.source > div:first-child { flex: 1; min-width: 190px }
p, small { color:#576982; line-height:1.7 }
summary { color:#425978; cursor:pointer; font-size:14px }
details .actions { margin-top: 12px }
form { margin-bottom:20px }
</style>
