<script setup lang="ts">
import { computed, onUnmounted, reactive, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { createImageJob, fetchImageJobs, fetchImageOptions, retryImageJob, uploadImageGenerationInput } from '@/api/modules'
import type { ImageJobDetail, ImageJobRequest, ImageGenerationInput } from '@/api/modules'
import ImageOriginTag from '@/components/ImageOriginTag.vue'

const router = useRouter()
const options = ref<Awaited<ReturnType<typeof fetchImageOptions>>>()
const jobs = ref<ImageJobDetail[]>([])
const loading = ref(false)
const submitting = ref(false)
const error = ref('')
const uploading = ref(false)
const references = ref<ImageGenerationInput[]>([])
const mask = ref<ImageGenerationInput>()
const referencePicker = ref<HTMLInputElement>()
const maskPicker = ref<HTMLInputElement>()
const form = reactive({ provider: '', mode: 'text-to-image', prompt: '', negativePrompt: '', width: 1024, height: 1024, count: 1,
  seed: undefined as number | undefined, steps: 30, cfg: 1, denoise: 1, sampler: 'euler', scheduler: 'simple',
  fitMode: '填充', refImageSize: '自动', optimizePrompt: true, optimizerLanguage: '自动' })
const provider = computed(() => options.value?.providers.find(p => p.id === form.provider))
const isQwen = computed(() => !!provider.value?.modes?.includes('image-to-image'))
const isEditing = computed(() => form.mode === 'image-to-image')
const maxReferences = computed(() => provider.value?.settings?.maxReferenceImages || 10)
const running = computed(() => jobs.value.some(j => ['QUEUED', 'RUNNING'].includes(j.job.status)))
const canSubmit = computed(() => provider.value?.available && !running.value && !submitting.value && !uploading.value && !error.value && (!isEditing.value || references.value.length > 0))
let timer: ReturnType<typeof setTimeout> | undefined
let disposed = false
const statuses: Record<string, string> = { QUEUED: '等待生成', RUNNING: '正在生成', COMPLETED: '已完成', PARTIAL: '部分完成', FAILED: '生成失败', INTERRUPTED: '等待恢复', PENDING: '等待生成', REMOVED: '图片已删除' }
const statusLabel = (status: string) => statuses[status] || status
watch(() => form.provider, () => { if (!isQwen.value) form.mode = 'text-to-image' })
function errorMessage(e: unknown, fallback: string) {
  const failure = e as { response?: { data?: { message?: string } }; message?: string }
  return failure.response?.data?.message || failure.message || fallback
}
async function uploadFiles(event: Event, asMask = false) {
  const picker = event.target as HTMLInputElement
  const files = Array.from(picker.files || []); picker.value = ''
  if (!files.length) return
  if (!asMask && references.value.length + files.length > maxReferences.value) { ElMessage.warning(`最多上传 ${maxReferences.value} 张参考图`); return }
  uploading.value = true
  try {
    for (const file of files) {
      if (!['image/png', 'image/jpeg'].includes(file.type) || file.size > 20 * 1024 * 1024) throw new Error('请上传不超过 20MB 的 PNG/JPG 图片')
      const image = await uploadImageGenerationInput(file)
      if (disposed) return
      if (asMask) mask.value = image
      else references.value.push(image)
    }
  } catch (e) { ElMessage.error(errorMessage(e, '图片上传失败')) }
  finally { uploading.value = false }
}
function removeReference(index: number) {
  references.value.splice(index, 1)
  if (index === 0) mask.value = undefined
}
function useReferenceRatio() {
  const image = references.value[0]; if (!image) return
  const maximum = options.value?.maxDimension || 2048
  const area = Math.min(form.width * form.height, options.value?.maxPixels || 4194304)
  const scale = Math.min(Math.sqrt(area / (image.width * image.height)), maximum / image.width, maximum / image.height)
  form.width = Math.max(64, Math.floor(image.width * scale / 32) * 32)
  form.height = Math.max(64, Math.floor(image.height * scale / 32) * 32)
}

async function refresh() {
  if (loading.value) return
  clearTimeout(timer)
  loading.value = true
  try {
    const [config, history] = await Promise.all([fetchImageOptions(), fetchImageJobs()])
    if (disposed) return
    options.value = config
    jobs.value = history
    if (!form.provider) form.provider = config.providers.find(p => p.id === 'comfyui-qwen-image')?.id || config.providers[0]?.id || ''
    error.value = ''
  } catch (e) {
    error.value = e instanceof Error ? e.message : '加载失败，请检查后端服务'
  } finally {
    loading.value = false
    if (!disposed && running.value && !error.value) timer = setTimeout(refresh, 2500)
  }
}
async function submit() {
  if (!canSubmit.value) return
  if (!form.prompt.trim()) { ElMessage.warning('请填写图片描述'); return }
  if (form.width * form.height > (options.value?.maxPixels || 4194304)) { ElMessage.warning('图片宽高的总像素超出允许范围'); return }
  if (isEditing.value && mask.value && (mask.value.width !== references.value[0]?.width || mask.value.height !== references.value[0]?.height)) {
    ElMessage.warning('遮罩尺寸必须与第一张参考图一致'); return
  }
  submitting.value = true
  clearTimeout(timer)
  try {
    const payload: ImageJobRequest = { provider: form.provider, mode: form.mode, prompt: form.prompt, negativePrompt: form.negativePrompt,
      width: form.width, height: form.height, count: form.count, seed: form.seed == null ? undefined : form.seed }
    if (isQwen.value) Object.assign(payload, { steps: form.steps, cfg: form.cfg, denoise: form.denoise, sampler: form.sampler,
      scheduler: form.scheduler, fitMode: form.fitMode, refImageSize: form.refImageSize,
      optimizePrompt: form.optimizePrompt, optimizerLanguage: form.optimizerLanguage })
    if (isEditing.value) { payload.referenceImageIds = references.value.map(image => image.id); payload.maskImageId = mask.value?.id }
    await createImageJob(payload)
    await refresh()
    ElMessage.success('图片生成任务已提交')
  } catch (e) { ElMessage.error(errorMessage(e, '提交失败')) }
  finally { submitting.value = false }
}
async function retry(id: number) {
  submitting.value = true
  clearTimeout(timer)
  try { await retryImageJob(id); await refresh() }
  catch (e) { ElMessage.error(e instanceof Error ? e.message : '重试失败') }
  finally { submitting.value = false }
}
void refresh()
onUnmounted(() => { disposed = true; clearTimeout(timer) })
</script>

<template>
  <div class="page image-page">
    <section class="band">
      <div class="band-title">
        <div><h2>AI 图片生成</h2><p class="sub">文字生成图片，或上传参考图进行编辑；结果保存到 AI 图片分区</p></div>
        <el-button @click="router.push({ path: '/assets', query: { origin: 'AI' } })">查看 AI 图片</el-button>
      </div>
      <el-alert v-if="error" :title="error" type="error" :closable="false"><el-button link @click="refresh">重新加载</el-button></el-alert>
      <el-alert v-else-if="!provider?.available" title="图片生成服务暂不可用" description="请确认服务配置和云端连接已就绪。" type="info" :closable="false" />
      <el-form label-position="top" class="image-form">
        <el-form-item label="图片生成服务">
          <el-select v-model="form.provider" :disabled="loading || !options">
            <el-option v-for="p in options?.providers || []" :key="p.id" :value="p.id" :label="p.label + (p.available ? '' : '（未配置）')" />
          </el-select>
        </el-form-item>
        <el-form-item label="生成方式">
          <el-radio-group v-model="form.mode">
            <el-radio-button value="text-to-image">文生图</el-radio-button>
            <el-radio-button value="image-to-image" :disabled="!isQwen">图生图 / 图片编辑</el-radio-button>
          </el-radio-group>
        </el-form-item>
        <div v-if="isEditing" class="reference-section">
          <div class="band-title"><div><strong>参考图片</strong><p class="sub">第一张是主要编辑对象，其余可作为人物、风格或场景参考，最多 {{ maxReferences }} 张</p></div>
            <el-button :disabled="uploading || references.length >= maxReferences" :loading="uploading" @click="referencePicker?.click()">上传参考图</el-button></div>
          <input ref="referencePicker" type="file" accept="image/png,image/jpeg" multiple hidden @change="uploadFiles($event)">
          <div class="reference-grid">
            <div v-for="(image, index) in references" :key="image.id" class="reference-card">
              <el-image :src="image.url" :preview-src-list="[image.url]" fit="contain" preview-teleported />
              <div class="reference-footer"><span>{{ index === 0 ? '主图' : `参考 ${index + 1}` }} · {{ image.width }}×{{ image.height }}</span><el-button link type="danger" :disabled="uploading" @click="removeReference(index)">移除</el-button></div>
            </div>
          </div>
          <p v-if="!references.length" class="muted">请上传 PNG/JPG 图片，单张不超过 20MB。</p>
          <div class="mask-row"><el-button :disabled="!references.length || uploading" @click="maskPicker?.click()">{{ mask ? '替换局部编辑遮罩' : '添加局部编辑遮罩（可选）' }}</el-button>
            <el-button v-if="references.length" @click="useReferenceRatio">沿用主图比例</el-button>
            <span class="muted">遮罩白色区域修改、黑色区域保留；尺寸与主图一致</span></div>
          <input ref="maskPicker" type="file" accept="image/png,image/jpeg" hidden @change="uploadFiles($event, true)">
          <div v-if="mask" class="mask-preview"><el-image :src="mask.url" :preview-src-list="[mask.url]" fit="contain" /><span>{{ mask.name }}</span><el-button link type="danger" @click="mask = undefined">移除遮罩</el-button></div>
        </div>
        <el-form-item :label="isEditing ? '图片编辑要求' : '图片描述'">
          <el-input v-model="form.prompt" type="textarea" :rows="4" maxlength="2000" show-word-limit :placeholder="isEditing ? '描述如何修改参考图，例如：保留建筑结构，将场景改为夜景，并添加温暖灯光' : '描述主体、环境、构图、画面风格或需要显示的文字'" />
        </el-form-item>
        <el-form-item label="反向描述（可选）">
          <el-input v-model="form.negativePrompt" maxlength="2000" placeholder="填写不希望出现在图片中的内容，需工作流支持" />
        </el-form-item>
        <div class="dimensions">
          <el-form-item label="图片宽度"><el-input-number v-model="form.width" :min="64" :max="options?.maxDimension || 2048" :step="32" step-strictly /></el-form-item>
          <el-form-item label="图片高度"><el-input-number v-model="form.height" :min="64" :max="options?.maxDimension || 2048" :step="32" step-strictly /></el-form-item>
          <el-form-item label="图片数量"><el-input-number v-model="form.count" :min="1" :max="options?.maxCount || 8" /></el-form-item>
          <el-form-item label="随机种子（可选）"><el-input-number v-model="form.seed" :min="0" :max="9007199254740983" :precision="0" :controls="false" placeholder="留空自动生成" /></el-form-item>
        </div>
        <el-collapse v-if="isQwen" class="advanced-settings">
          <el-collapse-item title="采样与编辑设置" name="sampling">
            <div class="dimensions">
              <el-form-item label="采样步数"><el-input-number v-model="form.steps" :min="1" :max="150" :precision="0" /></el-form-item>
              <el-form-item label="提示词引导强度（CFG）"><el-input-number v-model="form.cfg" :min="0" :max="20" :step="0.1" :precision="2" /></el-form-item>
              <el-form-item label="降噪强度"><el-input-number v-model="form.denoise" :min="0.01" :max="1" :step="0.05" :precision="2" /></el-form-item>
              <el-form-item label="采样器"><el-select v-model="form.sampler" filterable><el-option v-for="value in provider?.settings.samplers" :key="value" :value="value" :label="value" /></el-select></el-form-item>
              <el-form-item label="调度器"><el-select v-model="form.scheduler"><el-option v-for="value in provider?.settings.schedulers" :key="value" :value="value" :label="value" /></el-select></el-form-item>
            </div>
            <div v-if="isEditing" class="dimensions">
              <el-form-item label="参考图适配"><el-select v-model="form.fitMode"><el-option v-for="value in provider?.settings.fitModes" :key="value" :value="value" :label="value" /></el-select></el-form-item>
              <el-form-item label="参考图编码尺寸"><el-select v-model="form.refImageSize"><el-option v-for="value in provider?.settings.refImageSizes" :key="value" :value="value" :label="value" /></el-select></el-form-item>
            </div>
            <div class="dimensions">
              <el-form-item label="Qwen 提示词优化"><el-switch v-model="form.optimizePrompt" /></el-form-item>
              <el-form-item v-if="form.optimizePrompt" label="优化输出语言"><el-select v-model="form.optimizerLanguage"><el-option v-for="value in provider?.settings.optimizerLanguages" :key="value" :value="value" :label="value" /></el-select></el-form-item>
            </div>
            <p class="muted">提示词优化会结合文字与参考图改写描述，首次加载可能较慢。输出统一为所选宽高，恢复填充画面后按比例缩放并居中裁剪。</p>
          </el-collapse-item>
        </el-collapse>
        <p class="muted">生成后进入待审核；审核通过后可选作分镜图片。向量化未配置时先保存图片，稍后可补建索引。</p>
        <el-button type="primary" :disabled="!canSubmit" :loading="submitting" @click="submit">{{ running ? '已有任务正在生成' : isEditing ? '编辑图片并保存' : '生成图片并保存' }}</el-button>
      </el-form>
    </section>
    <section class="band">
      <div class="band-title"><div><h2>最近生成任务</h2><p class="sub">保留最近 30 个任务；失败重试会保留已成功的图片</p></div><el-button :loading="loading" @click="refresh">刷新</el-button></div>
      <div v-if="!jobs.length" class="empty-tip">暂无图片生成任务</div>
      <article v-for="entry in jobs" :key="entry.job.id" class="image-job">
        <div class="job-heading"><strong :title="entry.job.prompt">{{ entry.job.prompt }}</strong><el-tag>{{ statusLabel(entry.job.status) }}</el-tag></div>
        <p class="muted">{{ entry.job.model }} · {{ entry.job.mode === 'image-to-image' ? '图生图' : '文生图' }} · {{ entry.job.width }}×{{ entry.job.height }} · {{ entry.job.createdAt?.replace('T', ' ').slice(0, 16) }}<span v-if="entry.job.provider === 'comfyui-qwen-image'"> · {{ entry.job.steps }} 步 · CFG {{ entry.job.cfg }} · {{ entry.job.sampler }}</span></p>
        <p>{{ entry.job.message }} <span v-if="entry.job.status === 'RUNNING'">（第 {{ entry.job.currentImage || 1 }}/{{ entry.job.total }} 张）</span></p>
        <el-progress :percentage="Math.round((entry.job.completed + entry.job.failed) / Math.max(entry.job.total, 1) * 100)" :status="entry.job.status === 'COMPLETED' ? 'success' : undefined" />
        <div class="result-grid">
          <div v-for="item in entry.items" :key="item.imageNo" class="result-card">
            <el-image v-if="item.url" :src="item.url" :preview-src-list="[item.url]" fit="contain" preview-teleported />
            <div v-else class="image-placeholder">{{ statusLabel(item.status) }}</div>
            <div class="result-info"><ImageOriginTag origin="AI" /><span>第 {{ item.imageNo }} 张</span></div>
            <p v-if="item.assetId" class="muted">已保存 · {{ item.licenseStatus === 'AUTHORIZED' ? '已授权' : item.licenseStatus === 'BLOCKED' ? '受限' : '待审核' }} · {{ item.indexStatus === 'INDEXED' ? '已建索引' : item.indexStatus === 'FAILED' ? '索引待重试' : '待建索引' }}</p>
            <p v-if="item.error" class="result-error">{{ item.error }}</p>
          </div>
        </div>
        <el-button v-if="['FAILED', 'PARTIAL', 'INTERRUPTED'].includes(entry.job.status)" :disabled="!options?.providers.some(p => p.id === entry.job.provider && p.available) || running || submitting" @click="retry(entry.job.id)">重试未完成图片</el-button>
      </article>
    </section>
  </div>
</template>

<style scoped>
.image-page { max-width: 1600px; margin: auto; }
.image-form { margin-top: 20px; }
.dimensions { display: flex; gap: 20px; flex-wrap: wrap; }
.dimensions .el-select { width: 210px; }
.reference-section { padding: 16px; background: var(--el-fill-color-light); border-radius: 8px; margin-bottom: 20px; }
.reference-grid { display: grid; grid-template-columns: repeat(auto-fill, minmax(160px, 1fr)); gap: 12px; margin-top: 16px; }
.reference-card { border: 1px solid var(--line); border-radius: 6px; overflow: hidden; }
.reference-card .el-image { width: 100%; height: 140px; }
.reference-footer { display: flex; align-items: center; justify-content: space-between; padding: 4px 8px; font-size: 12px; }
.mask-row { display: flex; align-items: center; gap: 12px; flex-wrap: wrap; margin-top: 12px; }
.mask-preview { display: flex; align-items: center; gap: 12px; margin-top: 12px; }
.mask-preview .el-image { width: 100px; height: 80px; }
.advanced-settings { margin: 12px 0 20px; }
.image-job { border-top: 1px solid var(--line); padding: 18px 0; }
.job-heading { display: flex; align-items: center; gap: 12px; }
.job-heading strong { flex: 1; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.result-grid { display: grid; grid-template-columns: repeat(auto-fill, minmax(220px, 1fr)); gap: 14px; margin: 14px 0; }
.result-card { border: 1px solid var(--line); border-radius: 8px; overflow: hidden; }
.result-card .el-image, .image-placeholder { width: 100%; height: 220px; background: #edf2f2; }
.image-placeholder { display: flex; align-items: center; justify-content: center; color: var(--muted); }
.result-info { display: flex; align-items: center; gap: 12px; padding: 10px; }
.result-card p { margin: 0; padding: 0 10px 10px; font-size: 12px; }
.result-error { color: var(--el-color-danger); overflow-wrap: anywhere; }
</style>
