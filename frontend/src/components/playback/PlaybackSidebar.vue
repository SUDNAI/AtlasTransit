<script setup lang="ts">
import {
  Bookmark,
  ChevronLeft,
  Compass,
  Crosshair,
  Filter,
  Layers,
  Pentagon,
  Search,
  SlidersHorizontal,
  Target,
  TrainFront,
  Truck,
  Warehouse,
  Wrench,
} from 'lucide-vue-next'
import { computed, ref, watch } from 'vue'
import { congestionColorHex } from '../../composables/useLandPlaybackLayer'
import { useAuthStore } from '../../stores/auth'
import { useLandStore } from '../../stores/land'
import { usePlaybackStore } from '../../stores/playback'
import { usePortStore } from '../../stores/port'
import { useToastStore } from '../../stores/toast'
import { useWorkspaceStore } from '../../stores/workspace'
import type { BucketSeconds, LandViewMode, PortCode } from '../../types/api'
import {
  ALL_VESSEL_CATEGORIES,
  VESSEL_CATEGORY_META,
  formatCoords,
  fromDatetimeLocalUtcValue,
  toDatetimeLocalUtcValue,
} from '../../utils/format'

export interface ExploreScenario {
  id: string
  portCode: PortCode
  title: string
  subtitle: string
  start: string
  end: string
  viewMode: LandViewMode
}

const props = defineProps<{
  collapsed: boolean
  isDrawingGeofence: boolean
  width: number
  resizing?: boolean
  cursorCoords: { lon: number; lat: number } | null
  currentZoom: number
}>()

const emit = defineEmits<{
  (e: 'toggleCollapse'): void
  (e: 'switchPort', portCode: PortCode): void
  (e: 'reloadPlayback'): void
  (e: 'selectVessel', mmsi: number): void
  (e: 'selectCorridor', corridorCode: string): void
  (e: 'selectHub', hubCode: string): void
  (e: 'applyScenario', scenario: ExploreScenario): void
  (e: 'focusTopBottleneck'): void
  (e: 'startDrawGeofence'): void
  (e: 'saveViewBookmark'): void
  (e: 'resizeStart', ev: PointerEvent): void
  (e: 'resetWidth'): void
}>()

const portStore = usePortStore()
const playbackStore = usePlaybackStore()
const landStore = useLandStore()
const authStore = useAuthStore()
const workspaceStore = useWorkspaceStore()
const toastStore = useToastStore()

type SidebarTab = 'overview' | 'filters' | 'tools'
const activeTab = ref<SidebarTab>('overview')

const startInput = ref(toDatetimeLocalUtcValue(playbackStore.start))
const endInput = ref(toDatetimeLocalUtcValue(playbackStore.end))

watch(
  () => playbackStore.start,
  (val) => {
    startInput.value = toDatetimeLocalUtcValue(val)
  },
)
watch(
  () => playbackStore.end,
  (val) => {
    endInput.value = toDatetimeLocalUtcValue(val)
  },
)

let searchTimer: number | undefined
watch(
  () => playbackStore.searchQuery,
  () => {
    if (searchTimer) window.clearTimeout(searchTimer)
    searchTimer = window.setTimeout(() => {
      void playbackStore.searchVessels()
    }, 240)
  },
)

const bucketOptions: Array<{ value: BucketSeconds; label: string; hint: string }> = [
  { value: 60, label: '1分', hint: '每 1 分钟采样一帧，细节最密' },
  { value: 300, label: '5分', hint: '每 5 分钟采样一帧，默认均衡' },
  { value: 600, label: '10分', hint: '每 10 分钟采样一帧，浏览更轻快' },
  { value: 900, label: '15分', hint: '每 15 分钟采样一帧，适合长时段' },
]

const scenarios: ExploreScenario[] = [
  {
    id: 'lax-peak',
    portCode: 'USLAX',
    title: '洛杉矶港海陆协同高峰',
    subtitle: '圣佩德罗湾锚泊 · I-710 与阿拉米达铁路',
    start: '2024-07-01T12:00:00Z',
    end: '2024-07-01T15:00:00Z',
    viewMode: 'sea_land',
  },
  {
    id: 'nyc-rail',
    portCode: 'USNYC',
    title: '纽约港海铁联运走廊',
    subtitle: '纽瓦克港区 · ExpressRail 与 I-278',
    start: '2024-07-01T12:00:00Z',
    end: '2024-07-01T15:00:00Z',
    viewMode: 'sea_land',
  },
  {
    id: 'hou-channel',
    portCode: 'USHOU',
    title: '休斯敦航道与工业疏运',
    subtitle: '船航道高密度船舶 · SH-225 与 PTRA 环线',
    start: '2024-07-01T12:00:00Z',
    end: '2024-07-01T15:00:00Z',
    viewMode: 'sea_land',
  },
]

