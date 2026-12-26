<script setup lang="ts">
import * as echarts from 'echarts'
import { Bookmark, Download, Ship, X } from 'lucide-vue-next'
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useAuthStore } from '../../stores/auth'
import { usePlaybackStore } from '../../stores/playback'
import { usePortStore } from '../../stores/port'
import { useToastStore } from '../../stores/toast'
import { useWorkspaceStore } from '../../stores/workspace'
import {
  STAY_TYPE_LABELS,
  VESSEL_CATEGORY_META,
  formatDurationMinutes,
  formatUtcTimestamp,
} from '../../utils/format'

const props = defineProps<{
  liveSog?: number | null
  liveCog?: number | null
}>()

const emit = defineEmits<{
  (e: 'close'): void
}>()

const playbackStore = usePlaybackStore()
const portStore = usePortStore()
const authStore = useAuthStore()
const workspaceStore = useWorkspaceStore()
const toastStore = useToastStore()

const chartEl = ref<HTMLElement | null>(null)
let chart: echarts.ECharts | null = null
let resizeObserver: ResizeObserver | null = null

const vessel = computed(() => playbackStore.selectedVessel)
const track = computed(() => playbackStore.vesselTrack)

const isBookmarked = computed(() => {
  if (!playbackStore.selectedMmsi) return false
  return workspaceStore.bookmarks.some(
    (b) => b.bookmarkType === 'VESSEL' && b.mmsi === playbackStore.selectedMmsi,
  )
})

function renderChart(): void {
  if (!chartEl.value) return
  if (!chart) {
    chart = echarts.init(chartEl.value)
  }
  const telemetry = track.value?.telemetry ?? []
  const times = telemetry.map((t) => t.ts.slice(11, 16))
  const sogs = telemetry.map((t) => t.sog ?? 0)

  chart.setOption({
    animation: false,
    grid: { top: 14, right: 12, bottom: 24, left: 34 },
    tooltip: {
      trigger: 'axis',
      backgroundColor: '#0F2334',
      borderColor: '#25435D',
      textStyle: { color: '#F4F7FA', fontSize: 12 },
      formatter: (params: unknown) => {
        const list = params as Array<{ axisValue: string; data: number }>
        const pt = list[0]
        if (!pt) return ''
        return `${pt.axisValue} UTC<br/>航速 SOG: <b>${pt.data} kn</b>`
      },
    },
    xAxis: {
      type: 'category',
      data: times,
      axisLine: { lineStyle: { color: '#D6DFE6' } },
      axisLabel: { color: '#5C7083', fontSize: 10 },
      axisTick: { show: false },
    },
    yAxis: {
      type: 'value',
      name: 'kn',
      nameTextStyle: { color: '#5C7083', fontSize: 10, padding: [0, 20, 0, 0] },
      splitLine: { lineStyle: { color: '#EAEFF3' } },
      axisLabel: { color: '#5C7083', fontSize: 10 },
    },
    series: [
      {
        type: 'line',
        data: sogs,
        showSymbol: false,
        smooth: 0.2,
        lineStyle: { color: '#0B5D7A', width: 1.8 },
        areaStyle: { color: 'rgba(11, 93, 122, 0.12)' },
      },
    ],
  })
}

watch(
  () => track.value,
  async () => {
    await nextTick()
    renderChart()
  },
  { deep: false },
)

onMounted(async () => {
  await nextTick()
  renderChart()
  if (chartEl.value) {
    resizeObserver = new ResizeObserver(() => {
      chart?.resize()
    })
    resizeObserver.observe(chartEl.value)
  }
})

onBeforeUnmount(() => {
  resizeObserver?.disconnect()
  chart?.dispose()
  chart = null
})

async function handleBookmarkToggle(): Promise<void> {
  if (!authStore.isAuthenticated) {
    authStore.openModal('login')
    return
  }
  if (!vessel.value) return
  const existing = workspaceStore.bookmarks.find(
    (b) => b.bookmarkType === 'VESSEL' && b.mmsi === vessel.value!.mmsi,
  )
  if (existing) {
    await workspaceStore.deleteBookmark(existing.id)
    return
  }
  await workspaceStore.createBookmark({
    bookmarkType: 'VESSEL',
    portCode: portStore.activePortCode,
    mmsi: vessel.value.mmsi,
    title: `${vessel.value.vesselName || vessel.value.mmsi}（${portStore.activePortCode}）`,
    payload: {
      start: playbackStore.start,
      end: playbackStore.end,
    },
  })
}

