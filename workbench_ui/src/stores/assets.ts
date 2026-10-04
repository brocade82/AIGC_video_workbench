import { defineStore } from 'pinia'
import { computed, ref } from 'vue'
import type { AssetItem, AssetType, ImageOrigin, LicenseStatus, ShotLicense } from '@/types'
import { deleteAsset as deleteAssetApi, fetchAssetCatalog, uploadAsset as uploadAssetApi } from '@/api/modules'
import type { AssetCatalogQuery } from '@/api/modules'

function formatSize(bytes?: number | null) {
  if (!bytes) return '0 B'
  if (bytes > 1024 * 1024) return `${(bytes / 1024 / 1024).toFixed(1)} MB`
  if (bytes > 1024) return `${Math.round(bytes / 1024)} KB`
  return `${bytes} B`
}

function toLicenseStatus(status: string): LicenseStatus {
  const upper = String(status || 'PENDING').toUpperCase()
  if (upper === 'AUTHORIZED') return 'authorized'
  if (upper === 'BLOCKED') return 'blocked'
  return 'pending'
}

export function mapAsset(remote: any): AssetItem {
  const status = toLicenseStatus(remote.licenseStatus)
  const meta: ShotLicense = {
    status,
    source: remote.source || '用户上传',
    owner: remote.owner || '未登记',
    scope: remote.scope || '待版权审核',
    proof: remote.proof || ''
  }
  return {
    id: String(remote.id),
    name: remote.name,
    type: remote.type as AssetType,
    size: remote.sizeBytes == null ? '--' : formatSize(remote.sizeBytes),
    license: status,
    licenseMeta: meta,
    uploadedAt: remote.uploadedAt ? String(remote.uploadedAt).replace('T', ' ').slice(0, 16) : '',
    url: remote.url || '',
    sourceType: remote.sourceType || 'upload',
    imageOrigin: remote.imageOrigin || (remote.sourceType === 'rag' ? 'REAL' : 'UNKNOWN'),
    description: remote.description || '', sourceUrl: remote.sourceUrl || '',
    generationModel: remote.generationModel, generationJobId: remote.generationJobId,
    indexStatus: remote.indexStatus || 'PENDING',
    lastUsedAt: remote.lastUsedAt ? String(remote.lastUsedAt).replace('T', ' ').slice(0, 16) : '',
    recentAt: remote.recentAt ? String(remote.recentAt).replace('T', ' ').slice(0, 16) : '',
    recentReason: remote.recentReason,
    available: remote.available !== false,
    reviewed: remote.reviewed === true
  }
}

export function evaluateLicense(name: string, _type: AssetType, source = ''): { status: LicenseStatus; reason: string; meta: ShotLicense } {
  const blockedWords = ['受限', '未授权', '无版权', '盗用', '侵权']
  const blocked = blockedWords.find((word) => name.includes(word) || source.includes(word))
  const meta: ShotLicense = {
    status: blocked ? 'blocked' : 'pending',
    source: source || '用户上传',
    owner: '未登记',
    scope: blocked ? '禁止用于生成任务' : '待版权审核',
    proof: ''
  }
  return { status: meta.status, reason: meta.status === 'blocked' ? `检测到“${blocked}”` : '需审核授权凭证', meta }
}

export const useAssetStore = defineStore('assets', () => {
  const assets = ref<AssetItem[]>([])
  const total = ref(0)
  const counts = ref({ image: 0, audio: 0, video: 0, authorized: 0, reviewed: 0, legacy: 0, pending: 0, blocked: 0 })
  const loading = ref(false)
  const error = ref('')
  let requestNumber = 0

  const imageCount = computed(() => counts.value.image)
  const realImageCount = computed(() => (counts.value as typeof counts.value & { realImage?: number }).realImage || 0)
  const aiImageCount = computed(() => (counts.value as typeof counts.value & { aiImage?: number }).aiImage || 0)
  const unknownImageCount = computed(() => (counts.value as typeof counts.value & { unknownImage?: number }).unknownImage || 0)
  const audioCount = computed(() => counts.value.audio)
  const videoCount = computed(() => counts.value.video)
  const authorizedCount = computed(() => counts.value.authorized)
  const reviewedCount = computed(() => counts.value.reviewed)
  const legacyCount = computed(() => counts.value.legacy)
  const pendingCount = computed(() => counts.value.pending)
  const blockedCount = computed(() => counts.value.blocked)

  async function loadAssets(query: AssetCatalogQuery = {}) {
    const request = ++requestNumber
    loading.value = true
    error.value = ''
    try {
      const remote = await fetchAssetCatalog(query)
      if (request !== requestNumber) return
      assets.value = (remote.items || []).map(mapAsset)
      total.value = remote.total || 0
      counts.value = remote.counts
    } catch {
      if (request !== requestNumber) return
      assets.value = []
      total.value = 0
      counts.value = { image: 0, audio: 0, video: 0, authorized: 0, reviewed: 0, legacy: 0, pending: 0, blocked: 0 }
      error.value = '素材加载失败，请检查后端服务后重试'
    } finally {
      if (request === requestNumber) loading.value = false
    }
  }

  async function uploadAsset(file: File, source: string, origin: ImageOrigin = 'UNKNOWN', description = '', sourceUrl = '') {
    const form = new FormData()
    form.append('file', file)
    form.append('source', source)
    form.append('imageOrigin', origin); form.append('description', description); form.append('sourceUrl', sourceUrl)
    const result = await uploadAssetApi(form)
    return mapAsset({ ...result, sizeBytes: file.size, uploadedAt: result.uploadedAt || new Date().toISOString() })
  }

  async function addAsset(input: { name: string; type: AssetType; source?: string; url?: string; sceneKey?: string }) {
    const result = evaluateLicense(input.name, input.type, input.source)
    const asset: AssetItem = {
      id: `A-${Date.now()}`,
      name: input.name,
      type: input.type,
      size: '--',
      license: result.status,
      licenseMeta: result.meta,
      uploadedAt: new Date().toISOString(),
      url: input.url,
      sceneKey: input.sceneKey,
      usedBy: []
    }
    return { asset, reason: result.reason }
  }

  async function removeAsset(id: string) {
    const asset = assets.value.find((item) => item.id === id)
    if (!asset) return
    await deleteAssetApi(id)
    assets.value = assets.value.filter((item) => item.id !== id)
  }

  function isUsable(id: string) {
    return assets.value.find((asset) => asset.id === id)?.license === 'authorized'
  }

  return {
    assets,
    total,
    counts,
    loading,
    error,
    imageCount,
    realImageCount, aiImageCount, unknownImageCount,
    audioCount,
    videoCount,
    authorizedCount,
    reviewedCount,
    legacyCount,
    pendingCount,
    blockedCount,
    loadAssets,
    uploadAsset,
    addAsset,
    removeAsset,
    isUsable
  }
})
