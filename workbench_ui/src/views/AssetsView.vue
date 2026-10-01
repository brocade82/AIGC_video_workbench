<script setup lang="ts">
import { ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { CircleCheck, Delete, Microphone, Picture, UploadFilled, VideoCamera } from '@element-plus/icons-vue'
import { useAssetStore } from '@/stores/assets'
import StatCard from '@/components/StatCard.vue'
import type { AssetItem, AssetType, LicenseStatus } from '@/types'

const assetStore = useAssetStore()
const typeFilter = ref('')
const licenseFilter = ref('')
const sourceInput = ref('')
const activeTab = ref<'all' | 'recent'>('all')
const page = ref(1)
const pageSize = 40

function refresh() {
  return assetStore.loadAssets({
    page: page.value - 1,
    size: pageSize,
    type: typeFilter.value,
    license: licenseFilter.value,
    recent: activeTab.value === 'recent'
  })
}

watch([activeTab, typeFilter, licenseFilter], () => {
  page.value = 1
  void refresh()
})
watch(page, () => void refresh())
void refresh()

async function handleFileChange(file: { name: string; raw?: File }) {
  const raw = file.raw
  if (!raw) return
  try {
    const result = await assetStore.uploadAsset(raw, sourceInput.value)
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
    await assetStore.removeAsset(asset.id)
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

    <section class="band">
      <div class="band-title">
        <div>
          <h2>素材上传</h2>
          <p class="sub">上传素材会保存在下方；凭证已审核的图片可在生成配置中选用</p>
        </div>
      </div>
      <div class="source-row">
        <el-input v-model="sourceInput" placeholder="上传前填写素材来源（如：浙江省文化和旅游厅官方素材库）" class="source-input" clearable />
        <span class="muted">来源仅供审核参考；上传后需在合规中心登记授权凭证</span>
      </div>
      <el-upload drag multiple :auto-upload="false" :show-file-list="false" accept=".png,.jpg,.jpeg,.webp,.wav,.mp3,.aac,.mp4,.mov,.webm" :on-change="handleFileChange" class="upload-zone">
        <el-icon class="upload-icon"><UploadFilled /></el-icon>
        <div class="upload-text">拖拽文件到此处，或点击选择</div>
        <template #tip>
          <div class="muted upload-tip">支持 PNG/JPG/WebP、MP3/WAV/AAC、MP4/MOV/WebM；上传后进入待审核</div>
        </template>
      </el-upload>
    </section>

    <section class="band">
      <div class="band-title">
        <div>
          <h2>素材库</h2>
          <p class="sub">当前筛选共 {{ assetStore.total }} 个素材；内置图片与上传素材均计入顶部数量</p>
        </div>
        <div class="toolbar">
          <button type="button" class="library-tab" :class="{ active: activeTab === 'all' }" @click="activeTab = 'all'">全部</button>
          <button type="button" class="library-tab" :class="{ active: activeTab === 'recent' }" @click="activeTab = 'recent'">最近</button>
          <el-select v-model="typeFilter" placeholder="全部类型" clearable class="filter-select">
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
      <div v-if="assetStore.error" class="empty-tip">
        {{ assetStore.error }} <el-button link type="primary" @click="refresh">重试</el-button>
      </div>
      <div v-else-if="assetStore.loading" class="empty-tip">正在加载素材…</div>
      <div v-else-if="!assetStore.assets.length" class="empty-tip">{{ activeTab === 'recent' ? '还没有最近上传或使用的素材' : '暂无素材' }}</div>
      <div v-else class="asset-grid">
        <div v-for="asset in assetStore.assets" :key="asset.id" class="asset-item">
          <div class="asset-preview">
            <img v-if="asset.type === 'image' && asset.url && asset.available" :src="asset.url" :alt="asset.name" loading="lazy" />
            <audio v-else-if="asset.type === 'audio' && asset.url && asset.available" :src="asset.url" controls preload="none" />
            <video v-else-if="asset.type === 'video' && asset.url && asset.available" :src="asset.url" controls preload="metadata" />
            <div v-else class="type-block" :class="`type-${asset.type}`">
              <el-icon><component :is="typeIcon(asset.type)" /></el-icon>
              <span>{{ asset.available ? asset.type === 'image' ? '图片' : asset.type === 'audio' ? '音频' : '视频' : '文件不存在' }}</span>
            </div>
          </div>
          <div class="asset-body">
            <div class="asset-name" :title="asset.name">{{ asset.name }}</div>
            <div class="asset-meta muted">{{ asset.sourceType === 'rag' ? '内置图片' : asset.size }} · {{ asset.uploadedAt || '本地素材' }}</div>
            <div v-if="activeTab === 'recent'" class="asset-meta muted">
              {{ asset.recentReason === 'used' ? '最近使用' : '最近上传' }}：{{ asset.recentAt }}
            </div>
            <div class="license-line" :title="asset.licenseMeta.source">{{ asset.licenseMeta.source }}</div>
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
      <el-pagination v-if="!assetStore.error && assetStore.total > pageSize" v-model:current-page="page"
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
</style>