const matchedLandCorridors = computed(() => {
  const q = playbackStore.searchQuery.trim().toLowerCase()
  const list = landStore.activeNetwork?.corridors.features ?? []
  if (!q) return list.slice(0, 3)
  return list
    .filter(
      (c) =>
        c.properties.nameZh.toLowerCase().includes(q) ||
        c.properties.nameEn.toLowerCase().includes(q) ||
        (c.properties.roadRef ?? '').toLowerCase().includes(q),
    )
    .slice(0, 4)
})

const matchedLandHubs = computed(() => {
  const q = playbackStore.searchQuery.trim().toLowerCase()
  const list = landStore.activeNetwork?.hubs.features ?? []
  if (!q) return list.slice(0, 2)
  return list
    .filter(
      (h) =>
        h.properties.nameZh.toLowerCase().includes(q) ||
        h.properties.nameEn.toLowerCase().includes(q),
    )
    .slice(0, 3)
})

const portGeofences = computed(() =>
  workspaceStore.geofences.filter((g) => g.portCode === portStore.activePortCode),
)

const activeFilterCount = computed(() => {
  let n = playbackStore.selectedCategories.length
  if (playbackStore.minSog !== undefined) n++
  if (playbackStore.maxSog !== undefined) n++
  if (playbackStore.hideStationaryVessels) n++
  if (!landStore.showHighways) n++
  if (!landStore.showRail) n++
  if (!landStore.showHubs) n++
  if (!landStore.showFlowParticles) n++
  return n
})

function fmt1(v: number | undefined): string {
  if (v === undefined || Number.isNaN(Number(v))) return '--'
  return (Math.round(Number(v) * 10) / 10).toFixed(1)
}

function applyTimeAndReload(): void {
  playbackStore.start = fromDatetimeLocalUtcValue(startInput.value)
  playbackStore.end = fromDatetimeLocalUtcValue(endInput.value)
  emit('reloadPlayback')
}

function resetFilters(): void {
  playbackStore.selectedCategories = []
  playbackStore.minSog = undefined
  playbackStore.maxSog = undefined
  playbackStore.hideStationaryVessels = false
  landStore.showHighways = true
  landStore.showRail = true
  landStore.showHubs = true
  landStore.showFlowParticles = true
  emit('reloadPlayback')
}

function handleDrawTrigger(): void {
  if (!authStore.isAuthenticated) {
    toastStore.push('绘制并保存电子围栏前请先登录工作台', 'info')
  }
  emit('startDrawGeofence')
}

function handleBookmarkClick(): void {
  if (!authStore.isAuthenticated) {
    authStore.openModal('login')
    return
  }
  emit('saveViewBookmark')
}
</script>

