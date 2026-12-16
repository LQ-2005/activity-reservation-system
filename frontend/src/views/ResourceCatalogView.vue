<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { useRoute } from 'vue-router'
import { api } from '../api'
import { currentUser } from '../session'
import type {
  CalendarEntry,
  ManagedCalendarResponse,
  ResourceType,
  ResourceView,
} from '../types'

type CatalogView = ResourceType | 'MANAGED'

const route = useRoute()
const resources = ref<ResourceView[]>([])
const managedCalendar = ref<ManagedCalendarResponse | null>(null)
const activeView = ref<CatalogView>('VENUE')
const keyword = ref('')
const loading = ref(false)
const error = ref('')

const tomorrow = new Date()
tomorrow.setDate(tomorrow.getDate() + 1)
const linkedStart = typeof route.query.startsAt === 'string'
  ? new Date(route.query.startsAt)
  : null
const defaultRangeStart = linkedStart && !Number.isNaN(linkedStart.getTime())
  ? startOfWeek(linkedStart)
  : new Date()
const defaultRangeEnd = new Date(defaultRangeStart)
defaultRangeEnd.setDate(defaultRangeEnd.getDate() + 6)
defaultRangeEnd.setHours(23, 59, 0, 0)

const form = reactive({
  startsAt: localDateTime(tomorrow, 14, 0),
  endsAt: localDateTime(tomorrow, 16, 0),
})

const managedRange = reactive({
  startsAt: localDateTime(defaultRangeStart, 0, 0),
  endsAt: localDateTime(defaultRangeEnd, 23, 59),
})

const canManageResources = computed(() =>
  currentUser.value?.roles.some((role) =>
    ['VENUE_APPROVER', 'EQUIPMENT_ADMIN', 'SYSTEM_ADMIN'].includes(role),
  ) ?? false,
)

const filteredResources = computed(() => {
  const term = keyword.value.trim().toLowerCase()
  return resources.value.filter((item) => {
    if (item.type !== activeView.value) return false
    if (!term) return true
    return `${item.name} ${item.location ?? ''} ${item.code}`.toLowerCase().includes(term)
  })
})

const filteredManagedResources = computed(() => {
  const term = keyword.value.trim().toLowerCase()
  return (managedCalendar.value?.resources ?? []).filter(({ resource }) => {
    if (!term) return true
    return `${resource.name} ${resource.location ?? ''} ${resource.code}`
      .toLowerCase()
      .includes(term)
  })
})

const calendarDays = computed(() => {
  const start = new Date(managedRange.startsAt)
  start.setHours(0, 0, 0, 0)
  const end = new Date(managedRange.endsAt)
  const days: Array<{ key: string; weekday: string; date: string }> = []
  for (let cursor = new Date(start); cursor <= end; cursor.setDate(cursor.getDate() + 1)) {
    const value = new Date(cursor)
    days.push({
      key: localDateKey(value),
      weekday: new Intl.DateTimeFormat('zh-CN', { weekday: 'short' }).format(value),
      date: new Intl.DateTimeFormat('zh-CN', { month: '2-digit', day: '2-digit' })
        .format(value),
    })
  }
  return days
})

function localDateTime(date: Date, hour: number, minute: number) {
  const value = new Date(date)
  value.setHours(hour, minute, 0, 0)
  const offset = value.getTimezoneOffset() * 60_000
  return new Date(value.getTime() - offset).toISOString().slice(0, 16)
}

function localDateKey(date: Date) {
  const offset = date.getTimezoneOffset() * 60_000
  return new Date(date.getTime() - offset).toISOString().slice(0, 10)
}

function startOfWeek(value: Date) {
  const date = new Date(value)
  date.setHours(0, 0, 0, 0)
  const mondayOffset = (date.getDay() + 6) % 7
  date.setDate(date.getDate() - mondayOffset)
  return date
}

async function loadCatalog() {
  if (new Date(form.endsAt).getTime() <= new Date(form.startsAt).getTime()) {
    error.value = '结束时间必须晚于开始时间'
    return
  }
  loading.value = true
  error.value = ''
  try {
    const query = new URLSearchParams({
      startsAt: form.startsAt,
      endsAt: form.endsAt,
    })
    resources.value = await api.get<ResourceView[]>(`/resources?${query.toString()}`)
  } catch (exception) {
    error.value = exception instanceof Error ? exception.message : '资源加载失败'
  } finally {
    loading.value = false
  }
}

async function loadManagedCalendar() {
  if (!canManageResources.value) return
  if (new Date(managedRange.endsAt).getTime() <= new Date(managedRange.startsAt).getTime()) {
    error.value = '结束时间必须晚于开始时间'
    return
  }
  loading.value = true
  error.value = ''
  try {
    const query = new URLSearchParams({
      startsAt: managedRange.startsAt,
      endsAt: managedRange.endsAt,
    })
    managedCalendar.value = await api.get<ManagedCalendarResponse>(
      `/resources/managed-calendar?${query.toString()}`,
    )
  } catch (exception) {
    error.value = exception instanceof Error ? exception.message : '资源日程加载失败'
  } finally {
    loading.value = false
  }
}

async function selectView(view: CatalogView) {
  activeView.value = view
  keyword.value = ''
  if (view === 'MANAGED') {
    await loadManagedCalendar()
  } else if (!resources.value.length) {
    await loadCatalog()
  }
}

async function queryActiveView() {
  if (activeView.value === 'MANAGED') {
    await loadManagedCalendar()
  } else {
    await loadCatalog()
  }
}

