<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { ElButton, ElEmpty, ElPagination, ElTable, ElTableColumn } from 'element-plus'
import type { TableInstance } from 'element-plus'
import StatusTag from '@/components/StatusTag/index.vue'
import { demoUsers } from '@/mocks/users'
import { formatDate } from '@/utils/format'
import type { UserRecord } from '@/types/user'

const props = withDefaults(defineProps<{ rows?: UserRecord[]; loading?: boolean; pageSize?: number }>(), { rows: () => demoUsers.map((user) => ({ ...user })), loading: false, pageSize: 5 })
const emit = defineEmits<{ edit: [user: UserRecord]; 'selection-change': [users: UserRecord[]] }>()
const page = ref(1)
const table = ref<TableInstance>()
const safePageSize = computed(() => Math.max(1, Math.floor(props.pageSize) || 5))
const visibleRows = computed(() => props.rows.slice((page.value - 1) * safePageSize.value, page.value * safePageSize.value))
watch([() => props.rows, safePageSize], () => { page.value = 1 })
function clearSelection() { table.value?.clearSelection() }
defineExpose({ clearSelection })
</script>

<template>
  <section class="user-table" :aria-busy="loading">
    <p v-if="loading" role="status" class="loading-message">正在加载成员…</p>
    <ElTable ref="table" :data="visibleRows" row-key="id" stripe @selection-change="emit('selection-change', $event)">
      <ElTableColumn type="selection" width="48" />
      <ElTableColumn label="成员" min-width="200"><template #default="{ row }"><b>{{ row.name }}</b><small>{{ row.email }}</small></template></ElTableColumn>
      <ElTableColumn prop="department" label="部门" min-width="140" />
      <ElTableColumn prop="role" label="角色" min-width="110" />
      <ElTableColumn label="状态" width="110"><template #default="{ row }"><StatusTag :status="row.status" /></template></ElTableColumn>
      <ElTableColumn label="加入时间" min-width="125"><template #default="{ row }">{{ formatDate(row.joinedAt) }}</template></ElTableColumn>
      <ElTableColumn label="操作" width="110"><template #default="{ row }"><slot name="actions" :user="row"><ElButton link type="primary" :disabled="loading" @click="emit('edit', row as UserRecord)">查看</ElButton></slot></template></ElTableColumn>
      <template #empty><ElEmpty :description="loading ? '加载中' : '暂无匹配成员'" :image-size="64" /></template>
    </ElTable>
    <footer><span>共 {{ rows.length }} 位成员</span><ElPagination v-model:current-page="page" :page-size="safePageSize" :total="rows.length" layout="prev, pager, next" :disabled="loading" /></footer>
  </section>
</template>

<style scoped>
.user-table { padding: 18px; border: 1px solid #e1e6ef; border-radius: 12px; background: white; }
small { display: block; margin-top: 5px; color: #8794a7; font-size: 12px; }
footer { display: flex; justify-content: space-between; align-items: center; gap: 12px; margin-top: 18px; color: #74839b; font-size: 13px; }
.loading-message { color: #4d72ef; }
</style>
