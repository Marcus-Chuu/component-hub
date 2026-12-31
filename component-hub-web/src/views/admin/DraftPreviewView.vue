<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { IconArrowLeft, IconCode, IconCopy } from '@tabler/icons-vue'
import { ElMessage } from 'element-plus'
import { adminApi, type ComponentDetail } from '../../api/admin'
import DynamicComponentPreview from '../../components/DynamicComponentPreview.vue'
import ExampleStaticPreview from '../../components/ExampleStaticPreview.vue'
import ApiParameter from '../../components/ApiParameter.vue'
import MarkdownContent from '../../components/MarkdownContent.vue'
import { copyText } from '../../utils/clipboard'

const route = useRoute()
const router = useRouter()
const detail = ref<ComponentDetail>()
const loading = ref(true)
const error = ref('')

const typeLabel = computed(() => (detail.value?.basicInfo.componentType === 'BUSINESS' ? '业务组件' : '基础组件'))

async function load() {
  loading.value = true
  error.value = ''
  try {
    detail.value = await adminApi.component(Number(route.params.id))
  } catch {
    error.value = '草稿详情加载失败，请返回编辑页重试'
  } finally {
    loading.value = false
  }
}

async function copyCode(source: string) {
  if (await copyText(source)) ElMessage.success('示例代码已复制')
  else ElMessage.warning('复制失败，请手动选择代码')
}

onMounted(load)
</script>