async function handleExportVessel(): Promise<void> {
  if (!authStore.isAuthenticated) {
    authStore.openModal('login')
    return
  }
  if (!vessel.value) return
  await workspaceStore.submitExport({
    portCode: portStore.activePortCode,
    dataset: 'POSITIONS',
    format: 'CSV',
    start: playbackStore.start,
    end: playbackStore.end,
    mmsi: vessel.value.mmsi,
  })
  toastStore.push('已创建单船轨迹导出任务，可前往任务中心查看 SSE 进度', 'success')
}
</script>

<template>
  <aside v-if="playbackStore.selectedMmsi !== null" class="vessel-drawer panel" aria-label="船舶详情面板">
    <div class="drawer-head">
      <div class="head-main">
        <div class="head-title-row">
          <Ship :size="16" class="ship-icon" />
          <h3>{{ vessel?.vesselName || `MMSI ${playbackStore.selectedMmsi}` }}</h3>
        </div>
        <div class="head-sub">
          <span class="mono">MMSI {{ playbackStore.selectedMmsi }}</span>
          <span
            v-if="vessel"
            class="cat-badge"
            :style="{
              color: VESSEL_CATEGORY_META[vessel.vesselCategory].color,
              borderColor: VESSEL_CATEGORY_META[vessel.vesselCategory].color + '44',
              backgroundColor: VESSEL_CATEGORY_META[vessel.vesselCategory].color + '14',
            }"
          >
            {{ VESSEL_CATEGORY_META[vessel.vesselCategory].label }}
          </span>
        </div>
      </div>

      <div class="head-actions">
        <button
          type="button"
          class="btn btn-icon btn-sm"
          :class="{ 'btn-primary': isBookmarked }"
          :title="isBookmarked ? '取消收藏船舶' : '收藏该船舶'"
          aria-label="收藏船舶"
          @click="handleBookmarkToggle"
        >
          <Bookmark :size="14" />
        </button>
        <button type="button" class="btn btn-icon btn-sm" aria-label="关闭抽屉" @click="emit('close')">
          <X :size="15" />
        </button>
      </div>
    </div>

    <div v-if="playbackStore.loadingVessel" class="drawer-loading">
      <div class="skeleton-line" style="height: 54px"></div>
      <div class="skeleton-line" style="height: 140px"></div>
      <div class="skeleton-line" style="height: 90px"></div>
    </div>

    <div v-else-if="vessel" class="drawer-body">
      <section class="drawer-section">
        <dl class="spec-grid">
          <div class="spec-cell">
            <dt>IMO / 呼号</dt>
            <dd class="mono">{{ vessel.imo || '—' }} · {{ vessel.callSign || '—' }}</dd>
          </div>
          <div class="spec-cell">
            <dt>主尺度 (长 × 宽)</dt>
            <dd class="mono">
              {{ vessel.length ? `${vessel.length} m` : '—' }} × {{ vessel.width ? `${vessel.width} m` : '—' }}
            </dd>
          </div>
          <div class="spec-cell">
            <dt>吃水 / 转发器</dt>
            <dd class="mono">{{ vessel.draft ? `${vessel.draft} m` : '—' }} · Class {{ vessel.transceiver || 'A' }}</dd>
          </div>
          <div class="spec-cell">
            <dt>当前插值航速 / 航向</dt>
            <dd class="mono">
              {{ props.liveSog !== undefined && props.liveSog !== null ? `${props.liveSog} kn` : '—' }}
              /
              {{ props.liveCog !== undefined && props.liveCog !== null ? `${Math.round(props.liveCog)}°` : '—' }}
            </dd>
          </div>
        </dl>
      </section>

      <section v-if="track" class="drawer-section">
        <div class="section-head">
          <h4>轨迹抽稀与航速剖面 (SOG)</h4>
          <span class="simplify-pill mono" title="随地图缩放级别自动触发 ST_SimplifyPreserveTopology 容差重算">
            {{ track.rawPointCount }} → {{ track.simplifiedPointCount }} 点 · tol {{ track.toleranceDegrees }}°
          </span>
        </div>
        <div ref="chartEl" class="sog-chart"></div>
      </section>

      <section v-if="track" class="drawer-section">
        <div class="section-head">
          <h4>港区停泊事件记录 (Port Calls)</h4>
          <span class="mono muted-count">{{ track.portCalls.length }} 条</span>
        </div>
        <div v-if="track.portCalls.length" class="calls-list">
          <div v-for="pc in track.portCalls" :key="pc.id" class="call-row">
            <div class="call-top">
              <span class="badge-pill badge-info">{{ STAY_TYPE_LABELS[pc.stayType] }}</span>
              <span class="mono call-port">{{ pc.portCode }}</span>
            </div>
            <div class="call-times mono">
              {{ formatUtcTimestamp(pc.enteredAt).slice(5, 16) }} → {{ formatUtcTimestamp(pc.exitedAt).slice(5, 16) }}
            </div>
            <div class="call-durations">
              <span>锚泊等泊 <strong class="mono">{{ formatDurationMinutes(pc.anchorageWaitMin) }}</strong></span>
              <span>靠泊作业 <strong class="mono">{{ formatDurationMinutes(pc.berthStayMin) }}</strong></span>
            </div>
          </div>
        </div>
        <p v-else class="empty-note">当前时间窗内无已闭合 Port Call 停泊记录。</p>
      </section>
    </div>

    <div v-if="vessel" class="drawer-foot">
      <button type="button" class="btn btn-sm foot-btn" @click="handleExportVessel">
        <Download :size="14" />
        <span>导出该船轨迹 (CSV 异步任务)</span>
      </button>
    </div>
  </aside>
