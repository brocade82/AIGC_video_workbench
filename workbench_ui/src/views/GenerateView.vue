<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { MagicStick, UploadFilled } from '@element-plus/icons-vue'
import type { AssetItem, GenerateParams, MediaOptions } from '@/types'
import { fetchAssetCatalog, fetchMediaOptions } from '@/api/modules'
import { audiences, cities, scenicSites, styles, themes } from '@/utils/mock'
import { useTaskStore } from '@/stores/tasks'
import { mapAsset, useAssetStore } from '@/stores/assets'
import SceneThumb from '@/components/SceneThumb.vue'
import { checkText } from '@/utils/safety'

const router = useRouter()
const taskStore = useTaskStore()
const assetStore = useAssetStore()
const sourceInput = ref('')
const uploadedAssets = ref<AssetItem[]>([])
const uploadingCount = ref(0)
const imagePickerOpen = ref(false)
const libraryImages = ref<AssetItem[]>([])
const libraryPage = ref(1)
const libraryTotal = ref(0)
const libraryLoading = ref(false)
type AssetCategoryKey = 'city' | 'scenic'

const assetCategories: Array<{ key: AssetCategoryKey; label: string; description: string; options: string[] }> = [
  { key: 'city', label: '城市', description: '城市形象素材', options: cities },
  { key: 'scenic', label: '场景', description: '景区场景素材', options: scenicSites.map((site) => site.name) }
]

const form = reactive<GenerateParams>({
  city: '杭州',
  scenic: '',
  theme: '综合',
  audience: '年轻人',
  style: '唯美抒情',
  duration: 30,
  voiceProvider: 'edge',
  videoProvider: 'local',
  musicProvider: 'none',
  musicPrompt: '',
  dialogue: '',
  customAssets: []
})

const mediaOptions = ref<MediaOptions | null>(null)
const mediaOptionsError = ref('')

onMounted(async () => {
  try {
    const options = await fetchMediaOptions()
    mediaOptions.value = options
    form.voiceProvider = options.defaultVoiceProvider
    form.videoProvider = options.defaultVideoProvider
    form.musicProvider = options.defaultMusicProvider
  } catch {
    mediaOptionsError.value = '服务选项加载失败，请刷新页面后重试'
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
    if (activeAssetCategory.value === 'scenic') form.scenic = value
  }
})

const selectedSite = computed(() => scenicSites.find((s) => s.name === form.scenic) ?? scenicSites[0])
const previewShotCount = computed(() => Math.max(4, Math.round(form.duration / 7)))
const selectedVoiceLabel = computed(() => mediaOptions.value?.voiceProviders
  .find((option) => option.id === form.voiceProvider)?.label ?? '加载中')
const selectedVideoLabel = computed(() => mediaOptions.value?.videoProviders
  .find((option) => option.id === form.videoProvider)?.label ?? '加载中')
const selectedMusicLabel = computed(() => mediaOptions.value?.musicProviders
  .find((option) => option.id === form.musicProvider)?.label ?? '加载中')

function selectAssetCategory(category: AssetCategoryKey) {
  activeAssetCategory.value = category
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
    const asset = await assetStore.uploadAsset(file.raw, sourceInput.value)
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
    const catalog = await fetchAssetCatalog({ page: libraryPage.value - 1, size: 24, type: 'image', license: 'REVIEWED' })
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
  imagePickerOpen.value = true
  if (libraryPage.value === 1) void loadLibraryImages()
  else libraryPage.value = 1
}

function chooseExistingImage(asset: AssetItem) {
  if (!asset.available || asset.license !== 'authorized') return
  if (!uploadedAssets.value.some((item) => item.id === asset.id)) uploadedAssets.value.push(asset)
  if (!form.customAssets.includes(asset.id)) form.customAssets = [...form.customAssets, asset.id]
}

watch(libraryPage, () => {
  if (imagePickerOpen.value) void loadLibraryImages()
})

