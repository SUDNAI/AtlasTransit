<script setup lang="ts">
import type { PortCode, PortOverviewItem } from '../../types/api'
import { PORT_COLORS, formatDurationMinutes } from '../../utils/format'

const props = defineProps<{
  ports: PortOverviewItem[]
  focalPort: PortCode
  loading: boolean
}>()

const emit = defineEmits<{
  (e: 'selectPort', portCode: PortCode): void
}>()

function congestionTone(score: number): string {
  if (score >= 65) return 'tone-danger'
  if (score >= 45) return 'tone-warning'
  return 'tone-ok'
}
</script>

<template>
  <section class="comparison-strip" aria-label="三大港口核心指标对比">
    <template v-if="props.loading && !props.ports.length">
      <div v-for="i in 3" :key="i" class="port-slot panel">
        <div class="skeleton-line" style="height: 18px; width: 52%"></div>
        <div class="skeleton-line" style="height: 36px; width: 40%; margin-top: 10px"></div>
        <div class="skeleton-line" style="height: 44px; margin-top: 12px"></div>
      </div>
    </template>

    <button
      v-for="p in props.ports"
      :key="p.portCode"
      type="button"
      class="port-slot panel"
      :class="{ active: props.focalPort === p.portCode }"
      @click="emit('selectPort', p.portCode)"
    >
      <span class="top-rule" :style="{ backgroundColor: PORT_COLORS[p.portCode] }"></span>

      <div class="slot-head">
        <div>
          <span class="port-name">{{ p.nameZh }}</span>
          <span class="port-code mono">{{ p.portCode }}</span>
        </div>
        <span v-if="props.focalPort === p.portCode" class="focal-tag">当前聚焦</span>
      </div>

      <div class="index-row">
        <div class="index-main">
          <span class="index-val mono" :class="congestionTone(p.avgCongestionIndex)">
            {{ p.avgCongestionIndex.toFixed(1) }}
          </span>
          <span class="index-label">日均拥堵指数 / 100</span>
        </div>
        <div class="index-bar-track" aria-hidden="true">
          <div
            class="index-bar-fill"
            :style="{
              transform: `scaleX(${Math.min(1, p.avgCongestionIndex / 100)})`,
              backgroundColor: PORT_COLORS[p.portCode],
            }"
          ></div>
        </div>
      </div>

      <dl class="metrics-grid">
        <div>
          <dt>平均锚泊等泊</dt>
          <dd class="mono">{{ formatDurationMinutes(p.avgAnchorageWaitMin) }}</dd>
        </div>
        <div>
          <dt>累计 Port Call</dt>
          <dd class="mono">{{ p.totalPortCalls.toLocaleString() }}</dd>
        </div>
        <div>
          <dt>日均活跃 / 锚泊</dt>
          <dd class="mono">{{ p.avgDailyActiveVessels }} / {{ p.avgAnchoredVessels }}</dd>
        </div>
        <div>
          <dt>峰值拥堵日</dt>
          <dd class="mono">{{ p.peakCongestionDate.slice(5) }} ({{ p.peakCongestionIndex }})</dd>
        </div>
      </dl>
    </button>
  </section>
</template>

<style scoped>
.comparison-strip {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 14px;
}

.port-slot {
  position: relative;
  overflow: hidden;
  padding: 16px 16px 14px;
  text-align: left;
  display: flex;
  flex-direction: column;
  gap: 12px;
  transition: border-color 150ms ease, box-shadow 150ms ease;
}

.port-slot:hover {
  border-color: var(--border-strong);
}

.port-slot.active {
  border-color: var(--accent-primary);
  box-shadow: 0 0 0 1px var(--accent-primary);
}

.top-rule {
  position: absolute;
  top: 0;
  left: 0;
  right: 0;
  height: 3px;
}

.slot-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.slot-head > div {
  display: flex;
  align-items: baseline;
  gap: 8px;
}

.port-name {
  font-size: 15px;
  font-weight: 600;
  color: var(--ink-primary);
}

.port-code {
  font-size: 12px;
  color: var(--ink-muted);
}

.focal-tag {
  padding: 2px 7px;
  border-radius: 4px;
  background: var(--accent-primary-soft);
  color: var(--accent-primary);
  font-size: 11px;
  font-weight: 600;
}

.index-row {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.index-main {
  display: flex;
  align-items: baseline;
  gap: 8px;
}

.index-val {
  font-size: 26px;
  font-weight: 700;
  line-height: 1.1;
}

.index-val.tone-danger {
  color: var(--status-danger);
}

.index-val.tone-warning {
  color: var(--status-warning);
}

.index-val.tone-ok {
  color: var(--status-success);
}

.index-label {
  font-size: 12px;
  color: var(--ink-muted);
}

.index-bar-track {
  height: 5px;
  background: var(--surface-subtle);
  border-radius: 999px;
  overflow: hidden;
}

.index-bar-fill {
  width: 100%;
  height: 100%;
  border-radius: 999px;
  transform-origin: left center;
  transition: transform 260ms ease;
}

.metrics-grid {
  display: grid;
  grid-template-columns: repeat(2, 1fr);
  gap: 8px 12px;
  padding-top: 8px;
  border-top: 1px solid var(--border-hairline);
}

.metrics-grid dt {
  font-size: 11px;
  color: var(--ink-muted);
}

.metrics-grid dd {
  font-size: 13px;
  font-weight: 600;
  color: var(--ink-primary);
}

@media (max-width: 980px) {
  .comparison-strip {
    grid-template-columns: 1fr;
  }
}
</style>
