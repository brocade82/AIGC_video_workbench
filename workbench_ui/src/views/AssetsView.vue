<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { CircleCheck, Delete, Microphone, Picture, UploadFilled, VideoCamera, Warning } from '@element-plus/icons-vue'
import { useAssetStore } from '@/stores/assets'
import SceneThumb from '@/components/SceneThumb.vue'
import StatCard from '@/components/StatCard.vue'
import type { AssetItem, AssetType, LicenseStatus } from '@/types'

const assetStore = useAssetStore()
const typeFilter = ref('')
const licenseFilter = ref('')
const sourceInput = ref('')

const filteredAssets = computed(() => {
  return assetStore.assets.filter((asset) => {
    const matchType = !typeFilter.value || asset.type === typeFilter.value
    const matchLicense = !licenseFilter.value || asset.license === licenseFilter.value
    return matchType && matchLicense
  })
})

async function handleFileChange(file: { name: string; raw?: File }) {
  const raw = file.raw
  if (!raw) return
  try {
    const result = await assetStore.uploadAsset(raw, sourceInput.value)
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

async function authorize(asset: AssetItem) {
  await assetStore.setLicense(asset.id, 'authorized')
  ElMessage.success('素材授权状态已更新')
}

async function block(asset: AssetItem) {
  await assetStore.setLicense(asset.id, 'blocked')
  ElMessage.success('素材已标记为受限')
}

async function removeAsset(asset: AssetItem) {
  await assetStore.removeAsset(asset.id)
  ElMessage.success('素材已移除')
}

onMounted(() => assetStore.loadAssets())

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
      <StatCard label="已授权素材" :value="assetStore.authorizedCount" tone="neutral" :icon="CircleCheck" />
    </div>

    <section class="band">
      <div class="band-title">
        <div>
          <h2>素材上传</h2>
          <p class="sub">自定义素材将优先参与分镜画面与音频生成</p>
        </div>
      </div>
      <el-upload drag multiple :auto-upload="false" accept="image/*,audio/*,video/*" :on-change="handleFileChange" class="upload-zone">
        <el-icon class="upload-icon"><UploadFilled /></el-icon>
        <div class="upload-text">拖拽文件到此处，或点击选择</div>
        <template #tip>
          <div class="muted upload-tip">上传后进入待审核状态，版权校验通过后可用于生成任务</div>
        </template>
      </el-upload>
      <div class="source-row">
        <el-input v-model="sourceInput" placeholder="填写素材来源（如：浙江省文化和旅游厅官方素材库）" class="source-input" clearable />
        <span class="muted">来源将参与素材授权校验，未授权素材禁止用于生成任务</span>
      </div>
    </section>

    <section class="band">
      <div class="band-title">
        <div>
          <h2>素材库</h2>
          <p class="sub">共 {{ assetStore.assets.length }} 个素材</p>
        </div>
        <div class="toolbar">
          <el-select v-model="typeFilter" placeholder="全部类型" clearable class="filter-select">
            <el-option label="图片" value="image" />
            <el-option label="音频" value="audio" />
            <el-option label="视频" value="video" />
          </el-select>
          <el-select v-model="licenseFilter" placeholder="全部授权" clearable class="filter-select">
            <el-option label="已授权" value="authorized" />
            <el-option label="待审核" value="pending" />
            <el-option label="受限" value="blocked" />
          </el-select>
        </div>
      </div>
      <div v-if="!filteredAssets.length" class="empty-tip">暂无素材</div>
      <div v-else class="asset-grid">
        <div v-for="asset in filteredAssets" :key="asset.id" class="asset-item">
          <div class="asset-preview">
            <SceneThumb v-if="asset.type === 'image' && asset.sceneKey" :scene-key="asset.sceneKey" />
            <div v-else class="type-block" :class="`type-${asset.type}`">
              <el-icon><component :is="typeIcon(asset.type)" /></el-icon>
              <span>{{ asset.type === 'image' ? '图片' : asset.type === 'audio' ? '音频' : '视频' }}</span>
            </div>
          </div>
          <div class="asset-body">
            <div class="asset-name" :title="asset.name">{{ asset.name }}</div>
            <div class="asset-meta muted">{{ asset.size }} · {{ asset.uploadedAt }}</div>
            <div class="license-line" :title="asset.licenseMeta.source">{{ asset.licenseMeta.source }}</div>
            <div class="license-line muted">{{ asset.licenseMeta.owner }} · {{ asset.licenseMeta.proof }}</div>
            <div class="asset-footer">
              <el-tag :type="licenseMeta(asset.license).type" size="small" effect="light">{{ licenseMeta(asset.license).text }}</el-tag>
              <div class="asset-actions">
                <el-button v-if="asset.license !== 'authorized'" link type="primary" size="small" @click="authorize(asset)">标记授权</el-button>
                <el-button v-if="asset.license !== 'blocked'" link type="warning" size="small" :icon="Warning" @click="block(asset)">受限</el-button>
                <el-button link type="danger" size="small" :icon="Delete" @click="removeAsset(asset)">删除</el-button>
              </div>
            </div>
          </div>
        </div>
      </div>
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
}

.asset-preview :deep(.scene-thumb) {
  height: 100%;
}

.type-block {
  height: 100%;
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
  margin-top: 10px;
  flex-wrap: wrap;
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