<template>
  <aside
    class="playback-sidebar"
    :class="{ collapsed: props.collapsed, resizing: props.resizing }"
    :style="props.collapsed ? undefined : { width: `${props.width}px`, minWidth: `${props.width}px` }"
  >
    <div
      class="resize-handle"
      role="separator"
      aria-orientation="vertical"
      aria-label="拖拽调整侧栏宽度"
      title="拖拽调整宽度（双击恢复默认）"
      @pointerdown="emit('resizeStart', $event)"
      @dblclick="emit('resetWidth')"
    ></div>

    <div class="sidebar-header">
      <div class="header-title">
        <SlidersHorizontal :size="14" />
        <span>控制台</span>
      </div>
      <button
        type="button"
        class="btn btn-icon btn-sm"
        title="收起侧栏"
        aria-label="收起侧栏"
        @click="emit('toggleCollapse')"
      >
        <ChevronLeft :size="15" />
      </button>
    </div>

    <nav class="tab-strip" role="tablist" aria-label="控制台功能分区">
      <button
        type="button"
        role="tab"
        class="tab-btn"
        :class="{ active: activeTab === 'overview' }"
        :aria-selected="activeTab === 'overview'"
        @click="activeTab = 'overview'"
      >
        <Compass :size="13" />
        <span>概览</span>
      </button>
      <button
        type="button"
        role="tab"
        class="tab-btn"
        :class="{ active: activeTab === 'filters' }"
        :aria-selected="activeTab === 'filters'"
        @click="activeTab = 'filters'"
      >
        <Filter :size="13" />
        <span>筛选</span>
        <span v-if="activeFilterCount > 0" class="tab-badge mono">{{ activeFilterCount }}</span>
      </button>
      <button
        type="button"
        role="tab"
        class="tab-btn"
        :class="{ active: activeTab === 'tools' }"
        :aria-selected="activeTab === 'tools'"
        @click="activeTab = 'tools'"
      >
        <Wrench :size="13" />
        <span>工具</span>
      </button>
    </nav>

    <div class="sidebar-scroll">
      <!-- TAB 1: Overview (Beginner-First, concise & scannable) -->
      <template v-if="activeTab === 'overview'">
        <section class="rail-section">
          <div class="section-row">
            <h3 class="section-label">当前态势</h3>
            <div class="section-actions">
              <button
                type="button"
                class="focus-toggle-chip"
                :class="{ active: playbackStore.bottleneckFocus }"
                :aria-pressed="playbackStore.bottleneckFocus"
                @click="playbackStore.bottleneckFocus = !playbackStore.bottleneckFocus"
              >
                <Target :size="11" />
                <span>瓶颈聚焦</span>
              </button>
              <button type="button" class="text-action" @click="emit('focusTopBottleneck')">
                <Crosshair :size="12" style="display:inline;vertical-align:-2px;margin-right:2px" />定位最堵点
              </button>
            </div>
          </div>

          <div class="kpi-row">
            <div class="kpi-cell">
              <span class="kpi-label">在港船舶</span>
              <strong class="kpi-value mono">{{ playbackStore.loadedVesselCount }}</strong>
            </div>
            <div class="kpi-cell">
              <span class="kpi-label">陆路均堵</span>
              <strong
                class="kpi-value mono"
                :style="{ color: congestionColorHex(landStore.liveSummary.avgCongestion) }"
              >
                {{ fmt1(landStore.liveSummary.avgCongestion) }}
              </strong>
            </div>
            <div class="kpi-cell">
              <span class="kpi-label">峰值排队</span>
              <strong class="kpi-value mono">{{ fmt1(landStore.liveSummary.maxQueueMin) }}<small>m</small></strong>
            </div>
          </div>
        </section>

        <section class="rail-section">
          <h3 class="section-label">一键探索场景</h3>
          <div class="scenario-list">
            <button
              v-for="sc in scenarios"
              :key="sc.id"
              type="button"
              class="scenario-item"
              :class="{ active: portStore.activePortCode === sc.portCode }"
              @click="emit('applyScenario', sc)"
            >
              <strong>{{ sc.title }}</strong>
              <span>{{ sc.subtitle }}</span>
            </button>
          </div>
        </section>

        <section class="rail-section flex-section">
          <div class="section-row">
            <h3 class="section-label">快速查找</h3>
            <button
              v-if="playbackStore.searchQuery"
              type="button"
              class="text-action"
              @click="playbackStore.searchQuery = ''"
            >
              清空
            </button>
          </div>

          <div class="search-box">
            <Search :size="14" class="search-icon" />
            <input
              v-model="playbackStore.searchQuery"
              type="search"
              class="field-input search-input"
              placeholder="搜船名、公路、铁路或场站..."
            />
          </div>

          <div class="unified-results">
            <template v-if="matchedLandCorridors.length || matchedLandHubs.length">
              <div class="result-group-label">陆路设施</div>
              <button
                v-for="c in matchedLandCorridors"
                :key="c.properties.corridorCode"
                type="button"
                class="result-row"
                :class="{ selected: landStore.selectedFacility?.code === c.properties.corridorCode }"
                @click="emit('selectCorridor', c.properties.corridorCode)"
              >
                <span
                  class="cat-dot"
                  :style="{
                    backgroundColor: congestionColorHex(
                      landStore.currentCorridorMap.get(c.properties.corridorCode)?.[3] ?? 24,
                      c.properties.mode === 'RAIL',
                    ),
                  }"
                ></span>
                <span class="result-main">
                  <span class="result-name">{{ c.properties.nameZh }}</span>
                  <span class="result-sub mono">
                    {{ c.properties.mode === 'RAIL' ? '铁路' : '高速' }} ·
                    {{ fmt1(landStore.currentCorridorMap.get(c.properties.corridorCode)?.[1] ?? c.properties.freeFlowSpeedKph) }} km/h
                  </span>
                </span>
              </button>
              <button
                v-for="h in matchedLandHubs"
                :key="h.properties.hubCode"
                type="button"
                class="result-row"
                :class="{ selected: landStore.selectedFacility?.code === h.properties.hubCode }"
                @click="emit('selectHub', h.properties.hubCode)"
              >
                <span
                  class="cat-dot"
                  :style="{
                    backgroundColor: congestionColorHex(
                      landStore.currentHubMap.get(h.properties.hubCode)?.[4] ?? 30,
                      false,
                    ),
                  }"
                ></span>
                <span class="result-main">
                  <span class="result-name">{{ h.properties.nameZh }}</span>
                  <span class="result-sub mono">
                    {{ h.properties.hubType === 'INTERMODAL_YARD' ? '场站' : '闸口' }} ·
                    排队 {{ fmt1(landStore.currentHubMap.get(h.properties.hubCode)?.[1] ?? 0) }} 分
                  </span>
                </span>
              </button>
            </template>

            <template v-if="playbackStore.searchResults.length">
              <div class="result-group-label">海上船舶</div>
              <button
                v-for="v in playbackStore.searchResults.slice(0, playbackStore.searchQuery ? 6 : 4)"
                :key="v.mmsi"
                type="button"
                class="result-row"
                :class="{ selected: playbackStore.selectedMmsi === v.mmsi }"
                @click="emit('selectVessel', v.mmsi)"
              >
                <span
                  class="cat-dot"
                  :style="{ backgroundColor: VESSEL_CATEGORY_META[v.vesselCategory].color }"
                ></span>
                <span class="result-main">
                  <span class="result-name">{{ v.vesselName || `船舶 ${v.mmsi}` }}</span>
                  <span class="result-sub">{{ VESSEL_CATEGORY_META[v.vesselCategory].label.split(' ')[0] }}</span>
                </span>
              </button>
            </template>

            <p
              v-if="
                !matchedLandCorridors.length &&
                !matchedLandHubs.length &&
                !playbackStore.searchResults.length
              "
              class="empty-inline"
            >
              {{ playbackStore.searchingVessels ? '正在检索...' : '未找到匹配的船只或设施' }}
            </p>
          </div>
        </section>
      </template>

      <!-- TAB 2: Filters (Time window, Maritime & Land filters) -->
      <template v-else-if="activeTab === 'filters'">
        <section class="rail-section">
          <div class="section-row">
            <h3 class="section-label">时间范围（世界协调时 UTC）</h3>
            <button type="button" class="text-action" @click="applyTimeAndReload">应用</button>
          </div>

          <div class="time-grid">
            <label class="compact-field">
              <span>起始</span>
              <input v-model="startInput" type="datetime-local" class="field-input mono" />
            </label>
            <label class="compact-field">
              <span>结束（最长 24 小时）</span>
              <input v-model="endInput" type="datetime-local" class="field-input mono" />
            </label>
          </div>

          <div class="bucket-row">
            <span class="field-caption" title="每隔多少分钟聚合一个关键帧">采样间隔</span>
            <div class="segmented-row">
              <button
                v-for="b in bucketOptions"
                :key="b.value"
                type="button"
                class="seg-btn"
                :class="{ active: playbackStore.bucketSeconds === b.value }"
                :title="b.hint"
                @click="playbackStore.bucketSeconds = b.value; applyTimeAndReload()"
              >
                {{ b.label }}
              </button>
            </div>
          </div>

          <button
            type="button"
            class="btn btn-primary btn-sm"
            style="width:100%"
            :disabled="playbackStore.loadingPlayback"
            @click="applyTimeAndReload"
          >
            {{ playbackStore.loadingPlayback ? '正在加载...' : '更新回放数据' }}
          </button>
        </section>

        <section class="rail-section">
          <div class="section-row">
            <h3 class="section-label">海上船型与航速</h3>
            <button
              v-if="activeFilterCount > 0"
              type="button"
              class="text-action"
              @click="resetFilters"
            >
              全部重置
            </button>
          </div>

          <div class="chip-grid">
            <button
              v-for="cat in ALL_VESSEL_CATEGORIES"
              :key="cat"
              type="button"
              class="cat-chip"
              :class="{ active: playbackStore.selectedCategories.includes(cat) }"
              @click="playbackStore.toggleCategory(cat); emit('reloadPlayback')"
            >
              <span class="cat-dot" :style="{ backgroundColor: VESSEL_CATEGORY_META[cat].color }"></span>
              <span>{{ VESSEL_CATEGORY_META[cat].label.split(' ')[0] }}</span>
            </button>
          </div>

          <div class="chip-grid">
            <button
              type="button"
              class="cat-chip"
              :class="{ active: playbackStore.hideStationaryVessels }"
              :aria-pressed="playbackStore.hideStationaryVessels"
              @click="playbackStore.hideStationaryVessels = !playbackStore.hideStationaryVessels"
            >
              <span>仅看在航船（隐藏静止）</span>
            </button>
          </div>

          <div class="sog-row">
            <label class="sog-field" title="SOG：对地航速（单位：节）">
              <span>最低航速（节）</span>
              <input
                v-model.number="playbackStore.minSog"
                type="number"
                min="0"
                max="50"
                step="0.5"
                class="field-input mono"
                placeholder="0"
                @change="emit('reloadPlayback')"
              />
            </label>
            <label class="sog-field" title="SOG：对地航速（单位：节）">
              <span>最高航速（节）</span>
              <input
                v-model.number="playbackStore.maxSog"
                type="number"
                min="0"
                max="50"
                step="0.5"
                class="field-input mono"
                placeholder="50"
                @change="emit('reloadPlayback')"
              />
            </label>
          </div>
        </section>

        <section class="rail-section">
          <h3 class="section-label">陆路货运要素</h3>
          <div class="chip-grid">
            <button
              type="button"
              class="cat-chip"
              :class="{ active: landStore.showHighways }"
              @click="landStore.showHighways = !landStore.showHighways"
            >
              <Truck :size="12" style="color:#d97706" />
              <span>货运高速</span>
            </button>
            <button
              type="button"
              class="cat-chip"
              :class="{ active: landStore.showRail }"
              @click="landStore.showRail = !landStore.showRail"
            >
              <TrainFront :size="12" style="color:#0891b2" />
              <span>货运铁路</span>
            </button>
            <button
              type="button"
              class="cat-chip"
              :class="{ active: landStore.showHubs }"
              @click="landStore.showHubs = !landStore.showHubs"
            >
              <Warehouse :size="12" style="color:#334155" />
              <span>闸口/场站</span>
            </button>
            <button
              type="button"
              class="cat-chip"
              :class="{ active: landStore.showFlowParticles }"
              @click="landStore.showFlowParticles = !landStore.showFlowParticles"
            >
              <span class="cat-dot" style="background-color:#10b981"></span>
              <span>车辆与班列</span>
            </button>
          </div>
        </section>
      </template>

      <!-- TAB 3: Tools (Layers, Basemap, Geofence, Bookmarks) -->
      <template v-else>
        <section class="rail-section">
          <div class="section-row">
            <h3 class="section-label">地图辅助图层</h3>
            <Layers :size="13" class="muted-icon" />
          </div>

          <div class="layer-toggles">
            <label class="toggle-item">
              <input v-model="playbackStore.showZones" type="checkbox" />
              <span>港区边界、锚地与泊位区</span>
            </label>
            <label class="toggle-item">
              <input v-model="playbackStore.showTrails" type="checkbox" />
              <span>在航船舶动态尾迹</span>
            </label>
            <label class="toggle-item">
              <input v-model="playbackStore.showGeofences" type="checkbox" />
              <span>我的电子围栏（{{ workspaceStore.geofences.length }}）</span>
            </label>
          </div>

          <div class="basemap-row" style="flex-direction: column; align-items: stretch; gap: 6px">
            <span class="field-caption">底图风格</span>
            <div class="basemap-grid" role="radiogroup" aria-label="底图风格">
              <button
                type="button"
                class="bm-cell"
                :class="{ active: playbackStore.basemapMode === 'ocean' }"
                @click="playbackStore.basemapMode = 'ocean'"
              >
                海图
              </button>
              <button
                type="button"
                class="bm-cell"
                :class="{ active: playbackStore.basemapMode === 'light' }"
                @click="playbackStore.basemapMode = 'light'"
              >
                极简
              </button>
              <button
                type="button"
                class="bm-cell"
                :class="{ active: playbackStore.basemapMode === 'dark' }"
                @click="playbackStore.basemapMode = 'dark'"
              >
                暗夜
              </button>
              <button
                type="button"
                class="bm-cell"
                :class="{ active: playbackStore.basemapMode === 'satellite' }"
                @click="playbackStore.basemapMode = 'satellite'"
              >
                卫星
              </button>
            </div>
            <label class="toggle-item" style="margin-top: 2px">
              <input v-model="playbackStore.showBasemapLabels" type="checkbox" />
              <span>显示底图地名标注</span>
            </label>
          </div>
        </section>

        <section class="rail-section">
          <h3 class="section-label">区域分析与收藏</h3>
          <div class="tool-actions">
            <button
              type="button"
              class="btn btn-sm draw-btn"
              :class="{ 'btn-primary': props.isDrawingGeofence }"
              @click="handleDrawTrigger"
            >
              <Pentagon :size="14" />
              <span>{{ props.isDrawingGeofence ? '正在地图绘制中...' : '绘制自定义监测区域' }}</span>
            </button>
            <button type="button" class="btn btn-sm draw-btn" @click="handleBookmarkClick">
              <Bookmark :size="14" />
              <span>保存当前视角为书签</span>
            </button>
          </div>

          <div v-if="portGeofences.length" class="gf-list">
            <div class="result-group-label">当前港已保存区域</div>
            <div v-for="gf in portGeofences" :key="gf.id" class="gf-row">
              <span class="gf-name">{{ gf.name }}</span>
              <span class="gf-area mono">{{ gf.areaSqKm }} km²</span>
            </div>
          </div>
          <p v-else class="empty-inline">当前港暂无自定义区域，可点击上方按钮在地图勾画。</p>
        </section>
      </template>
    </div>

    <footer class="sidebar-footer">
      <div class="sync-line">
        <span
          class="sync-dot"
          :class="{
            'is-loading': playbackStore.loadingPlayback,
            'is-error': Boolean(playbackStore.playbackError),
            'is-ready': !playbackStore.loadingPlayback && !playbackStore.playbackError && playbackStore.totalFrames > 0,
          }"
        ></span>
        <span v-if="playbackStore.loadingPlayback">同步数据中...</span>
        <span v-else-if="playbackStore.playbackError" class="is-error">加载失败，请重试</span>
        <span v-else class="mono">{{ playbackStore.totalFrames }} 帧 · {{ playbackStore.loadedVesselCount }} 船 · {{ landStore.liveSummary.corridorCount }} 廊</span>
      </div>
      <div class="coord-line mono">
        <span>{{ props.cursorCoords ? formatCoords(props.cursorCoords.lon, props.cursorCoords.lat) : '移动鼠标查看坐标' }}</span>
        <span>Z {{ props.currentZoom.toFixed(1) }}</span>
      </div>
    </footer>
  </aside>
