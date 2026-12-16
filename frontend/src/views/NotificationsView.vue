<script setup lang="ts">
import { onMounted, onUnmounted, ref } from 'vue'
import { api } from '../api'
import { formatDateTime } from '../format'
import {
  notificationUnreadCount,
  refreshNotificationUnreadCount,
  setNotificationUnreadCount,
} from '../notifications'
import type { NotificationView, UnreadCountView } from '../types'

const notifications = ref<NotificationView[]>([])
const loading = ref(false)
const error = ref('')
let timer: number | undefined

async function load(silent = false) {
  if (!silent) loading.value = true
  error.value = ''
  try {
    notifications.value = await api.get<NotificationView[]>('/notifications')
    setNotificationUnreadCount(
      notifications.value.filter((item) => !item.read).length,
    )
  } catch (exception) {
    error.value = exception instanceof Error ? exception.message : '通知加载失败'
  } finally {
    loading.value = false
  }
}

async function markRead(item: NotificationView) {
  if (item.read) return
  try {
    await api.post<UnreadCountView>(`/notifications/${item.id}/read`)
    item.read = true
    await refreshNotificationUnreadCount()
  } catch (exception) {
    error.value = exception instanceof Error ? exception.message : '操作失败'
  }
}

async function markAllRead() {
  if (!notificationUnreadCount.value) return
  try {
    const result = await api.post<UnreadCountView>('/notifications/read-all')
    notifications.value.forEach((item) => {
      item.read = true
    })
    setNotificationUnreadCount(result.unreadCount)
  } catch (exception) {
    error.value = exception instanceof Error ? exception.message : '操作失败'
  }
}

onMounted(async () => {
  await load()
  timer = window.setInterval(() => load(true), 10000)
})

onUnmounted(() => {
  if (timer) window.clearInterval(timer)
})
</script>

<template>
  <section>
    <div class="notification-toolbar">
      <span>未读通知 {{ notificationUnreadCount }} 条</span>
      <button class="button secondary" :disabled="!notificationUnreadCount" @click="markAllRead">
        全部标为已读
      </button>
    </div>

    <div v-if="error" class="alert error">{{ error }}</div>
    <div v-if="!loading && !notifications.length" class="empty">暂无通知。</div>

    <div class="notification-list">
      <article
        v-for="item in notifications"
        :key="item.id"
        class="card notification-card"
        :class="{ unread: !item.read }"
        @click="markRead(item)"
      >
        <div class="card-body">
          <div class="notification-head">
            <div>
              <h3>{{ item.title }}</h3>
              <small>{{ formatDateTime(item.createdAt) }}</small>
            </div>
            <span v-if="!item.read" class="notification-dot">未读</span>
          </div>
          <p>{{ item.body }}</p>
        </div>
      </article>
    </div>
  </section>
</template>

<style scoped>
.notification-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  margin-bottom: 16px;
  color: #66758a;
}

.notification-list {
  display: grid;
  gap: 12px;
}

.notification-card {
  cursor: pointer;
  transition: border-color 0.16s ease, box-shadow 0.16s ease, transform 0.16s ease;
}

.notification-card:hover {
  transform: translateY(-1px);
}

.notification-card.unread {
  border-color: #b9cff7;
  box-shadow: 0 8px 24px rgba(45, 108, 223, 0.08);
}

.notification-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 16px;
}

.notification-head h3 {
  margin: 0 0 5px;
}

.notification-card p {
  margin: 12px 0 0;
  color: #526279;
  line-height: 1.7;
}

.notification-dot {
  padding: 5px 10px;
  border-radius: 999px;
  color: #2259bf;
  background: #eaf2ff;
  font-size: 12px;
  font-weight: 700;
}
</style>
