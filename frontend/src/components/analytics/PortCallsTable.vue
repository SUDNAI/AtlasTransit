<script setup lang="ts">
import { ArrowDownUp, Play } from 'lucide-vue-next'
import { useRouter } from 'vue-router'
import { useAnalyticsStore } from '../../stores/analytics'
import type { PortCallItem, StayType, VesselCategory } from '../../types/api'
import {
  ALL_VESSEL_CATEGORIES,
  PORT_LABELS,
  STAY_TYPE_LABELS,
  VESSEL_CATEGORY_META,
  formatDurationMinutes,
  formatUtcTimestamp,
} from '../../utils/format'

const analyticsStore = useAnalyticsStore()
const router = useRouter()

const stayOptions: Array<{ value: StayType | ''; label: string }> = [
  { value: '', label: '全部停泊类型' },
  { value: 'ANCHOR_AND_BERTH', label: '锚地等泊后靠泊' },
  { value: 'DIRECT_BERTH', label: '直靠泊位' },
  { value: 'ANCHOR_ONLY', label: '仅锚地等待' },
]

function toggleSort(field: 'enteredAt' | 'anchorageWaitMin' | 'berthStayMin'): void {
  if (analyticsStore.sortBy === field) {
    analyticsStore.sortDir = analyticsStore.sortDir === 'desc' ? 'asc' : 'desc'
  } else {
    analyticsStore.sortBy = field
    analyticsStore.sortDir = 'desc'
  }
  analyticsStore.page = 1
  void analyticsStore.fetchPortCalls()
}

function goPage(nextPage: number): void {
  analyticsStore.page = nextPage
  void analyticsStore.fetchPortCalls()
}

function jumpToPlayback(item: PortCallItem): void {
  const enteredMs = Date.parse(item.enteredAt)
  const exitedMs = Date.parse(item.exitedAt)
  const clampedEndMs = Math.min(exitedMs, enteredMs + 12 * 3600 * 1000)
  const startIso = new Date(enteredMs).toISOString().replace('.000Z', 'Z')
  const endIso = new Date(Math.max(enteredMs + 3600 * 1000, clampedEndMs)).toISOString().replace('.000Z', 'Z')

  void router.push({
    path: '/playback',
    query: {
      port: item.portCode,
      mmsi: String(item.mmsi),
      start: startIso,
      end: endIso,
    },
  })
}

function stayBadgeClass(stayType: StayType): string {
  if (stayType === 'ANCHOR_AND_BERTH') return 'badge-warning'
  if (stayType === 'DIRECT_BERTH') return 'badge-success'
  return 'badge-info'
}

function onStayChange(ev: Event): void {
  analyticsStore.stayTypeFilter = (ev.target as HTMLSelectElement).value as StayType | ''
  analyticsStore.page = 1
  void analyticsStore.fetchPortCalls()
}

function onCategoryChange(ev: Event): void {
  analyticsStore.categoryFilter = (ev.target as HTMLSelectElement).value as VesselCategory | ''
  analyticsStore.page = 1
  void analyticsStore.fetchPortCalls()
}
</script>