</template>

<style scoped>
.playback-sidebar {
  position: relative;
  height: 100%;
  background: var(--surface-panel);
  border-right: 1px solid var(--border-hairline);
  display: flex;
  flex-direction: column;
  flex-shrink: 0;
  z-index: 20;
  overflow: hidden;
}

.playback-sidebar.collapsed {
  width: 0 !important;
  min-width: 0 !important;
  border-right: none;
}

.resize-handle {
  position: absolute;
  top: 0;
  right: -3px;
  width: 6px;
  height: 100%;
  cursor: col-resize;
  z-index: 25;
}

.resize-handle:hover,
.playback-sidebar.resizing .resize-handle {
  background: rgba(11, 93, 122, 0.28);
}

.sidebar-header {
  height: 44px;
  padding: 0 12px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  border-bottom: 1px solid var(--border-hairline);
  flex-shrink: 0;
}

.header-title {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-size: 13px;
  font-weight: 600;
  color: var(--ink-primary);
}

.tab-strip {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  border-bottom: 1px solid var(--border-hairline);
  background: var(--surface-canvas);
  flex-shrink: 0;
}

.tab-btn {
  position: relative;
  height: 36px;
  border: none;
  background: transparent;
  color: var(--ink-secondary);
  font-size: 12.5px;
  font-weight: 500;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 5px;
  cursor: pointer;
  transition: color 0.15s ease, background-color 0.15s ease;
}

