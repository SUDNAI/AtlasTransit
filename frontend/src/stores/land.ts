import { defineStore } from 'pinia'
import { computed, ref } from 'vue'
import { api } from '../api'
import type {
  BucketSeconds,
  LandCorridorProfileResponse,
  LandCorridorTuple,
  LandHubProfileResponse,
  LandHubTuple,
  LandNetworkResponse,
  LandPlaybackFrame,
  LandPlaybackResponse,
  LandViewMode,
  PortCode,
} from '../types/api'
import { usePortStore } from './port'
import { useToastStore } from './toast'

export interface SelectedLandFacility {
  kind: 'corridor' | 'hub'
  code: string
}

export const useLandStore = defineStore('land', () => {
  const viewMode = ref<LandViewMode>('sea_land')
  const showHighways = ref(true)
  const showRail = ref(true)
  const showHubs = ref(true)
  const showFlowParticles = ref(true)

  const networkByPort = ref<Partial<Record<PortCode, LandNetworkResponse>>>({})
  const playbackData = ref<LandPlaybackResponse | null>(null)
  const loadingNetwork = ref(false)
  const loadingPlayback = ref(false)

  const selectedFacility = ref<SelectedLandFacility | null>(null)
  const corridorProfile = ref<LandCorridorProfileResponse | null>(null)
  const hubProfile = ref<LandHubProfileResponse | null>(null)
  const loadingProfile = ref(false)

  const currentFrameIndex = ref(0)

  const showMaritimeLayer = computed(() => viewMode.value !== 'land_only')
  const showLandLayer = computed(() => viewMode.value !== 'sea_only')

  const activeNetwork = computed(() => {
    const portStore = usePortStore()
    return networkByPort.value[portStore.activePortCode] ?? null
  })

  const currentFrame = computed<LandPlaybackFrame | null>(() => {
    const frames = playbackData.value?.frames
    if (!frames || !frames.length) return null
    const idx = Math.max(0, Math.min(frames.length - 1, currentFrameIndex.value))
    return frames[idx] ?? null
  })

  const currentCorridorMap = computed(() => {
    const map = new Map<string, LandCorridorTuple>()
    for (const row of currentFrame.value?.corridors ?? []) {
      map.set(row[0], row)
    }
    return map
  })

  const currentHubMap = computed(() => {
    const map = new Map<string, LandHubTuple>()
    for (const row of currentFrame.value?.hubs ?? []) {
      map.set(row[0], row)
    }
    return map
  })

  const liveSummary = computed(() => {
    const corrs = currentFrame.value?.corridors ?? []
    const hubs = currentFrame.value?.hubs ?? []
    const avgCongestion = corrs.length
      ? Math.round((corrs.reduce((s, r) => s + r[3], 0) / corrs.length) * 10) / 10
      : 0
    const maxQueueMin = hubs.length
      ? Math.round(Math.max(...hubs.map((h) => h[1])) * 10) / 10
      : 0
    const avgSpeedKph = corrs.length
      ? Math.round((corrs.reduce((s, r) => s + r[1], 0) / corrs.length) * 10) / 10
      : 0
    return {
      corridorCount: corrs.length,
      hubCount: hubs.length,
      avgCongestion,
      maxQueueMin,
      avgSpeedKph,
    }
  })

  async function loadNetwork(portCode?: PortCode): Promise<LandNetworkResponse | null> {
    const portStore = usePortStore()
    const target = portCode ?? portStore.activePortCode
    const cached = networkByPort.value[target]
    if (cached) return cached
    loadingNetwork.value = true
    try {
      const res = await api.getLandNetwork(target)
      networkByPort.value = { ...networkByPort.value, [target]: res }
      return res
    } catch (err) {
      useToastStore().push(err instanceof Error ? err.message : '陆路路网加载失败', 'error')
      return null
    } finally {
      loadingNetwork.value = false
    }
  }

  async function loadLandPlayback(
    portCode: PortCode,
    start: string,
    end: string,
    bucketSeconds: BucketSeconds,
  ): Promise<void> {
    loadingPlayback.value = true
    try {
      playbackData.value = await api.getLandPlayback({
        portCode,
        start,
        end,
        bucketSeconds,
      })
      currentFrameIndex.value = 0
    } catch (err) {
      useToastStore().push(err instanceof Error ? err.message : '陆路回放数据加载失败', 'error')
    } finally {
      loadingPlayback.value = false
    }
  }

  function syncFrameByEpoch(epochMs: number): void {
    const frames = playbackData.value?.frames
    if (!frames || !frames.length) return
    let bestIdx = 0
    for (let i = 0; i < frames.length; i++) {
      const ts = Date.parse(frames[i]!.ts)
      if (ts <= epochMs) bestIdx = i
      else break
    }
    if (bestIdx !== currentFrameIndex.value) {
      currentFrameIndex.value = bestIdx
    }
  }

  async function selectCorridor(code: string, start: string, end: string): Promise<void> {
    selectedFacility.value = { kind: 'corridor', code }
    corridorProfile.value = null
    hubProfile.value = null
    loadingProfile.value = true
    try {
      corridorProfile.value = await api.getLandCorridorProfile(code, start, end)
    } catch (err) {
      useToastStore().push(err instanceof Error ? err.message : '走廊运行剖面加载失败', 'error')
    } finally {
      loadingProfile.value = false
    }
  }

  async function selectHub(code: string, start: string, end: string): Promise<void> {
    selectedFacility.value = { kind: 'hub', code }
    corridorProfile.value = null
    hubProfile.value = null
    loadingProfile.value = true
    try {
      hubProfile.value = await api.getLandHubProfile(code, start, end)
    } catch (err) {
      useToastStore().push(err instanceof Error ? err.message : '场站运行剖面加载失败', 'error')
    } finally {
      loadingProfile.value = false
    }
  }

  function clearSelection(): void {
    selectedFacility.value = null
    corridorProfile.value = null
    hubProfile.value = null
  }

  return {
    viewMode,
    showHighways,
    showRail,
    showHubs,
    showFlowParticles,
    networkByPort,
    playbackData,
    loadingNetwork,
    loadingPlayback,
    selectedFacility,
    corridorProfile,
    hubProfile,
    loadingProfile,
    currentFrameIndex,
    showMaritimeLayer,
    showLandLayer,
    activeNetwork,
    currentFrame,
    currentCorridorMap,
    currentHubMap,
    liveSummary,
    loadNetwork,
    loadLandPlayback,
    syncFrameByEpoch,
    selectCorridor,
    selectHub,
    clearSelection,
  }
})
