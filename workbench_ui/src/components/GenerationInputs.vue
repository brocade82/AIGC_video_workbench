<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { fetchGenerationRecord, fetchGenerationRecords } from '@/api/modules'
import type { GenerationRecord } from '@/types'

const props = defineProps<{
  projectId?: number; storyboardId?: string; kind?: 'STAGE2' | 'MUSIC'; refreshKey?: string; activeRecordId?: string | null; activeRecordLabel?: string; title?: string
}>()
const expanded = ref(false)
const records = ref<GenerationRecord[]>([])
const selectedId = ref('')
const record = ref<GenerationRecord | null>(null)
const original = ref<GenerationRecord | null>(null)
const loading = ref(false)
const error = ref('')
let requestNumber = 0
const names: Record<string, string> = { STAGE2: '文案与分镜', VIDEO: '视频', VOICE: '配音', MUSIC: '背景音乐' }
const statuses: Record<string, string> = { PREPARING: '准备中', SUBMITTING: '提交中', COMPLETED: '已完成', REUSED: '复用素材', FAILED: '失败' }
const title = computed(() => props.title || (props.kind === 'MUSIC' ? '背景音乐实际生成输入'
  : props.kind === 'STAGE2' ? '阶段二原始生成记录' : '当前镜头实际生成输入'))
const actual = computed(() => record.value?.status === 'REUSED' ? original.value : record.value)
const inputText = computed(() => {
  const input = actual.value?.input
  return input?.text || input?.prompt || input?.input?.prompt || ''
})
const format = (value: unknown) => JSON.stringify(value, null, 2)
function time(value: string) { return new Date(value).toLocaleString('zh-CN', { hour12: false }) }

async function select(id: string) {
  if (!props.projectId || !id) return
  const number = ++requestNumber
  loading.value = true; error.value = ''; record.value = null; original.value = null
  try {
    const next = await fetchGenerationRecord(props.projectId, id)
    const source = next.reusedFrom ? await fetchGenerationRecord(props.projectId, next.reusedFrom) : null
    if (number !== requestNumber) return
    record.value = next; original.value = source
  } catch (e: any) {
    if (number === requestNumber) error.value = e?.response?.data?.message || '生成记录加载失败，请重试'
  } finally { if (number === requestNumber) loading.value = false }
}

async function refresh() {
  if (!props.projectId) return
  const number = ++requestNumber
  loading.value = true; error.value = ''; record.value = null; original.value = null
  try {
    const next = await fetchGenerationRecords(props.projectId, props.storyboardId, props.kind)
    if (number !== requestNumber) return
    records.value = props.kind ? next : next.filter(item => item.kind === 'VIDEO' || item.kind === 'VOICE')
    selectedId.value = records.value.find(item => item.id === props.activeRecordId)?.id || records.value[0]?.id || ''
    if (selectedId.value) await select(selectedId.value)
  } catch (e: any) {
    if (number === requestNumber) error.value = e?.response?.data?.message || '生成记录加载失败，请重试'
  } finally { if (number === requestNumber) loading.value = false }
}

function toggle(event: Event) {
  expanded.value = (event.target as HTMLDetailsElement).open
  if (expanded.value) void refresh()
}
watch(() => [props.projectId, props.storyboardId, props.kind, props.refreshKey], () => {
  ++requestNumber; records.value = []; record.value = null; original.value = null; error.value = ''; loading.value = false
  if (expanded.value) void refresh()
})
async function copy(value: string) {
  try { await navigator.clipboard.writeText(value); ElMessage.success('已复制') }
  catch { ElMessage.warning('无法自动复制，请展开参数后手动复制') }
}
</script>

