<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Check, Film, Refresh } from '@element-plus/icons-vue'
import { useTaskStore } from '@/stores/tasks'
import SceneThumb from '@/components/SceneThumb.vue'
import StageProgress from '@/components/StageProgress.vue'
import StatusTag from '@/components/StatusTag.vue'
import { emotions } from '@/utils/mock'
import { checkShot, highestSeverity } from '@/utils/safety'
import { fetchAssetCatalog, useLibraryAsset, useStoryboardAsset, selectCandidateImage } from '@/api/modules'
import ImageOriginTag from '@/components/ImageOriginTag.vue'
import { mapAsset } from '@/stores/assets'
import type { AssetItem, StoryboardShot } from '@/types'
import { outputLabel, outputStyle } from '@/utils/videoOutput'

const route = useRoute()
const router = useRouter()
const taskStore = useTaskStore()

const editableTasks = computed(() => taskStore.tasks.filter((t) => t.shots.length || t.status === 'completed'))
const selectedId = ref<string>((route.params.id as string) || editableTasks.value[0]?.id || '')
const task = computed(() => taskStore.findTask(selectedId.value) ?? editableTasks.value[0] ?? null)
const editing = ref<StoryboardShot[]>([])
const originalShots = ref<StoryboardShot[]>([])
const selectedSeq = ref(1)
const rebuildingPlan = ref(false)
const generatingScene = ref(false)
const canEdit = computed(() => Boolean(task.value?.shots.length)
  && !['running', 'pending'].includes(task.value?.status || '') && !rebuildingPlan.value)

const selectedShot = computed(() => editing.value.find((s) => s.seq === selectedSeq.value) ?? editing.value[0] ?? null)
const selectedFindings = computed(() => (selectedShot.value ? checkShot(selectedShot.value) : []))
const selectedSeverity = computed(() => highestSeverity(selectedFindings.value))
const saving = ref(false)
const imagePickerOpen = ref(false)
const libraryImages = ref<AssetItem[]>([])
const libraryPage = ref(1)
const libraryOrigin = ref<'' | 'REAL' | 'AI'>('')
const libraryLicense = ref<'' | 'UNREVIEWED' | 'REVIEWED' | 'BLOCKED'>('')
const libraryTotal = ref(0)
const libraryLoading = ref(false)
let libraryRequestNumber = 0
const replacingImage = ref(false)
const actionsBusy = computed(() => !canEdit.value || saving.value || replacingImage.value || generatingScene.value)
const canGenerateScene = computed(() => task.value?.params.videoProvider !== 'local')
const hasUnsavedChanges = computed(() => editing.value.length !== originalShots.value.length
  || editing.value.some((shot) => {
    const original = originalShots.value.find((item) => item.id === shot.id)
    return !original || shot.visual !== original.visual || shot.script !== original.script
      || shot.voiceover !== original.voiceover || shot.emotion !== original.emotion
      || shot.duration !== original.duration || shot.music !== original.music
      || shot.cameraMovement !== original.cameraMovement
      || shot.shotType !== original.shotType || shot.generationPrompt !== original.generationPrompt
      || shot.subtitle !== original.subtitle
  }))

const previewMode = ref<'image' | 'video'>('image')
const previewPanel = ref<HTMLDivElement | null>(null)
const videoPreviewFailed = ref(false)
const selectedShotHasChanges = computed(() => {
  const shot = selectedShot.value
  if (!shot) return false
  const original = originalShots.value.find((item) => item.id === shot.id)
  return !original || shot.visual !== original.visual || shot.script !== original.script
    || shot.voiceover !== original.voiceover || shot.emotion !== original.emotion
    || shot.duration !== original.duration || shot.music !== original.music
    || shot.cameraMovement !== original.cameraMovement
      || shot.shotType !== original.shotType || shot.generationPrompt !== original.generationPrompt
      || shot.subtitle !== original.subtitle
})
const videoMissingMessage = computed(() => task.value?.params.videoProvider === 'local'
  ? '当前项目使用图片合成，暂无单镜头视频，可查看图片预览和最终成片。'
  : '当前镜头视频尚未生成或待更新，请点击“重新生成当前分镜视频”。')

