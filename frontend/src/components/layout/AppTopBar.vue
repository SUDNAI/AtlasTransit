<script setup lang="ts">
import {
  Activity,
  BarChart3,
  Briefcase,
  ChevronDown,
  Compass,
  Database,
  Gamepad2,
  LogIn,
  LogOut,
  PanelLeftClose,
  PanelLeftOpen,
  User,
} from 'lucide-vue-next'
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useAuthStore } from '../../stores/auth'
import { usePortStore } from '../../stores/port'
import { usePlaybackStore } from '../../stores/playback'
import { useLandStore } from '../../stores/land'
import { useAnalyticsStore } from '../../stores/analytics'
import { useThemeStore } from '../../stores/theme'
import { useWorkspaceStore } from '../../stores/workspace'
import type { LandViewMode, PortCode } from '../../types/api'
import { PORT_COLORS } from '../../utils/format'

const route = useRoute()
const router = useRouter()
const authStore = useAuthStore()
const portStore = usePortStore()
const playbackStore = usePlaybackStore()
const landStore = useLandStore()
const analyticsStore = useAnalyticsStore()
const themeStore = useThemeStore()
const workspaceStore = useWorkspaceStore()

const isMockMode = computed(() => authStore.apiMode === 'mock')
const sourceMenuOpen = ref(false)
const sourceWrapRef = ref<HTMLElement | null>(null)
const portMenuOpen = ref(false)
const portWrapRef = ref<HTMLElement | null>(null)

const portChoices: Array<{ code: PortCode; label: string; full: string }> = [
  { code: 'USLAX', label: '洛杉矶', full: '洛杉矶 / 长滩港' },
  { code: 'USNYC', label: '纽约', full: '纽约 / 新泽西港' },
  { code: 'USHOU', label: '休斯敦', full: '休斯敦港' },
]

const modeChoices: Array<{ mode: LandViewMode; label: string }> = [
  { mode: 'sea_land', label: '海陆全景' },
  { mode: 'sea_only', label: '海运' },
  { mode: 'land_only', label: '陆运' },
]

const activePortLabel = computed(
  () => portChoices.find((p) => p.code === portStore.activePortCode)?.label ?? portStore.activePortCode,
)

function selectPort(code: PortCode): void {
  portMenuOpen.value = false
  playbackStore.requestPortSwitch(code)
}

const navItems = [
  { name: 'playback', path: '/playback', label: '海陆回放', shortLabel: '回放', icon: Compass },
  { name: 'analytics', path: '/analytics', label: '拥堵看板', shortLabel: '看板', icon: BarChart3 },
  { name: 'diagnostics', path: '/diagnostics', label: '诊断中心', shortLabel: '诊断', icon: Activity },
  { name: 'workspace', path: '/workspace', label: '任务工作台', shortLabel: '工作台', icon: Briefcase },
]

async function handleSelectApiMode(next: 'mock' | 'real'): Promise<void> {
  sourceMenuOpen.value = false
  if (next === authStore.apiMode) return
  authStore.switchApiMode(next)
  workspaceStore.clearAll()
  landStore.networkByPort = {}
  landStore.clearSelection()
  await portStore.fetchPorts()
  if (route.name === 'playback') {
    await Promise.all([
      portStore.fetchZones(portStore.activePortCode),
      playbackStore.loadPlayback(),
      playbackStore.searchVessels(),
      landStore.loadNetwork(portStore.activePortCode),
      landStore.loadLandPlayback(
        portStore.activePortCode,
        playbackStore.start,
        playbackStore.end,
        playbackStore.bucketSeconds,
      ),
    ])
  } else if (route.name === 'analytics') {
    await analyticsStore.fetchAll()
  }
}

function handleDocClick(e: MouseEvent): void {
  if (sourceMenuOpen.value && sourceWrapRef.value && !sourceWrapRef.value.contains(e.target as Node)) {
    sourceMenuOpen.value = false
  }
  if (portMenuOpen.value && portWrapRef.value && !portWrapRef.value.contains(e.target as Node)) {
    portMenuOpen.value = false
  }
}

