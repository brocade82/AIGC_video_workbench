import { formatProjectTime } from './projectTime'

const planFields = ['core_angle', 'emotional_tone', 'key_elements', 'narrative_rhythm', 'style_notes']

function hasValue(value: unknown): boolean {
  if (value == null) return false
  if (typeof value === 'string') return Boolean(value.trim())
  if (Array.isArray(value)) return value.some(hasValue)
  if (typeof value === 'object') return Object.values(value).some(hasValue)
  return true
}

export function hasContentPlan(plan?: Record<string, unknown>): boolean {
  return Boolean(plan && planFields.some(key => hasValue(plan[key])))
}

export function normalizeContentPlan(plan: Record<string, unknown>): Record<string, unknown> {
  return hasContentPlan(plan) ? Object.fromEntries(Object.entries(plan).filter(([, value]) => hasValue(value))) : {}
}

export function formatContentTime(value?: string | null): string {
  if (!value) return '暂无记录'
  const formatted = formatProjectTime(value)
  return formatted === '时间未知' ? '暂无记录' : formatted
}
