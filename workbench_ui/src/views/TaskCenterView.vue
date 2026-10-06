<script setup lang="ts">
import { computed, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { CircleCheck, CircleClose, Film, List, VideoPlay } from '@element-plus/icons-vue'
import { useTaskStore } from '@/stores/tasks'
import StatusTag from '@/components/StatusTag.vue'
import StatCard from '@/components/StatCard.vue'
import { formatProjectTime, sortByCreationTime, type TimeSortOrder } from '@/utils/projectTime'
import type { GenerateTask } from '@/types'

const router = useRouter()
const taskStore = useTaskStore()
const keyword = ref('')
const statusFilter = ref('')
const timeOrder = ref<TimeSortOrder>('desc')

const filteredTasks = computed(() => {
  return sortByCreationTime(taskStore.tasks.filter((task) => {
    const matchKeyword = !keyword.value.trim() || task.title.includes(keyword.value.trim())
    const matchStatus = !statusFilter.value || task.status === statusFilter.value
    return matchKeyword && matchStatus
  }), timeOrder.value)
})

function progressStatus(task: GenerateTask): 'success' | 'warning' | 'exception' | undefined {
  if (task.error || task.status === 'failed') return 'exception'
  if (task.progress >= 100) return 'success'
  if (task.progress > 0) return 'warning'
  return undefined
}

function sceneProgress(task: GenerateTask) {
  const total = task.totalScenes || task.shots.length
  if (!total || !task.scenePhase) return ''
  const phases: Record<string, string> = {
    IMAGE: '准备图片', VOICE: '准备配音', VIDEO: '生成视频', SCENE_READY: '素材就绪',
    VALIDATE: '检查素材', RENDER: '合成分镜'
  }
  if (task.currentScene) {
    return `第 ${task.currentScene} / ${total} 个分镜 · ${task.error ? '处理失败' : phases[task.scenePhase] || '处理中'}`
  }
  if (task.error) return `共 ${total} 个分镜 · 任务失败`
  if (task.scenePhase === 'COMPLETE') return `${total} 个分镜 · 成片已完成`
  if (task.scenePhase === 'COMPOSE') return `${total} 个分镜 · 拼接与转场`
  if (task.scenePhase === 'MUSIC') return `${total} 个分镜 · 准备背景音乐`
  if (task.scenePhase === 'TIMING') return `${total} 个分镜 · 配音时长协调`
  if (task.scenePhase === 'VALIDATE') return `${total} 个分镜 · 验证成片`
  return `共 ${total} 个分镜 · 等待处理`
}

function goDetail(id: string) {
  router.push(`/storyboard/${id}`)
}

function retry(id: string) {
  taskStore.retryTask(id)
  ElMessage.success('已重新排队')
}

async function removeTask(id: string) {
  try {
    await ElMessageBox.confirm('删除后任务数据不可恢复，确认删除？', '删除任务', { type: 'warning' })
    await taskStore.removeTask(id)
    ElMessage.success('已删除')
  } catch (error) {
    if (error !== 'cancel' && error !== 'close') ElMessage.error('删除失败，项目仍保留，请重试')
  }
}

function render(id: string) {
  taskStore.renderVideoForTask(id)
  ElMessage.success('已提交素材生成与成片任务')
}
</script>

<template>
  <div class="page">
    <div class="stat-row">
      <StatCard label="全部任务" :value="taskStore.tasks.length" tone="primary" :icon="List" />
      <StatCard label="生成中" :value="taskStore.runningCount" tone="accent" :icon="VideoPlay" />
      <StatCard label="已完成" :value="taskStore.completedCount" tone="neutral" :icon="CircleCheck" />
      <StatCard label="失败任务" :value="taskStore.failedCount" tone="danger" :icon="CircleClose" />
    </div>

    <section class="band">
      <div class="band-title">
        <div>
          <h2>任务列表</h2>
          <p class="sub">跟踪生成进度，可进入分镜工作台继续编辑</p>
        </div>
        <el-button type="primary" :icon="VideoPlay" @click="router.push('/generate')">新建任务</el-button>
      </div>
      <div class="toolbar">
        <el-input v-model="keyword" placeholder="搜索任务名称" clearable class="search-input" />
        <el-select v-model="statusFilter" placeholder="全部状态" clearable class="status-select">
          <el-option label="等待中" value="pending" />
          <el-option label="生成中" value="running" />
          <el-option label="已完成" value="completed" />
          <el-option label="失败" value="failed" />
        </el-select>
        <el-select v-model="timeOrder" class="time-sort-select" aria-label="任务创建时间排序">
          <el-option label="创建时间倒序 · 最新在前" value="desc" />
          <el-option label="创建时间升序 · 最早在前" value="asc" />
        </el-select>
        <span class="list-count muted">共 {{ filteredTasks.length }} 个任务</span>
      </div>
      <el-table :data="filteredTasks" class="task-table">
        <el-table-column label="任务" min-width="220">
          <template #default="{ row, $index }">
            <div class="task-title">{{ row.title }}</div>
            <div class="mono muted">第 {{ $index + 1 }} 个项目</div>
          </template>
        </el-table-column>
        <el-table-column label="场景" min-width="130">
          <template #default="{ row }">{{ row.params.city }} · {{ row.params.scenic }}</template>
        </el-table-column>
        <el-table-column label="状态" width="110">
          <template #default="{ row }">
            <StatusTag :status="row.status" />
          </template>
        </el-table-column>
        <el-table-column label="生成进度" min-width="250">
          <template #default="{ row }">
            <div class="progress-track">
              <el-progress :percentage="row.progress" :status="progressStatus(row)" :stroke-width="8" :show-text="false" />
              <span class="progress-percent">{{ row.progress }}%</span>
            </div>
            <div v-if="sceneProgress(row)" class="scene-progress" :class="{ 'is-failed': row.error || row.status === 'failed' }">{{ sceneProgress(row) }}</div>
            <div class="muted stage-text">{{ row.stageLabel }}</div>
          </template>
        </el-table-column>
        <el-table-column label="创建时间" width="168">
          <template #default="{ row }">{{ formatProjectTime(row.createdAt) }}</template>
        </el-table-column>
        <el-table-column label="操作" width="280" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" @click="goDetail(row.id)">详情</el-button>
            <el-button v-if="row.status === 'completed' && !row.videoReady" link type="primary" :icon="Film" @click="render(row.id)">生成素材并成片</el-button>
            <el-button v-if="row.status === 'completed' && row.videoReady" link type="success" @click="router.push('/videos')">查看成片</el-button>
            <el-button v-if="row.status === 'failed'" link type="warning" @click="retry(row.id)">重试</el-button>
            <el-button link type="danger" @click="removeTask(row.id)">删除</el-button>
          </template>
        </el-table-column>
        <template #empty>
          <div class="empty-tip">暂无符合条件的任务</div>
        </template>
      </el-table>
    </section>
  </div>
</template>

<style scoped>
.search-input {
  width: 260px;
}

.status-select {
  width: 140px;
}

.time-sort-select { width: 230px; max-width: 100%; }
.list-count { margin-left: auto; font-size: 12px; }
.band-title { flex-wrap: wrap; gap: 12px; }

.task-table {
  margin-top: 14px;
}

.task-title {
  font-weight: 600;
}

.stage-text {
  font-size: 12px;
  margin-top: 2px;
}

.scene-progress { font-size: 13px; font-weight: 600; margin-top: 6px; color: var(--el-color-primary); }
.scene-progress.is-failed { color: var(--el-color-danger); }
.progress-track { display: flex; align-items: center; gap: 8px; }
.progress-track :deep(.el-progress) { flex: 1; min-width: 0; }
.progress-percent { min-width: 36px; font-size: 12px; font-variant-numeric: tabular-nums; }

@media (max-width: 720px) {
  .search-input {
    width: 100%;
  }
}
</style>
