export type TaskStatus = 'pending' | 'running' | 'completed' | 'failed'
export type TaskStage = 'rag' | 'script' | 'image' | 'audio' | 'compose'
export type AssetType = 'image' | 'audio' | 'video'
export type ImageOrigin = 'REAL' | 'AI' | 'UNKNOWN'
export type VoiceLanguage = 'zh' | 'en'
export type LicenseStatus = 'authorized' | 'pending' | 'blocked'
export type Severity = 'low' | 'medium' | 'high'
export type WatermarkAlgorithm = 'LSB-PIXEL' | 'DCT-SIM' | 'METADATA'

export interface VoiceOption {
  id: string
  label: string
  language: VoiceLanguage
  traits?: string
  description?: string
}

export interface MediaProviderOption {
  id: string
  label: string
  available: boolean
  status?: 'available' | 'unconfigured' | 'pending'
  description: string
  languages?: VoiceLanguage[]
  voices?: VoiceOption[]
}

export interface MediaOptions {
  outputFormats?: {
    aspectRatios: Array<{ id: '16:9' | '9:16' | '1:1'; label: string }>
    resolutions: Array<'480P' | '720P' | '1080P' | '2K'>
    fitModes: Array<{ id: 'cover' | 'contain'; label: string }>
    defaultAspectRatio: '16:9' | '9:16' | '1:1'
    defaultResolution: '480P' | '720P' | '1080P' | '2K'
    defaultFitMode: 'cover' | 'contain'
  }
  voiceProviders: MediaProviderOption[]
  voiceLanguages?: Array<{ id: VoiceLanguage; label: string }>
  defaultVoiceLanguage?: VoiceLanguage
  videoProviders: MediaProviderOption[]
  musicProviders: MediaProviderOption[]
  defaultVoiceProvider: string
  defaultVideoProvider: string
  defaultMusicProvider: string
}

export interface VideoTechnicalParams { videoFps: number; videoSteps: number; videoSeed: number }

export interface GenerateParams {
  videoFps?: number
  videoSteps?: number
  videoSeed?: number
  aspectRatio?: '16:9' | '9:16' | '1:1'
  outputResolution?: '480P' | '720P' | '1080P' | '2K'
  fitMode?: 'cover' | 'contain'
  voiceProvider?: string
  voiceLanguage?: VoiceLanguage
  voiceName?: string
  videoProvider?: string
  musicProvider?: string
  musicPrompt?: string
  musicVolumePercent?: number
  musicDuckingEnabled?: boolean
  city: string
  scenic: string
  theme: string
  audience: string
  style: string
  duration: number
  dialogue: string
  customAssets: string[]
  styleLock?: boolean
  copyrightEnabled?: boolean
}

export interface StoryboardShot {
  shotType?: '片头' | '正片' | '片尾'
  generationPrompt?: string
  startTime?: string
  endTime?: string
  candidateImages?: Stage2CandidateImage[]
  id: string
  seq: number
  sceneNo?: number
  script: string
  visual: string
  voiceover: string
  subtitle?: string
  music: string
  emotion: string
  duration: number
  sceneKey: string
  timingWarning?: string
  sceneType?: string
  cameraMovement?: string
  transition?: string
  imageUrl?: string
  videoUrl?: string
  voiceUrl?: string
  musicUrl?: string
  imagePath?: string
  imageUserSelected?: boolean
  imageOrigin?: ImageOrigin
  sourceAssetKey?: string
  videoPath?: string
  voicePath?: string
  musicPath?: string
  styleLock?: boolean
  audioSync?: boolean
  watermark?: WatermarkInfo
  license?: ShotLicense
  safety?: SafetyFinding[]
}

export interface Stage2CandidateImage {
  image_url: string
  alt?: string
  source?: 'user' | 'pexels'
  score?: number
  query?: string
  photographer?: string
  photographer_url?: string
  url?: string
}

export interface Stage2Material {
  filename: string
  kind: 'text'
  size: number
  url?: string
}

