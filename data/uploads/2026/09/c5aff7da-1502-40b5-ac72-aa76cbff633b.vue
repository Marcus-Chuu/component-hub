<template>
  <div class="ch-cascade-select">
    <el-cascader
      ref="cascaderRef"
      v-model="innerValue"
      :options="options"
      :props="cascaderProps"
      :placeholder="placeholder"
      :disabled="disabled"
      :clearable="clearable"
      :filterable="filterable"
      :collapse-tags="collapseTags"
      @change="handleChange"
      @clear="handleClear"
      @visible-change="handleVisibleChange"
    >
      <template #default="{ node, data }">
        <slot name="option" :node="node" :data="data">
          <span>{{ data.label }}</span>
          <span v-if="data.count" class="option-count">{{ data.count }}</span>
        </slot>
      </template>
      <template #empty>
        <slot name="empty">暂无可选数据</slot>
      </template>
    </el-cascader>
  </div>
</template>

<script setup lang="ts">
import { computed, ref, watch } from 'vue'

interface CascadeOption {
  label: string
  value: string | number
  disabled?: boolean
  count?: number
  children?: CascadeOption[]
}

interface CascadeSelectProps {
  modelValue?: Array<string | number>
  options: CascadeOption[]
  placeholder?: string
  disabled?: boolean
  clearable?: boolean
  filterable?: boolean
  multiple?: boolean
  checkStrictly?: boolean
  collapseTags?: boolean
  separator?: string
}

const props = withDefaults(defineProps<CascadeSelectProps>(), {
  modelValue: () => [],
  placeholder: '请选择',
  disabled: false,
  clearable: true,
  filterable: true,
  multiple: false,
  checkStrictly: false,
  collapseTags: true,
  separator: ' / ',
})

const emit = defineEmits<{
  (event: 'update:modelValue', value: Array<string | number>): void
  (event: 'change', value: Array<string | number>, selectedOptions: CascadeOption[]): void
  (event: 'clear'): void
  (event: 'visible-change', visible: boolean): void
}>()

const cascaderRef = ref()
const innerValue = ref<Array<string | number>>(props.modelValue)

const cascaderProps = computed(() => ({
  multiple: props.multiple,
  checkStrictly: props.checkStrictly,
  emitPath: true,
  value: 'value',
  label: 'label',
  children: 'children',
  disabled: 'disabled',
}))

watch(() => props.modelValue, (value) => {
  innerValue.value = value || []
})

function handleChange(value: Array<string | number>) {
  const selectedOptions = findSelectedOptions(props.options, value)
  emit('update:modelValue', value)
  emit('change', value, selectedOptions)
}

function handleClear() {
  emit('clear')
}

function handleVisibleChange(visible: boolean) {
  emit('visible-change', visible)
}

function findSelectedOptions(options: CascadeOption[], values: Array<string | number>) {
  const result: CascadeOption[] = []
  let current = options
  values.forEach((value) => {
    const matched = current.find((item) => item.value === value)
    if (matched) {
      result.push(matched)
      current = matched.children || []
    }
  })
  return result
}

function focus() {
  cascaderRef.value?.focus?.()
}

function blur() {
  cascaderRef.value?.blur?.()
}

function getCheckedNodes() {
  return cascaderRef.value?.getCheckedNodes?.() || []
}

defineExpose({
  focus,
  blur,
  getCheckedNodes,
})
</script>

<!--
## 示例代码

```vue
<template>
  <CascadeSelect
    v-model="form.regionPath"
    :options="regionOptions"
    placeholder="请选择省市区"
    @change="handleRegionChange"
    @clear="handleRegionClear"
  >
    <template #option="{ data }">
      <span>{{ data.label }}</span>
      <small v-if="data.count">共 {{ data.count }} 项</small>
    </template>
  </CascadeSelect>
</template>

<script setup lang="ts">
import { reactive } from 'vue'
import CascadeSelect from './CascadeSelect.vue'

const form = reactive({
  regionPath: ['zhejiang', 'hangzhou', 'xihu'],
})

const regionOptions = [
  {
    label: '浙江省',
    value: 'zhejiang',
    children: [
      {
        label: '杭州市',
        value: 'hangzhou',
        children: [
          { label: '西湖区', value: 'xihu', count: 12 },
          { label: '滨江区', value: 'binjiang', count: 8 },
        ],
      },
    ],
  },
]

function handleRegionChange(value, selectedOptions) {
  console.log('region changed', value, selectedOptions)
}

function handleRegionClear() {
  form.regionPath = []
}
</script>
```
-->
