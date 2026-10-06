import { createRouter, createWebHistory } from 'vue-router'
import AppLayout from '@/layouts/AppLayout.vue'

const router = createRouter({
  history: createWebHistory(),
  routes: [
    {
      path: '/',
      component: AppLayout,
      redirect: '/generate',
      children: [
        { path: 'content/:id?', name: 'content', component: () => import('@/views/ContentView.vue'), meta: { title: '内容策划与文案' } },
        {
          path: 'generate',
          name: 'generate',
          component: () => import('@/views/GenerateView.vue'),
          meta: { title: '生成配置' }
        },
        {
          path: 'text-tools',
          name: 'text-tools',
          component: () => import('@/views/TextToolsView.vue'),
          meta: { title: '文旅资料' }
        },
        {
          path: 'tasks',
          name: 'tasks',
          component: () => import('@/views/TaskCenterView.vue'),
          meta: { title: '任务中心' }
        },
        {
          path: 'storyboard/:id?',
          name: 'storyboard',
          component: () => import('@/views/StoryboardView.vue'),
          meta: { title: '分镜工作台' }
        },
        {
          path: 'assets',
          name: 'assets',
          component: () => import('@/views/AssetsView.vue'),
          meta: { title: '素材库' }
        },
        {
          path: 'images', name: 'images', component: () => import('@/views/ImageGenerateView.vue'), meta: { title: 'AI 图片生成' }
        },
        {
          path: 'videos',
          name: 'videos',
          component: () => import('@/views/VideosView.vue'),
          meta: { title: '成片管理' }
        },
        {
          path: 'system',
          name: 'system',
          component: () => import('@/views/SystemView.vue'),
          meta: { title: '系统设置' }
        },
        {
          path: 'compliance',
          name: 'compliance',
          component: () => import('@/views/ComplianceView.vue'),
          meta: { title: '合规中心' }
        }
      ]
    }
  ]
})

export default router