const planTimes = computed(() => {
  let elapsed = 0
  return new Map(editing.value.map(shot => {
    const start = elapsed
    elapsed += Math.max(1, Math.round(shot.duration || 0))
    const time = (seconds: number) => `${Math.floor(seconds / 60).toString().padStart(2, '0')}:${(seconds % 60).toString().padStart(2, '0')}`
    return [shot.id, `${time(start)}–${time(elapsed)}`]
  }))
})
const subtitleZh = computed({
  get: () => (selectedShot.value?.subtitle || '').split('||')[0] || '',
  set: (value: string) => { if (selectedShot.value) selectedShot.value.subtitle = `${value}||${subtitleEn.value}` }
})
const subtitleEn = computed({
  get: () => (selectedShot.value?.subtitle || '').split('||')[1] || '',
  set: (value: string) => { if (selectedShot.value) selectedShot.value.subtitle = `${subtitleZh.value}||${value}` }
})
async function chooseCandidate(index: number) {
  if (!task.value || !selectedShot.value || actionsBusy.value) return
  const taskId = task.value.id
  const shotId = selectedShot.value.id
  if (hasUnsavedChanges.value && !(await save())) return
  replacingImage.value = true
  try {
    await selectCandidateImage(shotId, index)
    if (await taskStore.ensureDetail(taskId)) ElMessage.success('候选图片已选用，可重新生成当前镜头视频')
    else ElMessage.warning('图片已选用，请刷新页面查看')
  } catch (error: any) { ElMessage.error(error?.response?.data?.message || error?.message || '候选图片选用失败') }
  finally { replacingImage.value = false }
}
function exportStoryboard() {
  if (!task.value) return
  const document = {title: task.value.title, params: task.value.params, storyboard: editing.value, rag_sources: task.value.ragSources || []}
  const url = URL.createObjectURL(new Blob([JSON.stringify(document, null, 2)], {type: 'application/json;charset=utf-8'}))
  const link = window.document.createElement('a'); link.href = url; link.download = `${task.value.title}-分镜.json`; link.click()
  setTimeout(() => URL.revokeObjectURL(url), 1000)
}

function syncEditing() {
  const current = task.value
  editing.value = current ? current.shots.map((s) => ({ ...s })) : []
  originalShots.value = current ? current.shots.map((s) => ({ ...s })) : []
  if (!editing.value.some((s) => s.seq === selectedSeq.value) && editing.value[0]) {
    selectedSeq.value = editing.value[0].seq
  }
}

watch(() => [task.value?.id, task.value?.shots], syncEditing, { immediate: true })
watch(
  () => route.params.id,
  (value) => {
    if (value) {
      selectedId.value = String(value)
      taskStore.ensureDetail(String(value))
    }
  }
)
watch(selectedId, (value) => {
  if (value) taskStore.ensureDetail(value)
}, { immediate: true })
watch(selectedShot, () => {
  pausePreviewMedia()
  videoPreviewFailed.value = false
})
watch(previewMode, pausePreviewMedia)

function selectTask(id: string) {
  selectedId.value = id
  router.replace({ name: 'storyboard', params: { id } })
}

function serialLabel(item: { id: string }) {
  const index = editableTasks.value.findIndex((entry) => entry.id === item.id)
  return index >= 0 ? `第 ${index + 1} 个项目` : '当前项目'
}

async function save(): Promise<boolean> {
  if (!task.value || !canEdit.value || saving.value) return false
  const manualVoiceChanged = editing.value.some((shot) => {
    const original = originalShots.value.find((item) => item.id === shot.id)
    return original && original.voiceover !== shot.voiceover
      && /_custom_voice_/i.test(shot.voicePath || '')
  })
  for (const shot of editing.value) {
    const findings = checkShot(shot)
    if (findings.some((f) => f.severity === 'high')) {
      ElMessage.error(`镜头 ${shot.seq} 存在违规内容，已拦截保存`)
      return false
    }
  }
  saving.value = true
  const saved = await taskStore.saveShots(task.value.id, editing.value)
  saving.value = false
  if (!saved) {
    ElMessage.error('分镜保存失败，请确认后端已重启')
    return false
  }
  syncEditing()
  ElMessage.success('分镜已保存并通过合规校验')
  if (manualVoiceChanged) {
    ElMessage.warning('已保留手动上传的配音；台词修改不会替换该音频，请上传对应的新配音')
  }
  return true
}

function syncScriptToVoiceover() {
  if (!selectedShot.value) return
  if (task.value?.params.voiceLanguage === 'en') {
    const english = selectedShot.value.subtitle?.split('||')[1]?.trim()
    if (!english) {
      ElMessage.warning('当前分镜没有英文字幕，请直接填写英文配音台词')
      return
    }
    selectedShot.value.voiceover = english
    return
  }
  selectedShot.value.voiceover = selectedShot.value.script
}

