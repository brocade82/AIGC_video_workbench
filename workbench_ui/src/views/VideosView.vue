<script setup lang="ts">
import { computed, nextTick, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { CaretRight, Delete, Download, Edit, Film, Headset, MoreFilled, Search, VideoPlay } from '@element-plus/icons-vue'
import { useTaskStore } from '@/stores/tasks'
import VideoCover from '@/components/VideoCover.vue'
import { downloadBlob, exportDemoVideo } from '@/utils/demoVideo'
import { downloadVideo, openLocalVideo } from '@/api/modules'
import { formatDuration, scenicSites } from '@/utils/mock'
import type { GenerateTask } from '@/types'
import { outputLabel, outputSize } from '@/utils/videoOutput'
import { formatProjectTime, sortByCreationTime, type TimeSortOrder } from '@/utils/projectTime'

const router = useRouter()
const taskStore = useTaskStore()
const exporting = ref<string | null>(null)
const localPlaying = ref<string | null>(null)
const previewing = ref<string | null>(null)
const previewVisible = ref(false)
const previewVolume = ref(100)
const previewFailed = ref(false)
const composing = ref<string | null>(null)
const keyword = ref('')
const timeOrder = ref<TimeSortOrder>('desc')

const allVideos = computed(() => taskStore.tasks.filter((task) => task.videoReady))
const videos = computed(() => {
  const query = keyword.value.trim().toLocaleLowerCase()
  return sortByCreationTime(allVideos.value.filter(task => !query
    || `${task.title} ${task.params.city} ${task.params.scenic}`.toLocaleLowerCase().includes(query)), timeOrder.value)
})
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
  previewFailed.value = false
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

function pauseBrowserPreview() {
  document.querySelector<HTMLVideoElement>('.browser-player')?.pause()
}

function videoDimensions(task: GenerateTask) {
  const size = outputSize(task.params)
  return `${size.width}×${size.height}`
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
      ElMessage.success('MP4 成片已开始下载')
    } else {
      const blob = await exportDemoVideo(task)
      downloadBlob(blob, `${task.id}-demo.webm`)
      ElMessage.success('演示成片已导出（WebM，接入后端后导出 MP4）')
    }
  } catch {
    ElMessage.error('成片导出失败，请重试')
  } finally {
    exporting.value = null
  }
}

async function rerender(task: GenerateTask) {
  if (composing.value || task.status === 'running') return
  composing.value = task.id
  try {
    const ok = await taskStore.composeVideoForTask(task.id)
    if (ok) ElMessage.success('现有素材重新合成完成')
    else ElMessage.error(taskStore.findTask(task.id)?.error || '现有素材不完整，无法直接合成')
  } finally {
    composing.value = null
  }
}

function moreAction(command: string, task: GenerateTask) {
  if (command === 'local') void playLocal(task)
  else if (command === 'edit') void router.push(`/storyboard/${task.id}`)
  else if (command === 'compose') void rerender(task)
  else if (command === 'delete') void removeVideo(task)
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
  } catch (error) {
    if (error !== 'cancel' && error !== 'close') ElMessage.error('删除失败，项目与成片仍保留，请重试')
  }
}
</script>

