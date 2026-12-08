<script setup lang="ts">
import { ref } from 'vue'
import { ElDialog } from 'element-plus'
import DashboardPanel from '@/components/DashboardPanel/index.vue'
import AuditSummary from '@/components/AuditSummary/index.vue'
import type { UserRecord } from '@/types/user'
const selected = ref<UserRecord>()
const metric = ref('')
</script>

<template>
  <div class="page-heading"><h1>运营总览</h1><p>从数据卡片到业务面板，验证真实组件的依赖、交互与结构化文档。</p></div>
  <div class="stack"><DashboardPanel @view-user="selected = $event" @view-metric="metric = $event" /><AuditSummary /></div>
  <ElDialog :model-value="!!selected" title="成员详情" width="420px" @close="selected = undefined"><p>{{ selected?.name }} · {{ selected?.department }}</p><p>{{ selected?.email }}</p></ElDialog>
  <ElDialog :model-value="!!metric" title="指标详情" width="420px" @close="metric = ''"><p>{{ metric }}：此处模拟明细抽屉的业务入口。</p></ElDialog>
</template>
