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
      <div class="band-title"><div><h2>文旅资料</h2><p class="sub">管理生成参考素材，检索浙江城市、景区与非遗资料。</p></div><el-button type="primary" @click="router.push('/generate')">生成视频文案与分镜</el-button></div>
      <Stage2Materials />
    </section>
    <el-alert v-if="error" :title="error" type="error" :closable="false" />
    <section class="band">
      <div class="band-title"><div><h2>文旅资料检索</h2><p class="sub">查询素材库中的景区、城市及非遗资料。</p></div></div>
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
.search-form { display: grid; grid-template-columns: minmax(180px, 1fr) 160px 140px auto; gap: 12px; }
.search-result { border-top: 1px solid var(--line); margin-top: 16px; padding-top: 16px; }
.search-result .el-tag { margin-left: 12px; }
.search-result p { white-space: pre-wrap; line-height: 1.8; }
@media (max-width: 800px) { .search-form { grid-template-columns: 1fr; } }
@media (max-width: 720px) {
  .text-tools { padding: 12px; }
  .band { padding: 16px; }
  .band-title { flex-wrap: wrap; gap: 12px; }
}
</style>
