<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { fetchAssetCatalog, fetchMediaOptions, fetchSystemStatus } from '@/api/modules'
import { http } from '@/api/http'
import type { MediaOptions, MediaProviderOption } from '@/types'
import { providerStatusLabel } from '@/utils/mediaProvider'

type Status = Awaited<ReturnType<typeof fetchSystemStatus>>
const status = ref<Status | null>(null)
const options = ref<MediaOptions | null>(null)
const counts = ref<{ image: number; audio: number; video: number; authorized: number; pending: number; blocked: number } | null>(null)
const loading = ref(false)
const error = ref('')
const apiBase = String(http.defaults.baseURL || '/api')

async function refresh() {
  loading.value = true
  error.value = ''
  const [systemResult, optionsResult, assetsResult] = await Promise.allSettled([
    fetchSystemStatus(), fetchMediaOptions(), fetchAssetCatalog({ size: 1 })
  ])
  status.value = systemResult.status === 'fulfilled' ? systemResult.value : null
  options.value = optionsResult.status === 'fulfilled' ? optionsResult.value : null
  counts.value = assetsResult.status === 'fulfilled' ? assetsResult.value.counts : null
  if (!status.value || !options.value || !counts.value) error.value = '部分后端状态读取失败，请检查服务后重试'
  loading.value = false
}
onMounted(() => { void refresh() })

function label(list: MediaProviderOption[] | undefined, id: string | undefined) {
  return list?.find(item => item.id === id)?.label || id || '未设置'
}
</script>

<template>
  <div class="page">
    <section class="band">
      <div class="band-title">
        <div>
          <h2>运行状态</h2>
          <p class="sub">数据来自阶段三四后端；当前没有账号、角色和生成配额服务</p>
        </div>
        <el-button :loading="loading" @click="refresh">刷新</el-button>
      </div>
      <el-alert v-if="error" :title="error" type="warning" show-icon :closable="false" />
      <div class="status-grid">
        <div><span class="muted">工作台 API</span><strong>{{ status?.status === 'ok' ? '已连接' : '不可用' }}</strong><small>{{ apiBase }}</small></div>
        <div><span class="muted">阶段二文案服务</span><strong>{{ status ? (status.textEngineOnline ? '在线' : '离线') : '未知' }}</strong></div>
        <div><span class="muted">FFmpeg</span><strong>{{ status ? (status.ffmpegAvailable ? '可用' : '不可用') : '未知' }}</strong></div>
        <div><span class="muted">项目数</span><strong>{{ status?.projects ?? '—' }}</strong></div>
      </div>
    </section>

    <section class="band">
      <div class="band-title">
        <div><h2>服务接入状态</h2><p class="sub">查看已接入及待接入的配音、视频与背景音乐服务</p></div>
      </div>
      <div class="provider-grid" v-if="options">
        <div v-for="group in [
          { title: '配音', items: options.voiceProviders, selected: options.defaultVoiceProvider },
          { title: '视频', items: options.videoProviders, selected: options.defaultVideoProvider },
          { title: '背景音乐', items: options.musicProviders, selected: options.defaultMusicProvider }
        ]" :key="group.title" class="provider-group">
          <h3>{{ group.title }}</h3>
          <p class="muted">默认：{{ label(group.items, group.selected) }}</p>
          <div v-for="item in group.items" :key="item.id" class="provider-row">
            <div class="provider-detail"><span>{{ item.label }}</span><small>{{ item.description }}</small></div>
            <el-tag :type="item.available ? 'success' : item.status === 'pending' ? 'info' : 'warning'" size="small">{{ providerStatusLabel(item) }}</el-tag>
          </div>
        </div>
      </div>
      <p v-else class="muted">服务选项暂不可读取</p>
      <p class="muted note">配置入口：阶段三四后端的 application.yml 与项目根目录 .env；修改后重启后端。密钥不会返回给浏览器。</p>
    </section>

    <section class="band">
      <div class="band-title"><div><h2>素材统计</h2><p class="sub">全库数量，包含内置图片与用户上传素材</p></div></div>
      <div class="status-grid">
        <div><span class="muted">图片</span><strong>{{ counts?.image ?? '—' }}</strong></div>
        <div><span class="muted">音频</span><strong>{{ counts?.audio ?? '—' }}</strong></div>
        <div><span class="muted">视频</span><strong>{{ counts?.video ?? '—' }}</strong></div>
        <div><span class="muted">待审核 / 受限</span><strong>{{ counts ? counts.pending + ' / ' + counts.blocked : '—' }}</strong></div>
      </div>
    </section>

    <section class="band">
      <div class="band-title"><div><h2>当前合规能力</h2><p class="sub">规则由后端执行；审核记录请在合规中心查看</p></div></div>
      <p>文本与画面提示词：工作台生成入口会拦截命中高风险规则的内容。当前没有图像像素内容识别服务。</p>
      <p>素材授权：新上传素材待审核，需登记真实凭证后才可标记授权。</p>
      <p>溯源水印：支持 PNG 图片格式标记检测；视频文件当前只保存旁路水印信息，尚未嵌入不可见水印。</p>
    </section>
  </div>
</template>

<style scoped>
.status-grid, .provider-grid { display: grid; grid-template-columns: repeat(auto-fit, minmax(180px, 1fr)); gap: 12px; }
.status-grid > div, .provider-group { border: 1px solid var(--line); border-radius: 8px; padding: 14px; }
.status-grid > div { display: flex; flex-direction: column; gap: 6px; }
.status-grid strong { font-size: 20px; }
.status-grid small { color: #6b7a80; }
.provider-group h3 { margin: 0 0 8px; }
.provider-row { display: flex; align-items: center; justify-content: space-between; padding: 7px 0; border-bottom: 1px solid var(--line); }
.provider-row:last-child { border-bottom: 0; }
.provider-detail { display: flex; flex-direction: column; gap: 4px; padding-right: 8px; }
.provider-detail small { color: var(--text-secondary, #6b7a80); }
.note { margin-top: 14px; }
</style>
