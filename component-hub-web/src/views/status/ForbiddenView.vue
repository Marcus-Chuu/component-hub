<script setup lang="ts">import { IconLock } from '@tabler/icons-vue'</script>
<template><section class="forbidden-page"><span><IconLock :size="28" /></span><h1>暂无后台访问权限</h1><p>普通用户可以浏览公开组件文档，后台维护权限请联系管理员开通。</p><div><RouterLink class="secondary-button" to="/overview">查看概览</RouterLink><RouterLink class="primary-button" to="/components">浏览组件</RouterLink></div></section></template>
