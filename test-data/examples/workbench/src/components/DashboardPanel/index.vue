<script setup lang="ts">
import { computed, ref } from 'vue'
import { ElAlert } from 'element-plus'
import MetricCard from '@/components/MetricCard/index.vue'
import FilterBar from '@/components/FilterBar/index.vue'
import UserTable from '@/components/UserTable/index.vue'
import { useUserDirectory } from '@/composables/useUserDirectory'
import type { UserQuery, UserRecord } from '@/types/user'

withDefaults(defineProps<{ title?: string }>(), { title: '成员运营概览' })
const emit = defineEmits<{ 'view-user': [user: UserRecord]; 'view-metric': [title: string] }>()
const query = ref<UserQuery>({ keyword: '', status: '' })
const { rows, loading, error, reload } = useUserDirectory()
const active = computed(() => rows.value.filter((user) => user.status === 'active').length)
const pending = computed(() => rows.value.filter((user) => user.status === 'pending').length)
</script>

<template>
  <section class="dashboard-panel">
    <header><h2>{{ title }}</h2><slot name="toolbar"><span>虚构数据 · 可交互演示</span></slot></header>
    <div class="metrics"><MetricCard title="成员总数" :value="rows.length" @detail="emit('view-metric', $event)" /><MetricCard title="活跃成员" :value="active" :change="12.5" @detail="emit('view-metric', $event)" /><MetricCard title="待审核" :value="pending" :change="-3.2" @detail="emit('view-metric', $event)" /></div>
    <FilterBar v-model="query" :loading="loading" @search="reload" />
    <ElAlert v-if="error" :title="error" type="error" :closable="false" />
    <UserTable :rows="rows" :loading="loading" @edit="emit('view-user', $event)" />
  </section>
</template>

<style scoped>
.dashboard-panel { display: grid; gap: 22px; color: #25334b; }
header { display: flex; align-items: center; justify-content: space-between; gap: 12px; }
h2 { margin: 0; font-size: 18px; } header span { color: #8591a5; font-size: 12px; }
.metrics { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 18px; }
@media (max-width: 650px) { .metrics { grid-template-columns: 1fr; } }
</style>
