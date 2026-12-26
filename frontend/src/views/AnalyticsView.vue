<script setup lang="ts">
import { Download, RefreshCw } from 'lucide-vue-next'
import { onMounted } from 'vue'
import { useRouter } from 'vue-router'
import CongestionTrendChart from '../components/analytics/CongestionTrendChart.vue'
import LandBottlenecksPanel from '../components/analytics/LandBottlenecksPanel.vue'
import PortCallsTable from '../components/analytics/PortCallsTable.vue'
import PortComparisonStrip from '../components/analytics/PortComparisonStrip.vue'
import SeaLandCorrelationChart from '../components/analytics/SeaLandCorrelationChart.vue'
import VesselMixChart from '../components/analytics/VesselMixChart.vue'
import { useAnalyticsStore } from '../stores/analytics'
import { useAuthStore } from '../stores/auth'
import { useWorkspaceStore } from '../stores/workspace'

const analyticsStore = useAnalyticsStore()
const authStore = useAuthStore()
const workspaceStore = useWorkspaceStore()
const router = useRouter()

function applyPreset(start: string, end: string): void {
  analyticsStore.startDate = start
  analyticsStore.endDate = end
  analyticsStore.page = 1
  void analyticsStore.fetchAll()
}

async function handleExportPortCalls(): Promise<void> {
  if (!authStore.isAuthenticated) {
    authStore.openModal('login')
    return
  }
  await workspaceStore.submitExport({
    portCode: analyticsStore.focalPort,
    dataset: 'PORT_CALLS',
    format: 'CSV',
    start: `${analyticsStore.startDate}T00:00:00Z`,
    end: `${analyticsStore.endDate}T23:59:59Z`,
  })
  void router.push('/workspace')
}

async function handleRecompute(): Promise<void> {
  if (!authStore.isAuthenticated) {
    authStore.openModal('login')
    return
  }
  await workspaceStore.submitPortCallRecompute({
    portCode: analyticsStore.focalPort,
    startDate: analyticsStore.startDate,
    endDate: analyticsStore.endDate,
  })
  void router.push('/workspace')
}

onMounted(() => {
  void analyticsStore.fetchAll()
})
</script>

<template>
  <div class="analytics-page">
    <header class="page-header">
      <div>
        <h1>三港海陆拥堵对比看板</h1>
        <p class="page-desc">
          横向对比洛杉矶、纽约与休斯敦港的海上停泊压力、周边高速与铁路负荷及闸口排队情况
        </p>
      </div>

      <div class="header-controls">
        <div class="preset-group">
          <button type="button" class="btn btn-sm" @click="applyPreset('2024-06-01', '2024-08-31')">
            2024 夏季全季
          </button>
          <button type="button" class="btn btn-sm" @click="applyPreset('2024-07-01', '2024-07-31')">
            7月高峰月
          </button>
        </div>

        <div class="date-inputs">
          <input v-model="analyticsStore.startDate" type="date" class="field-input mono" aria-label="开始日期" />
          <span class="date-sep">至</span>
          <input v-model="analyticsStore.endDate" type="date" class="field-input mono" aria-label="结束日期" />
          <button type="button" class="btn btn-primary btn-sm" @click="analyticsStore.fetchAll()">
            更新统计
          </button>
        </div>

        <div class="job-triggers">
          <button type="button" class="btn btn-sm" @click="handleExportPortCalls">
            <Download :size="13" />
            <span>导出停泊明细</span>
          </button>
          <button type="button" class="btn btn-sm" @click="handleRecompute">
            <RefreshCw :size="13" />
            <span>重算 Port Call</span>
          </button>
        </div>
      </div>
    </header>

    <div v-if="analyticsStore.error" class="panel error-banner" role="alert">
      <span>{{ analyticsStore.error }}</span>
      <button type="button" class="btn btn-sm" @click="analyticsStore.fetchAll()">重试</button>
    </div>

    <PortComparisonStrip
      :ports="analyticsStore.overview?.ports ?? []"
      :focal-port="analyticsStore.focalPort"
      :loading="analyticsStore.loadingOverview"
      @select-port="analyticsStore.setFocalPort($event)"
    />

    <div class="charts-grid">
      <CongestionTrendChart
        :series-by-port="analyticsStore.dailySeriesByPort"
        :loading="analyticsStore.loadingOverview"
      />
      <VesselMixChart
        :focal-port="analyticsStore.focalPort"
        :series-data="analyticsStore.dailySeriesByPort[analyticsStore.focalPort]"
        :loading="analyticsStore.loadingOverview"
      />
    </div>

    <SeaLandCorrelationChart
      :focal-port="analyticsStore.focalPort"
      :overview="analyticsStore.seaLandOverview"
      :port-data="analyticsStore.portSeaLand"
      :loading="analyticsStore.loadingSeaLand"
    />

    <LandBottlenecksPanel
      :focal-port="analyticsStore.focalPort"
      :start-date="analyticsStore.startDate"
      :end-date="analyticsStore.endDate"
      :port-data="analyticsStore.portSeaLand"
    />

    <PortCallsTable />
  </div>
</template>

<style scoped>
.analytics-page {
  max-width: 1440px;
  width: 100%;
  margin: 0 auto;
  padding: 20px 24px 36px;
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.page-header {
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  gap: 16px;
  flex-wrap: wrap;
}

.page-header h1 {
  font-size: 20px;
  font-weight: 700;
  color: var(--ink-primary);
  letter-spacing: -0.01em;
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

.preset-group,
.date-inputs,
.job-triggers {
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

.error-banner {
  padding: 10px 14px;
  background: var(--status-danger-bg);
  border-color: #F0BABA;
  color: var(--status-danger);
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.charts-grid {
  display: grid;
  grid-template-columns: minmax(0, 1.45fr) minmax(0, 1fr);
  gap: 14px;
}

@media (max-width: 1080px) {
  .charts-grid {
    grid-template-columns: 1fr;
  }
}

@media (max-width: 640px) {
  .analytics-page {
    padding: 14px 12px 28px;
  }
}
</style>
