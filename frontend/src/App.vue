<script setup lang="ts">
import { computed, onUnmounted, watch } from 'vue'
import { RouterLink, RouterView, useRoute, useRouter } from 'vue-router'
import AppIcon from './components/AppIcon.vue'
import { currentUser, logout, roleNames } from './session'
import {
  notificationUnreadCount,
  refreshNotificationUnreadCount,
} from './notifications'
import type { ActorRole } from './types'

const route = useRoute()
const router = useRouter()
const allNavigation: Array<{
  to: string
  label: string
  icon: string
  roles: ActorRole[]
}> = [
  { to: '/', label: '概览', icon: 'overview', roles: ['ACTIVITY_OWNER', 'VENUE_APPROVER', 'ACTIVITY_REVIEWER', 'SAFETY_REVIEWER', 'EQUIPMENT_ADMIN', 'SYSTEM_ADMIN'] },
  { to: '/resources', label: '资源查询', icon: 'resources', roles: ['ACTIVITY_OWNER', 'VENUE_APPROVER', 'ACTIVITY_REVIEWER', 'SAFETY_REVIEWER', 'EQUIPMENT_ADMIN', 'SYSTEM_ADMIN'] },
  { to: '/notifications', label: '通知', icon: 'notifications', roles: ['ACTIVITY_OWNER', 'VENUE_APPROVER', 'ACTIVITY_REVIEWER', 'SAFETY_REVIEWER', 'EQUIPMENT_ADMIN', 'SYSTEM_ADMIN'] },
  { to: '/workspace', label: '活动申请', icon: 'apply', roles: ['ACTIVITY_OWNER', 'SYSTEM_ADMIN'] },
  { to: '/approvals', label: '审批', icon: 'approvals', roles: ['VENUE_APPROVER', 'ACTIVITY_REVIEWER', 'SAFETY_REVIEWER', 'EQUIPMENT_ADMIN', 'SYSTEM_ADMIN'] },
  { to: '/field', label: '现场执行', icon: 'field', roles: ['ACTIVITY_OWNER', 'EQUIPMENT_ADMIN', 'SYSTEM_ADMIN'] },
  { to: '/admin', label: '系统管理', icon: 'admin', roles: ['SYSTEM_ADMIN'] },
  { to: '/planning', label: '智能规划', icon: 'planning', roles: ['ACTIVITY_OWNER', 'SYSTEM_ADMIN'] },
]

const navigation = computed(() =>
  allNavigation.filter((item) =>
    currentUser.value && item.roles.some((role) => currentUser.value?.roles.includes(role)),
  ),
)

let notificationTimer: number | undefined

watch(
  currentUser,
  (user) => {
    if (notificationTimer) window.clearInterval(notificationTimer)
    if (!user) {
      notificationUnreadCount.value = 0
      return
    }
    refreshNotificationUnreadCount()
    notificationTimer = window.setInterval(refreshNotificationUnreadCount, 10000)
  },
  { immediate: true },
)

onUnmounted(() => {
  if (notificationTimer) window.clearInterval(notificationTimer)
})

async function signOut() {
  notificationUnreadCount.value = 0
  await logout()
  await router.replace('/login')
}
</script>

<template>
  <RouterView v-if="route.name === 'login' || route.name === 'register'" />

  <div v-else class="app-shell">
    <header class="topbar">
      <div class="topbar-brand">
        <span class="system-logo"><AppIcon name="activities" /></span>
        <strong class="system-name">校园活动场地与设备预约协同系统</strong>
      </div>
      <div v-if="currentUser" class="account-menu">
        <span class="account-avatar"><AppIcon name="user" /></span>
        <span class="account-copy">
          <strong>{{ currentUser.name }}</strong>
          <small>{{ roleNames(currentUser) }}</small>
        </span>
        <button class="logout-button" @click="signOut">
          <AppIcon name="logout" />
          <span>退出登录</span>
        </button>
      </div>
    </header>

    <aside class="sidebar">
      <nav class="nav-list" aria-label="主导航">
        <RouterLink
          v-for="item in navigation"
          :key="item.to"
          :to="item.to"
          class="nav-item"
          active-class="active"
          :aria-label="item.label"
          :title="item.label"
        >
          <AppIcon :name="item.icon" />
          <span>{{ item.label }}</span>
          <span
            v-if="item.to === '/notifications' && notificationUnreadCount > 0"
            class="nav-badge"
            :aria-label="`${notificationUnreadCount} 条未读通知`"
          >
            {{ notificationUnreadCount > 99 ? '99+' : notificationUnreadCount }}
          </span>
        </RouterLink>
      </nav>
    </aside>

    <div class="main-shell">
      <main class="content">
        <RouterView />
      </main>
    </div>
  </div>
</template>
