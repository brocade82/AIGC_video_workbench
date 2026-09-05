<script setup lang="ts">
import { onMounted, onUnmounted, ref } from 'vue'
import { ElMessage } from 'element-plus'
import * as echarts from 'echarts'
import { CircleCheck, DocumentChecked, Download, Lock, Search, Timer } from '@element-plus/icons-vue'
import { useComplianceStore } from '@/stores/compliance'
import { useAssetStore } from '@/stores/assets'
import StatCard from '@/components/StatCard.vue'
import { digestText, embedWatermark, verifyWatermark } from '@/utils/watermark'
import { checkText, checkVisual } from '@/utils/safety'
import type { SafetyFinding } from '@/types'

const complianceStore = useComplianceStore()
const assetStore = useAssetStore()

const embedPayload = ref('ZJTV|VT-20260803-001|S01|西湖|20260825')
const sampleUrl = ref('')
const sampleDigest = ref('')
const verifyResult = ref<{ payload: string; verified: boolean } | null>(null)
const safetyText = ref('')
const safetyFindings = ref<SafetyFinding[]>([])
const chartRef = ref<HTMLDivElement | null>(null)
let chart: echarts.ECharts | null = null
let resizeHandler: (() => void) | null = null

async function embedSample() {
  const canvas = document.createElement('canvas')
  canvas.width = 640
  canvas.height = 360
  const ctx = canvas.getContext('2d')
  if (!ctx) return
  const gradient = ctx.createLinearGradient(0, 0, 0, 360)
  gradient.addColorStop(0, '#cfe3d2')
  gradient.addColorStop(1, '#6fa8c8')
  ctx.fillStyle = gradient
  ctx.fillRect(0, 0, 640, 360)
  ctx.fillStyle = 'rgba(15, 24, 27, 0.45)'
  for (let i = 0; i < 4; i++) {
    ctx.beginPath()
    ctx.moveTo(0, 240 + i * 30)
    ctx.lineTo(200 + i * 60, 130)
    ctx.lineTo(330 + i * 50, 240 + i * 30)
    ctx.closePath()
    ctx.fill()
  }
  ctx.fillStyle = '#fff'
  ctx.font = '26px "PingFang SC", sans-serif'
  ctx.fillText('浙江文旅 · 隐形水印样例', 220, 210)
  await embedWatermark(canvas, embedPayload.value)
  sampleUrl.value = canvas.toDataURL('image/png')
  sampleDigest.value = await digestText(embedPayload.value)
  complianceStore.addWatermarkRecord({
    id: `WM-${Date.now()}`,
    taskId: 'VT-20260803-001',
    shotSeq: 1,
    payload: embedPayload.value,
    digest: sampleDigest.value,
    algorithm: 'LSB-PIXEL',
    embeddedAt: new Date().toISOString(),
    verified: true
  })
  ElMessage.success('水印样例已生成')
}

function downloadSample() {
  if (!sampleUrl.value) return
  const anchor = document.createElement('a')
  anchor.href = sampleUrl.value
  anchor.download = 'watermark-sample.png'
  anchor.click()
}

async function verifyFile(file: File | undefined) {
  if (!file) return
  const bitmap = await createImageBitmap(file)
  const canvas = document.createElement('canvas')
  canvas.width = bitmap.width
  canvas.height = bitmap.height
  const ctx = canvas.getContext('2d')
  if (!ctx) return
  ctx.drawImage(bitmap, 0, 0)
  const result = verifyWatermark(canvas)
  verifyResult.value = result
  if (result?.verified) {
    complianceStore.addLog(`水印验证通过：${result.payload}`, 'info')
    ElMessage.success('水印验证通过')
  } else {
    complianceStore.addLog('水印验证未通过或图像无水印', 'warning')
    ElMessage.warning('未检测到有效溯源水印')
  }
}

function handleVerifyFile(file: { raw?: File }) {
  verifyFile(file.raw)
}

