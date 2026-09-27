<script setup lang="ts">
import { computed, nextTick, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { CaretRight, Delete, Download, Film, Headset, VideoPlay } from '@element-plus/icons-vue'
import { useTaskStore } from '@/stores/tasks'
import { useComplianceStore } from '@/stores/compliance'
import SceneThumb from '@/components/SceneThumb.vue'
import { downloadBlob, exportDemoVideo } from '@/utils/demoVideo'
import { downloadVideo, openLocalVideo } from '@/api/modules'
import { formatDuration, formatSize, scenicSites } from '@/utils/mock'
import type { GenerateTask } from '@/types'

const router = useRouter()
const taskStore = useTaskStore()
const complianceStore = useComplianceStore()
const exporting = ref<string | null>(null)
const localPlaying = ref<string | null>(null)
const previewing = ref<string | null>(null)
const previewVisible = ref(false)
const previewVolume = ref(100)

const videos = computed(() => taskStore.tasks.filter((t) => t.status === 'completed' && t.videoReady))
const previewTask = computed(() => taskStore.findTask(previewing.value ?? '') ?? null)

function coverKey(task: GenerateTask) {
  if (task.shots[0]) return task.shots[0].sceneKey
  return scenicSites.find((s) => s.name === task.params.scenic)?.sceneKey ?? 'lake'
}

function isRealVideo(task: GenerateTask) {
  return Boolean(task.videoUrl && /^(https?:|\/data\/|blob:)/.test(task.videoUrl))
}

async function openBrowserPreview(id: string) {
  if (!taskStore.findTask(id)) return
  previewing.value = id
  previewVolume.value = 100
  previewVisible.value = true
  await nextTick()
  const video = document.querySelector<HTMLVideoElement>('.browser-player')
  if (video) {
    video.muted = false
    video.volume = 1
    void video.play().catch(() => undefined)
  }
}

function resumeBrowserPlay(event: Event) {
  const video = event.currentTarget as HTMLVideoElement
  video.muted = previewVolume.value === 0
  video.volume = Number(previewVolume.value) / 100
  if (video.paused) void video.play().catch(() => undefined)
}

function applyPreviewVolume() {
  const video = document.querySelector<HTMLVideoElement>('.browser-player')
  if (!video) return
  const value = Math.min(100, Math.max(0, Number(previewVolume.value) || 0)) / 100
  video.muted = value === 0
  video.volume = value
}

function syncNativeVolume(event: Event) {
  const video = event.currentTarget as HTMLVideoElement
  previewVolume.value = Math.round(video.volume * 100)
}

watch(previewVolume, applyPreviewVolume)

async function playLocal(task: GenerateTask) {
  if (!task.projectId || localPlaying.value) return
  if (!taskStore.backendReady) {
    ElMessage.warning('后端未连接，请先下载 MP4 后在本机打开')
    return
  }
  localPlaying.value = task.id
  try {
    const result = await openLocalVideo(task.projectId)
    ElMessage.success(result.message || '已调用本机播放器')
    complianceStore.addLog(`任务 ${task.id} 已调用本机播放器打开成片`)
  } catch {
    ElMessage.error('本机播放失败，可先下载 MP4 后手动打开')
  } finally {
    localPlaying.value = null
  }
}

async function download(task: GenerateTask) {
  if (exporting.value) return
  exporting.value = task.id
  try {
    if (taskStore.backendReady && task.projectId) {
      const response = await downloadVideo(task.projectId)
      downloadBlob(response.data as Blob, `${task.id}.mp4`)
      complianceStore.addLog(`任务 ${task.id} MP4 成片已下载导出`)
      ElMessage.success('MP4 成片已开始下载')
    } else {
      const blob = await exportDemoVideo(task)
      downloadBlob(blob, `${task.id}-demo.webm`)
      complianceStore.addLog(`任务 ${task.id} 演示成片已导出（WebM）`)
      ElMessage.success('演示成片已导出（WebM，接入后端后导出 MP4）')
    }
  } catch {
    ElMessage.error('成片导出失败，请重试')
  } finally {
    exporting.value = null
  }
}

async function rerender(task: GenerateTask) {
  const ok = await taskStore.composeVideoForTask(task.id)
  if (ok) ElMessage.success('现有素材重新合成完成')
  else ElMessage.error(taskStore.findTask(task.id)?.error || '现有素材不完整，无法直接合成')
}

async function removeVideo(task: GenerateTask) {
  try {
    await ElMessageBox.confirm(`删除后项目“${task.title}”的分镜、任务和成片都会被删除，确认删除？`, '删除成片', {
      type: 'warning'
    })
    if (previewing.value === task.id) {
      previewVisible.value = false
      previewing.value = null
    }
    await taskStore.removeTask(task.id)
    ElMessage.success('成片与项目数据已删除')
  } catch {
    // 用户取消删除
  }
}
</script>

<template>
  <div class="page">
    <section class="band">
      <div class="band-title">
        <div>
          <h2>成片库</h2>
          <p class="sub">已完成任务自动产出 MP4 成片；这里的重新合成只使用现有素材，不调用生成 API。</p>
        </div>
        <el-button type="primary" :icon="VideoPlay" @click="router.push('/generate')">生成新视频</el-button>
      </div>
      <div v-if="!videos.length" class="empty-tip">暂无成片</div>
      <div v-else class="video-grid">
        <div v-for="(video, index) in videos" :key="video.id" class="video-item">
          <button class="video-cover" type="button" :aria-label="`预览 ${video.title}`" @click="openBrowserPreview(video.id)">
            <img v-if="video.shots[0]?.imageUrl" :src="video.shots[0].imageUrl" class="cover-img" alt="" />
            <SceneThumb v-else :scene-key="coverKey(video)" :payload="video.shots[0]?.watermark?.payload" show-badge />
            <span class="duration-badge">{{ formatDuration(video.params.duration) }}</span>
            <span class="play-overlay">
              <el-icon><VideoPlay /></el-icon>
            </span>
          </button>
          <div class="video-body">
            <div class="video-title-row">
              <div class="video-title">{{ video.title }}</div>
              <el-tag v-if="isRealVideo(video)" type="success" size="small" effect="light">MP4</el-tag>
              <el-tag v-else type="info" size="small" effect="light">演示</el-tag>
              <el-tag v-if="video.renderOutdated" type="warning" size="small" effect="light">旧版待更新</el-tag>
            </div>
            <div class="muted video-meta">
              第 {{ video.serialNo || index + 1 }} 个 · {{ video.completedAt }} · {{ formatSize(video.estimatedSizeMb ?? video.params.duration * 0.82) }}
            </div>
            <div class="video-actions">
              <el-button size="small" :icon="CaretRight" @click="openBrowserPreview(video.id)">预览</el-button>
              <el-button
                size="small"
                type="primary"
                :icon="VideoPlay"
                :loading="localPlaying === video.id"
                @click="playLocal(video)"
              >本机播放</el-button>
              <el-button size="small" type="primary" plain :icon="Download" :loading="exporting === video.id" @click="download(video)">下载 MP4</el-button>
              <el-button size="small" :icon="Film" @click="rerender(video)">仅重新合成</el-button>
              <el-button size="small" type="danger" plain :icon="Delete" @click="removeVideo(video)">删除</el-button>
            </div>
          </div>
        </div>
      </div>
    </section>

    <el-dialog
      v-model="previewVisible"
      :title="previewTask?.title"
      width="min(880px, 94vw)"
      destroy-on-close
      class="browser-preview-dialog"
    >
      <div v-if="previewTask" class="browser-preview">
        <template v-if="isRealVideo(previewTask)">
          <video
            :src="previewTask.videoUrl"
            controls
            playsinline
            preload="auto"
            class="browser-player"
            @click="resumeBrowserPlay"
            @volumechange="syncNativeVolume"
          />
          <div class="preview-volume-bar">
            <el-icon :size="18" class="volume-icon"><Headset /></el-icon>
            <el-slider v-model="previewVolume" :min="0" :max="100" :step="1" class="preview-volume-slider" />
          </div>
        </template>
        <div v-else class="preview-missing">当前成片没有可预览的 MP4 文件，请使用本机播放或下载</div>
      </div>
    </el-dialog>
  </div>
</template>

<style scoped>
.video-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(280px, 1fr));
  gap: 14px;
}

