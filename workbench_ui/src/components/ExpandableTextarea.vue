<script setup lang="ts">
import { ref } from 'vue'
defineOptions({ inheritAttrs: false })
const props = withDefaults(defineProps<{ modelValue?: string; label: string; minRows?: number; maxRows?: number; disabled?: boolean }>(), { minRows: 8, maxRows: 12 })
const emit = defineEmits<{ 'update:modelValue': [value: string] }>()
const open = ref(false)
const draft = ref('')
function expand() { draft.value = props.modelValue || ''; open.value = true }
function apply() { emit('update:modelValue', draft.value); open.value = false }
</script>

<template>
  <div class="expandable-textarea">
    <el-input v-bind="$attrs" :model-value="modelValue" type="textarea" :rows="minRows" :autosize="{ minRows, maxRows }"
      resize="vertical" :disabled="disabled" @update:model-value="emit('update:modelValue', $event)" />
    <div class="text-tools"><span>{{ (modelValue || '').length }} 字符</span><el-button link type="primary" :disabled="disabled" @click="expand">展开编辑</el-button></div>
    <el-dialog v-model="open" :title="label" width="min(1000px, 94vw)" append-to-body :close-on-click-modal="false">
      <el-input v-model="draft" v-bind="$attrs" type="textarea" :rows="16" :autosize="{ minRows: 16, maxRows: 24 }" resize="vertical" />
      <p class="expanded-help">{{ draft.length }} 字符 · 应用后回填编辑区，点击页面的保存按钮后持久保存。</p>
      <template #footer><el-button @click="open = false">取消</el-button><el-button type="primary" @click="apply">应用到编辑区</el-button></template>
    </el-dialog>
  </div>
</template>
<style scoped>
.expandable-textarea { width: 100%; min-width: 0; }
.text-tools { display: flex; align-items: center; justify-content: space-between; color: var(--muted); font-size: 12px; margin-top: 4px; }
.expanded-help { color: var(--muted); font-size: 13px; }
</style>