function runTextCheck() {
  const findings = [...checkText(safetyText.value), ...checkVisual(safetyText.value)]
  safetyFindings.value = findings
  const severity = findings.some((f) => f.severity === 'high') ? 'danger' : findings.length ? 'warning' : 'info'
  complianceStore.addLog(`合规中心文本检测完成：${findings.length} 项提示`, severity)
  if (!findings.length) ElMessage.success('文本通过内容安全检测')
}

function authorizeAsset(id: string) {
  assetStore.setLicense(id, 'authorized')
  ElMessage.success('素材授权已通过')
}

onMounted(() => {
  assetStore.loadAssets()
  if (!chartRef.value) return
  chart = echarts.init(chartRef.value)
  renderChart()
  resizeHandler = () => chart?.resize()
  window.addEventListener('resize', resizeHandler)
})

function renderChart() {
  const metrics = complianceStore.optimizationMetrics
  chart?.setOption({
    tooltip: { trigger: 'axis' },
    legend: { bottom: 0, icon: 'circle', textStyle: { color: '#6b7a80', fontSize: 12 } },
    grid: { left: 40, right: 16, top: 20, bottom: 52 },
    xAxis: { type: 'category', data: metrics.map((m) => m.stage), axisLabel: { color: '#6b7a80', fontSize: 11 } },
    yAxis: { type: 'value', name: '秒', nameTextStyle: { color: '#6b7a80' }, axisLabel: { color: '#6b7a80' }, splitLine: { lineStyle: { color: '#e7ecee' } } },
    color: ['#d97706', '#0f766e'],
    series: [
      { name: '优化前', type: 'bar', barWidth: 14, itemStyle: { borderRadius: [4, 4, 0, 0] }, data: metrics.map((m) => m.beforeSeconds) },
      { name: '优化后', type: 'bar', barWidth: 14, itemStyle: { borderRadius: [4, 4, 0, 0] }, data: metrics.map((m) => m.afterSeconds) }
    ]
  })
}

onUnmounted(() => {
  if (resizeHandler) window.removeEventListener('resize', resizeHandler)
  chart?.dispose()
  chart = null
})
</script>