<template>
  <div class="preview-page admin-page">
    <header class="admin-page-head">
      <div>
        <div class="breadcrumb"><RouterLink to="/admin/components">组件管理</RouterLink> / <b>草稿预览</b></div>
        <h1>{{ detail?.basicInfo.name || '草稿预览' }}</h1>
        <p>按前台组件文档结构渲染预览，确认无误后返回编辑页即可发布。</p>
      </div>
      <button class="secondary-button" @click="router.push(`/admin/components/${route.params.id}/edit`)">
        <IconArrowLeft :size="16" />返回编辑
      </button>
    </header>

    <div v-if="error" class="editor-feedback editor-feedback-error" role="alert">{{ error }}</div>

    <article v-else-if="detail" class="document-canvas preview-document-canvas">
      <header class="component-title">
        <div class="title-left">
          <div class="title-icon" :class="detail.basicInfo.componentType === 'BUSINESS' ? 'glyph-business' : 'glyph-base'">
            <IconCode :size="24" />
          </div>
          <div class="title-copy">
            <div class="title-badges">
              <h2>{{ detail.basicInfo.name }}</h2>
              <span class="type-pill">{{ typeLabel }}</span>
              <span class="status-pill draft">草稿预览</span>
            </div>
            <p class="title-meta">{{ detail.basicInfo.code }} · {{ detail.basicInfo.versionNo || '未填写版本' }}</p>
          </div>
        </div>
      </header>

      <div class="meta-strip">
        <span><small>组件类型</small><b>{{ typeLabel }}</b></span>
        <span><small>版本号</small><b>{{ detail.basicInfo.versionNo || '未填写' }}</b></span>
        <span><small>维护人</small><b>{{ detail.basicInfo.maintainerName || '未填写' }}</b></span>
        <span><small>状态</small><b>{{ detail.status === 'PUBLISHED' ? '已发布' : '草稿' }}</b></span>
      </div>

      <section class="doc-section">
        <h2>组件简介</h2>
        <p>{{ detail.basicInfo.summary || '暂无组件简介' }}</p>
      </section>

      <section class="documentation-block">
        <h3>使用说明</h3>
        <MarkdownContent :source="detail.basicInfo.usageGuide" empty-text="暂无使用说明" />
      </section>
      <section class="documentation-block">
        <h3>无障碍说明</h3>
        <MarkdownContent :source="detail.basicInfo.accessibilityGuide" empty-text="暂无无障碍说明" />
      </section>
      <section class="documentation-block">
        <h3>兼容性说明</h3>
        <MarkdownContent :source="detail.basicInfo.compatibilityGuide" empty-text="暂无兼容性说明" />
      </section>

      <section v-if="detail.images?.length" class="doc-section">
        <div class="doc-section-head"><div><h2>视觉截图</h2><p>组件封面及交互截图。</p></div><span>{{ detail.images.length }} 张</span></div>
        <div class="doc-gallery">
          <div v-for="img in detail.images" :key="img.id" class="doc-gallery-item static">
            <img :src="img.url" :alt="img.originalName" />
            <span>{{ img.originalName }}</span>
          </div>
        </div>
      </section>

      <DynamicComponentPreview
        v-if="detail.preview"
        :component-code="detail.basicInfo.code"
        :preview="detail.preview"
        :attributes="detail.props"
        :events="detail.events"
        :slots="detail.slots"
      />

      <section class="doc-section">
        <div class="doc-section-head"><div><h2>基础用法</h2><p>组件静态示例与源码。</p></div><span>{{ detail.examples.length }} 个</span></div>
        <article v-for="item in detail.examples" :key="item.title" class="example-card">
          <header><div><h3>{{ item.title }}</h3><p>{{ item.description }}</p></div><span>{{ item.framework }}</span></header>
          <ExampleStaticPreview :example="item" :component-code="detail.basicInfo.code" :preview="detail.preview" />
          <div class="code-block"><div><span><IconCode :size="15" />源码</span><button type="button" @click="copyCode(item.sourceCode)"><IconCopy :size="15" />复制</button></div><pre><code>{{ item.sourceCode }}</code></pre></div>
        </article>
        <p v-if="!detail.examples.length" class="doc-empty">暂无示例代码。</p>
      </section>

      <section class="doc-section">
        <div class="doc-section-head"><div><h2>属性 <small lang="en">Attributes</small></h2></div><span>{{ detail.props.length }} 项</span></div>
        <div class="api-table-wrap">
          <table class="api-table">
            <thead><tr><th>属性名</th><th>说明</th><th>类型</th><th>默认值</th><th>必填</th></tr></thead>
            <tbody>
              <tr v-for="item in detail.props" :key="item.name">
                <td><code>{{ item.name }}</code></td>
                <td>{{ item.description }}</td>
                <td><code>{{ item.dataType }}</code></td>
                <td><code>{{ item.defaultValue || '—' }}</code></td>
                <td>{{ item.required ? '是' : '否' }}</td>
              </tr>
              <tr v-if="!detail.props.length"><td colspan="5" class="table-empty">暂无属性</td></tr>
            </tbody>
          </table>
        </div>
      </section>

      <section class="doc-section">
        <div class="doc-section-head"><div><h2>事件 <small lang="en">Events</small></h2></div><span>{{ detail.events.length }} 项</span></div>
        <div class="api-table-wrap">
          <table class="api-table">
            <thead><tr><th>事件名</th><th>说明</th><th>回调参数</th><th>返回值</th></tr></thead>
            <tbody>
              <tr v-for="item in detail.events" :key="item.name">
                <td><code>{{ item.name }}</code></td>
                <td>{{ item.description }}</td>
                <td><ApiParameter :value="item.callbackParams" /></td>
                <td><code>{{ item.returnType || 'void' }}</code></td>
              </tr>
              <tr v-if="!detail.events.length"><td colspan="4" class="table-empty">暂无事件</td></tr>
            </tbody>
          </table>
        </div>
      </section>

      <section class="doc-section">
        <div class="doc-section-head"><div><h2>插槽 <small lang="en">Slots</small></h2></div><span>{{ detail.slots.length }} 项</span></div>
        <div class="api-table-wrap">
          <table class="api-table">
            <thead><tr><th>插槽名</th><th>说明</th><th>作用域参数</th><th>回退内容</th></tr></thead>
            <tbody>
              <tr v-for="item in detail.slots" :key="item.name">
                <td><code>{{ item.name }}</code></td>
                <td>{{ item.description }}</td>
                <td><ApiParameter :value="item.slotProps" /></td>
                <td>{{ item.fallbackContent || '—' }}</td>
              </tr>
              <tr v-if="!detail.slots.length"><td colspan="4" class="table-empty">暂无插槽</td></tr>
            </tbody>
          </table>
        </div>
      </section>

      <section class="doc-section">
        <div class="doc-section-head"><div><h2>方法 <small lang="en">Methods</small></h2></div><span>{{ detail.methods.length }} 项</span></div>
        <div class="api-table-wrap">
          <table class="api-table">
            <thead><tr><th>方法名</th><th>说明</th><th>参数</th><th>返回类型</th><th>异步</th></tr></thead>
            <tbody>
              <tr v-for="item in detail.methods" :key="item.name">
                <td><code>{{ item.name }}</code></td>
                <td>{{ item.description }}</td>
                <td><ApiParameter :value="item.methodParams" /></td>
                <td><code>{{ item.returnType || 'void' }}</code></td>
                <td>{{ item.asyncMethod ? '是' : '否' }}</td>
              </tr>
              <tr v-if="!detail.methods.length"><td colspan="5" class="table-empty">暂无方法</td></tr>
            </tbody>
          </table>
        </div>
      </section>

      <section class="doc-section">
        <div class="doc-section-head"><div><h2>样式变量 <small lang="en">CSS Variables</small></h2></div><span>{{ detail.cssVariables.length }} 项</span></div>
        <div class="api-table-wrap">
          <table class="api-table">
            <thead><tr><th>变量名</th><th>说明</th><th>默认值</th><th>作用域</th></tr></thead>
            <tbody>
              <tr v-for="item in detail.cssVariables" :key="item.name">
                <td><code>{{ item.name }}</code></td>
                <td>{{ item.description }}</td>
                <td><code>{{ item.defaultValue || '—' }}</code></td>
                <td><code>{{ item.scopeName || '—' }}</code></td>
              </tr>
              <tr v-if="!detail.cssVariables.length"><td colspan="4" class="table-empty">暂无样式变量</td></tr>
            </tbody>
          </table>
        </div>
      </section>

      <section class="doc-section">
        <div class="doc-section-head"><div><h2>依赖 <small lang="en">Dependencies</small></h2></div><span>{{ detail.dependencies.length }} 项</span></div>
        <div class="api-table-wrap">
          <table class="api-table">
            <thead><tr><th>包名 / 资源</th><th>版本</th><th>类型</th><th>必需</th><th>说明</th></tr></thead>
            <tbody>
              <tr v-for="item in detail.dependencies" :key="item.packageName">
                <td><code>{{ item.packageName }}</code></td>
                <td><code>{{ item.versionRange || '—' }}</code></td>
                <td>{{ item.dependencyType }}</td>
                <td>{{ item.required ? '是' : '否' }}</td>
                <td>{{ item.description || '—' }}</td>
              </tr>
              <tr v-if="!detail.dependencies.length"><td colspan="5" class="table-empty">无额外依赖</td></tr>
            </tbody>
          </table>
        </div>
      </section>
    </article>
  </div>
</template>
