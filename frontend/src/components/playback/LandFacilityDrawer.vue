<script setup lang="ts">
import { Download, Gauge, TrainFront, Truck, Warehouse, X } from 'lucide-vue-next'
import * as echarts from 'echarts'
import { computed, nextTick, onBeforeUnmount, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { useAuthStore } from '../../stores/auth'
import { useLandStore } from '../../stores/land'
import { usePlaybackStore } from '../../stores/playback'
import { usePortStore } from '../../stores/port'
import { useThemeStore } from '../../stores/theme'
import { useWorkspaceStore } from '../../stores/workspace'
import type { TrafficStatus } from '../../types/api'
import { congestionColorHex } from '../../composables/useLandPlaybackLayer'

const landStore = useLandStore()
const playbackStore = usePlaybackStore()
const portStore = usePortStore()
const authStore = useAuthStore()
const themeStore = useThemeStore()
const workspaceStore = useWorkspaceStore()
const router = useRouter()

const chartEl = ref<HTMLElement | null>(null)
let chart: echarts.ECharts | null = null

const isOpen = computed(() => landStore.selectedFacility !== null)

const statusLabels: Record<TrafficStatus, string> = {
  FREE: '畅通',
  MODERATE: '缓行',
  CONGESTED: '拥堵',
  SEVERE: '严重拥堵',
}

function fmt1(value: number | null | undefined): string {
  if (value === null || value === undefined || Number.isNaN(Number(value))) return '--'
  return (Math.round(Number(value) * 10) / 10).toFixed(1)
}

const liveCorridor = computed(() => {
  const code = landStore.selectedFacility?.kind === 'corridor' ? landStore.selectedFacility.code : null
  return code ? landStore.currentCorridorMap.get(code) ?? null : null
})

const liveHub = computed(() => {
  const code = landStore.selectedFacility?.kind === 'hub' ? landStore.selectedFacility.code : null
  return code ? landStore.currentHubMap.get(code) ?? null : null
})

function renderChart(): void {
  if (!chartEl.value) return
  if (chart && chart.getDom() !== chartEl.value) {
    chart.dispose()
    chart = null
  }
  if (!chart) {
    chart = echarts.init(chartEl.value)
  }
  const corridor = landStore.corridorProfile
  const hub = landStore.hubProfile
  const isPixel = themeStore.isPixel
  const ink = isPixel ? '#142238' : '#3E5266'
  const axisLineColor = isPixel ? '#142238' : '#D6DFE6'
  const splitColor = isPixel ? '#D8CCB0' : '#EAEFF3'

  if (corridor && corridor.series.length) {
    const isRail = corridor.corridor.mode === 'RAIL'
    const lineColor = isPixel ? (isRail ? '#1A659E' : '#2E8B57') : (isRail ? '#0891b2' : '#0f766e')
    chart.setOption({
      animationDuration: isPixel ? 120 : 260,
      backgroundColor: isPixel ? '#F7F1E1' : 'transparent',
      grid: { top: 48, right: 46, bottom: 26, left: 46 },
      tooltip: {
        trigger: 'axis',
        backgroundColor: isPixel ? '#16263D' : undefined,
        borderColor: isPixel ? '#5EC2DC' : undefined,
        borderWidth: isPixel ? 2 : 1,
        textStyle: { color: isPixel ? '#F7F1E1' : undefined, fontSize: 12 },
      },
      legend: { top: 0, itemGap: 14, textStyle: { fontSize: 11, color: ink } },
      xAxis: {
        type: 'category',
        data: corridor.series.map((p) => p.ts.slice(11, 16)),
        axisLine: { lineStyle: { color: axisLineColor, width: isPixel ? 2 : 1 } },
        axisLabel: { fontSize: 10, color: ink },
      },
      yAxis: [
        {
          type: 'value',
          name: 'km/h',
          nameTextStyle: { fontSize: 10, color: ink },
          axisLabel: { fontSize: 10, color: ink },
          splitLine: { lineStyle: { color: splitColor, type: isPixel ? 'solid' : 'dashed' } },
        },
        {
          type: 'value',
          name: '指数',
          max: 100,
          nameTextStyle: { fontSize: 10, color: ink },
          axisLabel: { fontSize: 10, color: ink },
          splitLine: { show: false },
        },
      ],
      series: [
        {
          name: isRail ? '均速 (km/h)' : '车速 (km/h)',
          type: 'line',
          smooth: !isPixel,
          showSymbol: isPixel,
          symbol: isPixel ? 'rect' : 'circle',
          symbolSize: isPixel ? 5 : 4,
          data: corridor.series.map((p) => p.avgSpeedKph),
          itemStyle: { color: lineColor },
          lineStyle: { color: lineColor, width: isPixel ? 2.5 : 2 },
        },
        {
          name: '拥堵指数',
          type: 'bar',
          yAxisIndex: 1,
          data: corridor.series.map((p) => p.congestionIndex),
          itemStyle: isPixel
            ? {
                color: (params: { value: number }) => congestionColorHex(Number(params.value), isRail),
                borderColor: '#142238',
                borderWidth: 1,
                borderRadius: 0,
              }
            : {
                color: (params: { value: number }) => congestionColorHex(Number(params.value), isRail),
                opacity: 0.48,
              },
        },
      ],
    }, true)
    return
  }

  if (hub && hub.series.length) {
    const queueColor = isPixel ? '#D93829' : '#ef4444'
    chart.setOption({
      animationDuration: isPixel ? 120 : 260,
      backgroundColor: isPixel ? '#F7F1E1' : 'transparent',
      grid: { top: 48, right: 48, bottom: 26, left: 46 },
      tooltip: {
        trigger: 'axis',
        backgroundColor: isPixel ? '#16263D' : undefined,
        borderColor: isPixel ? '#5EC2DC' : undefined,
        borderWidth: isPixel ? 2 : 1,
        textStyle: { color: isPixel ? '#F7F1E1' : undefined, fontSize: 12 },
      },
      legend: { top: 0, itemGap: 14, textStyle: { fontSize: 11, color: ink } },
      xAxis: {
        type: 'category',
        data: hub.series.map((p) => p.ts.slice(11, 16)),
        axisLine: { lineStyle: { color: axisLineColor, width: isPixel ? 2 : 1 } },
        axisLabel: { fontSize: 10, color: ink },
      },
      yAxis: [
        {
          type: 'value',
          name: '排队(m)',
          nameTextStyle: { fontSize: 10, color: ink },
          axisLabel: { fontSize: 10, color: ink },
          splitLine: { lineStyle: { color: splitColor, type: isPixel ? 'solid' : 'dashed' } },
        },
        {
          type: 'value',
          name: 'TEU/h',
          nameTextStyle: { fontSize: 10, color: ink },
          axisLabel: { fontSize: 10, color: ink },
          splitLine: { show: false },
        },
      ],
      series: [
        {
          name: '排队时长 (min)',
          type: 'line',
          smooth: !isPixel,
          showSymbol: isPixel,
          symbol: isPixel ? 'rect' : 'circle',
          symbolSize: isPixel ? 5 : 4,
          data: hub.series.map((p) => p.queueWaitMin),
          itemStyle: { color: queueColor },
          lineStyle: { color: queueColor, width: isPixel ? 2.5 : 2 },
          areaStyle: { color: isPixel ? 'rgba(217, 56, 41, 0.22)' : 'rgba(239, 68, 68, 0.12)' },
        },
        {
          name: '吞吐 (TEU/h)',
          type: 'bar',
          yAxisIndex: 1,
          data: hub.series.map((p) => p.throughputTeuPerHr),
          itemStyle: isPixel
            ? { color: '#1A659E', borderColor: '#142238', borderWidth: 1, borderRadius: 0 }
            : { color: 'rgba(37, 99, 235, 0.35)' },
        },
      ],
    }, true)
  }
}

watch(
  [() => landStore.corridorProfile, () => landStore.hubProfile, isOpen, () => themeStore.isPixel],
  async () => {
    if (!isOpen.value) return
    await nextTick()
    renderChart()
    chart?.resize()
  },
)

function handleResize(): void {
  chart?.resize()
}

window.addEventListener('resize', handleResize)
onBeforeUnmount(() => {
  window.removeEventListener('resize', handleResize)
  chart?.dispose()
  chart = null
})

async function exportFacilityData(): Promise<void> {
  if (!authStore.isAuthenticated) {
    authStore.openModal('login')
    return
  }
  const dataset = landStore.selectedFacility?.kind === 'hub'
    ? 'LAND_HUB_METRICS'
    : 'LAND_CORRIDOR_METRICS'
  await workspaceStore.submitExport({
    portCode: portStore.activePortCode,
    dataset,
    format: 'CSV',
    start: playbackStore.start,
    end: playbackStore.end,
  })
  void router.push('/workspace')
}
</script>

<template>
  <aside v-if="isOpen" class="land-drawer panel" aria-label="陆路设施详情抽屉">
    <header class="drawer-header">
      <div class="title-block">
        <div class="kind-row">
          <TrainFront v-if="landStore.corridorProfile?.corridor.mode === 'RAIL'" :size="14" />
          <Truck v-else-if="landStore.selectedFacility?.kind === 'corridor'" :size="14" />
          <Warehouse v-else :size="14" />
          <span class="kind-tag mono">
            {{
              landStore.selectedFacility?.kind === 'corridor'
                ? landStore.corridorProfile?.corridor.mode === 'RAIL'
                  ? 'RAIL CORRIDOR'
                  : 'FREIGHT HIGHWAY'
                : landStore.hubProfile?.hub.hubType === 'INTERMODAL_YARD'
                  ? 'INTERMODAL YARD'
                  : 'PORT GATE'
            }}
          </span>
        </div>
        <h2>
          {{
            landStore.corridorProfile?.corridor.nameZh ??
            landStore.hubProfile?.hub.nameZh ??
            landStore.selectedFacility?.code
          }}
        </h2>
        <p class="sub mono">
          {{
            landStore.corridorProfile?.corridor.nameEn ??
            landStore.hubProfile?.hub.nameEn ??
            ''
          }}
        </p>
      </div>
      <button type="button" class="btn btn-icon btn-sm" aria-label="关闭陆路详情" @click="landStore.clearSelection()">
        <X :size="15" />
      </button>
    </header>

    <div v-if="landStore.loadingProfile" class="drawer-loading">
      正在读取陆路时序剖面...
    </div>

    <template v-else-if="landStore.corridorProfile">
      <div class="metric-grid">
        <div class="metric-card">
          <span class="label">当前车速</span>
          <strong class="mono">
            {{ fmt1(liveCorridor ? liveCorridor[1] : landStore.corridorProfile.summary.avgSpeedKph) }}
            <small>km/h</small>
          </strong>
        </div>
        <div class="metric-card">
          <span class="label">实时流量</span>
          <strong class="mono">
            {{ liveCorridor ? Math.round(liveCorridor[2]) : landStore.corridorProfile.summary.avgVolumeVehPerHr ?? '--' }}
            <small>{{ landStore.corridorProfile.corridor.mode === 'RAIL' ? '列/h' : 'veh/h' }}</small>
          </strong>
        </div>
        <div class="metric-card">
          <span class="label">拥堵指数</span>
          <strong
            class="mono"
            :style="{
              color: congestionColorHex(
                liveCorridor ? liveCorridor[3] : landStore.corridorProfile.summary.avgCongestionIndex ?? 0,
                landStore.corridorProfile.corridor.mode === 'RAIL',
              ),
            }"
          >
            {{ fmt1(liveCorridor ? liveCorridor[3] : landStore.corridorProfile.summary.avgCongestionIndex) }}
          </strong>
        </div>
        <div class="metric-card">
          <span class="label">运行状态</span>
          <strong>
            {{ statusLabels[(liveCorridor?.[4] ?? 'FREE') as TrafficStatus] }}
          </strong>
        </div>
      </div>

      <div class="meta-list">
        <div><span>道路编号</span><strong class="mono">{{ landStore.corridorProfile.corridor.roadRef ?? '--' }}</strong></div>
        <div><span>自由流速度</span><strong class="mono">{{ landStore.corridorProfile.corridor.freeFlowSpeedKph }} km/h</strong></div>
        <div><span>设计容量</span><strong class="mono">{{ landStore.corridorProfile.corridor.capacityVehPerHr }} /h</strong></div>
        <div><span>走廊长度</span><strong class="mono">{{ landStore.corridorProfile.corridor.lengthKm }} km</strong></div>
        <div><span>几何来源</span><strong class="mono">{{ landStore.corridorProfile.corridor.geometrySource }}</strong></div>
      </div>

      <section class="chart-section">
        <div class="chart-head">
          <Gauge :size="13" />
          <span>窗口期速度与拥堵剖面 (UTC)</span>
        </div>
        <div ref="chartEl" class="profile-chart"></div>
      </section>
    </template>

    <template v-else-if="landStore.hubProfile">
      <div class="metric-grid">
        <div class="metric-card">
          <span class="label">当前排队</span>
          <strong class="mono" :style="{ color: congestionColorHex(liveHub?.[4] ?? 0) }">
            {{ fmt1(liveHub ? liveHub[1] : landStore.hubProfile.summary.avgQueueWaitMin) }}
            <small>min</small>
          </strong>
        </div>
        <div class="metric-card">
          <span class="label">实时吞吐</span>
          <strong class="mono">
            {{ liveHub ? Math.round(liveHub[2]) : landStore.hubProfile.summary.avgThroughputTeuPerHr ?? '--' }}
            <small>TEU/h</small>
          </strong>
        </div>
        <div class="metric-card">
          <span class="label">负荷率</span>
          <strong class="mono">
            {{ fmt1(liveHub ? liveHub[3] : landStore.hubProfile.summary.avgUtilizationPct) }}
            <small>%</small>
          </strong>
        </div>
        <div class="metric-card">
          <span class="label">运行状态</span>
          <strong>
            {{ statusLabels[(liveHub?.[5] ?? 'MODERATE') as TrafficStatus] }}
          </strong>
        </div>
      </div>

      <div class="meta-list">
        <div><span>设施类型</span><strong class="mono">{{ landStore.hubProfile.hub.hubType }}</strong></div>
        <div><span>联运模式</span><strong class="mono">{{ landStore.hubProfile.hub.mode }}</strong></div>
        <div><span>额定吞吐</span><strong class="mono">{{ landStore.hubProfile.hub.capacityTeuPerHr }} TEU/h</strong></div>
        <div><span>关联码头区</span><strong class="mono">{{ landStore.hubProfile.linkedMaritime.linkedZoneCode ?? '--' }}</strong></div>
        <div><span>同期靠泊事件</span><strong class="mono">{{ landStore.hubProfile.linkedMaritime.portCallCount ?? 0 }} 次</strong></div>
        <div><span>平均靠泊时长</span><strong class="mono">{{ Math.round((landStore.hubProfile.linkedMaritime.avgBerthStayMin ?? 0) / 60 * 10) / 10 }} h</strong></div>
      </div>

      <section class="chart-section">
        <div class="chart-head">
          <Gauge :size="13" />
          <span>窗口期排队时长与吞吐曲线 (UTC)</span>
        </div>
        <div ref="chartEl" class="profile-chart"></div>
      </section>
    </template>

    <footer class="drawer-footer">
      <button type="button" class="btn btn-primary btn-sm" style="width: 100%" @click="exportFacilityData">
        <Download :size="13" />
        <span>导出当前窗口陆路指标 (CSV)</span>
      </button>
    </footer>
  </aside>
