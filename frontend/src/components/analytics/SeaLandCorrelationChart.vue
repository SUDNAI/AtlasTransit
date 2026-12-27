<script setup lang="ts">
import * as echarts from 'echarts'
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useThemeStore } from '../../stores/theme'
import type { PortCode, PortSeaLandAnalyticsResponse, SeaLandOverviewResponse } from '../../types/api'
import { PORT_COLORS } from '../../utils/format'

const props = defineProps<{
  focalPort: PortCode
  overview: SeaLandOverviewResponse | null
  portData: PortSeaLandAnalyticsResponse | null
  loading: boolean
}>()

const themeStore = useThemeStore()
const chartEl = ref<HTMLElement | null>(null)
let chart: echarts.ECharts | null = null

const lagBadgeText = computed(() => {
  const lc = props.portData?.lagCorrelation
  if (props.loading) return '正在加载海陆数据'
  if (!props.portData?.series.length) return '暂无海陆数据'
  if (lc?.bestLagDays == null || lc.bestCorrelation == null) return '样本或变化不足，无法估算滞后相关'
  return `海→陆最佳滞后 +${lc.bestLagDays} 天 · Pearson r = ${lc.bestCorrelation.toFixed(3)}`
})

function render(): void {
  if (!chartEl.value) return
  if (!chart) chart = echarts.init(chartEl.value)
  const series = props.portData?.series ?? []
  if (!series.length) {
    chart.clear()
    return
  }

  const isPixel = themeStore.isPixel
  const seaColor = isPixel ? '#1A659E' : PORT_COLORS[props.focalPort]
  const landColor = isPixel ? '#D93829' : '#ef4444'
  const barColor = isPixel ? '#E89F24' : 'rgba(245, 158, 11, 0.42)'
  const inkColor = isPixel ? '#142238' : '#3E5266'
  const splitColor = isPixel ? '#D8CCB0' : '#EAEFF3'

  chart.setOption({
    animationDuration: isPixel ? 120 : 300,
    backgroundColor: isPixel ? '#F7F1E1' : 'transparent',
    grid: { top: 44, right: 54, bottom: 30, left: 48 },
    tooltip: {
      trigger: 'axis',
      backgroundColor: isPixel ? '#16263D' : undefined,
      borderColor: isPixel ? '#5EC2DC' : undefined,
      borderWidth: isPixel ? 2 : 1,
      textStyle: { color: isPixel ? '#F7F1E1' : undefined, fontSize: 12 },
    },
    legend: { top: 4, textStyle: { fontSize: 11, color: inkColor } },
    xAxis: {
      type: 'category',
      data: series.map((d) => d.metricDate.slice(5)),
      axisLine: { lineStyle: { color: isPixel ? '#142238' : '#D6DFE6', width: isPixel ? 2 : 1 } },
      axisLabel: { fontSize: 11, color: inkColor },
    },
    yAxis: [
      {
        type: 'value',
        name: '拥堵指数',
        min: 0,
        max: 100,
        nameTextStyle: { fontSize: 11, color: inkColor },
        axisLabel: { color: inkColor },
        splitLine: { lineStyle: { color: splitColor, type: isPixel ? 'solid' : 'dashed' } },
      },
      {
        type: 'value',
        name: '闸口排队(m)',
        min: 0,
        nameTextStyle: { fontSize: 11, color: inkColor },
        axisLabel: { color: inkColor },
        splitLine: { show: false },
      },
    ],
    series: [
      {
        name: '海运拥堵指数',
        type: 'line',
        smooth: !isPixel,
        showSymbol: isPixel || series.length === 1,
        symbol: isPixel ? 'rect' : 'circle',
        symbolSize: isPixel ? 5 : 4,
        data: series.map((d) => d.seaCongestionIndex),
        itemStyle: { color: seaColor },
        lineStyle: { color: seaColor, width: isPixel ? 3 : 2.5 },
      },
      {
        name: '陆路走廊拥堵指数',
        type: 'line',
        smooth: !isPixel,
        showSymbol: isPixel || series.length === 1,
        symbol: isPixel ? 'rect' : 'circle',
        symbolSize: isPixel ? 5 : 4,
        data: series.map((d) => d.landCongestionIndex),
        itemStyle: { color: landColor },
        lineStyle: { color: landColor, width: isPixel ? 2.5 : 2.2, type: 'dashed' },
      },
      {
        name: '平均闸口排队 (min)',
        type: 'bar',
        yAxisIndex: 1,
        data: series.map((d) => d.avgGateQueueMin),
        itemStyle: isPixel
          ? { color: barColor, borderRadius: 0, borderColor: '#142238', borderWidth: 1 }
          : { color: barColor, borderRadius: [3, 3, 0, 0] },
      },
    ],
  }, true)
}

