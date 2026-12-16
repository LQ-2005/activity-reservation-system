import { ref } from 'vue'
import type { CampusUser } from './types'

const tokenStorageKey = 'activity-reservation.access-token'

export const accessToken = ref(sessionStorage.getItem(tokenStorageKey) ?? '')
export const currentUser = ref<CampusUser | null>(null)

let restorePromise: Promise<CampusUser | null> | null = null

export async function loginWithPassword(username: string, password: string) {
  return authenticate('/api/auth/login', { username, password })
}

export async function registerAccount(payload: {
  displayName: string
  username: string
  password: string
  department?: string
}) {
  return authenticate('/api/auth/register', payload)
}

async function authenticate(path: string, body: unknown) {
  const response = await fetch(path, {
    method: 'POST',
    headers: {
      Accept: 'application/json',
      'Content-Type': 'application/json',
    },
    body: JSON.stringify(body),
  })
  const payload = await response.json().catch(() => null)
  if (!response.ok) {
    throw new Error(payload?.message ?? '操作失败')
  }
  accessToken.value = payload.accessToken
  currentUser.value = payload.user
  sessionStorage.setItem(tokenStorageKey, payload.accessToken)
  return payload.user as CampusUser
}

export async function ensureSession(): Promise<CampusUser | null> {
  if (currentUser.value) {
    return currentUser.value
  }
  if (!accessToken.value) {
    return null
  }
  if (restorePromise) {
    return restorePromise
  }
  restorePromise = fetch('/api/auth/me', {
    headers: {
      Accept: 'application/json',
      Authorization: `Bearer ${accessToken.value}`,
    },
  })
    .then(async (response) => {
      if (!response.ok) {
        clearSession()
        return null
      }
      const user = await response.json() as CampusUser
      currentUser.value = user
      return user
    })
    .catch(() => {
      clearSession()
      return null
    })
    .finally(() => {
      restorePromise = null
    })
  return restorePromise
}

export async function logout() {
  const token = accessToken.value
  clearSession()
  if (!token) {
    return
  }
  await fetch('/api/auth/logout', {
    method: 'POST',
    headers: {
      Authorization: `Bearer ${token}`,
    },
  }).catch(() => undefined)
}

export function clearSession() {
  accessToken.value = ''
  currentUser.value = null
  sessionStorage.removeItem(tokenStorageKey)
}

export const roleLabels: Record<CampusUser['role'], string> = {
  ACTIVITY_OWNER: '活动负责人',
  ACTIVITY_REVIEWER: '活动指导审批员',
  SAFETY_REVIEWER: '安全保障审批员',
  VENUE_APPROVER: '场地审批员',
  EQUIPMENT_ADMIN: '设备管理员',
  SYSTEM_ADMIN: '系统管理员',
}

export function roleNames(user: CampusUser | null) {
  if (!user) return ''
  return user.roles.map((role) => roleLabels[role]).join(' / ')
}