onMounted(() => document.addEventListener('click', handleDocClick))
onBeforeUnmount(() => document.removeEventListener('click', handleDocClick))

async function handleLogout(): Promise<void> {
  await authStore.logout()
  workspaceStore.clearAll()
}
</script>

<template>
  <header class="topbar">
    <div class="topbar-left">
      <button type="button" class="brand-btn" @click="router.push('/playback')" title="AtlasTransit 首页">
        <svg class="brand-mark" width="22" height="22" viewBox="0 0 24 24" fill="none" aria-hidden="true">
          <circle cx="12" cy="12" r="9.5" stroke="#5EC2DC" stroke-width="1.6" />
          <path d="M12 4.5V19.5M4.5 12H19.5" stroke="#355873" stroke-width="1.2" />
          <polygon points="12,5.5 15.2,12 12,18.5 8.8,12" fill="#5EC2DC" fill-opacity="0.22" stroke="#9EE2F3" stroke-width="1.4" />
          <circle cx="12" cy="12" r="2" fill="#F4F7FA" />
        </svg>
        <span class="brand-name">AtlasTransit</span>
      </button>

      <nav class="nav-links" aria-label="主视图导航">
        <RouterLink
          v-for="item in navItems"
          :key="item.name"
          :to="item.path"
          class="nav-link"
          :class="{ active: route.name === item.name }"
        >
          <component :is="item.icon" :size="15" class="nav-icon" />
          <span class="nav-label-full">{{ item.label }}</span>
          <span class="nav-label-short">{{ item.shortLabel }}</span>
          <span
            v-if="item.name === 'workspace' && workspaceStore.activeJobsCount > 0"
            class="job-count-pill mono"
          >
            {{ workspaceStore.activeJobsCount }}
          </span>
        </RouterLink>
      </nav>
    </div>

    <!-- Unified Playback Controls inside Top Navigation Bar -->
    <div v-if="route.name === 'playback'" class="topbar-center" role="toolbar" aria-label="港区与海陆视图控制">
      <button
        type="button"
        class="tb-icon-btn"
        :title="playbackStore.sidebarCollapsed ? '展开控制台' : '收起控制台'"
        :aria-label="playbackStore.sidebarCollapsed ? '展开控制台' : '收起控制台'"
        @click="playbackStore.sidebarCollapsed = !playbackStore.sidebarCollapsed"
      >
        <PanelLeftOpen v-if="playbackStore.sidebarCollapsed" :size="15" />
        <PanelLeftClose v-else :size="15" />
      </button>

      <div ref="portWrapRef" class="port-dd-wrap">
        <button
          type="button"
          class="port-dd-btn"
          :aria-expanded="portMenuOpen"
          aria-haspopup="menu"
          title="切换目标港口"
          @click="portMenuOpen = !portMenuOpen"
        >
          <span class="port-dot" :style="{ backgroundColor: PORT_COLORS[portStore.activePortCode] }"></span>
          <span>{{ activePortLabel }}</span>
          <ChevronDown :size="13" class="dd-chev" :class="{ open: portMenuOpen }" />
        </button>

        <div v-if="portMenuOpen" class="source-popover port-popover" role="menu">
          <p class="sp-title">选择目标门户港</p>
          <button
            v-for="p in portChoices"
            :key="p.code"
            type="button"
            class="sp-item"
            :class="{ active: portStore.activePortCode === p.code }"
            @click="selectPort(p.code)"
          >
            <span class="port-dot" :style="{ backgroundColor: PORT_COLORS[p.code] }"></span>
            <span class="sp-text">
              <strong>{{ p.full }}</strong>
              <small class="mono">{{ p.code }}</small>
            </span>
          </button>
        </div>
      </div>

      <div class="tb-mode-seg" role="radiogroup" aria-label="海陆显示模式">
        <button
          v-for="m in modeChoices"
          :key="m.mode"
          type="button"
          class="tb-seg-btn"
          :class="{ active: landStore.viewMode === m.mode }"
          :aria-pressed="landStore.viewMode === m.mode"
          @click="playbackStore.requestViewMode(m.mode)"
        >
          {{ m.label }}
        </button>
      </div>
    </div>

    <div class="topbar-right">
      <button
        type="button"
        class="theme-toggle-btn"
        :class="{ 'is-pixel': themeStore.isPixel }"
        :title="themeStore.isPixel ? '切换回专业海图主题' : '切换至 16-bit 像素港口主题'"
        :aria-label="themeStore.isPixel ? '切换回专业海图主题' : '切换至 16-bit 像素港口主题'"
        @click="themeStore.toggleTheme()"
      >
        <Gamepad2 :size="13" />
        <span>{{ themeStore.isPixel ? '专业图' : '16-BIT' }}</span>
      </button>

      <div ref="sourceWrapRef" class="source-wrap">
        <button
          type="button"
          class="mode-switch"
          :aria-expanded="sourceMenuOpen"
          title="切换数据源"
          @click="sourceMenuOpen = !sourceMenuOpen"
        >
          <span class="src-dot" :class="isMockMode ? 'is-mock' : 'is-real'"></span>
          <Database :size="12" />
          <span>{{ isMockMode ? '示例库' : '实时库' }}</span>
        </button>

        <div v-if="sourceMenuOpen" class="source-popover" role="menu">
          <p class="sp-title">数据源连接</p>
          <button
            type="button"
            class="sp-item"
            :class="{ active: !isMockMode }"
            @click="handleSelectApiMode('real')"
          >
            <span class="src-dot is-real"></span>
            <span class="sp-text">
              <strong>实时后端数据</strong>
              <small class="mono">/api/v1</small>
            </span>
          </button>
          <button
            type="button"
            class="sp-item"
            :class="{ active: isMockMode }"
            @click="handleSelectApiMode('mock')"
          >
            <span class="src-dot is-mock"></span>
            <span class="sp-text">
              <strong>内置示例数据</strong>
              <small>NOAA 离线样本</small>
            </span>
          </button>
        </div>
      </div>

      <div v-if="authStore.isAuthenticated && authStore.user" class="user-cluster">
        <button type="button" class="user-pill" @click="router.push('/workspace')">
          <User :size="14" />
          <span>{{ authStore.user.username }}</span>
        </button>
        <button type="button" class="logout-btn" title="退出登录" aria-label="退出登录" @click="handleLogout">
          <LogOut :size="14" />
        </button>
      </div>
      <button v-else type="button" class="login-btn" @click="authStore.openModal('login')">
        <LogIn :size="14" />
        <span>登录工作台</span>
      </button>
    </div>
  </header>
