import { ref } from 'vue'
import { api } from './api'
import type { UnreadCountView } from './types'

export const notificationUnreadCount = ref(0)

export function setNotificationUnreadCount(count: number) {
  notificationUnreadCount.value = Math.max(0, count)
}

export async function refreshNotificationUnreadCount() {
  try {
    const response = await api.get<UnreadCountView>('/notifications/unread-count')
    setNotificationUnreadCount(response.unreadCount)
  } catch {
    // The current count remains visible when a background refresh fails.
  }
}
