<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { IconArrowLeft, IconCode } from '@tabler/icons-vue'
import { adminApi, type ComponentDetail } from '../../api/admin'
import DynamicComponentPreview from '../../components/DynamicComponentPreview.vue'
import MarkdownContent from '../../components/MarkdownContent.vue'

const route = useRoute()
const router = useRouter()
const detail = ref<ComponentDetail>()
onMounted(async () => { detail.value = await adminApi.component(Number(route.params.id)) })
</script>

<template>
  <div class="preview-page admin-page">
    <header class="admin-page-head">
      <div><span class="page-kicker">草稿预览</span><h1>{{ detail?.basicInfo.name || '加载中…' }}</h1><p>以下内容按前台文档结构预览，确认无误后返回编辑页发布。</p></div>
      <button class="secondary-button" @click="router.push(`/admin/components/${route.params.id}/edit`)"><IconArrowLeft :size="17" />返回编辑</button>
    </header>
    <section v-if="detail" class="preview-document editor-panel">
      <div class="preview-title"><span><IconCode :size="25" /></span><div><h2>{{ detail.basicInfo.name }}</h2><p>{{ detail.basicInfo.code }} · {{ detail.basicInfo.versionNo || '未填写版本' }}</p></div></div>
      <p class="preview-summary">{{ detail.basicInfo.summary || '暂无组件简介' }}</p>
      <DynamicComponentPreview
        v-if="detail.preview"
        :component-code="detail.basicInfo.code"
        :preview="detail.preview"
        :attributes="detail.props"
        :events="detail.events"
        :slots="detail.slots"
      />
      <section class="documentation-block"><h3>使用说明</h3><MarkdownContent :source="detail.basicInfo.usageGuide" empty-text="暂无使用说明" /></section>
      <section class="documentation-block"><h3>无障碍说明</h3><MarkdownContent :source="detail.basicInfo.accessibilityGuide" empty-text="暂无无障碍说明" /></section>
      <section class="documentation-block"><h3>兼容性说明</h3><MarkdownContent :source="detail.basicInfo.compatibilityGuide" empty-text="暂无兼容性说明" /></section>

      <h3>Attributes</h3>
      <table><thead><tr><th>属性名</th><th>说明</th><th>类型</th><th>默认值</th><th>必填</th></tr></thead><tbody><tr v-for="item in detail.props" :key="item.name"><td>{{ item.name }}</td><td>{{ item.description }}</td><td>{{ item.dataType }}</td><td>{{ item.defaultValue }}</td><td>{{ item.required ? '是' : '否' }}</td></tr></tbody></table>
      <h3>Events</h3>
      <table><thead><tr><th>事件名</th><th>说明</th><th>回调参数</th><th>返回值</th></tr></thead><tbody><tr v-for="item in detail.events" :key="item.name"><td>{{ item.name }}</td><td>{{ item.description }}</td><td>{{ item.callbackParams }}</td><td>{{ item.returnType }}</td></tr></tbody></table>
      <h3>Slots</h3>
      <table><thead><tr><th>插槽名</th><th>说明</th><th>作用域参数</th><th>回退内容</th></tr></thead><tbody><tr v-for="item in detail.slots" :key="item.name"><td>{{ item.name }}</td><td>{{ item.description }}</td><td>{{ item.slotProps }}</td><td>{{ item.fallbackContent }}</td></tr></tbody></table>
      <h3>Methods</h3>
      <table><thead><tr><th>方法名</th><th>说明</th><th>参数</th><th>返回类型</th><th>异步</th></tr></thead><tbody><tr v-for="item in detail.methods" :key="item.name"><td>{{ item.name }}</td><td>{{ item.description }}</td><td>{{ item.methodParams }}</td><td>{{ item.returnType }}</td><td>{{ item.asyncMethod ? '是' : '否' }}</td></tr></tbody></table>
      <h3>CSS Variables</h3>
      <table><thead><tr><th>变量名</th><th>说明</th><th>默认值</th><th>作用域</th></tr></thead><tbody><tr v-for="item in detail.cssVariables" :key="item.name"><td>{{ item.name }}</td><td>{{ item.description }}</td><td>{{ item.defaultValue }}</td><td>{{ item.scopeName }}</td></tr></tbody></table>
      <h3>Dependencies</h3>
      <table><thead><tr><th>包名 / 资源</th><th>版本</th><th>类型</th><th>必需</th><th>说明</th></tr></thead><tbody><tr v-for="item in detail.dependencies" :key="item.packageName"><td>{{ item.packageName }}</td><td>{{ item.versionRange }}</td><td>{{ item.dependencyType }}</td><td>{{ item.required ? '是' : '否' }}</td><td>{{ item.description }}</td></tr></tbody></table>

      <h3>示例</h3><article v-for="item in detail.examples" :key="item.title"><h4>{{ item.title }}</h4><pre>{{ item.sourceCode }}</pre></article>
    </section>
  </div>
</template>
