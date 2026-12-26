<script setup lang="ts">
import { onMounted } from 'vue'
import AuthModal from './components/auth/AuthModal.vue'
import ToastStack from './components/common/ToastStack.vue'
import AppTopBar from './components/layout/AppTopBar.vue'
import { useAuthStore } from './stores/auth'
import { usePortStore } from './stores/port'
import { useThemeStore } from './stores/theme'
import { useWorkspaceStore } from './stores/workspace'

useThemeStore()
const authStore = useAuthStore()
const portStore = usePortStore()
const workspaceStore = useWorkspaceStore()

onMounted(async () => {
  await Promise.all([authStore.initSession(), portStore.fetchPorts()])
  if (authStore.isAuthenticated) {
    await workspaceStore.loadAll()
  }
})
</script>

<template>
  <div class="app-shell">
    <AppTopBar />
    <main class="app-main">
      <RouterView />
    </main>
    <AuthModal />
    <ToastStack />
  </div>
</template>

<style scoped>
.app-shell {
  min-height: 100vh;
  display: flex;
  flex-direction: column;
  background: var(--surface-canvas);
}

.app-main {
  flex: 1;
  display: flex;
  flex-direction: column;
  min-height: 0;
}
</style>