</template>

<style scoped>
.land-drawer {
  position: absolute;
  top: 12px;
  right: 12px;
  bottom: 92px;
  width: 348px;
  max-width: calc(100vw - 24px);
  z-index: 26;
  display: flex;
  flex-direction: column;
  overflow: hidden;
  padding: 14px;
  gap: 12px;
  background: rgba(255, 255, 255, 0.96);
  backdrop-filter: blur(12px);
}

.drawer-header {
  display: flex;
  justify-content: space-between;
  align-items: flex-start;
  gap: 10px;
  border-bottom: 1px solid var(--border-subtle);
  padding-bottom: 10px;
}

.kind-row {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  font-size: 11px;
  color: #0369a1;
  font-weight: 600;
}

.title-block h2 {
  margin-top: 3px;
  font-size: 15px;
  line-height: 1.3;
  color: var(--ink-primary);
}

.sub {
  margin-top: 2px;
  font-size: 11px;
  color: var(--ink-muted);
}

.drawer-loading {
  padding: 28px 0;
  text-align: center;
  font-size: 13px;
  color: var(--ink-secondary);
}

.metric-grid {
  display: grid;
  grid-template-columns: repeat(2, 1fr);
  gap: 8px;
}

.metric-card {
  border: 1px solid var(--border-subtle);
  border-radius: 8px;
  padding: 8px 10px;
  background: var(--bg-canvas, #f8fafc);
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.metric-card .label {
  font-size: 11px;
  color: var(--ink-muted);
}

.metric-card strong {
  font-size: 16px;
  color: var(--ink-primary);
}

.metric-card small {
  font-size: 11px;
  font-weight: 400;
  color: var(--ink-muted);
}

.meta-list {
  display: flex;
  flex-direction: column;
  gap: 5px;
  font-size: 12px;
  padding: 8px 10px;
  border-radius: 8px;
  background: #f8fafc;
  border: 1px solid var(--border-subtle);
}

.meta-list > div {
  display: flex;
  justify-content: space-between;
  gap: 8px;
}

.meta-list span {
  color: var(--ink-muted);
}

.chart-section {
  flex: 1;
  min-height: 180px;
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.chart-head {
  display: flex;
  align-items: center;
  gap: 5px;
  font-size: 12px;
  font-weight: 600;
  color: var(--ink-secondary);
}

.profile-chart {
  flex: 1;
  min-height: 175px;
  width: 100%;
}

.drawer-footer {
  padding-top: 8px;
  border-top: 1px solid var(--border-subtle);
}
</style>
