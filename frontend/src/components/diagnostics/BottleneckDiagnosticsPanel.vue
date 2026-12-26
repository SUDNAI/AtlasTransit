<script setup lang="ts">
import * as echarts from 'echarts'
import { AlertCircle, MapPin, Timer } from 'lucide-vue-next'
import { nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useThemeStore } from '../../stores/theme'
import type { BottleneckDiagnosticsResponse, PortCode } from '../../types/api'

const props = defineProps<{
  portCode: PortCode
  data: BottleneckDiagnosticsResponse | null
  loading: boolean
}>()

const emit = defineEmits<{
  (
    e: 'jumpReplay',
    payload: {
      portCode: PortCode
      start: string
      end: string
      focusCorridor?: string
      focusHub?: string
      mmsi?: number
    },
  ): void
}>()

const themeStore = useThemeStore()
const heatEl = ref<HTMLElement | null>(null)
let heatChart: echarts.ECharts | null = null
let resizeObs: ResizeObserver | null = null

const dayLabels = ['周一', '周二', '周三', '周四', '周五', '周六', '周日']

function renderHeatmap(): void {
  if (!heatEl.value) return
  if (!heatChart) heatChart = echarts.init(heatEl.value)
  const matrix = props.data?.weeklyHeatmap ?? []
  if (!matrix.length) {
    heatChart.clear()
    return
  }
  const isPixel = themeStore.isPixel
  const ink = isPixel ? '#142238' : '#3E5266'
  // Rearrange to [hour (0..23), dayIdx (0..6), value]
  const chartData = matrix.map(([dayIdx, hour, val]) => [hour, dayIdx, val])
  const maxVal = Math.max(45, ...matrix.map((m) => m[2]))

  heatChart.setOption({
    animationDuration: isPixel ? 100 : 240,
    backgroundColor: 'transparent',
    tooltip: {
      position: 'top',
      backgroundColor: isPixel ? '#16263D' : '#0F2334',
      textStyle: { color: '#F7F1E1', fontSize: 12 },
      formatter: (p: { data: [number, number, number] }) => {
        const [hour, dayIdx, val] = p.data
        return `${dayLabels[dayIdx]} ${String(hour).padStart(2, '0')}:00 UTC<br/>陆路均堵指数：<b>${val}</b>`
      },
    },
    grid: { top: 14, right: 20, bottom: 44, left: 48 },
    xAxis: {
      type: 'category',
      data: Array.from({ length: 24 }, (_, h) => `${String(h).padStart(2, '0')}h`),
      axisLabel: { color: ink, fontSize: 10.5, interval: 1 },
      axisLine: { lineStyle: { color: isPixel ? '#142238' : '#D6DFE6' } },
      splitArea: { show: false },
    },
    yAxis: {
      type: 'category',
      data: dayLabels,
      axisLabel: { color: ink, fontSize: 11 },
      axisLine: { lineStyle: { color: isPixel ? '#142238' : '#D6DFE6' } },
    },
    visualMap: {
      min: 0,
      max: Math.ceil(maxVal),
      calculable: false,
      orient: 'horizontal',
      left: 'center',
      bottom: 0,
      itemWidth: 12,
      itemHeight: 160,
      text: ['高负荷', '畅通'],
      textStyle: { color: ink, fontSize: 11 },
      // Calm oceanic teal -> honey amber palette (no harsh wine-red)
      inRange: {
        color: isPixel
          ? ['#EFE6CE', '#9ED4E6', '#3B8AB8', '#E8B84B', '#C47212']
          : ['#EBF5F8', '#B8DDE8', '#3E9AB8', '#E8B84B', '#C47212'],
      },
    },
    series: [
      {
        name: '拥堵热图',
        type: 'heatmap',
        data: chartData,
        itemStyle: {
          borderColor: isPixel ? '#142238' : '#FFFFFF',
          borderWidth: isPixel ? 1 : 1.5,
        },
      },
    ],
  }, true)
}

function replayRangeFromDate(isoStart: string): { start: string; end: string } {
  const s = new Date(isoStart)
  const end = new Date(Math.min(Date.now(), s.getTime() + 3 * 3600_000))
  if (Number.isNaN(s.getTime())) {
    return { start: '2024-07-01T12:00:00Z', end: '2024-07-01T15:00:00Z' }
  }
  return {
    start: s.toISOString().replace('.000Z', 'Z'),
    end: end.toISOString().replace('.000Z', 'Z'),
  }
}

onMounted(() => {
  void nextTick().then(renderHeatmap)
  resizeObs = new ResizeObserver(() => heatChart?.resize())
  if (heatEl.value) resizeObs.observe(heatEl.value)
})

watch([() => props.data, () => themeStore.isPixel], () => {
  void nextTick().then(renderHeatmap)
})

