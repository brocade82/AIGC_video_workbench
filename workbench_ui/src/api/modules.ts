import { http } from './http'
import type { MediaJob, MediaOptions } from '@/types'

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
  // Stage2 文案与分镜生成是同步请求，实测可能超过默认的 60 秒。
  const response = await http.post<any>('/workbench/projects', payload, { timeout: 5 * 60 * 1000 })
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
  const response = await http.post<any>(`/workbench/projects/${projectId}/regenerate-storyboard`)
  return response.data
}

export async function generateAssets(projectId: number | string) {
  const response = await http.post<MediaJob>(`/workbench/projects/${projectId}/generate-media`)
  return response.data
}

export async function renderVideo(projectId: number | string) {
  const response = await http.post<MediaJob>(`/workbench/projects/${projectId}/render`)
  return response.data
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
    counts: { image: number; audio: number; video: number; authorized: number; reviewed: number; legacy: number; pending: number; blocked: number }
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

export async function useAuthorizedAsset(storyboardId: string | number, assetId: string | number) {
  const response = await http.post<any>(`/workbench/storyboards/${storyboardId}/asset`, { assetId: Number(assetId) })
  return response.data
}
