<script setup lang="ts">
import { ref } from 'vue'
import { ElAlert, ElButton, ElDialog } from 'element-plus'
import FilterBar from '@/components/FilterBar/index.vue'
import UserTable from '@/components/UserTable/index.vue'
import UserForm from '@/components/UserForm/index.vue'
import { useUserDirectory } from '@/composables/useUserDirectory'
import { createUser } from '@/api/users'
import type { UserInput, UserQuery, UserRecord } from '@/types/user'

const { rows, loading, error, reload } = useUserDirectory()
const query = ref<UserQuery>({ keyword: '', status: '' })
const creating = ref(false)
const submitting = ref(false)
const saveError = ref('')
const selected = ref<UserRecord>()
async function save(input: UserInput) {
  submitting.value = true
  saveError.value = ''
  try { await createUser(input); creating.value = false; await reload(query.value) }
  catch (cause) { saveError.value = cause instanceof Error ? cause.message : '保存失败' }
  finally { submitting.value = false }
}
</script>

<template>
  <div class="page-heading"><h1>成员管理</h1><p>模拟搜索、状态筛选、分页、异步加载、表单校验和重复邮箱错误处理。</p></div>
  <div class="stack"><FilterBar v-model="query" :loading="loading" @search="reload"><template #actions><ElButton type="success" @click="creating = true; saveError = ''">新增成员</ElButton></template></FilterBar><ElAlert v-if="error" :title="error" type="error" :closable="false" /><UserTable :rows="rows" :loading="loading" @edit="selected = $event" /></div>
  <ElDialog v-model="creating" title="新增成员" width="560px" destroy-on-close :close-on-click-modal="!submitting" :show-close="!submitting" :close-on-press-escape="!submitting"><ElAlert v-if="saveError" :title="saveError" type="error" :closable="false" /><UserForm :submitting="submitting" @submit="save" @cancel="creating = false" /></ElDialog>
  <ElDialog :model-value="!!selected" title="成员详情" width="420px" @close="selected = undefined"><p>{{ selected?.name }} · {{ selected?.role }}</p><p>{{ selected?.email }}</p></ElDialog>
</template>
