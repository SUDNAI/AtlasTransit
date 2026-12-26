import { createRouter, createWebHistory } from 'vue-router'

const router = createRouter({
  history: createWebHistory(),
  routes: [
    { path: '/', redirect: '/playback' },
    {
      path: '/playback',
      name: 'playback',
      component: () => import('../views/PlaybackView.vue'),
      meta: { title: '港区历史回放工作台' },
    },
    {
      path: '/analytics',
      name: 'analytics',
      component: () => import('../views/AnalyticsView.vue'),
      meta: { title: '三港拥堵对比看板' },
    },
    {
      path: '/diagnostics',
      name: 'diagnostics',
      component: () => import('../views/DiagnosticsView.vue'),
      meta: { title: '因果、瓶颈与韧性诊断中心' },
    },
    {
      path: '/workspace',
      name: 'workspace',
      component: () => import('../views/WorkspaceView.vue'),
      meta: { title: '异步任务与个人工作台' },
    },
  ],
})

export default router
