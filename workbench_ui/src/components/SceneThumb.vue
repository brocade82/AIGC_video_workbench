<script setup lang="ts">
import { onMounted, ref, watch } from 'vue'
import { sceneVisuals } from '@/utils/mock'
import { drawWatermarkBadge, embedWatermark } from '@/utils/watermark'

const props = withDefaults(defineProps<{ sceneKey: string; label?: string; payload?: string; showBadge?: boolean; aspectRatio?: '16:9' | '9:16' | '1:1' }>(), {
  label: '',
  payload: '',
  showBadge: false,
  aspectRatio: '16:9'
})
const canvasRef = ref<HTMLCanvasElement | null>(null)

function seededRandom(key: string) {
  let state = 7
  for (const char of key) state = (state * 31 + char.charCodeAt(0)) % 997
  return () => {
    state = (state * 31 + 17) % 997
    return state / 997
  }
}

function sky(ctx: CanvasRenderingContext2D, color: string, w: number, h: number) {
  const gradient = ctx.createLinearGradient(0, 0, 0, h)
  gradient.addColorStop(0, '#fdf6e8')
  gradient.addColorStop(0.45, color)
  gradient.addColorStop(1, color)
  ctx.fillStyle = gradient
  ctx.fillRect(0, 0, w, h)
}

function sun(ctx: CanvasRenderingContext2D, color: string, w: number, h: number) {
  ctx.save()
  ctx.globalAlpha = 0.9
  ctx.fillStyle = color
  ctx.beginPath()
  ctx.arc(w * 0.76, h * 0.2, w * 0.055, 0, Math.PI * 2)
  ctx.fill()
  ctx.restore()
}

function mountainLayer(ctx: CanvasRenderingContext2D, color: string, w: number, h: number, baseY: number, seed: () => number) {
  ctx.fillStyle = color
  ctx.beginPath()
  ctx.moveTo(0, h)
  ctx.lineTo(0, baseY)
  const steps = 8
  for (let i = 0; i <= steps; i++) {
    const x = (w / steps) * i
    const y = baseY - (30 + seed() * 120)
    ctx.lineTo(x, y)
  }
  ctx.lineTo(w, h)
  ctx.closePath()
  ctx.fill()
}

function water(ctx: CanvasRenderingContext2D, color: string, w: number, h: number, topRatio: number, seed: () => number) {
  const top = h * topRatio
  ctx.fillStyle = color
  ctx.fillRect(0, top, w, h - top)
  ctx.save()
  ctx.globalAlpha = 0.22
  ctx.strokeStyle = '#ffffff'
  ctx.lineWidth = 2
  for (let i = 0; i < 7; i++) {
    const y = top + 16 + i * 22
    ctx.beginPath()
    ctx.moveTo(20 + seed() * 60, y)
    ctx.lineTo(w - 20 - seed() * 60, y + 5)
    ctx.stroke()
  }
  ctx.restore()
}

function drawLake(ctx: CanvasRenderingContext2D, v: (typeof sceneVisuals)['lake'], w: number, h: number) {
  const rnd = seededRandom('lake')
  mountainLayer(ctx, shade(v.land, -0.18), w, h, h * 0.52, rnd)
  mountainLayer(ctx, v.land, w, h, h * 0.58, rnd)
  water(ctx, v.water, w, h, 0.62, rnd)
  ctx.fillStyle = shade(v.land, -0.35)
  ctx.beginPath()
  ctx.ellipse(w * 0.72, h * 0.66, w * 0.035, h * 0.012, -0.2, 0, Math.PI * 2)
  ctx.fill()
}

function drawWatertown(ctx: CanvasRenderingContext2D, v: (typeof sceneVisuals)['watertown'], w: number, h: number) {
  const rnd = seededRandom('watertown')
  water(ctx, v.water, w, h, 0.58, rnd)
  const baseY = h * 0.58
  for (let i = 0; i < 9; i++) {
    const bw = w / 11
    const bx = i * bw + bw * 0.25
    const bh = 40 + rnd() * 70
    ctx.fillStyle = v.land
    ctx.fillRect(bx, baseY - bh, bw * 0.7, bh)
    ctx.fillStyle = shade(v.land, -0.42)
    ctx.beginPath()
    ctx.moveTo(bx - 4, baseY - bh)
    ctx.lineTo(bx + bw * 0.35, baseY - bh - 22)
    ctx.lineTo(bx + bw * 0.74, baseY - bh)
    ctx.closePath()
    ctx.fill()
    ctx.fillStyle = 'rgba(70, 60, 45, 0.5)'
    ctx.fillRect(bx + bw * 0.28, baseY - bh * 0.55, bw * 0.14, bh * 0.55)
  }
  ctx.strokeStyle = '#7a5c3f'
  ctx.lineWidth = 5
  ctx.beginPath()
  ctx.moveTo(0, h * 0.82)
  ctx.quadraticCurveTo(w * 0.5, h * 0.52, w, h * 0.82)
  ctx.stroke()
}

