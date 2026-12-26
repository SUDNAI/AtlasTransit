import { defineStore } from 'pinia'
import { ref } from 'vue'

export interface ToastMessage {
  id: number
  kind: 'info' | 'success' | 'warning' | 'error'
  text: string
}

export const useToastStore = defineStore('toast', () => {
  const items = ref<ToastMessage[]>([])
  let nextId = 1

  function push(text: string, kind: ToastMessage['kind'] = 'info', durationMs = 3600): void {
    const id = nextId++
    items.value.push({ id, kind, text })
    if (durationMs > 0) {
      window.setTimeout(() => remove(id), durationMs)
    }
  }

  function remove(id: number): void {
    items.value = items.value.filter((item) => item.id !== id)
  }

  return { items, push, remove }
})