.tab-btn:hover {
  color: var(--ink-primary);
  background: rgba(11, 93, 122, 0.05);
}

.tab-btn.active {
  color: var(--accent-primary);
  background: #FFFFFF;
  font-weight: 600;
}

.tab-btn.active::after {
  content: '';
  position: absolute;
  left: 10px;
  right: 10px;
  bottom: 0;
  height: 2px;
  background: var(--accent-primary);
}

.tab-badge {
  min-width: 16px;
  height: 16px;
  padding: 0 4px;
  border-radius: 999px;
  background: var(--accent-primary);
  color: #FFFFFF;
  font-size: 10.5px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
}

.sidebar-scroll {
  flex: 1;
  overflow-y: auto;
  display: flex;
  flex-direction: column;
}

.rail-section {
  padding: 12px 14px;
  border-bottom: 1px solid var(--border-hairline);
  display: flex;
  flex-direction: column;
  gap: 9px;
}

.flex-section {
  flex: 1;
  border-bottom: none;
}

.section-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.section-label {
  font-size: 12px;
  font-weight: 600;
  color: var(--ink-primary);
}

.text-action {
  border: none;
  background: transparent;
  color: var(--accent-primary);
  font-size: 11.5px;
  font-weight: 500;
  padding: 0;
  cursor: pointer;
}

