<script setup lang="ts">
import type { GenerateTask } from '@/types'
import GenerationInputs from './GenerationInputs.vue'
import { hasContentPlan, formatContentTime } from '@/utils/contentPlan'
defineProps<{ task: GenerateTask; disabled?: boolean }>()
defineEmits<{ edit: [] }>()
const fields = [
  { key: 'core_angle', label: '核心创意' }, { key: 'emotional_tone', label: '情感基调' },
  { key: 'style_notes', label: '风格要点' }
]
function display(value: unknown) {
  if (Array.isArray(value)) return value.map(String).join('、')
  if (typeof value === 'object' && value !== null) return JSON.stringify(value)
  return String(value ?? '')
}
</script>

<template>
  <details class="band content-plan">
    <summary><strong>创作方向摘要</strong><span class="summary-note">{{ task.contentNeedsStoryboard ? '策划或文案已更新，当前分镜尚未更新' : '编辑分镜时参考' }}</span></summary>
    <div class="plan-body">
      <div class="content-times"><span>最近保存：{{ formatContentTime(task.contentSavedAt) }}</span><span>文案生成：{{ formatContentTime(task.contentGeneratedAt) }}</span><span>分镜生成：{{ formatContentTime(task.storyboardGeneratedAt) }}</span></div>
      <p v-if="task.contentNeedsStoryboard" class="plan-notice">下方是最新保存的创作方向。请前往策划页检查文案，再生成分镜。</p>
      <dl v-if="hasContentPlan(task.contentPlan)" class="plan-fields">
        <template v-for="field in fields" :key="field.key"><dt>{{ field.label }}</dt><dd>{{ display(task.contentPlan?.[field.key]) || '未提供' }}</dd></template>
      </dl>
      <p v-else class="muted">尚未保存有效策划。可前往策划页填写，或通过“生成文案”自动补全。</p>
      <el-button type="primary" plain :disabled="disabled" @click="$emit('edit')">前往策划与文案</el-button>
      <GenerationInputs :project-id="task.projectId" kind="STAGE2" :active-record-id="task.stage2ArchiveId" :refresh-key="task.stage2ArchiveId || ''"
        title="本套分镜的生成记录" active-record-label="生成本套分镜时的原始记录；后续修改的策划与文案请在策划页查看。" />
    </div>
  </details>
</template>

<style scoped>
summary { cursor: pointer; font-size: 16px; line-height: 1.7; }
.summary-note { font-size: 13px; color: var(--muted); margin-left: 12px; }
.plan-notice { color: var(--el-color-warning-dark-2); font-size: 13px; line-height: 1.7; }
.plan-body { margin-top: 16px; }
.content-times { display: flex; flex-wrap: wrap; gap: 8px 24px; color: var(--muted); font-size: 13px; margin-bottom: 16px; }
dd { white-space: pre-wrap; overflow-wrap: anywhere; line-height: 1.8; }
.plan-fields { display: grid; grid-template-columns: 100px minmax(0, 1fr); column-gap: 20px; row-gap: 12px; }
dt { font-weight: 600; line-height: 1.8; }
dd { margin: 0; }
@media(max-width: 640px) { .plan-fields { grid-template-columns: 1fr; gap: 6px; } dd { margin-bottom: 10px; } summary span { display: block; margin-left: 0; } }
</style>
