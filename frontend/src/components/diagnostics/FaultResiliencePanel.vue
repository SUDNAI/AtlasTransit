<script setup lang="ts">
import * as echarts from 'echarts'
import { AlertTriangle, ArrowRight, Play, ShieldAlert } from 'lucide-vue-next'
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useDiagnosticsStore } from '../../stores/diagnostics'
import { useLandStore } from '../../stores/land'
import { useThemeStore } from '../../stores/theme'
import type {
  FaultSimulationResponse,
  IncidentDiagnosticsResponse,
  IncidentType,
  PortCode,
} from '../../types/api'

const props = defineProps<{
  portCode: PortCode
  incidents: IncidentDiagnosticsResponse | null
  simulation: FaultSimulationResponse | null
  loadingIncidents: boolean
  runningSimulation: boolean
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
    },
  ): void
}>()

const diagnosticsStore = useDiagnosticsStore()
const landStore = useLandStore()
const themeStore = useThemeStore()

const filterType = ref<'ALL' | IncidentType>('ALL')
const targetType = ref<'CORRIDOR' | 'HUB'>('CORRIDOR')
const targetCode = ref('')
const capacityDropPct = ref(60)
const durationHours = ref(6)

const impactEl = ref<HTMLElement | null>(null)
let impactChart: echarts.ECharts | null = null
let resizeObs: ResizeObserver | null = null

const severityLabel: Record<string, string> = {
  CRITICAL: '严重',
  HIGH: '高',
  MEDIUM: '中',
}

const filteredIncidents = computed(() => {
  const list = props.incidents?.incidents ?? []
  if (filterType.value === 'ALL') return list
  return list.filter((i) => i.type === filterType.value)
})

const targetOptions = computed(() => {
  const net = landStore.networkByPort[props.portCode]
  if (!net) return []
  if (targetType.value === 'CORRIDOR') {
    return net.corridors.features.map((f) => ({
      code: f.properties.corridorCode,
      label: `${f.properties.nameZh} (${f.properties.mode === 'RAIL' ? '铁路' : '高速'})`,
    }))
  }
  return net.hubs.features.map((h) => ({
    code: h.properties.hubCode,
    label: `${h.properties.nameZh} (${h.properties.hubType === 'INTERMODAL_YARD' ? '场站' : '闸口'})`,
  }))
})

async function ensureNetworkAndDefault(): Promise<void> {
  await landStore.loadNetwork(props.portCode)
  const opts = targetOptions.value
  if (!opts.some((o) => o.code === targetCode.value)) {
    targetCode.value = opts[0]?.code ?? ''
  }
}

function handleRunSimulation(): void {
  if (!targetCode.value) return
  void diagnosticsStore.runSimulation({
    targetType: targetType.value,
    targetCode: targetCode.value,
    capacityDropPct: capacityDropPct.value,
    durationHours: durationHours.value,
  })
}

function renderImpactChart(): void {
  if (!impactEl.value) return
  if (!impactChart) impactChart = echarts.init(impactEl.value)
  const sim = props.simulation
  if (!sim || !sim.corridorImpacts.length) {
    impactChart.clear()
    return
  }
  const isPixel = themeStore.isPixel
  const ink = isPixel ? '#142238' : '#3E5266'
  const items = sim.corridorImpacts
  impactChart.setOption({
    animationDuration: isPixel ? 100 : 240,
    backgroundColor: 'transparent',
    grid: { top: 36, right: 18, bottom: 52, left: 46 },
    tooltip: {
      trigger: 'axis',
      axisPointer: { type: 'shadow' },
      backgroundColor: isPixel ? '#16263D' : '#0F2334',
      textStyle: { color: '#F7F1E1', fontSize: 12 },
    },
    legend: { top: 0, textStyle: { color: ink, fontSize: 11.5 } },
    xAxis: {
      type: 'category',
      data: items.map((c) => c.nameZh.slice(0, 7)),
      axisLabel: { color: ink, fontSize: 10.5, interval: 0, rotate: 16 },
      axisLine: { lineStyle: { color: isPixel ? '#142238' : '#D6DFE6' } },
    },
    yAxis: {
      type: 'value',
      name: '拥堵指数',
      max: 100,
      nameTextStyle: { color: ink, fontSize: 11 },
      axisLabel: { color: ink, fontSize: 11 },
      splitLine: { lineStyle: { color: isPixel ? '#D8CCB0' : '#EAEFF3', type: isPixel ? 'solid' : 'dashed' } },
    },
    series: [
      {
        name: '故障前基线',
        type: 'bar',
        data: items.map((c) => c.beforeCongestion),
        itemStyle: {
          color: '#3B8AB8',
          borderRadius: isPixel ? 0 : [3, 3, 0, 0],
          borderColor: isPixel ? '#142238' : 'transparent',
          borderWidth: isPixel ? 1 : 0,
        },
      },
      {
        name: '故障外溢后',
        type: 'bar',
        itemStyle: {
          color: '#E8B84B',
          borderRadius: isPixel ? 0 : [3, 3, 0, 0],
          borderColor: isPixel ? '#142238' : 'transparent',
          borderWidth: isPixel ? 1 : 0,
        },
        data: items.map((c) => ({
          value: c.afterCongestion,
          itemStyle: {
            color: c.isTarget ? '#C45A1C' : '#E8B84B',
            borderRadius: isPixel ? 0 : [3, 3, 0, 0],
            borderColor: isPixel ? '#142238' : 'transparent',
            borderWidth: isPixel ? 1 : 0,
          },
        })),
      },
    ],
  }, true)
}

