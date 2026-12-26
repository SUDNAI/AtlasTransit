import { defineStore } from 'pinia'
import { computed, ref } from 'vue'
import { api } from '../api'
import type {
  BasemapMode,
  BucketSeconds,
  LandViewMode,
  PlaybackResponse,
  PortCode,
  VesselCategory,
  VesselDetail,
  VesselSummary,
  VesselTrackResponse,
} from '../types/api'
import { getToleranceForZoom } from '../utils/geometry'
import { usePortStore } from './port'
import { useToastStore } from './toast'

export const usePlaybackStore = defineStore('playback', () => {
  const start = ref('2024-07-01T12:00:00Z')
  const end = ref('2024-07-01T15:00:00Z')
  const bucketSeconds = ref<BucketSeconds>(300)
  const selectedCategories = ref<VesselCategory[]>([])
  const minSog = ref<number | undefined>(undefined)
  const maxSog = ref<number | undefined>(undefined)

  const playbackData = ref<PlaybackResponse | null>(null)
  const loadingPlayback = ref(false)
  const playbackError = ref('')

  // Search
  const searchQuery = ref('')
  const searchResults = ref<VesselSummary[]>([])
  const searchingVessels = ref(false)

  // Selected vessel & track
  const selectedMmsi = ref<number | null>(null)
  const selectedVessel = ref<VesselDetail | null>(null)
  const vesselTrack = ref<VesselTrackResponse | null>(null)
  const loadingVessel = ref(false)
  const lastFetchedZoomTier = ref<number>(11)

  // Layer visibility & shell state
  const showZones = ref(true)
  const showTrails = ref(true)
  const showGeofences = ref(true)
  const bottleneckFocus = ref(false)
  const hideStationaryVessels = ref(false)
  const basemapMode = ref<BasemapMode>('ocean')
  const showBasemapLabels = ref(true)
  const sidebarCollapsed = ref(typeof window !== 'undefined' && window.innerWidth <= 900)
  const portSwitchTrigger = ref<{ portCode: PortCode; seq: number } | null>(null)
  const viewModeTrigger = ref<{ mode: LandViewMode; seq: number } | null>(null)

  function requestPortSwitch(portCode: PortCode): void {
    portSwitchTrigger.value = {
      portCode,
      seq: (portSwitchTrigger.value?.seq ?? 0) + 1,
    }
  }

  function requestViewMode(mode: LandViewMode): void {
    viewModeTrigger.value = {
      mode,
      seq: (viewModeTrigger.value?.seq ?? 0) + 1,
    }
  }

  const totalFrames = computed(() => playbackData.value?.frames.length ?? 0)
  const loadedVesselCount = computed(() => Object.keys(playbackData.value?.vessels ?? {}).length)
  const lastLoadedAt = ref<string | null>(null)

  async function loadPlayback(portCode?: PortCode): Promise<void> {
    const portStore = usePortStore()
    const targetPort = portCode ?? portStore.activePortCode
    loadingPlayback.value = true
    playbackError.value = ''
    try {
      playbackData.value = await api.getPlayback({
        portCode: targetPort,
        start: start.value,
        end: end.value,
        bucketSeconds: bucketSeconds.value,
        categories: selectedCategories.value.length ? selectedCategories.value : undefined,
        minSog: minSog.value,
        maxSog: maxSog.value,
      })
      lastLoadedAt.value = new Date().toLocaleTimeString('zh-CN', { hour12: false })
    } catch (err) {
      const msg = err instanceof Error ? err.message : '回放数据加载失败'
      playbackError.value = msg
      useToastStore().push(msg, 'error')
    } finally {
      loadingPlayback.value = false
    }
  }

  async function searchVessels(portCode?: PortCode): Promise<void> {
    const portStore = usePortStore()
    searchingVessels.value = true
    try {
      const res = await api.searchVessels({
        q: searchQuery.value || undefined,
        portCode: portCode ?? portStore.activePortCode,
        category: selectedCategories.value.length === 1 ? selectedCategories.value[0] : undefined,
        page: 1,
        size: 30,
      })
      searchResults.value = res.items
    } catch {
      searchResults.value = []
    } finally {
      searchingVessels.value = false
    }
  }

  async function selectVessel(mmsi: number, zoom = 11.5): Promise<void> {
    const portStore = usePortStore()
    selectedMmsi.value = mmsi
    loadingVessel.value = true
    lastFetchedZoomTier.value = getToleranceForZoom(zoom)
    try {
      const [detail, track] = await Promise.all([
        api.getVessel(mmsi),
        api.getVesselTrack(mmsi, {
          start: start.value,
          end: end.value,
          portCode: portStore.activePortCode,
          zoom,
        }),
      ])
      selectedVessel.value = detail
      vesselTrack.value = track
    } catch (err) {
      useToastStore().push(err instanceof Error ? err.message : '船舶档案读取失败', 'error')
    } finally {
      loadingVessel.value = false
    }
  }

  async function refreshTrackForZoom(zoom: number): Promise<void> {
    if (!selectedMmsi.value) return
    const nextTol = getToleranceForZoom(zoom)
    if (nextTol === lastFetchedZoomTier.value) return
    lastFetchedZoomTier.value = nextTol
    const portStore = usePortStore()
    try {
      vesselTrack.value = await api.getVesselTrack(selectedMmsi.value, {
        start: start.value,
        end: end.value,
        portCode: portStore.activePortCode,
        zoom,
      })
    } catch {
      // Keep current track on transient zoom error
    }
  }

  function clearSelectedVessel(): void {
    selectedMmsi.value = null
    selectedVessel.value = null
    vesselTrack.value = null
  }

  function toggleCategory(cat: VesselCategory): void {
    if (selectedCategories.value.includes(cat)) {
      selectedCategories.value = selectedCategories.value.filter((c) => c !== cat)
    } else {
      selectedCategories.value = [...selectedCategories.value, cat]
    }
  }

  return {
    start,
    end,
    bucketSeconds,
    selectedCategories,
    minSog,
    maxSog,
    playbackData,
    loadingPlayback,
    playbackError,
    searchQuery,
    searchResults,
    searchingVessels,
    selectedMmsi,
    selectedVessel,
    vesselTrack,
    loadingVessel,
    showZones,
    showTrails,
    showGeofences,
    bottleneckFocus,
    hideStationaryVessels,
    basemapMode,
    showBasemapLabels,
    sidebarCollapsed,
    portSwitchTrigger,
    viewModeTrigger,
    requestPortSwitch,
    requestViewMode,
    totalFrames,
    loadedVesselCount,
    lastLoadedAt,
    loadPlayback,
    searchVessels,
    selectVessel,
    refreshTrackForZoom,
    clearSelectedVessel,
    toggleCategory,
  }
})
