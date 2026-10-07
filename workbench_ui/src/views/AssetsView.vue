<script setup lang="ts">
import { computed, onUnmounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { CircleCheck, Delete, Microphone, Picture, UploadFilled, VideoCamera } from '@element-plus/icons-vue'
import { mapAsset, useAssetStore } from '@/stores/assets'
import { deleteAsset, fetchJob, fetchVectorOptions, indexAssetVector, rebuildAssetVectors, searchAssetVectors } from '@/api/modules'
import StatCard from '@/components/StatCard.vue'
import ImageOriginTag from '@/components/ImageOriginTag.vue'
import type { AssetItem, AssetType, ImageOrigin, LicenseStatus } from '@/types'

const assetStore = useAssetStore()
const typeFilter = ref('')
const licenseFilter = ref('')
const sourceInput = ref('')
const router = useRouter()
const route = useRoute()
const uploadOrigin = ref<ImageOrigin>('UNKNOWN')
const description = ref('')
const sourceUrl = ref('')
const activeTab = ref<'all' | 'REAL' | 'AI' | 'UNKNOWN' | 'recent'>(route.query.origin === 'AI' ? 'AI' : 'all')
const page = ref(1)
const pageSize = 40
const origin = computed(() => ['REAL', 'AI', 'UNKNOWN'].includes(activeTab.value) ? activeTab.value as ImageOrigin : '')
const vectorAvailable = ref(false)
const searchQuery = ref('')
const searchKind = ref<'keyword' | 'semantic'>('keyword')
const keywordQuery = ref('')
const canSemanticSearch = computed(() => vectorAvailable.value && origin.value !== 'UNKNOWN' && activeTab.value !== 'recent')
const searching = ref(false)
const semanticMode = ref(false)
const semanticAssets = ref<AssetItem[]>([])
const searchError = ref('')
const indexMessage = ref('')
const indexing = ref(false)
const displayAssets = computed(() => semanticMode.value ? semanticAssets.value.filter(a => !licenseFilter.value || a.license === licenseFilter.value.toLowerCase()) : assetStore.assets)
let searchVersion = 0
let indexTimer: ReturnType<typeof setTimeout> | undefined
let disposed = false

async function refresh() {
  await assetStore.loadAssets({
    page: page.value - 1,
    size: pageSize,
    type: origin.value || searchKind.value === 'semantic' ? 'image' : typeFilter.value,
    origin: origin.value,
    license: licenseFilter.value,
    recent: activeTab.value === 'recent',
    q: keywordQuery.value || undefined
  })
  if (semanticMode.value) await semanticSearch()
}

async function semanticSearch() {
  if (!vectorAvailable.value || !searchQuery.value.trim() || origin.value === 'UNKNOWN') return
  const version = ++searchVersion
  searching.value = true
  searchError.value = ''
  semanticMode.value = true
  try {
    const result = await searchAssetVectors(searchQuery.value, origin.value || 'ALL')
    if (version === searchVersion) semanticAssets.value = result.items.map(mapAsset)
  } catch (e) {
    if (version === searchVersion) { semanticAssets.value = []; searchError.value = e instanceof Error ? e.message : '检索失败' }
  } finally { if (version === searchVersion) searching.value = false }
}
function resetSearch() { searchVersion++; semanticMode.value = false; searching.value = false; searchError.value = ''; semanticAssets.value = [] }

async function refreshFromFirstPage() {
  if (page.value !== 1) page.value = 1
  else await refresh()
}
async function search() {
  if (searchKind.value === 'semantic') {
    if (!searchQuery.value.trim()) { await clearSearch(); return }
    await semanticSearch()
    return
  }
  resetSearch()
  keywordQuery.value = searchQuery.value.trim()
  await refreshFromFirstPage()
}
async function clearSearch() {
  searchQuery.value = ''
  keywordQuery.value = ''
  resetSearch()
  await refreshFromFirstPage()
}
async function changeSearchKind() {
  keywordQuery.value = ''
  if (searchKind.value === 'semantic') typeFilter.value = ''
  if (searchKind.value === 'keyword') searchQuery.value = searchQuery.value.slice(0, 200)
  resetSearch()
  await refreshFromFirstPage()
}

async function buildIndex() {
  indexing.value = true
  try {
    const job = await rebuildAssetVectors(origin.value || 'ALL')
    async function poll() {
      try {
        const current = await fetchJob(job.id)
        if (disposed) return
        indexMessage.value = `${current.message || '正在建立索引'}（${current.progress || 0}%）`
        if (['QUEUED', 'RUNNING'].includes(current.status)) indexTimer = setTimeout(poll, 2000)
        else { indexing.value = false; await refresh() }
      } catch (e) { indexing.value = false; indexMessage.value = e instanceof Error ? e.message : '进度加载失败，请稍后刷新' }
    }
    await poll()
  } catch (e) { indexing.value = false; ElMessage.error(e instanceof Error ? e.message : '索引任务提交失败') }
}
async function retryIndex(asset: AssetItem) {
  try { await indexAssetVector(asset.id); await refresh(); ElMessage.success('索引已更新') }
  catch (e) { ElMessage.error(e instanceof Error ? e.message : '索引更新失败') }
}

watch([activeTab, typeFilter, licenseFilter], () => {
  if (!canSemanticSearch.value && searchKind.value === 'semantic') {
    searchKind.value = 'keyword'
    keywordQuery.value = searchQuery.value.trim().slice(0, 200)
    searchQuery.value = keywordQuery.value
    resetSearch()
  }
  void refreshFromFirstPage()
})
watch(page, () => void refresh())
void refresh()
void fetchVectorOptions().then(o => { vectorAvailable.value = o.available }).catch(() => { vectorAvailable.value = false })
onUnmounted(() => { disposed = true; clearTimeout(indexTimer); searchVersion++ })

async function handleFileChange(file: { name: string; raw?: File }) {
  const raw = file.raw
  if (!raw) return
  try {
    const result = await assetStore.uploadAsset(raw, sourceInput.value, uploadOrigin.value, description.value, sourceUrl.value)
    searchQuery.value = ''
    keywordQuery.value = ''
    resetSearch()
    activeTab.value = 'recent'
    typeFilter.value = ''
    licenseFilter.value = ''
    page.value = 1
    await refresh()
    if (result.license === 'blocked') {
      ElMessage.warning(`${file.name} 未通过授权校验`)
    } else if (result.license === 'pending') {
      ElMessage.info(`${file.name} 已进入版权审核队列`)
    } else {
      ElMessage.success(`${file.name} 授权校验通过`)
    }
  } catch {
    ElMessage.error(`${file.name} 上传失败`)
  }
}

function licenseMeta(status: LicenseStatus) {
  const map: Record<LicenseStatus, { type: 'success' | 'warning' | 'danger'; text: string }> = {
    authorized: { type: 'success', text: '已授权' },
    pending: { type: 'warning', text: '待审核' },
    blocked: { type: 'danger', text: '受限' }
  }
  return map[status]
}

async function removeAsset(asset: AssetItem) {
  try {
    await deleteAsset(asset.id)
    await refresh()
    if (page.value > 1 && page.value > Math.ceil(assetStore.total / pageSize)) page.value--
    ElMessage.success('素材已移除')
  } catch {
    ElMessage.error('素材删除失败，可能正在被项目使用')
  }
}

function typeIcon(type: AssetType) {
  return type === 'image' ? Picture : type === 'audio' ? Microphone : VideoCamera
}
</script>

<template>
  <div class="page">
    <div class="stat-row">
      <StatCard label="图片素材" :value="assetStore.imageCount" tone="primary" :icon="Picture" />
      <StatCard label="音频素材" :value="assetStore.audioCount" tone="accent" :icon="Microphone" />
      <StatCard label="视频素材" :value="assetStore.videoCount" tone="neutral" :icon="VideoCamera" />
      <StatCard label="凭证已审核" :value="assetStore.reviewedCount" tone="neutral" :icon="CircleCheck" />
    </div>
    <p class="partition-counts">实拍图片 {{ assetStore.realImageCount }} 张 · AI 图片 {{ assetStore.aiImageCount }} 张 · 来源待确认 {{ assetStore.unknownImageCount }} 张</p>

    <section class="band">
      <div class="band-title">
        <div>
          <h2>素材上传</h2>
          <p class="sub">上传素材会保存在下方；凭证已审核的图片可在生成配置中选用</p>
        </div>
      </div>
      <div class="source-row">
        <el-select v-model="uploadOrigin" class="filter-select" aria-label="上传图片性质">
          <el-option label="来源待确认" value="UNKNOWN" /><el-option label="实拍图片" value="REAL" /><el-option label="AI 图片" value="AI" />
        </el-select>
        <el-input v-model="sourceInput" placeholder="上传前填写素材来源（如：浙江省文化和旅游厅官方素材库）" class="source-input" clearable />
        <span class="muted">来源仅供审核参考；上传后需在合规中心登记授权凭证</span>
      </div>
      <div class="source-row">
        <el-input v-model="description" maxlength="8000" placeholder="图片内容描述（用于语义检索）" class="source-input" clearable />
        <el-input v-model="sourceUrl" maxlength="2000" placeholder="原网页地址（可选，仅登记来源）" class="source-input" clearable />
      </div>
      <el-upload drag multiple :auto-upload="false" :show-file-list="false" accept=".png,.jpg,.jpeg,.webp,.wav,.mp3,.aac,.mp4,.mov,.webm" :on-change="handleFileChange" class="upload-zone">
        <el-icon class="upload-icon"><UploadFilled /></el-icon>
        <div class="upload-text">拖拽文件到此处，或点击选择</div>
        <template #tip>
          <div class="muted upload-tip">支持 PNG/JPG/WebP、MP3/WAV/AAC、MP4/MOV/WebM；上传后进入待审核</div>
        </template>
      </el-upload>
      <p class="muted">景区介绍、历史资料等参考文本请到<router-link to="/text-tools">文旅资料</router-link>上传；这里统一保存图片、音频和视频。</p>
    </section>

    <section class="band">
      <div class="band-title">
        <div>
          <h2>素材库</h2>
          <p class="sub">{{ semanticMode ? `语义检索找到 ${displayAssets.length} 张图片` : keywordQuery ? `关键词搜索共 ${assetStore.total} 个素材` : `当前筛选共 ${assetStore.total} 个素材` }}；实拍与 AI 图片独立保存和索引</p>
        </div>
        <div class="toolbar">
          <button type="button" class="library-tab" :class="{ active: activeTab === 'all' }" @click="activeTab = 'all'">全部</button>
          <button type="button" class="library-tab" :class="{ active: activeTab === 'REAL' }" @click="activeTab = 'REAL'">实拍图片</button>
          <button type="button" class="library-tab" :class="{ active: activeTab === 'AI' }" @click="activeTab = 'AI'">AI 图片</button>
          <button type="button" class="library-tab" :class="{ active: activeTab === 'UNKNOWN' }" @click="activeTab = 'UNKNOWN'">待确认</button>
          <button type="button" class="library-tab" :class="{ active: activeTab === 'recent' }" @click="activeTab = 'recent'">最近</button>
          <el-select v-model="typeFilter" placeholder="全部类型" clearable class="filter-select" :disabled="!!origin || searchKind === 'semantic'">
            <el-option label="图片" value="image" />
            <el-option label="音频" value="audio" />
            <el-option label="视频" value="video" />
          </el-select>
          <el-select v-model="licenseFilter" placeholder="全部授权" clearable class="filter-select">
            <el-option label="授权状态（含历史）" value="authorized" />
            <el-option label="待审核" value="pending" />
            <el-option label="受限" value="blocked" />
          </el-select>
        </div>
      </div>
      <div class="search-row">
        <el-select v-if="vectorAvailable" v-model="searchKind" class="search-kind" aria-label="素材搜索方式" @change="changeSearchKind">
          <el-option label="关键词搜索" value="keyword" />
          <el-option label="语义检索" value="semantic" :disabled="!canSemanticSearch" />
        </el-select>
        <el-input v-model="searchQuery" :maxlength="searchKind === 'keyword' ? 200 : 2000" aria-label="搜索素材"
          :placeholder="searchKind === 'keyword' ? '搜索名称、描述、来源或 AI 提示词' : '按图片描述进行语义检索'"
          clearable @keyup.enter="search" @clear="clearSearch" />
        <el-button :disabled="searchKind === 'semantic' && (!canSemanticSearch || !searchQuery.trim())" :loading="searching || assetStore.loading" @click="search">搜索</el-button>
        <el-button v-if="semanticMode" @click="clearSearch">返回素材列表</el-button>
        <el-button :disabled="!vectorAvailable || origin === 'UNKNOWN'" :loading="indexing" @click="buildIndex">补建{{ origin === 'REAL' ? '实拍' : origin === 'AI' ? 'AI' : '全部' }}索引</el-button>
        <el-button type="primary" plain @click="router.push('/images')">AI 图片生成</el-button>
      </div>
      <p v-if="!vectorAvailable" class="muted">可直接按关键词搜索；语义检索需配置向量化服务。</p>
      <p v-if="indexMessage" class="muted">{{ indexMessage }}</p>
      <div v-if="searchError" class="empty-tip">{{ searchError }} <el-button link @click="semanticSearch">重试</el-button></div>
      <div v-else-if="assetStore.error" class="empty-tip">
        {{ assetStore.error }} <el-button link type="primary" @click="refresh">重试</el-button>
      </div>
      <div v-else-if="assetStore.loading || searching" class="empty-tip">正在加载素材…</div>
      <div v-else-if="!displayAssets.length" class="empty-tip">{{ semanticMode ? '该分区没有匹配的已索引图片，可先补建索引' : keywordQuery ? '未找到匹配素材，请换个关键词或调整筛选条件' : activeTab === 'recent' ? '还没有最近上传或使用的素材' : '暂无素材' }}</div>
      <div v-else class="asset-grid">
        <div v-for="asset in displayAssets" :key="asset.id" class="asset-item">
          <div class="asset-preview">
            <el-image v-if="asset.type === 'image' && asset.url && asset.available" :src="asset.url" :alt="asset.name" :preview-src-list="[asset.url]" preview-teleported fit="contain" loading="lazy" />
            <audio v-else-if="asset.type === 'audio' && asset.url && asset.available" :src="asset.url" controls preload="none" />
            <video v-else-if="asset.type === 'video' && asset.url && asset.available" :src="asset.url" controls preload="metadata" />
            <div v-else class="type-block" :class="`type-${asset.type}`">
              <el-icon><component :is="typeIcon(asset.type)" /></el-icon>
              <span>{{ asset.available ? asset.type === 'image' ? '图片' : asset.type === 'audio' ? '音频' : '视频' : '文件不存在' }}</span>
            </div>
          </div>
          <div class="asset-body">
            <div class="asset-name" :title="asset.name">{{ asset.name }}</div>
            <ImageOriginTag v-if="asset.type === 'image'" :origin="asset.imageOrigin" />
            <p v-if="asset.generationModel" class="asset-meta muted">{{ asset.generationModel }}</p>
            <p v-if="asset.type === 'image'" class="asset-meta muted">{{ asset.indexStatus === 'INDEXED' ? '已建索引' : asset.indexStatus === 'FAILED' ? '索引失败，可重试' : asset.imageOrigin === 'UNKNOWN' ? '来源确认后可建立索引' : '待建索引' }}<el-button v-if="vectorAvailable && asset.imageOrigin !== 'UNKNOWN' && asset.indexStatus !== 'INDEXED'" link size="small" @click="retryIndex(asset)">建立索引</el-button></p>
            <div class="asset-meta muted">{{ asset.sourceType === 'rag' ? '内置图片' : asset.size }} · {{ asset.uploadedAt || '本地素材' }}</div>
            <div v-if="activeTab === 'recent'" class="asset-meta muted">
              {{ asset.recentReason === 'used' ? '最近使用' : asset.recentReason === 'generated' ? '最近生成' : '最近上传' }}：{{ asset.recentAt }}
            </div>
            <div class="license-line" :title="asset.licenseMeta.source">{{ asset.licenseMeta.source }}</div>
            <div v-if="asset.sourceUrl" class="license-line muted" :title="asset.sourceUrl">原网页：{{ asset.sourceUrl }}</div>
            <div class="license-line muted">{{ asset.licenseMeta.owner }} · {{ asset.licenseMeta.proof }}</div>
            <div class="asset-footer">
              <el-tag :type="asset.license === 'authorized' && !asset.reviewed ? 'warning' : licenseMeta(asset.license).type" size="small" effect="light">
                {{ asset.license === 'authorized' && !asset.reviewed ? '旧授权待复核' : licenseMeta(asset.license).text }}
              </el-tag>
              <div v-if="asset.sourceType !== 'rag'" class="asset-actions">
                <el-button link type="danger" size="small" :icon="Delete" @click="removeAsset(asset)">删除</el-button>
              </div>
            </div>
          </div>
        </div>
      </div>
      <el-pagination v-if="!semanticMode && !assetStore.error && assetStore.total > pageSize" v-model:current-page="page"
        :page-size="pageSize" :total="assetStore.total" layout="total, prev, pager, next" class="library-pagination" />
    </section>
  </div>
</template>

<style scoped>
.upload-zone {
  width: 100%;
}

.upload-icon {
  font-size: 44px;
  color: var(--primary);
}

.upload-text {
  font-size: 14px;
  margin-top: 8px;
}

.upload-tip {
  font-size: 12px;
  margin-top: 6px;
}

.filter-select {
  width: 140px;
}

.asset-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(230px, 1fr));
  gap: 14px;
}

