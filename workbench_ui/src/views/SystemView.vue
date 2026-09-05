<script setup lang="ts">
import { onMounted, onUnmounted, ref } from 'vue'
import { ElMessage } from 'element-plus'
import * as echarts from 'echarts'
import { useUserStore } from '@/stores/user'
import { useTaskStore } from '@/stores/tasks'

const userStore = useUserStore()
const taskStore = useTaskStore()
const chartRef = ref<HTMLDivElement | null>(null)
let chart: echarts.ECharts | null = null
let resizeHandler: (() => void) | null = null

onMounted(() => {
  if (!chartRef.value) return
  chart = echarts.init(chartRef.value)
  chart.setOption({
    tooltip: { trigger: 'item' },
    legend: { bottom: 0, icon: 'circle', textStyle: { color: '#6b7a80', fontSize: 12 } },
    color: ['#0f766e', '#d97706', '#4f5f66', '#7d8f96'],
    series: [
      {
        type: 'pie',
        radius: ['46%', '68%'],
        center: ['50%', '44%'],
        avoidLabelOverlap: true,
        itemStyle: { borderRadius: 6, borderColor: '#fff', borderWidth: 2 },
        label: { show: false },
        data: [
          { value: 42, name: '视频素材' },
          { value: 31, name: '图片素材' },
          { value: 18, name: '音频素材' },
          { value: 9, name: '其他' }
        ]
      }
    ]
  })
  resizeHandler = () => chart?.resize()
  window.addEventListener('resize', resizeHandler)
})

onUnmounted(() => {
  if (resizeHandler) window.removeEventListener('resize', resizeHandler)
  chart?.dispose()
  chart = null
})

function saveConfig() {
  userStore.saveModelConfig()
  ElMessage.success('模型接入配置已保存')
}

async function toggleBackend(value: string | number | boolean) {
  const enabled = await userStore.setBackendMode(Boolean(value))
  if (enabled) {
    ElMessage.success('已连接后端服务，进入联调模式')
  } else if (Boolean(value)) {
    ElMessage.warning('后端服务不可用，仍为演示模式')
  } else {
    ElMessage.success('已切换为演示模式')
  }
}
</script>

<template>
  <div class="page">
    <div class="two-col">
      <section class="band">
        <div class="band-title">
          <div>
            <h2>账号与配额</h2>
            <p class="sub">{{ userStore.profile.name }} · {{ userStore.profile.role }}</p>
          </div>
        </div>
        <div class="quota-box">
          <div class="quota-head">
            <span>本月生成配额</span>
            <strong>{{ userStore.profile.quotaUsed }} / {{ userStore.profile.quotaTotal }}</strong>
          </div>
          <el-progress :percentage="userStore.profile.quotaUsed" :stroke-width="12" color="#0f766e" />
          <p class="muted quota-tip">配额按生成任务数计算，包含分镜编辑与重试</p>
        </div>
      </section>

      <section class="band">
        <div class="band-title">
          <div>
            <h2>存储分布</h2>
            <p class="sub">素材与成片占用情况</p>
          </div>
        </div>
        <div ref="chartRef" class="chart" />
      </section>
    </div>

    <section class="band">
      <div class="band-title">
        <div>
          <h2>模型接入配置</h2>
          <p class="sub">配置文案分镜、文生图与 TTS 模型服务</p>
        </div>
        <el-button type="primary" @click="saveConfig">保存配置</el-button>
      </div>
      <el-form label-position="top" class="config-form">
        <el-form-item label="API 地址">
          <el-input v-model="userStore.modelConfig.apiBase" placeholder="http://localhost:8000/v1" />
        </el-form-item>
        <el-form-item label="文案 / 分镜模型">
          <el-input v-model="userStore.modelConfig.scriptModel" />
        </el-form-item>
        <el-form-item label="文生图模型">
          <el-input v-model="userStore.modelConfig.imageModel" />
        </el-form-item>
        <el-form-item label="配音模型">
          <el-input v-model="userStore.modelConfig.ttsModel" />
        </el-form-item>
      </el-form>
    </section>

    <section class="band">
      <div class="band-title">
        <div>
          <h2>系统联调模式</h2>
          <p class="sub">连接 Spring Boot 后端后，任务、分镜、素材、合成与下载走真实接口</p>
        </div>
      </div>
      <div class="switch-list">
        <div class="switch-row">
          <div>
            <strong>后端联调</strong>
            <p class="muted">当前状态：{{ taskStore.backendReady ? '已连接 http://localhost:8080' : '演示模式（内置模拟数据）' }}</p>
          </div>
          <el-switch :model-value="userStore.backendMode" :loading="userStore.backendProbing" @change="toggleBackend" />
        </div>
      </div>
    </section>

    <section class="band">
      <div class="band-title">
        <div>
          <h2>内容安全与版权</h2>
          <p class="sub">生成链路的安全检测与溯源水印策略</p>
        </div>
      </div>
      <div class="switch-list">
        <div class="switch-row">
          <div>
            <strong>违规文本过滤</strong>
            <p class="muted">生成前检查文案、台词与用户输入</p>
          </div>
          <el-switch :model-value="userStore.safety.textFilter" @change="(v: string | number | boolean) => userStore.toggleSafety('textFilter', Boolean(v))" />
        </div>
        <div class="switch-row">
          <div>
            <strong>敏感画面检测</strong>
            <p class="muted">对文生图结果与上传素材执行检测</p>
          </div>
          <el-switch :model-value="userStore.safety.imageDetect" @change="(v: string | number | boolean) => userStore.toggleSafety('imageDetect', Boolean(v))" />
        </div>
        <div class="switch-row">
          <div>
            <strong>隐形溯源水印</strong>
            <p class="muted">成片与生成图片加入不可见版权水印</p>
          </div>
          <el-switch :model-value="userStore.safety.watermark" @change="(v: string | number | boolean) => userStore.toggleSafety('watermark', Boolean(v))" />
        </div>
        <div class="switch-row">
          <div>
            <strong>素材授权校验</strong>
            <p class="muted">替换素材与上传素材先校验授权状态</p>
          </div>
          <el-switch :model-value="userStore.safety.licenseCheck" @change="(v: string | number | boolean) => userStore.toggleSafety('licenseCheck', Boolean(v))" />
        </div>
      </div>
    </section>

    <section class="band">
      <div class="band-title">
        <div>
          <h2>操作日志</h2>
          <p class="sub">最近系统操作与安全审计记录</p>
        </div>
      </div>
      <el-table :data="userStore.logs">
        <el-table-column prop="action" label="操作内容" min-width="240" />
        <el-table-column prop="operator" label="操作人" width="140" />
        <el-table-column prop="createdAt" label="时间" width="160" />
      </el-table>
    </section>
  </div>
</template>

<style scoped>
.quota-head {
  display: flex;
  justify-content: space-between;
  margin-bottom: 10px;
}

.quota-tip {
  font-size: 12px;
  margin-top: 10px;
}

.chart {
  height: 220px;
}

.config-form {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 0 16px;
}

.switch-list {
  display: flex;
  flex-direction: column;
}

.switch-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  padding: 14px 0;
  border-bottom: 1px solid var(--line);
}

.switch-row:last-child {
  border-bottom: none;
}

.switch-row p {
  font-size: 12px;
  margin: 4px 0 0;
}

@media (max-width: 720px) {
  .config-form {
    grid-template-columns: 1fr;
  }
}
</style>
