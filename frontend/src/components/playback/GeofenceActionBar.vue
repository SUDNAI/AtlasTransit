<script setup lang="ts">
import { Check, PlayCircle, RotateCcw, X } from 'lucide-vue-next'
import { ref } from 'vue'
import type { GeoJsonPolygonGeometry } from '../../types/api'

const props = defineProps<{
  isDrawing: boolean
  vertexCount: number
  areaSqKm: number
  finishedGeometry: GeoJsonPolygonGeometry | null
  saving: boolean
}>()

const emit = defineEmits<{
  (e: 'undo'): void
  (e: 'finish'): void
  (e: 'cancel'): void
  (e: 'save', payload: { name: string; description: string }): void
  (e: 'saveAndScan', payload: { name: string; description: string }): void
}>()

const name = ref('')
const description = ref('')

function submitSave(andScan: boolean): void {
  const finalName = name.value.trim() || `自定义围栏 ${new Date().toISOString().slice(11, 16)}Z`
  const payload = {
    name: finalName,
    description: description.value.trim(),
  }
  if (andScan) {
    emit('saveAndScan', payload)
  } else {
    emit('save', payload)
  }
  name.value = ''
  description.value = ''
}
</script>

<template>
  <div v-if="props.isDrawing" class="geofence-bar panel">
    <template v-if="!props.finishedGeometry">
      <div class="bar-info">
        <span class="bar-title">电子围栏绘制模式</span>
        <span class="bar-hint">
          单击地图放置顶点（已选 <strong class="mono">{{ props.vertexCount }}</strong> 个 · 约
          <strong class="mono">{{ props.areaSqKm }}</strong> km²），双击或点击起点完成闭合
        </span>
      </div>
      <div class="bar-actions">
        <button
          type="button"
          class="btn btn-sm"
          :disabled="props.vertexCount === 0"
          @click="emit('undo')"
        >
          <RotateCcw :size="13" />
          <span>撤销顶点</span>
        </button>
        <button
          type="button"
          class="btn btn-primary btn-sm"
          :disabled="props.vertexCount < 3"
          @click="emit('finish')"
        >
          <Check :size="13" />
          <span>闭合多边形</span>
        </button>
        <button type="button" class="btn btn-sm" @click="emit('cancel')">
          <X :size="13" />
          <span>取消</span>
        </button>
      </div>
    </template>

    <template v-else>
      <div class="save-form">
        <div class="save-meta">
          <span class="bar-title">多边形已闭合</span>
          <span class="mono area-badge">
            {{ props.finishedGeometry.coordinates[0]!.length }} 顶点 · {{ props.areaSqKm }} km²
          </span>
        </div>
        <div class="save-inputs">
          <input
            v-model="name"
            type="text"
            class="field-input"
            placeholder="围栏名称（如：外防波堤入口待泊区）"
          />
          <input
            v-model="description"
            type="text"
            class="field-input"
            placeholder="备注说明（可选）"
          />
        </div>
        <div class="bar-actions">
          <button type="button" class="btn btn-sm" :disabled="props.saving" @click="submitSave(false)">
            仅保存围栏
          </button>
          <button
            type="button"
            class="btn btn-primary btn-sm"
            :disabled="props.saving"
            @click="submitSave(true)"
          >
            <PlayCircle :size="13" />
            <span>{{ props.saving ? '提交中...' : '保存并发起空间扫描' }}</span>
          </button>
          <button type="button" class="btn btn-sm" @click="emit('cancel')">放弃</button>
        </div>
      </div>
    </template>
  </div>
</template>

<style scoped>
.geofence-bar {
  position: absolute;
  top: 12px;
  left: 50%;
  transform: translateX(-50%);
  width: min(680px, calc(100% - 32px));
  padding: 10px 14px;
  box-shadow: var(--shadow-floating);
  z-index: 22;
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.bar-info {
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.bar-title {
  font-size: 13px;
  font-weight: 600;
  color: var(--ink-primary);
}

.bar-hint {
  font-size: 12px;
  color: var(--ink-secondary);
}

.bar-actions {
  display: flex;
  align-items: center;
  gap: 6px;
  flex-wrap: wrap;
}

.save-form {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.save-meta {
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.area-badge {
  font-size: 12px;
  color: var(--accent-primary);
  font-weight: 600;
}

.save-inputs {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 8px;
}

@media (max-width: 640px) {
  .save-inputs {
    grid-template-columns: 1fr;
  }
}
</style>
