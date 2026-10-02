import type { GenerateTask } from '@/types'

export type TimeSortOrder = 'asc' | 'desc'

function timestamp(value?: string) {
  if (!value) return Number.NaN
  // 后端无时区的 LocalDateTime 按项目配置的北京时间解释。
  const normalized = value.trim().replace(/\//g, '-').replace(' ', 'T')
  const zoned = /(?:Z|[+-]\d{2}:?\d{2})$/i.test(normalized) ? normalized : `${normalized}+08:00`
  return Date.parse(zoned)
}

export function sortByCreationTime<T extends Pick<GenerateTask, 'id' | 'createdAt' | 'projectId'>>(items: readonly T[], order: TimeSortOrder) {
  const direction = order === 'asc' ? 1 : -1
  return [...items].sort((a, b) => {
    const aTime = timestamp(a.createdAt)
    const bTime = timestamp(b.createdAt)
    const aValid = Number.isFinite(aTime)
    const bValid = Number.isFinite(bTime)
    if (aValid !== bValid) return aValid ? -1 : 1
    if (aValid && aTime !== bTime) return (aTime - bTime) * direction
    return (a.id.localeCompare(b.id, undefined, { numeric: true })) * direction
  })
}

const formatter = new Intl.DateTimeFormat('zh-CN', {
  timeZone: 'Asia/Shanghai', year: 'numeric', month: '2-digit', day: '2-digit',
  hour: '2-digit', minute: '2-digit', hourCycle: 'h23'
})

export function formatProjectTime(value?: string) {
  const time = timestamp(value)
  if (!Number.isFinite(time)) return '时间未知'
  const parts = Object.fromEntries(formatter.formatToParts(time).map(part => [part.type, part.value]))
  return `${parts.year}-${parts.month}-${parts.day} ${parts.hour}:${parts.minute}`
}
