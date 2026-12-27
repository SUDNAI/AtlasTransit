<script setup lang="ts">
import * as echarts from 'echarts'
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useThemeStore } from '../../stores/theme'
import type { PortCode, PortDailyMetricsResponse } from '../../types/api'
import { PORT_COLORS, PORT_LABELS } from '../../utils/format'

const props = defineProps<{
  seriesByPort: Partial<Record<PortCode, PortDailyMetricsResponse>>
  loading: boolean
}>()

const themeStore = useThemeStore()
type MetricKey = 'congestionIndex' | 'avgAnchorageWaitMin' | 'activeVessels'
const activeMetric = ref<MetricKey>('congestionIndex')

const chartEl = ref<HTMLElement | null>(null)
let chart: echarts.ECharts | null = null
let resizeObserver: ResizeObserver | null = null

const metricLabels: Record<MetricKey, { title: string; unit: string }> = {
  congestionIndex: { title: '日级拥堵指数', unit: '分' },
  avgAnchorageWaitMin: { title: '平均锚泊等泊时长', unit: 'min' },
  activeVessels: { title: '日活跃船舶数', unit: '艘' },
}

// Do not drop a date just because one port is missing from the response.
const dates = computed(() => [...new Set(Object.values(props.seriesByPort)
  .flatMap(port => port?.series.map(day => day.metricDate) ?? []))].sort())

function renderChart(): void {
  if (!chartEl.value) return
  if (!chart) {
    chart = echarts.init(chartEl.value)
  }

  const baseDates = dates.value
  const singleDay = baseDates.length === 1

  const isPixel = themeStore.isPixel
  const pixelPortColors: Record<PortCode, string> = {
    USLAX: '#1A659E',
    USNYC: '#D93829',
    USHOU: '#2E8B57',
  }
  const portCodes: PortCode[] = ['USLAX', 'USNYC', 'USHOU']
  const series = portCodes.map((code) => {
    const map = new Map(
      (props.seriesByPort[code]?.series ?? []).map((item) => [item.metricDate, item[activeMetric.value]]),
    )
    const color = isPixel ? pixelPortColors[code] : PORT_COLORS[code]
    return {
      name: `${PORT_LABELS[code].replace(/\s*\/\s*/g, '/')} (${code})`,
      type: singleDay ? 'bar' : 'line',
      barMaxWidth: 64,
      smooth: isPixel ? false : 0.18,
      showSymbol: false,
      symbol: isPixel ? 'rect' : 'circle',
      symbolSize: isPixel ? 6 : 5,
      lineStyle: { width: isPixel ? 3 : 2.2, color },
      itemStyle: { color },
      data: baseDates.map((date) => map.get(date) ?? null),
    }
  })

  const ink = isPixel ? '#142238' : '#3E5266'
  const axisLineColor = isPixel ? '#142238' : '#D6DFE6'
  const splitColor = isPixel ? '#D8CCB0' : '#EAEFF3'

  chart.setOption(
    {
      animationDuration: isPixel ? 120 : 240,
      backgroundColor: isPixel ? '#F7F1E1' : 'transparent',
      tooltip: {
        trigger: 'axis',
        backgroundColor: isPixel ? '#16263D' : '#0F2334',
        borderColor: isPixel ? '#5EC2DC' : '#25435D',
        borderWidth: isPixel ? 2 : 1,
        textStyle: { color: isPixel ? '#F7F1E1' : '#F4F7FA', fontSize: 12 },
      },
      legend: {
        type: 'scroll',
        top: 0,
        left: 0,
        itemGap: 20,
        itemWidth: 14,
        itemHeight: isPixel ? 4 : 3,
        textStyle: { color: ink, fontSize: 12, padding: [0, 0, 0, 4] },
      },
      grid: { top: 52, right: 18, bottom: 52, left: 46 },
      xAxis: {
        type: 'category',
        data: baseDates,
        axisLine: { lineStyle: { color: axisLineColor, width: isPixel ? 2 : 1 } },
        axisLabel: { color: ink, fontSize: 11 },
      },
      yAxis: {
        type: 'value',
        name: metricLabels[activeMetric.value].unit,
        nameGap: 14,
        nameTextStyle: { color: ink, fontSize: 11 },
        splitLine: { lineStyle: { color: splitColor, type: isPixel ? 'solid' : 'dashed' } },
        axisLabel: { color: ink, fontSize: 11 },
      },
      dataZoom: singleDay ? [] : [
        {
          type: 'slider',
          height: 18,
          bottom: 8,
          borderColor: axisLineColor,
          fillerColor: isPixel ? 'rgba(26, 101, 158, 0.25)' : 'rgba(11, 93, 122, 0.14)',
          handleStyle: { color: isPixel ? '#1A659E' : '#0B5D7A' },
          textStyle: { color: ink, fontSize: 10 },
        },
      ],
      series,
    },
    true,
  )
}

watch(
  [() => props.seriesByPort, activeMetric, () => themeStore.isPixel],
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
        <h2>三港每日拥堵与负荷趋势对比</h2>
        <p class="chart-sub">{{ dates.length === 1 ? '仅有一天数据，按港口对比' : '支持拖拽底部时间轴区间缩放对比波峰波谷' }}</p>
      </div>
      <div class="metric-tabs" role="tablist">
        <button
          v-for="(meta, key) in metricLabels"
          :key="key"
          type="button"
          class="metric-tab"
          :class="{ active: activeMetric === key }"
          @click="activeMetric = key"
        >
          {{ meta.title }}
        </button>
      </div>
    </div>

    <div v-if="props.loading && !props.seriesByPort.USLAX" class="skeleton-line" style="height: 290px"></div>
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
  gap: 12px;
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
