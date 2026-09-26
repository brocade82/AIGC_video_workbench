import type { GenerateParams, GenerateTask, ShotLicense, StoryboardShot } from '@/types'

export interface ScenicSite {
  name: string
  city: string
  sceneKey: string
  label: string
}

export interface SceneVisual {
  kind: 'mountain' | 'lake' | 'watertown' | 'bamboo' | 'ruins' | 'island' | 'studio' | 'river' | 'wetland'
  sky: string
  sun: string
  land: string
  water: string
}

export const cities = ['杭州', '嘉兴', '湖州', '宁波', '温州', '绍兴', '金华', '衢州', '舟山', '台州', '丽水']

export const scenicSites: ScenicSite[] = [
  { name: '西湖', city: '杭州', sceneKey: 'lake', label: '湖光山色' },
  { name: '千岛湖', city: '杭州', sceneKey: 'lake', label: '岛屿湖景' },
  { name: '乌镇', city: '嘉兴', sceneKey: 'watertown', label: '江南水乡' },
  { name: '西塘古镇', city: '嘉兴', sceneKey: 'watertown', label: '古镇夜色' },
  { name: '南浔古镇', city: '湖州', sceneKey: 'watertown', label: '古镇园林' },
  { name: '云和梯田', city: '丽水', sceneKey: 'bamboo', label: '山地梯田' },
  { name: '仙都', city: '丽水', sceneKey: 'mountain', label: '山水仙都' },
  { name: '台州府城', city: '台州', sceneKey: 'ruins', label: '古城街区' },
  { name: '天台山', city: '台州', sceneKey: 'mountain', label: '山水佛国' },
  { name: '神仙居', city: '台州', sceneKey: 'mountain', label: '云中仙山' },
  { name: '雁荡山', city: '温州', sceneKey: 'mountain', label: '奇峰飞瀑' },
  { name: '普陀山', city: '舟山', sceneKey: 'island', label: '海天佛国' },
  { name: '横店影视城', city: '金华', sceneKey: 'studio', label: '影视古建' },
  { name: '江郎山', city: '衢州', sceneKey: 'mountain', label: '丹霞奇峰' },
  { name: '西溪国家湿地公园', city: '杭州', sceneKey: 'wetland', label: '湿地生态' }
]

export const themes = ['自然风光', '人文历史', '非遗文化', '美食', '综合']
// 与 stage2_text_engine/zj_wenlv_rag/assets/img/intangible 下的一级子目录保持一致。
export const intangibleTopics = [
  '东阳木雕', '杭罗织造技艺', '湖笔制作技艺', '金华火腿腌制技艺',
  '蓝夹缬技艺', '龙泉宝剑锻制技艺', '龙泉青瓷烧制技艺', '瓯塑',
  '青田石雕', '庆元木拱桥传统营造技艺', '绍兴黄酒酿制技艺', '越剧'
]
export const audiences = ['年轻人', '家庭亲子', '老年人', '游客', '商务']
export const styles = ['大气磅礴', '唯美抒情', '活泼快剪', '纪实人文', '科技感']
export const musicStyles = ['轻柔古筝', '空灵氛围', '国风弦乐', '温暖木管', '节奏电子']
export const emotions = ['宁静', '温暖', '激昂', '欢快', '庄重']

export const sceneVisuals: Record<string, SceneVisual> = {
  lake: { kind: 'lake', sky: '#a7c8e8', sun: '#f6c453', land: '#4f7d6a', water: '#7fb3d5' },
  wetland: { kind: 'wetland', sky: '#b8d8c8', sun: '#f0c987', land: '#5f8f6f', water: '#8db8a8' },
  watertown: { kind: 'watertown', sky: '#d7b89a', sun: '#f4d58d', land: '#e8e0d0', water: '#8fb8c9' },
  mountain: { kind: 'mountain', sky: '#c7d8e8', sun: '#f2c879', land: '#6b7f8f', water: '#9db8c8' },
  bamboo: { kind: 'bamboo', sky: '#cfe3d2', sun: '#f1d28c', land: '#55805f', water: '#a8c8a8' },
  ruins: { kind: 'ruins', sky: '#d8c9a8', sun: '#f0c98a', land: '#b59b72', water: '#c3b28f' },
  island: { kind: 'island', sky: '#a8d0e8', sun: '#f6cf6f', land: '#5f8f7f', water: '#5f9fc8' },
  studio: { kind: 'studio', sky: '#d9b8a8', sun: '#f2c98f', land: '#a87858', water: '#c09a80' },
  river: { kind: 'river', sky: '#b8d4e0', sun: '#f2c879', land: '#5f8f7a', water: '#6fa8c8' }
}

