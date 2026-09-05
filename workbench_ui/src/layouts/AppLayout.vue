<script setup lang="ts">
import { computed, ref } from 'vue'
import { useRoute } from 'vue-router'
import { Collection, Expand, Film, Fold, List, Lock, MagicStick, Picture, Setting, VideoCamera } from '@element-plus/icons-vue'
import { useUserStore } from '@/stores/user'

const route = useRoute()
const userStore = useUserStore()
const collapsed = ref(false)

const pageTitle = computed(() => (route.meta.title as string) ?? '工作台')
const activeMenu = computed(() => {
  const parts = route.path.split('/')
  return parts.length > 2 ? `/${parts[1]}` : route.path
})
</script>

<template>
  <div class="app-shell">
    <aside class="sidebar" :class="{ collapsed }">
      <div class="brand">
        <div class="brand-mark">浙</div>
        <div v-show="!collapsed" class="brand-text">
          <strong>AIGC 文旅工作台</strong>
          <span>浙江文旅短视频</span>
        </div>
      </div>
      <el-menu :default-active="activeMenu" router :collapse="collapsed" class="side-menu">
        <el-menu-item index="/generate">
          <el-icon><MagicStick /></el-icon>
          <template #title>生成配置</template>
        </el-menu-item>
        <el-menu-item index="/tasks">
          <el-icon><List /></el-icon>
          <template #title>任务中心</template>
        </el-menu-item>
        <el-menu-item index="/storyboard">
          <el-icon><Film /></el-icon>
          <template #title>分镜工作台</template>
        </el-menu-item>
        <el-menu-item index="/assets">
          <el-icon><Picture /></el-icon>
          <template #title>素材库</template>
        </el-menu-item>
        <el-menu-item index="/videos">
          <el-icon><VideoCamera /></el-icon>
          <template #title>成片管理</template>
        </el-menu-item>
        <el-menu-item index="/posters">
          <el-icon><Collection /></el-icon>
          <template #title>海报库</template>
        </el-menu-item>
        <el-menu-item index="/system">
          <el-icon><Setting /></el-icon>
          <template #title>系统设置</template>
        </el-menu-item>
        <el-menu-item index="/compliance">
          <el-icon><Lock /></el-icon>
          <template #title>合规中心</template>
        </el-menu-item>
      </el-menu>
    </aside>
    <section class="main">
      <header class="topbar">
        <button class="collapse-btn" type="button" @click="collapsed = !collapsed">
          <el-icon><Expand v-if="collapsed" /><Fold v-else /></el-icon>
        </button>
        <div class="crumb">{{ pageTitle }}</div>
        <div class="top-right">
          <span class="quota">配额 {{ userStore.profile.quotaUsed }}%</span>
          <el-avatar :size="30" class="avatar">{{ userStore.profile.name.slice(0, 1) }}</el-avatar>
          <span class="user-name">{{ userStore.profile.name }} · {{ userStore.profile.role }}</span>
        </div>
      </header>
      <main class="content">
        <router-view />
      </main>
    </section>
  </div>
</template>

<style scoped>
.app-shell {
  display: flex;
  height: 100%;
  overflow: hidden;
}

.sidebar {
  width: var(--sidebar-width);
  background: #fafbfc;
  border-right: 1px solid var(--line);
  display: flex;
  flex-direction: column;
  transition: width 0.2s;
  flex-shrink: 0;
}

.sidebar.collapsed {
  width: 64px;
}

.brand {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 16px 14px;
  border-bottom: 1px solid var(--line);
  min-height: 64px;
}

.brand-mark {
  width: 34px;
  height: 34px;
  border-radius: 8px;
  background: var(--primary);
  color: #fff;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 17px;
  font-weight: 700;
  flex-shrink: 0;
}

.brand-text {
  display: flex;
  flex-direction: column;
  min-width: 0;
}

.brand-text strong {
  font-size: 14px;
  white-space: nowrap;
}

.brand-text span {
  font-size: 11px;
  color: var(--muted);
  white-space: nowrap;
}

.side-menu {
  border-right: none;
  flex: 1;
  padding: 8px 6px;
  --el-menu-bg-color: transparent;
  --el-menu-text-color: #4a575c;
  --el-menu-active-color: var(--primary);
  --el-menu-hover-bg-color: #eef5f3;
}

.main {
  flex: 1;
  display: flex;
  flex-direction: column;
  min-width: 0;
}

.topbar {
  height: 56px;
  background: var(--panel);
  border-bottom: 1px solid var(--line);
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 0 16px;
  flex-shrink: 0;
}

.collapse-btn {
  width: 32px;
  height: 32px;
  border: 1px solid var(--line);
  background: transparent;
  border-radius: 6px;
  cursor: pointer;
  display: flex;
  align-items: center;
  justify-content: center;
  color: var(--muted);
}

.collapse-btn:hover {
  color: var(--primary);
  border-color: var(--primary);
}

.crumb {
  font-size: 15px;
  font-weight: 600;
}

.top-right {
  margin-left: auto;
  display: flex;
  align-items: center;
  gap: 10px;
}

.quota {
  font-size: 12px;
  color: var(--muted);
  background: var(--primary-soft);
  color: var(--primary);
  border-radius: 999px;
  padding: 4px 10px;
}

.avatar {
  background: var(--primary);
}

.user-name {
  font-size: 13px;
  color: var(--text);
}

.content {
  flex: 1;
  overflow-y: auto;
}

@media (max-width: 720px) {
  .user-name {
    display: none;
  }
}
</style>
