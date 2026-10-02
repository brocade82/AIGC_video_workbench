export type TaskStatus = 'pending' | 'running' | 'completed' | 'failed'
export type TaskStage = 'rag' | 'script' | 'image' | 'audio' | 'compose'
export type AssetType = 'image' | 'audio' | 'video'
export type LicenseStatus = 'authorized' | 'pending' | 'blocked'
export type Severity = 'low' | 'medium' | 'high'
export type WatermarkAlgorithm = 'LSB-PIXEL' | 'DCT-SIM' | 'METADATA'

export interface MediaProviderOption {
  id: string
  label: string
  available: boolean
  description: string
}

export interface MediaOptions {
  outputFormats?: {
    aspectRatios: Array<{ id: '16:9' | '9:16' | '1:1'; label: string }>
    resolutions: Array<'720P' | '1080P' | '2K'>
    fitModes: Array<{ id: 'cover' | 'contain'; label: string }>
    defaultAspectRatio: '16:9' | '9:16' | '1:1'
    defaultResolution: '720P' | '1080P' | '2K'
    defaultFitMode: 'cover' | 'contain'
  }
  voiceProviders: MediaProviderOption[]
  videoProviders: MediaProviderOption[]
  musicProviders: MediaProviderOption[]
  defaultVoiceProvider: string
  defaultVideoProvider: string
  defaultMusicProvider: string
}

export interface GenerateParams {
  aspectRatio?: '16:9' | '9:16' | '1:1'
  outputResolution?: '720P' | '1080P' | '2K'
  fitMode?: 'cover' | 'contain'
  voiceProvider?: string
  videoProvider?: string
  musicProvider?: string
  musicPrompt?: string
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
  sceneType?: string
  cameraMovement?: string
  transition?: string
  imageUrl?: string
  videoUrl?: string
  voiceUrl?: string
  musicUrl?: string
  imagePath?: string
  imageUserSelected?: boolean
  videoPath?: string
  voicePath?: string
  musicPath?: string
  styleLock?: boolean
  audioSync?: boolean
  watermark?: WatermarkInfo
  license?: ShotLicense
  safety?: SafetyFinding[]
}

export interface GenerateTask {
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
  videoReady?: boolean
  renderOutdated?: boolean
  renderJobId?: number
  currentScene?: number | null
  totalScenes?: number
  scenePhase?: string
  estimatedSizeMb?: number
  backendSynced?: boolean
  error?: string
}

export interface MediaJob {
  id: number
  jobType?: string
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
  sourceType?: 'upload' | 'rag'
  lastUsedAt?: string
  recentAt?: string
  recentReason?: 'uploaded' | 'used'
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