</template>

<style scoped>
.vessel-drawer {
  position: absolute;
  top: 12px;
  right: 12px;
  bottom: 100px;
  width: 380px;
  max-width: calc(100vw - 24px);
  box-shadow: var(--shadow-drawer);
  z-index: 25;
  display: flex;
  flex-direction: column;
  overflow: hidden;
}

.drawer-head {
  padding: 12px 14px;
  border-bottom: 1px solid var(--border-hairline);
  background: var(--surface-subtle);
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 8px;
}

.head-main {
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.head-title-row {
  display: flex;
  align-items: center;
  gap: 6px;
}

.ship-icon {
  color: var(--accent-primary);
  flex-shrink: 0;
}

.head-title-row h3 {
  font-size: 14.5px;
  font-weight: 600;
  color: var(--ink-primary);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.head-sub {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 12px;
  color: var(--ink-secondary);
}

.cat-badge {
  display: inline-flex;
  align-items: center;
  height: 20px;
  padding: 0 7px;
  border-radius: 4px;
  border: 1px solid;
  font-size: 11px;
  font-weight: 600;
}

.head-actions {
  display: flex;
  gap: 4px;
  flex-shrink: 0;
}

.drawer-loading {
  padding: 14px;
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.drawer-body {
  flex: 1;
  overflow-y: auto;
}

.drawer-section {
  padding: 12px 14px;
  border-bottom: 1px solid var(--border-hairline);
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.drawer-section:last-child {
  border-bottom: none;
}

.spec-grid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 10px 12px;
}

.spec-cell {
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.spec-cell dt {
  font-size: 11px;
  color: var(--ink-muted);
}

.spec-cell dd {
  font-size: 12px;
  color: var(--ink-primary);
  font-weight: 500;
}

.section-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.section-head h4 {
  font-size: 12.5px;
  font-weight: 600;
  color: var(--ink-primary);
}

.simplify-pill {
  font-size: 11px;
  color: var(--accent-primary);
  background: var(--accent-primary-soft);
  padding: 2px 6px;
  border-radius: 4px;
}

.muted-count {
  font-size: 11.5px;
  color: var(--ink-muted);
}

.sog-chart {
  width: 100%;
  height: 150px;
}

.calls-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.call-row {
  padding: 8px 10px;
  border: 1px solid var(--border-hairline);
  border-radius: var(--radius-sm);
  background: var(--surface-canvas);
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.call-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.call-port {
  font-size: 11.5px;
  color: var(--ink-muted);
}

.call-times {
  font-size: 11.5px;
  color: var(--ink-secondary);
}

.call-durations {
  display: flex;
  gap: 14px;
  font-size: 12px;
  color: var(--ink-secondary);
}

.call-durations strong {
  color: var(--ink-primary);
}

.empty-note {
  font-size: 12px;
  color: var(--ink-muted);
}

.drawer-foot {
  padding: 10px 14px;
  border-top: 1px solid var(--border-hairline);
  background: var(--surface-subtle);
}

.foot-btn {
  width: 100%;
}
</style>
