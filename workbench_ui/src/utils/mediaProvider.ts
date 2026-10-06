import type { MediaProviderOption } from '@/types'

export function providerStatusLabel(option: MediaProviderOption): string {
  if (option.status === 'pending') return '待接入'
  return option.available ? '可用' : '未配置'
}

export function providerOptionLabel(option: MediaProviderOption): string {
  return option.available ? option.label : `${option.label}（${providerStatusLabel(option)}）`
}
