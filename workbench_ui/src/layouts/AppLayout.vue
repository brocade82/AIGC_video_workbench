<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { Expand, Film, Fold, List, Lock, MagicStick, Picture, Setting, VideoCamera } from '@element-plus/icons-vue'

const route = useRoute()
const mobileQuery = window.matchMedia('(max-width: 720px)')
const mobile = ref(mobileQuery.matches)
const collapsed = ref(mobile.value)
function updateViewport(event: MediaQueryListEvent) {
  mobile.value = event.matches
  collapsed.value = event.matches
}
mobileQuery.addEventListener('change', updateViewport)
onBeforeUnmount(() => mobileQuery.removeEventListener('change', updateViewport))
watch(() => route.path, () => { if (mobile.value) collapsed.value = true })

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
        <el-menu-item index="/text-tools">
          <el-icon><MagicStick /></el-icon>
          <template #title>文旅资料</template>
        </el-menu-item>
        <el-menu-item index="/content">
          <el-icon><MagicStick /></el-icon>
          <template #title>内容策划与文案</template>
        </el-menu-item>
        <el-menu-item index="/storyboard">
          <el-icon><Film /></el-icon>
          <template #title>分镜工作台</template>
        </el-menu-item>
        <el-menu-item index="/assets">
          <el-icon><Picture /></el-icon>
          <template #title>素材库</template>
        </el-menu-item>
        <el-menu-item index="/images">
          <el-icon><Picture /></el-icon>
          <template #title>AI 图片生成</template>
        </el-menu-item>
        <el-menu-item index="/videos">
          <el-icon><VideoCamera /></el-icon>
          <template #title>成片管理</template>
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
    <button v-if="mobile && !collapsed" class="menu-backdrop" type="button" aria-label="关闭导航" @click="collapsed = true" />
    <section class="main">
      <header class="topbar">
        <button class="collapse-btn" type="button" :aria-label="collapsed ? '展开导航' : '收起导航'" @click="collapsed = !collapsed">
          <el-icon><Expand v-if="collapsed" /><Fold v-else /></el-icon>
        </button>
        <div class="crumb">{{ pageTitle }}</div>
        <div class="top-right">
          <el-avatar :size="30" class="avatar">工</el-avatar>
          <span class="user-name">本地工作台</span>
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
  .sidebar:not(.collapsed) { position: absolute; inset: 0 auto 0 0; z-index: 21; box-shadow: 4px 0 16px #0002; }
  .menu-backdrop { position: absolute; inset: 0 0 0 var(--sidebar-width); z-index: 20; border: 0; background: #0003; }
  .topbar { padding: 0 12px; }
  .user-name {
    display: none;
  }
}
</style>
