<template>
  <section class="department-user-picker">
    <CascadeSelect
      v-model="departmentPath"
      :options="departmentOptions"
      placeholder="请选择部门"
      @change="handleDepartmentChange"
    />
    <RemoteSearchSelect
      v-model="selectedUserId"
      :fetch-options="fetchUsers"
      placeholder="搜索姓名或工号"
      @change="handleUserChange"
    />
    <slot name="footer" :department-id="currentDepartmentId" :user-id="selectedUserId" />
  </section>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'
import CascadeSelect from './CascadeSelect.vue'
import RemoteSearchSelect from './RemoteSearchSelect.vue'

interface DepartmentOption {
  label: string
  value: number
  children?: DepartmentOption[]
}

interface UserOption {
  label: string
  value: number
  employeeNo: string
}

interface DepartmentUserPickerProps {
  departmentOptions: DepartmentOption[]
  modelValue?: number
  disabledDepartmentIds?: number[]
  maxResult?: number
}

const props = withDefaults(defineProps<DepartmentUserPickerProps>(), {
  maxResult: 20,
  disabledDepartmentIds: () => [],
})

const emit = defineEmits<{
  (event: 'update:modelValue', value?: number): void
  (event: 'department-change', departmentId?: number): void
  (event: 'user-change', user?: UserOption): void
}>()

const departmentPath = ref<number[]>([])
const selectedUserId = ref<number | undefined>(props.modelValue)

const currentDepartmentId = computed(() => {
  return departmentPath.value[departmentPath.value.length - 1]
})

function handleDepartmentChange(value: number[]) {
  emit('department-change', value[value.length - 1])
}

async function fetchUsers(keyword: string) {
  const departmentId = currentDepartmentId.value
  if (!departmentId) return []
  return [
    { label: `张明 - ${keyword || 'FE0001'}`, value: 1001, employeeNo: 'FE0001' },
    { label: `李娜 - ${keyword || 'FE0002'}`, value: 1002, employeeNo: 'FE0002' },
  ].slice(0, props.maxResult)
}

function handleUserChange(value?: number, user?: UserOption) {
  emit('update:modelValue', value)
  emit('user-change', user)
}

function clear() {
  departmentPath.value = []
  selectedUserId.value = undefined
}

defineExpose({
  clear,
})
</script>

<!--
## 示例代码

```vue
<template>
  <DepartmentUserPicker
    v-model="form.ownerId"
    :department-options="departmentTree"
    :max-result="10"
    @department-change="handleDepartmentChange"
    @user-change="handleOwnerChange"
  >
    <template #footer="{ departmentId, userId }">
      <span>当前部门：{{ departmentId || '-' }}，负责人：{{ userId || '-' }}</span>
    </template>
  </DepartmentUserPicker>
</template>

<script setup lang="ts">
import { reactive } from 'vue'
import DepartmentUserPicker from './DepartmentUserPicker.vue'

const form = reactive({
  ownerId: undefined,
})

const departmentTree = [
  {
    label: '前端平台部',
    value: 1,
    children: [
      { label: '组件平台组', value: 11 },
      { label: '低代码平台组', value: 12 },
    ],
  },
]

function handleDepartmentChange(departmentId) {
  console.log('department changed', departmentId)
}

function handleOwnerChange(user) {
  console.log('owner changed', user)
}
</script>
```
-->
