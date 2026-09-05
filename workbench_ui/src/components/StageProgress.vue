<script setup lang="ts">
import { computed } from 'vue'
import { Document, Microphone, Picture, Search, VideoCamera } from '@element-plus/icons-vue'
import type { TaskStage, TaskStatus } from '@/types'

const props = defineProps<{ stage: TaskStage; status: TaskStatus; progress: number }>()

const steps = [
  { key: 'rag', label: '素材检索', icon: Search },
  { key: 'script', label: '文案分镜', icon: Document },
  { key: 'image', label: '画面生成', icon: Picture },
  { key: 'audio', label: '配音配乐', icon: Microphone },
  { key: 'compose', label: '视频合成', icon: VideoCamera }
]

const currentIndex = computed(() => Math.max(0, steps.findIndex((s) => s.key === props.stage)))

function stateOf(index: number) {
  if (props.status === 'completed') return 'done'
  if (index < currentIndex.value) return 'done'
  if (index === currentIndex.value && props.status === 'running') return 'active'
  return 'todo'
}
</script>

<template>
  <div class="stage-progress">
    <div v-for="(step, index) in steps" :key="step.key" class="stage-item" :class="stateOf(index)">
      <div class="stage-icon">
        <el-icon><component :is="step.icon" /></el-icon>
      </div>
      <span class="stage-label">{{ step.label }}</span>
      <span v-if="index < steps.length - 1" class="stage-line" />
    </div>
    <div class="progress-note">总进度 {{ progress }}%</div>
  </div>
</template>

<style scoped>
.stage-progress {
  display: flex;
  align-items: flex-start;
  position: relative;
  padding-top: 4px;
}

.stage-item {
  display: flex;
  flex-direction: column;
  align-items: center;
  width: 112px;
  position: relative;
  gap: 6px;
}

.stage-icon {
  width: 34px;
  height: 34px;
  border-radius: 50%;
  display: flex;
  align-items: center;
  justify-content: center;
  background: #eef2f3;
  color: var(--muted);
  border: 1px solid var(--line);
}

.stage-label {
  font-size: 12px;
  color: var(--muted);
  white-space: nowrap;
}

.stage-item.done .stage-icon {
  background: var(--primary-soft);
  color: var(--primary);
  border-color: var(--primary);
}

.stage-item.done .stage-label {
  color: var(--primary);
}

.stage-item.active .stage-icon {
  background: var(--primary);
  color: #fff;
  border-color: var(--primary);
  box-shadow: 0 0 0 4px rgba(15, 118, 110, 0.14);
}

.stage-item.active .stage-label {
  color: var(--text);
  font-weight: 600;
}

.stage-line {
  position: absolute;
  top: 17px;
  left: calc(50% + 22px);
  width: calc(100% - 44px);
  height: 2px;
  background: var(--line);
}

.stage-item.done .stage-line {
  background: var(--primary);
}

.progress-note {
  margin-left: auto;
  align-self: center;
  font-size: 12px;
  color: var(--muted);
}

@media (max-width: 860px) {
  .stage-progress {
    overflow-x: auto;
  }
  .progress-note {
    display: none;
  }
}
</style>