</template>

<style scoped>
.topbar {
  height: var(--topbar-height);
  min-height: var(--topbar-height);
  background: var(--surface-topbar);
  color: var(--ink-topbar);
  border-bottom: 1px solid #091824;
  padding: 0 16px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  z-index: 40;
}

.topbar-left {
  display: flex;
  align-items: center;
  gap: 20px;
  min-width: 0;
  overflow: hidden;
}

.brand-btn {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  border: none;
  background: transparent;
  padding: 4px 2px;
  color: var(--ink-topbar);
  flex-shrink: 0;
}

.brand-name {
  font-size: 15px;
  font-weight: 600;
  letter-spacing: -0.01em;
}

.nav-links {
  display: flex;
  align-items: stretch;
  gap: 4px;
  height: var(--topbar-height);
}

.nav-link {
  position: relative;
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 0 12px;
  color: var(--ink-topbar-muted);
  text-decoration: none;
  font-size: 13px;
  font-weight: 500;
  white-space: nowrap;
  transition: color 150ms ease, background-color 150ms ease;
}

.nav-link:hover {
  color: #FFFFFF;
  background: var(--surface-topbar-hover);
}

.nav-link.active {
  color: #FFFFFF;
}

.nav-link.active::after {
  content: '';
  position: absolute;
  left: 10px;
  right: 10px;
  bottom: 0;
  height: 2px;
  background: #5EC2DC;
}