.video-item {
  border: 1px solid var(--line);
  border-radius: 8px;
  overflow: hidden;
  background: #fff;
}

.video-cover {
  position: relative;
  width: 100%;
  padding: 0;
  display: block;
  aspect-ratio: 16 / 9;
  border: none;
  cursor: pointer;
  overflow: hidden;
}

.video-cover :deep(.scene-thumb) {
  height: 100%;
}

.cover-img {
  width: 100%;
  height: 100%;
  object-fit: cover;
  display: block;
}

.duration-badge {
  position: absolute;
  right: 10px;
  bottom: 10px;
  background: rgba(15, 24, 27, 0.72);
  color: #fff;
  font-size: 12px;
  padding: 3px 8px;
  border-radius: 999px;
}

.play-overlay {
  position: absolute;
  inset: 0;
  margin: auto;
  width: 52px;
  height: 52px;
  border-radius: 50%;
  background: rgba(15, 24, 27, 0.62);
  color: #fff;
  font-size: 22px;
  display: flex;
  align-items: center;
  justify-content: center;
  pointer-events: none;
}

.video-cover:hover .play-overlay {
  background: var(--primary);
}

.video-body {
  padding: 12px;
}

.video-title-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.video-title {
  font-weight: 600;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.video-meta {
  font-size: 12px;
  margin: 6px 0 10px;
}

.video-actions {
  display: flex;
  gap: 8px;
  flex-wrap: wrap;
}

.browser-preview {
  display: flex;
  flex-direction: column;
  gap: 10px;
  align-items: stretch;
  justify-content: center;
}

.browser-player {
  width: 100%;
  max-height: 72vh;
  background: #101516;
  border-radius: 8px;
  display: block;
}

.preview-missing {
  color: var(--muted);
  font-size: 14px;
  padding: 40px 0;
}

.preview-volume-bar {
  display: flex;
  align-items: center;
  gap: 10px;
  width: 100%;
}

.volume-icon {
  color: var(--muted);
  flex: 0 0 auto;
}

.preview-volume-slider {
  flex: 1;
  width: auto;
  margin: 0;
}
</style>