.text-action:hover {
  text-decoration: underline;
}

.section-actions {
  display: inline-flex;
  align-items: center;
  gap: 8px;
}

.focus-toggle-chip {
  display: inline-flex;
  align-items: center;
  gap: 3px;
  height: 22px;
  padding: 0 7px;
  border-radius: 999px;
  border: 1px solid var(--border-strong);
  background: var(--surface-panel);
  color: var(--ink-secondary);
  font-size: 11px;
  font-weight: 500;
  cursor: pointer;
  transition: background-color 0.15s ease, border-color 0.15s ease, color 0.15s ease;
}

.focus-toggle-chip:hover {
  border-color: #D97706;
  color: #B45309;
}

.focus-toggle-chip.active {
  border-color: #D97706;
  background: #FEF3C7;
  color: #92400E;
  font-weight: 600;
}

.kpi-row {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  border-top: 1px solid var(--border-hairline);
  border-bottom: 1px solid var(--border-hairline);
  padding: 8px 0;
}

.kpi-cell {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 2px;
  border-right: 1px solid var(--border-hairline);
}

.kpi-cell:last-child {
  border-right: none;
}

.kpi-label {
  font-size: 11px;
  color: var(--ink-muted);
}

.kpi-value {
  font-size: 16px;
  font-weight: 700;
  color: var(--ink-primary);
}