onMounted(() => {
  void ensureNetworkAndDefault()
  resizeObs = new ResizeObserver(() => impactChart?.resize())
  if (impactEl.value) resizeObs.observe(impactEl.value)
  if (props.simulation) void nextTick().then(renderImpactChart)
})

watch(() => props.portCode, () => {
  void ensureNetworkAndDefault()
})

watch(targetType, () => {
  const opts = targetOptions.value
  targetCode.value = opts[0]?.code ?? ''
})

watch([() => props.simulation, () => themeStore.isPixel], () => {
  void nextTick().then(() => {
    renderImpactChart()
    impactChart?.resize()
  })
})

onBeforeUnmount(() => {
  resizeObs?.disconnect()
  impactChart?.dispose()
  impactChart = null
})
</script>

<template>
  <div class="resilience-wrap">
    <!-- Section 1: Historical Anomaly & Suspected Fault Detection -->
    <section class="panel card-block">
      <header class="card-head row-head">
        <div>
          <h2><AlertTriangle :size="15" /> 历史异常与疑似故障检测（Z-Score 突变扫描）</h2>
          <p class="card-sub">自动归并连续异常时段，识别路阻突降、闸口退化与海上异常脉冲，一键跳回现场</p>
        </div>
        <div class="filter-pills">
          <button type="button" class="pill-btn" :class="{ active: filterType === 'ALL' }" @click="filterType = 'ALL'">
            全部 {{ props.incidents?.counts.total ?? 0 }}
          </button>
          <button type="button" class="pill-btn" :class="{ active: filterType === 'LAND_SPEED_DROP' }" @click="filterType = 'LAND_SPEED_DROP'">
            路阻突降 {{ props.incidents?.counts.LAND_SPEED_DROP ?? 0 }}
          </button>
          <button type="button" class="pill-btn" :class="{ active: filterType === 'GATE_DEGRADATION' }" @click="filterType = 'GATE_DEGRADATION'">
            闸口退化 {{ props.incidents?.counts.GATE_DEGRADATION ?? 0 }}
          </button>
          <button type="button" class="pill-btn" :class="{ active: filterType === 'MARITIME_ANOMALY' }" @click="filterType = 'MARITIME_ANOMALY'">
            海上异常 {{ props.incidents?.counts.MARITIME_ANOMALY ?? 0 }}
          </button>
        </div>
      </header>

      <div v-if="props.loadingIncidents && !props.incidents" class="empty-box">正在扫描异常突变时段...</div>
      <div v-else-if="!filteredIncidents.length" class="empty-box">当前窗口与筛选条件下未检测到显著故障异常。</div>
      <div v-else class="incident-grid">
        <article v-for="inc in filteredIncidents.slice(0, 9)" :key="inc.id" class="incident-card">
          <div class="inc-top">
            <span class="sev-badge" :class="`sev-${inc.severity.toLowerCase()}`">{{ severityLabel[inc.severity] }} · {{ inc.typeLabel }}</span>
            <span class="mono conf-pill">置信 {{ inc.confidencePct }}%</span>
          </div>
          <h3>{{ inc.facilityName }}</h3>
          <p class="inc-time mono">{{ inc.startTime.slice(0, 16).replace('T', ' ') }} UTC · 持续 {{ inc.durationHours }}h</p>
          <p class="inc-metric mono">{{ inc.metricLabel }}</p>
          <p class="inc-clue">{{ inc.clue }}</p>
          <button
            type="button"
            class="btn btn-sm inc-btn"
            @click="
              emit('jumpReplay', {
                portCode: props.portCode,
                start: inc.replayStart,
                end: inc.replayEnd,
                focusCorridor: inc.facilityKind === 'CORRIDOR' ? inc.facilityCode : undefined,
                focusHub: inc.facilityKind === 'HUB' ? inc.facilityCode : undefined,
              })
            "
          >
            <span>复盘事发回放</span>
            <ArrowRight :size="13" />
          </button>
        </article>
      </div>
    </section>

    <!-- Section 2: Node Failure & Resilience What-If Sandbox -->
    <section class="panel card-block">
      <header class="card-head">
        <h2><ShieldAlert :size="15" /> 节点失效与韧性推演沙盘（What-If · BPR 拥堵外溢模型）</h2>
        <p class="card-sub">假设某条高速/铁路走廊或码头闸口受损降容，推演替代路径分流、新增闸口排队与潜在锚泊积压</p>
      </header>

      <div class="sim-controls">
        <label class="sim-field">
          <span>失效节点类型</span>
          <select v-model="targetType" class="field-input">
            <option value="CORRIDOR">疏运走廊（高速/铁路）</option>
            <option value="HUB">枢纽节点（闸口/场站）</option>
          </select>
        </label>

        <label class="sim-field sim-field-wide">
          <span>目标设施</span>
          <select v-model="targetCode" class="field-input">
            <option v-for="o in targetOptions" :key="o.code" :value="o.code">{{ o.label }}</option>
          </select>
        </label>

        <div class="sim-field">
          <span>通行能力损失 <b class="mono">{{ capacityDropPct }}%</b></span>
          <div class="slider-row">
            <input v-model.number="capacityDropPct" type="range" min="10" max="100" step="10" />
            <button type="button" class="mini-preset" @click="capacityDropPct = 50">50%</button>
            <button type="button" class="mini-preset" @click="capacityDropPct = 100">中断</button>
          </div>
        </div>

        <label class="sim-field">
          <span>持续时长</span>
          <select v-model.number="durationHours" class="field-input mono">
            <option :value="2">2 小时</option>
            <option :value="6">6 小时</option>
            <option :value="12">12 小时</option>
            <option :value="24">24 小时</option>
          </select>
        </label>

        <button
          type="button"
          class="btn btn-primary run-btn"
          :disabled="props.runningSimulation || !targetCode"
          @click="handleRunSimulation"
        >
          <Play :size="14" />
          <span>{{ props.runningSimulation ? '推演中...' : '运行故障推演' }}</span>
        </button>
      </div>

      <template v-if="props.simulation">
        <div class="sim-kpis">
          <div class="sim-kpi">
            <span>港区韧性评分</span>
            <strong class="mono">{{ props.simulation.resilienceScore }}<small>/100</small></strong>
          </div>
          <div class="sim-kpi">
            <span>新增闸口排队</span>
            <strong class="mono">+{{ props.simulation.addedGateQueueMin }}<small> min</small></strong>
          </div>
          <div class="sim-kpi">
            <span>外溢待泊船舶</span>
            <strong class="mono">+{{ props.simulation.addedAnchorageVessels }}<small> 艘</small></strong>
          </div>
          <div class="sim-kpi">
            <span>预计恢复窗口</span>
            <strong class="mono">{{ props.simulation.estimatedRecoveryHours }}<small> h</small></strong>
          </div>
        </div>

        <div class="sim-result-grid">
          <div ref="impactEl" class="impact-chart"></div>
          <div class="rec-panel">
            <h3>应急调度建议（{{ props.simulation.targetName }} 降容 {{ props.simulation.capacityDropPct }}%）</h3>
            <ul>
              <li v-for="(rec, idx) in props.simulation.recommendations" :key="idx">{{ rec }}</li>
            </ul>
            <button
              type="button"
              class="btn btn-sm"
              @click="
                emit('jumpReplay', {
                  portCode: props.portCode,
                  start: '2024-07-01T12:00:00Z',
                  end: '2024-07-01T15:00:00Z',
                  focusCorridor: props.simulation.focusCorridorCode ?? undefined,
                  focusHub: props.simulation.focusHubCode ?? undefined,
                })
              "
            >
              <span>查看受冲击设施回放</span>
              <ArrowRight :size="13" />
            </button>
          </div>
        </div>
      </template>
      <p v-else class="sim-hint">选择目标设施与降容比例后点击「运行故障推演」，即可生成 BPR 外溢对比图与恢复建议。</p>
    </section>
  </div>
