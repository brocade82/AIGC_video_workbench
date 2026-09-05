<script setup lang="ts">
import type { Component } from 'vue'

withDefaults(
  defineProps<{
    label: string
    value: string | number
    tone?: 'primary' | 'accent' | 'danger' | 'neutral'
    icon?: Component
  }>(),
  { tone: 'neutral', icon: undefined }
)
</script>

<template>
  <div class="stat-card" :class="`tone-${tone}`">
    <div class="stat-icon">
      <el-icon v-if="icon"><component :is="icon" /></el-icon>
    </div>
    <div class="stat-body">
      <div class="stat-value">{{ value }}</div>
      <div class="stat-label">{{ label }}</div>
    </div>
  </div>
</template>

<style scoped>
.stat-card {
  display: flex;
  align-items: center;
  gap: 12px;
  background: var(--panel);
  border: 1px solid var(--line);
  border-radius: 8px;
  padding: 14px 16px;
  min-height: 78px;
}

.stat-icon {
  width: 40px;
  height: 40px;
  border-radius: 8px;
  display: flex;
  align-items: center;
  justify-content: center;
  background: #eef2f3;
  color: var(--muted);
  font-size: 20px;
}

.tone-primary .stat-icon {
  background: var(--primary-soft);
  color: var(--primary);
}

.tone-accent .stat-icon {
  background: #fdf1e0;
  color: var(--accent);
}

.tone-danger .stat-icon {
  background: #fdeae7;
  color: var(--danger);
}

.stat-value {
  font-size: 22px;
  font-weight: 700;
  line-height: 1.2;
}

.stat-label {
  font-size: 12px;
  color: var(--muted);
}
</style>
