<script setup lang="ts">
import { MapPin, PlayCircle, Plus, Trash2 } from 'lucide-vue-next'
import { computed, ref } from 'vue'
import { useRouter } from 'vue-router'
import { useWorkspaceStore } from '../../stores/workspace'
import type { GeofenceItem, PortCode } from '../../types/api'
import { PORT_COLORS, PORT_LABELS } from '../../utils/format'

const workspaceStore = useWorkspaceStore()
const router = useRouter()

const portFilter = ref<PortCode | ''>('')

const filteredGeofences = computed(() => {
  if (!portFilter.value) return workspaceStore.geofences
  return workspaceStore.geofences.filter((g) => g.portCode === portFilter.value)
})

function viewOnMap(gf: GeofenceItem): void {
  void router.push({
    path: '/playback',
    query: { port: gf.portCode },
  })
}

async function scanGeofence(gf: GeofenceItem): Promise<void> {
  await workspaceStore.submitGeofenceScan({
    portCode: gf.portCode,
    geofenceId: gf.id,
    start: '2024-07-01T12:00:00Z',
    end: '2024-07-01T15:00:00Z',
  })
}
</script>

<template>
  <div class="gf-wrap">
    <div class="sub-toolbar">
      <select v-model="portFilter" class="field-select" aria-label="按港口筛选围栏">
        <option value="">全部港区围栏</option>
        <option v-for="(label, code) in PORT_LABELS" :key="code" :value="code">{{ code }} · {{ label }}</option>
      </select>
      <button type="button" class="btn btn-primary btn-sm" @click="router.push('/playback?draw=1')">
        <Plus :size="13" />
        <span>去地图绘制围栏</span>
      </button>
    </div>

    <div v-if="workspaceStore.loadingGeofences && !workspaceStore.geofences.length" class="list-pad">
      <div class="skeleton-line" style="height: 68px"></div>
    </div>

    <div v-else-if="!filteredGeofences.length" class="empty-box">
      暂无自定义电子围栏。点击右上角“去地图绘制围栏”，在海图上闭合多边形即可保存并扫描。
    </div>

    <div v-else class="item-list">
      <article v-for="gf in filteredGeofences" :key="gf.id" class="item-row">
        <div class="item-head">
          <div class="item-title-wrap">
            <span class="port-dot" :style="{ backgroundColor: PORT_COLORS[gf.portCode] }"></span>
            <span class="item-title">{{ gf.name }}</span>
            <span class="mono item-port">{{ gf.portCode }}</span>
          </div>
          <span class="mono item-area">{{ gf.areaSqKm }} km²</span>
        </div>
        <p v-if="gf.description" class="item-desc">{{ gf.description }}</p>
        <div class="item-foot">
          <span class="mono meta-txt">{{ gf.geometry.coordinates[0]?.length ?? 0 }} 顶点</span>
          <div class="row-actions">
            <button type="button" class="btn btn-sm" @click="viewOnMap(gf)">
              <MapPin :size="12" />
              <span>海图查看</span>
            </button>
            <button type="button" class="btn btn-sm" @click="scanGeofence(gf)">
              <PlayCircle :size="12" />
              <span>扫描</span>
            </button>
            <button
              type="button"
              class="btn btn-danger btn-icon btn-sm"
              title="删除围栏"
              aria-label="删除围栏"
              @click="workspaceStore.deleteGeofence(gf.id)"
            >
              <Trash2 :size="12" />
            </button>
          </div>
        </div>
      </article>
    </div>
  </div>
</template>

<style scoped>
.gf-wrap {
  display: flex;
  flex-direction: column;
}

.sub-toolbar {
  padding: 10px 14px;
  border-bottom: 1px solid var(--border-hairline);
  background: var(--surface-subtle);
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.sub-toolbar .field-select {
  height: 28px;
  font-size: 12px;
}

.list-pad {
  padding: 14px;
}

.empty-box {
  padding: 30px 16px;
  text-align: center;
  font-size: 12.5px;
  color: var(--ink-muted);
}

.item-list {
  display: flex;
  flex-direction: column;
}

.item-row {
  padding: 12px 14px;
  border-bottom: 1px solid var(--border-hairline);
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.item-row:last-child {
  border-bottom: none;
}

.item-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.item-title-wrap {
  display: flex;
  align-items: center;
  gap: 6px;
  min-width: 0;
}

.port-dot {
  width: 7px;
  height: 7px;
  border-radius: 999px;
  flex-shrink: 0;
}

.item-title {
  font-size: 13.5px;
  font-weight: 600;
  color: var(--ink-primary);
}

.item-port,
.item-area,
.meta-txt {
  font-size: 11.5px;
  color: var(--ink-muted);
}

.item-desc {
  font-size: 12px;
  color: var(--ink-secondary);
}

.item-foot {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  margin-top: 2px;
}

.row-actions {
  display: flex;
  align-items: center;
  gap: 5px;
}
</style>
