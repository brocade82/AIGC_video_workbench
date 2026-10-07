<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { onBeforeRouteLeave, useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { useTaskStore, taskFromDetail } from '@/stores/tasks'
import { saveProjectContent, generateContentCopywriting, generateContentStoryboards } from '@/api/modules'
import ExpandableTextarea from '@/components/ExpandableTextarea.vue'
import GenerationInputs from '@/components/GenerationInputs.vue'
import { normalizeContentPlan, formatContentTime } from '@/utils/contentPlan'

const route = useRoute(), router = useRouter(), store = useTaskStore()
const selectedId = ref(String(route.params.id || ''))
const task = computed(() => store.findTask(selectedId.value))
const saving = ref(false), generating = ref(false)
const busy = computed(() => saving.value || generating.value || ['running', 'pending'].includes(task.value?.status || ''))
const loadedId = ref(''), baseline = ref('')
const draft = reactive({ title: '', originalRequirements: '', copywriting: '', core_angle: '', emotional_tone: '', key_elements: '', narrative_rhythm: '', style_notes: '' })
const fields = [
  { key: 'core_angle' as const, label: '核心创意' }, { key: 'emotional_tone' as const, label: '情感基调' },
  { key: 'key_elements' as const, label: '核心元素（每行一个）' }, { key: 'narrative_rhythm' as const, label: '叙事节奏' },
  { key: 'style_notes' as const, label: '风格要点' }
]
const dirty = computed(() => loadedId.value === task.value?.id && JSON.stringify(draft) !== baseline.value)
function sync() {
  const current = task.value
  if (!current) return
  const plan = current.contentPlan || {}
  draft.title = current.title; draft.copywriting = current.copywriting || ''; draft.originalRequirements = current.originalRequirements || ''
  for (const field of fields) {
    const value = plan[field.key]
    draft[field.key] = Array.isArray(value) ? value.join('\n') : typeof value === 'object' && value !== null ? JSON.stringify(value) : String(value || '')
  }
  loadedId.value = current.id; baseline.value = JSON.stringify(draft)
}
watch(() => task.value?.id, async (id) => {
  loadedId.value = ''
  if (id && await store.ensureDetail(id) && task.value?.id === id) sync()
}, { immediate: true })
watch(() => route.params.id, (id) => { if (id) selectedId.value = String(id) })
watch(() => store.tasks.length, () => { if (!selectedId.value && store.tasks[0]) selectedId.value = store.tasks[0].id }, { immediate: true })
onMounted(() => store.load())
async function canLeave() {
  if (!dirty.value) return true
  try { await ElMessageBox.confirm('当前策划或文案尚未保存，离开将丢弃编辑。', '未保存的编辑', { confirmButtonText: '放弃编辑并离开', cancelButtonText: '继续编辑', type: 'warning' }); return true }
  catch { return false }
}
onBeforeRouteLeave(canLeave)
async function selectProject(id: string) {
  if (busy.value || !(await canLeave())) return
  selectedId.value = id; await router.replace(`/content/${id}`)
}
function body() {
  const plan = { ...(task.value?.contentPlan || {}) }
  for (const field of fields) plan[field.key] = field.key === 'key_elements' ? draft.key_elements.split('\n').map(s => s.trim()).filter(Boolean) : draft[field.key]
  return { title: draft.title, originalRequirements: draft.originalRequirements, copywriting: draft.copywriting, contentPlan: normalizeContentPlan(plan) }
}
function accept(id: string, detail: any) {
  const current = store.findTask(id)
  if (current) Object.assign(current, taskFromDetail(detail))
  if (task.value?.id === id) sync()
}
async function save(showMessage = true) {
  if (!task.value?.projectId || saving.value || loadedId.value !== task.value.id) return false
  const current = task.value
  saving.value = true
  try {
    accept(current.id, await saveProjectContent(current.projectId!, body()))
    if (showMessage) ElMessage.success('修改已保存；现有分镜保持原版本')
    return true
  } catch (e: any) { ElMessage.error(e?.response?.data?.message || e.message || '保存失败'); return false }
  finally { saving.value = false }
}
async function generate(mode: 'copywriting' | 'storyboard') {
  if (!task.value?.projectId || busy.value || loadedId.value !== task.value.id) return
  if (mode === 'storyboard' && !draft.copywriting.trim()) { ElMessage.warning('请先填写或生成完整文案'); return }
  try {
    await ElMessageBox.confirm(mode === 'copywriting'
      ? '将保存当前策划，并重新生成完整文案，替换现有完整文案。现有分镜保持原版本。'
      : '将按当前策划和文案重做全部分镜，覆盖镜头编辑与手动选图。现有成片保留。生成后可进入分镜工作台检查，再更新成片。',
    mode === 'copywriting' ? '生成完整文案' : '按当前内容生成分镜', { type: 'warning', confirmButtonText: '确认生成', cancelButtonText: '取消' })
  } catch { return }
  if (!(await save(false))) return
  const current = task.value
  generating.value = true
  try {
    accept(current.id, await (mode === 'copywriting' ? generateContentCopywriting(current.projectId!) : generateContentStoryboards(current.projectId!)))
    ElMessage.success(mode === 'copywriting' ? '完整文案已生成并保存，可继续编辑' : '分镜已生成并保存，可到分镜工作台检查')
  } catch (e: any) { ElMessage.error(e?.response?.data?.message || e.message || '阶段二生成失败') }
  finally { generating.value = false }
}
function download(kind: 'txt' | 'json') {
  if (!task.value || loadedId.value !== task.value.id) return
  const content = body()
  const data = kind === 'json' ? JSON.stringify({ schema_version: 'content-export-1', source: dirty.value ? 'draft' : 'saved', exported_at: new Date().toISOString(), ...content }, null, 2)
    : `${content.title}\n\n创作要求\n${content.originalRequirements}\n\n${fields.map(f => `${f.label}\n${draft[f.key]}`).join('\n\n')}\n\n完整文案\n${content.copywriting}\n\n${dirty.value ? '当前编辑草稿（尚未保存）' : '已保存版本'}`
  const url = URL.createObjectURL(new Blob([data], { type: kind === 'txt' ? 'text/plain;charset=utf-8' : 'application/json;charset=utf-8' }))
  const link = document.createElement('a'); link.href = url; link.download = `${content.title}-策划与文案.${kind}`; link.click(); setTimeout(() => URL.revokeObjectURL(url), 1000)
}
</script>

<template>
  <div class="page content-page">
    <section class="band">
      <div class="band-title"><div><h2>内容策划与文案</h2><p class="sub">确定创作方向 → 完善文案 → 生成分镜</p></div><el-button @click="router.push('/generate')">创建新项目</el-button></div>
      <el-select :model-value="selectedId" class="project-choice" placeholder="选择项目" :disabled="busy" @change="selectProject"><el-option v-for="(item, index) in store.tasks" :key="item.id" :value="item.id" :label="`${index + 1}. ${item.title}`" /></el-select>
      <p v-if="!task" class="sub">暂无可编辑项目，请先在生成配置创建项目，可选择“仅生成文案与分镜”。</p>
      <template v-else>
        <div class="content-actions"><el-button type="primary" :disabled="busy || loadedId !== task.id" :loading="saving" @click="save()">保存修改</el-button><el-button :disabled="saving || generating" @click="router.push(`/storyboard/${task.id}`)">进入分镜工作台</el-button><span class="save-state" role="status">{{ generating ? '正在生成，请稍候…' : loadedId !== task.id ? '正在加载…' : ['running', 'pending'].includes(task.status) ? '视频正在生成，完成后可编辑' : dirty ? '有未保存的编辑' : '内容已保存' }}</span></div>
        <div class="content-times"><span>最近保存：{{ formatContentTime(task.contentSavedAt) }}</span><span>文案生成：{{ formatContentTime(task.contentGeneratedAt) }}</span><span>分镜生成：{{ formatContentTime(task.storyboardGeneratedAt) }}</span></div>
        <el-alert v-if="task.contentNeedsStoryboard" class="content-notice" type="info" :closable="false" title="策划或文案已更新，当前分镜尚未更新" description="检查文案后点击“生成分镜”，再进入工作台查看。更新成片不会重新生成策划。" />
      </template>
    </section>
    <el-form v-if="task && loadedId === task.id" label-position="top" :disabled="busy">
      <section class="band"><div class="section-heading"><div><h3>创作方向</h3><p class="sub">填写方向后，可让系统生成完整文案。</p></div><el-button :disabled="busy" @click="generate('copywriting')">生成文案</el-button></div><el-form-item label="项目标题"><el-input v-model="draft.title" maxlength="200" show-word-limit /></el-form-item><el-form-item label="原始创作要求"><ExpandableTextarea v-model="draft.originalRequirements" label="创作要求" :min-rows="3" :max-rows="8" maxlength="5000" :disabled="busy" /></el-form-item>
        <div class="plan-edit-grid"><el-form-item v-for="field in fields" :key="field.key" :label="field.label"><ExpandableTextarea v-model="draft[field.key]" :label="field.label" :min-rows="3" :max-rows="8" :disabled="busy" /></el-form-item></div>
        <p class="sub">策划全部留空时，生成文案或分镜会自动补全创作方向。只保存修改不会调用生成服务。</p>
      </section>
      <section class="band"><div class="section-heading"><div><h3>完整宣传文案</h3><p class="sub">确认文案后生成分镜，再去工作台编辑镜头。</p></div><el-button type="primary" :disabled="busy || !draft.copywriting.trim()" @click="generate('storyboard')">生成分镜</el-button></div><ExpandableTextarea v-model="draft.copywriting" label="完整宣传文案" :min-rows="10" :max-rows="22" maxlength="20000" :disabled="busy" /><p class="sub">保存修改会保留现有分镜。可用 /shot/ 分隔建议的镜头段落。</p><div class="content-actions"><el-button @click="download('txt')">导出文案 TXT</el-button><el-button @click="download('json')">导出策划 JSON</el-button></div></section>
    </el-form>
    <section v-if="task" class="band"><GenerationInputs class="content-records" :project-id="task.projectId" kind="STAGE2" :active-record-id="task.contentArchiveId || task.stage2ArchiveId" :refresh-key="`${task.contentArchiveId}-${task.stage2ArchiveId}`" title="内容生成记录" active-record-label="最近一次生成内容的原始记录，编辑后的内容以本页保存结果为准。" /></section>
  </div>
</template>
<style scoped>
.content-page { display: flex; flex-direction: column; gap: 16px; } .content-page .band { margin-bottom: 0; } .project-choice { max-width: 640px; width: 100%; }
.content-page .el-form { display: flex; flex-direction: column; gap: 16px; }
.content-actions { display: flex; flex-wrap: wrap; gap: 10px; margin-top: 16px; } .content-actions :deep(.el-button + .el-button) { margin-left: 0; }
.save-state { align-self: center; color: var(--muted); font-size: 13px; }
.content-notice { margin-top: 16px; }
.content-times { display: flex; flex-wrap: wrap; gap: 8px 24px; color: var(--muted); font-size: 13px; margin-top: 16px; }
.section-heading { display: flex; justify-content: space-between; align-items: flex-start; gap: 16px; margin-bottom: 16px; }
.section-heading h3 { margin: 0; }
.section-heading .sub { margin: 8px 0 0; }
.section-heading .el-button { flex-shrink: 0; }
.content-records { border-top: 0; margin-top: 0; padding-top: 0; }
.plan-edit-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); column-gap: 24px; }
@media(max-width: 720px) { .plan-edit-grid { grid-template-columns: 1fr; } }
</style>
