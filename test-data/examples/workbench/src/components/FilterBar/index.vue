<script setup lang="ts">
import { reactive, watch } from 'vue'
import { ElButton, ElInput, ElOption, ElSelect } from 'element-plus'
import type { UserQuery } from '@/types/user'

const props = withDefaults(defineProps<{ modelValue?: UserQuery; loading?: boolean }>(), { modelValue: () => ({ keyword: '', status: '' }), loading: false })
const emit = defineEmits<{ 'update:modelValue': [value: UserQuery]; search: [query: UserQuery]; reset: [] }>()
const form = reactive<UserQuery>({ ...props.modelValue })
watch(() => props.modelValue, (value) => Object.assign(form, value), { deep: true })
function search() { const query = { ...form }; emit('update:modelValue', query); emit('search', query) }
function reset() { Object.assign(form, { keyword: '', status: '' }); search(); emit('reset') }
</script>

<template>
  <form class="filter-bar" aria-label="成员筛选" @submit.prevent="search">
    <label>关键词<ElInput v-model="form.keyword" placeholder="姓名、邮箱或部门" clearable aria-label="关键词" /></label>
    <label>状态<ElSelect v-model="form.status" placeholder="全部状态" clearable aria-label="状态">
      <ElOption label="已启用" value="active" /><ElOption label="待审核" value="pending" /><ElOption label="已停用" value="disabled" />
    </ElSelect></label>
    <ElButton type="primary" native-type="submit" :loading="loading">查询</ElButton>
    <ElButton :disabled="loading" @click="reset">重置</ElButton>
    <slot name="actions" />
  </form>
</template>

<style scoped>
.filter-bar { display: flex; align-items: end; flex-wrap: wrap; gap: 14px; padding: 18px; border-radius: 10px; background: #f7f9fc; }
label { display: grid; gap: 8px; width: 210px; color: #607087; font-size: 13px; }
.el-button + .el-button { margin-left: 0; }
</style>
