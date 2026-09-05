import { sceneVisuals } from '@/utils/mock'
import type { GenerateTask } from '@/types'

function hexToRgb(hex: string) {
  const num = parseInt(hex.slice(1), 16)
  return { r: (num >> 16) & 255, g: (num >> 8) & 255, b: num & 255 }
}

function drawFrame(ctx: CanvasRenderingContext2D, task: GenerateTask, shotIndex: number, shotProgress: number) {
  const shot = task.shots[shotIndex] ?? task.shots[0]
  const visual = sceneVisuals[shot.sceneKey] ?? sceneVisuals.lake
  const width = 640
  const height = 360
  const top = hexToRgb(visual.sky)
  const bottom = hexToRgb(visual.water)
  const gradient = ctx.createLinearGradient(0, 0, 0, height)
  gradient.addColorStop(0, `rgb(${top.r}, ${top.g}, ${top.b})`)
  gradient.addColorStop(1, `rgb(${bottom.r}, ${bottom.g}, ${bottom.b})`)
  ctx.fillStyle = gradient
  ctx.fillRect(0, 0, width, height)
  ctx.fillStyle = 'rgba(15, 24, 27, 0.38)'
  for (let i = 0; i < 5; i++) {
    const x = (i / 5) * width
    ctx.beginPath()
    ctx.moveTo(x, height * 0.5)
    ctx.lineTo(x + 90, height)
    ctx.lineTo(x + 150, height)
    ctx.lineTo(x + 70, height * 0.5)
    ctx.closePath()
    ctx.fill()
  }
  ctx.fillStyle = 'rgba(15, 24, 27, 0.55)'
  ctx.fillRect(0, height - 74, width, 74)
  ctx.fillStyle = '#ffffff'
  ctx.font = '24px "PingFang SC", "Microsoft YaHei", sans-serif'
  ctx.textAlign = 'center'
  wrapText(ctx, shot.voiceover || shot.script, width / 2, height - 52, width - 80, 32)
  ctx.font = '13px Consolas, monospace'
  ctx.fillStyle = 'rgba(255, 255, 255, 0.78)'
  ctx.fillText(`${task.id} · SH-${String(shot.seq).padStart(2, '0')} · ${task.params.scenic}`, width / 2, height - 18)
  ctx.fillStyle = 'rgba(15, 118, 110, 0.9)'
  ctx.fillRect(0, height - 4, width * shotProgress, 4)
}

function wrapText(ctx: CanvasRenderingContext2D, text: string, x: number, y: number, maxWidth: number, lineHeight: number) {
  if (!text) return
  const lines: string[] = []
  let current = ''
  for (const char of text) {
    if (ctx.measureText(current + char).width > maxWidth) {
      lines.push(current)
      current = char
    } else {
      current += char
    }
  }
  if (current) lines.push(current)
  lines.slice(0, 2).forEach((line, index) => {
    ctx.fillText(line, x, y + index * lineHeight)
  })
}

export async function exportDemoVideo(task: GenerateTask): Promise<Blob> {
  const canvas = document.createElement('canvas')
  canvas.width = 640
  canvas.height = 360
  const ctx = canvas.getContext('2d')
  if (!ctx) throw new Error('无法创建演示视频画布')

  const shots = task.shots.length ? task.shots : [{ seq: 1, script: task.title, voiceover: task.title, sceneKey: 'lake', id: 'demo', visual: task.title, music: '', emotion: '', duration: 5 }]
  const totalSeconds = Math.min(8, Math.max(3, shots.length * 0.7))
  const perShot = totalSeconds / shots.length
  const fps = 12
  const stream = canvas.captureStream(fps)
  const recorder = new MediaRecorder(stream, { mimeType: 'video/webm' })
  const chunks: Blob[] = []
  recorder.ondataavailable = (event) => {
    if (event.data.size) chunks.push(event.data)
  }
  const stopped = new Promise<void>((resolve) => {
    recorder.onstop = () => resolve()
  })
  recorder.start(100)

  const start = performance.now()
  await new Promise<void>((resolve) => {
    const frame = () => {
      const elapsed = (performance.now() - start) / 1000
      if (elapsed >= totalSeconds) {
        resolve()
        return
      }
      const shotIndex = Math.min(shots.length - 1, Math.floor(elapsed / perShot))
      const shotProgress = (elapsed % perShot) / perShot
      drawFrame(ctx, task as GenerateTask, shotIndex, shotProgress)
      requestAnimationFrame(frame)
    }
    requestAnimationFrame(frame)
  })
  recorder.stop()
  await stopped
  stream.getTracks().forEach((track) => track.stop())
  return new Blob(chunks, { type: 'video/webm' })
}

export function downloadBlob(blob: Blob, filename: string) {
  const url = URL.createObjectURL(blob)
  const anchor = document.createElement('a')
  anchor.href = url
  anchor.download = filename
  document.body.appendChild(anchor)
  anchor.click()
  anchor.remove()
  setTimeout(() => URL.revokeObjectURL(url), 4000)
}