onBeforeUnmount(() => {
  resizeObs?.disconnect()
  heatChart?.dispose()
  heatChart = null
})
</script>

<template>
  <div class="bottleneck-wrap">
    <!-- Theory of Constraints Banner -->
    <section class="panel toc-banner">
      <div class="toc-text">
        <AlertCircle :size="16" class="toc-icon" />
        <p>{{ props.data?.constraintSummary.recommendation ?? '正在评估全链路约束瓶颈...' }}</p>
      </div>
      <div class="toc-meta mono">
        <span>铁运分担 {{ props.data?.constraintSummary.railModeSharePct ?? '--' }}%</span>
        <span>预期缓解 -{{ props.data?.constraintSummary.shiftReliefPct ?? '--' }}%</span>
      </div>
    </section>

    <!-- 4-Stage End-to-End Bottleneck Funnel -->
    <div class="funnel-grid">
      <article
        v-for="stage in props.data?.funnel ?? []"
        :key="stage.stageId"
        class="panel funnel-card"
        :class="{ 'is-constraint': stage.isPrimaryConstraint }"
      >
        <div class="fc-head">
          <strong>{{ stage.label }}</strong>
          <span v-if="stage.isPrimaryConstraint" class="constraint-badge">首要卡点</span>
        </div>
        <div class="fc-val mono">
          {{ stage.avgValue }} <small>{{ stage.unit }}</small>
        </div>
        <div class="fc-bar-wrap">
          <div class="fc-bar" :style="{ width: `${Math.min(100, stage.pressureScore)}%` }"></div>
        </div>
        <div class="fc-foot">
          <span>压力指数 <b class="mono">{{ stage.pressureScore }}</b></span>
          <span>{{ stage.description }}</span>
        </div>
      </article>
    </div>

    <!-- 7x24 Weekly Congestion Heatmap -->
    <section class="panel card-block">
      <header class="card-head">
        <div>
          <h2><Timer :size="15" /> 周 × 小时（7×24 UTC）规律性阻塞热图</h2>
          <p class="card-sub">识别反复出现的潮汐式高峰时段，区分「结构性规律拥堵」与「突发异常故障」</p>
        </div>
      </header>
      <div v-if="props.loading && !props.data" class="empty-box">正在聚合周小时热力矩阵...</div>
      <div v-else ref="heatEl" class="heat-chart"></div>
    </section>

    <!-- Saturated Facilities Tables -->
    <div class="tables-grid">
      <section class="panel card-block table-card">
        <header class="card-head">
          <h2>走廊饱和度排行</h2>
          <p class="card-sub">饱和小时定义：小时均堵指数 ≥ 45</p>
        </header>
        <div class="table-scroll">
          <table>
            <thead>
              <tr>
                <th>走廊</th>
                <th>方式</th>
                <th>均堵 / 峰值</th>
                <th>饱和占比</th>
                <th>定位</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="c in props.data?.corridors ?? []" :key="c.corridorCode">
                <td>
                  <strong>{{ c.nameZh }}</strong>
                  <small class="muted mono"> {{ c.roadRef ?? c.corridorCode }}</small>
                </td>
                <td>{{ c.mode === 'RAIL' ? '铁路' : '高速' }}</td>
                <td class="mono">{{ c.avgCongestionIndex }} / {{ c.peakCongestionIndex }}</td>
                <td class="mono">{{ c.saturationPct }}% ({{ c.saturatedHours }}h)</td>
                <td>
                  <button
                    type="button"
                    class="btn btn-sm"
                    @click="emit('jumpReplay', { portCode: props.portCode, start: '2024-07-01T12:00:00Z', end: '2024-07-01T15:00:00Z', focusCorridor: c.corridorCode })"
                  >
                    <MapPin :size="12" />
                    <span>定位</span>
                  </button>
                </td>
              </tr>
            </tbody>
          </table>
        </div>
      </section>

      <section class="panel card-block table-card">
        <header class="card-head">
          <h2>闸口 / 场站排队饱和度</h2>
          <p class="card-sub">饱和小时定义：负荷 ≥ 75% 或排队 ≥ 22 min</p>
        </header>
        <div class="table-scroll">
          <table>
            <thead>
              <tr>
                <th>设施</th>
                <th>均排 / 峰值</th>
                <th>负荷率</th>
                <th>饱和占比</th>
                <th>定位</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="h in props.data?.hubs ?? []" :key="h.hubCode">
                <td><strong>{{ h.nameZh }}</strong></td>
                <td class="mono">{{ h.avgQueueWaitMin }}m / {{ h.peakQueueWaitMin }}m</td>
                <td class="mono">{{ h.avgUtilizationPct }}%</td>
                <td class="mono">{{ h.saturationPct }}% ({{ h.saturatedHours }}h)</td>
                <td>
                  <button
                    type="button"
                    class="btn btn-sm"
                    @click="emit('jumpReplay', { portCode: props.portCode, start: '2024-07-01T12:00:00Z', end: '2024-07-01T15:00:00Z', focusHub: h.hubCode })"
                  >
                    <MapPin :size="12" />
                    <span>定位</span>
                  </button>
                </td>
              </tr>
            </tbody>
          </table>
        </div>
      </section>
    </div>

    <!-- Long-stay Vessel Backlog Table -->
    <section class="panel card-block table-card">
      <header class="card-head">
        <h2>超长滞留船舶 Top 10（Port Call 阻塞样本）</h2>
        <p class="card-sub">按「锚地等待 + 靠泊停留」总时长倒序，点击可跳转回放单船轨迹</p>
      </header>
      <div class="table-scroll">
        <table>
          <thead>
            <tr>
              <th>船名 / MMSI</th>
              <th>类型</th>
              <th>入港 (UTC)</th>
              <th>锚泊等待</th>
              <th>靠泊停留</th>
              <th>总滞留</th>
              <th>复盘</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="v in props.data?.longStayVessels ?? []" :key="v.id">
              <td>
                <strong>{{ v.vesselName }}</strong>
                <small class="muted mono"> {{ v.mmsi }}</small>
              </td>
              <td class="mono">{{ v.vesselCategory }}</td>
              <td class="mono">{{ v.enteredAt.slice(0, 16).replace('T', ' ') }}</td>
              <td class="mono">{{ Math.round(v.anchorageWaitMin / 60 * 10) / 10 }}h</td>
              <td class="mono">{{ Math.round(v.berthStayMin / 60 * 10) / 10 }}h</td>
              <td class="mono"><b>{{ Math.round(v.totalStayMin / 60 * 10) / 10 }}h</b></td>
              <td>
                <button
                  type="button"
                  class="btn btn-sm"
                  @click="emit('jumpReplay', { portCode: props.portCode, ...replayRangeFromDate(v.enteredAt), mmsi: v.mmsi })"
                >
                  <MapPin :size="12" />
                  <span>轨迹</span>
                </button>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
    </section>
  </div>
