import { defineStore } from 'pinia'
import { ref } from 'vue'
import type { AuditLog, SafetySettings } from '@/types'
import { formatDate } from '@/utils/mock'
import { probeBackend } from '@/api/modules'
import { useTaskStore } from '@/stores/tasks'

const seedLogs = (): AuditLog[] => [
  { id: 'L-2001', action: '创建生成任务 VT-20260803-002', operator: '项目组', createdAt: '2026/08/03 14:05', level: 'info' },
  { id: 'L-2002', action: '更新模型接入配置', operator: '管理员', createdAt: '2026/08/03 13:20', level: 'info' },
  { id: 'L-2003', action: '上传素材 安吉竹海航拍.jpg', operator: '项目组', createdAt: '2026/08/02 10:02', level: 'warning' }
]

export const useUserStore = defineStore('user', () => {
  const profile = ref({ name: '项目组', role: '管理员', quotaUsed: 46, quotaTotal: 100 })
  const safety = ref<SafetySettings>({ textFilter: true, imageDetect: true, watermark: true, licenseCheck: true })
  const backendMode = ref(false)
  const backendProbing = ref(false)
  const modelConfig = ref({
    apiBase: 'http://localhost:8000/v1',
    scriptModel: 'gpt-4o-mini',
    imageModel: 'dall-e-3',
    ttsModel: 'tts-1'
  })
  const logs = ref<AuditLog[]>(seedLogs())

  function addLog(action: string, level: AuditLog['level'] = 'info') {
    logs.value.unshift({ id: `L-${Date.now()}`, action, operator: profile.value.name, createdAt: formatDate(new Date()), level })
  }

  function toggleSafety(key: keyof SafetySettings, value: boolean) {
    safety.value[key] = value
    addLog(`内容安全：${key} ${value ? '开启' : '关闭'}`)
  }

  async function setBackendMode(value: boolean) {
    backendProbing.value = true
    const available = await probeBackend()
    backendProbing.value = false
    if (value && !available) {
      addLog('后端服务不可用，工作台保持演示模式', 'warning')
      backendMode.value = false
      useTaskStore().setBackendReady(false)
      return false
    }
    backendMode.value = value
    useTaskStore().setBackendReady(value)
    addLog(value ? '已切换为后端联调模式' : '已切换为演示模式')
    return true
  }

  function saveModelConfig() {
    addLog('模型接入配置已保存')
  }

  return { profile, safety, modelConfig, logs, backendMode, backendProbing, addLog, toggleSafety, saveModelConfig, setBackendMode }
})