async function submit() {
  if (uploadingCount.value > 0) {
    ElMessage.warning('请等待素材上传完成')
    return
  }
  if (!mediaOptions.value) {
    ElMessage.error(mediaOptionsError.value || '正在加载服务选项')
    return
  }
  if (!mediaOptions.value.voiceProviders.some((option) => option.id === form.voiceProvider && option.available)
      || !mediaOptions.value.videoProviders.some((option) => option.id === form.videoProvider && option.available)
      || !mediaOptions.value.musicProviders.some((option) => option.id === form.musicProvider && option.available)) {
    ElMessage.warning('请选择已接入的配音、视频和背景音乐服务')
    return
  }
  if (!activeAssetValue.value) {
    ElMessage.warning(`请选择「${activeAssetCategoryInfo.value.label}」下的具体目录`)
    return
  }
  const findings = checkText(`${form.city}${form.scenic}${form.theme}${form.audience}${form.style}${form.dialogue}${form.musicPrompt || ''}`)
  if (findings.some((f) => f.severity === 'high')) {
    ElMessage.error('生成参数未通过内容安全预检，请修改后重试')
    return
  }
  try {
    const id = await taskStore.createTask({ ...form })
    void taskStore.renderVideoForTask(id)
    ElMessage.success(`任务 ${id} 已提交，开始完整生成`)
    router.push('/tasks')
  } catch (error: any) {
    ElMessage.error(error?.message || 'Stage2 文案分镜生成失败')
  }
}
</script>