.nav-label-short {
  display: none;
}

.job-count-pill {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  min-width: 18px;
  height: 18px;
  padding: 0 5px;
  border-radius: 999px;
  background: #C45A1C;
  color: #FFFFFF;
  font-size: 11px;
  font-weight: 600;
}

.topbar-right {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-shrink: 0;
}

.topbar-center {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  flex-shrink: 0;
}

.tb-icon-btn {
  width: 28px;
  height: 28px;
  border-radius: var(--radius-sm);
  border: 1px solid #2A4358;
  background: #142B3E;
  color: #C4D6E5;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  cursor: pointer;
  transition: background-color 150ms ease, color 150ms ease;
}

.tb-icon-btn:hover {
  background: #1F3D55;
  color: #FFFFFF;
}

.port-dd-wrap {
  position: relative;
}

.port-dd-btn {
  height: 28px;
  padding: 0 9px;
  border-radius: var(--radius-sm);
  border: 1px solid #2A4358;
  background: #142B3E;
  color: #F4F7FA;
  font-size: 12.5px;
  font-weight: 500;
  display: inline-flex;
  align-items: center;
  gap: 6px;
  cursor: pointer;
  white-space: nowrap;
  transition: background-color 150ms ease, border-color 150ms ease;
}

.port-dd-btn:hover {
  background: #1F3D55;
  border-color: #466C8B;
}

.port-dot {
  width: 7px;
  height: 7px;
  border-radius: 50%;
  flex-shrink: 0;
}

.dd-chev {
  color: #9BB0C4;
  transition: transform 150ms ease;
}

.dd-chev.open {
  transform: rotate(180deg);
}

.port-popover {
  left: 0;
  right: auto;
  width: 204px;
}

.tb-mode-seg {
  display: inline-flex;
  align-items: center;
  padding: 2px;
  border-radius: var(--radius-sm);
  border: 1px solid #2A4358;
  background: #142B3E;
  gap: 2px;
}

.tb-seg-btn {
  height: 22px;
  padding: 0 8px;
  border: none;
  border-radius: 3px;
  background: transparent;
  color: #9BB0C4;
  font-size: 12px;
  font-weight: 500;
  cursor: pointer;
  white-space: nowrap;
  transition: background-color 150ms ease, color 150ms ease;
}

.tb-seg-btn:hover {
  color: #FFFFFF;
}

.tb-seg-btn.active {
  background: #24455E;
  color: #FFFFFF;
  box-shadow: inset 0 -1.5px 0 #5EC2DC;
}

.source-wrap {
  position: relative;
}

.mode-switch {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  height: 28px;
  padding: 0 9px;
  border-radius: var(--radius-sm);
  border: 1px solid #2A4358;
  background: transparent;
  color: var(--ink-topbar-muted);
  font-size: 12px;
  cursor: pointer;
  transition: background-color 150ms ease, color 150ms ease;
}

.theme-toggle-btn {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  height: 28px;
  padding: 0 9px;
  border-radius: var(--radius-sm);
  border: 1px solid #3A5D7A;
  background: #142B3E;
  color: #F7C948;
  font-size: 11.5px;
  font-weight: 600;
  letter-spacing: 0.02em;
  white-space: nowrap;
  cursor: pointer;
  transition: background-color 150ms ease, color 150ms ease, border-color 150ms ease;
}

.theme-toggle-btn:hover {
  background: #20425D;
  border-color: #F7C948;
}

.mode-switch:hover {
  background: var(--surface-topbar-hover);
  color: #FFFFFF;
}

