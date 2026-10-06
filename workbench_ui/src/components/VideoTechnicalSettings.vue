<script setup lang="ts">
import type { VideoTechnicalParams } from '@/types'
defineProps<{ modelValue: VideoTechnicalParams; disabled?: boolean }>()
const emit = defineEmits<{ 'update:modelValue': [value: VideoTechnicalParams] }>()
</script>
<template>
  <div class="technical-grid">
    <el-form-item label="生成帧率"><el-select :model-value="modelValue.videoFps" :disabled="disabled" @update:model-value="emit('update:modelValue', { ...modelValue, videoFps: $event })"><el-option v-for="fps in [24, 25, 30]" :key="fps" :value="fps" :label="`${fps} FPS${fps === 24 ? '（默认）' : ''}`" /></el-select></el-form-item>
    <el-form-item label="采样步数"><el-input-number :model-value="modelValue.videoSteps" :min="1" :max="50" :precision="0" :disabled="disabled" @update:model-value="emit('update:modelValue', { ...modelValue, videoSteps: $event ?? 20 })" /></el-form-item>
    <el-form-item label="种子模式"><el-select :model-value="modelValue.videoSeed === -1 ? 'random' : 'fixed'" :disabled="disabled" @update:model-value="emit('update:modelValue', { ...modelValue, videoSeed: $event === 'random' ? -1 : 0 })"><el-option value="random" label="每次随机（默认）" /><el-option value="fixed" label="固定种子" /></el-select></el-form-item>
    <el-form-item v-if="modelValue.videoSeed !== -1" label="固定种子"><el-input-number :model-value="modelValue.videoSeed" :min="0" :max="9007199254740991" :precision="0" :controls="false" :disabled="disabled" @update:model-value="emit('update:modelValue', { ...modelValue, videoSeed: $event ?? 0 })" /></el-form-item>
  </div>
  <p class="technical-note">默认 24 FPS、20 步、每次随机。采样器 res_multistep，调度器 simple。当前工作流无独立 CFG 和负面提示词输入。</p>
  <p class="technical-note">帧率用于云端镜头生成，最终成片沿用系统的统一输出帧率。固定种子有助于对照生成结果；修改提示词、图片等内容仍会改变画面。</p>
</template>
<style scoped>
.technical-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 0 20px; }
.technical-grid :deep(.el-input-number) { width: 100%; }
.technical-note { color: var(--muted); font-size: 13px; line-height: 1.7; }
@media(max-width: 640px) { .technical-grid { grid-template-columns: 1fr; } }
</style>