function handleResize(): void {
  chart?.resize()
}

onMounted(() => {
  window.addEventListener('resize', handleResize)
  render()
})

watch(
  [() => props.portData, () => themeStore.isPixel],
  async () => {
    await nextTick()
    render()
    chart?.resize()
  },
)

onBeforeUnmount(() => {
  window.removeEventListener('resize', handleResize)
  chart?.dispose()
  chart = null
})
</script>

<template>
  <section class="panel sealand-card">
    <header class="card-head">
      <div>
        <h2>海陆拥堵双轴联动趋势（{{ props.focalPort }}）</h2>
        <p class="card-sub">对比海上停泊拥堵指数、内陆高速/铁路拥堵指数与港区闸口平均排队时长</p>
      </div>
      <span class="lag-badge mono">{{ lagBadgeText }}</span>
    </header>

    <div v-if="props.overview?.ports.length" class="overview-pills">
      <div v-for="p in props.overview.ports" :key="p.portCode" class="sl-pill">
        <div class="sl-pill-top">
          <span class="dot" :style="{ backgroundColor: PORT_COLORS[p.portCode] }"></span>
          <strong class="mono">{{ p.portCode }}</strong>
          <span class="muted">滞后 {{ p.seaLandLagHours }}h</span>
        </div>
        <div class="sl-pill-metrics mono">
          <span>海 <b>{{ p.seaCongestionIndex }}</b></span>
          <span>陆 <b>{{ p.landCongestionIndex }}</b></span>
          <span>闸口 <b>{{ p.avgGateQueueMin }}m</b></span>
          <span>铁占 <b>{{ p.railModeSharePct }}%</b></span>
        </div>
      </div>
    </div>

    <div v-if="props.loading" class="chart-empty">正在加载海陆联动数据...</div>
    <div ref="chartEl" class="sealand-chart"></div>
  </section>
</template>

<style scoped>
.sealand-card {
  padding: 16px 18px;
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.card-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
}

.card-head h2 {
  font-size: 15px;
  font-weight: 700;
  color: var(--ink-primary);
}

.card-sub {
  margin-top: 2px;
  font-size: 12px;
  color: var(--ink-secondary);
}

.lag-badge {
  font-size: 12px;
  font-weight: 600;
  color: #b45309;
  background: #fffbeb;
  border: 1px solid #fcd34d;
  border-radius: 999px;
  padding: 4px 12px;
}

.overview-pills {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 10px;
}

.sl-pill {
  border: 1px solid var(--border-subtle);
  border-radius: 8px;
  padding: 8px 10px;
  background: #f8fafc;
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.sl-pill-top {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 12px;
}

.dot {
  width: 8px;
  height: 8px;
  border-radius: 50%;
}

.muted {
  margin-left: auto;
  font-size: 11px;
  color: var(--ink-muted);
}

.sl-pill-metrics {
  display: flex;
  gap: 10px;
  flex-wrap: wrap;
  font-size: 11px;
  color: var(--ink-secondary);
}

.sl-pill-metrics b {
  color: var(--ink-primary);
}

.sealand-chart {
  height: 280px;
  width: 100%;
}

.chart-empty {
  text-align: center;
  padding: 20px 0;
  font-size: 12px;
  color: var(--ink-muted);
}

@media (max-width: 900px) {
  .overview-pills {
    grid-template-columns: 1fr;
  }
}
</style>