<template>
  <div class="page videos-page">
    <header class="videos-heading">
      <div><h1>成片管理 <span class="total-badge">{{ allVideos.length }}</span></h1><p>预览和下载视频，也可以返回分镜继续编辑。</p></div>
      <el-button type="primary" :icon="VideoPlay" @click="router.push('/generate')">生成新视频</el-button>
    </header>
    <section class="band video-collection" aria-label="成片列表">
      <div class="collection-toolbar">
        <el-input v-model="keyword" :prefix-icon="Search" placeholder="搜索成片名称、城市或景区" clearable class="video-search" aria-label="搜索成片" />
        <el-select v-model="timeOrder" class="time-sort-select" aria-label="成片创建时间排序">
          <el-option label="创建时间倒序 · 最新在前" value="desc" />
          <el-option label="创建时间升序 · 最早在前" value="asc" />
        </el-select>
        <span class="collection-count">{{ keyword.trim() ? `找到 ${videos.length} 个成片` : `共 ${videos.length} 个成片` }}</span>
      </div>
      <div v-if="!videos.length" class="empty-tip">
        <p>{{ allVideos.length ? '没有找到匹配的成片' : '暂无成片，生成完成的视频会显示在这里' }}</p>
        <el-button v-if="keyword.trim()" @click="keyword = ''">清除搜索</el-button>
        <el-button v-else type="primary" @click="router.push('/generate')">生成第一个视频</el-button>
      </div>
      <div v-else class="video-grid">
        <article v-for="(video, index) in videos" :key="video.id" class="video-item">
          <button class="video-cover" type="button" :aria-label="`预览 ${video.title}`" @click="openBrowserPreview(video.id)">
            <VideoCover :image-url="video.coverUrl || video.shots[0]?.imageUrl" :video-url="isRealVideo(video) ? video.videoUrl : ''" :scene-key="coverKey(video)" :aspect-ratio="video.params.aspectRatio" />
            <span class="sequence-badge">{{ String(index + 1).padStart(2, '0') }}</span>
            <span class="format-badge">{{ isRealVideo(video) ? 'MP4' : '演示' }}</span>
            <span class="duration-badge">{{ formatDuration(video.params.duration) }}</span>
            <span class="play-overlay"><el-icon><VideoPlay /></el-icon></span>
          </button>
          <div class="video-body">
            <h2 class="video-title" :title="video.title">{{ video.title }}</h2>
            <p class="video-place">{{ [video.params.city, video.params.scenic].filter((value, index, array) => value && array.indexOf(value) === index).join(' · ') || '未设置地点' }}</p>
            <div class="video-specs" :title="outputLabel(video.params)">
              <span>{{ video.params.aspectRatio || '16:9' }}</span><span>{{ videoDimensions(video) }}</span>
              <el-tag v-if="video.status === 'running' || composing === video.id" type="warning" size="small" effect="light">更新中</el-tag>
              <el-tag v-else-if="video.renderOutdated" type="warning" size="small" effect="light">旧版待更新</el-tag>
            </div>
            <div class="video-meta"><span>第 {{ index + 1 }} 个项目</span><time :datetime="video.createdAt">创建于 {{ formatProjectTime(video.createdAt) }}</time></div>
            <div class="video-actions">
              <el-button :icon="CaretRight" @click="openBrowserPreview(video.id)">预览</el-button>
              <el-button type="primary" :icon="Download" :loading="exporting === video.id" :disabled="!!exporting && exporting !== video.id" @click="download(video)">{{ isRealVideo(video) ? '下载 MP4' : '导出视频' }}</el-button>
              <el-dropdown trigger="click" @command="moreAction($event, video)">
                <el-button :icon="MoreFilled" class="more-button" :aria-label="`更多操作 ${video.title}`">更多</el-button>
                <template #dropdown><el-dropdown-menu>
                  <el-dropdown-item command="local" :icon="VideoPlay" :disabled="!taskStore.backendReady || !!localPlaying">本机播放</el-dropdown-item>
                  <el-dropdown-item command="edit" :icon="Edit" :disabled="video.status === 'running'">编辑分镜</el-dropdown-item>
                  <el-dropdown-item command="compose" :icon="Film" :disabled="!!composing || video.status === 'running'">仅重新合成</el-dropdown-item>
                  <el-dropdown-item command="delete" :icon="Delete" divided :disabled="video.status === 'running'" class="delete-video-option">删除项目与成片</el-dropdown-item>
                </el-dropdown-menu></template>
              </el-dropdown>
            </div>
          </div>
        </article>
      </div>
    </section>
    <el-dialog v-model="previewVisible" :title="previewTask?.title" width="min(880px, 94vw)" destroy-on-close class="browser-preview-dialog" @close="pauseBrowserPreview">
      <div v-if="previewTask" class="browser-preview">
        <template v-if="isRealVideo(previewTask) && !previewFailed">
          <video :key="previewTask.id + previewTask.videoUrl" :src="previewTask.videoUrl" controls playsinline preload="auto" class="browser-player" @volumechange="syncNativeVolume" @error="previewFailed = true" />
          <div class="preview-volume-bar"><el-icon :size="18" class="volume-icon"><Headset /></el-icon><el-slider v-model="previewVolume" :min="0" :max="100" :step="1" class="preview-volume-slider" aria-label="预览音量" /></div>
        </template>
        <div v-else class="preview-missing">{{ previewFailed ? '视频加载失败，请检查后端连接或视频文件。' : '当前成片没有可预览的 MP4 文件，可导出视频后查看。' }}</div>
      </div>
      <template #footer><el-button @click="previewVisible = false">关闭</el-button><el-button v-if="previewTask" type="primary" :icon="Download" :loading="exporting === previewTask.id" @click="download(previewTask)">下载视频</el-button></template>
    </el-dialog>
  </div>
</template>

