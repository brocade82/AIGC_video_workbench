<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Delete, DocumentAdd, Picture, RefreshRight, VideoPlay } from '@element-plus/icons-vue'
import { deletePoster, fetchPosters, updatePoster } from '@/api/modules'

const router = useRouter()
const posters = ref<any[]>([])
const selectedId = ref<number | null>(null)
const saving = ref(false)

const form = reactive({
  city: '杭州',
  scenicSpot: '',
  theme: '自然风光',
  style: '唯美抒情',
  customMaterials: '',
  headline: '',
  subtitle: '',
  body: '',
  tagline: '',
  styleKeywords: '国风,水墨,雅致'
})

const selected = computed(() => posters.value.find((p) => p.id === selectedId.value) ?? null)

async function loadPosters() {
  posters.value = await fetchPosters()
  if (!selectedId.value && posters.value.length) {
    selectPoster(posters.value[0])
  } else if (selectedId.value) {
    const exists = posters.value.find((p) => p.id === selectedId.value)
    if (exists) fillForm(exists)
  }
}

function fillForm(poster: any) {
  selectedId.value = poster.id
  form.city = poster.city || '杭州'
  form.scenicSpot = poster.scenicSpot || ''
  form.theme = poster.theme || '综合'
  form.style = poster.style || '国风'
  form.customMaterials = poster.customMaterials || ''
  form.headline = poster.headline || ''
  form.subtitle = poster.subtitle || ''
  form.body = poster.body || ''
  form.tagline = poster.tagline || ''
  form.styleKeywords = poster.styleKeywords || '国风,水墨,雅致'
}

function selectPoster(poster: any) {
  fillForm(poster)
}

async function save() {
  if (!selectedId.value) {
    ElMessage.warning('请先选择一张海报')
    return
  }
  saving.value = true
  try {
    const result = await updatePoster(selectedId.value, { ...form })
    await loadPosters()
    if (result.id) selectedId.value = result.id
    ElMessage.success('海报已保存并重新生成')
  } catch (error: any) {
    ElMessage.error(error?.message || '海报更新失败')
  } finally {
    saving.value = false
  }
}

async function removePoster(id: number) {
  try {
    await ElMessageBox.confirm('删除后该海报记录不可恢复，确认删除？', '删除海报', { type: 'warning' })
    await deletePoster(id)
    if (selectedId.value === id) selectedId.value = null
    await loadPosters()
    ElMessage.success('海报已删除')
  } catch {
    // 用户取消
  }
}

onMounted(loadPosters)
</script>

