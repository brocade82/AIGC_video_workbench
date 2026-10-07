import { http } from './http'
import type { GenerationRecord, MediaJob, MediaOptions, Stage2Material } from '@/types'

export async function fetchGenerationRecords(projectId: number, storyboardId?: string, kind?: string) {
  return (await http.get<GenerationRecord[]>(`/workbench/projects/${projectId}/generation-records`, {
    params: { storyboardId, kind }
  })).data
}

export async function fetchGenerationRecord(projectId: number, recordId: string) {
  return (await http.get<GenerationRecord>(`/workbench/projects/${projectId}/generation-records/${encodeURIComponent(recordId)}`)).data
}

export async function fetchProjectExport(projectId: number, includeRecords = false) {
  return (await http.get<Record<string, any>>(`/workbench/projects/${projectId}/export-data`, {
    params: { includeRecords }, timeout: 120000
  })).data
}

export async function saveProjectContent(projectId: number, body: { title: string; contentPlan: Record<string, unknown>; copywriting: string; originalRequirements: string }) {
  return (await http.put(`/workbench/projects/${projectId}/content`, body)).data
}
export async function generateContentCopywriting(projectId: number) {
  return (await http.post(`/workbench/projects/${projectId}/content/copywriting`, undefined, { timeout: 65 * 60 * 1000 })).data
}
export async function generateContentStoryboards(projectId: number) {
  return (await http.post(`/workbench/projects/${projectId}/content/storyboard`, undefined, { timeout: 65 * 60 * 1000 })).data
}
export async function saveVideoSettings(projectId: number, body: { videoFps: number; videoSteps: number; videoSeed: number }) {
  return (await http.put(`/workbench/projects/${projectId}/video-settings`, body)).data
}

export async function fetchStage2Materials() {
  const response = await http.get<{data: Stage2Material[]}>('/workbench/text-engine/materials')
  return response.data.data
}
export async function uploadStage2Materials(files: File[]) {
  const form = new FormData()
  files.forEach(file => form.append('files', file))
  const response = await http.post<{data: Stage2Material[]}>('/workbench/text-engine/materials', form, {timeout: 120000})
  return response.data.data
}
export async function deleteStage2Material(kind: string, filename: string) {
  await http.delete(`/workbench/text-engine/materials/${encodeURIComponent(kind)}/${encodeURIComponent(filename)}`)
}
export async function searchStage2Materials(query: string, sceneType = '', topK = 5) {
  const response = await http.post<{data: Array<{material_name: string; scene_type: string; content: string; score?: number}>}>(
    '/workbench/text-engine/search', {query, scene_type: sceneType, top_k: topK}, {timeout: 120000})
  return response.data.data
}
export async function selectCandidateImage(storyboardId: string, index: number) {
  return (await http.post(`/workbench/storyboards/${storyboardId}/candidate-image`, {index})).data
}

export async function fetchMediaOptions() {
  const response = await http.get<MediaOptions>('/workbench/media-options')
  return response.data
}

export async function probeBackend() {
  try {
    const data = await http.get<{ status: string }>('/workbench/system/status')
    return data.data.status === 'ok'
  } catch {
    return false
  }
}

export async function fetchSystemStatus() {
  const response = await http.get<{ status: string; service: string; ffmpegAvailable: boolean; textEngineOnline: boolean; projects: number }>('/workbench/system/status')
  return response.data
}

export async function fetchOptions() {
  const response = await http.get<{ data: any }>('/workbench/options')
  return response.data.data
}

export async function fetchProjects() {
  const response = await http.get<any[]>('/workbench/projects')
  return response.data
}

export async function fetchProjectDetail(projectId: number | string) {
  const response = await http.get<any>(`/workbench/projects/${projectId}`)
  return response.data
}

export async function createProject(payload: Record<string, unknown>) {
  // 覆盖阶段二完整流水线及重试；略长于后端 60 分钟，便于展示后端失败原因。
  const response = await http.post<any>('/workbench/projects', payload, { timeout: 65 * 60 * 1000 })
  return response.data
}

export async function deleteProject(projectId: number | string) {
  const response = await http.delete<any>(`/workbench/projects/${projectId}`)
  return response.data
}

export async function fetchStoryboards(projectId: number | string) {
  const detail = await fetchProjectDetail(projectId)
  return detail.storyboards ?? []
}

