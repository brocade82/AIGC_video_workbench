<script setup lang="ts">
import { computed } from 'vue'
import type { TaskStatus } from '@/types'

const props = defineProps<{ status: TaskStatus }>()

const map: Record<TaskStatus, { type: 'primary' | 'success' | 'warning' | 'danger' | 'info'; text: string }> = {
  pending: { type: 'warning', text: '等待中' },
  running: { type: 'primary', text: '生成中' },
  completed: { type: 'success', text: '已完成' },
  failed: { type: 'danger', text: '失败' }
}

const tag = computed(() => map[props.status])
</script>

<template>
  <el-tag :type="tag.type" size="small" effect="light" round>{{ tag.text }}</el-tag>
</template>
