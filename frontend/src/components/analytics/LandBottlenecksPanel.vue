<script setup lang="ts">
import { Download, RefreshCw, TrainFront, Truck, Warehouse } from 'lucide-vue-next'
import { computed } from 'vue'
import { useRouter } from 'vue-router'
import { useAuthStore } from '../../stores/auth'
import { useWorkspaceStore } from '../../stores/workspace'
import { congestionColorHex } from '../../composables/useLandPlaybackLayer'
import type { PortCode, PortSeaLandAnalyticsResponse, TrafficStatus } from '../../types/api'

const props = defineProps<{
  focalPort: PortCode
  startDate: string
  endDate: string
  portData: PortSeaLandAnalyticsResponse | null
}>()

const authStore = useAuthStore()
const workspaceStore = useWorkspaceStore()
const router = useRouter()

const statusLabel: Record<TrafficStatus, string> = {
  FREE: '畅通',
  MODERATE: '缓行',
  CONGESTED: '拥堵',
  SEVERE: '严重',
}

const roadPct = computed(() => props.portData?.modeSplit.roadSharePct ?? 72)
const railPct = computed(() => props.portData?.modeSplit.railSharePct ?? 28)

async function triggerExport(): Promise<void> {
  if (!authStore.isAuthenticated) {
    authStore.openModal('login')
    return
  }
  await workspaceStore.submitExport({
    portCode: props.focalPort,
    dataset: 'LAND_CORRIDOR_METRICS',
    format: 'CSV',
    start: `${props.startDate}T00:00:00Z`,
    end: `${props.endDate}T23:59:59Z`,
  })
  void router.push('/workspace')
}

async function triggerLandRecompute(): Promise<void> {
  if (!authStore.isAuthenticated) {
    authStore.openModal('login')
    return
  }
  await workspaceStore.submitLandRecompute({
    portCode: props.focalPort,
    startDate: props.startDate,
    endDate: props.endDate,
  })
  void router.push('/workspace')
}
</script>

<template>
  <section class="panel bottlenecks-panel">
    <header class="panel-head">
      <div>
        <h2>陆路瓶颈走廊与集疏运铁公结构（{{ props.focalPort }}）</h2>
        <p class="sub">按窗口期平均拥堵指数与闸口排队时长排序，辅助定位疏运卡点</p>
      </div>
      <div class="actions">
        <button type="button" class="btn btn-sm" @click="triggerExport">
          <Download :size="13" />
          <span>导出陆路指标</span>
        </button>
        <button type="button" class="btn btn-sm" @click="triggerLandRecompute">
          <RefreshCw :size="13" />
          <span>重算陆路聚合</span>
        </button>
      </div>
    </header>

    <div class="mode-split">
      <div class="split-labels">
        <span><Truck :size="13" /> 公路集卡分担 <b class="mono">{{ roadPct }}%</b></span>
        <span><TrainFront :size="13" /> 铁路专廊分担 <b class="mono">{{ railPct }}%</b></span>
      </div>
      <div class="split-bar">
        <div class="seg-road" :style="{ width: `${roadPct}%` }"></div>
        <div class="seg-rail" :style="{ width: `${railPct}%` }"></div>
      </div>
    </div>

    <div class="tables-grid">
      <div class="table-box">
        <h3>Top 瓶颈走廊</h3>
        <table>
          <thead>
            <tr>
              <th>走廊</th>
              <th>方式</th>
              <th>均速 / 自由流</th>
              <th>拥堵指数</th>
              <th>状态</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="c in props.portData?.topCorridors ?? []" :key="c.corridorCode">
              <td>
                <div class="name-cell">
                  <strong>{{ c.nameZh }}</strong>
                  <span class="mono muted">{{ c.roadRef ?? c.corridorCode }}</span>
                </div>
              </td>
              <td class="mono">{{ c.mode === 'RAIL' ? '铁路' : '高速' }}</td>
              <td class="mono">{{ c.avgSpeedKph }} / {{ c.freeFlowSpeedKph }}</td>
              <td class="mono">
                <span class="ci-chip" :style="{ backgroundColor: `${congestionColorHex(c.avgCongestionIndex, c.mode === 'RAIL')}22`, color: congestionColorHex(c.avgCongestionIndex, c.mode === 'RAIL') }">
                  {{ c.avgCongestionIndex }} (峰 {{ c.peakCongestionIndex }})
                </span>
              </td>
              <td>{{ statusLabel[c.status] }}</td>
            </tr>
          </tbody>
        </table>
      </div>

      <div class="table-box">
        <h3><Warehouse :size="14" /> 最慢港区闸口 / 场站</h3>
        <table>
          <thead>
            <tr>
              <th>场站 / 闸口</th>
              <th>类型</th>
              <th>平均排队</th>
              <th>峰值排队</th>
              <th>负荷率</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="h in props.portData?.topHubs ?? []" :key="h.hubCode">
              <td>
                <div class="name-cell">
                  <strong>{{ h.nameZh }}</strong>
                  <span class="mono muted">{{ h.mode }}</span>
                </div>
              </td>
              <td>{{ h.hubType === 'INTERMODAL_YARD' ? '铁路场站' : '码头闸口' }}</td>
              <td class="mono"><b>{{ h.avgQueueWaitMin }}m</b></td>
              <td class="mono">{{ h.peakQueueWaitMin }}m</td>
              <td class="mono">{{ h.avgUtilizationPct }}%</td>
            </tr>
          </tbody>
        </table>
      </div>
    </div>
  </section>
</template>

<style scoped>
.bottlenecks-panel {
  padding: 16px 18px;
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.panel-head {
  display: flex;
  justify-content: space-between;
  align-items: flex-start;
  gap: 12px;
  flex-wrap: wrap;
}

.panel-head h2 {
  font-size: 15px;
  font-weight: 700;
  color: var(--ink-primary);
}

.sub {
  margin-top: 2px;
  font-size: 12px;
  color: var(--ink-secondary);
}

.actions {
  display: flex;
  gap: 8px;
}

.mode-split {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.split-labels {
  display: flex;
  justify-content: space-between;
  font-size: 12px;
  color: var(--ink-secondary);
}

.split-labels span {
  display: inline-flex;
  align-items: center;
  gap: 5px;
}

.split-bar {
  display: flex;
  height: 10px;
  border-radius: 999px;
  overflow: hidden;
  background: #e2e8f0;
}

.seg-road {
  background: linear-gradient(90deg, #f59e0b, #ea580c);
}

.seg-rail {
  background: linear-gradient(90deg, #0891b2, #0284c7);
}

.tables-grid {
  display: grid;
  grid-template-columns: 1.25fr 1fr;
  gap: 14px;
}

.table-box {
  overflow-x: auto;
}

.table-box h3 {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 13px;
  font-weight: 600;
  margin-bottom: 8px;
  color: var(--ink-primary);
}

table {
  width: 100%;
  border-collapse: collapse;
  font-size: 12px;
}

th, td {
  text-align: left;
  padding: 7px 8px;
  border-bottom: 1px solid var(--border-subtle);
  white-space: nowrap;
}

th {
  font-size: 11px;
  color: var(--ink-muted);
  font-weight: 600;
  background: #f8fafc;
}

.name-cell {
  display: flex;
  flex-direction: column;
}

.muted {
  font-size: 11px;
  color: var(--ink-muted);
}

.ci-chip {
  display: inline-block;
  padding: 2px 7px;
  border-radius: 999px;
  font-size: 11px;
  font-weight: 600;
}

@media (max-width: 1080px) {
  .tables-grid {
    grid-template-columns: 1fr;
  }
}
</style>