<template>
  <div class="page">
    <div class="two-col">
      <section class="band">
        <div class="band-title">
          <div>
            <h2>视频生成参数</h2>
            <p class="sub">填写需求后一键提交，系统将按全链路自动生成短视频</p>
          </div>
        </div>
        <p class="muted">系统会检查生成参数和已选上传素材的授权状态；图片水印能力请在合规中心查看。</p>
        <el-form label-position="top" class="param-form">
          <div class="form-grid">
            <div class="asset-hierarchy-panel">
              <div class="asset-hierarchy-heading">
                <div>
                  <strong>素材一级分类</strong>
                  <span>先选分类，再选下一级目录</span>
                </div>
                <span class="asset-hierarchy-path">city / scenic</span>
              </div>
              <div class="asset-category-tabs" role="tablist" aria-label="素材一级分类">
                <button
                  v-for="category in assetCategories"
                  :key="category.key"
                  type="button"
                  class="asset-category-tab"
                  :class="{ active: activeAssetCategory === category.key }"
                  role="tab"
                  :aria-selected="activeAssetCategory === category.key"
                  @click="selectAssetCategory(category.key)"
                >
                  <strong>{{ category.label }}</strong>
                  <span>{{ category.description }}</span>
                </button>
              </div>
              <el-form-item :label="`${activeAssetCategoryInfo.label}下一级目录`" class="asset-child-field">
                <el-select v-model="activeAssetValue" filterable :placeholder="`选择${activeAssetCategoryInfo.label}目录`">
                  <el-option
                    v-for="item in activeAssetOptions"
                    :key="item"
                    :label="assetOptionLabel(activeAssetCategory, item)"
                    :value="item"
                  />
                </el-select>
              </el-form-item>
              <div class="asset-selection-summary">
                当前选择：<strong>{{ activeAssetValue || `未选择${activeAssetCategoryInfo.label}目录` }}</strong>
              </div>
            </div>
            <el-form-item label="视频主题">
              <el-select v-model="form.theme" placeholder="选择主题">
                <el-option v-for="theme in themes" :key="theme" :label="theme" :value="theme" />
              </el-select>
            </el-form-item>
            <el-form-item label="视频风格">
              <el-select v-model="form.style" placeholder="选择风格">
                <el-option v-for="style in styles" :key="style" :label="style" :value="style" />
              </el-select>
            </el-form-item>
            <el-form-item label="目标人群">
              <el-select v-model="form.audience" placeholder="选择人群">
                <el-option v-for="audience in audiences" :key="audience" :label="audience" :value="audience" />
              </el-select>
            </el-form-item>
            <el-form-item label="目标时长">
              <el-input-number v-model="form.duration" :min="15" :max="180" :step="15" class="duration-input" />
              <span class="muted duration-suffix">秒</span>
            </el-form-item>
            <el-form-item label="配音服务">
              <el-select v-model="form.voiceProvider" :disabled="!mediaOptions" placeholder="选择配音服务">
                <el-option
                  v-for="option in mediaOptions?.voiceProviders ?? []"
                  :key="option.id"
                  :label="option.available ? option.label : `${option.label}（${option.description}）`"
                  :value="option.id"
                  :disabled="!option.available"
                />
              </el-select>
            </el-form-item>
            <el-form-item label="视频生成服务">
              <el-select v-model="form.videoProvider" :disabled="!mediaOptions" placeholder="选择视频生成服务">
                <el-option
                  v-for="option in mediaOptions?.videoProviders ?? []"
                  :key="option.id"
                  :label="option.available ? option.label : `${option.label}（${option.description}）`"
                  :value="option.id"
                  :disabled="!option.available"
                />
              </el-select>
            </el-form-item>
            <el-form-item label="背景音乐服务">
              <el-select v-model="form.musicProvider" :disabled="!mediaOptions" placeholder="选择背景音乐服务">
                <el-option
                  v-for="option in mediaOptions?.musicProviders ?? []"
                  :key="option.id"
                  :label="option.available ? option.label : `${option.label}（${option.description}）`"
                  :value="option.id"
                  :disabled="!option.available"
                />
              </el-select>
            </el-form-item>
          </div>
          <el-form-item v-if="form.musicProvider !== 'none'" label="背景音乐描述（可选）">
            <el-input v-model="form.musicPrompt" type="textarea" :rows="2" maxlength="300"
              placeholder="留空则使用阶段二生成的首条配乐建议；建议写明风格、乐器和情绪" />
          </el-form-item>
          <p class="muted media-hint">服务仅在创建任务时选择；重试会沿用原选择。</p>
          <p v-if="mediaOptionsError" class="media-error">{{ mediaOptionsError }}</p>
          <el-form-item label="对话栏">
            <el-input
              v-model="form.dialogue"
              type="textarea"
              :rows="4"
              resize="none"
              maxlength="300"
              show-word-limit
              placeholder="输入视频对白或补充需求，提交后将参与文案与分镜生成"
              class="dialogue-input"
            />
          </el-form-item>
          <el-form-item label="自定义素材（可选）">
            <div class="custom-assets-field">
              <el-input v-model="sourceInput" placeholder="上传前填写素材来源，供授权校验" clearable class="asset-source-input" />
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
                <div class="upload-text">拖拽素材到这里，或点击选择</div>
                <template #tip>
                  <div class="muted upload-tip">支持 PNG/JPG/WebP、MP3/WAV/AAC、MP4/MOV/WebM；上传后保存到素材库，已授权图片优先用于本次分镜</div>
                </template>
              </el-upload>
              <el-button link type="primary" class="choose-saved-image" @click="openImagePicker">从素材库选择已授权图片</el-button>
              <p v-if="uploadingCount" class="muted upload-status">正在保存 {{ uploadingCount }} 个素材…</p>
              <div v-if="uploadedAssets.length" class="uploaded-assets">
                <div v-for="asset in uploadedAssets" :key="asset.id" class="uploaded-asset">
                  <img v-if="asset.type === 'image' && asset.url" :src="asset.url" :alt="asset.name" />
                  <audio v-else-if="asset.type === 'audio' && asset.url" :src="asset.url" controls preload="none" />
                  <video v-else-if="asset.type === 'video' && asset.url" :src="asset.url" controls preload="metadata" />
                  <div class="uploaded-asset-info">
                    <strong :title="asset.name">{{ asset.name }}</strong>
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
          <el-button type="primary" size="large" class="submit-btn" :icon="MagicStick" :disabled="!mediaOptions || uploadingCount > 0" @click="submit">
            一键生成短视频
          </el-button>
        </el-form>
      </section>

      <section class="band preview-band">
        <div class="band-title">
          <div>
            <h2>方案预览</h2>
            <p class="sub">{{ activeAssetCategoryInfo.label }} · {{ activeAssetValue || '请选择下一级目录' }}</p>
          </div>
        </div>
        <SceneThumb :scene-key="selectedSite.sceneKey" :label="`${form.scenic} · ${form.style}`" class="preview-scene" />
        <div class="preview-meta">
          <div class="meta-item">
            <span class="meta-label">目标时长</span>
            <strong>{{ form.duration }} 秒</strong>
          </div>
          <div class="meta-item">
            <span class="meta-label">预估分镜</span>
            <strong>{{ previewShotCount }} 个</strong>
          </div>
          <div class="meta-item">
            <span class="meta-label">目标人群</span>
            <strong>{{ form.audience }}</strong>
          </div>
        </div>
        <div class="dialogue-preview" :class="{ empty: !form.dialogue.trim() }">
          <span class="dialogue-label">对话栏</span>
          <p>{{ form.dialogue.trim() || '未填写自定义对话，将使用系统生成文案' }}</p>
        </div>
        <p class="muted provider-preview">配音：{{ selectedVoiceLabel }} · 视频：{{ selectedVideoLabel }} · 配乐：{{ selectedMusicLabel }}</p>
        <div class="compliance-strip"><span>高风险文本和画面提示词会由后端拦截；水印与素材来源请在合规中心核验。</span></div>
        <ol class="pipeline">
          <li>RAG 检索浙江文旅真实素材</li>
          <li>LLM 生成文案与结构化分镜</li>
          <li>准备本地或 RAG 图片素材</li>
          <li>按所选服务生成配音、视频与背景音乐，FFmpeg 合成 MP4</li>
        </ol>
      </section>
    </div>
    <el-dialog v-model="imagePickerOpen" title="选择素材库图片" width="760px">
      <div v-if="libraryLoading" class="empty-tip">正在加载凭证已审核图片…</div>
      <div v-else-if="!libraryImages.length" class="empty-tip">暂无凭证已审核图片，可先上传并完成审核</div>
      <div v-else class="saved-image-grid">
        <button v-for="asset in libraryImages" :key="asset.id" type="button" class="saved-image-choice"
          :disabled="!asset.available" @click="chooseExistingImage(asset)">
          <img v-if="asset.url && asset.available" :src="asset.url" :alt="asset.name" loading="lazy" />
          <span class="saved-image-name" :title="asset.name">{{ asset.name }}</span>
          <span class="muted">{{ !asset.available ? '文件不存在' : form.customAssets.includes(asset.id) ? '已选用' : '点击选用' }}</span>
        </button>
      </div>
      <el-pagination v-if="libraryTotal > 24" v-model:current-page="libraryPage" :page-size="24"
        :total="libraryTotal" layout="total, prev, pager, next" class="picker-pagination" />
    </el-dialog>
  </div>
