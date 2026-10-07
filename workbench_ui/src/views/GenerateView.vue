<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { MagicStick, UploadFilled } from '@element-plus/icons-vue'
import type { AssetItem, GenerateParams, ImageOrigin, MediaOptions, VoiceOption } from '@/types'
import { fetchAssetCatalog, fetchMediaOptions } from '@/api/modules'
import { audiences, cities, scenicSites, styles, themes } from '@/utils/mock'
import { useTaskStore } from '@/stores/tasks'
import { mapAsset, useAssetStore } from '@/stores/assets'
import SceneThumb from '@/components/SceneThumb.vue'
import ImageOriginTag from '@/components/ImageOriginTag.vue'
import Stage2Materials from '@/components/Stage2Materials.vue'
import VideoTechnicalSettings from '@/components/VideoTechnicalSettings.vue'
import { checkText } from '@/utils/safety'
import { outputLabel, outputStyle } from '@/utils/videoOutput'
import { durationChoices } from '@/utils/videoDuration'
import { providerOptionLabel } from '@/utils/mediaProvider'

const router = useRouter()
const route = useRoute()
const taskStore = useTaskStore()
const assetStore = useAssetStore()
const sourceInput = ref('')
const uploadOrigin = ref<ImageOrigin>('UNKNOWN')
const uploadedAssets = ref<AssetItem[]>([])
const uploadingCount = ref(0)
const imagePickerOpen = ref(false)
const materialsExpanded = ref(false)
const libraryImages = ref<AssetItem[]>([])
const libraryPage = ref(1)
const libraryOrigin = ref<'' | 'REAL' | 'AI'>('')
const libraryTotal = ref(0)
const libraryLoading = ref(false)
const submitting = ref(false)
const referenceBusy = ref(false)
const scriptOnly = ref(false)
type AssetCategoryKey = 'city' | 'scenic'

const assetCategories: Array<{ key: AssetCategoryKey; label: string; description: string; options: string[] }> = [
  { key: 'city', label: '城市宣传', description: '介绍一座城市', options: cities },
  { key: 'scenic', label: '景区介绍', description: '聚焦一个景区', options: scenicSites.map((site) => site.name) }
]

const form = reactive<GenerateParams>({
  city: '杭州',
  scenic: '',
  theme: '综合',
  audience: '年轻人',
  style: '唯美抒情',
  duration: 30,
  aspectRatio: '16:9',
  outputResolution: '720P',
  fitMode: 'cover',
  videoFps: 24, videoSteps: 20, videoSeed: -1,
  voiceProvider: 'edge',
  voiceLanguage: 'zh',
  voiceName: 'auto',
  videoProvider: 'comfyui-cloud-new',
  musicProvider: 'none',
  musicPrompt: '',
  dialogue: '',
  customAssets: []
})

const mediaOptions = ref<MediaOptions | null>(null)
const mediaOptionsError = ref('')
const nativeVideoResolution = computed(() => ['comfyui-cloud', 'comfyui-cloud-new'].includes(form.videoProvider ?? ''))
const technical = computed({
  get: () => ({ videoFps: form.videoFps ?? 24, videoSteps: form.videoSteps ?? 20, videoSeed: form.videoSeed ?? -1 }),
  set: (value) => Object.assign(form, value)
})

async function loadMediaOptions() {
  mediaOptionsError.value = ''
  try {
    const options = await fetchMediaOptions()
    mediaOptions.value = options
    if (!options.outputFormats || !options.voiceLanguages
        || !options.voiceProviders.find((provider) => provider.id === 'edge')?.voices) {
      mediaOptions.value = null
      throw new Error('请更新并重启后端以加载时长、配音语言和声线配置')
    }
    form.aspectRatio = options.outputFormats.defaultAspectRatio
    form.outputResolution = options.outputFormats.defaultResolution
    form.fitMode = options.outputFormats.defaultFitMode
    form.voiceProvider = options.defaultVoiceProvider
    form.voiceLanguage = options.defaultVoiceLanguage || 'zh'
    form.voiceName = 'auto'
    form.videoProvider = options.defaultVideoProvider
    form.musicProvider = options.defaultMusicProvider
  } catch (error) {
    mediaOptions.value = null
    mediaOptionsError.value = error instanceof Error && error.message.includes('更新并重启后端')
      ? error.message : '服务选项加载失败，请检查后端连接后重试'
  }
}
onMounted(async () => {
  await loadMediaOptions()
  if (route.query.pickImages === '1') {
    openImagePicker()
    await router.replace({ path: route.path, query: { ...route.query, pickImages: undefined }, hash: route.hash })
  }
})