async function rebuildStoryboardPlan() {
  if (!task.value || actionsBusy.value) return
  const taskId = task.value.id
  try {
    await ElMessageBox.confirm('将重做整套分镜方案，覆盖所有镜头的文案、手动选图和原分镜记录。已生成的成片会保留，但需要重新生成镜头视频。确定继续？', '重做整套分镜方案', {
      type: 'warning', confirmButtonText: '确认重做', cancelButtonText: '取消'
    })
  } catch {
    return
  }
  rebuildingPlan.value = true
  try {
    const next = await taskStore.rebuildStoryboardPlan(taskId)
    if (!next) return
    syncEditing()
    ElMessage.success('整套分镜方案已重做，请检查后更新成片')
  } catch (error: any) {
    ElMessage.error(error?.response?.data?.message || error?.message || '分镜方案重做失败')
  } finally {
    rebuildingPlan.value = false
  }
}

async function regenerateCurrentScene() {
  if (!task.value || !selectedShot.value || actionsBusy.value || !canGenerateScene.value) return
  const taskId = task.value.id
  const shotId = selectedShot.value.id
  if (hasUnsavedChanges.value && !(await save())) return
  generatingScene.value = true
  try {
    const { ok, refreshed } = await taskStore.regenerateSceneVideo(taskId, shotId)
    if (ok) {
      if (refreshed) {
        if (task.value?.id === taskId && selectedShot.value?.id === shotId) previewMode.value = 'video'
        ElMessage.success('当前分镜视频已更新，点击“更新成片”完成拼接')
      } else {
        ElMessage.warning('当前分镜视频已生成，预览刷新失败，请刷新页面后更新成片')
      }
    } else {
      ElMessage.error(taskStore.findTask(taskId)?.error || '当前分镜视频生成失败')
    }
  } finally {
    generatingScene.value = false
  }
}

async function renderVideo() {
  if (!task.value || actionsBusy.value) return
  if (hasUnsavedChanges.value && !(await save())) return
  taskStore.renderVideoForTask(task.value.id)
  ElMessage.info('正在更新成片，将复用未变更的镜头视频')
}

async function composeOnly() {
  if (!task.value || actionsBusy.value) return
  if (hasUnsavedChanges.value) {
    ElMessage.warning('请先保存分镜；内容变化后应选择“更新成片”')
    return
  }
  const ok = await taskStore.composeVideoForTask(task.value.id)
  if (ok) ElMessage.success('现有素材重新合成完成')
  else ElMessage.error(taskStore.findTask(task.value.id)?.error || '现有素材不完整，无法直接合成')
}

function pausePreviewMedia() {
  previewPanel.value?.querySelectorAll<HTMLMediaElement>('video, audio').forEach(media => media.pause())
}

function onPreviewMediaPlay(event: Event) {
  previewPanel.value?.querySelectorAll<HTMLMediaElement>('video, audio').forEach(media => {
    if (media !== event.target) media.pause()
  })
}

function imageReviewLabel(asset: AssetItem) {
  if (asset.license === 'blocked') return { text: '受限', type: 'danger' as const }
  if (asset.reviewed) return { text: '已审核', type: 'success' as const }
  return { text: '未审核', type: 'warning' as const }
}

function canChooseImage(asset: AssetItem) {
  return asset.available !== false && asset.license !== 'blocked'
    && (/^\d+$/.test(asset.id) || (asset.id.startsWith('rag:') && asset.url?.startsWith('/rag-assets/')))
}

async function loadLibraryImages() {
  const request = ++libraryRequestNumber
  libraryLoading.value = true
  try {
    const catalog = await fetchAssetCatalog({ page: libraryPage.value - 1, size: 24, type: 'image', license: libraryLicense.value, origin: libraryOrigin.value })
    if (request !== libraryRequestNumber) return
    libraryImages.value = catalog.items.map(mapAsset)
    libraryTotal.value = catalog.total
  } catch {
    if (request !== libraryRequestNumber) return
    libraryImages.value = []
    libraryTotal.value = 0
    ElMessage.error('素材库图片加载失败')
  } finally {
    if (request === libraryRequestNumber) libraryLoading.value = false
  }
}

async function openAssetPicker() {
  if (actionsBusy.value) return
  if (hasUnsavedChanges.value && !(await save())) return
  imagePickerOpen.value = true
  if (libraryPage.value !== 1) libraryPage.value = 1
  else await loadLibraryImages()
}