<template>
  <details class="generation-inputs" @toggle="toggle">
    <summary>{{ title }}</summary>
    <div v-if="expanded" class="record-body" v-loading="loading">
      <div class="record-toolbar">
        <el-select v-if="records.length" v-model="selectedId" aria-label="选择生成记录" @change="select">
          <el-option v-for="item in records" :key="item.id" :value="item.id"
            :label="`${names[item.kind]} · ${time(item.createdAt)} · ${statuses[item.status]}`" />
        </el-select>
        <el-button size="small" :loading="loading" @click="refresh">刷新记录</el-button>
      </div>
      <p v-if="error" class="record-error">{{ error }}</p>
      <p v-else-if="!loading && !records.length" class="record-note">未记录。旧素材没有实际请求记录；后续生成时会自动保存。</p>
      <template v-if="record">
        <p class="record-note">{{ names[record.kind] }} · {{ record.provider }} · {{ statuses[record.status] }} · {{ time(record.createdAt) }}<span v-if="record.jobId"> · 任务 {{ record.jobId }}</span></p>
        <p v-if="record.id === activeRecordId" class="record-note">{{ activeRecordLabel || '对应当前保存的分镜方案。' }}</p>
        <p v-if="record.status === 'REUSED'" class="record-note">本次复用已有素材，未重新提交生成请求。{{ original ? '下方显示原生成输入。' : '原素材未保存实际请求记录。' }}</p>
        <p v-else-if="!record.requestSent" class="record-note">未记录实际提交输入，不能据此确认平台收到的内容。</p>
        <p v-if="record.status === 'FAILED'" class="record-note">本次生成失败；现有素材可能仍来自此前成功的生成。</p>
        <p v-if="record.resultPath" class="record-note">产出：{{ record.resultPath }}</p>
        <template v-if="actual?.input">
          <div v-if="inputText" class="input-text"><strong>{{ actual.kind === 'VOICE' ? '实际朗读文本' : '实际提交提示词' }}</strong><p>{{ inputText }}</p><el-button size="small" @click="copy(inputText)">复制文本</el-button></div>
          <p v-if="actual.input.sourcePrompt" class="record-note">转换前音乐描述：{{ actual.input.sourcePrompt }}</p>
          <details class="record-parameters"><summary>完整提交参数{{ actual.kind === 'VIDEO' ? '与工作流' : '' }}</summary><el-button size="small" @click="copy(format(actual?.input))">复制参数</el-button><pre>{{ format(actual.input) }}</pre></details>
        </template>
        <details v-if="actual?.basis" class="record-parameters"><summary>生成时使用的分镜和素材信息</summary><pre>{{ format(actual.basis) }}</pre></details>
        <details v-if="actual?.kind === 'STAGE2' && actual.response" class="record-parameters"><summary>阶段二完整原始响应</summary><el-button size="small" @click="copy(format(actual?.response))">复制响应</el-button><pre>{{ format(actual.response) }}</pre></details>
        <p v-if="actual?.remoteTaskId" class="record-note">平台任务：{{ actual.remoteTaskId }}</p>
      </template>
    </div>
  </details>
</template>

<style scoped>
.generation-inputs { border-top: 1px solid var(--line); margin-top: 18px; padding-top: 14px; }
summary { cursor: pointer; font-weight: 600; line-height: 1.7; }
.record-body { padding-top: 12px; min-height: 64px; }
.record-toolbar { display: flex; gap: 12px; flex-wrap: wrap; align-items: center; }
.record-toolbar .el-select { flex: 1; min-width: 240px; }
.record-note { color: var(--muted); font-size: 13px; line-height: 1.7; overflow-wrap: anywhere; }
.input-text p { white-space: pre-wrap; overflow-wrap: anywhere; line-height: 1.7; }
.record-parameters { margin-top: 12px; }
.record-parameters .el-button { margin-top: 8px; }
pre { max-height: 420px; overflow: auto; white-space: pre-wrap; overflow-wrap: anywhere; background: var(--el-fill-color-light); padding: 12px; border-radius: 6px; font-size: 12px; }
.record-error { color: var(--el-color-danger); }
</style>
