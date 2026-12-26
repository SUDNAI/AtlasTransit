<script setup lang="ts">
import * as echarts from 'echarts'
import { ArrowRight, GitBranch, Sparkles } from 'lucide-vue-next'
import { nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useThemeStore } from '../../stores/theme'
import type { CausalDiagnosticsResponse, PortCode } from '../../types/api'

const props = defineProps<{
  portCode: PortCode
  data: CausalDiagnosticsResponse | null
  loading: boolean
}>()

const emit = defineEmits<{
  (e: 'jumpReplay', payload: { portCode: PortCode; start: string; end: string }): void
}>()

const themeStore = useThemeStore()
const dagEl = ref<HTMLElement | null>(null)
const barEl = ref<HTMLElement | null>(null)
let dagChart: echarts.ECharts | null = null
let barChart: echarts.ECharts | null = null
let resizeObs: ResizeObserver | null = null

const strengthLabel: Record<string, string> = {
  STRONG: '强传导',
  MODERATE: '中传导',
  WEAK: '弱传导',
}

function renderDag(): void {
  if (!dagEl.value) return
  if (!dagChart) dagChart = echarts.init(dagEl.value)
  const d = props.data
  if (!d || !d.nodes.length) {
    dagChart.clear()
    return
  }
  const isPixel = themeStore.isPixel
  const ink = isPixel ? '#142238' : '#102130'
  const muted = isPixel ? '#2F435E' : '#5C7083'
  const nodeColors = ['#0B5D7A', '#1A7FA6', '#2E8B57', '#D98A1A', '#C45A1C']

  const nodes = d.nodes.map((n, idx) => ({
    name: n.id,
    x: idx * 240,
    y: 120,
    symbol: isPixel ? 'rect' : 'roundRect',
    symbolSize: [138, 72],
    itemStyle: {
      color: isPixel ? '#EFE6CE' : '#FFFFFF',
      borderColor: nodeColors[idx % nodeColors.length],
      borderWidth: isPixel ? 3 : 2,
      shadowBlur: isPixel ? 0 : 8,
      shadowColor: 'rgba(15, 35, 52, 0.08)',
    },
    label: {
      show: true,
      formatter: `{title|${n.label}}\n{val|${n.avgValue} ${n.unit}}\n{sub|${n.metricLabel}}`,
      rich: {
        title: { fontSize: 12.5, fontWeight: 700, color: ink, lineHeight: 20 },
        val: { fontSize: 13.5, fontWeight: 700, color: nodeColors[idx % nodeColors.length], lineHeight: 20 },
        sub: { fontSize: 10.5, color: muted, lineHeight: 15 },
      },
    },
  }))

  const links = d.edges.map((e) => {
    const color =
      e.strength === 'STRONG' ? '#0B5D7A' : e.strength === 'MODERATE' ? '#D98A1A' : '#8FA3B5'
    return {
      source: e.from,
      target: e.to,
      lineStyle: {
        color,
        width: e.strength === 'STRONG' ? 3.5 : e.strength === 'MODERATE' ? 2.5 : 1.8,
        type: e.strength === 'WEAK' ? 'dashed' : 'solid',
        curveness: 0,
      },
      label: {
        show: true,
        position: 'middle',
        formatter: `+${e.bestLagDays}d · r=${e.correlation}\nΔR²=${e.grangerLiftR2}`,
        fontSize: 10,
        color: ink,
        backgroundColor: isPixel ? '#F7F1E1' : '#FFFFFF',
        borderColor: isPixel ? '#142238' : '#D6DFE6',
        borderWidth: 1,
        borderRadius: isPixel ? 0 : 4,
        padding: [2, 5],
      },
    }
  })

  dagChart.setOption({
    animationDuration: isPixel ? 120 : 280,
    backgroundColor: 'transparent',
    tooltip: {
      backgroundColor: isPixel ? '#16263D' : '#0F2334',
      borderColor: isPixel ? '#5EC2DC' : '#25435D',
      textStyle: { color: '#F7F1E1', fontSize: 12 },
      formatter: (p: { dataType: string; data: Record<string, unknown> }) => {
        if (p.dataType === 'edge') {
          const edge = d.edges.find((e) => e.from === p.data.source && e.to === p.data.target)
          if (!edge) return ''
          return `<b>${edge.fromLabel} → ${edge.toLabel}</b><br/>最佳滞后：+${edge.bestLagDays} 天<br/>相关系数 r：${edge.correlation}<br/>Granger ΔR²：${edge.grangerLiftR2}（F=${edge.fStat}）<br/>传导强度：${strengthLabel[edge.strength]}`
        }
        return ''
      },
    },
    series: [
      {
        type: 'graph',
        layout: 'none',
        roam: false,
        left: 84,
        right: 84,
        top: 52,
        bottom: 44,
        edgeSymbol: ['none', 'arrow'],
        edgeSymbolSize: [4, 11],
        data: nodes,
        links,
      },
    ],
  }, true)
}