.kpi-value small {
  font-size: 11px;
  font-weight: 500;
  color: var(--ink-muted);
  margin-left: 1px;
}

.scenario-list {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.scenario-item {
  width: 100%;
  border: 1px solid var(--border-hairline);
  border-radius: 6px;
  background: #FFFFFF;
  padding: 8px 10px;
  display: flex;
  flex-direction: column;
  gap: 2px;
  text-align: left;
  cursor: pointer;
  transition: border-color 0.15s ease, background-color 0.15s ease;
}

.scenario-item:hover {
  border-color: var(--accent-primary);
  background: #F6FAFC;
}

.scenario-item.active {
  border-color: var(--accent-primary);
  background: var(--accent-primary-soft);
}

.scenario-item strong {
  font-size: 12.5px;
  color: var(--ink-primary);
}

.scenario-item span {
  font-size: 11px;
  color: var(--ink-muted);
}

.search-box {
  position: relative;
}

.search-icon {
  position: absolute;
  left: 9px;
  top: 50%;
  transform: translateY(-50%);
  color: var(--ink-muted);
  pointer-events: none;
}

.search-input {
  width: 100%;
  padding-left: 28px;
  height: 30px;
  font-size: 12px;
}

.unified-results {
  display: flex;
  flex-direction: column;
  gap: 3px;
}

.result-group-label {
  font-size: 11px;
  font-weight: 600;
  color: var(--ink-muted);
  padding: 4px 2px 2px;
}

.result-row {
  width: 100%;
  border: none;
  border-radius: 5px;
  background: transparent;
  padding: 6px 8px;
  display: flex;
  align-items: center;
  gap: 8px;
  text-align: left;
  cursor: pointer;
}

.result-row:hover {
  background: var(--surface-subtle);
}

.result-row.selected {
  background: var(--accent-primary-soft);
}

.result-main {
  min-width: 0;
  display: flex;
  flex-direction: column;
}

.result-name {
  font-size: 12px;
  font-weight: 500;
  color: var(--ink-primary);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.result-sub {
  font-size: 11px;
  color: var(--ink-muted);
}

.cat-dot {
  width: 8px;
  height: 8px;
  border-radius: 50%;
  flex-shrink: 0;
}

.empty-inline {
  font-size: 12px;
  color: var(--ink-muted);
  padding: 6px 2px;
}

.time-grid {
  display: flex;
  flex-direction: column;
  gap: 7px;
}

.compact-field {
  display: flex;
  flex-direction: column;
  gap: 3px;
  font-size: 11.5px;
  color: var(--ink-secondary);
}

.compact-field .field-input {
  height: 29px;
  font-size: 11.5px;
}

.bucket-row,
.basemap-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.field-caption {
  font-size: 12px;
  color: var(--ink-secondary);
}

.segmented-row {
  display: inline-flex;
  border: 1px solid var(--border-hairline);
  border-radius: 5px;
  overflow: hidden;
}

.seg-btn {
  height: 26px;
  padding: 0 9px;
  border: none;
  border-right: 1px solid var(--border-hairline);
  background: #FFFFFF;
  color: var(--ink-secondary);
  font-size: 11.5px;
  cursor: pointer;
}

.seg-btn:last-child {
  border-right: none;
}

.seg-btn.active {
  background: var(--accent-primary);
  color: #FFFFFF;
}

.basemap-grid {
  display: grid;
  grid-template-columns: repeat(4, 1fr);
  gap: 5px;
}

.bm-cell {
  height: 28px;
  border: 1px solid var(--border-hairline);
  border-radius: 5px;
  background: #FFFFFF;
  color: var(--ink-secondary);
  font-size: 12px;
  cursor: pointer;
}

.bm-cell:hover {
  border-color: var(--border-strong);
  color: var(--ink-primary);
}

.bm-cell.active {
  border-color: var(--accent-primary);
  background: var(--accent-primary);
  color: #FFFFFF;
  font-weight: 600;
}

.chip-grid {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}

.cat-chip {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  height: 27px;
  padding: 0 9px;
  border: 1px solid var(--border-hairline);
  border-radius: 999px;
  background: #FFFFFF;
  color: var(--ink-secondary);
  font-size: 11.5px;
  cursor: pointer;
}

.cat-chip:hover {
  border-color: var(--border-strong);
}

.cat-chip.active {
  border-color: var(--accent-primary);
  background: var(--accent-primary-soft);
  color: var(--accent-primary);
  font-weight: 600;
}

.sog-row {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 8px;
}

.sog-field {
  display: flex;
  flex-direction: column;
  gap: 3px;
  font-size: 11.5px;
  color: var(--ink-secondary);
}

.sog-field .field-input {
  height: 28px;
  font-size: 12px;
}

.layer-toggles {
  display: flex;
  flex-direction: column;
  gap: 7px;
}

.toggle-item {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 12.5px;
  color: var(--ink-secondary);
  cursor: pointer;
}

.muted-icon {
  color: var(--ink-muted);
}

.tool-actions {
  display: flex;
  flex-direction: column;
  gap: 7px;
}

.draw-btn {
  width: 100%;
  justify-content: center;
}

.gf-list {
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.gf-row {
  display: flex;
  justify-content: space-between;
  font-size: 12px;
  padding: 5px 8px;
  border-radius: 5px;
  background: var(--surface-canvas);
}

.gf-name {
  color: var(--ink-primary);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.gf-area {
  color: var(--ink-muted);
  flex-shrink: 0;
  margin-left: 8px;
}

.sidebar-footer {
  padding: 8px 12px;
  border-top: 1px solid var(--border-hairline);
  background: var(--surface-canvas);
  display: flex;
  flex-direction: column;
  gap: 3px;
  flex-shrink: 0;
}

.sync-line {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 11.5px;
  color: var(--ink-secondary);
}

.sync-dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: var(--border-strong);
}

.sync-dot.is-ready {
  background: #1D6F42;
}

.sync-dot.is-loading {
  background: #0B5D7A;
}

.sync-dot.is-error {
  background: #B42318;
}

.sync-line .is-error {
  color: #B42318;
}

.coord-line {
  display: flex;
  justify-content: space-between;
  font-size: 10.5px;
  color: var(--ink-muted);
}

@media (max-width: 720px) {
  .playback-sidebar {
    position: absolute;
    top: 0;
    left: 0;
    bottom: 0;
    box-shadow: var(--shadow-drawer);
    z-index: 30;
  }
}
</style>
