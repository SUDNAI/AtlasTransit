import { defineStore } from 'pinia'
import { computed, ref } from 'vue'
import {
  api,
  ApiError,
  getApiMode,
  getStoredToken,
  registerUnauthorizedHandler,
  setApiMode,
  setStoredToken,
} from '../api'
import type { ApiMode, LoginRequest, RegisterRequest, UserInfo } from '../types/api'
import { useToastStore } from './toast'

export const useAuthStore = defineStore('auth', () => {
  const user = ref<UserInfo | null>(null)
  const initialized = ref(false)
  const loading = ref(false)
  const modalOpen = ref(false)
  const modalTab = ref<'login' | 'register'>('login')
  const apiMode = ref<ApiMode>(getApiMode())
  let isInitializingSession = false

  const isAuthenticated = computed(() => user.value !== null)

  registerUnauthorizedHandler(() => {
    user.value = null
    if (!isInitializingSession) {
      useToastStore().push('登录会话已过期，请重新登录', 'warning')
    }
  })

  async function initSession(): Promise<void> {
    if (initialized.value) return
    initialized.value = true
    const token = getStoredToken()
    if (!token) return
    isInitializingSession = true
    try {
      user.value = await api.me()
    } catch {
      setStoredToken(null)
      user.value = null
    } finally {
      isInitializingSession = false
    }
  }

  function openModal(tab: 'login' | 'register' = 'login'): void {
    modalTab.value = tab
    modalOpen.value = true
  }

  function closeModal(): void {
    modalOpen.value = false
  }

  async function login(body: LoginRequest): Promise<void> {
    loading.value = true
    try {
      const res = await api.login(body)
      setStoredToken(res.accessToken)
      user.value = res.user
      modalOpen.value = false
      useToastStore().push(`已登录：${res.user.username}`, 'success')
    } finally {
      loading.value = false
    }
  }

  async function register(body: RegisterRequest): Promise<void> {
    loading.value = true
    try {
      const res = await api.register(body)
      setStoredToken(res.accessToken)
      user.value = res.user
      modalOpen.value = false
      useToastStore().push(`账号创建成功：${res.user.username}`, 'success')
    } finally {
      loading.value = false
    }
  }

  async function logout(): Promise<void> {
    try {
      if (getStoredToken()) {
        await api.logout()
      }
    } catch {
      // Ignore network errors on logout
    } finally {
      setStoredToken(null)
      user.value = null
      useToastStore().push('已安全退出登录', 'info')
    }
  }

  function switchApiMode(mode: ApiMode): void {
    if (mode === apiMode.value) return
    setApiMode(mode)
    apiMode.value = mode
    setStoredToken(null)
    user.value = null
    useToastStore().push(
      mode === 'mock'
        ? '已切换至内置 NOAA 样本 Mock 模式'
        : '已切换至 Real 后端联调模式（/api/v1）',
      'info',
    )
  }

  function formatError(err: unknown): string {
    if (err instanceof ApiError) return err.message
    if (err instanceof Error) return err.message
    return '请求处理失败'
  }

  return {
    user,
    initialized,
    loading,
    modalOpen,
    modalTab,
    apiMode,
    isAuthenticated,
    initSession,
    openModal,
    closeModal,
    login,
    register,
    logout,
    switchApiMode,
    formatError,
  }
})