function entriesForDay(resource: ResourceView, dayKey: string): CalendarEntry[] {
  const item = managedCalendar.value?.resources.find(
    (entry) => entry.resource.key === resource.key,
  )
  return (item?.entries ?? []).filter((entry) => {
    const start = new Date(entry.startsAt)
    const end = new Date(entry.endsAt)
    const dayStart = new Date(`${dayKey}T00:00:00`)
    const dayEnd = new Date(`${dayKey}T23:59:59`)
    return start <= dayEnd && end > dayStart
  })
}

function timeLabel(value: string) {
  return new Intl.DateTimeFormat('zh-CN', {
    hour: '2-digit',
    minute: '2-digit',
    hour12: false,
  }).format(new Date(value))
}

onMounted(async () => {
  if (route.query.tab === 'managed' && canManageResources.value) {
    activeView.value = 'MANAGED'
    if (typeof route.query.resourceKey === 'string') {
      keyword.value = route.query.resourceKey.split(':').at(-1) ?? ''
    }
    await loadManagedCalendar()
    return
  }
  await loadCatalog()
})
</script>

<template>
  <section>
    <div class="page-heading resource-page-heading">
      <div>
        <h2>资源查询</h2>
      </div>
      <div v-if="activeView !== 'MANAGED'" class="resource-time-filter">
        <input v-model="form.startsAt" type="datetime-local" aria-label="开始时间" />
        <span>至</span>
        <input v-model="form.endsAt" type="datetime-local" aria-label="结束时间" />
        <button class="button" :disabled="loading" @click="queryActiveView">
          {{ loading ? '查询中…' : '查询' }}
        </button>
      </div>
      <div v-else class="resource-time-filter">
        <input v-model="managedRange.startsAt" type="datetime-local" aria-label="日程开始时间" />
        <span>至</span>
        <input v-model="managedRange.endsAt" type="datetime-local" aria-label="日程结束时间" />
        <button class="button" :disabled="loading" @click="queryActiveView">
          {{ loading ? '查询中…' : '查询' }}
        </button>
      </div>
    </div>

    <div class="catalog-toolbar">
      <div class="catalog-tabs">
        <button :class="{ active: activeView === 'VENUE' }" @click="selectView('VENUE')">全部场地</button>
        <button :class="{ active: activeView === 'EQUIPMENT' }" @click="selectView('EQUIPMENT')">全部设备</button>
        <button
          v-if="canManageResources"
          :class="{ active: activeView === 'MANAGED' }"
          @click="selectView('MANAGED')"
        >
          我管理的资源
        </button>
      </div>
      <input v-model="keyword" class="catalog-search" placeholder="搜索名称、位置或编号" />
    </div>

    <div v-if="error" class="alert error">{{ error }}</div>

    <template v-if="activeView !== 'MANAGED'">
      <div v-if="!loading && !filteredResources.length" class="empty">没有找到符合条件的资源。</div>
      <div class="catalog-grid">
        <article v-for="resource in filteredResources" :key="resource.key" class="catalog-card">
          <img :src="resource.imageUrl" :alt="resource.name" class="catalog-image" />
          <div class="catalog-card-body">
            <div class="catalog-card-title">
              <h3>{{ resource.name }}</h3>
              <span
                class="status"
                :class="resource.availableQuantity > 0 ? 'CONFIRMED' : 'REJECTED'"
              >
                {{ resource.availabilityMessage }}
              </span>
            </div>
            <p>{{ resource.location }}</p>
            <p v-if="resource.type === 'VENUE'">
              容量 {{ resource.capacity }} 人
              <span v-if="resource.openingTime">
                · {{ resource.openingTime }}–{{ resource.closingTime }}
              </span>
            </p>
            <p v-else>
              可用 {{ resource.availableQuantity }} / {{ resource.physicalQuantity }}
            </p>
          </div>
        </article>
      </div>
    </template>

    <template v-else>
      <div v-if="!loading && !filteredManagedResources.length" class="empty">
        当前账号没有管理资源。
      </div>
      <div class="managed-resource-list">
        <article
          v-for="item in filteredManagedResources"
          :key="item.resource.key"
          class="managed-resource-card"
        >
          <header class="managed-resource-header">
            <img :src="item.resource.imageUrl" :alt="item.resource.name" />
            <div>
              <h3>{{ item.resource.name }}</h3>
              <p>{{ item.resource.location }}</p>
              <small v-if="item.resource.type === 'VENUE'">
                开放时间 {{ item.resource.openingTime }}–{{ item.resource.closingTime }}
              </small>
              <small v-else>
                可借库存 {{ item.resource.availableQuantity }} / {{ item.resource.physicalQuantity }}
              </small>
            </div>
          </header>

          <div class="managed-week-scroll">
            <div
              class="managed-week-grid"
              :style="{ gridTemplateColumns: `repeat(${calendarDays.length}, minmax(130px, 1fr))` }"
            >
              <div v-for="day in calendarDays" :key="day.key" class="managed-day">
                <header>
                  <span>{{ day.weekday }}</span>
                  <strong>{{ day.date }}</strong>
                </header>
                <div v-if="item.resource.type === 'VENUE'" class="closed-band">
                  闭馆 00:00–{{ item.resource.openingTime }}
                  <br />
                  {{ item.resource.closingTime }}–24:00
                </div>
                <div
                  v-for="entry in entriesForDay(item.resource, day.key)"
                  :key="entry.applicationId + entry.state"
                  class="calendar-entry"
                  :class="entry.state.toLowerCase()"
                >
                  <strong>{{ timeLabel(entry.startsAt) }}–{{ timeLabel(entry.endsAt) }}</strong>
                  <span>{{ entry.state === 'PENDING' ? '待审批：' : entry.state === 'COURSE' ? '课程：' : '' }}{{ entry.applicationTitle }}</span>
                  <small>{{ entry.ownerName }} · ×{{ entry.quantity }}</small>
                </div>
              </div>
            </div>
          </div>
        </article>
      </div>
    </template>
  </section>
</template>
