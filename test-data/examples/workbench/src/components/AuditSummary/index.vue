<script setup lang="ts">
import { computed } from 'vue'
import { ElProgress } from 'element-plus'
import { formatPercentage } from '@workbench/utils'

/** 可选高级测试：本地 file: 私有包需要服务端依赖打包，不属于默认预览运行时。 */
const props = withDefaults(defineProps<{ approved?: number; total?: number }>(), { approved: 18, total: 24 })
const percentage = computed(() => props.total > 0 ? Math.max(0, Math.min(100, Math.round(props.approved / props.total * 100))) : 0)
</script>

<template>
  <article class="audit-summary"><h3>申请审核进度</h3><p>{{ approved }} / {{ total }} 项已完成 · {{ formatPercentage(approved, total) }}</p><ElProgress :percentage="percentage" /><slot name="footer"><small>依赖 @workbench/utils 本地企业包</small></slot></article>
</template>

<style scoped>
.audit-summary { padding: 24px; border: 1px solid #e0e6ef; border-radius: 12px; background: white; color: #293650; }
h3 { margin: 0 0 14px; font-size: 16px; } p, small { color: #74839b; font-size: 13px; } small { display: block; margin-top: 14px; }
</style>