const activeAssetCategory = ref<AssetCategoryKey>('city')
const selectedAssetValues = reactive<Record<AssetCategoryKey, string>>({
  city: form.city,
  scenic: ''
})
const activeAssetCategoryInfo = computed(() => assetCategories.find((item) => item.key === activeAssetCategory.value) ?? assetCategories[0])
const activeAssetOptions = computed(() => activeAssetCategoryInfo.value.options)
const activeAssetValue = computed({
  get: () => selectedAssetValues[activeAssetCategory.value],
  set: (value: string) => {
    selectedAssetValues[activeAssetCategory.value] = value
    if (activeAssetCategory.value === 'city') form.city = value
    if (activeAssetCategory.value === 'scenic') {
      form.scenic = value
      form.city = scenicSites.find((site) => site.name === value)?.city || ''
    }
  }
})

const selectedSite = computed(() => scenicSites.find((s) => s.name === form.scenic) ?? scenicSites[0])
const previewShotCount = computed(() => Math.max(4, Math.round(form.duration / 7)))
const selectedVoiceLabel = computed(() => mediaOptions.value?.voiceProviders
  .find((option) => option.id === form.voiceProvider)?.label ?? '加载中')
const selectedVoiceLanguages = computed(() => mediaOptions.value?.voiceProviders
  .find((option) => option.id === form.voiceProvider)?.languages ?? ['zh'])
const selectedVoiceLanguageLabel = computed(() => form.voiceLanguage === 'en' ? '英文' : '中文')
const selectedVoiceNames = computed(() => mediaOptions.value?.voiceProviders
  .find((option) => option.id === form.voiceProvider)?.voices
  ?.filter((voice) => voice.language === (form.voiceLanguage || 'zh')) ?? [])
const selectedVoice = computed(() => selectedVoiceNames.value.find((voice) => voice.id === form.voiceName))
function voiceOptionLabel(voice: VoiceOption) {
  return voice.traits ? `${voice.label} · ${voice.traits}` : voice.label
}
const selectedVoiceNameLabel = computed(() => form.voiceProvider !== 'edge' ? '平台默认'
  : selectedVoice.value ? voiceOptionLabel(selectedVoice.value) : '自动选择')
watch([() => form.voiceProvider, () => form.voiceLanguage, selectedVoiceNames], () => {
  if (!selectedVoiceNames.value.some((voice) => voice.id === form.voiceName)) form.voiceName = 'auto'
})
watch(() => form.voiceProvider, () => {
  if (!selectedVoiceLanguages.value.includes(form.voiceLanguage || 'zh')) {
    form.voiceLanguage = 'zh'
    ElMessage.info('当前配音服务未配置英文音色，已切换为中文配音')
  }
})
const selectedVideoLabel = computed(() => mediaOptions.value?.videoProviders
  .find((option) => option.id === form.videoProvider)?.label ?? '加载中')
const selectedMusicLabel = computed(() => mediaOptions.value?.musicProviders
  .find((option) => option.id === form.musicProvider)?.label ?? '加载中')
const selectedVideoDescription = computed(() => mediaOptions.value?.videoProviders
  .find((option) => option.id === form.videoProvider)?.description ?? '')
const generationSubject = computed(() => activeAssetValue.value || '请选择城市或景区')

function selectAssetCategory(category: AssetCategoryKey) {
  activeAssetCategory.value = category
  if (category === 'city') {
    form.city = selectedAssetValues.city
    form.scenic = ''
  } else {
    form.scenic = selectedAssetValues.scenic
    form.city = scenicSites.find((site) => site.name === form.scenic)?.city || ''
  }
}

function assetOptionLabel(category: AssetCategoryKey, value: string) {
  if (category !== 'scenic') return value
  const site = scenicSites.find((item) => item.name === value)
  return site ? `${site.name}（${site.city}）` : value
}

async function handleFileChange(file: { name: string; raw?: File }) {
  if (!file.raw) return
  uploadingCount.value++
  try {
    const asset = await assetStore.uploadAsset(file.raw, sourceInput.value, uploadOrigin.value)
    uploadedAssets.value.push(asset)
    if (asset.type === 'image' && asset.license === 'authorized') {
      form.customAssets = [...form.customAssets, asset.id]
      ElMessage.success(`${file.name} 已保存并选用于本次生成`)
    } else if (asset.type === 'image') {
      ElMessage.warning(`${file.name} 已保存到素材库，授权通过后才能用于生成`)
    } else {
      ElMessage.success(`${file.name} 已保存到素材库`)
    }
  } catch {
    ElMessage.error(`${file.name} 上传失败，请重试`)
  } finally {
    uploadingCount.value--
  }
}

function removeFromForm(asset: AssetItem) {
  uploadedAssets.value = uploadedAssets.value.filter((item) => item.id !== asset.id)
  form.customAssets = form.customAssets.filter((id) => id !== asset.id)
}

function toggleImageSelection(asset: AssetItem) {
  if (asset.type !== 'image' || asset.license !== 'authorized') return
  form.customAssets = form.customAssets.includes(asset.id)
    ? form.customAssets.filter((id) => id !== asset.id)
    : [...form.customAssets, asset.id]
}

