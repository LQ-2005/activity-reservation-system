import { createRouter, createWebHistory } from 'vue-router'
import ActivityView from './views/ActivityView.vue'
import ApprovalView from './views/ApprovalView.vue'
import AgentView from './views/AgentView.vue'

export default createRouter({
  history: createWebHistory(),
  routes: [
    { path: '/', redirect: '/activities' },
    { path: '/activities', component: ActivityView },
    { path: '/approvals', component: ApprovalView },
    { path: '/agent', component: AgentView },
  ],
})