<template>
  <section class="panel table-panel">
    <div class="table-toolbar">
      <div>
        <h2>{{ PORT_LABELS[analyticsStore.focalPort] }} · Port Call 停泊与等泊明细</h2>
        <p class="table-sub">
          共 <strong class="mono">{{ analyticsStore.portCalls?.total ?? 0 }}</strong> 次靠泊/等泊事件，点击“回放”联动地图轨迹
        </p>
      </div>

      <div class="filter-controls">
        <select
          :value="analyticsStore.stayTypeFilter"
          class="field-select"
          aria-label="按停泊类型筛选"
          @change="onStayChange"
        >
          <option v-for="opt in stayOptions" :key="opt.label" :value="opt.value">{{ opt.label }}</option>
        </select>

        <select
          :value="analyticsStore.categoryFilter"
          class="field-select"
          aria-label="按船型筛选"
          @change="onCategoryChange"
        >
          <option value="">全部船型</option>
          <option v-for="cat in ALL_VESSEL_CATEGORIES" :key="cat" :value="cat">
            {{ VESSEL_CATEGORY_META[cat].label }}
          </option>
        </select>
      </div>
    </div>

    <div class="table-scroll">
      <table class="data-table">
        <thead>
          <tr>
            <th>船舶 / MMSI</th>
            <th>船型</th>
            <th>停泊模式</th>
            <th>
              <button type="button" class="sort-btn" @click="toggleSort('enteredAt')">
                <span>入港时间 (UTC)</span>
                <ArrowDownUp :size="12" />
              </button>
            </th>
            <th class="num-col">
              <button type="button" class="sort-btn" @click="toggleSort('anchorageWaitMin')">
                <span>锚泊等待</span>
                <ArrowDownUp :size="12" />
              </button>
            </th>
            <th class="num-col">
              <button type="button" class="sort-btn" @click="toggleSort('berthStayMin')">
                <span>靠泊作业</span>
                <ArrowDownUp :size="12" />
              </button>
            </th>
            <th class="num-col">总在港</th>
            <th class="num-col">吃水</th>
            <th class="action-col">联动</th>
          </tr>
        </thead>
        <tbody>
          <tr v-if="analyticsStore.loadingCalls">
            <td colspan="9" class="state-cell">正在加载 Port Call 停泊事件...</td>
          </tr>
          <tr v-else-if="!analyticsStore.portCalls?.items.length">
            <td colspan="9" class="state-cell">当前筛选条件下暂无停泊事件记录，请放宽船型或停泊类型筛选。</td>
          </tr>
          <tr v-for="item in analyticsStore.portCalls?.items ?? []" v-else :key="item.id">
            <td>
              <div class="vessel-cell">
                <span class="vessel-title">{{ item.vesselName || `MMSI ${item.mmsi}` }}</span>
                <span class="vessel-mmsi mono">{{ item.mmsi }}</span>
              </div>
            </td>
            <td>
              <span class="cat-inline">
                <i class="cat-dot" :style="{ backgroundColor: VESSEL_CATEGORY_META[item.vesselCategory].color }"></i>
                <span>{{ VESSEL_CATEGORY_META[item.vesselCategory].label.split(' ')[0] }}</span>
              </span>
            </td>
            <td>
              <span class="badge-pill" :class="stayBadgeClass(item.stayType)">
                {{ STAY_TYPE_LABELS[item.stayType] }}
              </span>
            </td>
            <td class="mono">{{ formatUtcTimestamp(item.enteredAt).slice(0, 16) }}</td>
            <td class="num-col mono" :class="{ 'high-wait': item.anchorageWaitMin >= 240 }">
              {{ formatDurationMinutes(item.anchorageWaitMin) }}
            </td>
            <td class="num-col mono">{{ formatDurationMinutes(item.berthStayMin) }}</td>
            <td class="num-col mono">{{ formatDurationMinutes(item.totalStayMin) }}</td>
            <td class="num-col mono">{{ item.maxDraft ? `${item.maxDraft}m` : '—' }}</td>
            <td class="action-col">
              <button type="button" class="btn btn-sm" @click="jumpToPlayback(item)">
                <Play :size="12" />
                <span>回放</span>
              </button>
            </td>
          </tr>
        </tbody>
      </table>
    </div>

    <div v-if="analyticsStore.portCalls && analyticsStore.portCalls.totalPages > 1" class="table-foot">
      <span class="page-info mono">
        第 {{ analyticsStore.portCalls.page }} / {{ analyticsStore.portCalls.totalPages }} 页（共 {{ analyticsStore.portCalls.total }} 条）
      </span>
      <div class="page-btns">
        <button
          type="button"
          class="btn btn-sm"
          :disabled="analyticsStore.portCalls.page <= 1"
          @click="goPage(analyticsStore.portCalls.page - 1)"
        >
          上一页
        </button>
        <button
          type="button"
          class="btn btn-sm"
          :disabled="analyticsStore.portCalls.page >= analyticsStore.portCalls.totalPages"
          @click="goPage(analyticsStore.portCalls.page + 1)"
        >
          下一页
        </button>
      </div>
    </div>
  </section>
</template>

<style scoped>
.table-panel {
  overflow: hidden;
}

.table-toolbar {
  padding: 14px 16px;
  border-bottom: 1px solid var(--border-hairline);
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
}

.table-toolbar h2 {
  font-size: 15px;
  font-weight: 600;
  color: var(--ink-primary);
}

.table-sub {
  font-size: 12px;
  color: var(--ink-muted);
  margin-top: 2px;
}

.filter-controls {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.table-scroll {
  overflow-x: auto;
}

.data-table {
  width: 100%;
  border-collapse: collapse;
  font-size: 13px;
}

.data-table th {
  text-align: left;
  padding: 9px 12px;
  background: var(--surface-subtle);
  border-bottom: 1px solid var(--border-hairline);
  color: var(--ink-secondary);
  font-size: 12px;
  font-weight: 600;
  white-space: nowrap;
}

.data-table td {
  padding: 9px 12px;
  border-bottom: 1px solid var(--border-hairline);
  color: var(--ink-primary);
  vertical-align: middle;
  white-space: nowrap;
}

.data-table tbody tr:hover {
  background: #F8FAFC;
}

.data-table tbody tr:last-child td {
  border-bottom: none;
}

.num-col {
  text-align: right;
}

.action-col {
  text-align: right;
}

.sort-btn {
  border: none;
  background: transparent;
  padding: 0;
  display: inline-flex;
  align-items: center;
  gap: 4px;
  color: inherit;
  font-weight: inherit;
}

.sort-btn:hover {
  color: var(--accent-primary);
}

.vessel-cell {
  display: flex;
  flex-direction: column;
}

.vessel-title {
  font-weight: 600;
  color: var(--ink-primary);
}

.vessel-mmsi {
  font-size: 11.5px;
  color: var(--ink-muted);
}

.cat-inline {
  display: inline-flex;
  align-items: center;
  gap: 6px;
}

.cat-dot {
  width: 7px;
  height: 7px;
  border-radius: 999px;
}

.high-wait {
  color: var(--status-danger);
  font-weight: 600;
}

.state-cell {
  text-align: center;
  padding: 28px 12px !important;
  color: var(--ink-muted) !important;
}

.table-foot {
  padding: 10px 16px;
  border-top: 1px solid var(--border-hairline);
  background: var(--surface-subtle);
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.page-info {
  font-size: 12px;
  color: var(--ink-secondary);
}

.page-btns {
  display: flex;
  gap: 6px;
}
</style>