<template>
  <div class="page">
    <div class="band-title">
      <div>
        <h2>海报库</h2>
        <p class="sub">查看、编辑并重新生成已保存的宣传海报</p>
      </div>
      <div class="toolbar">
        <el-button type="primary" :icon="DocumentAdd" @click="router.push({ path: '/generate', query: { type: 'poster' } })">新建海报</el-button>
        <el-button :icon="RefreshRight" @click="loadPosters">刷新</el-button>
      </div>
    </div>

    <div v-if="!posters.length" class="band">
      <div class="empty-tip">还没有海报，先到生成配置页选择“宣传海报”生成一张</div>
    </div>

    <div v-else class="poster-layout">
      <section class="band poster-list-band">
        <div class="list-head">
          <span>共 {{ posters.length }} 张</span>
        </div>
        <div class="poster-list">
          <button
            v-for="poster in posters"
            :key="poster.id"
            type="button"
            class="poster-thumb-card"
            :class="{ active: poster.id === selectedId }"
            @click="selectPoster(poster)"
          >
            <img :src="poster.url" :alt="poster.title" />
            <div>
              <strong>{{ poster.title }}</strong>
              <span>{{ poster.updatedAt?.replace('T', ' ').slice(0, 16) }}</span>
            </div>
          </button>
        </div>
      </section>

      <section class="band poster-edit-band">
        <div class="band-title">
          <div>
            <h2>{{ selected?.title || '海报编辑' }}</h2>
            <p class="sub">保存后会重新渲染 PNG 并更新水印</p>
          </div>
          <div class="toolbar">
            <el-button type="danger" plain :icon="Delete" @click="selected && removePoster(selected.id)">删除</el-button>
            <el-button type="primary" :icon="Picture" :loading="saving" @click="save">保存并重新生成</el-button>
          </div>
        </div>

        <div v-if="selected" class="poster-editor">
          <div class="poster-preview-frame">
            <img :src="selected.url" :alt="selected.title" />
          </div>
          <div class="poster-form">
            <div class="form-grid">
              <el-form-item label="城市">
                <el-input v-model="form.city" />
              </el-form-item>
              <el-form-item label="景区">
                <el-input v-model="form.scenicSpot" />
              </el-form-item>
              <el-form-item label="主题">
                <el-input v-model="form.theme" />
              </el-form-item>
              <el-form-item label="风格">
                <el-input v-model="form.style" />
              </el-form-item>
            </div>
            <el-form-item label="主标题">
              <el-input v-model="form.headline" maxlength="12" show-word-limit />
            </el-form-item>
            <el-form-item label="副标题">
              <el-input v-model="form.subtitle" maxlength="20" show-word-limit />
            </el-form-item>
            <el-form-item label="宣传语">
              <el-input v-model="form.customMaterials" type="textarea" :rows="2" resize="none" maxlength="120" show-word-limit />
            </el-form-item>
            <el-form-item label="正文">
              <el-input v-model="form.body" type="textarea" :rows="4" resize="none" maxlength="120" show-word-limit />
            </el-form-item>
            <el-form-item label="底部标语">
              <el-input v-model="form.tagline" maxlength="24" show-word-limit />
            </el-form-item>
            <el-form-item label="风格关键词（逗号分隔）">
              <el-input v-model="form.styleKeywords" />
            </el-form-item>
          </div>
        </div>
      </section>
    </div>
  </div>
</template>

<style scoped>
.poster-layout {
  display: grid;
  grid-template-columns: 280px minmax(0, 1fr);
  gap: 14px;
  align-items: start;
}

.list-head {
  font-size: 12px;
  color: var(--muted);
  margin-bottom: 10px;
}

.poster-list {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.poster-thumb-card {
  border: 1px solid var(--line);
  border-radius: 8px;
  overflow: hidden;
  background: #fff;
  padding: 0;
  text-align: left;
  cursor: pointer;
}

.poster-thumb-card.active {
  border-color: var(--primary);
  box-shadow: 0 0 0 2px rgba(15, 118, 110, .14);
}

.poster-thumb-card img {
  width: 100%;
  height: 160px;
  object-fit: cover;
  display: block;
  background: #eee;
}

.poster-thumb-card div {
  padding: 8px 10px;
  display: flex;
  flex-direction: column;
  gap: 3px;
}

.poster-thumb-card strong {
  font-size: 13px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.poster-thumb-card span {
  font-size: 11px;
  color: var(--muted);
}

.poster-editor {
  display: grid;
  grid-template-columns: minmax(0, 1fr) minmax(300px, 44%);
  gap: 18px;
  align-items: start;
}

.poster-preview-frame {
  border: 1px solid var(--line);
  border-radius: 8px;
  overflow: hidden;
  background: #102325;
}

.poster-preview-frame img {
  width: 100%;
  max-height: 78vh;
  object-fit: contain;
  display: block;
}

.poster-form {
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.form-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 0 12px;
}

@media (max-width: 1100px) {
  .poster-layout {
    grid-template-columns: 1fr;
  }
  .poster-list {
    flex-direction: row;
    overflow-x: auto;
  }
  .poster-thumb-card {
    flex: 0 0 190px;
  }
}

@media (max-width: 760px) {
  .poster-editor {
    grid-template-columns: 1fr;
  }
  .form-grid {
    grid-template-columns: 1fr;
  }
}
</style>
