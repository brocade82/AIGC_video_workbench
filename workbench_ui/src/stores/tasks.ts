import { defineStore } from 'pinia'
import { computed, ref } from 'vue'
import type { GenerateParams, GenerateTask, MediaJob, StoryboardShot, TaskStage } from '@/types'
import { scenicSites } from '@/utils/mock'
import { sortByCreationTime } from '@/utils/projectTime'
import { durationLabel, durationSeconds } from '@/utils/videoDuration'
import {
  createProject,
  deleteProject,
  fetchJob,
  fetchProjectDetail,
  fetchProjects,
  generateAssets,
  generateStoryboardVideo,
  updateProjectMusic,
  renderVideo as composeExistingAssets,
  regenerateStoryboard,
  createStoryboards,
  updateStoryboard
} from '@/api/modules'

const sleep = (ms: number) => new Promise<void>((resolve) => setTimeout(resolve, ms))

function mediaUrl(url: string | undefined, version?: string | null) {
  if (!url) return ''
  const stamp = version ? version.replace(/\D/g, '').slice(-12) : String(Date.now())
  return `${url}${url.includes('?') ? '&' : '?'}v=${stamp}`
}

function projectStatusToTask(status: string): 'pending' | 'running' | 'completed' | 'failed' {
  if (!status) return 'pending'
  const upper = String(status).toUpperCase()
  if (upper === 'FAILED') return 'failed'
  if (upper === 'RUNNING' || upper === 'QUEUED') return 'running'
  return 'completed'
}

function sceneKeyFor(scenic: string) {
  return scenicSites.find((site) => site.name === scenic)?.sceneKey ?? 'lake'
}

function paramsFrom(project: any): GenerateParams {
  const scenic = project.scenicSpot || project.city || ''
  return {
    city: project.city || project.destination || '',
    scenic,
    theme: project.theme || '综合',
    audience: project.targetAudience || '游客',
    style: project.videoStyle || '唯美抒情',
    duration: durationSeconds(project.duration),
    voiceProvider: project.voiceProvider || 'edge',
    voiceLanguage: project.voiceLanguage || 'zh',
    voiceName: project.voiceName || 'auto',
    videoProvider: project.videoProvider || 'local',
    aspectRatio: project.aspectRatio || '16:9',
    outputResolution: project.outputResolution || '720P',
    fitMode: project.fitMode || 'cover',
    videoFps: project.videoFps ?? 24, videoSteps: project.videoSteps ?? 20, videoSeed: project.videoSeed ?? -1,
    musicProvider: project.musicProvider || 'none',
    musicPrompt: project.musicPrompt || '',
    musicVolumePercent: project.musicVolumePercent ?? (project.musicProvider === 'funmusic' ? 50 : 18),
    musicDuckingEnabled: project.musicDuckingEnabled ?? true,
    dialogue: project.customMaterials || '',
    customAssets: (project.selectedAssetIds || []).map(String)
  }
}

function shotFromRemote(remote: any, task: GenerateTask): StoryboardShot {
  const scene = task.params.scenic
  return {
    id: String(remote.id),
    seq: remote.sceneNo,
    shotType: remote.shotType || '正片',
    generationPrompt: remote.generationPrompt || '',
    startTime: remote.startTime || '',
    endTime: remote.endTime || '',
    candidateImages: remote.candidateImages || [],
    sceneType: remote.sceneType || '中景',
    cameraMovement: remote.cameraMovement || '',
    transition: remote.transition || '切',
    script: remote.copywriting || remote.narration || '',
    visual: remote.visualPrompt || '',
    voiceover: remote.narration || '',
    subtitle: remote.subtitle || remote.narration || '',
    music: remote.bgmStyle || '',
    emotion: remote.emotion || '温暖',
    duration: remote.duration || 5,
    timingWarning: remote.timingWarning || '',
    sceneKey: sceneKeyFor(scene),
    imageUrl: remote.imagePath ? mediaUrl(remote.imageUrl || remote.libraryUrl || '') : '',
    videoUrl: mediaUrl(remote.videoUrl),
    voiceUrl: mediaUrl(remote.voiceUrl),
    musicUrl: mediaUrl(remote.musicUrl),
    imagePath: remote.imagePath || '',
    imageUserSelected: remote.imageUserSelected === true,
    imageOrigin: remote.imageOrigin || 'UNKNOWN', sourceAssetKey: remote.sourceAssetKey,
    videoPath: remote.videoPath || '',
    voicePath: remote.voicePath || '',
    musicPath: remote.musicPath || '',
    audioSync: Boolean(remote.voicePath || remote.musicPath),
    safety: []
  }
}