const RELATED_KEYS: Record<string, string[]> = {
  lake: ['lake', 'wetland', 'watertown'],
  wetland: ['wetland', 'lake', 'river'],
  watertown: ['watertown', 'river', 'lake'],
  mountain: ['mountain', 'bamboo', 'river'],
  bamboo: ['bamboo', 'mountain', 'wetland'],
  ruins: ['ruins', 'studio', 'mountain'],
  island: ['island', 'lake', 'mountain'],
  studio: ['studio', 'watertown', 'ruins'],
  river: ['river', 'lake', 'wetland']
}

const OPENING = [
  (p: GenerateParams) => `${p.scenic}的清晨薄雾未散，${p.theme}的气息在水面与屋檐间流动。`,
  (p: GenerateParams) => `镜头自云端缓缓下移，${p.scenic}以最安静的姿态醒来，等待一场关于${p.theme}的讲述。`,
  (p: GenerateParams) => `第一缕晨光落在${p.scenic}，石板、湖面与老墙同时亮起来，属于${p.theme}的一天开始了。`
]

const MIDDLE = [
  (p: GenerateParams) => `走近细看，每一处纹样都藏着手艺人的耐心，${p.scenic}把光阴织进细节里。`,
  (p: GenerateParams) => `人群沿着河岸缓行，笑声与船桨声交错，${p.theme}在这里有了具体的温度。`,
  (p: GenerateParams) => `风穿过${p.scenic}的檐角和竹林，声音由远及近，仿佛在提醒旅人放慢脚步。`,
  (p: GenerateParams) => `傍晚的光把影子拉得很长，${p.scenic}换上一身暖色，故事仍未结束。`
]

const CLOSING = [
  (p: GenerateParams) => `夜色渐深，灯火次第亮起，${p.scenic}把今天的${p.theme}轻轻收藏。`,
  (p: GenerateParams) => `山水有相逢，愿每一位来客都能在${p.scenic}带走属于自己的风景。`,
  (p: GenerateParams) => `镜头渐远，水声与灯影留在身后，这就是浙江，也是${p.scenic}写给远方的一封信。`
]

function pad(n: number) {
  return String(n).padStart(2, '0')
}

export function formatDate(date: Date) {
  return `${date.getFullYear()}/${pad(date.getMonth() + 1)}/${pad(date.getDate())} ${pad(date.getHours())}:${pad(date.getMinutes())}`
}

export function formatDuration(seconds: number) {
  const m = Math.floor(seconds / 60)
  const s = seconds % 60
  return `${pad(m)}:${pad(s)}`
}

export function formatSize(mb: number) {
  return `${mb.toFixed(1)} MB`
}

let idSeq = 1
export function createTaskId() {
  const d = new Date()
  const stamp = `${d.getFullYear()}${pad(d.getMonth() + 1)}${pad(d.getDate())}`
  return `VT-${stamp}-${String(idSeq++).padStart(3, '0')}`
}

export function buildTaskTitle(params: GenerateParams) {
  return `${params.scenic} ${params.theme}短片`
}

function buildLicense(sceneKey: string): ShotLicense {
  const source = sceneKey === 'bamboo' ? '浙江省文化和旅游厅素材库' : sceneKey === 'watertown' ? '古镇景区官方图库' : 'AI 生成 · 系统内版权'
  return {
    status: 'authorized',
    source,
    owner: 'AIGC 文旅项目组',
    scope: '竞赛演示与非商业教学使用',
    proof: `LIC-${Date.now()}-${Math.floor(Math.random() * 900 + 100)}`,
    expiresAt: '2026-12-31'
  }
}