</template>

<style scoped>
.param-form {
  margin-top: 4px;
}

.media-hint {
  margin: 0 0 16px;
}

.media-error {
  color: var(--danger);
  margin: 0 0 16px;
}

.provider-preview {
  margin: 0 0 12px;
}

.form-grid {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 0 16px;
}

.asset-hierarchy-panel {
  grid-column: 1 / -1;
  border: 1px solid var(--line);
  border-radius: 10px;
  background: #fbfcfb;
  padding: 12px;
  margin-bottom: 4px;
}

.asset-hierarchy-heading {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 10px;
}

.asset-hierarchy-heading strong {
  display: block;
  font-size: 14px;
}

.asset-hierarchy-heading span {
  display: block;
  color: var(--muted);
  font-size: 12px;
  margin-top: 3px;
}

.asset-hierarchy-path {
  flex: 0 0 auto;
  padding: 4px 8px;
  border-radius: 999px;
  background: var(--primary-soft);
  color: var(--primary);
  font-size: 11px !important;
  margin-top: 0 !important;
}

.asset-category-tabs {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 8px;
  margin-bottom: 12px;
}

.asset-category-tab {
  min-width: 0;
  border: 1px solid var(--line);
  border-radius: 8px;
  padding: 9px 10px;
  background: #fff;
  color: var(--text);
  text-align: left;
  cursor: pointer;
  transition: border-color .2s, background .2s, color .2s;
}

.asset-category-tab:hover,
.asset-category-tab.active {
  border-color: var(--primary);
  background: var(--primary-soft);
  color: var(--primary);
}

.asset-category-tab strong,
.asset-category-tab span {
  display: block;
}

.asset-category-tab strong {
  font-size: 13px;
}

.asset-category-tab span {
  margin-top: 3px;
  color: var(--muted);
  font-size: 11px;
}

.asset-category-tab.active span {
  color: var(--primary);
  opacity: .8;
}

.asset-child-field {
  margin-bottom: 6px;
}

.asset-selection-summary {
  color: var(--muted);
  font-size: 12px;
}

.asset-selection-summary strong {
  color: var(--text);
}

.duration-input {
  width: 140px;
}

.duration-suffix {
  margin-left: 8px;
}