async function chooseLibraryImage(asset: AssetItem) {
  if (!selectedShot.value || !task.value || !canEdit.value || replacingImage.value || !canChooseImage(asset)) return
  const storyboardId = selectedShot.value.id
  const taskId = task.value.id
  replacingImage.value = true
  try {
    if (asset.id.startsWith('rag:')) await useLibraryAsset(storyboardId, asset.url!)
    else await useStoryboardAsset(storyboardId, asset.id)
    const refreshed = await taskStore.ensureDetail(taskId)
    imagePickerOpen.value = false
    previewMode.value = 'image'
    if (refreshed) ElMessage.success(`图片已替换并保存（${imageReviewLabel(asset).text}）；可生成当前分镜视频或直接更新成片`)
    else ElMessage.warning('图片已替换并保存，预览刷新失败，请刷新页面查看')
  } catch (error: any) {
    ElMessage.error(error?.response?.data?.message || '图片替换失败，请检查素材文件或重启后端后重试')
  } finally {
    replacingImage.value = false
  }
}

watch(libraryPage, () => { if (imagePickerOpen.value) void loadLibraryImages() })
watch([libraryOrigin, libraryLicense], () => {
  if (libraryPage.value !== 1) libraryPage.value = 1
  else if (imagePickerOpen.value) void loadLibraryImages()
})

onBeforeUnmount(pausePreviewMedia)
</script>