async function loadLibraryImages() {
  libraryLoading.value = true
  try {
    const catalog = await fetchAssetCatalog({ page: libraryPage.value - 1, size: 24, type: 'image', license: 'REVIEWED', origin: libraryOrigin.value })
    libraryImages.value = catalog.items.map(mapAsset)
    libraryTotal.value = catalog.total
  } catch {
    libraryImages.value = []
    libraryTotal.value = 0
    ElMessage.error('凭证已审核图片加载失败')
  } finally {
    libraryLoading.value = false
  }
}

function openImagePicker() {
  materialsExpanded.value = true
  imagePickerOpen.value = true
  if (libraryPage.value === 1) void loadLibraryImages()
  else libraryPage.value = 1
}

function syncMaterialsExpanded(event: Event) {
  materialsExpanded.value = (event.target as HTMLDetailsElement).open
}

function chooseExistingImage(asset: AssetItem) {
  if (!asset.available || asset.license !== 'authorized') return
  if (!uploadedAssets.value.some((item) => item.id === asset.id)) uploadedAssets.value.push(asset)
  if (!form.customAssets.includes(asset.id)) form.customAssets = [...form.customAssets, asset.id]
}

watch(libraryPage, () => {
  if (imagePickerOpen.value) void loadLibraryImages()
})
watch(libraryOrigin, () => {
  if (libraryPage.value !== 1) libraryPage.value = 1
  else if (imagePickerOpen.value) void loadLibraryImages()
})

