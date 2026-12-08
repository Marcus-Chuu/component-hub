<script setup lang="ts">
/** 自包含按钮：优先用于单文件上传、Props 编辑及事件日志测试。 */
interface HubButtonProps {
  /** 显示文字；也可以通过 default 插槽替换。 */
  label?: string
  variant?: 'primary' | 'secondary' | 'danger'
  disabled?: boolean
  loading?: boolean
}
withDefaults(defineProps<HubButtonProps>(), { label: '提交申请', variant: 'primary', disabled: false, loading: false })
const emit = defineEmits<{ click: [event: MouseEvent] }>()
</script>

<template>
  <button type="button" class="hub-button" :class="`hub-button--${variant}`" :disabled="disabled || loading" :aria-busy="loading" @click="emit('click', $event)">
    <span v-if="loading" aria-hidden="true">◌</span><slot>{{ loading ? '处理中…' : label }}</slot>
  </button>
</template>

<style scoped>
.hub-button { display: inline-flex; align-items: center; gap: 8px; padding: 10px 20px; border: 1px solid transparent; border-radius: 8px; background: #4d72ef; color: white; font: inherit; cursor: pointer; }
.hub-button--secondary { color: #3f5da8; border-color: #ccd7ef; background: #eef3ff; }
.hub-button--danger { background: #c9414d; }
.hub-button:disabled { opacity: .55; cursor: not-allowed; }
.hub-button:focus-visible { outline: 3px solid #aabff5; outline-offset: 3px; }
</style>
