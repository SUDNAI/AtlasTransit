<script setup lang="ts">
import { Download, Play, Plus, Radio } from 'lucide-vue-next'
import { reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { useWorkspaceStore } from '../../stores/workspace'
import type { ExportDataset, ExportFormat, JobStatus, PortCode } from '../../types/api'
import {
  JOB_STATUS_LABELS,
  JOB_TYPE_LABELS,
  PORT_LABELS,
  VESSEL_CATEGORY_META,
  formatUtcTimestamp,
} from '../../utils/format'

const workspaceStore = useWorkspaceStore()
const router = useRouter()

type LauncherTab = 'GEOFENCE_SCAN' | 'DATA_EXPORT' | 'PORT_CALL_RECOMPUTE'
const activeTab = ref<LauncherTab>('GEOFENCE_SCAN')
const submitting = ref(false)

const scanForm = reactive<{
  portCode: PortCode
  geofenceId: number | null
  start: string
  end: string
}>({
  portCode: 'USLAX',
  geofenceId: 12,
  start: '2024-07-01T12:00:00Z',
  end: '2024-07-01T15:00:00Z',
})

const exportForm = reactive<{
  portCode: PortCode
  dataset: ExportDataset
  format: ExportFormat
  start: string
  end: string
}>({
  portCode: 'USLAX',
  dataset: 'POSITIONS',
  format: 'CSV',
  start: '2024-07-01T12:00:00Z',
  end: '2024-07-01T15:00:00Z',
})

const recomputeForm = reactive<{
  portCode: PortCode
  startDate: string
  endDate: string
}>({
  portCode: 'USLAX',
  startDate: '2024-07-01',
  endDate: '2024-07-31',
})

function statusBadgeClass(status: JobStatus): string {
  if (status === 'COMPLETED') return 'badge-success'
  if (status === 'RUNNING') return 'badge-info'
  if (status === 'FAILED') return 'badge-danger'
  return 'badge-warning'
}

async function handleLaunch(): Promise<void> {
  submitting.value = true
  try {
    if (activeTab.value === 'GEOFENCE_SCAN') {
      const fallbackGf = workspaceStore.geofences.find((g) => g.portCode === scanForm.portCode) ?? workspaceStore.geofences[0]
      const gfId = scanForm.geofenceId ?? fallbackGf?.id ?? 12
      await workspaceStore.submitGeofenceScan({
        portCode: scanForm.portCode,
        geofenceId: gfId,
        start: scanForm.start,
        end: scanForm.end,
      })
    } else if (activeTab.value === 'DATA_EXPORT') {
      await workspaceStore.submitExport({
        portCode: exportForm.portCode,
        dataset: exportForm.dataset,
        format: exportForm.format,
        start: exportForm.start,
        end: exportForm.end,
      })
    } else {
      await workspaceStore.submitPortCallRecompute({
        portCode: recomputeForm.portCode,
        startDate: recomputeForm.startDate,
        endDate: recomputeForm.endDate,
      })
    }
  } finally {
    submitting.value = false
  }
}

function jumpToVessel(portCode: unknown, mmsi: number): void {
  const code = portCode === 'USNYC' || portCode === 'USHOU' ? portCode : 'USLAX'
  void router.push({
    path: '/playback',
    query: {
      port: code,
      mmsi: String(mmsi),
      start: '2024-07-01T12:00:00Z',
      end: '2024-07-01T15:00:00Z',
    },
  })
}
</script>

<template>
  <section class="panel jobs-panel">
    <div class="panel-head">
      <div>
        <h2>异步分析任务与 SSE 实时监控</h2>
        <p class="panel-sub">提交空间扫描、CSV/GeoJSON 导出或状态机重算任务，实时接收服务端进度流</p>
      </div>
      <span v-if="workspaceStore.activeJobsCount > 0" class="badge-pill badge-info mono">
        <Radio :size="12" />
        {{ workspaceStore.activeJobsCount }} 项 SSE 监听中
      </span>
    </div>

    <!-- Inline Task Launcher -->
    <div class="launcher-box">
      <div class="launcher-tabs" role="tablist">
        <button
          type="button"
          class="l-tab"
          :class="{ active: activeTab === 'GEOFENCE_SCAN' }"
          @click="activeTab = 'GEOFENCE_SCAN'"
        >
          围栏空间扫描
        </button>
        <button
          type="button"
          class="l-tab"
          :class="{ active: activeTab === 'DATA_EXPORT' }"
          @click="activeTab = 'DATA_EXPORT'"
        >
          数据异步导出
        </button>
        <button
          type="button"
          class="l-tab"
          :class="{ active: activeTab === 'PORT_CALL_RECOMPUTE' }"
          @click="activeTab = 'PORT_CALL_RECOMPUTE'"
        >
          Port Call 重算
        </button>
      </div>

      <form class="launcher-form" @submit.prevent="handleLaunch">
        <template v-if="activeTab === 'GEOFENCE_SCAN'">
          <label class="f-item">
            <span>港区</span>
            <select v-model="scanForm.portCode" class="field-select">
              <option value="USLAX">USLAX · 洛杉矶/长滩</option>
              <option value="USNYC">USNYC · 纽约/新泽西</option>
              <option value="USHOU">USHOU · 休斯敦</option>
            </select>
          </label>
          <label class="f-item">
            <span>目标围栏</span>
            <select v-model="scanForm.geofenceId" class="field-select">
              <option v-for="gf in workspaceStore.geofences" :key="gf.id" :value="gf.id">
                {{ gf.name }} ({{ gf.portCode }})
              </option>
              <option v-if="!workspaceStore.geofences.length" :value="12">默认防波堤待泊区</option>
            </select>
          </label>
          <label class="f-item">
            <span>开始 (UTC)</span>
            <input v-model="scanForm.start" type="text" class="field-input mono" />
          </label>
          <label class="f-item">
            <span>结束 (UTC)</span>
            <input v-model="scanForm.end" type="text" class="field-input mono" />
          </label>
        </template>

        <template v-else-if="activeTab === 'DATA_EXPORT'">
          <label class="f-item">
            <span>港区</span>
            <select v-model="exportForm.portCode" class="field-select">
              <option value="USLAX">USLAX · 洛杉矶/长滩</option>
              <option value="USNYC">USNYC · 纽约/新泽西</option>
              <option value="USHOU">USHOU · 休斯敦</option>
            </select>
          </label>
          <label class="f-item">
            <span>数据集</span>
            <select v-model="exportForm.dataset" class="field-select">
              <option value="POSITIONS">AIS 轨迹点 (POSITIONS)</option>
              <option value="PORT_CALLS">停泊事件 (PORT_CALLS)</option>
              <option value="LAND_CORRIDOR_METRICS">陆路走廊指标 (LAND_CORRIDOR_METRICS)</option>
              <option value="LAND_HUB_METRICS">港区闸口/场站指标 (LAND_HUB_METRICS)</option>
            </select>
          </label>
          <label class="f-item">
            <span>导出格式</span>
            <select v-model="exportForm.format" class="field-select">
              <option value="CSV">CSV 表格</option>
              <option value="GEOJSON">GeoJSON 矢量</option>
            </select>
          </label>
          <label class="f-item">
            <span>起始 (UTC)</span>
            <input v-model="exportForm.start" type="text" class="field-input mono" />
          </label>
        </template>

        <template v-else>
          <label class="f-item">
            <span>目标港口</span>
            <select v-model="recomputeForm.portCode" class="field-select">
              <option v-for="(label, code) in PORT_LABELS" :key="code" :value="code">{{ code }} · {{ label }}</option>
            </select>
          </label>
          <label class="f-item">
            <span>起始日期</span>
            <input v-model="recomputeForm.startDate" type="date" class="field-input mono" />
          </label>
          <label class="f-item">
            <span>结束日期</span>
            <input v-model="recomputeForm.endDate" type="date" class="field-input mono" />
          </label>
        </template>

        <div class="launch-btn-wrap">
          <button type="submit" class="btn btn-primary btn-sm" :disabled="submitting">
            <Plus :size="14" />
            <span>{{ submitting ? '提交中...' : '提交异步任务' }}</span>
          </button>
        </div>
      </form>
    </div>

    <!-- Job Queue & SSE Feed -->
    <div v-if="workspaceStore.loadingJobs && !workspaceStore.jobs.length" class="job-list">
      <div class="skeleton-line" style="height: 84px"></div>
      <div class="skeleton-line" style="height: 84px"></div>
    </div>

    <div v-else-if="!workspaceStore.jobs.length" class="empty-state">
      暂无异步分析任务。上方提交围栏扫描、数据导出或重算任务后，将实时显示 SSE 执行进度。
    </div>

    <div v-else class="job-list">
      <article v-for="job in workspaceStore.jobs" :key="job.jobId" class="job-row">
        <div class="job-top">
          <div class="job-title-group">
            <span class="badge-pill badge-neutral">{{ JOB_TYPE_LABELS[job.jobType] }}</span>
            <span class="badge-pill" :class="statusBadgeClass(job.status)">
              {{ JOB_STATUS_LABELS[job.status] }}
            </span>
            <span class="job-id mono">{{ job.jobId.slice(0, 8) }}</span>
          </div>
          <span class="job-time mono">{{ formatUtcTimestamp(job.createdAt).slice(0, 19) }}</span>
        </div>

        <div class="progress-row">
          <div class="progress-track">
            <div
              class="progress-fill"
              :class="{ 'is-done': job.status === 'COMPLETED', 'is-fail': job.status === 'FAILED' }"
              :style="{ transform: `scaleX(${Math.max(0, Math.min(1, job.progressPct / 100))})` }"
            ></div>
          </div>
          <span class="progress-pct mono">{{ job.progressPct }}%</span>
        </div>

        <div class="job-status-line">
          <span class="stage-msg">
            {{
              job.errorMessage ||
              workspaceStore.jobMessages[job.jobId] ||
              (job.status === 'COMPLETED' ? '已完成任务处理' : '等待调度...')
            }}
          </span>
          <span v-if="workspaceStore.jobHeartbeats[job.jobId]" class="hb-tag mono">
            SSE 心跳 {{ workspaceStore.jobHeartbeats[job.jobId]!.slice(11, 19) }}Z
          </span>
        </div>

        <div v-if="job.resultSummary" class="result-strip">
          <div class="summary-kpis">
            <span v-if="job.resultSummary.matchedPointCount !== undefined">
              命中点位 <strong class="mono">{{ job.resultSummary.matchedPointCount.toLocaleString() }}</strong>
            </span>
            <span v-if="job.resultSummary.uniqueVesselCount !== undefined">
              涉及船舶 <strong class="mono">{{ job.resultSummary.uniqueVesselCount }}</strong> 艘
            </span>
            <span v-if="job.resultSummary.exportedRowCount !== undefined">
              导出行数 <strong class="mono">{{ job.resultSummary.exportedRowCount.toLocaleString() }}</strong>
            </span>
            <span v-if="job.resultSummary.recomputedPortCalls !== undefined">
              重算 Port Call <strong class="mono">{{ job.resultSummary.recomputedPortCalls }}</strong> 条（{{ job.resultSummary.recomputedDays }} 天）
            </span>
            <span v-if="job.resultSummary.corridorRowsScanned !== undefined">
              重算陆路日级 <strong class="mono">{{ job.resultSummary.recomputedDays }}</strong> 天（走廊 {{ job.resultSummary.corridorRowsScanned }} / 场站 {{ job.resultSummary.hubRowsScanned }} 行）
            </span>
            <span v-if="job.resultSummary.landImpact">
              命中陆路走廊 <strong class="mono">{{ job.resultSummary.landImpact.matchedCorridorCount }}</strong> 条 · 场站 <strong class="mono">{{ job.resultSummary.landImpact.matchedHubCount }}</strong> 个（均堵 {{ job.resultSummary.landImpact.avgCorridorCongestion }} / 峰值闸口 {{ job.resultSummary.landImpact.maxHubQueueMin }}m）
            </span>
          </div>

          <button
            v-if="job.resultSummary.downloadReady"
            type="button"
            class="btn btn-sm"
            @click="workspaceStore.downloadArtifact(job.jobId)"
          >
            <Download :size="13" />
            <span>下载产物</span>
          </button>
        </div>

        <div v-if="job.resultSummary?.topVessels?.length" class="top-vessels">
          <div
            v-for="tv in job.resultSummary.topVessels.slice(0, 4)"
            :key="tv.mmsi"
            class="tv-item"
          >
            <span class="tv-name">{{ tv.vesselName || `MMSI ${tv.mmsi}` }}</span>
            <span class="tv-meta mono">
              {{ VESSEL_CATEGORY_META[tv.vesselCategory].label.split(' ')[0] }} · {{ tv.pointCount }} 点 · 均速 {{ tv.avgSog }} kn
            </span>
            <button
              type="button"
              class="tv-play"
              @click="jumpToVessel(job.params.portCode, tv.mmsi)"
            >
              <Play :size="11" />
              <span>回放</span>
            </button>
          </div>
        </div>
      </article>
    </div>
  </section>
</template>

<style scoped>
.jobs-panel {
  overflow: hidden;
  display: flex;
  flex-direction: column;
}

.panel-head {
  padding: 14px 16px;
  border-bottom: 1px solid var(--border-hairline);
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  flex-wrap: wrap;
}

.panel-head h2 {
  font-size: 15px;
  font-weight: 600;
}

.panel-sub {
  font-size: 12px;
  color: var(--ink-muted);
  margin-top: 2px;
}

.launcher-box {
  padding: 12px 16px;
  background: var(--surface-subtle);
  border-bottom: 1px solid var(--border-hairline);
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.launcher-tabs {
  display: inline-flex;
  align-self: flex-start;
  border: 1px solid var(--border-strong);
  border-radius: var(--radius-sm);
  overflow: hidden;
}

.l-tab {
  height: 28px;
  padding: 0 11px;
  border: none;
  border-right: 1px solid var(--border-hairline);
  background: var(--surface-panel);
  color: var(--ink-secondary);
  font-size: 12px;
  font-weight: 500;
}

.l-tab:last-child {
  border-right: none;
}

.l-tab.active {
  background: var(--surface-topbar);
  color: #FFFFFF;
}

.launcher-form {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 10px 12px;
  align-items: end;
}

.f-item {
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 3px;
  font-size: 11.5px;
  color: var(--ink-secondary);
}

.f-item .field-input,
.f-item .field-select {
  width: 100%;
  min-width: 0;
  height: 30px;
  font-size: 12px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.launch-btn-wrap {
  grid-column: 1 / -1;
  display: flex;
  justify-content: flex-end;
}

@media (max-width: 600px) {
  .launcher-form {
    grid-template-columns: 1fr;
  }
  .launch-btn-wrap {
    justify-content: stretch;
  }
  .launch-btn-wrap .btn {
    width: 100%;
  }
}

.job-list {
  display: flex;
  flex-direction: column;
}

.job-row {
  padding: 14px 16px;
  border-bottom: 1px solid var(--border-hairline);
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.job-row:last-child {
  border-bottom: none;
}

.job-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  flex-wrap: wrap;
}

.job-title-group {
  display: flex;
  align-items: center;
  gap: 6px;
}

.job-id,
.job-time {
  font-size: 11.5px;
  color: var(--ink-muted);
}

.progress-row {
  display: flex;
  align-items: center;
  gap: 10px;
}

.progress-track {
  flex: 1;
  height: 6px;
  background: var(--surface-subtle);
  border-radius: 999px;
  overflow: hidden;
}

.progress-fill {
  width: 100%;
  height: 100%;
  background: var(--accent-primary);
  transform-origin: left center;
  transition: transform 240ms ease;
}

.progress-fill.is-done {
  background: var(--status-success);
}

.progress-fill.is-fail {
  background: var(--status-danger);
}

.progress-pct {
  width: 38px;
  text-align: right;
  font-size: 12px;
  font-weight: 600;
}

.job-status-line {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  font-size: 12px;
  color: var(--ink-secondary);
}

.hb-tag {
  font-size: 11px;
  color: var(--ink-muted);
}

.result-strip {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  flex-wrap: wrap;
  padding-top: 4px;
}

.summary-kpis {
  display: flex;
  flex-wrap: wrap;
  gap: 14px;
  font-size: 12.5px;
  color: var(--ink-secondary);
}

.summary-kpis strong {
  color: var(--ink-primary);
}

.top-vessels {
  display: flex;
  flex-direction: column;
  gap: 4px;
  padding-top: 6px;
  border-top: 1px dashed var(--border-hairline);
}

.tv-item {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  font-size: 12px;
}

.tv-name {
  font-weight: 600;
  color: var(--ink-primary);
}

.tv-meta {
  flex: 1;
  font-size: 11.5px;
  color: var(--ink-muted);
}

.tv-play {
  display: inline-flex;
  align-items: center;
  gap: 3px;
  border: none;
  background: transparent;
  color: var(--accent-primary);
  font-size: 12px;
  font-weight: 500;
  padding: 2px 4px;
}

.tv-play:hover {
  text-decoration: underline;
}

.empty-state {
  padding: 36px 16px;
  text-align: center;
  color: var(--ink-muted);
  font-size: 13px;
}
</style>
