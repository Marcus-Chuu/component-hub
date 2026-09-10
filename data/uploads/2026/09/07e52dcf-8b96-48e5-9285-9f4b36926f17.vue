<template>
  <el-select
    v-model="innerValue"
    remote
    filterable
    :remote-method="search"
    :loading="loading"
    :placeholder="placeholder"
    :disabled="disabled"
    :clearable="clearable"
    @change="handleChange"
    @clear="handleClear"
  >
    <el-option
      v-for="item in options"
      :key="item.value"
      :label="item.label"
      :value="item.value"
      :disabled="item.disabled"
    />
  </el-select>
</template>

<script setup lang="ts">
import { ref, watch } from 'vue'

interface SelectOption {
  label: string
  value: string | number
  disabled?: boolean
}

interface RemoteSearchSelectProps {
  modelValue?: string | number
  placeholder?: string
  disabled?: boolean
  clearable?: boolean
  debounce?: number
  fetchOptions: (keyword: string) => Promise<SelectOption[]>
}

const props = withDefaults(defineProps<RemoteSearchSelectProps>(), {
  placeholder: '请输入关键字搜索',
  disabled: false,
  clearable: true,
  debounce: 300,
})

const emit = defineEmits<{
  (event: 'update:modelValue', value?: string | number): void
  (event: 'change', value?: string | number, option?: SelectOption): void
  (event: 'clear'): void
  (event: 'search', keyword: string): void
}>()

const innerValue = ref(props.modelValue)
const loading = ref(false)
const options = ref<SelectOption[]>([])
let timer: number | undefined

watch(() => props.modelValue, (value) => {
  innerValue.value = value
})

function search(keyword: string) {
  window.clearTimeout(timer)
  timer = window.setTimeout(async () => {
    loading.value = true
    emit('search', keyword)
    options.value = await props.fetchOptions(keyword)
    loading.value = false
  }, props.debounce)
}

function handleChange(value?: string | number) {
  const option = options.value.find((item) => item.value === value)
  emit('update:modelValue', value)
  emit('change', value, option)
}

function handleClear() {
  emit('clear')
}

function reload(keyword = '') {
  search(keyword)
}

defineExpose({
  reload,
})
</script>

<!--
## 示例代码

```vue
<template>
  <RemoteSearchSelect
    v-model="selectedProjectId"
    :fetch-options="queryProjects"
    placeholder="搜索项目名称或编码"
    @change="handleProjectChange"
    @search="trackKeyword"
  />
</template>

<script setup lang="ts">
import { ref } from 'vue'
import RemoteSearchSelect from './RemoteSearchSelect.vue'

const selectedProjectId = ref()

async function queryProjects(keyword: string) {
  return [
    { label: `营销系统 - ${keyword || '默认'}`, value: 101 },
    { label: `权限系统 - ${keyword || '默认'}`, value: 102 },
  ]
}

function handleProjectChange(value, option) {
  console.log('selected project', value, option)
}

function trackKeyword(keyword: string) {
  console.log('search keyword', keyword)
}
</script>
```
-->