function drawMountain(ctx: CanvasRenderingContext2D, v: (typeof sceneVisuals)['mountain'], w: number, h: number) {
  const rnd = seededRandom('mountain')
  mountainLayer(ctx, shade(v.land, -0.3), w, h, h * 0.45, rnd)
  mountainLayer(ctx, shade(v.land, -0.12), w, h, h * 0.55, rnd)
  mountainLayer(ctx, v.land, w, h, h * 0.68, rnd)
  ctx.save()
  ctx.globalAlpha = 0.35
  ctx.fillStyle = '#ffffff'
  ctx.fillRect(0, h * 0.52, w, 16)
  ctx.fillRect(0, h * 0.64, w, 10)
  ctx.restore()
  water(ctx, v.water, w, h, 0.74, rnd)
}

function drawBamboo(ctx: CanvasRenderingContext2D, v: (typeof sceneVisuals)['bamboo'], w: number, h: number) {
  const rnd = seededRandom('bamboo')
  mountainLayer(ctx, v.land, w, h, h * 0.56, rnd)
  mountainLayer(ctx, shade(v.land, 0.1), w, h, h * 0.68, rnd)
  ctx.strokeStyle = '#3f6b4c'
  ctx.lineWidth = 7
  for (let i = 0; i < 12; i++) {
    const x = 20 + i * (w / 12)
    ctx.beginPath()
    ctx.moveTo(x, h * 0.95)
    ctx.lineTo(x - 8, h * 0.58)
    ctx.stroke()
    ctx.strokeStyle = '#52805e'
    ctx.beginPath()
    ctx.moveTo(x, h * 0.78)
    ctx.lineTo(x - 26, h * 0.7)
    ctx.lineTo(x - 12, h * 0.66)
    ctx.stroke()
    ctx.strokeStyle = '#3f6b4c'
  }
  water(ctx, v.water, w, h, 0.88, rnd)
}

function drawRuins(ctx: CanvasRenderingContext2D, v: (typeof sceneVisuals)['ruins'], w: number, h: number) {
  const rnd = seededRandom('ruins')
  mountainLayer(ctx, shade(v.land, -0.15), w, h, h * 0.6, rnd)
  ctx.fillStyle = v.land
  ctx.fillRect(0, h * 0.62, w, h * 0.38)
  ctx.fillStyle = '#c9b691'
  for (let i = 0; i < 4; i++) {
    const x = w * (0.25 + i * 0.16)
    ctx.fillRect(x, h * 0.44, 18, h * 0.2)
    ctx.fillRect(x - 6, h * 0.42, 30, 14)
  }
  water(ctx, v.water, w, h, 0.8, rnd)
}

function drawIsland(ctx: CanvasRenderingContext2D, v: (typeof sceneVisuals)['island'], w: number, h: number) {
  const rnd = seededRandom('island')
  water(ctx, v.water, w, h, 0.56, rnd)
  ctx.fillStyle = v.land
  ctx.beginPath()
  ctx.moveTo(w * 0.3, h * 0.95)
  ctx.quadraticCurveTo(w * 0.45, h * 0.34, w * 0.6, h * 0.3)
  ctx.quadraticCurveTo(w * 0.78, h * 0.32, w * 0.8, h * 0.95)
  ctx.closePath()
  ctx.fill()
  ctx.fillStyle = '#8a4a38'
  ctx.fillRect(w * 0.51, h * 0.34, 16, 34)
  ctx.beginPath()
  ctx.moveTo(w * 0.47, h * 0.36)
  ctx.lineTo(w * 0.59, h * 0.3)
  ctx.lineTo(w * 0.71, h * 0.36)
  ctx.closePath()
  ctx.fill()
}

function drawStudio(ctx: CanvasRenderingContext2D, v: (typeof sceneVisuals)['studio'], w: number, h: number) {
  const rnd = seededRandom('studio')
  water(ctx, v.water, w, h, 0.7, rnd)
  ctx.fillStyle = '#8a4a38'
  for (let i = 0; i < 5; i++) {
    const bw = w / 6
    const bx = i * bw
    const bh = 110 + rnd() * 40
    ctx.fillRect(bx + 8, h * 0.7 - bh, bw * 0.7, bh)
    ctx.fillStyle = '#6e3628'
    ctx.beginPath()
    ctx.moveTo(bx, h * 0.7 - bh)
    ctx.lineTo(bx + bw * 0.35, h * 0.7 - bh - 34)
    ctx.lineTo(bx + bw * 0.78, h * 0.7 - bh)
    ctx.closePath()
    ctx.fill()
    ctx.fillStyle = '#f2e6d2'
    ctx.fillRect(bx + bw * 0.32, h * 0.7 - 22, bw * 0.2, 22)
    ctx.fillStyle = '#8a4a38'
  }
}

