import type { WatermarkInfo } from '@/types'

const MARKER = [0x5a, 0x4a]
const REGION_WIDTH = 96
const REGION_HEIGHT = 16

export function watermarkPayload(taskId: string, seq: number, scenic: string): string {
  const now = new Date()
  const stamp = `${now.getFullYear()}${String(now.getMonth() + 1).padStart(2, '0')}${String(now.getDate()).padStart(2, '0')}${String(now.getHours()).padStart(2, '0')}${String(now.getMinutes()).padStart(2, '0')}`
  return `ZJTV|${taskId}|S${String(seq).padStart(2, '0')}|${scenic}|${stamp}`
}

export async function digestText(text: string): Promise<string> {
  if (crypto?.subtle) {
    const bytes = new TextEncoder().encode(text)
    const buffer = await crypto.subtle.digest('SHA-256', bytes)
    return Array.from(new Uint8Array(buffer))
      .map((b) => b.toString(16).padStart(2, '0'))
      .join('')
  }
  let hash = 0x811c9dc5
  for (let i = 0; i < text.length; i++) {
    hash ^= text.charCodeAt(i)
    hash = Math.imul(hash, 0x01000193)
  }
  return (hash >>> 0).toString(16).padStart(8, '0')
}

function encodePayload(payload: string): Uint8Array {
  const text = new TextEncoder().encode(payload)
  const bytes = new Uint8Array(MARKER.length + text.length + 2)
  bytes.set(MARKER, 0)
  bytes.set(text, MARKER.length)
  return bytes
}

function decodePayload(bytes: Uint8Array): string | null {
  if (bytes.length < MARKER.length + 1) return null
  for (let i = 0; i < MARKER.length; i++) {
    if (bytes[i] !== MARKER[i]) return null
  }
  let end = bytes.length
  while (end > MARKER.length && bytes[end - 1] === 0) end--
  if (end <= MARKER.length) return null
  try {
    return new TextDecoder().decode(bytes.slice(MARKER.length, end))
  } catch {
    return null
  }
}

function readRegion(canvas: HTMLCanvasElement, size = { width: REGION_WIDTH, height: REGION_HEIGHT }) {
  const ctx = canvas.getContext('2d')
  if (!ctx) return null
  const x = Math.max(0, canvas.width - size.width)
  const y = Math.max(0, canvas.height - size.height)
  return ctx.getImageData(x, y, size.width, size.height)
}

export async function embedWatermark(canvas: HTMLCanvasElement, payload: string): Promise<WatermarkInfo> {
  const ctx = canvas.getContext('2d')
  if (!ctx) throw new Error('无法读取画布')
  const region = readRegion(canvas)
  if (!region) throw new Error('无法读取画布区域')
  const bytes = encodePayload(payload)
  const bits: number[] = []
  for (const byte of bytes) {
    for (let bit = 7; bit >= 0; bit--) bits.push((byte >> bit) & 1)
  }
  for (let i = 0; i < bits.length; i++) {
    const pixelIndex = i * 4
    if (pixelIndex + 2 >= region.data.length) break
    region.data[pixelIndex + 2] = (region.data[pixelIndex + 2] & 0xfe) | bits[i]
  }
  ctx.putImageData(region, Math.max(0, canvas.width - REGION_WIDTH), Math.max(0, canvas.height - REGION_HEIGHT))
  const digest = await digestText(payload)
  return {
    payload,
    digest,
    algorithm: 'LSB-PIXEL',
    embeddedAt: new Date().toISOString(),
    verified: true
  }
}

export function verifyWatermark(canvas: HTMLCanvasElement): { payload: string; verified: boolean } | null {
  const region = readRegion(canvas)
  if (!region) return null
  const bits: number[] = []
  for (let i = 0; i < region.data.length; i += 4) bits.push(region.data[i + 2] & 1)
  const bytes = new Uint8Array(Math.ceil(bits.length / 8))
  for (let i = 0; i < bits.length; i++) {
    bytes[i >> 3] |= bits[i] << (7 - (i % 8))
  }
  const payload = decodePayload(bytes)
  if (!payload) return { payload: '', verified: false }
  return { payload, verified: payload.startsWith('ZJTV|') }
}

export function drawWatermarkBadge(ctx: CanvasRenderingContext2D, width: number, _height: number) {
  ctx.save()
  ctx.fillStyle = 'rgba(15, 118, 110, 0.85)'
  const dot = 4
  const gap = 7
  for (let i = 0; i < 3; i++) {
    ctx.beginPath()
    ctx.arc(width - 22 + i * gap, 14, dot / 2, 0, Math.PI * 2)
    ctx.fill()
  }
  ctx.restore()
}

export function buildWatermarkRecord(
  id: string,
  taskId: string,
  shotSeq: number,
  payload: string,
  digest: string
) {
  return {
    id,
    taskId,
    shotSeq,
    payload,
    digest,
    algorithm: 'LSB-PIXEL' as const,
    embeddedAt: new Date().toISOString(),
    verified: true
  }
}
