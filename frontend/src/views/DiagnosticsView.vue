<script setup lang="ts">
import { Activity, AlertTriangle, GitBranch, Layers } from 'lucide-vue-next'
import { onMounted } from 'vue'
import { useRouter } from 'vue-router'
import BottleneckDiagnosticsPanel from '../components/diagnostics/BottleneckDiagnosticsPanel.vue'
import CausalDiagnosticsPanel from '../components/diagnostics/CausalDiagnosticsPanel.vue'
import FaultResiliencePanel from '../components/diagnostics/FaultResiliencePanel.vue'
import { useDiagnosticsStore, type DiagnosticsTab } from '../stores/diagnostics'
import type { PortCode } from '../types/api'
import { PORT_COLORS } from '../utils/format'

const store = useDiagnosticsStore()
const router = useRouter()

const ports: Array<{ code: PortCode; label: string }> = [
  { code: 'USLAX', label: '洛杉矶' },
  { code: 'USNYC', label: '纽约' },
  { code: 'USHOU', label: '休斯敦' },
]

const tabs: Array<{ id: DiagnosticsTab; label: string; sub: string; icon: typeof GitBranch }> = [
  { id: 'causal', label: '因果传导', sub: 'Why', icon: GitBranch },
  { id: 'bottlenecks', label: '瓶颈阻塞', sub: 'Where', icon: Layers },
  { id: 'resilience', label: '故障与韧性', sub: 'Incident & What-If', icon: AlertTriangle },
]

function applyPreset(start: string, end: string): void {
  store.startDate = start
  store.endDate = end
  void store.fetchAll()
}

function handleJumpReplay(payload: {
  portCode: PortCode
  start: string
  end: string
  focusCorridor?: string
  focusHub?: string
  mmsi?: number
}): void {
  const query: Record<string, string> = {
    port: payload.portCode,
    start: payload.start,
    end: payload.end,
  }
  if (payload.focusCorridor) query.focusCorridor = payload.focusCorridor
  if (payload.focusHub) query.focusHub = payload.focusHub
  if (payload.mmsi) query.mmsi = String(payload.mmsi)
  void router.push({ path: '/playback', query })
}

onMounted(() => {
  void store.fetchAll()
})
</script>

<template>
  <div class="diagnostics-page">
    <header class="page-header">
      <div>
        <h1><Activity :size="20" /> 港区诊断中心</h1>
        <p class="page-desc">
          遵循运筹学三段式框架：先追溯海陆<strong>因果传导</strong>，再定位全链路<strong>瓶颈阻塞</strong>，最后识别<strong>异常故障并推演韧性外溢</strong>
        </p>
      </div>

      <div class="header-controls">
        <div class="port-group" role="tablist" aria-label="诊断目标港口">
          <button
            v-for="p in ports"
            :key="p.code"
            type="button"
            class="port-btn"
            :class="{ active: store.focalPort === p.code }"
            @click="store.setFocalPort(p.code)"
          >
            <span class="dot" :style="{ backgroundColor: PORT_COLORS[p.code] }"></span>
            <span>{{ p.label }}</span>
          </button>
        </div>

        <div class="preset-group">
          <button type="button" class="btn btn-sm" @click="applyPreset('2024-06-01', '2024-08-31')">
            2024 夏季全季
          </button>
          <button type="button" class="btn btn-sm" @click="applyPreset('2024-07-01', '2024-07-31')">
            7月高峰月
          </button>
        </div>

        <div class="date-inputs">
          <input v-model="store.startDate" type="date" class="field-input mono" aria-label="开始日期" />
          <span class="date-sep">至</span>
          <input v-model="store.endDate" type="date" class="field-input mono" aria-label="结束日期" />
          <button type="button" class="btn btn-primary btn-sm" @click="store.fetchAll()">
            重新诊断
          </button>
        </div>
      </div>
    </header>

    <nav class="diag-tabs" role="tablist" aria-label="诊断模块切换">
      <button
        v-for="t in tabs"
        :key="t.id"
        type="button"
        role="tab"
        class="diag-tab"
        :class="{ active: store.activeTab === t.id }"
        :aria-selected="store.activeTab === t.id"
        @click="store.activeTab = t.id"
      >
        <component :is="t.icon" :size="15" />
        <strong>{{ t.label }}</strong>
        <span class="mono tab-sub">{{ t.sub }}</span>
      </button>
    </nav>

    <div v-if="store.error" class="panel error-banner" role="alert">
      <span>{{ store.error }}</span>
      <button type="button" class="btn btn-sm" @click="store.fetchAll()">重试</button>
    </div>

    <CausalDiagnosticsPanel
      v-if="store.activeTab === 'causal'"
      :port-code="store.focalPort"
      :data="store.causalData"
      :loading="store.loadingCausal"
      @jump-replay="handleJumpReplay"
    />
    <BottleneckDiagnosticsPanel
      v-else-if="store.activeTab === 'bottlenecks'"
      :port-code="store.focalPort"
      :data="store.bottleneckData"
      :loading="store.loadingBottlenecks"
      @jump-replay="handleJumpReplay"
    />
    <FaultResiliencePanel
      v-else
      :port-code="store.focalPort"
      :incidents="store.incidentData"
      :simulation="store.simulationResult"
      :loading-incidents="store.loadingIncidents"
      :running-simulation="store.runningSimulation"
      @jump-replay="handleJumpReplay"
    />
  </div>
