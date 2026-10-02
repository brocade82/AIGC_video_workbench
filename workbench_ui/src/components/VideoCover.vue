<script setup lang="ts">
import { ref, watch } from 'vue'
import SceneThumb from '@/components/SceneThumb.vue'

const props = withDefaults(defineProps<{
  imageUrl?: string
  videoUrl?: string
  sceneKey: string
  aspectRatio?: '16:9' | '9:16' | '1:1'
}>(), { imageUrl: '', videoUrl: '', aspectRatio: '16:9' })

const imageFailed = ref(false)
const videoFailed = ref(false)
const frameReady = ref(false)
watch(() => props.imageUrl, () => { imageFailed.value = false })
watch(() => props.videoUrl, () => { videoFailed.value = false; frameReady.value = false })

function seekFirstFrame(event: Event) {
  const video = event.currentTarget as HTMLVideoElement
  if (Number.isFinite(video.duration) && video.duration > 0) video.currentTime = Math.min(0.1, video.duration / 2)
}
</script>

<template>
  <div class="video-cover-media" aria-hidden="true">
    <img v-if="imageUrl && !imageFailed" :key="imageUrl" :src="imageUrl" alt="" loading="lazy" decoding="async" @error="imageFailed = true" />
    <template v-else-if="videoUrl && !videoFailed">
      <video :key="videoUrl" :src="videoUrl" muted playsinline preload="metadata" tabindex="-1"
        @loadedmetadata="seekFirstFrame" @loadeddata="frameReady = true" @seeked="frameReady = true" @error="videoFailed = true" />
      <span v-if="!frameReady" class="cover-loading">正在加载视频封面…</span>
    </template>
    <template v-else>
      <SceneThumb :scene-key="sceneKey" :aspect-ratio="aspectRatio" />
      <span class="cover-fallback">示意封面</span>
    </template>
  </div>
</template>

<style scoped>
.video-cover-media { width: 100%; height: 100%; background: #172126; }
.video-cover-media img, .video-cover-media video, .video-cover-media :deep(.scene-thumb) { display: block; width: 100%; height: 100%; object-fit: contain; border-radius: 0; pointer-events: none; }
.cover-loading { position: absolute; inset: 0; display: grid; place-items: center; background: #172126; color: #a8b6be; font-size: 12px; }
.cover-fallback { position: absolute; left: 12px; bottom: 12px; padding: 3px 6px; border-radius: 4px; font-size: 11px; color: #fff; background: rgba(15,24,27,.66); }
</style>