<template>
  <div class="page">
    <div v-if="!task" class="band">
      <div class="empty-tip">
        <p>暂无已完成任务，先创建一个生成任务</p>
        <el-button type="primary" @click="router.push('/generate')">前往生成配置</el-button>
      </div>
    </div>
    <template v-else>
      <section class="band">
        <div class="band-title">
          <div>
            <h2>{{ task.title }}</h2>
            <p class="sub">{{ serialLabel(task) }} · {{ task.params.city }} {{ task.params.scenic }} · {{ task.params.style }}</p>
          </div>
          <div class="toolbar">
            <el-select :model-value="task.id" class="task-select" filterable placeholder="搜索并选择项目" popper-class="project-picker-popup" @change="selectTask">
              <el-option v-for="(item, index) in editableTasks" :key="item.id" :label="`${index + 1}. ${item.title}`" :value="item.id">
                <span class="project-option-number">{{ index + 1 }}</span>
                <span class="project-option-title">{{ item.title }}</span>
              </el-option>
            </el-select>
            <el-button @click="exportStoryboard">导出分镜 JSON</el-button>
            <StatusTag :status="task.status" />
            <el-tag v-if="task.renderOutdated" type="warning" effect="light">旧成片待更新</el-tag>
            <el-button type="primary" :icon="Film" :disabled="actionsBusy" @click="renderVideo">更新成片</el-button>
            <el-button :icon="Film" :disabled="actionsBusy" @click="composeOnly">仅重新合成</el-button>
            <el-dropdown :disabled="actionsBusy" @command="rebuildStoryboardPlan">
              <el-button :disabled="actionsBusy" :loading="rebuildingPlan">更多操作</el-button>
              <template #dropdown>
                <el-dropdown-menu><el-dropdown-item command="rebuild" class="rebuild-plan-action">重做整套分镜方案</el-dropdown-item></el-dropdown-menu>
              </template>
            </el-dropdown>
          </div>
        </div>
        <div v-if="task.jobType === 'WORKBENCH_SCENE_MEDIA'" class="scene-progress">
          <p>{{ task.stageLabel }}</p>
          <el-progress :percentage="task.progress" :status="task.error || task.status === 'failed' ? 'exception' : task.status === 'completed' ? 'success' : undefined" />
        </div>
        <StageProgress v-else :stage="task.stage" :status="task.status" :progress="task.progress" />
        <p class="sub">生成当前分镜只更新所选镜头；更新成片会复用其他有效片段，并生成缺失或已修改的镜头视频。</p>
      </section>

      <section v-if="task.shots.length" class="band">
        <div class="band-title">
          <div>
            <h2>分镜在线预览</h2>
            <p class="sub">共 {{ task.shots.length }} 个镜头 · 点击镜头进入编辑，时间码为分镜计划</p>
          </div>
        </div>
        <div class="timeline">
          <button
            v-for="shot in task.shots"
            :key="shot.id"
            type="button"
            class="timeline-item"
            :class="{ active: shot.seq === selectedSeq }"
            @click="selectedSeq = shot.seq"
          >
            <div class="timeline-index">{{ shot.seq }}</div>
            <img v-if="shot.imageUrl" :src="shot.imageUrl" class="timeline-img" alt="" />
            <SceneThumb v-else :scene-key="shot.sceneKey" class="timeline-thumb" />
            <div class="timeline-meta">
              <span>{{ shot.shotType || '正片' }} · {{ shot.duration }}s</span>
              <span>{{ planTimes.get(shot.id) || `${shot.startTime}–${shot.endTime}` }}</span>
              <strong v-if="shot.videoUrl">视频已生成</strong>
              <strong v-else-if="shot.imageUrl">图片就绪</strong>
            </div>
          </button>
        </div>
      </section>

      <section v-if="selectedShot?.candidateImages?.length" class="band">
        <div class="band-title"><div><h2>当前镜头候选配图</h2><p class="sub">上传的参考图片优先展示，其他图片按相似度排列；点击选用后将保存到当前项目。</p></div></div>
        <div class="candidate-grid">
          <article v-for="(image, index) in selectedShot.candidateImages" :key="index" class="candidate-card">
            <el-image :src="image.image_url" :preview-src-list="[image.image_url]" fit="contain" preview-teleported />
            <p>{{ image.source === 'user' ? '用户上传' : `Pexels · ${Math.round((image.score || 0) * 100)}%` }} · {{ image.alt || image.query }}</p>
            <p v-if="image.photographer">摄影：{{ image.photographer }} <a v-if="image.url" :href="image.url" target="_blank" rel="noopener noreferrer">原图页面</a></p>
            <el-button size="small" :disabled="actionsBusy" :loading="replacingImage" @click="chooseCandidate(index)">选用图片</el-button>
          </article>
        </div>
      </section>
      <section v-if="task.ragSources?.length" class="band">
        <el-collapse><el-collapse-item title="生成参考资料"><article v-for="(source, index) in task.ragSources" :key="index" class="rag-source"><strong>{{ source.material_name }}</strong><el-tag size="small">{{ source.scene_type }}</el-tag><p>{{ source.snippet }}</p></article></el-collapse-item></el-collapse>
      </section>

      <section class="band">
        <div class="band-title">
          <div>
            <h2>镜头编辑</h2>
            <p class="sub">{{ outputLabel(task?.params) }}</p>
            <p class="sub">画面描述、英文提示词和已选图片用于生成镜头视频；中英文字幕可独立编辑，修改配音后请同步检查字幕。生成前会自动保存编辑。</p>
          </div>
          <el-button type="primary" :icon="Check" :disabled="actionsBusy" :loading="saving" @click="save">保存分镜</el-button>
        </div>
        <div v-if="!canEdit" class="empty-tip">{{ rebuildingPlan ? '正在重做整套分镜方案，请等待完成' : '任务正在处理，请等待完成后编辑' }}</div>
        <div v-else-if="selectedShot" class="editor-grid">
          <div class="shot-fields">
            <div class="field-row"><label>镜头类型 · {{ planTimes.get(selectedShot.id) }}</label><el-select v-model="selectedShot.shotType" class="full-select"><el-option v-for="role in ['片头', '正片', '片尾']" :key="role" :label="role" :value="role" /></el-select></div>
            <div class="field-row"><label>英文视频生成提示词</label><el-input v-model="selectedShot.generationPrompt" type="textarea" :rows="3" placeholder="描述画面主体、构图、风格、运镜和光线" /></div>
            <div class="field-row">
              <label>画面描述</label>
              <el-input v-model="selectedShot.visual" type="textarea" :rows="3" resize="none" />
            </div>
            <div class="field-row">
              <label>{{ selectedShot.shotType === '片头' || selectedShot.shotType === '片尾' ? '文案与标题卡文字' : '文案' }}</label>
              <el-input v-model="selectedShot.script" type="textarea" :rows="2" resize="none" />
            </div>
            <div class="field-row">
              <div class="field-label">
                <label>配音台词（{{ task?.params.voiceLanguage === 'en' ? '英文' : '中文' }}）</label>
                <el-button link type="primary" size="small" @click="syncScriptToVoiceover">{{ task?.params.voiceLanguage === 'en' ? '使用英文字幕作为台词' : '使用文案作为台词' }}</el-button>
              </div>
              <el-input v-model="selectedShot.voiceover" type="textarea" :rows="2" resize="none" />
            </div>
            <div class="field-row"><label>中文字幕</label><el-input v-model="subtitleZh" type="textarea" :rows="2" /></div>
            <div class="field-row"><label>英文字幕</label><el-input v-model="subtitleEn" type="textarea" :rows="2" /></div>
            <div class="field-row">
              <label>情绪</label>
              <el-select v-model="selectedShot.emotion" class="full-select">
                <el-option v-for="emotion in emotions" :key="emotion" :label="emotion" :value="emotion" />
              </el-select>
            </div>
            <div class="field-row">
              <label>{{ selectedShot.seq === 1 ? '全片配乐建议（首镜头）' : '当前镜头配乐建议' }}</label>
              <el-input v-model="selectedShot.music" type="textarea" :rows="2" resize="none"
                :disabled="task?.params.musicProvider === 'none' || selectedShot.seq !== 1"
                placeholder="阶段二的配乐建议；创建时填写的背景音乐描述优先" />
            </div>
            <div class="field-row">
              <label>镜头时长（秒）</label>
              <el-input-number v-model="selectedShot.duration" :min="2" :max="180" class="full-select" />
            </div>
            <div class="field-row">
              <label>镜头运动</label>
              <el-input v-model="selectedShot.cameraMovement" maxlength="300" placeholder="例如：缓慢推进、跟随主体；留空采用自然运镜" />
            </div>
            <div v-if="selectedFindings.length" class="safety-box" :class="`severity-${selectedSeverity}`">
              <strong>内容安全提示</strong>
              <p v-for="finding in selectedFindings" :key="finding.rule">{{ finding.rule }}：命中“{{ finding.matched }}”，{{ finding.suggestion }}</p>
            </div>
          </div>

          <div ref="previewPanel" class="preview-panel" :style="outputStyle(task?.params)">
            <div class="preview-heading">
              <strong>镜头 {{ selectedShot.seq }} 预览</strong>
              <el-radio-group v-model="previewMode" size="small" aria-label="预览类型">
                <el-radio-button value="image">图片预览</el-radio-button>
                <el-radio-button value="video">视频预览</el-radio-button>
              </el-radio-group>
            </div>
            <template v-if="previewMode === 'image'">
              <div class="preview-screen">
                <el-image v-if="selectedShot.imageUrl" :key="selectedShot.imageUrl"
                  :src="selectedShot.imageUrl" :preview-src-list="[selectedShot.imageUrl]"
                  :alt="`镜头 ${selectedShot.seq} 已保存图片`" fit="contain"
                  preview-teleported hide-on-click-modal class="preview-img">
                  <template #error><div class="preview-empty">图片加载失败，请检查素材文件或重新选用图片。</div></template>
                </el-image>
                <div v-else class="preview-empty">当前镜头暂无已保存图片，可从素材库选用图片或重新生成。</div>
              </div>
              <p v-if="selectedShot.imageUrl" class="preview-note"><ImageOriginTag :origin="selectedShot.imageOrigin" /> 点击图片可放大查看。{{ selectedShot.imageUserSelected ? '手动选图已保存，修改文案后会继续保留。' : '当前显示已保存的镜头图片。' }}</p>
            </template>
            <template v-else>
              <div class="preview-screen">
                <video v-if="selectedShot.videoUrl && !videoPreviewFailed" :key="selectedShot.videoUrl"
                  :src="selectedShot.videoUrl" :poster="selectedShot.imageUrl || undefined"
                  controls playsinline preload="metadata" class="preview-video"
                  :aria-label="`镜头 ${selectedShot.seq} 视频预览`"
                  @play="onPreviewMediaPlay" @error="videoPreviewFailed = true" />
                <div v-else class="preview-empty">{{ videoPreviewFailed ? '视频加载失败，请检查视频文件或重新生成。' : videoMissingMessage }}</div>
              </div>
              <p v-if="selectedShot.videoUrl && !videoPreviewFailed" class="preview-note">播放当前镜头的视频片段及其原声。旁白和全片配乐可在下方试听，合成效果以成片为准。</p>
              <p v-if="selectedShot.videoUrl && selectedShotHasChanges" class="preview-stale">当前镜头有未保存修改，视频显示的是上次生成的片段。</p>
            </template>
            <div v-if="selectedShot.voiceover || selectedShot.script" class="preview-caption">
              <span>当前台词</span>
              <p>{{ selectedShot.voiceover || selectedShot.script }}</p>
            </div>
            <div v-if="selectedShot.voiceUrl" class="audio-track">
              <span>当前镜头配音</span>
              <audio :src="selectedShot.voiceUrl" controls preload="metadata" class="audio-player" @play="onPreviewMediaPlay" />
            </div>
            <div v-if="task.params.musicProvider !== 'none' && selectedShot.musicUrl" class="audio-track">
              <span>全片背景音乐</span>
              <audio :src="selectedShot.musicUrl" controls preload="metadata" class="audio-player" @play="onPreviewMediaPlay" />
            </div>
            <div class="watermark-box">
              <div class="watermark-head"><span>水印与授权</span></div>
              <div class="muted">此处没有逐镜验证结果。请在合规中心上传当前图片检测水印，并核验素材来源。</div>
            </div>
            <div class="shot-actions">
              <el-button size="small" :disabled="actionsBusy" @click="openAssetPicker">从素材库更换图片</el-button>
              <el-button size="small" type="primary" plain :icon="Refresh" :loading="generatingScene"
                :disabled="actionsBusy || !canGenerateScene" @click="regenerateCurrentScene">重新生成当前分镜视频</el-button>
            </div>
            <p v-if="!canGenerateScene" class="preview-note">当前项目使用图片合成，可直接点击“更新成片”。</p>
          </div>
        </div>
      </section>
      <el-dialog v-model="imagePickerOpen" title="从素材库选择图片" width="720px">
        <p class="muted">可选用上传、AI 生成和内置素材库图片；选用后自动保存。未审核图片也可选用，审核状态保持原值。</p>
        <div class="library-filters">
          <el-radio-group v-model="libraryOrigin" aria-label="图片分区"><el-radio-button value="">全部图片</el-radio-button><el-radio-button value="REAL">实拍图片</el-radio-button><el-radio-button value="AI">AI 图片</el-radio-button></el-radio-group>
          <el-select v-model="libraryLicense" aria-label="图片审核状态" class="library-review-filter">
            <el-option label="全部审核状态" value="" />
            <el-option label="未审核" value="UNREVIEWED" />
            <el-option label="已审核" value="REVIEWED" />
            <el-option label="受限" value="BLOCKED" />
          </el-select>
        </div>
        <div v-loading="libraryLoading" class="library-image-grid">
          <div v-for="asset in libraryImages" :key="asset.id" class="library-image-card">
            <el-image v-if="asset.url" :src="asset.url" :alt="asset.name" fit="cover" class="library-image"
              :preview-src-list="[asset.url]" preview-teleported lazy />
            <strong :title="asset.name">{{ asset.name }}</strong>
            <div class="library-image-tags">
              <ImageOriginTag :origin="asset.imageOrigin" />
              <el-tag :type="imageReviewLabel(asset).type" size="small">{{ imageReviewLabel(asset).text }}</el-tag>
            </div>
            <span class="muted">{{ asset.licenseMeta.source }}</span>
            <el-button size="small" type="primary" :disabled="replacingImage || !canChooseImage(asset)"
              @click="chooseLibraryImage(asset)">{{ asset.license === 'blocked' ? '受限，不可选用' : asset.available === false ? '文件不可用' : '选用图片' }}</el-button>
          </div>
        </div>
        <p v-if="!libraryLoading && !libraryImages.length" class="muted">暂无符合条件的图片，可调整筛选条件或到素材库上传。</p>
        <el-pagination v-if="libraryTotal > 24" v-model:current-page="libraryPage" :page-size="24"
          :total="libraryTotal" layout="total, prev, pager, next" />
      </el-dialog>
    </template>
  </div>