function taskFromProject(project: any): GenerateTask {
  const params = paramsFrom(project)
  const ready = Boolean(project.resultVideoReady)
  const stage: TaskStage = ready ? 'compose' : 'script'
  const task: GenerateTask = {
    copywriting: project.description || '', contentArchiveId: project.contentArchiveId,
    contentNeedsStoryboard: project.contentNeedsStoryboard,
    contentSavedAt: project.contentSavedAt,
    contentGeneratedAt: project.contentGeneratedAt,
    storyboardGeneratedAt: project.storyboardGeneratedAt,
    originalRequirements: project.customMaterials || '',
    contentPlan: project.contentPlan,
    stage2ArchiveId: project.stage2ArchiveId,
    id: String(project.id),
    serialNo: project.serialNo,
    projectId: Number(project.id),
    title: project.title || `${params.scenic} ${params.theme}短片`,
    params,
    status: ready ? 'completed' : projectStatusToTask(project.status),
    progress: ready ? 100 : 0,
    totalScenes: project.storyboardCount || 0,
    renderJobId: undefined,
    currentScene: null,
    scenePhase: undefined,
    error: undefined,
    stage,
    stageLabel: ready
      ? (project.renderOutdated ? '分镜已修改，旧成片待更新' : '成片已就绪')
      : project.status === 'MEDIA_READY' ? '素材就绪' : '分镜就绪',
    createdAt: project.createdAt || '',
    shots: [],
    videoUrl: mediaUrl(project.resultVideoUrl, project.updatedAt),
    coverUrl: mediaUrl(project.coverUrl, project.updatedAt),
    musicUrl: mediaUrl(project.musicUrl, project.updatedAt),
    videoReady: ready,
    renderOutdated: Boolean(project.renderOutdated),
    backendSynced: true,
    estimatedSizeMb: Math.round(durationSeconds(project.duration) * 0.8)
  }
  if (project.latestJob) applyJobToTask(task, project.latestJob)
  return task
}

function applyJobToTask(task: GenerateTask, job: MediaJob) {
  task.error = undefined
  task.renderJobId = job.id
  task.jobType = job.jobType
  task.currentScene = job.currentScene ?? null
  task.totalScenes = job.totalScenes ?? task.totalScenes ?? task.shots.length
  task.scenePhase = job.scenePhase || undefined
  task.progress = Math.max(0, Math.min(100, job.progress ?? task.progress))
  task.stageLabel = job.message || task.stageLabel
  if (['RUNNING', 'QUEUED', 'PENDING'].includes(job.status)) {
    task.status = job.status === 'RUNNING' ? 'running' : 'pending'
    task.stage = job.jobType === 'WORKBENCH_VIDEO_RENDER'
      || ['RENDER', 'COMPOSE', 'VALIDATE'].includes(job.scenePhase || '') ? 'compose'
      : ['VOICE', 'TIMING', 'MUSIC'].includes(job.scenePhase || '') ? 'audio' : 'image'
    task.error = undefined
  } else if (job.status === 'COMPLETED') {
    task.status = 'completed'
    task.progress = 100
  } else if (job.status === 'FAILED') {
    task.status = task.videoReady ? 'completed' : 'failed'
    task.stageLabel = task.videoReady ? '更新失败，旧成片仍可用' : (job.message || '生成失败')
    task.error = job.errorMessage || job.message || '生成失败'
  }
}

export function taskFromDetail(detail: any): GenerateTask {
  const task = taskFromProject(detail)
  task.shots = (detail.storyboards ?? []).map((remote: any) => shotFromRemote(remote, task))
  task.ragSources = detail.ragSources || []
  if ((detail.jobs ?? []).length) {
    applyJobToTask(task, detail.jobs[0])
  }
  return task
}

