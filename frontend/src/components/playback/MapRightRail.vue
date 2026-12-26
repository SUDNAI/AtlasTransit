<script setup lang="ts">
import { Compass, Info, Layers, Maximize2, Minus, Plus, Target } from 'lucide-vue-next'
import { onBeforeUnmount, onMounted, ref } from 'vue'
import { usePlaybackStore } from '../../stores/playback'
import type { BasemapMode } from '../../types/api'

const props = defineProps<{
  isDark: boolean
  drawerOpen: boolean
}>()

const emit = defineEmits<{
  (e: 'zoomIn'): void
  (e: 'zoomOut'): void
  (e: 'resetNorth'): void
  (e: 'fitPanorama'): void
}>()

const playbackStore = usePlaybackStore()

type OpenPanel = 'basemap' | 'legend' | null
const openPanel = ref<OpenPanel>(null)
const railRef = ref<HTMLElement | null>(null)

const basemapChoices: Array<{ mode: BasemapMode; label: string; desc: string }> = [
  { mode: 'ocean', label: '海图', desc: '海洋水深地形' },
  { mode: 'light', label: '极简', desc: '浅灰数据画布' },
  { mode: 'dark', label: '暗夜', desc: '深色海事态势' },
  { mode: 'satellite', label: '卫星', desc: '真实航拍影像' },
]

function togglePanel(panel: 'basemap' | 'legend'): void {
  openPanel.value = openPanel.value === panel ? null : panel
}

function handleDocClick(e: MouseEvent): void {
  if (!openPanel.value) return
  if (railRef.value && !railRef.value.contains(e.target as Node)) {
    openPanel.value = null
  }
}

onMounted(() => document.addEventListener('click', handleDocClick))
onBeforeUnmount(() => document.removeEventListener('click', handleDocClick))
</script>

<template>
  <aside
    ref="railRef"
    class="map-right-rail"
    :class="{ 'is-dark': props.isDark, 'drawer-open': props.drawerOpen }"
    aria-label="地图工具栏"
  >
    <!-- Group 1: Map Navigation -->
    <div class="rail-group">
      <button type="button" class="rail-btn" title="放大" aria-label="放大" @click="emit('zoomIn')">
        <Plus :size="16" />
      </button>
      <button type="button" class="rail-btn" title="缩小" aria-label="缩小" @click="emit('zoomOut')">
        <Minus :size="16" />
      </button>
      <button type="button" class="rail-btn" title="重置指北" aria-label="重置指北" @click="emit('resetNorth')">
        <Compass :size="16" />
      </button>
      <button
        type="button"
        class="rail-btn"
        title="重置海陆全景视角"
        aria-label="重置海陆全景视角"
        @click="emit('fitPanorama')"
      >
        <Maximize2 :size="15" />
      </button>
    </div>

    <!-- Group 2: Bottleneck Focus, Basemap & Legend -->
    <div class="rail-group rail-pop-anchor">
      <button
        type="button"
        class="rail-btn"
        :class="{ 'is-focus-active': playbackStore.bottleneckFocus }"
        :title="playbackStore.bottleneckFocus ? '退出瓶颈聚焦模式' : '开启瓶颈聚焦模式（仅高亮拥堵走廊、慢闸口与锚地密集区）'"
        :aria-label="playbackStore.bottleneckFocus ? '退出瓶颈聚焦模式' : '开启瓶颈聚焦模式'"
        :aria-pressed="playbackStore.bottleneckFocus"
        @click="playbackStore.bottleneckFocus = !playbackStore.bottleneckFocus"
      >
        <Target :size="16" />
      </button>
      <button
        type="button"
        class="rail-btn"
        :class="{ active: openPanel === 'basemap' }"
        title="底图与地名标注"
        aria-label="底图与地名标注"
        :aria-expanded="openPanel === 'basemap'"
        @click="togglePanel('basemap')"
      >
        <Layers :size="16" />
      </button>
      <button
        type="button"
        class="rail-btn"
        :class="{ active: openPanel === 'legend' }"
        title="图例说明"
        aria-label="图例说明"
        :aria-expanded="openPanel === 'legend'"
        @click="togglePanel('legend')"
      >
        <Info :size="16" />
      </button>

      <!-- Basemap Popover -->
      <div v-if="openPanel === 'basemap'" class="rail-popover basemap-popover" role="menu">
        <div class="pop-title">底图风格</div>
        <div class="bm-grid">
          <button
            v-for="item in basemapChoices"
            :key="item.mode"
            type="button"
            class="bm-card"
            :class="{ active: playbackStore.basemapMode === item.mode }"
            @click="playbackStore.basemapMode = item.mode"
          >
            <strong>{{ item.label }}</strong>
            <span>{{ item.desc }}</span>
          </button>
        </div>
        <label class="pop-check">
          <input v-model="playbackStore.showBasemapLabels" type="checkbox" />
          <span>显示底图地名标注</span>
        </label>
        <label class="pop-check pop-check-tight">
          <input v-model="playbackStore.hideStationaryVessels" type="checkbox" />
          <span>隐藏静止锚泊船</span>
        </label>
      </div>

      <!-- Legend Popover -->
      <div v-if="openPanel === 'legend'" class="rail-popover legend-popover" role="region" aria-label="图例说明">
        <div class="pop-title">图例说明</div>
        <div class="legend-cols">
          <div class="lg-col">
            <span class="lg-head">海上</span>
            <span class="lg-item"><i class="sw-dot" style="background:#0B6E8C"></i>货轮</span>
            <span class="lg-item"><i class="sw-dot" style="background:#B83B2A"></i>油轮</span>
            <span class="lg-item"><i class="sw-dot" style="background:#C97A10"></i>拖轮</span>
            <span class="lg-item"><i class="sw-ring"></i>锚泊</span>
          </div>
          <div class="lg-col">
            <span class="lg-head">陆路</span>
            <span class="lg-item"><i class="sw-line" style="background:#10b981"></i>畅通</span>
            <span class="lg-item"><i class="sw-line" style="background:#f59e0b"></i>缓行</span>
            <span class="lg-item"><i class="sw-line" style="background:#ef4444"></i>拥堵</span>
            <span class="lg-item"><i class="sw-rail"></i>铁路</span>
          </div>
        </div>
        <div class="legend-note">
          <i class="sw-heat"></i>
          <span>浅色热晕 = 锚泊停泊密集区</span>
        </div>
      </div>
    </div>
  </aside>