</template>

<style scoped>
.diagnostics-page {
  max-width: 1440px;
  width: 100%;
  margin: 0 auto;
  padding: 20px 24px 36px;
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.page-header {
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  gap: 16px;
  flex-wrap: wrap;
}

.page-header h1 {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 20px;
  font-weight: 700;
  color: var(--ink-primary);
}

.page-desc {
  margin-top: 4px;
  font-size: 13px;
  color: var(--ink-secondary);
}

.header-controls {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}

.port-group {
  display: inline-flex;
  border: 1px solid var(--border-strong);
  border-radius: var(--radius-sm);
  overflow: hidden;
}

.port-btn {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  height: 28px;
  padding: 0 10px;
  border: none;
  border-right: 1px solid var(--border-hairline);
  background: var(--surface-panel);
  color: var(--ink-secondary);
  font-size: 12px;
}

.port-btn:last-child {
  border-right: none;
}

.port-btn.active {
  background: var(--accent-primary-soft);
  color: var(--accent-primary);
  font-weight: 700;
}

.dot {
  width: 7px;
  height: 7px;
  border-radius: 50%;
}

.preset-group,
.date-inputs {
  display: flex;
  align-items: center;
  gap: 6px;
}

.date-inputs .field-input {
  height: 28px;
  font-size: 12px;
}

.date-sep {
  font-size: 12px;
  color: var(--ink-muted);
}

.diag-tabs {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 10px;
}

.diag-tab {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 8px;
  height: 44px;
  padding: 0 14px;
  border: 1px solid var(--border-hairline);
  border-radius: var(--radius-md);
  background: var(--surface-panel);
  color: var(--ink-secondary);
  font-size: 13.5px;
  transition: border-color 0.15s ease, background-color 0.15s ease, color 0.15s ease;
}

.diag-tab:hover {
  border-color: var(--accent-primary);
  color: var(--ink-primary);
}

.diag-tab.active {
  border-color: var(--accent-primary);
  background: var(--accent-primary);
  color: #FFFFFF;
}

.tab-sub {
  font-size: 11px;
  opacity: 0.8;
}

.error-banner {
  padding: 10px 14px;
  background: var(--status-danger-bg);
  border-color: #F0BABA;
  color: var(--status-danger);
  display: flex;
  align-items: center;
  justify-content: space-between;
}

@media (max-width: 760px) {
  .diagnostics-page {
    padding: 14px 12px 28px;
  }
  .diag-tabs {
    grid-template-columns: 1fr;
  }
}
</style>
