<script setup lang="ts">
import { AlertCircle, CheckCircle2, Info, X } from 'lucide-vue-next'
import { useToastStore } from '../../stores/toast'

const toastStore = useToastStore()
</script>

<template>
  <Teleport to="body">
    <div class="toast-stack" aria-live="polite">
      <div
        v-for="item in toastStore.items"
        :key="item.id"
        class="toast-item"
        :class="`kind-${item.kind}`"
      >
        <CheckCircle2 v-if="item.kind === 'success'" :size="15" class="toast-icon" />
        <AlertCircle v-else-if="item.kind === 'error' || item.kind === 'warning'" :size="15" class="toast-icon" />
        <Info v-else :size="15" class="toast-icon" />
        <span class="toast-text">{{ item.text }}</span>
        <button type="button" class="toast-close" aria-label="关闭通知" @click="toastStore.remove(item.id)">
          <X :size="13" />
        </button>
      </div>
    </div>
  </Teleport>
</template>

<style scoped>
.toast-stack {
  position: fixed;
  top: 56px;
  left: 50%;
  transform: translateX(-50%);
  z-index: 120;
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 8px;
  max-width: min(420px, calc(100vw - 24px));
  pointer-events: none;
}

.toast-item {
  pointer-events: auto;
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 9px 12px;
  border-radius: var(--radius-md);
  background: var(--surface-panel);
  border: 1px solid var(--border-strong);
  box-shadow: var(--shadow-floating);
  font-size: 13px;
  color: var(--ink-primary);
}

.toast-item.kind-success {
  border-color: #A8D7B9;
}

.toast-item.kind-success .toast-icon {
  color: var(--status-success);
}

.toast-item.kind-warning {
  border-color: #E7C68E;
}

.toast-item.kind-warning .toast-icon {
  color: var(--status-warning);
}

.toast-item.kind-error {
  border-color: #E7ACAC;
}

.toast-item.kind-error .toast-icon {
  color: var(--status-danger);
}

.toast-item.kind-info .toast-icon {
  color: var(--accent-primary);
}

.toast-text {
  flex: 1;
  line-height: 1.4;
}

.toast-close {
  border: none;
  background: transparent;
  color: var(--ink-muted);
  display: inline-flex;
  padding: 2px;
}

.toast-close:hover {
  color: var(--ink-primary);
}
</style>
