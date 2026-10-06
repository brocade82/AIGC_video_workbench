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
async function load() {
  loading.value = true
  error.value = ''
  try { materials.value = (await fetchStage2Materials()).filter(item => item.kind === 'text') }
  catch (e) { error.value = message(e) }
  finally { loading.value = false }
}
async function upload(event: Event) {
  const input = event.target as HTMLInputElement
  const files = Array.from(input.files || [])
  if (!files.length) return
  if (files.length > 20 || files.some(file => !/\.(txt|md|text)$/i.test(file.name))) {
    ElMessage.warning('每次最多上传 20 个 TXT、MD、TEXT 文本；图片请上传到素材库')
    input.value = ''
    return
  }
  if (files.some(file => file.size === 0 || file.size > 1024 * 1024)) {
    ElMessage.warning('参考文本不能为空，每个文件不得超过 1 MB')
    input.value = ''
    return
  }
  busy.value = true; emit('busy', true)
  try {
    await uploadStage2Materials(files)
    await load()
    ElMessage.success('参考文本已保存，后续文案与分镜生成会使用')
  } catch (e) { ElMessage.error(message(e)) }
  finally { busy.value = false; emit('busy', false); input.value = '' }
}
async function remove(item: Stage2Material) {
  try { await ElMessageBox.confirm(`移除“${item.filename}”后，后续文案与分镜生成不再引用它。已有项目不受影响。`, '移除参考文本', {type: 'warning'}) }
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
    <div class="reference-heading"><strong>文案参考文本</strong><el-button link :disabled="busy || loading" @click="load">刷新</el-button></div>
    <p class="muted">上传景区介绍、历史资料或创作要求，作为文案与分镜生成的参考。文本保存在本地，供后续所有项目共用，移除后不再引用。</p>
    <input type="file" multiple accept=".txt,.md,.text" :disabled="busy" aria-label="上传文案参考文本" @change="upload" />
    <p class="muted">支持 TXT、MD、TEXT，每次最多 20 个文件，每个不超过 1 MB，编码为 UTF-8 或 GBK。图片、音频和视频统一在<router-link to="/assets">素材库</router-link>管理。</p>
    <p v-if="busy" role="status">正在保存参考文本…</p>
    <el-alert v-if="error" :title="error" type="warning" :closable="false" />
    <div v-if="materials.length" class="reference-list">
      <div v-for="item in materials" :key="`${item.kind}/${item.filename}`" class="reference-item">
        <el-tag size="small">文本</el-tag>
        <span class="reference-filename">{{ item.filename }} <small>{{ Math.max(1, Math.round(item.size / 1024)) }} KB</small></span>
        <el-button link type="danger" :disabled="busy" @click="remove(item)">移除</el-button>
      </div>
    </div>
    <p v-else-if="!loading && !error" class="muted">尚未上传参考文本，生成时将使用现有文旅知识库。</p>
  </section>
</template>

<style scoped>
.reference-materials { width: 100%; }
.reference-heading, .reference-item { display: flex; align-items: center; gap: 12px; }
.reference-heading { justify-content: space-between; }
.reference-list { display: grid; gap: 8px; margin-top: 12px; max-height: 280px; overflow: auto; }
.reference-item { padding: 8px; border: 1px solid var(--line); border-radius: 6px; }
.reference-filename { flex: 1; min-width: 0; overflow-wrap: anywhere; }
.reference-item .el-tag, .reference-item .el-button { flex-shrink: 0; }
.reference-item small { color: var(--muted); margin-left: 8px; }
.muted { font-size: 12px; line-height: 1.7; }
input { max-width: 100%; }
</style>