<template>
  <div class="page">
    <div class="stat-row">
      <StatCard label="已验证水印" :value="complianceStore.verifiedWatermarkCount" tone="primary" :icon="Lock" />
      <StatCard label="已修复 BUG" :value="complianceStore.fixedBugCount" tone="accent" :icon="CircleCheck" />
      <StatCard label="安全检测" :value="complianceStore.safetyChecks" tone="neutral" :icon="DocumentChecked" />
      <StatCard label="平均耗时优化" :value="`-${Math.round((1 - complianceStore.averageTimeAfter / complianceStore.averageTimeBefore) * 100)}%`" tone="neutral" :icon="Timer" />
    </div>

    <section class="band">
      <div class="band-title">
        <div>
          <h2>隐形溯源水印</h2>
          <p class="sub">LSB-PIXEL 算法：把任务号、镜头号、景区与时间戳写入像素最低有效位，肉眼不可见</p>
        </div>
      </div>
      <el-table :data="complianceStore.watermarkRecords" class="record-table">
        <el-table-column prop="id" label="水印编号" width="150" />
        <el-table-column prop="taskId" label="任务" width="160" />
        <el-table-column prop="shotSeq" label="镜头" width="70" />
        <el-table-column prop="payload" label="水印负载" min-width="240" show-overflow-tooltip />
        <el-table-column prop="digest" label="摘要" min-width="180" show-overflow-tooltip />
        <el-table-column prop="algorithm" label="算法" width="120" />
        <el-table-column label="状态" width="90">
          <template #default="{ row }">
            <el-tag :type="row.verified ? 'success' : 'warning'" size="small" effect="light">{{ row.verified ? '已验证' : '待验证' }}</el-tag>
          </template>
        </el-table-column>
      </el-table>

      <div class="watermark-tools">
        <div class="tool-panel">
          <div class="panel-title">嵌入验证工具</div>
          <el-input v-model="embedPayload" placeholder="水印负载" class="payload-input" />
          <div class="tool-actions">
            <el-button type="primary" :icon="Lock" @click="embedSample">生成水印样例</el-button>
            <el-button :icon="Download" :disabled="!sampleUrl" @click="downloadSample">下载 PNG</el-button>
          </div>
          <img v-if="sampleUrl" :src="sampleUrl" class="sample-img" alt="水印样例" />
          <div v-if="sampleDigest" class="mono muted sample-digest">SHA-256：{{ sampleDigest }}</div>
        </div>
        <div class="tool-panel">
          <div class="panel-title">水印验证</div>
          <el-upload :auto-upload="false" :show-file-list="false" accept="image/*" :on-change="handleVerifyFile">
            <el-button :icon="Search">上传图片验证水印</el-button>
          </el-upload>
          <div v-if="verifyResult" class="verify-box" :class="verifyResult.verified ? 'ok' : 'fail'">
            <strong>{{ verifyResult.verified ? '检测到有效水印' : '未检测到有效水印' }}</strong>
            <div v-if="verifyResult.verified" class="mono">{{ verifyResult.payload }}</div>
          </div>
        </div>
      </div>
    </section>

    <section class="band">
      <div class="band-title">
        <div>
          <h2>素材授权校验</h2>
          <p class="sub">待审核 {{ assetStore.pendingCount }} · 受限 {{ assetStore.blockedCount }} · 已授权 {{ assetStore.authorizedCount }}</p>
        </div>
      </div>
      <div class="rule-strip">
        <span>校验规则：官方/文旅局/景区/剧院等授权来源自动通过；缺少凭证进入审核队列；检测到“未授权/盗用”直接受限。</span>
      </div>
      <el-table :data="assetStore.assets.filter((a) => a.license !== 'authorized')" class="record-table">
        <el-table-column prop="name" label="素材" min-width="180" />
        <el-table-column prop="licenseMeta.source" label="来源" min-width="220" show-overflow-tooltip />
        <el-table-column prop="licenseMeta.scope" label="使用范围" min-width="160" />
        <el-table-column label="状态" width="100">
          <template #default="{ row }">
            <el-tag :type="row.license === 'blocked' ? 'danger' : 'warning'" size="small" effect="light">{{ row.license === 'blocked' ? '受限' : '待审核' }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="120">
          <template #default="{ row }">
            <el-button link type="primary" size="small" @click="authorizeAsset(row.id)">标记授权</el-button>
          </template>
        </el-table-column>
        <template #empty>
          <div class="empty-tip">无待审核或受限素材</div>
        </template>
      </el-table>
    </section>

    <section class="band">
      <div class="band-title">
        <div>
          <h2>内容安全检测</h2>
          <p class="sub">违规文本过滤与敏感画面提示词检测，命中高优先级规则时拦截生成</p>
        </div>
      </div>
      <el-input v-model="safetyText" type="textarea" :rows="3" placeholder="输入文案、台词或画面提示词进行检测" resize="none" />
      <div class="tool-actions">
        <el-button type="primary" :icon="Search" @click="runTextCheck">开始检测</el-button>
      </div>
      <div v-if="safetyFindings.length" class="finding-list">
        <div v-for="finding in safetyFindings" :key="finding.rule" class="finding-item" :class="`severity-${finding.severity}`">
          <el-tag :type="finding.severity === 'high' ? 'danger' : finding.severity === 'medium' ? 'warning' : 'info'" size="small">
            {{ finding.severity }}
          </el-tag>
          <span>{{ finding.rule }}：命中“{{ finding.matched }}”，{{ finding.suggestion }}</span>
        </div>
      </div>
      <div v-else-if="safetyText" class="pass-note">文本通过内容安全检测</div>
    </section>

    <section class="band">
      <div class="band-title">
        <div>
          <h2>联调修复与性能优化</h2>
          <p class="sub">阶段五全系统联调：音画错位、画风不统一、生成耗时过长均已修复</p>
        </div>
      </div>
      <div ref="chartRef" class="chart" />
      <el-table :data="complianceStore.bugFixes" class="record-table">
        <el-table-column prop="id" label="编号" width="90" />
        <el-table-column prop="title" label="问题" min-width="150" />
        <el-table-column prop="cause" label="根因" min-width="240" show-overflow-tooltip />
        <el-table-column prop="fix" label="修复方案" min-width="260" show-overflow-tooltip />
        <el-table-column prop="before" label="修复前" width="160" show-overflow-tooltip />
        <el-table-column prop="after" label="修复后" width="160" show-overflow-tooltip />
        <el-table-column label="状态" width="90">
          <template #default="{ row }">
            <el-tag :type="row.status === 'verified' ? 'success' : 'warning'" size="small" effect="light">{{ row.status === 'verified' ? '已验证' : '已修复' }}</el-tag>
          </template>
        </el-table-column>
      </el-table>
    </section>

    <section class="band">
      <div class="band-title">
        <div>
          <h2>审计日志</h2>
          <p class="sub">水印嵌入、授权校验、安全检测与导出操作记录</p>
        </div>
      </div>
      <el-table :data="complianceStore.auditLogs">
        <el-table-column prop="action" label="操作内容" min-width="260" />
        <el-table-column prop="operator" label="操作人" width="120" />
        <el-table-column prop="createdAt" label="时间" width="170" />
        <el-table-column label="级别" width="90">
          <template #default="{ row }">
            <el-tag :type="row.level === 'danger' ? 'danger' : row.level === 'warning' ? 'warning' : 'info'" size="small" effect="light">
              {{ row.level === 'danger' ? '拦截' : row.level === 'warning' ? '提示' : '记录' }}
            </el-tag>
          </template>
        </el-table-column>
      </el-table>
    </section>
  </div>
</template>

<style scoped>
.record-table {
  margin-top: 12px;
}

.watermark-tools {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 14px;
  margin-top: 14px;
}

.tool-panel {
  border: 1px solid var(--line);
  border-radius: 8px;
  padding: 14px;
}

.panel-title {
  font-weight: 600;
  margin-bottom: 10px;
}

.payload-input {
  margin-bottom: 10px;
}

.tool-actions {
  display: flex;
  gap: 8px;
  flex-wrap: wrap;
  margin: 10px 0;
}

.sample-img {
  width: 100%;
  max-width: 360px;
  border-radius: 8px;
  border: 1px solid var(--line);
  display: block;
}

.sample-digest {
  margin-top: 8px;
  font-size: 11px;
  word-break: break-all;
}

.verify-box {
  margin-top: 12px;
  border-radius: 8px;
  padding: 10px 12px;
  font-size: 13px;
}

.verify-box.ok {
  background: var(--primary-soft);
  color: var(--primary);
}

.verify-box.fail {
  background: #fdeae7;
  color: var(--danger);
}

.verify-box .mono {
  margin-top: 6px;
  font-size: 11px;
  word-break: break-all;
}

.rule-strip {
  background: #eef5f3;
  color: #38635d;
  border-radius: 8px;
  padding: 10px 12px;
  font-size: 12px;
}

.finding-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
  margin-top: 12px;
}

.finding-item {
  display: flex;
  align-items: center;
  gap: 10px;
  border: 1px solid var(--line);
  border-radius: 8px;
  padding: 10px 12px;
  font-size: 13px;
}

.finding-item.severity-high {
  border-color: #f3c0b9;
  background: #fdf1f0;
}

.pass-note {
  margin-top: 12px;
  color: var(--primary);
  font-size: 13px;
}

.chart {
  height: 260px;
  margin: 6px 0 12px;
}

@media (max-width: 900px) {
  .watermark-tools {
    grid-template-columns: 1fr;
  }
}
</style>