<style scoped>
.videos-heading { display: flex; align-items: center; justify-content: space-between; flex-wrap: wrap; gap: 14px; }
.videos-heading h1 { display: flex; align-items: center; gap: 10px; font-size: 20px; margin: 0; }
.videos-heading p { margin: 6px 0 0; color: var(--muted); font-size: 13px; line-height: 1.6; }
.total-badge { font-size: 12px; padding: 3px 9px; border-radius: 20px; color: var(--primary); background: var(--primary-soft); font-weight: 500; }
.collection-toolbar { display: flex; align-items: center; flex-wrap: wrap; gap: 12px; padding-bottom: 18px; }
.video-search { width: 320px; max-width: 100%; }
.time-sort-select { width: 230px; max-width: 100%; }
.collection-count { margin-left: auto; color: var(--muted); font-size: 12px; }
.video-grid { display: grid; grid-template-columns: repeat(auto-fill, minmax(300px, 1fr)); gap: 18px; }
.video-item { min-width: 0; display: flex; flex-direction: column; overflow: hidden; border: 1px solid var(--line); border-radius: 10px; background: #fff; transition: box-shadow .2s, border-color .2s; }
.video-item:hover { border-color: #b7cfca; box-shadow: 0 5px 18px rgba(25,57,52,.07); }
.video-cover { position: relative; width: 100%; padding: 0; display: block; aspect-ratio: 16 / 9; border: none; background: #172126; cursor: pointer; overflow: hidden; }
.video-cover:focus-visible { outline: 3px solid var(--primary); outline-offset: -3px; }
.sequence-badge, .format-badge, .duration-badge { position: absolute; z-index: 1; padding: 4px 8px; font-size: 12px; background: rgba(15,24,27,.7); color: #fff; border-radius: 5px; }
.sequence-badge { top: 12px; left: 12px; min-width: 30px; font-weight: 600; font-variant-numeric: tabular-nums; }
.format-badge { top: 12px; right: 12px; font-size: 11px; }
.duration-badge { right: 12px; bottom: 12px; font-variant-numeric: tabular-nums; }
.play-overlay { position: absolute; inset: 0; margin: auto; width: 46px; height: 46px; border: 1px solid rgba(255,255,255,.4); border-radius: 50%; background: rgba(15,24,27,.6); color: #fff; font-size: 22px; display: flex; align-items: center; justify-content: center; pointer-events: none; transition: background .2s; }
.video-cover:hover .play-overlay { background: var(--primary); }
.video-body { flex: 1; display: flex; flex-direction: column; padding: 16px; }
.video-title { margin: 0; min-height: 44px; font-size: 15px; font-weight: 600; line-height: 22px; overflow: hidden; display: -webkit-box; -webkit-line-clamp: 2; -webkit-box-orient: vertical; overflow-wrap: anywhere; }
.video-place { margin: 6px 0 12px; font-size: 12px; color: var(--muted); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.video-specs { display: flex; flex-wrap: wrap; align-items: center; gap: 6px; font-size: 11px; }
.video-specs > span { padding: 4px 7px; background: #f2f5f6; border-radius: 5px; color: #51656d; }
.video-meta { display: flex; align-items: center; justify-content: space-between; flex-wrap: wrap; gap: 4px 8px; margin: 12px 0 14px; color: var(--muted); font-size: 11px; line-height: 1.6; }
.video-actions { display: flex; align-items: center; gap: 8px; margin-top: auto; padding-top: 14px; border-top: 1px solid #edf1f2; }
.video-actions :deep(.el-button + .el-button) { margin-left: 0; }
.video-actions :deep(.el-button) { padding: 8px 10px; }
.video-actions :deep(.el-dropdown) { margin-left: auto; }
.browser-preview { display: flex; flex-direction: column; gap: 10px; align-items: stretch; }
.browser-player { width: 100%; max-height: 68vh; background: #101516; border-radius: 8px; display: block; }
.preview-missing { color: var(--muted); font-size: 14px; padding: 40px 0; text-align: center; }
.preview-volume-bar { display: flex; align-items: center; gap: 10px; width: 100%; }
.volume-icon { color: var(--muted); flex: 0 0 auto; }
.preview-volume-slider { flex: 1; width: auto; margin: 0; }
.empty-tip p { margin: 0 0 16px; }
@media (max-width: 900px) { .video-grid { grid-template-columns: repeat(auto-fill, minmax(260px, 1fr)); } .video-actions :deep(.el-button) { padding: 8px; } }
@media (max-width: 720px) { .video-grid { grid-template-columns: minmax(0, 1fr); } .video-search { width: 100%; } .video-collection { padding: 14px; } .collection-count { margin-left: 0; } }
</style>

<style>
.el-dropdown-menu__item.delete-video-option { color: #b42318; }
</style>