</template>

<style scoped>
.map-right-rail {
  position: absolute;
  top: 12px;
  right: 12px;
  z-index: 18;
  display: flex;
  flex-direction: column;
  gap: 8px;
  transition: right 0.2s ease;
}

.map-right-rail.drawer-open {
  right: 372px;
}

.rail-group {
  width: 36px;
  display: flex;
  flex-direction: column;
  border-radius: 8px;
  overflow: visible;
  background: rgba(255, 255, 255, 0.94);
  border: 1px solid var(--border-hairline);
  box-shadow: 0 4px 14px -2px rgba(15, 35, 52, 0.14), 0 1px 4px rgba(15, 35, 52, 0.08);
  backdrop-filter: blur(10px);
}

.rail-pop-anchor {
  position: relative;
}

.rail-btn {
  width: 34px;
  height: 34px;
  border: none;
  border-bottom: 1px solid var(--border-hairline);
  background: transparent;
  color: var(--ink-secondary);
  display: flex;
  align-items: center;
  justify-content: center;
  cursor: pointer;
  transition: background-color 0.15s ease, color 0.15s ease;
}

.rail-btn:first-child {
  border-top-left-radius: 7px;
  border-top-right-radius: 7px;
}

.rail-btn:last-of-type {
  border-bottom: none;
  border-bottom-left-radius: 7px;
  border-bottom-right-radius: 7px;
}

.rail-btn:hover {
  background: var(--surface-subtle);
  color: var(--ink-primary);
}

.rail-btn.active {
  background: var(--accent-primary-soft);
  color: var(--accent-primary);
}

.rail-btn.is-focus-active {
  background: #FEF3C7;
  color: #B45309;
  box-shadow: inset 0 0 0 1px #F59E0B;
}

.map-right-rail.is-dark .rail-btn.is-focus-active {
  background: rgba(217, 119, 6, 0.35);
  color: #FCD34D;
  box-shadow: inset 0 0 0 1px #F59E0B;
}

/* Dark / Satellite adaptive frosted obsidian glass */
.map-right-rail.is-dark .rail-group {
  background: rgba(15, 23, 42, 0.84);
  border-color: rgba(148, 163, 184, 0.28);
  box-shadow: 0 6px 18px -2px rgba(2, 6, 23, 0.42), 0 1px 4px rgba(2, 6, 23, 0.28);
}

.map-right-rail.is-dark .rail-btn {
  border-bottom-color: rgba(148, 163, 184, 0.2);
  color: #CBD5E1;
}

.map-right-rail.is-dark .rail-btn:hover {
  background: rgba(30, 41, 59, 0.94);
  color: #F8FAFC;
}

.map-right-rail.is-dark .rail-btn.active {
  background: rgba(14, 116, 144, 0.45);
  color: #7DD3FC;
}

