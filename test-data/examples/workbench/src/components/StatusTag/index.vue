<script setup lang="ts">
import { computed } from 'vue'
import { ElTag } from 'element-plus'
import type { UserStatus } from '@/types/user'

const props = withDefaults(defineProps<{ status?: UserStatus; round?: boolean }>(), { status: 'active', round: true })
const presentation = computed(() => ({
  active: { type: 'success' as const, text: '已启用' },
  pending: { type: 'warning' as const, text: '待审核' },
  disabled: { type: 'info' as const, text: '已停用' },
})[props.status])
</script>

<template><ElTag :type="presentation.type" :round="round" effect="light"><slot>{{ presentation.text }}</slot></ElTag></template>