</template>

<style scoped>
.bottleneck-wrap {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.toc-banner {
  padding: 12px 16px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
  background: var(--status-warning-bg);
  border-color: #D98A1A;
}

.toc-text {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 13px;
  font-weight: 500;
  color: var(--ink-primary);
}

.toc-icon {
  color: #B45309;
  flex-shrink: 0;
}

.toc-meta {
  display: flex;
  gap: 12px;
  font-size: 12px;
  font-weight: 700;
  color: #92400E;
}

.funnel-grid {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 12px;
}

.funnel-card {
  padding: 12px 14px;
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.funnel-card.is-constraint {
  border-color: #D98A1A;
  background: #FFFBF0;
}

.fc-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  font-size: 13px;
}

.constraint-badge {
  padding: 2px 7px;
  border-radius: 999px;
  font-size: 10.5px;
  font-weight: 700;
  background: #FEF3C7;
  color: #92400E;
  border: 1px solid #D98A1A;
}

.fc-val {
  font-size: 21px;
  font-weight: 700;
  color: var(--ink-primary);
}

.fc-val small {
  font-size: 12px;
  font-weight: 500;
  color: var(--ink-muted);
}

.fc-bar-wrap {
  height: 7px;
  background: var(--surface-subtle);
  border-radius: 999px;
  overflow: hidden;
}

.fc-bar {
  height: 100%;
  background: linear-gradient(90deg, #1A7FA6, #D98A1A);
}

.fc-foot {
  display: flex;
  justify-content: space-between;
  font-size: 11px;
  color: var(--ink-muted);
  gap: 6px;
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
}

.card-sub {
  margin-top: 2px;
  font-size: 12px;
  color: var(--ink-muted);
}

.heat-chart {
  width: 100%;
  height: 245px;
}

.tables-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 14px;
}

.table-scroll {
  overflow-x: auto;
}

table {
  width: 100%;
  border-collapse: collapse;
  font-size: 12px;
}

th, td {
  padding: 7px 8px;
  text-align: left;
  border-bottom: 1px solid var(--border-hairline);
  white-space: nowrap;
}

th {
  font-size: 11px;
  color: var(--ink-muted);
  background: var(--surface-canvas);
}

.muted {
  color: var(--ink-muted);
  font-size: 11px;
  margin-left: 6px;
}

.empty-box {
  height: 220px;
  display: flex;
  align-items: center;
  justify-content: center;
  color: var(--ink-muted);
}

@media (max-width: 1120px) {
  .funnel-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
  .tables-grid {
    grid-template-columns: 1fr;
  }
}

@media (max-width: 640px) {
  .funnel-grid {
    grid-template-columns: 1fr;
  }
}
</style>
