<template>
  <RouterView v-slot="{ Component }">
    <component :is="Component" v-if="Component" />
    <main v-else class="app-loading" aria-busy="true" role="status">
      <span>正在加载组件中心…</span>
    </main>
  </RouterView>
</template>

<style scoped>
.app-loading {
  min-height: 100dvh;
  display: grid;
  place-items: center;
  color: var(--text-muted);
  animation: reveal .2s .35s backwards;
}
@keyframes reveal { from { opacity: 0; } }
</style>
