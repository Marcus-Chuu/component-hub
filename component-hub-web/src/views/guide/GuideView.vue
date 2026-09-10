<script setup lang="ts">
import {
  IconArrowRight,
  IconBook2,
  IconCode,
  IconCopy,
  IconDatabase,
  IconPhoto,
  IconPuzzle,
  IconSearch,
  IconShieldCheck,
  IconSparkles,
  IconTag,
  IconTargetArrow,
  IconUpload,
} from '@tabler/icons-vue'
import guideHeroReference from '../../assets/guide-hero-reference.png'

const useSteps = [
  { title: '搜索并筛选组件', text: '按分类、关键词快速定位组件', icon: IconSearch },
  { title: '阅读适用场景和 API', text: '确认使用方式、属性和示例', icon: IconBook2 },
  { title: '复制示例并在项目中验证', text: '将可运行代码接入业务页面', icon: IconCopy },
]

const contributeSteps = [
  { title: '配置系统仓库或上传文件', text: '提供组件源码与上下文', icon: IconUpload },
  { title: 'AI 生成可编辑草稿', text: '自动提取说明、API 和示例', icon: IconSparkles },
  { title: '补充截图与示例后发布', text: '完成校验后同步到前台文档', icon: IconPhoto },
]

const checklist = [
  { title: '适用场景清楚', text: '说明解决什么问题', icon: IconTargetArrow },
  { title: '示例可以复用', text: '代码完整并校验依赖', icon: IconCode },
  { title: 'API 字段完整', text: '类型、默认值和版本明确', icon: IconDatabase },
  { title: '版本信息准确', text: '变更与发布版本一致', icon: IconTag },
]
</script>

<template>
  <div class="guide-page">
    <section class="guide-intro">
      <div class="guide-intro-copy">
        <h1>使用指南</h1>
        <p>快速了解如何使用组件与如何贡献组件，帮助团队统一接入与发布流程。</p>
      </div>
      <img :src="guideHeroReference" alt="浏览器窗口与指南针插画" />
    </section>

    <section class="guide-path-card">
      <aside>
        <span class="path-number">路径 01</span>
        <div class="path-summary">
          <span class="path-icon"><IconSearch :size="29" /></span>
          <div>
            <h2>使用组件</h2>
            <p>从查找组件到调用运行示例</p>
          </div>
        </div>
        <RouterLink class="button primary" to="/components">
          浏览组件文档<IconArrowRight :size="17" />
        </RouterLink>
      </aside>

      <div class="path-steps">
        <article v-for="(step, index) in useSteps" :key="step.title">
          <span class="step-icon"><component :is="step.icon" :size="26" /></span>
          <div>
            <h3>{{ step.title }}</h3>
            <p>{{ step.text }}</p>
          </div>
          <span v-if="index < useSteps.length - 1" class="step-connector"><i /></span>
        </article>
      </div>
    </section>

    <section class="guide-path-card">
      <aside>
        <span class="path-number">路径 02</span>
        <div class="path-summary">
          <span class="path-icon"><IconPuzzle :size="29" /></span>
          <div>
            <h2>贡献组件</h2>
            <p>从仓库解析到人工确认和发布</p>
          </div>
        </div>
        <RouterLink class="button primary" to="/admin/components/ai-import">
          开始 AI 解析<IconArrowRight :size="17" />
        </RouterLink>
      </aside>

      <div class="path-steps">
        <article v-for="(step, index) in contributeSteps" :key="step.title">
          <span class="step-icon"><component :is="step.icon" :size="26" /></span>
          <div>
            <h3>{{ step.title }}</h3>
            <p>{{ step.text }}</p>
          </div>
          <span v-if="index < contributeSteps.length - 1" class="step-connector"><i /></span>
        </article>
      </div>
    </section>

    <section class="quality-card">
      <div class="quality-heading">
        <span class="quality-icon"><IconShieldCheck :size="23" /></span>
        <div>
          <h2>发布前请确认四件事</h2>
          <p>确保组件文档清晰、示例可运行、字段完整、<br />版本信息准确。</p>
        </div>
      </div>
      <ul>
        <li v-for="item in checklist" :key="item.title">
          <span><component :is="item.icon" :size="23" /></span>
          <div><strong>{{ item.title }}</strong><small>{{ item.text }}</small></div>
        </li>
      </ul>
    </section>
  </div>
</template>
