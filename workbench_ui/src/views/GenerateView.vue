<script setup lang="ts">
import { computed, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { CircleCheck, Download, Lock, MagicStick, Picture, UploadFilled, VideoCamera } from '@element-plus/icons-vue'
import type { GenerateParams } from '@/types'
import { audiences, cities, scenicSites, styles, themes } from '@/utils/mock'
import { useTaskStore } from '@/stores/tasks'
import { useComplianceStore } from '@/stores/compliance'
import { generatePoster } from '@/api/modules'
import SceneThumb from '@/components/SceneThumb.vue'
import { checkText } from '@/utils/safety'

const router = useRouter()
const route = useRoute()
const taskStore = useTaskStore()
const complianceStore = useComplianceStore()
const mode = ref<'video' | 'poster'>(route.query.type === 'poster' ? 'poster' : 'video')
const posterVisible = ref(false)
const posterResult = ref<any>(null)
const posterLoading = ref(false)

const posterStyleOptions = ['国风', '水墨', '极简', '复古', '现代']

watch(mode, (value) => {
  if (value === 'poster' && !posterStyleOptions.includes(form.style)) {
    form.style = '国风'
  }
  if (value === 'video' && !styles.includes(form.style)) {
    form.style = '唯美抒情'
  }
})

const form = reactive<GenerateParams>({
  city: '杭州',
  scenic: '西湖',
  theme: '自然风光',
  audience: '年轻人',
  style: '唯美抒情',
  duration: 30,
  dialogue: '',
  customAssets: [],
  styleLock: true,
  copyrightEnabled: true
})

const cityScenicSites = computed(() => scenicSites.filter((site) => site.city === form.city))
const selectedSite = computed(() => scenicSites.find((s) => s.name === form.scenic) ?? scenicSites[0])
const previewShotCount = computed(() => Math.max(4, Math.round(form.duration / 7)))

function handleCityChange() {
  form.scenic = cityScenicSites.value[0]?.name ?? ''
}

function handleScenicChange() {
  const site = scenicSites.find((s) => s.name === form.scenic)
  if (site) form.city = site.city
}

function handleFileChange(file: { name: string }) {
  form.customAssets = [...new Set([...form.customAssets, file.name])]
}

function handleFileRemove(file: { name: string }) {
  form.customAssets = form.customAssets.filter((name) => name !== file.name)
}

async function submit() {
  if (!form.scenic) {
    ElMessage.warning('请选择景区')
    return
  }
  if (!cityScenicSites.value.some((site) => site.name === form.scenic)) {
    ElMessage.warning('请选择当前城市对应的景区')
    return
  }
  const findings = checkText(`${form.scenic}${form.theme}${form.audience}${form.style}${form.dialogue}`)
  if (findings.some((f) => f.severity === 'high')) {
    complianceStore.runSafetyCheck({ script: `${form.scenic} ${form.theme}`, voiceover: form.dialogue, visual: '' }, '生成参数')
    ElMessage.error('生成参数未通过内容安全预检，请修改后重试')
    return
  }
  if (mode.value === 'poster') {
    posterLoading.value = true
    try {
      const poster = await generatePoster({
        city: form.city,
        scenicSpot: form.scenic,
        theme: form.theme,
        style: form.style,
        customMaterials: form.dialogue
      })
      posterResult.value = poster
      posterVisible.value = true
      ElMessage.success('宣传海报已生成')
      return
    } catch (error: any) {
      ElMessage.error(error?.message || '海报生成失败')
      return
    } finally {
      posterLoading.value = false
    }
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
            <h2>{{ mode === 'poster' ? '海报生成参数' : '视频生成参数' }}</h2>
            <p class="sub">{{ mode === 'poster' ? '一键生成浙江文旅宣传海报' : '填写需求后一键提交，系统将按全链路自动生成短视频' }}</p>
          </div>
        </div>
        <div class="mode-switch">
          <el-radio-group v-model="mode" size="large">
            <el-radio-button value="video">
              <el-icon style="vertical-align:-3px;margin-right:4px"><VideoCamera /></el-icon>
              短视频
            </el-radio-button>
            <el-radio-button value="poster">
              <el-icon style="vertical-align:-3px;margin-right:4px"><Picture /></el-icon>
              宣传海报
            </el-radio-button>
          </el-radio-group>
          <span v-if="mode === 'poster'" class="muted">当前将生成文旅宣传海报 PNG</span>
          <span v-else class="muted">当前将生成短视频分镜与 MP4 成片</span>
        </div>
        <div v-if="mode === 'video'" class="strategy-row">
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
            <el-form-item label="城市">
              <el-select v-model="form.city" placeholder="选择城市" @change="handleCityChange">
                <el-option v-for="city in cities" :key="city" :label="city" :value="city" />
              </el-select>
            </el-form-item>
            <el-form-item label="景区 / 地标">
              <el-select
                v-model="form.scenic"
                filterable
                :placeholder="cityScenicSites.length ? '选择景区' : '该城市暂无景区数据'"
                :disabled="cityScenicSites.length === 0"
                @change="handleScenicChange"
              >
                <el-option v-for="site in cityScenicSites" :key="site.name" :label="`${site.name}（${site.city}）`" :value="site.name" />
              </el-select>
            </el-form-item>
            <el-form-item label="主题">
              <el-select v-model="form.theme" placeholder="选择主题">
                <el-option v-for="theme in themes" :key="theme" :label="theme" :value="theme" />
              </el-select>
            </el-form-item>
            <el-form-item label="目标人群">
              <el-select v-model="form.audience" placeholder="选择人群">
                <el-option v-for="audience in audiences" :key="audience" :label="audience" :value="audience" />
              </el-select>
            </el-form-item>
            <el-form-item :label="mode === 'poster' ? '海报风格' : '视频风格'">
              <el-select v-model="form.style" placeholder="选择风格">
                <el-option v-for="style in mode === 'poster' ? posterStyleOptions : styles" :key="style" :label="style" :value="style" />
              </el-select>
            </el-form-item>
            <el-form-item v-if="mode === 'video'" label="目标时长">
              <el-input-number v-model="form.duration" :min="15" :max="180" :step="15" class="duration-input" />
              <span class="muted duration-suffix">秒</span>
            </el-form-item>
          </div>
          <el-form-item :label="mode === 'poster' ? '宣传语 / 补充内容' : '对话栏'">
            <el-input
              v-model="form.dialogue"
              type="textarea"
              :rows="4"
              resize="none"
              maxlength="300"
              show-word-limit
              :placeholder="mode === 'poster' ? '输入宣传语或素材说明，参与海报文案生成' : '输入视频对白或补充需求，提交后将参与文案与分镜生成'"
              class="dialogue-input"
            />
          </el-form-item>
          <el-form-item v-if="mode === 'video'" label="自定义素材（可选）">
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
          <el-button type="primary" size="large" class="submit-btn" :icon="mode === 'poster' ? Picture : MagicStick" :loading="posterLoading" @click="submit">
            {{ mode === 'poster' ? '生成宣传海报' : '一键生成短视频' }}
          </el-button>
        </el-form>
      </section>

      <section v-if="mode === 'video'" class="band preview-band">
        <div class="band-title">
          <div>
            <h2>方案预览</h2>
            <p class="sub">{{ selectedSite.name }} · {{ selectedSite.label }}</p>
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
          <li>文生图生成统一画风画面</li>
          <li>AI 配音配乐，FFmpeg 合成 MP4</li>
        </ol>
      </section>
      <section v-else class="band preview-band poster-preview-band">
        <div class="band-title">
          <div>
            <h2>海报预览</h2>
            <p class="sub">{{ selectedSite.name }} · {{ form.style }} 风格</p>
          </div>
        </div>
        <div class="poster-placeholder">
          <div class="poster-placeholder-mark">浙</div>
          <strong>{{ form.scenic }} · 江南入画</strong>
          <span>山水之间 · 看见人间</span>
          <em>AI 生成后自动写入隐形溯源水印</em>
        </div>
        <div class="poster-note">可选竖版宣传海报：1080 x 1440 PNG</div>
      </section>
    </div>

    <el-dialog v-model="posterVisible" title="宣传海报已生成" width="min(720px, 94vw)" destroy-on-close>
      <div v-if="posterResult" class="poster-dialog">
        <img :src="posterResult.url" alt="宣传海报" />
        <div class="poster-dialog-copy">
          <div class="poster-dialog-title">{{ posterResult.headline }}</div>
          <div class="poster-dialog-sub">{{ posterResult.subtitle }}</div>
          <p v-if="posterResult.promotion" class="poster-promotion">宣传语：{{ posterResult.promotion }}</p>
          <p>{{ posterResult.body }}</p>
          <div class="muted">来源：{{ posterResult.source === 'RAG+LLM' ? 'RAG + LLM' : '本地文旅素材引擎' }} · LSB 隐形水印已写入</div>
          <div class="poster-dialog-actions">
            <el-button type="primary" tag="a" :href="posterResult.url" download :icon="Download">下载 PNG 海报</el-button>
            <el-button :icon="Picture" @click="router.push('/posters')">打开海报库</el-button>
          </div>
        </div>
      </div>
    </el-dialog>
  </div>
</template>

<style scoped>
.param-form {
  margin-top: 4px;
}

.form-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 0 16px;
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

.mode-switch {
  display: flex;
  align-items: center;
  gap: 14px;
  margin-bottom: 16px;
}

.poster-preview-band {
  min-height: 520px;
}

.poster-placeholder {
  position: relative;
  aspect-ratio: 3 / 4;
  max-height: 540px;
  border-radius: 8px;
  background:
    radial-gradient(circle at 70% 18%, rgba(255, 213, 122, .35), transparent 26%),
    linear-gradient(160deg, #1d575a 0%, #3f7c72 52%, #c7a26f 100%);
  overflow: hidden;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  color: #fff;
  text-align: center;
}

.poster-placeholder::after {
  content: "";
  position: absolute;
  inset: 0;
  background: linear-gradient(180deg, transparent 55%, rgba(8, 22, 24, .62));
}

.poster-placeholder > * {
  position: relative;
  z-index: 1;
}

.poster-placeholder-mark {
  width: 52px;
  height: 52px;
  border-radius: 12px;
  display: grid;
  place-items: center;
  background: rgba(255, 255, 255, .92);
  color: var(--primary);
  font-weight: 800;
  font-size: 24px;
  margin-bottom: 16px;
}

.poster-placeholder strong {
  font-size: 30px;
  letter-spacing: 0;
}

.poster-placeholder span {
  margin-top: 8px;
  color: rgba(255, 255, 255, .86);
}

.poster-placeholder em {
  margin-top: 46px;
  font-size: 12px;
  font-style: normal;
  opacity: .8;
}

.poster-note {
  margin-top: 12px;
  color: var(--muted);
  font-size: 12px;
  text-align: center;
}

.poster-dialog {
  display: grid;
  grid-template-columns: minmax(0, 1fr) minmax(220px, 40%);
  gap: 18px;
  align-items: center;
}

.poster-dialog img {
  width: 100%;
  max-height: 76vh;
  object-fit: contain;
  border-radius: 8px;
  border: 1px solid var(--line);
}

.poster-dialog-copy {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 10px;
}

.poster-dialog-title {
  font-size: 26px;
  font-weight: 800;
}

.poster-dialog-sub {
  color: var(--primary);
  font-weight: 600;
}

.poster-dialog p {
  margin: 0;
  color: var(--muted);
  line-height: 1.7;
}

.poster-promotion {
  color: var(--accent) !important;
  font-weight: 600;
  background: #fef3dc;
  border-radius: 6px;
  padding: 6px 8px;
}

.poster-dialog-actions {
  display: flex;
  gap: 8px;
  margin-top: 8px;
}

@media (max-width: 720px) {
  .poster-dialog {
    grid-template-columns: 1fr;
  }
}

@media (max-width: 720px) {
  .form-grid {
    grid-template-columns: 1fr;
  }
  .strategy-row {
    grid-template-columns: 1fr;
  }
}
</style>
