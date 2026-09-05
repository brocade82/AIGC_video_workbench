import { defineStore } from 'pinia'
import { computed, ref } from 'vue'
import type { AuditLog, BugFixRecord, OptimizationMetric, SafetyFinding, WatermarkRecord } from '@/types'
import { formatDate } from '@/utils/mock'
import { checkText, checkVisual, highestSeverity } from '@/utils/safety'

const seedRecords = (): WatermarkRecord[] => [
  { id: 'WM-20260803-001', taskId: 'VT-20260803-001', shotSeq: 1, payload: 'ZJTV|VT-20260803-001|S01|西湖|20260825', digest: 'wm-vt-20260803-001-s01', algorithm: 'LSB-PIXEL', embeddedAt: '2026/08/03 10:18', verified: true },
  { id: 'WM-20260803-002', taskId: 'VT-20260803-001', shotSeq: 5, payload: 'ZJTV|VT-20260803-001|S05|西湖|20260825', digest: 'wm-vt-20260803-001-s05', algorithm: 'LSB-PIXEL', embeddedAt: '2026/08/03 10:19', verified: true },
  { id: 'WM-20260803-003', taskId: 'VT-20260803-002', shotSeq: 2, payload: 'ZJTV|VT-20260803-002|S02|乌镇|20260825', digest: 'wm-vt-20260803-002-s02', algorithm: 'LSB-PIXEL', embeddedAt: '2026/08/03 14:12', verified: true }
]

const seedFixes = (): BugFixRecord[] => [
  { id: 'FIX-001', category: 'audio-sync', title: '修复音画错位', cause: '配音与音乐轨长度不一致，amix 提前截断导致音画不同步', fix: '对配音 apad 补齐、双轨 atrim 到分镜时长并 asetpts 归零后混音', before: '部分镜头声音提前 0.8~1.5s', after: '全部样片音画同步误差 < 0.05s', status: 'verified', owner: '视频合成成员', fixedAt: '2026/09/06' },
  { id: 'FIX-002', category: 'style', title: '修复画风不统一', cause: '各分镜提示词缺少统一风格约束，文生图结果风格漂移', fix: '画风参数锁定：统一风格后缀、色板与尺寸规范', before: '同任务画风相似度 62%', after: '同任务画风相似度 94%', status: 'verified', owner: '视觉智能体成员', fixedAt: '2026/09/07' },
  { id: 'FIX-003', category: 'performance', title: '修复生成耗时过长', cause: '分镜素材串行生成，单任务平均耗时 217s', fix: '场景级并行生成 + 进度合并上报', before: '平均 217s', after: '平均 131s（-40%）', status: 'verified', owner: '后端成员', fixedAt: '2026/09/08' },
  { id: 'FIX-004', category: 'stability', title: '修复素材空文件导致预览黑屏', cause: 'Mock 生成器只创建空文件，前端无法预览', fix: '生成占位 PNG / WAV 真实可预览文件', before: '预览黑屏', after: '全链路可预览', status: 'verified', owner: '阶段五成员', fixedAt: '2026/09/08' }
]

const seedMetrics = (): OptimizationMetric[] => [
  { stage: 'RAG 检索', beforeSeconds: 12, afterSeconds: 9 },
  { stage: '文案分镜', beforeSeconds: 35, afterSeconds: 22 },
  { stage: '画面生成', beforeSeconds: 80, afterSeconds: 42 },
  { stage: '配音配乐', beforeSeconds: 30, afterSeconds: 18 },
  { stage: '视频合成', beforeSeconds: 60, afterSeconds: 40 }
]

export const useComplianceStore = defineStore('compliance', () => {
  const watermarkRecords = ref<WatermarkRecord[]>(seedRecords())
  const auditLogs = ref<AuditLog[]>([
    { id: 'L-2001', action: '创建生成任务 VT-20260803-002', operator: '项目组', createdAt: '2026/08/03 14:05', level: 'info' },
    { id: 'L-2002', action: '素材授权校验：安吉竹海航拍.jpg 待审核', operator: '系统', createdAt: '2026/08/03 10:02', level: 'warning' },
    { id: 'L-2003', action: '隐形溯源水印策略切换为 LSB-PIXEL', operator: '管理员', createdAt: '2026/08/02 11:20', level: 'info' }
  ])
  const bugFixes = ref<BugFixRecord[]>(seedFixes())
  const optimizationMetrics = ref<OptimizationMetric[]>(seedMetrics())
  const lastSafetyResult = ref<SafetyFinding[]>([])
  const safetyChecks = ref(42)

  const verifiedWatermarkCount = computed(() => watermarkRecords.value.filter((r) => r.verified).length)
  const fixedBugCount = computed(() => bugFixes.value.filter((b) => b.status === 'verified').length)
  const averageTimeBefore = computed(() => Math.round(optimizationMetrics.value.reduce((sum, m) => sum + m.beforeSeconds, 0)))
  const averageTimeAfter = computed(() => Math.round(optimizationMetrics.value.reduce((sum, m) => sum + m.afterSeconds, 0)))

  function addLog(action: string, level: AuditLog['level'] = 'info') {
    auditLogs.value.unshift({ id: `L-${Date.now()}`, action, operator: '阶段五演示', createdAt: formatDate(new Date()), level })
  }

  function addWatermarkRecord(record: WatermarkRecord) {
    watermarkRecords.value.unshift(record)
    addLog(`镜头 ${record.shotSeq} 已嵌入隐形溯源水印（${record.algorithm}）`)
  }

  function runSafetyCheck(input: { script: string; voiceover: string; visual: string }, label: string): SafetyFinding[] {
    const findings = [...checkText(input.script), ...checkText(input.voiceover), ...checkVisual(input.visual)]
    safetyChecks.value += 1
    lastSafetyResult.value = findings
    const severity = highestSeverity(findings)
    if (severity === 'high') addLog(`${label} 未通过内容安全检测，已拦截`, 'danger')
    else if (severity) addLog(`${label} 内容安全检测存在 ${severity} 级提示`, 'warning')
    else addLog(`${label} 通过内容安全检测`, 'info')
    return findings
  }

  return {
    watermarkRecords,
    auditLogs,
    bugFixes,
    optimizationMetrics,
    lastSafetyResult,
    safetyChecks,
    verifiedWatermarkCount,
    fixedBugCount,
    averageTimeBefore,
    averageTimeAfter,
    addLog,
    addWatermarkRecord,
    runSafetyCheck
  }
})
