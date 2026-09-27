<script setup lang="ts">
import { computed, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { CircleCheck, CircleClose, Film, List, VideoPlay } from '@element-plus/icons-vue'
import { useTaskStore } from '@/stores/tasks'
import StatusTag from '@/components/StatusTag.vue'
import StatCard from '@/components/StatCard.vue'
import { useComplianceStore } from '@/stores/compliance'

const router = useRouter()
const taskStore = useTaskStore()
const complianceStore = useComplianceStore()
const keyword = ref('')
const statusFilter = ref('')

const filteredTasks = computed(() => {
  return taskStore.tasks.filter((task) => {
    const matchKeyword = !keyword.value || task.title.includes(keyword.value) || task.id.includes(keyword.value)
    const matchStatus = !statusFilter.value || task.status === statusFilter.value
    return matchKeyword && matchStatus
  })
})

function progressStatus(progress: number): 'success' | 'warning' | 'exception' | undefined {
  if (progress >= 100) return 'success'
  if (progress > 0) return 'warning'
  return undefined
}

function goDetail(id: string) {
  router.push(`/storyboard/${id}`)
}

function retry(id: string) {
  taskStore.retryTask(id)
  complianceStore.addLog(`任务 ${id} 手动重试`)
  ElMessage.success('已重新排队')
}

async function removeTask(id: string) {
  try {
    await ElMessageBox.confirm('删除后任务数据不可恢复，确认删除？', '删除任务', { type: 'warning' })
    await taskStore.removeTask(id)
    ElMessage.success('已删除')
  } catch {
    // 用户取消删除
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
        <el-input v-model="keyword" placeholder="搜索任务名称或编号" clearable class="search-input" />
        <el-select v-model="statusFilter" placeholder="全部状态" clearable class="status-select">
          <el-option label="等待中" value="pending" />
          <el-option label="生成中" value="running" />
          <el-option label="已完成" value="completed" />
          <el-option label="失败" value="failed" />
        </el-select>
      </div>
      <el-table :data="filteredTasks" class="task-table">
        <el-table-column label="任务" min-width="220">
          <template #default="{ row, $index }">
            <div class="task-title">{{ row.title }}</div>
            <div class="mono muted">第 {{ row.serialNo || $index + 1 }} 个项目</div>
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
        <el-table-column label="进度" min-width="160">
          <template #default="{ row }">
            <el-progress :percentage="row.progress" :status="progressStatus(row.progress)" :stroke-width="8" />
            <div class="muted stage-text">{{ row.stageLabel }}</div>
          </template>
        </el-table-column>
        <el-table-column label="创建时间" width="150">
          <template #default="{ row }">{{ row.createdAt }}</template>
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

@media (max-width: 720px) {
  .search-input {
    width: 100%;
  }
}
</style>