export async function createStoryboards(projectId: number | string, shots: any[]) {
  const response = await http.put<any>(`/workbench/projects/${projectId}/storyboards`, shots)
  return response.data
}

export async function updateStoryboard(id: string | number, shot: Record<string, unknown>) {
  const response = await http.put<any>(`/workbench/storyboards/${id}`, shot)
  return response.data
}

export async function replaceStoryboardMedia(
  storyboardId: string | number,
  file: File,
  type: 'image' | 'voice',
  source: string
) {
  const form = new FormData()
  form.append('file', file)
  form.append('type', type)
  form.append('source', source || '')
  const response = await http.post<any>(`/workbench/storyboards/${storyboardId}/replacement`, form)
  return response.data
}

export async function regenerateStoryboard(projectId: number | string) {
  const response = await http.post<any>(`/workbench/projects/${projectId}/regenerate-storyboard`, undefined, { timeout: 65 * 60 * 1000 })
  return response.data
}

export async function generateAssets(projectId: number | string) {
  const response = await http.post<MediaJob>(`/workbench/projects/${projectId}/generate-media`)
  return response.data
}

export async function generateStoryboardVideo(storyboardId: number | string) {
  const response = await http.post<MediaJob>(`/workbench/storyboards/${storyboardId}/generate-video`)
  return response.data
}

export async function renderVideo(projectId: number | string) {
  const response = await http.post<MediaJob>(`/workbench/projects/${projectId}/render`)
  return response.data
}

export async function updateProjectMusic(projectId: number, choice: { musicProvider: string; musicPrompt?: string }) {
  const response = await http.post<MediaJob>(`/workbench/projects/${projectId}/music`, choice)
  return response.data
}

export async function updateMusicMix(projectId: number | string, settings: {
  musicVolumePercent: number; musicDuckingEnabled: boolean
}) {
  return (await http.put(`/workbench/projects/${projectId}/music-mix`, settings)).data
}

export async function fetchJob(jobId: number | string) {
  const response = await http.get<MediaJob>(`/workbench/jobs/${jobId}`)
  return response.data
}

export async function fetchProjectJobs(projectId: number | string) {
  const response = await http.get<any[]>(`/workbench/projects/${projectId}/jobs`)
  return response.data
}

export function downloadVideo(projectId: number | string) {
  return http.get(`/workbench/projects/${projectId}/video/download`, { responseType: 'blob', timeout: 120000 })
}

export async function openLocalVideo(projectId: number | string) {
  const response = await http.get<{ message: string }>(`/workbench/projects/${projectId}/video/open-local`)
  return response.data
}

export async function uploadAsset(formData: FormData) {
  const response = await http.post<any>('/assets', formData)
  return response.data
}

export async function fetchAssets() {
  const response = await http.get<any[]>('/assets')
  return response.data
}

export interface AssetCatalogQuery {
  q?: string
  origin?: 'REAL' | 'AI' | 'UNKNOWN' | ''
  page?: number
  size?: number
  type?: string
  license?: string
  recent?: boolean
}

export async function fetchAssetCatalog(query: AssetCatalogQuery = {}) {
  const response = await http.get<{
    items: any[]
    total: number
    counts: { image: number; audio: number; video: number; authorized: number; reviewed: number; legacy: number; pending: number; blocked: number; realImage?: number; aiImage?: number; unknownImage?: number }
  }>('/assets/catalog', { params: query })
  return response.data
}

export async function updateAssetLicense(id: number | string, review: { status: string; proof?: string; owner?: string; scope?: string }, token: string) {
  const response = await http.put<any>(`/assets/${id}/license`, review, { headers: { 'X-Review-Token': token } })
  return response.data
}

export async function deleteAsset(id: number | string) {
  const response = await http.delete<any>(`/assets/${id}`)
  return response.data
}

