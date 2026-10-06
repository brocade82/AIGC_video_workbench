<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import type { GenerateTask } from '@/types'
import { updateMusicMix } from '@/api/modules'
import { useTaskStore } from '@/stores/tasks'

const props = defineProps<{ task: GenerateTask; disabled: boolean; unsavedChanges: boolean }>()
const emit = defineEmits<{ busy: [value: boolean]; play: [event: Event] }>()
const taskStore = useTaskStore()
const volume = ref(50)
const ducking = ref(true)
const applying = ref(false)
const player = ref<HTMLAudioElement | null>(null)
const finalPlayer = ref<HTMLVideoElement | null>(null)
const finalPreviewOpen = ref(false)
const source = computed(() => props.task.musicUrl || props.task.shots.find(shot => shot.musicUrl)?.musicUrl || '')
const blocked = computed(() => props.disabled || applying.value || props.unsavedChanges)
const hasMusic = computed(() => Boolean(props.task.params.musicProvider && props.task.params.musicProvider !== 'none'))

watch(() => [props.task.id, props.task.params.musicVolumePercent, props.task.params.musicDuckingEnabled], () => {
  volume.value = props.task.params.musicVolumePercent ?? (props.task.params.musicProvider === 'funmusic' ? 50 : 18)
  ducking.value = props.task.params.musicDuckingEnabled ?? true
}, { immediate: true })
function pause(except?: EventTarget | null) {
  if (player.value !== except) player.value?.pause()
  if (finalPlayer.value !== except) finalPlayer.value?.pause()
}
function onPlay(event: Event) {
  pause(event.target)
  emit('play', event)
}
watch(() => props.task.id, () => { pause(); finalPreviewOpen.value = false })
onBeforeUnmount(() => pause())
defineExpose({ pause })

async function apply() {
  if (blocked.value || !source.value || !props.task.projectId || !Number.isFinite(volume.value)) return
  const id = props.task.id
  applying.value = true
  emit('busy', true)
  pause()
  try {
    await updateMusicMix(props.task.projectId, { musicVolumePercent: volume.value, musicDuckingEnabled: ducking.value })
    await taskStore.ensureDetail(id)
    const ok = await taskStore.composeVideoForTask(id)
    if (ok) ElMessage.success('配乐音量已应用到成片，可打开成片试听')
    else ElMessage.error(taskStore.findTask(id)?.error || '音量已保存，重新合成失败，请重试“仅重新合成”')
  } catch (error: any) {
    ElMessage.error(error?.response?.data?.message || error?.message || '配乐音量保存失败')
  } finally {
    applying.value = false
    emit('busy', false)
  }
}
</script>

<template>
  <section v-if="hasMusic" class="band music-mix-controls" aria-label="成片配乐音量">
    <div class="band-title">
      <div>
        <h2>{{ task.params.musicProvider === 'funmusic' ? '阿里云配乐音量' : '成片配乐音量' }}</h2>
        <p class="sub">音量调整后重新合成生效。100% 使用原始配乐增益，听不清时可先尝试 100–150%。</p>
      </div>
      <div class="mix-actions">
        <el-button v-if="task.videoReady && task.videoUrl" :disabled="applying" @click="finalPreviewOpen = true">试听成片</el-button>
        <el-button type="primary" :loading="applying" :disabled="blocked || !source"
          @click="apply">保存音量并重新合成</el-button>
      </div>
    </div>
    <div class="mix-fields">
      <div class="mix-volume">
        <label for="music-volume-input">背景音乐音量</label>
        <el-slider v-model="volume" :min="0" :max="200" :step="5" :disabled="blocked"
          :format-tooltip="(value: number) => `${value}%`" aria-label="背景音乐音量" />
        <el-input-number id="music-volume-input" v-model="volume" :min="0" :max="200" :step="5"
          :precision="0" :disabled="blocked" aria-label="背景音乐音量百分比" /><span>%</span>
      </div>
      <el-switch v-model="ducking" :disabled="blocked" active-text="旁白时自动压低配乐"
        aria-label="旁白时自动压低配乐" />
    </div>
    <p v-if="unsavedChanges" class="sub">请先保存分镜修改，再调整成片配乐。</p>
    <p v-else-if="!source" class="sub">配乐尚未生成，生成配乐后即可调整。</p>
    <div v-if="source" class="mix-audition">
      <span>原始配乐试听</span>
      <audio ref="player" :src="source" controls preload="metadata" aria-label="原始配乐试听" @play="onPlay" />
      <span class="sub">这里播放原始音轨，调整效果请在成片中试听。</span>
    </div>
    <slot />
    <el-dialog v-model="finalPreviewOpen" title="成片配乐试听" width="min(900px, 94vw)" destroy-on-close
      @close="finalPlayer?.pause()">
      <p v-if="task.renderOutdated" class="sub">当前播放上一次成片，重新合成后才能听到已保存的调整。</p>
      <video ref="finalPlayer" :key="task.videoUrl" :src="task.videoUrl" controls playsinline preload="metadata"
        class="mix-final-video" aria-label="成片配乐试听" @play="onPlay" />
    </el-dialog>
  </section>
</template>

<style scoped>
.mix-fields { display: flex; align-items: center; gap: 32px; flex-wrap: wrap; }
.mix-volume { display: flex; align-items: center; gap: 16px; flex: 1; min-width: 280px; }
.mix-volume label { white-space: nowrap; }
.mix-volume :deep(.el-slider) { min-width: 100px; flex: 1; }
.mix-volume :deep(.el-input-number) { width: 130px; flex-shrink: 0; }
.mix-audition { display: flex; align-items: center; gap: 16px; flex-wrap: wrap; margin-top: 18px; }
.mix-audition audio { max-width: 100%; height: 40px; }
.mix-actions { display: flex; gap: 12px; flex-wrap: wrap; }
.mix-actions :deep(.el-button + .el-button) { margin-left: 0; }
.mix-final-video { display: block; width: 100%; max-height: 65vh; background: #111; }
@media (max-width: 600px) {
  .band-title { flex-direction: column; align-items: stretch; gap: 14px; }
  .mix-volume { display: grid; grid-template-columns: minmax(60px, 1fr) 110px auto;
    gap: 8px; min-width: 0; width: 100%; flex: 0 0 100%; }
  .mix-volume label { grid-column: 1 / -1; }
  .mix-volume :deep(.el-slider) { min-width: 0; width: 100%; }
  .mix-volume :deep(.el-input-number) { width: 110px; }
  .mix-fields { gap: 16px; }
  .mix-audition { flex-direction: column; align-items: stretch; gap: 10px; }
  .mix-audition audio { width: 100%; }
}
</style>
