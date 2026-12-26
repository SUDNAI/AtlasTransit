<script setup lang="ts">
import * as echarts from 'echarts'
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useThemeStore } from '../../stores/theme'
import type { PortCode, PortDailyMetricsResponse, VesselCategory } from '../../types/api'
import { PORT_LABELS, VESSEL_CATEGORY_META } from '../../utils/format'

const props = defineProps<{
  focalPort: PortCode
  seriesData?: PortDailyMetricsResponse
  loading: boolean
}>()

const themeStore = useThemeStore()
const viewMode = ref<'berthQueue' | 'fleetMix'>('berthQueue')
const chartEl = ref<HTMLElement | null>(null)
let chart: echarts.ECharts | null = null
let resizeObserver: ResizeObserver | null = null

const seriesList = computed(() => props.seriesData?.series ?? [])

function renderChart(): void {
  if (!chartEl.value) return
  if (!chart) {
    chart = echarts.init(chartEl.value)
  }

  const isPixel = themeStore.isPixel
  const ink = isPixel ? '#142238' : '#3E5266'
  const axisLineColor = isPixel ? '#142238' : '#D6DFE6'
  const splitColor = isPixel ? '#D8CCB0' : '#EAEFF3'
  const list = seriesList.value
  if (viewMode.value === 'berthQueue') {
    const dates = list.map((d) => d.metricDate.slice(5))
    chart.setOption(
      {
        animationDuration: isPixel ? 120 : 220,
        backgroundColor: isPixel ? '#F7F1E1' : 'transparent',
        tooltip: {
          trigger: 'axis',
          backgroundColor: isPixel ? '#16263D' : '#0F2334',
          borderColor: isPixel ? '#5EC2DC' : '#25435D',
          borderWidth: isPixel ? 2 : 1,
          textStyle: { color: isPixel ? '#F7F1E1' : '#F4F7FA', fontSize: 12 },
        },
        legend: {
          top: 0,
          left: 0,
          textStyle: { color: ink, fontSize: 12 },
        },
        grid: { top: 34, right: 12, bottom: 28, left: 40 },
        xAxis: {
          type: 'category',
          data: dates,
          axisLine: { lineStyle: { color: axisLineColor, width: isPixel ? 2 : 1 } },
          axisLabel: { color: ink, fontSize: 11 },
        },
        yAxis: {
          type: 'value',
          splitLine: { lineStyle: { color: splitColor, type: isPixel ? 'solid' : 'dashed' } },
          axisLabel: { color: ink, fontSize: 11 },
        },
        series: [
          {
            name: '靠泊作业船舶',
            type: 'bar',
            stack: 'vessels',
            itemStyle: isPixel
              ? { color: '#1A659E', borderColor: '#142238', borderWidth: 1, borderRadius: 0 }
              : { color: '#0B5D7A' },
            data: list.map((d) => d.berthedVessels),
          },
          {
            name: '锚地待泊船舶',
            type: 'bar',
            stack: 'vessels',
            itemStyle: isPixel
              ? { color: '#E89F24', borderColor: '#142238', borderWidth: 1, borderRadius: 0 }
              : { color: '#C45A1C' },
            data: list.map((d) => d.anchoredVessels),
          },
        ],
      },
      true,
    )
    return
  }

  // Fleet Mix Donut
  const totals: Partial<Record<VesselCategory, number>> = {}
  for (const d of list) {
    for (const [k, v] of Object.entries(d.typeBreakdown)) {
      const cat = k as VesselCategory
      totals[cat] = (totals[cat] ?? 0) + (v ?? 0)
    }
  }
  const pieData = Object.entries(totals)
    .filter(([, v]) => (v ?? 0) > 0)
    .map(([k, v]) => {
      const cat = k as VesselCategory
      return {
        name: VESSEL_CATEGORY_META[cat].label.split(' ')[0],
        value: v ?? 0,
        itemStyle: isPixel
          ? { color: VESSEL_CATEGORY_META[cat].color, borderColor: '#142238', borderWidth: 2 }
          : { color: VESSEL_CATEGORY_META[cat].color },
      }
    })
    .sort((a, b) => b.value - a.value)

  chart.setOption(
    {
      animationDuration: isPixel ? 120 : 220,
      backgroundColor: isPixel ? '#F7F1E1' : 'transparent',
      tooltip: {
        trigger: 'item',
        backgroundColor: isPixel ? '#16263D' : '#0F2334',
        borderColor: isPixel ? '#5EC2DC' : '#25435D',
        borderWidth: isPixel ? 2 : 1,
        textStyle: { color: isPixel ? '#F7F1E1' : '#F4F7FA', fontSize: 12 },
        formatter: '{b}: {c} 艘次 ({d}%)',
      },
      legend: {
        bottom: 0,
        textStyle: { color: ink, fontSize: 11.5 },
      },
      series: [
        {
          type: 'pie',
          radius: ['46%', '72%'],
          center: ['50%', '44%'],
          label: { color: ink, fontSize: 11.5 },
          data: pieData,
        },
      ],
    },
    true,
  )
}

watch(
  [() => props.seriesData, () => props.focalPort, viewMode, () => themeStore.isPixel],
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
    resizeObserver = new ResizeObserver(() => chart?.resize())
    resizeObserver.observe(chartEl.value)
  }
})

onBeforeUnmount(() => {
  resizeObserver?.disconnect()
  chart?.dispose()
  chart = null
})
</script>

<template>
  <section class="panel chart-panel">
    <div class="chart-head">
      <div>
        <h2>{{ PORT_LABELS[props.focalPort] }} · 泊位与船型结构</h2>
        <p class="chart-sub">聚焦单港的每日锚泊排队压力与船型构成</p>
      </div>
      <div class="metric-tabs" role="tablist">
        <button
          type="button"
          class="metric-tab"
          :class="{ active: viewMode === 'berthQueue' }"
          @click="viewMode = 'berthQueue'"
        >
          锚泊 vs 靠泊
        </button>
        <button
          type="button"
          class="metric-tab"
          :class="{ active: viewMode === 'fleetMix' }"
          @click="viewMode = 'fleetMix'"
        >
          船型占比
        </button>
      </div>
    </div>

    <div v-if="props.loading && !seriesList.length" class="skeleton-line" style="height: 290px"></div>
    <div v-else ref="chartEl" class="chart-canvas"></div>
  </section>
</template>

<style scoped>
.chart-panel {
  padding: 16px;
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.chart-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  flex-wrap: wrap;
}

.chart-head h2 {
  font-size: 15px;
  font-weight: 600;
  color: var(--ink-primary);
}

.chart-sub {
  font-size: 12px;
  color: var(--ink-muted);
  margin-top: 2px;
}

.metric-tabs {
  display: inline-flex;
  border: 1px solid var(--border-strong);
  border-radius: var(--radius-sm);
  overflow: hidden;
}

.metric-tab {
  height: 28px;
  padding: 0 10px;
  border: none;
  border-right: 1px solid var(--border-hairline);
  background: var(--surface-panel);
  color: var(--ink-secondary);
  font-size: 12px;
}

.metric-tab:last-child {
  border-right: none;
}

.metric-tab.active {
  background: var(--accent-primary);
  color: #FFFFFF;
}

.chart-canvas {
  width: 100%;
  height: 290px;
}
</style>
