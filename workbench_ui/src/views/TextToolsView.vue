<script setup lang="ts">
import { ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { searchStage2Materials } from '@/api/modules'
import Stage2Materials from '@/components/Stage2Materials.vue'

const router = useRouter()
const query = ref('')
const sceneType = ref('')
const topK = ref(5)
const searching = ref(false)
const searchResults = ref<Awaited<ReturnType<typeof searchStage2Materials>>>([])
const searchDone = ref(false)
const error = ref('')
function message(e: any) { return e?.response?.data?.message || e?.message || '阶段二请求失败' }
async function search() {
  if (!query.value.trim() || searching.value) return
  searching.value = true; error.value = ''; searchDone.value = false; searchResults.value = []
  try { searchResults.value = await searchStage2Materials(query.value.trim(), sceneType.value, topK.value); searchDone.value = true }
  catch (e) { error.value = message(e); ElMessage.error(error.value) }
  finally { searching.value = false }
}
</script>

<template>
  <div class="page text-tools">
    <section class="band">
      <div class="band-title"><div><h2>文旅资料</h2><p class="sub">上传文案参考文本，检索城市、景区等文旅知识。</p></div><el-button type="primary" @click="router.push('/generate')">生成视频文案与分镜</el-button></div>
      <Stage2Materials />
    </section>
    <el-alert v-if="error" :title="error" type="error" :closable="false" />
    <section class="band image-reference-band">
      <div><h2>参考图片</h2><p class="sub">图片统一在素材库保存，区分实拍与 AI 图片，并保留授权状态。在生成配置中选择本次项目的图片，或在分镜工作台替换指定镜头。</p></div>
      <div class="image-reference-actions"><el-button @click="router.push('/assets')">打开素材库</el-button><el-button type="primary" plain @click="router.push({ path: '/generate', query: { pickImages: '1' } })">选用图片并配置生成</el-button></div>
    </section>
    <section class="band">
      <div class="band-title"><div><h2>文旅知识检索</h2><p class="sub">查询文旅知识库中的文字资料；图片和媒体文件请在素材库查看。</p></div></div>
      <form class="search-form" @submit.prevent="search">
        <el-input v-model="query" aria-label="文旅检索词" placeholder="例如：西湖历史、龙泉青瓷、乌镇夜景" />
        <el-select v-model="sceneType" aria-label="资料分类"><el-option label="全部资料" value="" /><el-option label="城市形象" value="城市形象宣传" /><el-option label="景区推荐" value="景区推荐" /><el-option label="非遗文化" value="非遗文化传播" /></el-select>
        <el-input-number v-model="topK" :min="1" :max="20" aria-label="结果数量" />
        <el-button type="primary" native-type="submit" :loading="searching" :disabled="!query.trim() || searching">检索</el-button>
      </form>
      <p v-if="searchDone && !searchResults.length" class="muted">未找到匹配资料。</p>
      <article v-for="(item, index) in searchResults" :key="index" class="search-result"><strong>{{ item.material_name }}</strong><el-tag size="small">{{ item.scene_type }}</el-tag><p>{{ item.content }}</p></article>
    </section>
  </div>
</template>

<style scoped>
.el-select { width: 100%; }
.image-reference-band { display: flex; align-items: center; justify-content: space-between; gap: 20px; }
.image-reference-band h2 { margin: 0 0 8px; font-size: 18px; }
.image-reference-actions { display: flex; flex-wrap: wrap; flex-shrink: 0; gap: 8px; }
.image-reference-actions .el-button { margin-left: 0; }
.search-form { display: grid; grid-template-columns: minmax(180px, 1fr) 160px 140px auto; gap: 12px; }
.search-result { border-top: 1px solid var(--line); margin-top: 16px; padding-top: 16px; }
.search-result .el-tag { margin-left: 12px; }
.search-result p { white-space: pre-wrap; line-height: 1.8; }
@media (max-width: 800px) { .search-form { grid-template-columns: 1fr; } .image-reference-band { align-items: flex-start; flex-direction: column; } }
@media (max-width: 720px) {
  .text-tools { padding: 12px; }
  .band { padding: 16px; }
  .band-title { flex-wrap: wrap; gap: 12px; }
}
</style>