.asset-item {
  border: 1px solid var(--line);
  border-radius: 8px;
  overflow: hidden;
}

.asset-preview {
  aspect-ratio: 16 / 10;
  overflow: hidden;
  display: flex;
  align-items: center;
  justify-content: center;
  background: #edf2f2;
}

.asset-preview img,
.asset-preview .el-image,
.asset-preview video {
  width: 100%;
  height: 100%;
  object-fit: cover;
}

.asset-preview audio {
  width: calc(100% - 16px);
}

.type-block {
  height: 100%;
  width: 100%;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 8px;
  font-size: 26px;
  color: #fff;
}

.type-image {
  background: #2f7d6f;
}

.type-audio {
  background: #b45309;
}

.type-video {
  background: #4f5f66;
}

.type-block span {
  font-size: 12px;
}

.asset-body {
  padding: 10px 12px;
}

.asset-name {
  font-weight: 600;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.asset-meta {
  font-size: 12px;
  margin: 4px 0 10px;
}

.asset-footer {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.asset-actions {
  display: flex;
  align-items: center;
}

.source-row {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-bottom: 10px;
  flex-wrap: wrap;
}

.library-tab {
  border: 1px solid var(--line);
  border-radius: 6px;
  background: #fff;
  color: var(--text);
  padding: 7px 12px;
  cursor: pointer;
}

.library-tab.active {
  border-color: var(--primary);
  color: var(--primary);
  background: var(--primary-soft);
}

.library-pagination {
  justify-content: flex-end;
  margin-top: 16px;
}

.source-input {
  max-width: 380px;
}

.license-line {
  font-size: 12px;
  margin: 2px 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.search-row { display: flex; align-items: center; gap: 10px; flex-wrap: wrap; margin-bottom: 12px; }
.search-row .el-input { flex: 1; min-width: 220px; }
.search-kind { width: 130px; }
.partition-counts { color: var(--muted); margin: 0 0 16px; }
.toolbar { flex-wrap: wrap; }
</style>
