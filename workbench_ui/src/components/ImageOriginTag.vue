<script setup lang="ts">
import { computed } from 'vue'
import type { ImageOrigin } from '@/types'
const props = defineProps<{ origin?: ImageOrigin }>()
const text = computed(() => props.origin === 'AI' ? 'AI 生成' : props.origin === 'REAL' ? '实拍图片' : '来源待确认')
</script>
<template><el-tag :type="origin === 'AI' ? 'warning' : origin === 'REAL' ? 'success' : 'info'" size="small" effect="light">{{ text }}</el-tag></template>
