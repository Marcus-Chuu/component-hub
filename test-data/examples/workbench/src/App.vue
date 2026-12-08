<script setup lang="ts">
import { RouterLink, RouterView } from 'vue-router'
</script>

<template>
  <div class="app-shell">
    <aside class="sidebar">
      <div class="brand"><span>W</span><div>Workbench<small>企业运营工作台 · 测试环境</small></div></div>
      <nav aria-label="主导航">
        <RouterLink to="/">运营总览</RouterLink>
        <RouterLink to="/users">成员管理</RouterLink>
        <RouterLink to="/examples">组件示例</RouterLink>
      </nav>
      <p class="sidebar-note">所有成员和指标均为虚构数据。<br />不连接真实业务接口。</p>
    </aside>
    <main class="main-content">
      <header class="topbar"><span>前端平台 / 运营管理</span><span class="environment">DEMO</span></header>
      <RouterView />
    </main>
  </div>
</template>