function renderBar(): void {
  if (!barEl.value) return
  if (!barChart) barChart = echarts.init(barEl.value)
  const list = [...(props.data?.attribution ?? [])].reverse()
  if (!list.length) {
    barChart.clear()
    return
  }
  const isPixel = themeStore.isPixel
  const ink = isPixel ? '#142238' : '#3E5266'
  const palette = ['#4A82B5', '#1A7FA6', '#D98A1A', '#0B5D7A']

  barChart.setOption({
    animationDuration: isPixel ? 120 : 260,
    backgroundColor: 'transparent',
    grid: { top: 16, right: 56, bottom: 26, left: 108 },
    tooltip: {
      trigger: 'axis',
      axisPointer: { type: 'shadow' },
      backgroundColor: isPixel ? '#16263D' : '#0F2334',
      textStyle: { color: '#F7F1E1', fontSize: 12 },
      formatter: (params: Array<{ name: string; value: number }>) => {
        const p = params[0]
        const item = list.find((a) => a.label === p?.name)
        return `<b>${p?.name}</b>（${item?.domain ?? ''}）<br/>归因贡献：${p?.value}%<br/>${item?.description ?? ''}`
      },
    },
    xAxis: {
      type: 'value',
      max: 100,
      axisLabel: { color: ink, fontSize: 11, formatter: '{value}%' },
      splitLine: { lineStyle: { color: isPixel ? '#D8CCB0' : '#EAEFF3', type: isPixel ? 'solid' : 'dashed' } },
    },
    yAxis: {
      type: 'category',
      data: list.map((a) => a.label),
      axisLine: { lineStyle: { color: isPixel ? '#142238' : '#D6DFE6', width: isPixel ? 2 : 1 } },
      axisLabel: { color: ink, fontSize: 12 },
    },
    series: [
      {
        type: 'bar',
        barWidth: 20,
        data: list.map((a, idx) => ({
          value: a.contributionPct,
          itemStyle: {
            color: palette[idx % palette.length],
            borderRadius: isPixel ? 0 : [0, 4, 4, 0],
            borderColor: isPixel ? '#142238' : 'transparent',
            borderWidth: isPixel ? 1.5 : 0,
          },
        })),
        label: {
          show: true,
          position: 'right',
          formatter: '{c}%',
          color: ink,
          fontSize: 12,
          fontWeight: 700,
        },
      },
    ],
  }, true)
}

async function renderAll(): Promise<void> {
  await nextTick()
  renderDag()
  renderBar()
}

onMounted(() => {
  void renderAll()
  resizeObs = new ResizeObserver(() => {
    dagChart?.resize()
    barChart?.resize()
  })
  if (dagEl.value) resizeObs.observe(dagEl.value)
  if (barEl.value) resizeObs.observe(barEl.value)
})

watch([() => props.data, () => themeStore.isPixel], () => {
  void renderAll()
})

onBeforeUnmount(() => {
  resizeObs?.disconnect()
  dagChart?.dispose()
  barChart?.dispose()
  dagChart = null
  barChart = null
})
</script>

