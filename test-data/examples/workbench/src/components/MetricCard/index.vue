<script setup lang="ts">
import { computed } from 'vue'
import { formatNumber } from '@/utils/format'
import { chartColors } from '@theme/tokens'
import type { MetricCardProps } from './types'
import labels from './labels.json'
import './metric-card.css'

const props = withDefaults(defineProps<MetricCardProps>(), { title: '活跃成员', value: 1280, change: 8.6, description: '最近 30 天累计' })
const emit = defineEmits<{ detail: [title: string] }>()
const trend = computed(() => props.change >= 0 ? labels.increase : labels.decrease)
</script>

<template>
  <article class="metric-card" :style="{ '--metric-accent': chartColors.primary }">
    <header><h3>{{ title }}</h3><slot name="badge"><span class="metric-card__badge">本月</span></slot></header>
    <strong>{{ formatNumber(value) }}</strong>
    <p :class="{ 'metric-card__negative': change < 0 }">{{ change >= 0 ? '↑' : '↓' }} {{ Math.abs(change) }}% <span>{{ trend }}</span></p>
    <footer><span>{{ description }}</span><button type="button" @click="emit('detail', title)">{{ labels.action }}</button></footer>
  </article>
</template>
