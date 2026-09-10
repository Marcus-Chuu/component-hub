<script setup lang="ts">
import type { ButtonProps } from './types'

withDefaults(defineProps<ButtonProps>(), {
  type: 'primary',
  disabled: false,
  loading: false,
})

const emit = defineEmits<{ click: [event: MouseEvent] }>()
</script>

<template>
  <button class="ch-button" :class="`is-${type}`" :disabled="disabled || loading" @click="emit('click', $event)">
    <span v-if="loading">处理中…</span>
    <slot v-else />
  </button>
</template>