function drawRiver(ctx: CanvasRenderingContext2D, v: (typeof sceneVisuals)['river'], w: number, h: number) {
  const rnd = seededRandom('river')
  mountainLayer(ctx, shade(v.land, -0.2), w, h, h * 0.5, rnd)
  mountainLayer(ctx, v.land, w, h, h * 0.62, rnd)
  water(ctx, v.water, w, h, 0.68, rnd)
  ctx.fillStyle = '#4c4a45'
  ctx.beginPath()
  ctx.moveTo(w * 0.18, h * 0.72)
  ctx.lineTo(w * 0.3, h * 0.72)
  ctx.lineTo(w * 0.25, h * 0.79)
  ctx.lineTo(w * 0.13, h * 0.79)
  ctx.closePath()
  ctx.fill()
}

function drawWetland(ctx: CanvasRenderingContext2D, v: (typeof sceneVisuals)['wetland'], w: number, h: number) {
  const rnd = seededRandom('wetland')
  mountainLayer(ctx, shade(v.land, -0.1), w, h, h * 0.52, rnd)
  water(ctx, v.water, w, h, 0.6, rnd)
  ctx.strokeStyle = '#4f6f52'
  ctx.lineWidth = 3
  for (let i = 0; i < 10; i++) {
    const x = 30 + i * (w / 11)
    ctx.beginPath()
    ctx.moveTo(x, h * 0.92)
    ctx.lineTo(x + 4, h * 0.68)
    ctx.stroke()
    ctx.beginPath()
    ctx.moveTo(x + 4, h * 0.72)
    ctx.quadraticCurveTo(x + 14, h * 0.7, x + 20, h * 0.76)
    ctx.stroke()
  }
  ctx.strokeStyle = '#ffffff'
  ctx.lineWidth = 2
  for (let i = 0; i < 3; i++) {
    const x = w * (0.28 + i * 0.2)
    const y = h * 0.44
    ctx.beginPath()
    ctx.moveTo(x - 10, y + 6)
    ctx.lineTo(x, y)
    ctx.lineTo(x + 10, y + 6)
    ctx.stroke()
  }
}

function shade(hex: string, amount: number) {
  const num = parseInt(hex.slice(1), 16)
  const shift = (v: number) => Math.min(255, Math.max(0, Math.round(v + 255 * amount)))
  const r = shift(num >> 16)
  const g = shift((num >> 8) & 255)
  const b = shift(num & 255)
  return `rgb(${r}, ${g}, ${b})`
}

async function draw() {
  const canvas = canvasRef.value
  if (!canvas) return
  canvas.width = props.aspectRatio === '9:16' ? 360 : 640
  canvas.height = props.aspectRatio === '16:9' ? 360 : 640
  const ctx = canvas.getContext('2d')
  if (!ctx) return
  const visual = sceneVisuals[props.sceneKey] ?? sceneVisuals.lake
  const w = canvas.width
  const h = canvas.height
  ctx.clearRect(0, 0, w, h)
  sky(ctx, visual.sky, w, h)
  sun(ctx, visual.sun, w, h)
  switch (visual.kind) {
    case 'lake':
      drawLake(ctx, visual, w, h)
      break
    case 'watertown':
      drawWatertown(ctx, visual, w, h)
      break
    case 'mountain':
      drawMountain(ctx, visual, w, h)
      break
    case 'bamboo':
      drawBamboo(ctx, visual, w, h)
      break
    case 'ruins':
      drawRuins(ctx, visual, w, h)
      break
    case 'island':
      drawIsland(ctx, visual, w, h)
      break
    case 'studio':
      drawStudio(ctx, visual, w, h)
      break
    case 'river':
      drawRiver(ctx, visual, w, h)
      break
    case 'wetland':
      drawWetland(ctx, visual, w, h)
      break
  }
  if (props.payload) {
    await embedWatermark(canvas, props.payload)
  }
  if (props.showBadge) {
    drawWatermarkBadge(ctx, w, h)
  }
  if (props.label) {
    ctx.save()
    ctx.fillStyle = 'rgba(15, 24, 27, 0.62)'
    ctx.roundRect(12, h - 44, 152, 30, 8)
    ctx.fill()
    ctx.fillStyle = '#ffffff'
    ctx.font = '15px "PingFang SC", sans-serif'
    ctx.fillText(props.label, 24, h - 24)
    ctx.restore()
  }
}

onMounted(draw)
watch(() => [props.sceneKey, props.payload, props.showBadge, props.aspectRatio, props.label], draw)
</script>

<template>
  <canvas ref="canvasRef" width="640" height="360" class="scene-thumb" />
</template>

<style scoped>
.scene-thumb {
  display: block;
  width: 100%;
  height: 100%;
  object-fit: cover;
  background: var(--line);
  border-radius: 6px;
}
</style>
