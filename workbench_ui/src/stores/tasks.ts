import { defineStore } from 'pinia'
import { computed, ref } from 'vue'
import type { GenerateParams, GenerateTask, StoryboardShot, TaskStage } from '@/types'
import { scenicSites } from '@/utils/mock'
import {
  createProject,
  deleteProject,
  fetchJob,
  fetchProjectDetail,
  fetchProjects,
  generateAssets,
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

function durationLabel(seconds: number) {
  if (seconds <= 15) return '15s'
  if (seconds <= 30) return '30s'
  if (seconds <= 60) return '60s'
  if (seconds <= 90) return '90s'
  return '3min'
}

function durationSeconds(label?: string | null) {
  if (!label) return 30
  return { '15s': 15, '30s': 30, '60s': 60, '90s': 90, '3min': 180 }[label] ?? 30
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
    videoProvider: project.videoProvider || 'local',
    musicProvider: project.musicProvider || 'none',
    musicPrompt: project.musicPrompt || '',
    dialogue: project.customMaterials || '',
    customAssets: (project.selectedAssetIds || []).map(String)
  }
}

function shotFromRemote(remote: any, task: GenerateTask): StoryboardShot {
  const scene = task.params.scenic
  return {
    id: String(remote.id),
    seq: remote.sceneNo,
    sceneType: remote.sceneType || '中景',
    transition: remote.transition || '切',
    script: remote.copywriting || remote.narration || '',
    visual: remote.visualPrompt || '',
    voiceover: remote.narration || '',
    subtitle: remote.subtitle || remote.narration || '',
    music: remote.bgmStyle || '',
    emotion: remote.emotion || '温暖',
    duration: remote.duration || 5,
    sceneKey: sceneKeyFor(scene),
    imageUrl: remote.imagePath ? mediaUrl(remote.imageUrl || remote.libraryUrl || '') : '',
    videoUrl: mediaUrl(remote.videoUrl),
    voiceUrl: mediaUrl(remote.voiceUrl),
    musicUrl: mediaUrl(remote.musicUrl),
    imagePath: remote.imagePath || '',
    imageUserSelected: remote.imageUserSelected === true,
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
  return {
    id: String(project.id),
    serialNo: project.serialNo ?? Number(project.id),
    projectId: Number(project.id),
    title: project.title || `${params.scenic} ${params.theme}短片`,
    params,
    status: ready ? 'completed' : projectStatusToTask(project.status),
    progress: ready ? 100 : 0,
    stage,
    stageLabel: ready
      ? (project.renderOutdated ? '分镜已修改，旧成片待更新' : '成片已就绪')
      : project.status === 'MEDIA_READY' ? '素材就绪' : '分镜就绪',
    createdAt: project.createdAt || new Date().toISOString(),
    shots: [],
    videoUrl: mediaUrl(project.resultVideoUrl, project.updatedAt),
    videoReady: ready,
    renderOutdated: Boolean(project.renderOutdated),
    backendSynced: true,
    estimatedSizeMb: Math.round(durationSeconds(project.duration) * 0.8)
  }
}

function taskFromDetail(detail: any): GenerateTask {
  const task = taskFromProject(detail)
  task.shots = (detail.storyboards ?? []).map((remote: any) => shotFromRemote(remote, task))
  if ((detail.jobs ?? []).length) {
    const latest = detail.jobs[0]
    task.progress = latest.progress ?? task.progress
    task.stageLabel = latest.message || task.stageLabel
    if (latest.status === 'RUNNING') {
      task.status = 'running'
      task.stage = 'image'
    } else if (latest.status === 'FAILED') {
      task.status = task.videoReady ? 'completed' : 'failed'
      task.stageLabel = task.videoReady ? '更新失败，旧成片仍可用' : '生成失败'
      task.error = latest.errorMessage || latest.message
    }
  }
  return task
}

export const useTaskStore = defineStore('tasks', () => {
  const tasks = ref<GenerateTask[]>([])
  const backendReady = ref(true)
  const loading = ref(false)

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
      tasks.value = projects.map(taskFromProject)
    } catch {
      backendReady.value = false
    } finally {
      loading.value = false
    }
  }

  async function ensureDetail(id: string) {
    const task = findTask(id)
    if (!task || !task.projectId) return
    try {
      const detail = await fetchProjectDetail(task.projectId)
      const full = taskFromDetail(detail)
      full.shots = full.shots.length ? full.shots : (task.shots || [])
      const index = tasks.value.findIndex((item) => item.id === id)
      if (index >= 0) tasks.value[index] = { ...full, params: task.params }
    } catch {
      // 保留已有列表，不阻断演示
    }
  }

  async function createTask(params: GenerateParams) {
    const payload = {
      city: params.city,
      scenicSpot: params.scenic,
      theme: params.theme,
      targetAudience: params.audience,
      videoStyle: params.style,
      duration: durationLabel(params.duration),
      voiceProvider: params.voiceProvider,
      videoProvider: params.videoProvider,
      musicProvider: params.musicProvider,
      musicPrompt: params.musicPrompt || '',
      customMaterials: params.dialogue || '',
      selectedAssetIds: params.customAssets.map(Number).filter((id) => Number.isSafeInteger(id) && id > 0),
      generateScript: true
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
    task.status = 'running'
    task.stage = stage
    while (true) {
      await sleep(1200)
      const job = await fetchJob(jobId)
      task.progress = job.progress ?? task.progress
      task.stageLabel = job.message || task.stageLabel
      if (job.status === 'COMPLETED') {
        task.progress = 100
        return true
      }
      if (job.status === 'FAILED') {
        task.status = 'failed'
        task.error = job.errorMessage || job.message
        task.stageLabel = '生成失败'
        return false
      }
    }
  }

  async function renderVideoForTask(id: string) {
    const task = findTask(id)
    if (!task?.projectId || !task.projectId) return
    const hadVideo = Boolean(task.videoReady)
    task.status = 'running'
    task.stage = 'image'
    task.stageLabel = '生成分镜画面与音频'
    task.progress = 5
    try {
      const mediaJob = await generateAssets(task.projectId)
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

  async function composeVideoForTask(id: string) {
    const task = findTask(id)
    if (!task?.projectId) return false
    const hadVideo = Boolean(task.videoReady)
    task.status = 'running'
    task.stage = 'compose'
    task.stageLabel = '使用现有素材重新合成'
    task.progress = 5
    try {
      const job = await composeExistingAssets(task.projectId)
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
      try {
        await deleteProject(task.projectId)
      } catch {
        // 本地仍删除
      }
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
      sceneType: shot.sceneType || '中景',
      transition: shot.transition || '切',
      visualPrompt: shot.visual,
      copywriting: shot.script,
      narration: shot.voiceover,
      subtitle: shot.voiceover !== task.shots.find((item) => item.id === shot.id)?.voiceover
        ? shot.voiceover : (shot.subtitle || shot.voiceover),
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

  async function regenerateShot(taskId: string, _shotId: string) {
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
        visualPrompt: shot.visual,
        copywriting: shot.script,
        narration: shot.voiceover,
        subtitle: shot.voiceover,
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
    composeVideoForTask,
    retryTask,
    removeTask,
    saveShots,
    regenerateShot,
    updateSingleShot
  }
})
