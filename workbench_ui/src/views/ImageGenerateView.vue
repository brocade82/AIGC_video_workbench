<script setup lang="ts">
import { computed, onUnmounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { createImageJob, fetchImageJobs, fetchImageOptions, retryImageJob } from '@/api/modules'
import type { ImageJobDetail } from '@/api/modules'
import ImageOriginTag from '@/components/ImageOriginTag.vue'

const router = useRouter()
const options = ref<Awaited<ReturnType<typeof fetchImageOptions>>>()
const jobs = ref<ImageJobDetail[]>([])
const loading = ref(false)
const submitting = ref(false)
const error = ref('')
const form = reactive({ provider: '', prompt: '', negativePrompt: '', width: 1024, height: 1024, count: 1, seed: undefined as number | undefined })
const provider = computed(() => options.value?.providers.find(p => p.id === form.provider))
const running = computed(() => jobs.value.some(j => ['QUEUED', 'RUNNING'].includes(j.job.status)))
const canSubmit = computed(() => provider.value?.available && !running.value && !submitting.value && !error.value)
let timer: ReturnType<typeof setTimeout> | undefined
let disposed = false
const statuses: Record<string, string> = { QUEUED: '等待生成', RUNNING: '正在生成', COMPLETED: '已完成', PARTIAL: '部分完成', FAILED: '生成失败', INTERRUPTED: '等待恢复', PENDING: '等待生成', REMOVED: '图片已删除' }
const statusLabel = (status: string) => statuses[status] || status

async function refresh() {
  if (loading.value) return
  clearTimeout(timer)
  loading.value = true
  try {
    const [config, history] = await Promise.all([fetchImageOptions(), fetchImageJobs()])
    if (disposed) return
    options.value = config
    jobs.value = history
    if (!form.provider) form.provider = config.providers[0]?.id || ''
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
  submitting.value = true
  clearTimeout(timer)
  try {
    await createImageJob({ ...form, seed: form.seed == null ? undefined : form.seed })
    await refresh()
    ElMessage.success('图片生成任务已提交')
  } catch (e) { ElMessage.error(e instanceof Error ? e.message : '提交失败') }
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
        <div><h2>AI 文生图</h2><p class="sub">生成的图片单独保存到 AI 图片分区，每张图片独立入库</p></div>
        <el-button @click="router.push({ path: '/assets', query: { origin: 'AI' } })">查看 AI 图片</el-button>
      </div>
      <el-alert v-if="error" :title="error" type="error" :closable="false"><el-button link @click="refresh">重新加载</el-button></el-alert>
      <el-alert v-else-if="!provider?.available" title="文生图服务尚未配置" description="配置云端地址和 API 格式工作流后即可启用。当前仍可在素材库上传和管理图片。" type="info" :closable="false" />
      <el-form label-position="top" class="image-form">
        <el-form-item label="文生图服务">
          <el-select v-model="form.provider" :disabled="loading || !options">
            <el-option v-for="p in options?.providers || []" :key="p.id" :value="p.id" :label="p.label + (p.available ? '' : '（未配置）')" />
          </el-select>
        </el-form-item>
        <el-form-item label="图片描述">
          <el-input v-model="form.prompt" type="textarea" :rows="4" maxlength="2000" show-word-limit placeholder="描述主体、环境、构图和画面风格" />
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
        <p class="muted">生成后进入待审核；审核通过后可选作分镜图片。向量化未配置时先保存图片，稍后可补建索引。</p>
        <el-button type="primary" :disabled="!canSubmit" :loading="submitting" @click="submit">{{ running ? '已有任务正在生成' : '生成图片并保存' }}</el-button>
      </el-form>
    </section>
    <section class="band">
      <div class="band-title"><div><h2>最近生成任务</h2><p class="sub">保留最近 30 个任务；失败重试会保留已成功的图片</p></div><el-button :loading="loading" @click="refresh">刷新</el-button></div>
      <div v-if="!jobs.length" class="empty-tip">暂无图片生成任务</div>
      <article v-for="entry in jobs" :key="entry.job.id" class="image-job">
        <div class="job-heading"><strong :title="entry.job.prompt">{{ entry.job.prompt }}</strong><el-tag>{{ statusLabel(entry.job.status) }}</el-tag></div>
        <p class="muted">{{ entry.job.model }} · {{ entry.job.width }}×{{ entry.job.height }} · {{ entry.job.createdAt?.replace('T', ' ').slice(0, 16) }}</p>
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
