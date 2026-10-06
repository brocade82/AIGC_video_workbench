<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import type { GenerateTask, VideoTechnicalParams } from '@/types'
import { saveVideoSettings } from '@/api/modules'
import { useTaskStore } from '@/stores/tasks'
import VideoTechnicalSettings from './VideoTechnicalSettings.vue'
const props = defineProps<{ task: GenerateTask; disabled?: boolean; unsavedChanges?: boolean }>()
const emit = defineEmits<{ busy: [value: boolean] }>()
const store = useTaskStore()
const settings = ref<VideoTechnicalParams>({ videoFps: 24, videoSteps: 20, videoSeed: -1 })
const saving = ref(false)
const supported = computed(() => ['comfyui-cloud', 'comfyui-cloud-new'].includes(props.task.params.videoProvider || ''))
watch(() => [props.task.id, props.task.params.videoFps, props.task.params.videoSteps, props.task.params.videoSeed], () => {
  settings.value = { videoFps: props.task.params.videoFps ?? 24, videoSteps: props.task.params.videoSteps ?? 20, videoSeed: props.task.params.videoSeed ?? -1 }
}, { immediate: true })
async function save() {
  if (!props.task.projectId || saving.value || props.disabled) return
  if (props.unsavedChanges) { ElMessage.warning('请先保存分镜，再保存技术参数'); return }
  const current = props.task
  saving.value = true; emit('busy', true)
  try {
    await saveVideoSettings(current.projectId!, settings.value)
    if (!(await store.ensureDetail(current.id))) throw new Error('参数已保存，请刷新页面查看')
    ElMessage.success('技术参数已保存；点击“更新成片”或重新生成当前镜头后应用')
  } catch (e: any) { ElMessage.error(e?.response?.data?.message || e.message || '技术参数保存失败') }
  finally { saving.value = false; emit('busy', false) }
}
</script>
<template>
  <details v-if="supported" class="band video-settings">
    <summary>视频高级生成参数 <span>{{ task.params.videoFps ?? 24 }} FPS · {{ task.params.videoSteps ?? 20 }} 步 · {{ task.params.videoSeed === undefined || task.params.videoSeed === -1 ? '随机种子' : `种子 ${task.params.videoSeed}` }}</span></summary>
    <el-form label-position="top" class="settings-body"><VideoTechnicalSettings v-model="settings" :disabled="disabled || saving" /></el-form>
    <p class="note">保存参数不调用生成 API。更新成片会重生成需要更新的镜头；“仅重新合成”使用已有片段。</p>
    <el-button type="primary" :disabled="disabled" :loading="saving" @click="save">保存技术参数</el-button>
  </details>
</template>
<style scoped>
summary { cursor: pointer; font-weight: 600; line-height: 1.8; } summary span { font-weight: 400; font-size: 13px; color: var(--muted); margin-left: 12px; }
.settings-body { margin-top: 16px; } .note { color: var(--muted); font-size: 13px; line-height: 1.7; }
</style>