export const useTaskStore = defineStore('tasks', () => {
  const tasks = ref<GenerateTask[]>([])
  const backendReady = ref(true)
  const loading = ref(false)
  const pollingJobs = new Map<number, Promise<boolean>>()

  function setBackendReady(value: boolean) {
    backendReady.value = value
  }

  const runningCount = computed(() => tasks.value.filter((t) => t.status === 'running' || t.status === 'pending').length)
  const completedCount = computed(() => tasks.value.filter((t) => t.status === 'completed').length)
  const failedCount = computed(() => tasks.value.filter((t) => t.status === 'failed').length)

  function findTask(id: string) {
    return tasks.value.find((task) => task.id === id)
  }

  async function load() {
    if (loading.value) return
    loading.value = true
    try {
      const projects = await fetchProjects()
      tasks.value = sortByCreationTime(projects.map((project) => {
        const full = taskFromProject(project)
        const existing = findTask(full.id)
        if (!existing) return full
        Object.assign(existing, { ...full, shots: existing.shots,
          copywriting: project.description ?? existing.copywriting,
          contentArchiveId: full.contentArchiveId ?? existing.contentArchiveId,
          contentNeedsStoryboard: full.contentNeedsStoryboard ?? existing.contentNeedsStoryboard,
          contentSavedAt: full.contentSavedAt ?? existing.contentSavedAt,
          contentGeneratedAt: full.contentGeneratedAt ?? existing.contentGeneratedAt,
          storyboardGeneratedAt: full.storyboardGeneratedAt ?? existing.storyboardGeneratedAt,
          contentPlan: full.contentPlan ?? existing.contentPlan,
          stage2ArchiveId: full.stage2ArchiveId ?? existing.stage2ArchiveId })
        return existing
      }), 'desc')
      backendReady.value = true
      // 刷新页面后继续跟踪后端任务；仅查询状态，不会重新提交生成请求。
      for (const task of tasks.value) {
        if (task.renderJobId && ['running', 'pending'].includes(task.status) && !pollingJobs.has(task.renderJobId)) {
          void pollJobAndUpdate(task, task.renderJobId).then(() => ensureDetail(task.id))
        }
      }
    } catch {
      backendReady.value = false
    } finally {
      loading.value = false
    }
  }

  async function ensureDetail(id: string) {
    const task = findTask(id)
    if (!task || !task.projectId) return false
    try {
      const detail = await fetchProjectDetail(task.projectId)
      const full = taskFromDetail(detail)
      full.shots = full.shots.length ? full.shots : (task.shots || [])
      const index = tasks.value.findIndex((item) => item.id === id)
      if (index < 0) return false
      Object.assign(tasks.value[index], { ...full, params: { ...task.params,
        videoFps: full.params.videoFps, videoSteps: full.params.videoSteps, videoSeed: full.params.videoSeed,
        dialogue: full.params.dialogue,
        musicProvider: full.params.musicProvider, musicPrompt: full.params.musicPrompt,
        musicVolumePercent: full.params.musicVolumePercent,
        musicDuckingEnabled: full.params.musicDuckingEnabled } })
      return true
    } catch {
      // 保留已有列表，不阻断演示
      return false
    }
  }

  async function createTask(params: GenerateParams, scriptOnly = false) {
    const payload = {
      city: params.city,
      scenicSpot: params.scenic,
      theme: params.theme,
      targetAudience: params.audience,
      videoStyle: params.style,
      duration: durationLabel(params.duration),
      voiceProvider: params.voiceProvider,
      voiceLanguage: params.voiceLanguage || 'zh',
      voiceName: params.voiceName || 'auto',
      videoProvider: params.videoProvider,
      aspectRatio: params.aspectRatio || '16:9',
      outputResolution: params.outputResolution || '720P',
      fitMode: params.fitMode || 'cover',
      videoFps: params.videoFps ?? 24, videoSteps: params.videoSteps ?? 20, videoSeed: params.videoSeed ?? -1,
      musicProvider: params.musicProvider,
      musicPrompt: params.musicPrompt || '',
      customMaterials: params.dialogue || '',
      selectedAssetIds: params.customAssets.map(Number).filter((id) => Number.isSafeInteger(id) && id > 0),
      generateScript: true,
      scriptOnly
    }
    const detail = await createProject(payload)
    const task = taskFromDetail(detail)
    task.estimatedSizeMb = Math.round(params.duration * 0.8)
    tasks.value.unshift(task)
    return task.id
  }

  async function syncToBackend(_task: GenerateTask) {
    // 本项目使用后端即时创建模式，无需二次同步
  }

  async function refreshProject(id: string) {
    await ensureDetail(id)
  }

  async function pollJobAndUpdate(task: GenerateTask, jobId: number, stage: TaskStage = 'image') {
    const existing = pollingJobs.get(jobId)
    if (existing) return existing
    task.status = 'running'
    task.stage = stage
    task.renderJobId = jobId
    const polling = (async () => {
      while (true) {
        await sleep(1200)
        const current = findTask(task.id)
        if (!current || current.renderJobId !== jobId) return false
        let job: MediaJob
        try {
          job = await fetchJob(jobId)
          backendReady.value = true
        } catch {
          // 查询断线不代表后端生成失败，恢复连接后继续读取真实进度。
          backendReady.value = false
          current.stageLabel = '进度连接暂时中断，正在重连'
          await sleep(3800)
          continue
        }
        applyJobToTask(current, job)
        if (job.status === 'COMPLETED') return true
        if (job.status === 'FAILED') return false
      }
    })().finally(() => pollingJobs.delete(jobId))
    pollingJobs.set(jobId, polling)
    return polling
  }

  async function renderVideoForTask(id: string) {
    const task = findTask(id)
    if (!task?.projectId || !task.projectId) return
    const hadVideo = Boolean(task.videoReady)
    task.status = 'running'
    task.stage = 'image'
    task.stageLabel = '生成分镜画面与音频'
    task.progress = 5
    task.currentScene = null
    task.scenePhase = 'PREPARE'
    task.error = undefined
    try {
      const mediaJob = await generateAssets(task.projectId)
      applyJobToTask(task, mediaJob)
      const mediaOk = await pollJobAndUpdate(task, mediaJob.id)
      if (!mediaOk) {
        if (hadVideo) {
          task.status = 'completed'
          task.stageLabel = '更新失败，旧成片仍可用'
        }
        return
      }
      task.stage = 'compose'
      task.status = 'completed'
      task.stage = 'compose'
      task.stageLabel = '完整生成完成'
      task.progress = 100
      task.videoUrl = mediaUrl(`/data/outputs/project_${task.projectId}/final.mp4`)
      task.videoReady = true
      task.renderOutdated = false
      await ensureDetail(id)
    } catch (error: any) {
      task.status = hadVideo ? 'completed' : 'failed'
      task.error = error?.message || '视频生成失败'
      task.stageLabel = hadVideo ? '更新失败，旧成片仍可用' : '生成失败'
    }
  }

  async function regenerateSceneVideo(id: string, storyboardId: string) {
    const task = findTask(id)
    if (!task?.projectId || ['running', 'pending'].includes(task.status)) return { ok: false, refreshed: false }
    task.status = 'running'; task.stage = 'image'; task.progress = 0
    task.stageLabel = '正在提交当前分镜视频生成任务'; task.error = undefined
    try {
      const job = await generateStoryboardVideo(storyboardId)
      applyJobToTask(task, job)
      const ok = await pollJobAndUpdate(task, job.id)
      const refreshed = await ensureDetail(id)
      return { ok, refreshed }
    } catch (error: any) {
      const refreshed = await ensureDetail(id)
      const current = findTask(id) || task
      if (!refreshed) {
        current.status = 'completed'
        current.stageLabel = '当前分镜视频生成未完成'
      }
      current.error = error?.response?.data?.message || error?.message || '当前分镜视频生成失败'
      return { ok: false, refreshed }
    }
  }

  async function composeVideoForTask(id: string) {
    const task = findTask(id)
    if (!task?.projectId) return false
    const hadVideo = Boolean(task.videoReady)
    task.status = 'running'
    task.stage = 'compose'
    task.stageLabel = '使用现有素材重新合成'
    task.progress = 5
    task.currentScene = null
    task.scenePhase = 'PREPARE'
    task.error = undefined
    try {
      const job = await composeExistingAssets(task.projectId)
      applyJobToTask(task, job)
      const ok = await pollJobAndUpdate(task, job.id, 'compose')
      if (!ok) {
        if (hadVideo) {
          task.status = 'completed'
          task.stageLabel = '合成失败，旧成片仍可用'
        }
        return false
      }
      task.status = 'completed'
      task.stage = 'compose'
      task.stageLabel = '重新合成完成'
      task.progress = 100
      task.videoUrl = mediaUrl(`/data/outputs/project_${task.projectId}/final.mp4`)
      task.videoReady = true
      task.renderOutdated = false
      await ensureDetail(id)
      return true
    } catch (error: any) {
      task.status = hadVideo ? 'completed' : 'failed'
      task.stageLabel = hadVideo ? '合成失败，旧成片仍可用' : '重新合成失败'
      task.error = error?.message || '现有素材不完整，无法直接合成'
      return false
    }
  }

  async function updateMusicForTask(id: string, choice: { musicProvider: string; musicPrompt?: string }) {
    const task = findTask(id)
    if (!task?.projectId || ['running', 'pending'].includes(task.status)) return false
    const hadVideo = Boolean(task.videoReady)
    task.status = 'running'
    task.stage = 'audio'
    task.stageLabel = '正在提交配乐更新任务'
    task.progress = 0
    task.error = undefined
    try {
      const job = await updateProjectMusic(task.projectId, choice)
      applyJobToTask(task, job)
      const ok = await pollJobAndUpdate(task, job.id, 'audio')
      const message = findTask(id)?.error
      await ensureDetail(id)
      if (!ok) {
        const current = findTask(id) || task
        current.error = message || '配乐更新未完成'
        if (hadVideo) {
          current.status = 'completed'
          current.stageLabel = '配乐更新未完成，旧成片仍可用'
        }
      }
      return ok
    } catch (error: any) {
      await ensureDetail(id)
      const current = findTask(id) || task
      current.status = hadVideo ? 'completed' : 'failed'
      current.stageLabel = hadVideo ? '配乐更新未完成，旧成片仍可用' : '配乐更新失败'
      current.error = error?.response?.data?.message || error?.message || '配乐更新失败'
      return false
    }
  }

  async function retryTask(id: string) {
    const task = findTask(id)
    if (!task) return
    task.status = 'running'
    task.error = undefined
    if (task.projectId) {
      try {
        const detail = await fetchProjectDetail(task.projectId)
        if (!detail.storyboards?.length) {
          const regenerated = await regenerateStoryboard(task.projectId)
          const next = taskFromDetail(regenerated)
          const index = tasks.value.findIndex((item) => item.id === id)
          if (index >= 0) tasks.value[index] = next
        }
        await renderVideoForTask(id)
      } catch {
        const current = findTask(id)
        if (current) {
          current.status = 'failed'
          current.stageLabel = '重试失败'
        }
      }
    }
  }

  async function removeTask(id: string) {
    const task = findTask(id)
    if (!task) return
    if (task.projectId) {
      await deleteProject(task.projectId)
    }
    tasks.value = tasks.value.filter((item) => item.id !== id)
    await load()
  }

  async function saveShots(id: string, shots: GenerateTask['shots']) {
    const task = findTask(id)
    if (!task?.projectId) return false
    const remote = shots.map((shot, index) => ({
      id: shot.id,
      sceneNo: index + 1,
      shotType: shot.shotType || '正片',
      generationPrompt: shot.generationPrompt || '',
      sceneType: shot.sceneType || '中景',
      cameraMovement: shot.cameraMovement || '',
      transition: shot.transition || '切',
      visualPrompt: shot.visual,
      copywriting: shot.script,
      narration: shot.voiceover,
      subtitle: shot.subtitle || shot.voiceover,
      emotion: shot.emotion || '温暖',
      bgmStyle: shot.music || '',
      duration: shot.duration || 5,
      imagePath: shot.imagePath || '',
      videoPath: shot.videoPath || '',
      voicePath: shot.voicePath || '',
      musicPath: shot.musicPath || ''
    }))
    try {
      const detail = await createStoryboards(task.projectId, remote)
      task.renderOutdated = Boolean(detail.renderOutdated)
      task.shots = (detail.storyboards ?? []).map((item: any) => ({
        ...shotFromRemote(item, task),
        safety: shots.find((shot) => String(shot.id) === String(item.id))?.safety ?? []
      }))
      return true
    } catch {
      return false
    }
  }

  async function rebuildStoryboardPlan(taskId: string) {
    const task = findTask(taskId)
    if (!task?.projectId) return null
    const detail = await regenerateStoryboard(task.projectId)
    const nextTask = taskFromDetail(detail)
    const index = tasks.value.findIndex((item) => item.id === taskId)
    if (index >= 0) tasks.value[index] = nextTask
    return nextTask.shots[0] ?? null
  }

  async function updateSingleShot(shot: StoryboardShot) {
    const id = shot.id
    if (!/^\d+$/.test(id)) return
    try {
      await updateStoryboard(id, {
        sceneNo: shot.seq,
        shotType: shot.shotType || '正片',
        generationPrompt: shot.generationPrompt || '',
        visualPrompt: shot.visual,
        cameraMovement: shot.cameraMovement || '',
        copywriting: shot.script,
        narration: shot.voiceover,
        subtitle: shot.subtitle || shot.voiceover,
        emotion: shot.emotion,
        bgmStyle: shot.music,
        duration: shot.duration,
        imagePath: shot.imagePath || null,
        voicePath: shot.voicePath || null,
        musicPath: shot.musicPath || null
      })
    } catch {
      // 后端不可用时保持前端草稿
    }
  }

  return {
    tasks,
    backendReady,
    setBackendReady,
    loading,
    runningCount,
    completedCount,
    failedCount,
    load,
    createTask,
    syncToBackend,
    findTask,
    ensureDetail,
    refreshProject,
    renderVideoForTask,
    regenerateSceneVideo,
    composeVideoForTask,
    updateMusicForTask,
    retryTask,
    removeTask,
    saveShots,
    rebuildStoryboardPlan,
    updateSingleShot
  }
})