</template>

<style scoped>
.resilience-wrap {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.card-block {
  padding: 16px 18px;
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.row-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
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

.filter-pills {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}

.pill-btn {
  height: 27px;
  padding: 0 10px;
  border-radius: 999px;
  border: 1px solid var(--border-strong);
  background: var(--surface-panel);
  color: var(--ink-secondary);
  font-size: 11.5px;
  cursor: pointer;
}

.pill-btn.active {
  background: var(--accent-primary);
  border-color: var(--accent-primary);
  color: #FFFFFF;
  font-weight: 600;
}

.incident-grid {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 10px;
}

.incident-card {
  padding: 12px;
  border: 1px solid var(--border-hairline);
  border-radius: var(--radius-md);
  background: var(--surface-canvas);
  display: flex;
  flex-direction: column;
  gap: 5px;
}

.inc-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 6px;
}

.sev-badge {
  padding: 2px 7px;
  border-radius: 999px;
  font-size: 10.5px;
  font-weight: 700;
}

.sev-critical {
  background: #FDECEC;
  color: #B42318;
  border: 1px solid #F0BABA;
}

.sev-high {
  background: #FDF3E3;
  color: #9A5B06;
  border: 1px solid #E8B84B;
}

.sev-medium {
  background: #E6F2F6;
  color: #0B5D7A;
  border: 1px solid #7EBBD1;
}

.conf-pill {
  font-size: 10.5px;
  color: var(--ink-muted);
}

.incident-card h3 {
  font-size: 13.5px;
  font-weight: 700;
  color: var(--ink-primary);
}

.inc-time,
.inc-metric {
  font-size: 11px;
  color: var(--ink-secondary);
}

.inc-clue {
  font-size: 12px;
  color: var(--ink-secondary);
  line-height: 1.4;
  flex: 1;
}

.inc-btn {
  align-self: flex-start;
  margin-top: 2px;
}

.sim-controls {
  display: grid;
  grid-template-columns: 168px minmax(200px, 1.3fr) minmax(240px, 260px) 112px auto;
  gap: 12px;
  align-items: end;
  padding: 12px;
  border: 1px solid var(--border-hairline);
  border-radius: var(--radius-md);
  background: var(--surface-canvas);
}

.sim-field {
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 4px;
  font-size: 11.5px;
  color: var(--ink-secondary);
}

.slider-row {
  display: flex;
  align-items: center;
  gap: 6px;
  min-width: 0;
  height: 34px;
}

.slider-row input[type='range'] {
  flex: 1;
  min-width: 80px;
}

.mini-preset {
  height: 24px;
  padding: 0 7px;
  border: 1px solid var(--border-strong);
  border-radius: var(--radius-sm);
  background: var(--surface-panel);
  font-size: 11px;
  white-space: nowrap;
  flex-shrink: 0;
  cursor: pointer;
}

.run-btn {
  height: 34px;
  white-space: nowrap;
}

.sim-kpis {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 10px;
}

.sim-kpi {
  padding: 10px 12px;
  border: 1px solid var(--border-hairline);
  border-radius: var(--radius-md);
  background: var(--surface-canvas);
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.sim-kpi span {
  font-size: 11.5px;
  color: var(--ink-muted);
}

.sim-kpi strong {
  font-size: 20px;
  color: var(--ink-primary);
}

.sim-kpi small {
  font-size: 12px;
  font-weight: 400;
  color: var(--ink-muted);
}

.sim-result-grid {
  display: grid;
  grid-template-columns: minmax(0, 1.35fr) minmax(0, 1fr);
  gap: 14px;
  align-items: start;
}

.impact-chart {
  width: 100%;
  height: 255px;
}

.rec-panel {
  padding: 12px 14px;
  border: 1px solid var(--border-hairline);
  border-radius: var(--radius-md);
  background: var(--surface-canvas);
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.rec-panel h3 {
  font-size: 13px;
  font-weight: 700;
}

.rec-panel ul {
  margin: 0;
  padding-left: 18px;
  display: flex;
  flex-direction: column;
  gap: 6px;
  font-size: 12.5px;
  color: var(--ink-secondary);
}

.sim-hint,
.empty-box {
  padding: 20px 0;
  text-align: center;
  font-size: 12.5px;
  color: var(--ink-muted);
}

@media (max-width: 1140px) {
  .incident-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
  .sim-controls {
    grid-template-columns: 1fr 1fr;
  }
  .sim-result-grid {
    grid-template-columns: 1fr;
  }
}

@media (max-width: 680px) {
  .incident-grid,
  .sim-controls,
  .sim-kpis {
    grid-template-columns: 1fr;
  }
}
</style>
