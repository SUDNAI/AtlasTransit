<script setup lang="ts">
import { Pause, Play, SkipBack, SkipForward } from 'lucide-vue-next'
import { computed } from 'vue'
import type { InterpolatedStats } from '../../composables/usePlaybackInterpolation'
import { formatPortLocalTime, formatUtcTimestamp } from '../../utils/format'

const props = defineProps<{
  isPlaying: boolean
  speedMultiplier: 1 | 2 | 5 | 15
  currentEpochMs: number
  startEpochMs: number
  endEpochMs: number
  currentFrameIndex: number
  totalFrames: number
  bucketSeconds: number
  timezone: string
  stats: InterpolatedStats
}>()

const emit = defineEmits<{
  (e: 'togglePlay'): void
  (e: 'step', delta: number): void
  (e: 'seekEpoch', epochMs: number): void
  (e: 'setSpeed', mult: 1 | 2 | 5 | 15): void
}>()

const speeds: Array<1 | 2 | 5 | 15> = [1, 2, 5, 15]

const sliderValue = computed(() => {
  if (props.endEpochMs <= props.startEpochMs) return 0
  return Math.round(((props.currentEpochMs - props.startEpochMs) / (props.endEpochMs - props.startEpochMs)) * 1000)
})

function onScrub(event: Event): void {
  const raw = Number((event.target as HTMLInputElement).value)
  const targetMs = props.startEpochMs + ((props.endEpochMs - props.startEpochMs) * raw) / 1000
  emit('seekEpoch', targetMs)
}
</script>

<template>
  <div class="timeline-deck panel">
    <div class="deck-top">
      <div class="transport-group">
        <button
          type="button"
          class="btn btn-icon btn-sm"
          title="上一时间桶"
          aria-label="上一时间桶"
          :disabled="props.totalFrames === 0"
          @click="emit('step', -1)"
        >
          <SkipBack :size="14" />
        </button>
        <button
          type="button"
          class="btn btn-primary btn-sm play-btn"
          :disabled="props.totalFrames < 2"
          @click="emit('togglePlay')"
        >
          <Pause v-if="props.isPlaying" :size="14" />
          <Play v-else :size="14" />
          <span>{{ props.isPlaying ? '暂停' : '播放' }}</span>
        </button>
        <button
          type="button"
          class="btn btn-icon btn-sm"
          title="下一时间桶"
          aria-label="下一时间桶"
          :disabled="props.totalFrames === 0"
          @click="emit('step', 1)"
        >
          <SkipForward :size="14" />
        </button>

        <div class="speed-group" role="group" aria-label="回放倍速">
          <button
            v-for="s in speeds"
            :key="s"
            type="button"
            class="speed-btn mono"
            :class="{ active: props.speedMultiplier === s }"
            @click="emit('setSpeed', s)"
          >
            {{ s }}×
          </button>
        </div>
      </div>

      <div class="clock-readout">
        <span class="local-clock-primary mono">{{ formatPortLocalTime(props.currentEpochMs, props.timezone) }} 港时</span>
        <span class="utc-clock-sub mono">{{ formatUtcTimestamp(props.currentEpochMs).slice(11, 16) }} UTC</span>
      </div>

      <div class="vessel-counters">
        <span class="counter-item">
          在港 <strong class="mono">{{ props.stats.activeCount }}</strong>
        </span>
        <span class="counter-sep secondary-counter">·</span>
        <span class="counter-item secondary-counter">
          航行 <strong class="mono moving">{{ props.stats.movingCount }}</strong>
        </span>
        <span class="counter-sep secondary-counter">·</span>
        <span class="counter-item secondary-counter">
          锚泊 <strong class="mono anchored">{{ props.stats.anchoredCount }}</strong>
        </span>
        <span class="counter-sep">·</span>
        <span class="frame-idx mono">帧 {{ props.totalFrames ? props.currentFrameIndex + 1 : 0 }}/{{ props.totalFrames }}</span>
      </div>
    </div>

    <div class="scrubber-row">
      <span class="bound-label mono">{{ formatUtcTimestamp(props.startEpochMs).slice(11, 16) }}Z</span>
      <input
        type="range"
        min="0"
        max="1000"
        :value="sliderValue"
        class="scrubber-input"
        aria-label="回放时间轴"
        :disabled="props.totalFrames < 2"
        @input="onScrub"
      />
      <span class="bound-label mono">{{ formatUtcTimestamp(props.endEpochMs).slice(11, 16) }}Z</span>
    </div>
  </div>
</template>

<style scoped>
.timeline-deck {
  position: absolute;
  left: 16px;
  right: 16px;
  bottom: 14px;
  max-width: 920px;
  margin: 0 auto;
  padding: 10px 14px 9px;
  box-shadow: var(--shadow-floating);
  z-index: 15;
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.deck-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
}

.transport-group {
  display: flex;
  align-items: center;
  gap: 6px;
}

.play-btn {
  min-width: 72px;
}

.speed-group {
  display: inline-flex;
  border: 1px solid var(--border-strong);
  border-radius: var(--radius-sm);
  overflow: hidden;
  margin-left: 4px;
}

.speed-btn {
  height: 28px;
  padding: 0 8px;
  border: none;
  border-right: 1px solid var(--border-hairline);
  background: var(--surface-panel);
  color: var(--ink-secondary);
  font-size: 11.5px;
}

.speed-btn:last-child {
  border-right: none;
}

.speed-btn.active {
  background: var(--surface-topbar);
  color: #FFFFFF;
}

.clock-readout {
  display: flex;
  align-items: baseline;
  gap: 8px;
}

.local-clock-primary {
  font-size: 13px;
  font-weight: 600;
  color: var(--ink-primary);
  white-space: nowrap;
}

.utc-clock-sub {
  font-size: 11px;
  color: var(--ink-muted);
  white-space: nowrap;
}

.vessel-counters {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 12px;
  color: var(--ink-secondary);
}

.counter-item strong {
  color: var(--ink-primary);
}

.counter-item strong.moving {
  color: var(--accent-primary);
}

.counter-item strong.anchored {
  color: #9A5B06;
}

.counter-sep {
  color: var(--border-strong);
}

.frame-idx {
  font-size: 11.5px;
  color: var(--ink-muted);
}

.scrubber-row {
  display: flex;
  align-items: center;
  gap: 10px;
}

.bound-label {
  font-size: 11px;
  color: var(--ink-muted);
}

.scrubber-input {
  flex: 1;
  height: 6px;
  accent-color: var(--accent-primary);
  cursor: pointer;
}

@media (max-width: 1120px) {
  .timeline-deck {
    left: 10px;
    right: 10px;
    bottom: 10px;
    padding: 8px 10px;
    gap: 6px;
  }
  .deck-top {
    gap: 6px 10px;
  }
  .secondary-counter {
    display: none;
  }
}

@media (max-width: 640px) {
  .speed-group {
    margin-left: 0;
  }
  .utc-clock-sub {
    display: none;
  }
}
</style>
