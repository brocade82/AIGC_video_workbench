<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { CircleCheck, Lock, MagicStick, UploadFilled } from '@element-plus/icons-vue'
import type { GenerateParams, MediaOptions } from '@/types'
import { fetchMediaOptions } from '@/api/modules'
import { audiences, cities, intangibleTopics, scenicSites, styles } from '@/utils/mock'
import { useTaskStore } from '@/stores/tasks'
import { useComplianceStore } from '@/stores/compliance'
import SceneThumb from '@/components/SceneThumb.vue'
import { checkText } from '@/utils/safety'

const router = useRouter()
const taskStore = useTaskStore()
const complianceStore = useComplianceStore()
type AssetCategoryKey = 'city' | 'intangible' | 'scenic'

const assetCategories: Array<{ key: AssetCategoryKey; label: string; description: string; options: string[] }> = [
  { key: 'city', label: '城市', description: '城市形象素材', options: cities },
  { key: 'intangible', label: '非遗文化', description: '非遗主题素材', options: intangibleTopics },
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
  dialogue: '',
  customAssets: [],
  styleLock: true,
  copyrightEnabled: true
})

const mediaOptions = ref<MediaOptions | null>(null)
const mediaOptionsError = ref('')

onMounted(async () => {
  try {
    const options = await fetchMediaOptions()
    mediaOptions.value = options
    form.voiceProvider = options.defaultVoiceProvider
    form.videoProvider = options.defaultVideoProvider
  } catch {
    mediaOptionsError.value = '服务选项加载失败，请刷新页面后重试'
  }
})

const activeAssetCategory = ref<AssetCategoryKey>('city')
const selectedAssetValues = reactive<Record<AssetCategoryKey, string>>({
  city: form.city,
  intangible: '',
  scenic: ''
})
const activeAssetCategoryInfo = computed(() => assetCategories.find((item) => item.key === activeAssetCategory.value) ?? assetCategories[0])
const activeAssetOptions = computed(() => activeAssetCategoryInfo.value.options)
const activeAssetValue = computed({
  get: () => selectedAssetValues[activeAssetCategory.value],
  set: (value: string) => {
    selectedAssetValues[activeAssetCategory.value] = value
    if (activeAssetCategory.value === 'city') form.city = value
    if (activeAssetCategory.value === 'intangible') form.theme = value
    if (activeAssetCategory.value === 'scenic') form.scenic = value
  }
})

const selectedSite = computed(() => scenicSites.find((s) => s.name === form.scenic) ?? scenicSites[0])
const previewShotCount = computed(() => Math.max(4, Math.round(form.duration / 7)))
const selectedVoiceLabel = computed(() => mediaOptions.value?.voiceProviders
  .find((option) => option.id === form.voiceProvider)?.label ?? '加载中')
const selectedVideoLabel = computed(() => mediaOptions.value?.videoProviders
  .find((option) => option.id === form.videoProvider)?.label ?? '加载中')

function selectAssetCategory(category: AssetCategoryKey) {
  activeAssetCategory.value = category
}

function assetOptionLabel(category: AssetCategoryKey, value: string) {
  if (category !== 'scenic') return value
  const site = scenicSites.find((item) => item.name === value)
  return site ? `${site.name}（${site.city}）` : value
}

function handleFileChange(file: { name: string }) {
  form.customAssets = [...new Set([...form.customAssets, file.name])]
}

function handleFileRemove(file: { name: string }) {
  form.customAssets = form.customAssets.filter((name) => name !== file.name)
}

async function submit() {
  if (!mediaOptions.value) {
    ElMessage.error(mediaOptionsError.value || '正在加载服务选项')
    return
  }
  if (!mediaOptions.value.voiceProviders.some((option) => option.id === form.voiceProvider && option.available)
      || !mediaOptions.value.videoProviders.some((option) => option.id === form.videoProvider && option.available)) {
    ElMessage.warning('请选择已接入的配音和视频服务')
    return
  }
  if (!activeAssetValue.value) {
    ElMessage.warning(`请选择「${activeAssetCategoryInfo.value.label}」下的具体目录`)
    return
  }
  const findings = checkText(`${form.city}${form.scenic}${form.theme}${form.audience}${form.style}${form.dialogue}`)
  if (findings.some((f) => f.severity === 'high')) {
    complianceStore.runSafetyCheck({ script: `${form.scenic} ${form.theme}`, voiceover: form.dialogue, visual: '' }, '生成参数')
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
        <div class="strategy-row">
          <div class="strategy-item">
            <div>
              <strong>画风锁定</strong>
              <p class="muted">统一风格后缀与色板，避免同任务画风漂移</p>
            </div>
            <el-switch v-model="form.styleLock" />
          </div>
          <div class="strategy-item">
            <div>
              <strong>隐形水印 + 授权校验</strong>
              <p class="muted">生成素材嵌入 LSB 溯源水印，替换素材先校验授权</p>
            </div>
            <el-switch v-model="form.copyrightEnabled" />
          </div>
        </div>
        <el-form label-position="top" class="param-form">
          <div class="form-grid">
            <div class="asset-hierarchy-panel">
              <div class="asset-hierarchy-heading">
                <div>
                  <strong>素材一级分类</strong>
                  <span>先选分类，再选下一级目录</span>
                </div>
                <span class="asset-hierarchy-path">city / intangible / scenic</span>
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
          </div>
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
            <el-upload
              drag
              multiple
              :auto-upload="false"
              accept="image/*,audio/*,video/*"
              :on-change="handleFileChange"
              :on-remove="handleFileRemove"
              class="upload-box"
            >
              <el-icon class="upload-icon"><UploadFilled /></el-icon>
              <div class="upload-text">拖拽素材到这里，或点击选择</div>
              <template #tip>
                <div class="muted upload-tip">支持图片、音频、视频，系统将优先使用自定义素材</div>
              </template>
            </el-upload>
          </el-form-item>
          <el-button type="primary" size="large" class="submit-btn" :icon="MagicStick" :disabled="!mediaOptions" @click="submit">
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
        <p class="muted provider-preview">配音：{{ selectedVoiceLabel }} · 视频：{{ selectedVideoLabel }}</p>
        <div class="compliance-strip" :class="{ locked: form.styleLock && form.copyrightEnabled }">
          <el-icon><Lock v-if="form.styleLock && form.copyrightEnabled" /><CircleCheck v-else /></el-icon>
          <span>
            {{
              form.styleLock && form.copyrightEnabled
                ? '生成策略：画风锁定 + 版权合规模块已启用'
                : '生成策略：未启用完整合规保护'
            }}
          </span>
        </div>
        <ol class="pipeline">
          <li>RAG 检索浙江文旅真实素材</li>
          <li>LLM 生成文案与结构化分镜</li>
          <li>准备本地或 RAG 图片素材</li>
          <li>按所选服务生成配音与视频，FFmpeg 合成 MP4</li>
        </ol>
      </section>
    </div>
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
