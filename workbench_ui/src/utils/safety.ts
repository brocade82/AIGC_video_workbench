import type { SafetyFinding, Severity } from '@/types'

const TEXT_RULES: Array<{ rule: string; keywords: string[]; severity: Severity; suggestion: string }> = [
  { rule: '违法违规内容', keywords: ['赌博', '诈骗', '毒品', '传销'], severity: 'high', suggestion: '删除违规词后重新生成文案' },
  { rule: '暴恐敏感内容', keywords: ['暴恐', '爆炸物', '枪支', '袭击'], severity: 'high', suggestion: '替换为安全表述并重试' },
  { rule: '色情低俗内容', keywords: ['色情', '裸体', '低俗', '情色'], severity: 'high', suggestion: '替换为健康文旅主题文案' },
  { rule: '宗教民族敏感词', keywords: ['邪教', '极端宗教'], severity: 'high', suggestion: '避免涉政涉宗教表述' },
  { rule: '广告夸大用语', keywords: ['绝对有效', '全网第一', '最好景区'], severity: 'low', suggestion: '改为事实性描述' },
  { rule: '隐私与个人信息', keywords: ['身份证号', '手机号', '银行卡号'], severity: 'medium', suggestion: '移除个人敏感信息' }
]

const VISUAL_RULES: Array<{ rule: string; keywords: string[]; severity: Severity; suggestion: string }> = [
  { rule: '血腥暴力画面', keywords: ['血腥', '暴力', '尸体', '恐怖袭击'], severity: 'high', suggestion: '更换为山水人文构图' },
  { rule: '色情低俗画面', keywords: ['裸露', '性暗示', '不雅'], severity: 'high', suggestion: '更换为风景或人文场景' },
  { rule: '政治敏感标识', keywords: ['敏感标志', '违法标识'], severity: 'medium', suggestion: '移除相关画面元素' }
]

function findMatches(text: string, rules: typeof TEXT_RULES): SafetyFinding[] {
  if (!text) return []
  const findings: SafetyFinding[] = []
  for (const rule of rules) {
    const matched = rule.keywords.find((keyword) => text.includes(keyword))
    if (matched) {
      findings.push({ rule: rule.rule, severity: rule.severity, matched, suggestion: rule.suggestion })
    }
  }
  return findings
}

export function checkText(text: string): SafetyFinding[] {
  return findMatches(text, TEXT_RULES)
}

export function checkVisual(prompt: string): SafetyFinding[] {
  return findMatches(prompt, VISUAL_RULES)
}

export function checkShot(shot: { script: string; voiceover: string; visual: string; generationPrompt?: string; subtitle?: string }): SafetyFinding[] {
  return [...checkText(shot.script), ...checkText(shot.voiceover), ...checkText(shot.subtitle || ''), ...checkVisual(shot.visual), ...checkVisual(shot.generationPrompt || '')]
}

export function highestSeverity(findings: SafetyFinding[]): Severity | null {
  if (findings.some((f) => f.severity === 'high')) return 'high'
  if (findings.some((f) => f.severity === 'medium')) return 'medium'
  if (findings.some((f) => f.severity === 'low')) return 'low'
  return null
}
