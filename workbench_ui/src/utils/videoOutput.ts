import type { GenerateParams } from '@/types'

export function outputSize(params?: Partial<GenerateParams> | null) {
  const short = params?.outputResolution === '2K' ? 1440 : params?.outputResolution === '1080P' ? 1080 : params?.outputResolution === '480P' ? 480 : 720
  const long = params?.outputResolution === '2K' ? 2560 : params?.outputResolution === '1080P' ? 1920 : params?.outputResolution === '480P' ? 854 : 1280
  const ratio = params?.aspectRatio || '16:9'
  return { width: ratio === '16:9' ? long : short, height: ratio === '9:16' ? long : short }
}

export function outputStyle(params?: Partial<GenerateParams> | null) {
  const size = outputSize(params)
  return { '--project-aspect-ratio': `${size.width} / ${size.height}`, '--project-preview-width': `${480 * size.width / size.height}px` }
}

export function outputLabel(params?: Partial<GenerateParams> | null) {
  const size = outputSize(params)
  return `${params?.aspectRatio || '16:9'} · ${size.width}×${size.height} · ${params?.fitMode === 'contain' ? '完整保留并补边' : '裁切铺满'}`
}