/* Left-anchored popover */
.rail-popover {
  position: absolute;
  top: 0;
  right: calc(100% + 10px);
  padding: 10px 12px;
  border-radius: 8px;
  background: rgba(255, 255, 255, 0.96);
  border: 1px solid var(--border-hairline);
  box-shadow: 0 8px 24px -4px rgba(15, 35, 52, 0.18), 0 2px 6px rgba(15, 35, 52, 0.08);
  backdrop-filter: blur(12px);
  color: var(--ink-primary);
  z-index: 22;
}

.map-right-rail.is-dark .rail-popover {
  background: rgba(15, 23, 42, 0.92);
  border-color: rgba(148, 163, 184, 0.3);
  color: #F1F5F9;
  box-shadow: 0 10px 26px -4px rgba(2, 6, 23, 0.55);
}

.pop-title {
  font-size: 11.5px;
  font-weight: 600;
  color: var(--ink-muted);
  margin-bottom: 8px;
}

.map-right-rail.is-dark .pop-title {
  color: #94A3B8;
}

.basemap-popover {
  width: 228px;
}

.bm-grid {
  display: grid;
  grid-template-columns: repeat(2, 1fr);
  gap: 6px;
}

.bm-card {
  border: 1px solid var(--border-hairline);
  border-radius: 6px;
  background: transparent;
  padding: 7px 8px;
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 2px;
  cursor: pointer;
  color: inherit;
  text-align: left;
  transition: border-color 0.15s ease, background-color 0.15s ease;
}

.bm-card strong {
  font-size: 12.5px;
  font-weight: 600;
}

.bm-card span {
  font-size: 10.5px;
  color: var(--ink-muted);
}

.bm-card:hover {
  border-color: var(--border-strong);
  background: var(--surface-subtle);
}

.bm-card.active {
  border-color: var(--accent-primary);
  background: var(--accent-primary-soft);
  color: var(--accent-primary);
}

.map-right-rail.is-dark .bm-card {
  border-color: rgba(148, 163, 184, 0.24);
}

.map-right-rail.is-dark .bm-card span {
  color: #94A3B8;
}

.map-right-rail.is-dark .bm-card:hover {
  background: rgba(30, 41, 59, 0.85);
}

.map-right-rail.is-dark .bm-card.active {
  border-color: #38BDF8;
  background: rgba(14, 116, 144, 0.35);
  color: #E0F2FE;
}

.pop-check {
  margin-top: 9px;
  padding-top: 8px;
  border-top: 1px solid var(--border-hairline);
  display: flex;
  align-items: center;
  gap: 7px;
  font-size: 12px;
  cursor: pointer;
}

.pop-check-tight {
  margin-top: 6px;
  padding-top: 0;
  border-top: none;
}

.map-right-rail.is-dark .pop-check {
  border-top-color: rgba(148, 163, 184, 0.2);
}

.legend-popover {
  width: 192px;
}

.legend-note {
  margin-top: 8px;
  padding-top: 7px;
  border-top: 1px solid var(--border-hairline);
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 11px;
  color: var(--ink-muted);
}

.map-right-rail.is-dark .legend-note {
  border-top-color: rgba(148, 163, 184, 0.2);
  color: #CBD5E1;
}

.sw-heat {
  width: 14px;
  height: 14px;
  border-radius: 50%;
  background: radial-gradient(circle, rgba(11, 93, 122, 0.65) 0%, rgba(14, 116, 144, 0.34) 48%, rgba(56, 152, 184, 0.10) 80%, transparent 100%);
  flex-shrink: 0;
}

.legend-cols {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 12px;
}

.lg-col {
  display: flex;
  flex-direction: column;
  gap: 5px;
}

.lg-head {
  font-size: 11px;
  font-weight: 600;
  color: var(--ink-muted);
}

.map-right-rail.is-dark .lg-head {
  color: #94A3B8;
}

.lg-item {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-size: 11.5px;
  white-space: nowrap;
}

.sw-dot {
  width: 8px;
  height: 8px;
  border-radius: 50%;
}

.sw-ring {
  width: 8px;
  height: 8px;
  border-radius: 50%;
  border: 2px solid #94A3B8;
  background: #FFFFFF;
}

.sw-line {
  width: 12px;
  height: 3px;
  border-radius: 2px;
}

.sw-rail {
  width: 12px;
  height: 3px;
  background: repeating-linear-gradient(90deg, #0891b2 0 4px, #FFFFFF 4px 6px);
  border-radius: 1px;
}

@media (max-width: 900px) {
  .map-right-rail.drawer-open {
    right: 12px;
  }
}
</style>
