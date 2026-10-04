<script setup lang="ts">
import { onMounted, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { fetchComplianceRecords, fetchComplianceSummary, embedBackendWatermark, verifyBackendWatermark, checkTextSafety, checkVisualSafety, updateAssetLicense } from '@/api/modules'
import { useAssetStore } from '@/stores/assets'
import ImageOriginTag from '@/components/ImageOriginTag.vue'
import type { AssetItem, SafetyFinding } from '@/types'

type RecordRow = { id: number; recordType: string; projectId?: number; payload?: string; digest?: string; detail?: string; operator?: string; createdAt?: string }
type Summary = { watermarkRecords: number; safetyChecks: number; licenseChecks: number; auditRecords: number }
const assetStore = useAssetStore()
const records = ref<RecordRow[]>([])
const summary = ref<Summary | null>(null)
const loading = ref(false)
const error = ref('')
const licenseFilter = ref('PENDING')
const page = ref(1)
const pageSize = 40
const reviewOpen = ref(false)
const reviewAsset = ref<AssetItem | null>(null)
const reviewStatus = ref<'AUTHORIZED' | 'BLOCKED'>('AUTHORIZED')
const reviewToken = ref('')
watch(reviewOpen, open => { if (!open) reviewToken.value = '' })
const proof = ref('')
const owner = ref('')
const scope = ref('')
const reviewing = ref(false)
const payload = ref('ZJTV|SAMPLE|2026')
const sampleUrl = ref('')
const sampleDigest = ref('')
const verifyResult = ref<{ valid: boolean; payload?: string } | null>(null)
const safetyText = ref('')
const safetyFindings = ref<SafetyFinding[]>([])
const checked = ref(false)
const checking = ref(false)

async function refreshRecords() {
  try {
    const [nextSummary, nextRecords] = await Promise.all([fetchComplianceSummary(), fetchComplianceRecords()])
    summary.value = nextSummary
    records.value = nextRecords
    error.value = ''
  } catch {
    error.value = '合规记录读取失败，请确认后端服务可用'
  }
}

async function refreshAssets() {
  await assetStore.loadAssets({ page: page.value - 1, size: pageSize, license: licenseFilter.value })
}
watch(licenseFilter, () => { page.value = 1; void refreshAssets() })
watch(page, () => { void refreshAssets() })
onMounted(() => { void refreshRecords(); void refreshAssets() })

function openReview(asset: AssetItem, status: 'AUTHORIZED' | 'BLOCKED') {
  reviewAsset.value = asset
  reviewStatus.value = status
  proof.value = ''
  owner.value = ''
  scope.value = ''
  reviewToken.value = ''
  reviewOpen.value = true
}

async function submitReview() {
  if (!reviewAsset.value) return
  if (!reviewToken.value.trim()) { ElMessage.warning('请输入审核令牌'); return }
  if (reviewStatus.value === 'AUTHORIZED' && (!proof.value.trim() || !owner.value.trim() || !scope.value.trim())) {
    ElMessage.warning('请填写授权凭证、权利人和使用范围')
    return
  }
  reviewing.value = true
  try {
    await updateAssetLicense(reviewAsset.value.id, {
      status: reviewStatus.value, proof: proof.value.trim(), owner: owner.value.trim(), scope: scope.value.trim()
    }, reviewToken.value)
    reviewOpen.value = false
    reviewToken.value = ''
    await Promise.all([refreshAssets(), refreshRecords()])
    ElMessage.success('审核结果已保存')
  } catch {
    ElMessage.error('审核失败：请检查服务端审核令牌和凭证信息')
  } finally {
    reviewing.value = false
  }
}

async function embedSample() {
  loading.value = true
  try {
    const canvas = document.createElement('canvas')
    canvas.width = 640
    canvas.height = 360
    const ctx = canvas.getContext('2d')
    if (!ctx) throw new Error('无法创建画布')
    const gradient = ctx.createLinearGradient(0, 0, 640, 360)
    gradient.addColorStop(0, '#cfe3d2')
    gradient.addColorStop(1, '#6fa8c8')
    ctx.fillStyle = gradient
    ctx.fillRect(0, 0, 640, 360)
    ctx.fillStyle = '#183b45'
    ctx.font = '28px sans-serif'
    ctx.fillText('浙江文旅 · 水印样例', 150, 190)
    const blob = await new Promise<Blob | null>(resolve => canvas.toBlob(resolve, 'image/png'))
    if (!blob) throw new Error('无法导出图片')
    const form = new FormData()
    form.append('image', blob, 'sample.png')
    form.append('payload', payload.value)
    const result = await embedBackendWatermark(form)
    sampleUrl.value = result.url
    sampleDigest.value = result.digest
    await refreshRecords()
    ElMessage.success('水印样例已由后端生成')
  } catch {
    ElMessage.error('生成水印样例失败')
  } finally {
    loading.value = false
  }
}

async function verifyFile(file: { raw?: File }) {
  if (!file.raw) return
  try {
    const form = new FormData()
    form.append('image', file.raw)
    verifyResult.value = await verifyBackendWatermark(form)
    await refreshRecords()
  } catch {
    verifyResult.value = null
    ElMessage.error('水印检测失败')
  }
}

async function runSafetyCheck() {
  if (!safetyText.value.trim()) return
  checking.value = true
  checked.value = false
  try {
    const [text, visual] = await Promise.all([checkTextSafety(safetyText.value), checkVisualSafety(safetyText.value)])
    safetyFindings.value = [...text.findings, ...visual.findings]
    checked.value = true
    await refreshRecords()
  } catch {
    ElMessage.error('内容安全检测失败')
  } finally {
    checking.value = false
  }
}
watch(safetyText, () => { checked.value = false; safetyFindings.value = [] })
</script>

<template>
  <div class="page">
    <el-alert v-if="error" :title="error" type="warning" :closable="false" show-icon />
    <section class="band">
      <div class="band-title"><div><h2>合规记录概览</h2><p class="sub">统计来自后端数据库，不包含演示数据</p></div><el-button @click="refreshRecords">刷新记录</el-button></div>
      <div class="stat-grid">
        <div>水印操作 <strong>{{ summary?.watermarkRecords ?? '—' }}</strong></div>
        <div>安全检测 <strong>{{ summary?.safetyChecks ?? '—' }}</strong></div>
        <div>授权检查 <strong>{{ summary?.licenseChecks ?? '—' }}</strong></div>
        <div>项目审计 <strong>{{ summary?.auditRecords ?? '—' }}</strong></div>
      </div>
    </section>

    <section class="band">
      <div class="band-title"><div><h2>图片水印工具</h2><p class="sub">由后端统一嵌入和读取 PNG 像素标记；检测到格式不等于证明版权归属</p></div></div>
      <el-input v-model="payload" placeholder="水印负载" />
      <div class="actions">
        <el-button type="primary" :loading="loading" @click="embedSample">生成水印样例</el-button>
        <a v-if="sampleUrl" :href="sampleUrl" download="watermark-sample.png">下载样例 PNG</a>
        <el-upload :auto-upload="false" :show-file-list="false" accept="image/png" :on-change="verifyFile">
          <el-button>上传 PNG 检测</el-button>
        </el-upload>
      </div>
      <img v-if="sampleUrl" :src="sampleUrl" class="sample-img" alt="水印样例" />
      <p v-if="sampleDigest" class="muted digest">摘要：{{ sampleDigest }}</p>
      <el-alert v-if="verifyResult" :type="verifyResult.valid ? 'success' : 'warning'" :closable="false"
        :title="verifyResult.valid ? '检测到支持的水印格式，不能据此确认权属' : '未检测到支持的水印格式'" />
      <p v-if="verifyResult?.valid" class="digest">{{ verifyResult.payload }}</p>
    </section>

    <section class="band">
      <div class="band-title"><div><h2>素材授权审核</h2><p class="sub">全库：待审核 {{ assetStore.pendingCount }} · 受限 {{ assetStore.blockedCount }} · 旧授权待复核 {{ assetStore.legacyCount }} · 凭证已审核 {{ assetStore.reviewedCount }}</p></div></div>
      <p class="muted">上传来源只供参考。审核操作需要后端配置的令牌；内置 RAG 素材的权利来源尚未纳入此审核流程。</p>
      <el-select v-model="licenseFilter" class="filter">
        <el-option label="待审核" value="PENDING" />
        <el-option label="受限" value="BLOCKED" />
        <el-option label="旧授权待复核" value="LEGACY" />
      </el-select>
      <el-table :data="assetStore.assets" v-loading="assetStore.loading">
        <el-table-column prop="name" label="素材" min-width="180" />
        <el-table-column prop="licenseMeta.source" label="来源" min-width="180" />
        <el-table-column label="图片性质" width="115"><template #default="{ row }"><ImageOriginTag v-if="row.type === 'image'" :origin="row.imageOrigin" /><span v-else>{{ row.type }}</span></template></el-table-column>
        <el-table-column label="操作" width="190">
          <template #default="{ row }">
            <template v-if="/^\d+$/.test(row.id)">
              <el-button link type="primary" @click="openReview(row, 'AUTHORIZED')">凭证审核</el-button>
              <el-button v-if="row.license !== 'blocked'" link type="warning" @click="openReview(row, 'BLOCKED')">标记受限</el-button>
            </template>
            <span v-else class="muted">需先登记来源</span>
          </template>
        </el-table-column>
      </el-table>
      <el-pagination v-if="assetStore.total > pageSize" v-model:current-page="page" :page-size="pageSize"
        :total="assetStore.total" layout="total, prev, pager, next" class="pager" />
    </section>

    <section class="band">
      <div class="band-title"><div><h2>内容安全检测</h2><p class="sub">后端规则检查文本与画面提示词；高风险命中时生成入口也会拦截</p></div></div>
      <el-input v-model="safetyText" type="textarea" :rows="3" placeholder="输入文案、台词或画面提示词" />
      <div class="actions"><el-button type="primary" :loading="checking" @click="runSafetyCheck">开始检测</el-button></div>
      <p v-if="checked && !safetyFindings.length" class="muted">当前规则未发现命中项；这不是完整的内容审核结论。</p>
      <div v-for="(finding, index) in safetyFindings" :key="index" class="finding">
        <el-tag :type="finding.severity === 'high' ? 'danger' : finding.severity === 'medium' ? 'warning' : 'info'">{{ finding.severity }}</el-tag>
        {{ finding.rule }}：{{ finding.matched }}。{{ finding.suggestion }}
      </div>
    </section>

    <section class="band">
      <div class="band-title"><div><h2>最近审计记录</h2><p class="sub">最近 30 条后端记录；操作人仅为服务端标记，当前没有用户身份认证</p></div></div>
      <el-table :data="records">
        <el-table-column prop="recordType" label="类型" width="110" />
        <el-table-column prop="detail" label="内容" min-width="220" />
        <el-table-column prop="projectId" label="项目" width="90" />
        <el-table-column prop="operator" label="来源" width="140" />
        <el-table-column prop="createdAt" label="时间" width="190" />
      </el-table>
    </section>

    <el-dialog v-model="reviewOpen" :title="reviewStatus === 'AUTHORIZED' ? '登记授权凭证' : '标记素材受限'" width="480px">
      <p>{{ reviewAsset?.name }}</p>
      <el-form label-position="top">
        <el-form-item label="审核令牌"><el-input v-model="reviewToken" type="password" show-password autocomplete="off" /></el-form-item>
        <template v-if="reviewStatus === 'AUTHORIZED'">
          <el-form-item label="凭证编号或文件索引"><el-input v-model="proof" placeholder="必须可回查真实凭证" /></el-form-item>
          <el-form-item label="权利人"><el-input v-model="owner" /></el-form-item>
          <el-form-item label="使用范围"><el-input v-model="scope" /></el-form-item>
        </template>
      </el-form>
      <template #footer><el-button @click="reviewOpen = false">取消</el-button><el-button type="primary" :loading="reviewing" @click="submitReview">提交审核</el-button></template>
    </el-dialog>
  </div>
</template>

<style scoped>
.stat-grid { display: grid; grid-template-columns: repeat(auto-fit, minmax(150px, 1fr)); gap: 12px; }
.stat-grid > div { border: 1px solid var(--line); border-radius: 8px; padding: 16px; display: flex; flex-direction: column; gap: 8px; }
.stat-grid strong { font-size: 24px; }
.actions { display: flex; align-items: center; gap: 12px; margin: 12px 0; flex-wrap: wrap; }
.sample-img { display: block; max-width: 360px; width: 100%; border-radius: 8px; margin-top: 10px; }
.digest { overflow-wrap: anywhere; }
.filter { width: 160px; margin: 8px 0 12px; }
.pager { margin-top: 14px; }
.finding { padding: 8px 0; display: flex; align-items: center; gap: 8px; }
</style>