</template>

<style scoped>
.candidate-grid { display: grid; grid-template-columns: repeat(auto-fill, minmax(180px, 1fr)); gap: 16px; }
.candidate-card { border: 1px solid var(--line); border-radius: 8px; padding: 12px; }
.candidate-card .el-image { width: 100%; height: 130px; }
.candidate-card p { font-size: 12px; line-height: 1.6; overflow-wrap: anywhere; }
.rag-source { padding: 8px 0; border-bottom: 1px solid var(--line); }
.rag-source .el-tag { margin-left: 12px; }
.rag-source p { line-height: 1.7; }

.library-filters { display: flex; flex-wrap: wrap; align-items: center; justify-content: space-between; gap: 12px; margin-bottom: 14px; }
.library-review-filter { width: 150px; }
.library-image-grid { display: grid; grid-template-columns: repeat(auto-fill, minmax(150px, 1fr)); gap: 12px; max-height: 52vh; overflow-y: auto; margin-bottom: 16px; }
.library-image-card { display: flex; flex-direction: column; gap: 6px; border: 1px solid var(--line); border-radius: 8px; padding: 8px; }
.library-image { width: 100%; height: 100px; border-radius: 4px; }
.library-image-tags { display: flex; flex-wrap: wrap; gap: 6px; }
.library-image-card strong, .library-image-card > span { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.task-select {
  width: 340px;
  max-width: 100%;
}

.band-title { flex-wrap: wrap; gap: 14px; }
.toolbar { min-width: 0; }
.scene-progress p { margin: 0 0 8px; font-size: 13px; color: var(--muted); }

.timeline {
  display: flex;
  gap: 12px;
  overflow-x: auto;
  padding-bottom: 6px;
}

.timeline-item {
  flex: 0 0 170px;
  position: relative;
  border: 1px solid var(--line);
  border-radius: 8px;
  padding: 0;
  background: #fff;
  cursor: pointer;
  overflow: hidden;
  text-align: left;
}

.timeline-item.active {
  border-color: var(--primary);
  box-shadow: 0 0 0 3px rgba(15, 118, 110, 0.14);
}

.timeline-index {
  position: absolute;
  top: 8px;
  left: 8px;
  z-index: 1;
  width: 24px;
  height: 24px;
  border-radius: 50%;
  background: rgba(15, 24, 27, 0.68);
  color: #fff;
  font-size: 12px;
  display: flex;
  align-items: center;
  justify-content: center;
}

.timeline-thumb,
.timeline-img {
  height: 96px;
  width: 100%;
  object-fit: cover;
  display: block;
}

.timeline-meta {
  display: flex;
  justify-content: space-between;
  gap: 8px;
  font-size: 12px;
  color: var(--muted);
  padding: 8px 10px;
}

.timeline-meta strong {
  color: var(--primary);
  font-weight: 600;
}

.editor-grid {
  display: grid;
  grid-template-columns: minmax(0, 1fr) minmax(320px, 380px);
  gap: 16px;
}

.shot-fields {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 12px 14px;
  align-content: start;
}

.field-row {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.field-row label {
  font-size: 12px;
  color: var(--muted);
}

.field-label {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.field-row:first-child {
  grid-column: 1 / -1;
}

.full-select {
  width: 100%;
}

.safety-box {
  grid-column: 1 / -1;
  border-radius: 8px;
  padding: 10px 12px;
  font-size: 12px;
}

.safety-box strong {
  display: block;
  margin-bottom: 4px;
}

.safety-box p {
  margin: 2px 0;
}

.safety-box.severity-high {
  background: #fdeae7;
  color: var(--danger);
}

.safety-box.severity-medium {
  background: #fdf1e0;
  color: var(--accent);
}

.preview-panel {
  border: 1px solid var(--line);
  border-radius: 8px;
  padding: 12px;
}

.preview-heading {
  display: flex;
  justify-content: space-between;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
  margin-bottom: 12px;
  font-size: 13px;
}

.preview-screen {
  position: relative;
  width: min(100%, var(--project-preview-width, 100%));
  margin: 0 auto;
  aspect-ratio: var(--project-aspect-ratio, 16 / 9);
  border-radius: 8px;
  overflow: hidden;
  background: #101516;
}

.preview-img,
.preview-video {
  height: 100%;
  width: 100%;
  object-fit: contain;
  display: block;
}

.preview-empty {
  display: flex;
  align-items: center;
  justify-content: center;
  height: 100%;
  padding: 20px;
  box-sizing: border-box;
  color: #d6e0e0;
  text-align: center;
  font-size: 13px;
  line-height: 1.6;
}

.preview-note,
.preview-stale {
  margin: 8px 0 12px;
  font-size: 12px;
  line-height: 1.6;
  color: var(--muted);
}

.preview-stale {
  padding: 8px;
  background: #fdf1e0;
  border-radius: 6px;
  color: #8b561a;
}

.preview-caption {
  margin: 12px 0;
  padding: 10px;
  border-radius: 6px;
  background: var(--primary-soft);
  font-size: 13px;
  line-height: 1.6;
}

.preview-caption > span {
  color: var(--muted);
  font-size: 12px;
}

.preview-caption p {
  margin: 4px 0 0;
  white-space: pre-wrap;
}

.audio-player {
  width: 100%;
  height: 34px;
  margin-bottom: 10px;
}

.audio-track > span {
  display: block;
  margin-bottom: 6px;
  color: var(--muted);
  font-size: 12px;
}

.watermark-box {
  background: var(--primary-soft);
  border-radius: 8px;
  padding: 10px 12px;
}

.watermark-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 6px;
  font-size: 13px;
  font-weight: 600;
}

.payload-text {
  font-size: 11px;
  word-break: break-all;
  color: var(--primary);
}

.shot-actions {
  display: flex;
  gap: 8px;
  margin-top: 12px;
  flex-wrap: wrap;
}

@media (max-width: 1100px) {
  .editor-grid {
    grid-template-columns: 1fr;
  }
}

@media (max-width: 720px) {
  .shot-fields {
    grid-template-columns: 1fr;
  }
  .field-row:first-child {
    grid-column: auto;
  }
}
</style>

<style>
.rebuild-plan-action { color: var(--el-color-danger); }
.project-picker-popup .el-select-dropdown__item {
  height: auto;
  min-height: 36px;
  max-width: min(560px, calc(100vw - 32px));
  padding: 9px 14px;
  line-height: 1.5;
  white-space: normal;
  display: flex;
  align-items: flex-start;
  gap: 10px;
}
.project-picker-popup .project-option-number { min-width: 24px; color: #6b7a80; font-variant-numeric: tabular-nums; }
.project-picker-popup .project-option-title { min-width: 0; overflow-wrap: anywhere; }
</style>
