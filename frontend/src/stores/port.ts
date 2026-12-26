import { defineStore } from 'pinia'
import { computed, ref } from 'vue'
import { api } from '../api'
import type { PortCode, PortMetadata, PortZonesCollection } from '../types/api'

export const usePortStore = defineStore('port', () => {
  const ports = ref<PortMetadata[]>([])
  const activePortCode = ref<PortCode>('USLAX')
  const zonesByPort = ref<Partial<Record<PortCode, PortZonesCollection>>>({})
  const loadingPorts = ref(false)
  const loadingZones = ref(false)
  const error = ref('')

  const activePort = computed(() => {
    return ports.value.find((p) => p.portCode === activePortCode.value) ?? ports.value[0] ?? null
  })

  const activeZones = computed<PortZonesCollection | null>(() => {
    return zonesByPort.value[activePortCode.value] ?? null
  })

  async function fetchPorts(): Promise<void> {
    loadingPorts.value = true
    error.value = ''
    try {
      ports.value = await api.getPorts()
      if (ports.value.length && !ports.value.some((p) => p.portCode === activePortCode.value)) {
        activePortCode.value = ports.value[0]!.portCode
      }
    } catch (err) {
      error.value = err instanceof Error ? err.message : '港区元数据加载失败'
    } finally {
      loadingPorts.value = false
    }
  }

  async function fetchZones(portCode: PortCode): Promise<PortZonesCollection | null> {
    if (zonesByPort.value[portCode]) {
      return zonesByPort.value[portCode]!
    }
    loadingZones.value = true
    try {
      const col = await api.getPortZones(portCode)
      zonesByPort.value = { ...zonesByPort.value, [portCode]: col }
      return col
    } finally {
      loadingZones.value = false
    }
  }

  function setActivePort(portCode: PortCode): void {
    activePortCode.value = portCode
  }

  return {
    ports,
    activePortCode,
    activePort,
    activeZones,
    zonesByPort,
    loadingPorts,
    loadingZones,
    error,
    fetchPorts,
    fetchZones,
    setActivePort,
  }
})