export interface GenerateTask {
  copywriting?: string
  contentArchiveId?: string | null
  contentNeedsStoryboard?: boolean
  contentSavedAt?: string | null
  contentGeneratedAt?: string | null
  storyboardGeneratedAt?: string | null
  contentPlan?: Record<string, unknown>
  originalRequirements?: string
  stage2ArchiveId?: string | null
  ragSources?: Array<{material_name: string; scene_type: string; snippet: string}>
  id: string
  serialNo?: number
  projectId?: number
  title: string
  params: GenerateParams
  status: TaskStatus
  progress: number
  stage: TaskStage
  stageLabel: string
  createdAt: string
  completedAt?: string
  shots: StoryboardShot[]
  videoUrl?: string
  coverUrl?: string
  musicUrl?: string
  videoReady?: boolean
  renderOutdated?: boolean
  renderJobId?: number
  jobType?: string
  currentScene?: number | null
  totalScenes?: number
  scenePhase?: string
  estimatedSizeMb?: number
  backendSynced?: boolean
  error?: string
}

export interface GenerationRecord {
  id: string
  projectId: number
  storyboardId?: number | null
  sceneNo?: number | null
  jobId?: number | null
  kind: 'STAGE2' | 'VIDEO' | 'VOICE' | 'MUSIC'
  provider: string
  status: 'PREPARING' | 'SUBMITTING' | 'COMPLETED' | 'REUSED' | 'FAILED'
  createdAt: string
  finishedAt?: string
  requestSent: boolean
  reusedFrom?: string
  remoteTaskId?: string
  resultPath?: string
  errorType?: string
  basis?: Record<string, unknown>
  input?: Record<string, any>
  response?: unknown
}

export interface MediaJob {
  id: number
  jobType?: string
  storyboardId?: number | null
  status: string
  progress?: number | null
  message?: string | null
  errorMessage?: string | null
  currentScene?: number | null
  totalScenes?: number | null
  scenePhase?: string | null
}

export interface AssetItem {
  reviewed?: boolean
  id: string
  name: string
  type: AssetType
  size: string
  license: LicenseStatus
  licenseMeta: ShotLicense
  uploadedAt: string
  url?: string
  sourceType?: 'upload' | 'rag' | 'generated' | 'web'
  imageOrigin?: ImageOrigin
  description?: string
  sourceUrl?: string
  generationModel?: string
  generationJobId?: number
  indexStatus?: string
  lastUsedAt?: string
  recentAt?: string
  recentReason?: 'uploaded' | 'used' | 'generated'
  available?: boolean
  sceneKey?: string
  watermark?: WatermarkInfo
  usedBy?: string[]
}

export interface WatermarkInfo {
  payload: string
  digest: string
  algorithm: WatermarkAlgorithm
  embeddedAt: string
  verified: boolean
}

export interface ShotLicense {
  status: LicenseStatus
  source: string
  owner: string
  scope: string
  proof: string
  expiresAt?: string
}

export interface SafetyFinding {
  rule: string
  severity: Severity
  matched: string
  suggestion: string
}

export interface SafetySettings {
  textFilter: boolean
  imageDetect: boolean
  watermark: boolean
  licenseCheck: boolean
}

export interface AuditLog {
  id: string
  action: string
  operator: string
  createdAt: string
  level?: 'info' | 'warning' | 'danger'
}

export interface WatermarkRecord {
  id: string
  taskId: string
  shotSeq: number
  payload: string
  digest: string
  algorithm: WatermarkAlgorithm
  embeddedAt: string
  verified: boolean
}

export interface BugFixRecord {
  id: string
  category: 'audio-sync' | 'style' | 'performance' | 'stability'
  title: string
  cause: string
  fix: string
  before: string
  after: string
  status: 'fixed' | 'verified'
  owner: string
  fixedAt: string
}

export interface OptimizationMetric {
  stage: string
  beforeSeconds: number
  afterSeconds: number
}