.src-dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  flex-shrink: 0;
}

.src-dot.is-real {
  background: #4ADE80;
}

.src-dot.is-mock {
  background: #FBBF24;
}

.source-popover {
  position: absolute;
  top: calc(100% + 6px);
  right: 0;
  width: 196px;
  padding: 6px;
  background: #FFFFFF;
  color: var(--ink-primary);
  border: 1px solid var(--border-hairline);
  border-radius: 8px;
  box-shadow: var(--shadow-floating);
  z-index: 60;
}

.sp-title {
  padding: 4px 8px 6px;
  font-size: 11px;
  font-weight: 600;
  color: var(--ink-muted);
  border-bottom: 1px solid var(--border-hairline);
  margin-bottom: 4px;
}

.sp-item {
  width: 100%;
  border: none;
  background: transparent;
  border-radius: 6px;
  padding: 7px 8px;
  display: flex;
  align-items: center;
  gap: 8px;
  text-align: left;
  cursor: pointer;
}

.sp-item:hover {
  background: var(--surface-subtle);
}

.sp-item.active {
  background: var(--accent-primary-soft);
}

.sp-text {
  display: flex;
  flex-direction: column;
  line-height: 1.25;
}

.sp-text strong {
  font-size: 12.5px;
  color: var(--ink-primary);
}

.sp-text small {
  font-size: 11px;
  color: var(--ink-muted);
}

.user-cluster {
  display: inline-flex;
  align-items: center;
  gap: 4px;
}

.user-pill,
.login-btn {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  height: 28px;
  padding: 0 10px;
  border-radius: var(--radius-sm);
  border: 1px solid #2E4B64;
  background: #173146;
  color: #F4F7FA;
  font-size: 12.5px;
  font-weight: 500;
}

.user-pill:hover,
.login-btn:hover {
  background: #20425D;
}

.logout-btn {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 28px;
  height: 28px;
  border-radius: var(--radius-sm);
  border: 1px solid #2E4B64;
  background: transparent;
  color: var(--ink-topbar-muted);
}

.logout-btn:hover {
  background: #233E55;
  color: #FFFFFF;
}

@media (max-width: 1340px) {
  .topbar {
    padding: 0 12px;
    gap: 8px;
  }
  .topbar-left {
    gap: 12px;
  }
  .nav-link {
    padding: 0 8px;
  }
  .topbar-center {
    gap: 6px;
  }
  .topbar-right {
    gap: 6px;
  }
}

@media (max-width: 1180px) {
  .brand-name {
    display: none;
  }
  .nav-label-full {
    display: none;
  }
  .nav-label-short {
    display: inline;
  }
  .topbar-left {
    gap: 10px;
  }
  .nav-link {
    padding: 0 8px;
    font-size: 12.5px;
  }
}

@media (max-width: 860px) {
  .topbar {
    padding: 0 8px;
    gap: 6px;
  }
  .topbar-left {
    gap: 6px;
    flex: 1;
    min-width: 0;
  }
  .topbar-center {
    gap: 5px;
  }
  .tb-seg-btn {
    padding: 0 6px;
    font-size: 11.5px;
  }
  .port-dd-btn {
    padding: 0 7px;
    font-size: 12px;
  }
  .nav-link {
    padding: 0 6px;
    font-size: 12px;
    gap: 4px;
  }
  .topbar-right {
    gap: 5px;
  }
  .mode-switch {
    width: 28px;
    padding: 0;
    justify-content: center;
  }
  .mode-switch span {
    display: none;
  }
  .user-pill {
    padding: 0 7px;
    max-width: 84px;
  }
  .user-pill span {
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
  }
}

@media (max-width: 480px) {
  .nav-icon {
    display: none;
  }
  .user-pill span {
    display: none;
  }
  .user-pill {
    width: 28px;
    padding: 0;
    justify-content: center;
  }
}
</style>