async function submit() {
  if (submitting.value) return
  if (uploadingCount.value > 0 || referenceBusy.value) {
    ElMessage.warning('请等待素材上传完成')
    return
  }
  if (!mediaOptions.value) {
    ElMessage.error(mediaOptionsError.value || '正在加载服务选项')
    return
  }
  if (!scriptOnly.value && (!mediaOptions.value.voiceProviders.some((option) => option.id === form.voiceProvider && option.available)
      || !mediaOptions.value.videoProviders.some((option) => option.id === form.videoProvider && option.available)
      || !mediaOptions.value.musicProviders.some((option) => option.id === form.musicProvider && option.available))) {
    ElMessage.warning('请选择已接入的配音、视频和背景音乐服务')
    return
  }
  if (!activeAssetValue.value) {
    ElMessage.warning(activeAssetCategory.value === 'city' ? '请选择城市' : '请选择景区')
    return
  }
  if (!scriptOnly.value && !selectedVoiceLanguages.value.includes(form.voiceLanguage || 'zh')) {
    ElMessage.warning('当前配音服务不支持所选语言，请调整服务或语言')
    return
  }
  if (form.voiceProvider === 'edge' && form.voiceName !== 'auto'
      && !selectedVoiceNames.value.some((voice) => voice.id === form.voiceName)) {
    ElMessage.warning('请选择与配音语言匹配的声线')
    return
  }
  const findings = checkText(`${form.city}${form.scenic}${form.theme}${form.audience}${form.style}${form.dialogue}${form.musicPrompt || ''}`)
  if (findings.some((f) => f.severity === 'high')) {
    ElMessage.error('生成参数未通过内容安全预检，请修改后重试')
    return
  }
  submitting.value = true
  try {
    const id = await taskStore.createTask({ ...form }, scriptOnly.value)
    const warningCount = taskStore.findTask(id)?.shots.filter((shot) => shot.timingWarning).length || 0
    if (warningCount) {
      ElMessage.warning({ message: `${warningCount} 个分镜有旁白或字幕节奏提醒，可在分镜工作台查看；任务可继续生成。`, duration: 6000 })
    }
    if (scriptOnly.value) {
      ElMessage.success('文案与分镜已生成，可编辑后再生成视频')
      router.push(`/storyboard/${id}`)
    } else {
      void taskStore.renderVideoForTask(id)
      ElMessage.success('任务已提交，可在任务中心查看生成进度')
      router.push('/tasks')
    }
  } catch (error: any) {
    const body = error?.response?.data
    ElMessage.error({ message: body?.message || error?.message || '文案与分镜生成失败，请重试',
      duration: body?.errorCode === 'NARRATION_TIMING_BUDGET' ? 12000 : 5000 })
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <div class="page generate-page">
    <div class="generate-heading">
      <div><h1>创建视频</h1><p>先填写视频需求，再选择输出规格和生成服务。</p></div>
      <span class="heading-note">提交后可在任务中心查看进度</span>
    </div>
    <el-alert v-if="mediaOptionsError" :title="mediaOptionsError" type="error" :closable="false" show-icon class="options-error">
      <el-button link type="primary" @click="loadMediaOptions">重新加载服务选项</el-button>
    </el-alert>
    <div class="generate-layout">
      <el-form id="video-generation-form" label-position="top" class="param-form" :disabled="submitting" @submit.prevent="submit">
        <fieldset class="band form-section">
          <legend class="sr-only">视频需求</legend>
          <div class="section-heading"><span class="section-number">1</span><div><h2>视频需求</h2><p>选择介绍对象，填写内容与风格。</p></div></div>
          <el-form-item label="介绍对象">
            <el-radio-group v-model="activeAssetCategory" aria-label="介绍对象" @change="selectAssetCategory(activeAssetCategory)">
              <el-radio-button v-for="category in assetCategories" :key="category.key" :value="category.key">{{ category.label }}</el-radio-button>
            </el-radio-group>
          </el-form-item>
          <el-form-item :label="activeAssetCategory === 'city' ? '城市' : '景区'">
            <el-select v-model="activeAssetValue" filterable :placeholder="activeAssetCategory === 'city' ? '搜索或选择城市' : '搜索或选择景区'">
              <el-option v-for="item in activeAssetOptions" :key="item" :label="assetOptionLabel(activeAssetCategory, item)" :value="item" />
            </el-select>
            <span v-if="activeAssetCategory === 'scenic' && form.city" class="field-help">所属城市：{{ form.city }}</span>
          </el-form-item>
          <div class="form-grid">
            <el-form-item label="视频主题"><el-select v-model="form.theme"><el-option v-for="theme in themes" :key="theme" :label="theme" :value="theme" /></el-select></el-form-item>
            <el-form-item label="视频风格"><el-select v-model="form.style"><el-option v-for="style in styles" :key="style" :label="style" :value="style" /></el-select></el-form-item>
            <el-form-item label="目标人群"><el-select v-model="form.audience"><el-option v-for="audience in audiences" :key="audience" :label="audience" :value="audience" /></el-select></el-form-item>
            <el-form-item label="目标时长"><el-select v-model="form.duration"><el-option v-for="seconds in durationChoices" :key="seconds" :label="seconds === 180 ? '3 分钟' : `${seconds} 秒`" :value="seconds" /></el-select></el-form-item>
          </div>
          <el-form-item label="创作要求／补充说明（可选）" class="last-field">
            <el-input v-model="form.dialogue" type="textarea" :rows="3" resize="vertical" maxlength="300" show-word-limit placeholder="例如：介绍亲子游路线，使用黄昏逆光画面、缓慢推进镜头；留空则自动策划" class="dialogue-input" />
            <span class="field-help">用于策划、文案和分镜生成；具体镜头可在分镜工作台继续调整。</span>
          </el-form-item>
        </fieldset>

        <details class="band form-section materials-section" :open="materialsExpanded" @toggle="syncMaterialsExpanded">
          <summary class="materials-summary"><span class="section-number">2</span><div><h2>自定义素材 <span class="optional-label">可选</span></h2><p>{{ form.customAssets.length ? `已选用 ${form.customAssets.length} 张图片` : '使用自己的图片，或从素材库选择' }}</p></div><span class="expand-label">展开 / 收起</span></summary>
          <div class="materials-content">
          <el-form-item label="上传素材">
            <div class="custom-assets-field">
              <el-input v-model="sourceInput" placeholder="上传前填写素材来源，供授权校验" clearable class="asset-source-input" />
              <el-radio-group v-model="uploadOrigin" size="small" aria-label="上传图片性质"><el-radio-button value="UNKNOWN">来源待确认</el-radio-button><el-radio-button value="REAL">实拍图片</el-radio-button><el-radio-button value="AI">AI 图片</el-radio-button></el-radio-group>
              <el-upload
                drag
                multiple
                :auto-upload="false"
                :show-file-list="false"
                accept=".png,.jpg,.jpeg,.webp,.wav,.mp3,.aac,.mp4,.mov,.webm"
                :on-change="handleFileChange"
                class="upload-box"
              >
                <el-icon class="upload-icon"><UploadFilled /></el-icon>
                <div class="upload-text">拖拽文件到这里，或点击上传</div>
                <template #tip>
                  <div class="muted upload-tip">支持 PNG/JPG/WebP、MP3/WAV/AAC、MP4/MOV/WebM；上传后保存到素材库，已授权图片优先用于本次分镜</div>
                </template>
              </el-upload>
              <el-button link type="primary" class="choose-saved-image" :disabled="submitting" @click="openImagePicker">从素材库选择已授权图片</el-button>
              <p v-if="uploadingCount" class="muted upload-status">正在保存 {{ uploadingCount }} 个素材…</p>
              <div v-if="uploadedAssets.length" class="uploaded-assets">
                <div v-for="asset in uploadedAssets" :key="asset.id" class="uploaded-asset">
                  <img v-if="asset.type === 'image' && asset.url" :src="asset.url" :alt="asset.name" />
                  <audio v-else-if="asset.type === 'audio' && asset.url" :src="asset.url" controls preload="none" />
                  <video v-else-if="asset.type === 'video' && asset.url" :src="asset.url" controls preload="metadata" />
                  <div class="uploaded-asset-info">
                    <strong :title="asset.name">{{ asset.name }}</strong>
                    <ImageOriginTag v-if="asset.type === 'image'" :origin="asset.imageOrigin" />
                    <span class="muted">{{ asset.type === 'image' ? '图片' : asset.type === 'audio' ? '音频' : '视频' }} · 已保存到素材库</span>
                    <span v-if="asset.type === 'image' && asset.license !== 'authorized'" class="muted">待授权，本次不参与生成</span>
                    <span v-else-if="asset.type !== 'image'" class="muted">本次不自动用于配音或视频片段</span>
                  </div>
                  <el-button v-if="asset.type === 'image' && asset.license === 'authorized'" link type="primary"
                    @click="toggleImageSelection(asset)">{{ form.customAssets.includes(asset.id) ? '取消选用' : '选用' }}</el-button>
                  <el-button link type="danger" @click="removeFromForm(asset)">从本页移除</el-button>
                </div>
              </div>
            </div>
          </el-form-item>

          </div>
        </details>

        <fieldset class="band form-section output-section">
          <legend class="sr-only">输出设置</legend>
          <div class="section-heading"><span class="section-number">3</span><div><h2>输出设置</h2><p>选择视频画幅、分辨率和画面适配方式。</p></div></div>
          <div class="form-grid">
            <el-form-item label="宽高比"><el-select v-model="form.aspectRatio" :disabled="!mediaOptions"><el-option v-for="option in mediaOptions?.outputFormats?.aspectRatios ?? []" :key="option.id" :label="option.label" :value="option.id" /></el-select></el-form-item>
            <el-form-item label="输出分辨率"><el-select v-model="form.outputResolution" :disabled="!mediaOptions"><el-option v-for="option in mediaOptions?.outputFormats?.resolutions ?? []" :key="option" :label="option === '480P' ? '480P 标清' : option === '2K' ? '2K 超清' : option" :value="option" /></el-select></el-form-item>
            <el-form-item label="画面适配方式" class="full-field last-field"><el-select v-model="form.fitMode" :disabled="!mediaOptions"><el-option v-for="option in mediaOptions?.outputFormats?.fitModes ?? []" :key="option.id" :label="option.label" :value="option.id" /></el-select><span class="field-help">{{ form.fitMode === 'contain' ? '保留完整画面，比例不一致时添加黑边。' : '填满视频画幅，比例不一致时裁去画面边缘。' }}</span></el-form-item>
          </div>
          <p class="output-note">{{ outputLabel(form) }}<span>{{ nativeVideoResolution ? '云端视频生成与成片使用相同分辨率；2K 生成需要更长时间。' : '成片按所选分辨率输出，生成画质取决于服务支持。' }}</span></p>
          <details v-if="nativeVideoResolution" class="video-technical"><summary>高级生成参数</summary><VideoTechnicalSettings v-model="technical" :disabled="submitting" /></details>
        </fieldset>

        <fieldset class="band form-section service-section">
          <legend class="sr-only">生成服务</legend>
          <div class="section-heading"><span class="section-number">4</span><div><h2>生成服务</h2><p>未配置或待接入的服务不可选择，重试时沿用本次选择。</p></div></div>
          <el-form-item label="视频生成服务">
            <el-select v-model="form.videoProvider" :disabled="!mediaOptions" placeholder="选择视频生成服务" popper-class="media-provider-popup">
              <el-option v-for="option in mediaOptions?.videoProviders ?? []" :key="option.id" :label="providerOptionLabel(option)" :value="option.id" :disabled="!option.available"><span>{{ providerOptionLabel(option) }}</span><small>{{ option.description }}</small></el-option>
            </el-select>
            <span v-if="selectedVideoDescription" class="field-help">{{ selectedVideoDescription }}</span>
          </el-form-item>
          <div class="form-grid">
            <el-form-item label="配音服务">
              <el-select v-model="form.voiceProvider" :disabled="!mediaOptions" placeholder="选择配音服务" popper-class="media-provider-popup">
                <el-option v-for="option in mediaOptions?.voiceProviders ?? []" :key="option.id" :label="providerOptionLabel(option)" :value="option.id" :disabled="!option.available"><span>{{ providerOptionLabel(option) }}</span><small>{{ option.description }}</small></el-option>
              </el-select>
            </el-form-item>
            <el-form-item label="配音语言">
              <el-select v-model="form.voiceLanguage" :disabled="!mediaOptions" placeholder="选择配音语言">
                <el-option v-for="option in mediaOptions?.voiceLanguages ?? []" :key="option.id" :value="option.id"
                  :label="selectedVoiceLanguages.includes(option.id) ? option.label : `${option.label}（当前服务未配置）`"
                  :disabled="!selectedVoiceLanguages.includes(option.id)" />
              </el-select>
              <span class="field-help">{{ form.voiceLanguage === 'en' ? '朗读英文旁白，保留中英双语字幕。' : '朗读中文旁白，保留中英双语字幕。' }}</span>
            </el-form-item>
          </div>
          <el-form-item label="配音声线">
            <el-select v-model="form.voiceName" :disabled="!mediaOptions || form.voiceProvider !== 'edge'" filterable placeholder="选择配音声线" popper-class="media-provider-popup">
              <el-option :label="form.voiceProvider === 'edge' ? '自动选择' : '平台默认声线'" value="auto" />
              <el-option v-for="voice in selectedVoiceNames" :key="voice.id" :label="voiceOptionLabel(voice)" :value="voice.id">
                <span>{{ voiceOptionLabel(voice) }}</span><small v-if="voice.description">{{ voice.description }}</small>
              </el-option>
            </el-select>
            <span v-if="selectedVoice?.description" class="field-help">{{ selectedVoice.description }} 声线特点供选声参考，听感会受台词和语速影响。</span>
            <span v-else class="field-help">{{ form.voiceProvider !== 'edge' ? '该服务使用平台默认声线。'
              : form.voiceLanguage === 'en' ? '自动使用默认英文声线；也可指定整片使用的固定声线。'
              : '自动按分镜情绪选择；也可指定整片使用的固定声线。' }}</span>
          </el-form-item>
          <el-form-item label="背景音乐服务">
            <el-select v-model="form.musicProvider" :disabled="!mediaOptions" placeholder="选择背景音乐服务" popper-class="media-provider-popup">
              <el-option v-for="option in mediaOptions?.musicProviders ?? []" :key="option.id" :label="providerOptionLabel(option)" :value="option.id" :disabled="!option.available"><span>{{ providerOptionLabel(option) }}</span><small>{{ option.description }}</small></el-option>
            </el-select>
            <span v-if="form.musicProvider !== 'none'" class="field-help">{{ mediaOptions?.musicProviders.find(option => option.id === form.musicProvider)?.description }}</span>
          </el-form-item>
          <el-form-item v-if="form.musicProvider !== 'none'" label="背景音乐描述（可选）" class="last-field"><el-input v-model="form.musicPrompt" type="textarea" :rows="2" maxlength="300" placeholder="例如：轻柔国风音乐，以古筝为主；留空根据各镜头配乐、情绪和时长自动推荐" /></el-form-item>
          <p v-else class="field-help music-note">不额外生成背景音乐时，有原生音轨的视频片段仍会保留原声。</p>
        </fieldset>
      </el-form>

      <aside class="band preview-band" aria-label="当前生成方案">
        <div class="band-title"><div><h2>当前方案</h2><p class="sub">{{ generationSubject }} · {{ form.style }}</p></div><el-tag size="small" effect="plain">{{ form.duration === 180 ? '3 分钟' : `${form.duration} 秒` }}</el-tag></div>
        <div class="preview-frame" :style="outputStyle(form)"><SceneThumb :scene-key="selectedSite.sceneKey" :aspect-ratio="form.aspectRatio" :label="`${generationSubject} · ${form.style}`" class="preview-scene" /></div>
        <p class="preview-note">画幅示意，实际画面以生成结果为准</p>
        <dl class="scheme-summary">
          <div><dt>输出规格</dt><dd>{{ outputLabel(form) }}</dd></div>
          <div><dt>视频主题</dt><dd>{{ form.theme }}</dd></div>
          <div><dt>目标人群</dt><dd>{{ form.audience }}</dd></div>
          <div><dt>预计镜头</dt><dd>约 {{ previewShotCount }} 个，以实际生成为准</dd></div>
          <div><dt>选用素材</dt><dd>{{ form.customAssets.length ? `${form.customAssets.length} 张已授权图片` : '自动匹配图片素材' }}</dd></div>
          <div><dt>视频服务</dt><dd>{{ selectedVideoLabel }}</dd></div>
          <div><dt>配音服务</dt><dd>{{ selectedVoiceLabel }} · {{ selectedVoiceLanguageLabel }}</dd></div>
          <div><dt>配音声线</dt><dd>{{ selectedVoiceNameLabel }}</dd></div>
          <div><dt>背景音乐</dt><dd>{{ selectedMusicLabel }}</dd></div>
        </dl>
        <div v-if="form.dialogue.trim()" class="dialogue-preview"><span>补充要求</span><p>{{ form.dialogue.trim() }}</p></div>
        <p class="scheme-tip">上传素材需完成授权审核后才能参与生成。可在合规中心查看审核状态。</p>
      </aside>
    </div>
    <section class="band"><Stage2Materials @busy="referenceBusy = $event" /></section>
    <footer class="submit-bar">
      <div class="submit-summary"><strong>{{ submitting ? '正在创建任务与生成分镜…' : generationSubject }}</strong><span>{{ submitting ? '请稍候，创建完成后会进入任务中心。' : `${form.duration === 180 ? '3 分钟' : `${form.duration} 秒`} · ${form.aspectRatio} · ${form.outputResolution}` }}</span></div>
      <el-checkbox v-model="scriptOnly" :disabled="submitting">仅生成文案与分镜</el-checkbox>
      <el-button type="primary" size="large" native-type="submit" form="video-generation-form" class="submit-btn" :icon="MagicStick" :loading="submitting" :disabled="!mediaOptions || uploadingCount > 0 || referenceBusy || submitting">{{ submitting ? '正在创建任务' : scriptOnly ? '生成文案与分镜' : '生成短视频' }}</el-button>
    </footer>
    <el-dialog v-model="imagePickerOpen" title="选择素材库图片" width="min(760px, calc(100vw - 24px))">
      <el-radio-group v-model="libraryOrigin" aria-label="图片分区">
        <el-radio-button value="">全部图片</el-radio-button><el-radio-button value="REAL">实拍图片</el-radio-button><el-radio-button value="AI">AI 图片</el-radio-button>
      </el-radio-group>
      <div v-if="libraryLoading" class="empty-tip">正在加载凭证已审核图片…</div>
      <div v-else-if="!libraryImages.length" class="empty-tip">暂无凭证已审核图片，可先上传并完成审核</div>
      <div v-else class="saved-image-grid">
        <button v-for="asset in libraryImages" :key="asset.id" type="button" class="saved-image-choice"
          :disabled="!asset.available" @click="chooseExistingImage(asset)">
          <img v-if="asset.url && asset.available" :src="asset.url" :alt="asset.name" loading="lazy" />
          <span class="saved-image-name" :title="asset.name">{{ asset.name }}</span>
          <ImageOriginTag :origin="asset.imageOrigin" />
          <span class="muted">{{ !asset.available ? '文件不存在' : form.customAssets.includes(asset.id) ? '已选用' : '点击选用' }}</span>
        </button>
      </div>
      <el-pagination v-if="libraryTotal > 24" v-model:current-page="libraryPage" :page-size="24"
        :total="libraryTotal" layout="total, prev, pager, next" class="picker-pagination" />
    </el-dialog>
  </div>
</template>

<style scoped>
.generate-heading { display: flex; justify-content: space-between; align-items: center; gap: 12px; }
.generate-heading h1 { margin: 0; font-size: 20px; }
.generate-heading p { margin: 6px 0 0; color: var(--muted); line-height: 1.6; }
.heading-note { color: var(--muted); font-size: 12px; }
.generate-layout { display: grid; grid-template-columns: minmax(0, 1fr) 360px; gap: 18px; align-items: start; }
.param-form { display: flex; flex-direction: column; gap: 14px; min-width: 0; }
.form-section { position: relative; margin: 0; min-width: 0; padding: 22px; }
.section-heading { display: flex; gap: 12px; align-items: flex-start; margin-bottom: 20px; }
.section-heading h2, .materials-summary h2 { margin: 0; font-size: 16px; }
.section-heading p, .materials-summary p { margin: 5px 0 0; color: var(--muted); font-size: 12px; line-height: 1.6; }
.section-number { display: flex; align-items: center; justify-content: center; width: 28px; height: 28px; flex: 0 0 28px; border-radius: 8px; background: var(--primary-soft); color: var(--primary); font-weight: 600; }
.sr-only { position: absolute; top: 0; left: 0; width: 1px; height: 1px; padding: 0; overflow: hidden; clip: rect(0, 0, 0, 0); white-space: nowrap; }
.form-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 0 18px; }
.full-field { grid-column: 1 / -1; }
.param-form :deep(.el-form-item) { margin-bottom: 20px; }
.param-form :deep(.el-form-item__label) { font-weight: 500; line-height: 20px; padding: 0; margin-bottom: 8px; }
.param-form :deep(.el-select) { width: 100%; }
.param-form :deep(.el-select__wrapper), .param-form :deep(.el-input__wrapper) { min-height: 40px; }
.param-form :deep(.last-field) { margin-bottom: 0; }
.field-help { display: block; width: 100%; margin-top: 7px; color: var(--muted); font-size: 12px; line-height: 1.6; }
.output-note { margin: 14px 0 0; padding: 12px; background: #f5f8f8; border-radius: 8px; color: var(--primary); font-size: 12px; line-height: 1.7; }
.output-note span { display: block; color: var(--muted); }
.materials-summary { display: flex; align-items: center; gap: 12px; cursor: pointer; list-style: none; }
.materials-summary::-webkit-details-marker { display: none; }
.optional-label { color: var(--muted); font-size: 12px; font-weight: 400; margin-left: 6px; }
.expand-label { margin-left: auto; color: var(--primary); white-space: nowrap; font-size: 12px; }
.materials-content { margin-top: 20px; }
.custom-assets-field, .upload-box, .asset-source-input { width: 100%; }
.asset-source-input { margin-bottom: 10px; }
.upload-box :deep(.el-upload) { width: 100%; }
.upload-box :deep(.el-upload-dragger) { padding: 22px 16px; }
.upload-icon { font-size: 32px; color: var(--primary); margin-bottom: 8px; }
.upload-text { line-height: 1.6; }
.upload-tip { margin-top: 8px; font-size: 12px; line-height: 1.6; }
.choose-saved-image { margin-top: 10px; }
.upload-status { font-size: 12px; }
.uploaded-assets { display: grid; gap: 10px; margin-top: 12px; }
.uploaded-asset { display: flex; align-items: center; flex-wrap: wrap; gap: 10px; border: 1px solid var(--line); padding: 10px; border-radius: 8px; }
.uploaded-asset img, .uploaded-asset video { width: 100px; height: 70px; object-fit: contain; background: #f5f7f8; border-radius: 6px; }
.uploaded-asset audio { width: 180px; max-width: 100%; height: 34px; }
.uploaded-asset-info { display: flex; flex-direction: column; gap: 3px; flex: 1; min-width: 100px; font-size: 12px; }
.uploaded-asset-info strong { overflow-wrap: anywhere; }
.music-note { margin-bottom: 0; }
.preview-band { position: sticky; top: 18px; min-width: 0; }
.preview-band .band-title { align-items: flex-start; gap: 10px; }
.preview-band .sub { margin-bottom: 0; overflow-wrap: anywhere; }
.preview-frame { width: min(100%, var(--project-preview-width, 100%)); max-height: 260px; aspect-ratio: var(--project-aspect-ratio, 16 / 9); margin: 0 auto; overflow: hidden; border-radius: 8px; }
.preview-frame:has(.preview-scene) { width: min(100%, calc(260px * var(--project-aspect-ratio, 16 / 9))); }
.preview-scene { width: 100%; height: 100%; display: block; }
.preview-note { text-align: center; margin: 8px 0 16px; color: var(--muted); font-size: 11px; }
.scheme-summary { display: flex; flex-direction: column; gap: 12px; margin: 0; font-size: 12px; }
.scheme-summary > div { display: grid; grid-template-columns: 60px minmax(0, 1fr); gap: 12px; line-height: 1.6; }
.scheme-summary dt { color: var(--muted); }
.scheme-summary dd { margin: 0; text-align: right; overflow-wrap: anywhere; }
.dialogue-preview { margin-top: 16px; padding: 10px 12px; background: #f5f8f8; border-radius: 8px; font-size: 12px; }
.dialogue-preview span { color: var(--muted); }
.dialogue-preview p { margin: 5px 0 0; line-height: 1.6; white-space: pre-wrap; overflow-wrap: anywhere; }
.scheme-tip { margin: 18px 0 0; padding-top: 14px; border-top: 1px solid var(--line); color: var(--muted); font-size: 12px; line-height: 1.7; }
.submit-bar { position: sticky; bottom: 0; z-index: 10; display: flex; align-items: center; justify-content: space-between; gap: 12px; padding: 12px 18px; background: #fff; border: 1px solid var(--line); border-radius: 8px; box-shadow: 0 -3px 12px rgba(31,42,46,.05); }
.submit-summary { display: flex; flex-direction: column; gap: 4px; min-width: 0; }
.submit-summary span { color: var(--muted); font-size: 12px; line-height: 1.5; }
.submit-btn { min-width: 180px; margin-left: 0; }
.saved-image-grid { display: grid; grid-template-columns: repeat(auto-fill, minmax(140px, 1fr)); gap: 12px; }
.saved-image-choice { display: flex; flex-direction: column; gap: 7px; padding: 8px; border: 1px solid var(--line); border-radius: 8px; background: #fff; cursor: pointer; text-align: left; }
.saved-image-choice:disabled { opacity: .5; cursor: not-allowed; }
.saved-image-choice img { width: 100%; height: 100px; object-fit: cover; border-radius: 5px; }
.saved-image-name { font-size: 12px; overflow-wrap: anywhere; }
.saved-image-choice .muted { font-size: 12px; }
.picker-pagination { margin-top: 16px; }
@media (max-width: 1250px) { .generate-layout { grid-template-columns: minmax(0, 1fr) 300px; gap: 14px; } .form-section { padding: 18px; } }
@media (max-width: 1100px) { .generate-layout { grid-template-columns: minmax(0, 1fr); } .preview-band { position: static; } .heading-note { display: none; } }
@media (max-width: 720px) { .form-grid { grid-template-columns: minmax(0, 1fr); } .form-section { padding: 16px; } .full-field { grid-column: auto; } .submit-bar { padding: 12px; flex-wrap: wrap; } .submit-btn { width: 100%; } .expand-label { font-size: 11px; } }
</style>

<style>
.media-provider-popup .el-select-dropdown__item { height: auto; min-height: 40px; padding-top: 9px; padding-bottom: 9px; line-height: 1.6; white-space: normal; }
.media-provider-popup .el-select-dropdown__item span { display: block; }
.media-provider-popup .el-select-dropdown__item small { display: block; font-size: 11px; font-weight: 400; color: #6b7a80; }
</style>