export interface ImageJobDetail {
  job: { id: number; provider: string; model: string; mode?: string; prompt: string; width: number; height: number; total: number; completed: number; failed: number; currentImage?: number; status: string; message: string; createdAt: string; steps?: number; cfg?: number; denoise?: number; sampler?: string; scheduler?: string }
  items: Array<{ imageNo: number; status: string; error?: string; assetId?: number; seed: number; url?: string; indexStatus?: string; licenseStatus?: string }>
}
export interface ImageProviderOptions {
  id: string; label: string; available: boolean; description: string; modes: string[]
  settings: { samplers?: string[]; schedulers?: string[]; fitModes?: string[]; refImageSizes?: string[]; optimizerLanguages?: string[]; maxReferenceImages?: number; supportsMask?: boolean }
}
export interface ImageJobRequest {
  provider: string; prompt: string; negativePrompt: string; width: number; height: number; count: number; seed?: number
  mode?: string; referenceImageIds?: string[]; maskImageId?: string; steps?: number; cfg?: number; denoise?: number
  sampler?: string; scheduler?: string; fitMode?: string; refImageSize?: string; optimizePrompt?: boolean; optimizerLanguage?: string
}
export interface ImageGenerationInput { id: string; url: string; name: string; width: number; height: number }
export function fetchImageOptions() {
  return http.get<{providers: ImageProviderOptions[]; maxCount: number; maxDimension: number; maxPixels: number}>('/workbench/image-jobs/options').then(r => r.data)
}
export function fetchImageJobs() { return http.get<ImageJobDetail[]>('/workbench/image-jobs').then(r => r.data) }
export function fetchImageJob(id: number) { return http.get<ImageJobDetail>(`/workbench/image-jobs/${id}`).then(r => r.data) }
export function uploadImageGenerationInput(file: File) {
  const payload = new FormData(); payload.append('file', file)
  return http.post<ImageGenerationInput>('/workbench/image-jobs/inputs', payload, { timeout: 120000 }).then(r => r.data)
}
export function createImageJob(payload: ImageJobRequest) {
  return http.post<ImageJobDetail>('/workbench/image-jobs', payload).then(r => r.data)
}
export function retryImageJob(id: number) { return http.post<ImageJobDetail>(`/workbench/image-jobs/${id}/retry-failed`).then(r => r.data) }
export function fetchVectorOptions() { return http.get<{available: boolean; description: string}>('/assets/vector/options').then(r => r.data) }
export function searchAssetVectors(query: string, origin: string) {
  return http.get<{items: any[]; total: number}>('/assets/vector/search', {params: {query, origin, limit: 40}}).then(r => r.data)
}
export function rebuildAssetVectors(origin: string) { return http.post<MediaJob>('/assets/vector/rebuild', {origin}).then(r => r.data) }
export function indexAssetVector(assetId: string) { return http.post('/assets/vector/index', {assetId}) }

export async function checkAssetLicense(payload: Record<string, string>) {
  const response = await http.post<any>('/compliance/assets/check', payload)
  return response.data
}

export async function embedBackendWatermark(formData: FormData) {
  const response = await http.post<any>('/compliance/watermark/embed', formData)
  return response.data
}

export async function verifyBackendWatermark(formData: FormData) {
  const response = await http.post<any>('/compliance/watermark/verify', formData)
  return response.data
}

export async function checkTextSafety(text: string) {
  const response = await http.post<any>('/compliance/safety/text', { text })
  return response.data
}

export async function checkVisualSafety(prompt: string) {
  const response = await http.post<any>('/compliance/safety/visual', { prompt })
  return response.data
}

export async function fetchComplianceRecords() {
  const response = await http.get<any[]>('/compliance/records')
  return response.data
}

export async function fetchComplianceSummary() {
  const response = await http.get<{ watermarkRecords: number; safetyChecks: number; licenseChecks: number; auditRecords: number }>('/compliance/summary')
  return response.data
}

export async function fetchLibraryImages(query: string, scenic: string) {
  const params = new URLSearchParams({ limit: '200', category: 'scenic' })
  if (query) params.set('q', query)
  if (scenic) params.set('scenic', scenic)
  const response = await http.get<any[]>(`/workbench/library/images?${params.toString()}`)
  return response.data
}

export async function useLibraryAsset(storyboardId: string | number, url: string) {
  const response = await http.post<any>(`/workbench/storyboards/${storyboardId}/library-asset`, { url })
  return response.data
}

export async function useStoryboardAsset(storyboardId: string | number, assetId: string | number) {
  const response = await http.post<any>(`/workbench/storyboards/${storyboardId}/asset`, { assetId: Number(assetId) })
  return response.data
}
