import { defineStore } from 'pinia'
import { computed, ref } from 'vue'
import type { AssetItem, AssetType, LicenseStatus, ShotLicense } from '@/types'
import { deleteAsset as deleteAssetApi, fetchAssets, updateAssetLicense, uploadAsset as uploadAssetApi } from '@/api/modules'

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

function mapAsset(remote: any): AssetItem {
  const status = toLicenseStatus(remote.licenseStatus)
  const meta: ShotLicense = {
    status,
    source: remote.source || '用户上传',
    owner: remote.owner || 'AIGC 文旅项目组',
    scope: remote.scope || '待版权审核',
    proof: remote.proof || '',
    expiresAt: '2026-12-31'
  }
  return {
    id: String(remote.id),
    name: remote.name,
    type: remote.type as AssetType,
    size: formatSize(remote.sizeBytes),
    license: status,
    licenseMeta: meta,
    uploadedAt: remote.uploadedAt ? String(remote.uploadedAt).replace('T', ' ').slice(0, 16) : '',
    url: remote.url || ''
  }
}

export function evaluateLicense(name: string, _type: AssetType, source = ''): { status: LicenseStatus; reason: string; meta: ShotLicense } {
  const blockedWords = ['受限', '未授权', '无版权', '盗用', '侵权']
  const blocked = blockedWords.find((word) => name.includes(word) || source.includes(word))
  const meta: ShotLicense = {
    status: blocked ? 'blocked' : source.includes('官方') || source.includes('景区') || source.includes('文旅') || source.includes('剧院') || source.includes('广电') || source.includes('政府') ? 'authorized' : 'pending',
    source: source || '用户上传',
    owner: 'AIGC 文旅项目组',
    scope: blocked ? '禁止用于生成任务' : source ? '竞赛演示与非商业教学使用' : '待版权审核',
    proof: '',
    expiresAt: '2026-12-31'
  }
  return { status: meta.status, reason: meta.status === 'blocked' ? `检测到“${blocked}”` : meta.status === 'authorized' ? '官方授权渠道' : '缺少授权凭证，进入待审核', meta }
}

export const useAssetStore = defineStore('assets', () => {
  const assets = ref<AssetItem[]>([])

  const imageCount = computed(() => assets.value.filter((a) => a.type === 'image').length)
  const audioCount = computed(() => assets.value.filter((a) => a.type === 'audio').length)
  const videoCount = computed(() => assets.value.filter((a) => a.type === 'video').length)
  const authorizedCount = computed(() => assets.value.filter((a) => a.license === 'authorized').length)
  const pendingCount = computed(() => assets.value.filter((a) => a.license === 'pending').length)
  const blockedCount = computed(() => assets.value.filter((a) => a.license === 'blocked').length)

  async function loadAssets() {
    try {
      const remote = await fetchAssets()
      assets.value = (remote || []).map(mapAsset)
    } catch {
      assets.value = []
    }
  }

  async function uploadAsset(file: File, source: string) {
    const form = new FormData()
    form.append('file', file)
    form.append('source', source)
    const result = await uploadAssetApi(form)
    await loadAssets()
    return mapAsset({ ...result, sizeBytes: file.size, uploadedAt: new Date().toISOString() })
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

  async function setLicense(id: string, licenseStatus: LicenseStatus) {
    const asset = assets.value.find((item) => item.id === id)
    if (!asset) return
    try {
      await updateAssetLicense(id, licenseStatus.toUpperCase())
    } catch {
      // 后端更新失败时保留本地状态
    }
    asset.license = licenseStatus
    asset.licenseMeta.status = licenseStatus
  }

  async function removeAsset(id: string) {
    const asset = assets.value.find((item) => item.id === id)
    if (!asset) return
    try {
      await deleteAssetApi(id)
    } catch {
      // 后端删除失败时仍从本地移除
    }
    assets.value = assets.value.filter((item) => item.id !== id)
  }

  function isUsable(id: string) {
    return assets.value.find((asset) => asset.id === id)?.license === 'authorized'
  }

  return {
    assets,
    imageCount,
    audioCount,
    videoCount,
    authorizedCount,
    pendingCount,
    blockedCount,
    loadAssets,
    uploadAsset,
    addAsset,
    removeAsset,
    setLicense,
    isUsable
  }
})
