export const durationChoices = Array.from({ length: 12 }, (_, i) => (i + 1) * 15)

export function durationLabel(seconds: number) {
  return seconds === 180 ? '3min' : `${seconds}s`
}

export function durationSeconds(label?: string | null) {
  const match = label?.trim().match(/^(\d+)(s|min)$/)
  if (!match) return 30
  return Number(match[1]) * (match[2] === 'min' ? 60 : 1)
}
