<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { fetchStage2Materials, uploadStage2Materials, deleteStage2Material } from '@/api/modules'
import type { Stage2Material } from '@/types'

const emit = defineEmits<{ busy: [value: boolean] }>()
const materials = ref<Stage2Material[]>([])
const loading = ref(false)
const busy = ref(false)
const error = ref('')
function message(e: any) { return e?.response?.data?.message || e?.message || '素材操作失败' }
function imageUrl(item: Stage2Material) { return (item.image_url || '').replace(/^\/user_uploads\//, '/stage2-materials/') }
async function load() {
  loading.value = true
  error.value = ''
  try { materials.value = await fetchStage2Materials() }
  catch (e) { error.value = message(e) }
  finally { loading.value = false }
}
async function upload(event: Event) {
  const input = event.target as HTMLInputElement
  const files = Array.from(input.files || [])
  if (!files.length) return
  busy.value = true; emit('busy', true)
  try {
    await uploadStage2Materials(files)
    await load()
    ElMessage.success('参考素材已保存，后续生成会优先使用')
  } catch (e) { ElMessage.error(message(e)) }
  finally { busy.value = false; emit('busy', false); input.value = '' }
}
async function remove(item: Stage2Material) {
  try { await ElMessageBox.confirm(`移除“${item.filename}”后，后续生成不再使用它。已有项目中的图片会保留。`, '移除参考素材', {type: 'warning'}) }
  catch { return }
  busy.value = true; emit('busy', true)
  try { await deleteStage2Material(item.kind, item.filename); await load() }
  catch (e) { ElMessage.error(message(e)) }
  finally { busy.value = false; emit('busy', false) }
}
onMounted(load)
</script>

<template>
  <section class="reference-materials">
    <div class="reference-heading"><strong>生成参考素材</strong><el-button link :disabled="busy || loading" @click="load">刷新</el-button></div>
    <p class="muted">图片和文本保存在本地，供后续所有项目共用。文本用于视频文案，图片排在分镜候选图前面。仅本次项目使用的图片可在素材库中选用。</p>
    <input type="file" multiple accept=".jpg,.jpeg,.png,.webp,.gif,.txt,.md,.text" :disabled="busy" aria-label="上传生成参考素材" @change="upload" />
    <p class="muted">每次最多 20 个文件，图片每个不超过 20 MB，文本每个不超过 1 MB。</p>
    <p v-if="busy" role="status">正在保存素材…</p>
    <el-alert v-if="error" :title="error" type="warning" :closable="false" />
    <div v-if="materials.length" class="reference-list">
      <div v-for="item in materials" :key="`${item.kind}/${item.filename}`" class="reference-item">
        <el-image v-if="item.kind === 'image'" :src="imageUrl(item)" :preview-src-list="[imageUrl(item)]" fit="contain" preview-teleported class="reference-image" />
        <el-tag v-else size="small">文本</el-tag>
        <span>{{ item.filename }} <small>{{ Math.max(1, Math.round(item.size / 1024)) }} KB</small></span>
        <el-button link type="danger" :disabled="busy" @click="remove(item)">移除</el-button>
      </div>
    </div>
    <p v-else-if="!loading && !error" class="muted">尚未上传参考素材，生成时将使用文旅素材库。</p>
  </section>
</template>

<style scoped>
.reference-materials { width: 100%; }
.reference-heading, .reference-item { display: flex; align-items: center; gap: 12px; }
.reference-heading { justify-content: space-between; }
.reference-list { display: grid; gap: 8px; margin-top: 12px; max-height: 280px; overflow: auto; }
.reference-item { padding: 8px; border: 1px solid var(--line); border-radius: 6px; }
.reference-item span { flex: 1; min-width: 0; overflow-wrap: anywhere; }
.reference-item small { color: var(--muted); margin-left: 8px; }
.reference-image { width: 64px; height: 48px; flex-shrink: 0; }
.muted { font-size: 12px; line-height: 1.7; }
input { max-width: 100%; }
</style>
