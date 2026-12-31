<script setup lang="ts">
import {
  IconArrowRight,
  IconCode,
  IconDatabase,
  IconPuzzle,
  IconSearch,
  IconShieldCheck,
  IconTag,
  IconTargetArrow,
} from '@tabler/icons-vue'

const useSteps = [
  { title: '搜索并筛选组件', text: '按业务系统、分类或关键词快速定位所需组件。' },
  { title: '阅读场景与 API 契约', text: '核对 Attributes、Events、Slots 及典型运行示例。' },
  { title: '在线调试并接入项目', text: '在动态预览调节参数，验证无误后复制源码使用。' },
]

const contributeSteps = [
  { title: '配置仓库或上传源码', text: '关联系统 Git 仓库，或直接上传单文件源码。' },
  { title: 'AI 提取结构化草稿', text: '自动识别组件说明、API 参数与可运行示例。' },
  { title: '人工复核后发布上线', text: '补全分类与版本号并确认预览效果后发布。' },
]

const checklist = [
  { title: '适用场景清楚', text: '明确说明组件解决的业务问题与适用边界。', icon: IconTargetArrow },
  { title: '示例可以直接复用', text: '示例代码结构完整，并已校验外部依赖项。', icon: IconCode },
  { title: 'API 字段信息完整', text: '属性类型、默认值及可选范围表述清晰准确。', icon: IconDatabase },
  { title: '版本与维护人准确', text: '变更内容与当前发布版本号、维护人一致。', icon: IconTag },
]
</script>

<template>
  <div class="guide-page">
    <div class="guide-container">
      <header class="guide-header">
        <div class="breadcrumb"><RouterLink to="/">首页</RouterLink> / <b>使用指南</b></div>
        <h1>使用与贡献指南</h1>
        <p>了解如何高效检索与接入企业组件，或通过 AI 解析与结构化录入沉淀新的组件资产。</p>
      </header>

      <section class="guide-path-list" aria-label="组件使用与贡献路径">
        <article class="guide-path-card panel">
          <aside class="guide-path-aside">
            <div class="guide-path-meta">
              <span class="guide-path-icon"><IconSearch :size="20" /></span>
              <div>
                <span class="path-number">路径 01</span>
                <h2>使用组件</h2>
              </div>
            </div>
            <p class="guide-path-desc">面向业务研发人员，从组件检索、文档查阅到在线参数调试与源码接入。</p>
            <div class="guide-path-foot">
              <RouterLink class="button primary" to="/components">
                浏览组件文档<IconArrowRight :size="16" />
              </RouterLink>
            </div>
          </aside>

          <ol class="guide-steps-grid">
            <li v-for="(step, index) in useSteps" :key="step.title" class="guide-step-item">
              <div class="guide-step-top">
                <span class="guide-step-no">0{{ index + 1 }}</span>
                <span v-if="index < useSteps.length - 1" class="guide-step-line" aria-hidden="true" />
              </div>
              <h3>{{ step.title }}</h3>
              <p>{{ step.text }}</p>
            </li>
          </ol>
        </article>

        <article class="guide-path-card panel">
          <aside class="guide-path-aside">
            <div class="guide-path-meta">
              <span class="guide-path-icon"><IconPuzzle :size="20" /></span>
              <div>
                <span class="path-number">路径 02</span>
                <h2>贡献组件</h2>
              </div>
            </div>
            <p class="guide-path-desc">面向组件维护者，从仓库源码解析、结构化补充到草稿预览与正式发布。</p>
            <div class="guide-path-foot">
              <RouterLink class="button secondary" to="/admin/components/ai-import">
                开始 AI 解析<IconArrowRight :size="16" />
              </RouterLink>
              <span class="guide-perm-hint">需维护权限</span>
            </div>
          </aside>

          <ol class="guide-steps-grid">
            <li v-for="(step, index) in contributeSteps" :key="step.title" class="guide-step-item">
              <div class="guide-step-top">
                <span class="guide-step-no">0{{ index + 1 }}</span>
                <span v-if="index < contributeSteps.length - 1" class="guide-step-line" aria-hidden="true" />
              </div>
              <h3>{{ step.title }}</h3>
              <p>{{ step.text }}</p>
            </li>
          </ol>
        </article>
      </section>

      <section id="quality" class="quality-section">
        <div class="quality-section-head">
          <span class="quality-icon"><IconShieldCheck :size="19" /></span>
          <div>
            <h2>发布前质量核对清单</h2>
            <p>确保组件文档清晰、示例可运行、API 字段完整且版本信息准确。</p>
          </div>
        </div>
        <ul class="quality-grid">
          <li v-for="item in checklist" :key="item.title" class="quality-item panel">
            <span class="quality-item-icon"><component :is="item.icon" :size="18" /></span>
            <h3>{{ item.title }}</h3>
            <p>{{ item.text }}</p>
          </li>
        </ul>
      </section>
    </div>
  </div>
</template>
