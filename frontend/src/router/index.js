import { createRouter, createWebHistory } from 'vue-router'
import Dashboard from '../views/Dashboard.vue'
import Workspace from '../views/Workspace.vue'

const router = createRouter({
  history: createWebHistory(),
  routes: [
    { path: '/', name: 'dashboard', component: Dashboard },
    { path: '/projects/:id', name: 'workspace', component: Workspace, props: true },
    { path: '/:pathMatch(.*)*', redirect: '/' },
  ],
})

export default router
