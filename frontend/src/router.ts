import { createRouter, createWebHistory } from 'vue-router'
import ActivityWorkspaceView from './views/ActivityWorkspaceView.vue'
import ActivityApplicationsView from './views/ActivityApplicationsView.vue'
import AdminConsoleView from './views/AdminConsoleView.vue'
import ApprovalInboxView from './views/ApprovalInboxView.vue'
import FieldOperationsView from './views/FieldOperationsView.vue'
import OverviewView from './views/OverviewView.vue'
import PlanningPanelView from './views/PlanningPanelView.vue'
import ResourceCatalogView from './views/ResourceCatalogView.vue'
import LoginView from './views/LoginView.vue'
import RegisterView from './views/RegisterView.vue'
import NotificationsView from './views/NotificationsView.vue'
import { ensureSession } from './session'

const router = createRouter({
  history: createWebHistory(),
  routes: [
    { path: '/login', name: 'login', component: LoginView },
    { path: '/register', name: 'register', component: RegisterView },
    { path: '/', name: 'overview', component: OverviewView },
    {
      path: '/notifications',
      name: 'notifications',
      component: NotificationsView,
      meta: { roles: ['ACTIVITY_OWNER', 'VENUE_APPROVER', 'ACTIVITY_REVIEWER', 'SAFETY_REVIEWER', 'EQUIPMENT_ADMIN', 'SYSTEM_ADMIN'] },
    },
    {
      path: '/resources',
      name: 'resources',
      component: ResourceCatalogView,
      meta: { roles: ['ACTIVITY_OWNER', 'VENUE_APPROVER', 'ACTIVITY_REVIEWER', 'SAFETY_REVIEWER', 'EQUIPMENT_ADMIN', 'SYSTEM_ADMIN'] },
    },
    {
      path: '/workspace',
      name: 'workspace',
      component: ActivityApplicationsView,
      meta: { roles: ['ACTIVITY_OWNER', 'SYSTEM_ADMIN'] },
    },
    {
      path: '/workspace/new',
      name: 'activity-new',
      component: ActivityWorkspaceView,
      meta: { roles: ['ACTIVITY_OWNER', 'SYSTEM_ADMIN'] },
    },
    {
      path: '/workspace/:id/edit',
      name: 'activity-edit',
      component: ActivityWorkspaceView,
      meta: { roles: ['ACTIVITY_OWNER', 'SYSTEM_ADMIN'] },
    },
    {
      path: '/workspace/:id/change',
      name: 'activity-change',
      component: ActivityWorkspaceView,
      meta: { roles: ['ACTIVITY_OWNER', 'SYSTEM_ADMIN'] },
    },
    { path: '/activities', redirect: '/workspace' },
    {
      path: '/approvals',
      name: 'approvals',
      component: ApprovalInboxView,
      meta: { roles: ['VENUE_APPROVER', 'ACTIVITY_REVIEWER', 'SAFETY_REVIEWER', 'EQUIPMENT_ADMIN', 'SYSTEM_ADMIN'] },
    },
    {
      path: '/field',
      name: 'field',
      component: FieldOperationsView,
      meta: { roles: ['ACTIVITY_OWNER', 'EQUIPMENT_ADMIN', 'SYSTEM_ADMIN'] },
    },
    {
      path: '/admin',
      name: 'admin',
      component: AdminConsoleView,
      meta: { roles: ['SYSTEM_ADMIN'] },
    },
    {
      path: '/planning',
      name: 'planning',
      component: PlanningPanelView,
      meta: { roles: ['ACTIVITY_OWNER', 'SYSTEM_ADMIN'] },
    },
  ],
})

router.beforeEach(async (to) => {
  const user = await ensureSession()
  if (to.name === 'login' || to.name === 'register') {
    return user ? { name: 'overview' } : true
  }
  if (!user) {
    return { name: 'login', query: { redirect: to.fullPath } }
  }
  const roles = to.meta.roles as string[] | undefined
  if (roles && !roles.some((role) => user.roles.includes(role as typeof user.role))) {
    return { name: 'overview' }
  }
  return true
})

export default router