.upload-box {
  width: 100%;
}

.custom-assets-field {
  width: 100%;
}

.asset-source-input {
  margin-bottom: 10px;
}

.choose-saved-image {
  margin-top: 8px;
}

.saved-image-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(140px, 1fr));
  gap: 10px;
}

.saved-image-choice {
  display: flex;
  flex-direction: column;
  gap: 5px;
  text-align: left;
  border: 1px solid var(--line);
  border-radius: 8px;
  background: #fff;
  padding: 7px;
  cursor: pointer;
  min-width: 0;
}

.saved-image-choice:hover:not(:disabled) {
  border-color: var(--primary);
}

.saved-image-choice:disabled {
  cursor: not-allowed;
  opacity: .6;
}

.saved-image-choice img {
  width: 100%;
  aspect-ratio: 16 / 10;
  object-fit: cover;
  border-radius: 5px;
}

.saved-image-name {
  width: 100%;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.picker-pagination {
  justify-content: flex-end;
  margin-top: 14px;
}

.upload-status {
  margin: 8px 0;
}

.uploaded-assets {
  display: grid;
  gap: 8px;
  margin-top: 12px;
}

.uploaded-asset {
  display: flex;
  align-items: center;
  gap: 10px;
  min-width: 0;
  border: 1px solid var(--line);
  border-radius: 8px;
  padding: 8px;
}

.uploaded-asset img,
.uploaded-asset video {
  width: 84px;
  height: 56px;
  object-fit: cover;
  border-radius: 5px;
  flex: 0 0 auto;
}

.uploaded-asset audio {
  width: 160px;
  max-width: 40%;
}

.uploaded-asset-info {
  display: flex;
  flex: 1;
  flex-direction: column;
  min-width: 0;
  line-height: 1.4;
}

.uploaded-asset-info strong {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.upload-icon {
  font-size: 40px;
  color: var(--primary);
}

.upload-text {
  margin-top: 8px;
  font-size: 14px;
  color: var(--text);
}

.upload-tip {
  font-size: 12px;
  margin-top: 6px;
}

.dialogue-input {
  width: 100%;
}

.submit-btn {
  width: 100%;
  margin-top: 6px;
}

.strategy-row {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 10px;
  margin-bottom: 16px;
}

.strategy-item {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  border: 1px solid var(--line);
  border-radius: 8px;
  padding: 12px 14px;
}

.strategy-item strong {
  font-size: 14px;
}

.strategy-item p {
  font-size: 12px;
  margin: 4px 0 0;
}

.compliance-strip {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 10px 12px;
  border-radius: 8px;
  background: #fdf3e3;
  color: #92610a;
  font-size: 13px;
  margin-bottom: 10px;
}

.compliance-strip.locked {
  background: var(--primary-soft);
  color: var(--primary);
}

.preview-scene {
  height: 220px;
}

.preview-meta {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 10px;
  margin: 14px 0;
}

.meta-item {
  border: 1px solid var(--line);
  border-radius: 8px;
  padding: 10px 12px;
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.meta-label {
  font-size: 12px;
  color: var(--muted);
}

.meta-item strong {
  font-size: 15px;
}

.dialogue-preview {
  border: 1px solid var(--line);
  border-radius: 8px;
  background: var(--primary-soft);
  padding: 10px 12px;
  margin-bottom: 10px;
}

.dialogue-preview.empty {
  background: #f7f9f8;
  color: var(--muted);
}

.dialogue-label {
  font-size: 12px;
  color: var(--muted);
  display: block;
  margin-bottom: 4px;
}

.dialogue-preview p {
  margin: 0;
  font-size: 13px;
  color: var(--text);
  line-height: 1.6;
  white-space: pre-wrap;
  word-break: break-word;
}

.pipeline {
  margin: 0;
  padding-left: 20px;
  color: var(--muted);
  font-size: 13px;
  line-height: 2;
}

@media (min-width: 721px) and (max-width: 980px) {
  .form-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}

@media (max-width: 720px) {
  .form-grid {
    grid-template-columns: 1fr;
  }
  .strategy-row {
    grid-template-columns: 1fr;
  }
  .asset-hierarchy-heading {
    align-items: flex-start;
    flex-direction: column;
  }
  .asset-category-tabs {
    grid-template-columns: 1fr;
  }
}
</style>
