<script setup lang="ts">
import { ref } from 'vue'
import HubButton from '@/components/HubButton/index.vue'
import StatusTag from '@/components/StatusTag/index.vue'
import MetricCard from '@/components/MetricCard/index.vue'
import UserForm from '@/components/UserForm/index.vue'
const events = ref<string[]>([])
function log(message: string) { events.value = [message, ...events.value].slice(0, 6) }
</script>

<template>
  <div class="page-heading"><h1>组件示例</h1><p>对照这里的实际交互，验收组件中心生成的 Props / Events / Slots / Methods。</p></div>
  <div class="stack">
    <section class="surface"><h2>按钮与状态</h2><div class="examples-row"><HubButton @click="log('HubButton: click')" /><HubButton variant="secondary">自定义插槽文字</HubButton><HubButton loading /><HubButton disabled /><StatusTag /><StatusTag status="pending" /><StatusTag status="disabled" /></div></section>
    <div class="examples-grid"><MetricCard @detail="log(`MetricCard: detail ${$event}`)"><template #badge>自定义 badge 插槽</template></MetricCard><MetricCard title="错误请求" :value="12" :change="-4.5" /></div>
    <UserForm :initial-value="{ name: '测试成员', email: 'new@example.com' }" @submit="log(`UserForm: submit ${$event.email}`)" @cancel="log('UserForm: cancel')" />
    <section class="surface" aria-live="polite"><h2>最近事件</h2><p v-if="!events.length">点击组件按钮查看事件。</p><ul><li v-for="(event, index) in events" :key="index">{{ event }}</li></ul></section>
  </div>
</template>

<style scoped>
.examples-row { display: flex; flex-wrap: wrap; align-items: center; gap: 12px; }
.examples-grid { display: grid; grid-template-columns: repeat(auto-fit, minmax(250px, 1fr)); gap: 24px; }
h2 { font-size: 17px; }
</style>