export function generateShots(params: GenerateParams): StoryboardShot[] {
  const site = scenicSites.find((item) => item.name === params.scenic) ?? scenicSites[0]
  const pool = RELATED_KEYS[site.sceneKey] ?? [site.sceneKey]
  const count = Math.min(8, Math.max(4, Math.round(params.duration / 7)))
  const base = params.duration / count
  const templates = [OPENING, MIDDLE, MIDDLE, MIDDLE, CLOSING]
  const customDialogue = params.dialogue?.trim() ?? ''
  return Array.from({ length: count }, (_, index) => {
    const templateGroup = templates[Math.min(index, templates.length - 1)]
    const template = templateGroup[index % templateGroup.length]
    const sceneKey = pool[index % pool.length]
    const payload = `ZJTV|DEMO|S${String(index + 1).padStart(2, '0')}|${params.scenic}|20260825`
    const dialogueLine = index === 0 && customDialogue ? `\n\n【对话】${customDialogue}` : ''
    return {
      id: `SH-${params.scenic}-${index + 1}`,
      seq: index + 1,
      script: template(params) + dialogueLine,
      visual: `${site.label}场景，${params.style}，${index === 0 ? '航拍远景' : index === count - 1 ? '黄昏全景' : '中近景'}构图`,
      voiceover: index === 0 && customDialogue ? customDialogue : template(params),
      music: musicStyles[index % musicStyles.length],
      emotion: emotions[index % emotions.length],
      duration: Math.max(3, Math.round(base)),
      sceneKey,
      styleLock: true,
      audioSync: true,
      license: buildLicense(sceneKey),
      watermark: {
        payload,
        digest: `wm-${payload.split('|').join('-').toLowerCase()}`,
        algorithm: 'LSB-PIXEL',
        embeddedAt: '2026-08-25T10:00:00',
        verified: true
      },
      safety: []
    }
  })
}

export function seedTasks(): GenerateTask[] {
  const paramsA: GenerateParams = {
    city: '杭州',
    scenic: '西湖',
    theme: '山水人文',
    audience: '年轻游客',
    style: '纪录片质感',
    duration: 30,
    dialogue: '',
    customAssets: []
  }
  const taskA: GenerateTask = {
    id: 'VT-20260803-001',
    projectId: 1,
    title: buildTaskTitle(paramsA),
    params: paramsA,
    status: 'completed',
    progress: 100,
    stage: 'compose',
    stageLabel: '已完成',
    createdAt: formatDate(new Date(2026, 7, 3, 10, 12)),
    completedAt: formatDate(new Date(2026, 7, 3, 10, 21)),
    shots: [],
    videoUrl: 'demo://video/VT-20260803-001',
    videoReady: true,
    estimatedSizeMb: 24.6,
    backendSynced: false
  }
  taskA.shots = generateShots(paramsA)

  const paramsB: GenerateParams = {
    city: '嘉兴',
    scenic: '乌镇',
    theme: '非遗传承',
    audience: '研学团体',
    style: '国风水墨',
    duration: 45,
    dialogue: '',
    customAssets: []
  }
  const taskB: GenerateTask = {
    id: 'VT-20260803-002',
    projectId: 2,
    title: buildTaskTitle(paramsB),
    params: paramsB,
    status: 'completed',
    progress: 100,
    stage: 'compose',
    stageLabel: '已完成',
    createdAt: formatDate(new Date(2026, 7, 3, 14, 5)),
    completedAt: formatDate(new Date(2026, 7, 3, 14, 18)),
    shots: [],
    videoUrl: 'demo://video/VT-20260803-002',
    videoReady: true,
    estimatedSizeMb: 38.2,
    backendSynced: false
  }
  taskB.shots = generateShots(paramsB)

  const paramsC: GenerateParams = {
    city: '湖州',
    scenic: '安吉余村',
    theme: '乡村共富',
    audience: '家庭亲子',
    style: '明快治愈',
    duration: 30,
    dialogue: '',
    customAssets: []
  }
  const taskC: GenerateTask = {
    id: 'VT-20260803-003',
    projectId: 3,
    title: buildTaskTitle(paramsC),
    params: paramsC,
    status: 'failed',
    progress: 64,
    stage: 'image',
    stageLabel: '画面生成超时',
    createdAt: formatDate(new Date(2026, 7, 3, 16, 40)),
    shots: [],
    error: '画面生成超时，已修复并发重试策略后重试成功',
    backendSynced: false
  }

  return [taskC, taskB, taskA]
}
