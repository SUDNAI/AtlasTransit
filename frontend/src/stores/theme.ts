import { defineStore } from 'pinia'
import { computed, ref } from 'vue'

export type UiTheme = 'hydro' | 'pixel'

const STORAGE_KEY = 'atlastransit_ui_theme'

function readInitialTheme(): UiTheme {
  if (typeof window === 'undefined') return 'hydro'
  const stored = window.localStorage.getItem(STORAGE_KEY)
  return stored === 'pixel' ? 'pixel' : 'hydro'
}

function applyThemeToDom(mode: UiTheme): void {
  if (typeof document === 'undefined') return
  document.documentElement.dataset.theme = mode
}

export const useThemeStore = defineStore('theme', () => {
  const uiTheme = ref<UiTheme>(readInitialTheme())
  applyThemeToDom(uiTheme.value)

  const isPixel = computed(() => uiTheme.value === 'pixel')

  function setTheme(mode: UiTheme): void {
    uiTheme.value = mode
    applyThemeToDom(mode)
    if (typeof window !== 'undefined') {
      window.localStorage.setItem(STORAGE_KEY, mode)
    }
  }

  function toggleTheme(): void {
    setTheme(uiTheme.value === 'pixel' ? 'hydro' : 'pixel')
  }

  return {
    uiTheme,
    isPixel,
    setTheme,
    toggleTheme,
  }
})