<template>
  <div class="causal-wrap">
    <!-- Headline & Key Causal KPIs -->
    <section class="panel diag-banner">
      <div class="banner-main">
        <Sparkles :size="16" class="banner-icon" />
        <p>{{ props.data?.summary.headline ?? '正在计算海陆 Granger 滞后因果检验...' }}</p>
      </div>
      <span v-if="props.data?.summary.reverseSignificant" class="pill-warn">检测到陆→海反向反馈</span>
      <span v-else class="pill-info">主导方向：海 → 陆</span>
    </section>

    <div class="kpi-strip">
      <article class="panel kpi-card">
        <span class="kpi-label">首要归因环节</span>
        <strong class="kpi-value">{{ props.data?.summary.primaryDriverPct ?? '--' }}%</strong>
        <span class="kpi-sub">{{ props.data?.summary.primaryDriverLabel ?? '计算中' }}</span>
      </article>
      <article class="panel kpi-card">
        <span class="kpi-label">海→陆最佳滞后</span>
        <strong class="kpi-value">+{{ props.data?.summary.seaToLand?.bestLagDays ?? '--' }} 天</strong>
        <span class="kpi-sub mono">r = {{ props.data?.summary.seaToLand?.correlation ?? '--' }}</span>
      </article>
      <article class="panel kpi-card">
        <span class="kpi-label">Granger 预测增益</span>
        <strong class="kpi-value">ΔR² {{ props.data?.summary.seaToLand?.grangerLiftR2 ?? '--' }}</strong>
        <span class="kpi-sub mono">F = {{ props.data?.summary.seaToLand?.fStat ?? '--' }} · {{ strengthLabel[props.data?.summary.seaToLand?.strength ?? 'WEAK'] }}</span>
      </article>
      <article class="panel kpi-card">
        <span class="kpi-label">统计样本覆盖</span>
        <strong class="kpi-value">{{ props.data?.sampleDays ?? 0 }} 天</strong>
        <span class="kpi-sub mono">{{ props.data?.startDate ?? '' }} ~ {{ props.data?.endDate ?? '' }}</span>
      </article>
    </div>

    <!-- Causal DAG & Attribution Chart -->
    <section class="panel card-block">
      <header class="card-head">
        <div>
          <h2><GitBranch :size="15" /> 海→泊→闸→廊 因果传导链（Granger 滞后检验）</h2>
          <p class="card-sub">节点展示窗口均值，箭头标注最优滞后天数、Pearson 相关系数与自回归增益 ΔR²</p>
        </div>
      </header>
      <div v-if="props.loading && !props.data" class="empty-box">正在运行滞后因果检验...</div>
      <div v-else ref="dagEl" class="dag-chart"></div>
    </section>

    <div class="two-col">
      <section class="panel card-block">
        <header class="card-head">
          <div>
            <h2>四环节拥堵归因占比分解</h2>
            <p class="card-sub">基于各阶段滞后相关与 Granger 预测增益归一化分解（总和 100%）</p>
          </div>
        </header>
        <div ref="barEl" class="bar-chart"></div>
      </section>

      <section class="panel card-block">
        <header class="card-head">
          <div>
            <h2>典型传导峰值日回溯</h2>
            <p class="card-sub">点击任意峰值日一键跳转海陆回放地图，复盘当天 12:00–15:00 UTC 现场</p>
          </div>
        </header>
        <div class="episode-list">
          <div v-for="ep in props.data?.peakEpisodes ?? []" :key="ep.date" class="episode-card">
            <div class="ep-top">
              <strong class="mono">{{ ep.date }}</strong>
              <span class="ep-metrics mono">海 {{ ep.seaCongestionIndex }} · 陆 {{ ep.landCongestionIndex }} · 闸 {{ ep.avgGateQueueMin }}m</span>
            </div>
            <p class="ep-reason">{{ ep.reason }}</p>
            <button
              type="button"
              class="btn btn-sm ep-btn"
              @click="emit('jumpReplay', { portCode: props.portCode, start: ep.replayStart, end: ep.replayEnd })"
            >
              <span>复盘此时段</span>
              <ArrowRight :size="13" />
            </button>
          </div>
        </div>
      </section>
    </div>
  </div>
</template>

<style scoped>
.causal-wrap {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.diag-banner {
  padding: 12px 16px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
  background: var(--accent-primary-soft);
  border-color: var(--accent-primary);
}

.banner-main {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 13.5px;
  font-weight: 500;
  color: var(--ink-primary);
}

.banner-icon {
  color: var(--accent-primary);
  flex-shrink: 0;
}

.pill-info,
.pill-warn {
  padding: 3px 10px;
  border-radius: 999px;
  font-size: 11.5px;
  font-weight: 600;
  white-space: nowrap;
}

.pill-info {
  background: #FFFFFF;
  color: var(--accent-primary);
  border: 1px solid var(--accent-primary);
}

.pill-warn {
  background: var(--status-warning-bg);
  color: var(--status-warning);
  border: 1px solid #D98A1A;
}

.kpi-strip {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 12px;
}

.kpi-card {
  padding: 12px 14px;
  display: flex;
  flex-direction: column;
  gap: 3px;
}

.kpi-label {
  font-size: 11.5px;
  color: var(--ink-muted);
}

.kpi-value {
  font-size: 20px;
  font-weight: 700;
  color: var(--ink-primary);
}

.kpi-sub {
  font-size: 11.5px;
  color: var(--ink-secondary);
}

.card-block {
  padding: 16px 18px;
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.card-head h2 {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 15px;
  font-weight: 700;
  color: var(--ink-primary);
}

.card-sub {
  margin-top: 2px;
  font-size: 12px;
  color: var(--ink-muted);
}

.dag-chart {
  width: 100%;
  height: 240px;
}

.bar-chart {
  width: 100%;
  height: 220px;
}

.two-col {
  display: grid;
  grid-template-columns: minmax(0, 1fr) minmax(0, 1.1fr);
  gap: 14px;
}

.episode-list {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 10px;
}

.episode-card {
  padding: 10px 12px;
  border: 1px solid var(--border-hairline);
  border-radius: var(--radius-md);
  background: var(--surface-canvas);
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.ep-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 6px;
  flex-wrap: wrap;
}

.ep-top strong {
  font-size: 12.5px;
  color: var(--ink-primary);
}

.ep-metrics {
  font-size: 11px;
  color: var(--ink-secondary);
}

.ep-reason {
  font-size: 12px;
  color: var(--ink-secondary);
  line-height: 1.4;
  flex: 1;
}

.ep-btn {
  align-self: flex-start;
}

.empty-box {
  height: 200px;
  display: flex;
  align-items: center;
  justify-content: center;
  color: var(--ink-muted);
  font-size: 13px;
}

@media (max-width: 1080px) {
  .kpi-strip {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
  .two-col {
    grid-template-columns: 1fr;
  }
}

@media (max-width: 640px) {
  .episode-list {
    grid-template-columns: 1fr;
  }
}
</style>
