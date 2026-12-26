<script setup lang="ts">
import { type GeoJSONSource, Map as MapLibreMap, ScaleControl, setWorkerUrl } from 'maplibre-gl'
import maplibreWorkerUrl from 'maplibre-gl/dist/maplibre-gl-worker.mjs?url'
import 'maplibre-gl/dist/maplibre-gl.css'
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import GeofenceActionBar from '../components/playback/GeofenceActionBar.vue'
import LandFacilityDrawer from '../components/playback/LandFacilityDrawer.vue'
import MapRightRail from '../components/playback/MapRightRail.vue'
import PlaybackSidebar, { type ExploreScenario } from '../components/playback/PlaybackSidebar.vue'
import PlaybackTimeline from '../components/playback/PlaybackTimeline.vue'
import VesselDetailDrawer from '../components/playback/VesselDetailDrawer.vue'
import { useGeofenceDrawer, type DrawerGeoJson } from '../composables/useGeofenceDrawer'
import { useLandPlaybackLayer, type MapFocusState } from '../composables/useLandPlaybackLayer'
import {
  usePlaybackInterpolation,
  type GeoJsonFeatureCollection,
} from '../composables/usePlaybackInterpolation'
import { useAuthStore } from '../stores/auth'
import { useLandStore } from '../stores/land'
import { usePlaybackStore } from '../stores/playback'
import { usePortStore } from '../stores/port'
import { useThemeStore } from '../stores/theme'
import { useToastStore } from '../stores/toast'
import { useWorkspaceStore } from '../stores/workspace'
import type { BucketSeconds, LandViewMode, PortCode } from '../types/api'
import { registerAllPixelSprites } from '../utils/pixelSprites'
import { registerVesselIcons } from '../utils/vesselIcons'

const route = useRoute()
const router = useRouter()
const portStore = usePortStore()
const playbackStore = usePlaybackStore()
const landStore = useLandStore()
const authStore = useAuthStore()
const themeStore = useThemeStore()
const workspaceStore = useWorkspaceStore()
const toastStore = useToastStore()
const landLayer = useLandPlaybackLayer()

const SIDEBAR_WIDTH_KEY = 'atlastransit_sidebar_width'
const DEFAULT_SIDEBAR_WIDTH = 300
const MIN_SIDEBAR_WIDTH = 260
const MAX_SIDEBAR_WIDTH = 440

function readInitialSidebarWidth(): number {
  if (typeof window === 'undefined') return DEFAULT_SIDEBAR_WIDTH
  const raw = Number(localStorage.getItem(SIDEBAR_WIDTH_KEY))
  if (Number.isFinite(raw) && raw >= MIN_SIDEBAR_WIDTH && raw <= MAX_SIDEBAR_WIDTH) {
    return raw
  }
  return DEFAULT_SIDEBAR_WIDTH
}

const mapEl = ref<HTMLElement | null>(null)
const sidebarWidth = ref(readInitialSidebarWidth())
const isResizingSidebar = ref(false)
const mapReady = ref(false)
const savingGeofence = ref(false)
const cursorCoords = ref<{ lon: number; lat: number } | null>(null)
const currentZoom = ref(11.5)
const liveSelectedReadout = ref<{ sog: number | null; cog: number | null }>({ sog: null, cog: null })

setWorkerUrl(`${maplibreWorkerUrl}${maplibreWorkerUrl.includes('?') ? '&' : '?'}v=2`)

// Non-reactive MapLibre instance
let map: MapLibreMap | null = null

const EMPTY_FC: GeoJsonFeatureCollection = { type: 'FeatureCollection', features: [] }

function updateMapSource(sourceId: string, data: unknown): void {
  if (!map || !mapReady.value) return
  const src = map.getSource(sourceId) as GeoJSONSource | undefined
  src?.setData(data as never)
}

const interpolation = usePlaybackInterpolation((movingVessels, stationaryVessels, wakes) => {
  updateMapSource('ais-vessels-moving', movingVessels)
  updateMapSource('ais-vessels-stationary', stationaryVessels)
  updateMapSource('ais-wakes', playbackStore.showTrails ? wakes : EMPTY_FC)
  if (playbackStore.selectedMmsi !== null) {
    const match =
      movingVessels.features.find((f) => f.properties.mmsi === playbackStore.selectedMmsi) ??
      stationaryVessels.features.find((f) => f.properties.mmsi === playbackStore.selectedMmsi)
    if (match) {
      liveSelectedReadout.value = {
        sog: (match.properties.sog as number | null) ?? null,
        cog: (match.properties.cog as number | null) ?? null,
      }
    }
  }
})

const mapFocusState = computed<MapFocusState>(() => {
  if (playbackStore.selectedMmsi !== null) {
    return {
      bottleneckFocus: playbackStore.bottleneckFocus,
      selectedKind: 'vessel',
      selectedCode: String(playbackStore.selectedMmsi),
      linkedZoneCode: null,
    }
  }
  if (landStore.selectedFacility?.kind === 'corridor') {
    return {
      bottleneckFocus: playbackStore.bottleneckFocus,
      selectedKind: 'corridor',
      selectedCode: landStore.selectedFacility.code,
      linkedZoneCode: null,
    }
  }
  if (landStore.selectedFacility?.kind === 'hub') {
    const hubFeat = landStore.activeNetwork?.hubs.features.find(
      (h) => h.properties.hubCode === landStore.selectedFacility?.code,
    )
    return {
      bottleneckFocus: playbackStore.bottleneckFocus,
      selectedKind: 'hub',
      selectedCode: landStore.selectedFacility.code,
      linkedZoneCode: hubFeat?.properties.linkedZoneCode ?? null,
    }
  }
  return {
    bottleneckFocus: playbackStore.bottleneckFocus,
    selectedKind: 'none',
    selectedCode: null,
    linkedZoneCode: null,
  }
})

const drawer = useGeofenceDrawer((fc: DrawerGeoJson) => {
  updateMapSource('geofence-draft', fc)
})

const activeTimezone = computed(() => portStore.activePort?.timezone ?? 'America/Los_Angeles')

function syncZonesLayer(): void {
  if (!map || !mapReady.value) return
  const zones = portStore.activeZones ?? EMPTY_FC
  updateMapSource('port-zones', zones)
  const vis = playbackStore.showZones && landStore.showMaritimeLayer ? 'visible' : 'none'
  for (const id of ['zone-fill', 'zone-outline']) {
    if (map.getLayer(id)) map.setLayoutProperty(id, 'visibility', vis)
  }
}

function syncMaritimeVisibility(): void {
  if (!map || !mapReady.value) return
  const vis = landStore.showMaritimeLayer ? 'visible' : 'none'
  for (const id of ['ais-vessels-moving-layer', 'ais-vessel-selected-ring', 'ais-wakes-layer']) {
    if (map.getLayer(id)) map.setLayoutProperty(id, 'visibility', vis)
  }
  const stVis = landStore.showMaritimeLayer && !playbackStore.hideStationaryVessels ? 'visible' : 'none'
  for (const id of ['ais-stationary-heat', 'ais-vessels-stationary-layer']) {
    if (map.getLayer(id)) map.setLayoutProperty(id, 'visibility', stVis)
  }
  syncZonesLayer()
}

function syncLandLayers(): void {
  if (!map || !mapReady.value) return
  landLayer.applyVisibility(map, {
    showLand: landStore.showLandLayer,
    showHighways: landStore.showHighways,
    showRail: landStore.showRail,
    showHubs: landStore.showHubs,
    showParticles: landStore.showFlowParticles,
  })
  landLayer.updateData(
    map,
    landStore.activeNetwork,
    landStore.currentCorridorMap,
    landStore.currentHubMap,
    landStore.selectedFacility?.code ?? null,
    mapFocusState.value,
  )
}

function syncSpotlightPaint(): void {
  if (!map || !mapReady.value) return
  const focus = mapFocusState.value
  const isPixel = themeStore.isPixel
  const isDark = playbackStore.basemapMode === 'dark' || playbackStore.basemapMode === 'satellite'
  const isSpotlighting = focus.selectedKind !== 'none'

  // 1. Moving vessel hero opacity (smooth speed ramp in normal mode)
  if (map.getLayer('ais-vessels-moving-layer')) {
    if (focus.selectedKind === 'vessel') {
      map.setPaintProperty('ais-vessels-moving-layer', 'icon-opacity', [
        'case',
        ['==', ['get', 'selected'], true],
        1,
        0.2,
      ])
    } else if (focus.selectedKind === 'corridor' || focus.selectedKind === 'hub') {
      map.setPaintProperty('ais-vessels-moving-layer', 'icon-opacity', 0.24)
    } else if (focus.bottleneckFocus) {
      map.setPaintProperty('ais-vessels-moving-layer', 'icon-opacity', [
        'match',
        ['get', 'vesselCategory'],
        ['CARGO', 'TANKER', 'TUG_SERVICE'],
        ['coalesce', ['get', 'motionOpacity'], 1],
        0.26,
      ])
    } else {
      map.setPaintProperty('ais-vessels-moving-layer', 'icon-opacity', ['coalesce', ['get', 'motionOpacity'], 1])
    }
  }

  // 2. Stationary unclustered vessels: continuous smooth zoom cross-fade (no pop threshold)
  if (map.getLayer('ais-vessels-stationary-layer')) {
    map.setPaintProperty(
      'ais-vessels-stationary-layer',
      'icon-opacity',
      isSpotlighting || focus.bottleneckFocus
        ? ['interpolate', ['linear'], ['zoom'], 10.6, 0.06, 12.8, 0.16]
        : ['interpolate', ['linear'], ['zoom'], 10.6, 0.14, 11.8, 0.36, 12.8, 0.54],
    )
  }

  // 3. Wakes opacity
  if (map.getLayer('ais-wakes-layer')) {
    if (focus.selectedKind === 'vessel') {
      map.setPaintProperty('ais-wakes-layer', 'line-opacity', [
        'case',
        ['==', ['get', 'selected'], true],
        0.85,
        0.1,
      ])
    } else if (focus.selectedKind === 'corridor' || focus.selectedKind === 'hub') {
      map.setPaintProperty('ais-wakes-layer', 'line-opacity', 0.12)
    } else if (focus.bottleneckFocus) {
      map.setPaintProperty('ais-wakes-layer', 'line-opacity', 0.28)
    } else {
      map.setPaintProperty('ais-wakes-layer', 'line-opacity', 0.48)
    }
  }

  // 4. Stationary anchorage density heatmap underlay (sits softly under docks/cranes/ships)
  if (map.getLayer('ais-stationary-heat')) {
    const heatColor =
      focus.bottleneckFocus && !isSpotlighting
        ? [
            'interpolate',
            ['linear'],
            ['heatmap-density'],
            0, 'rgba(217, 138, 26, 0)',
            0.25, 'rgba(245, 198, 92, 0.12)',
            0.55, 'rgba(232, 169, 52, 0.36)',
            0.80, 'rgba(217, 138, 26, 0.54)',
            1, 'rgba(196, 114, 18, 0.68)',
          ]
        : isPixel
          ? [
              'interpolate',
              ['linear'],
              ['heatmap-density'],
              0, 'rgba(26, 101, 158, 0)',
              0.22, 'rgba(59, 138, 184, 0.16)',
              0.50, 'rgba(26, 127, 166, 0.34)',
              0.78, 'rgba(26, 101, 158, 0.52)',
              1, 'rgba(22, 74, 118, 0.66)',
            ]
          : isDark
            ? [
                'interpolate',
                ['linear'],
                ['heatmap-density'],
                0, 'rgba(56, 189, 248, 0)',
                0.22, 'rgba(56, 189, 248, 0.14)',
                0.50, 'rgba(14, 165, 233, 0.30)',
                0.78, 'rgba(56, 189, 248, 0.48)',
                1, 'rgba(125, 211, 252, 0.62)',
              ]
            : [
                'interpolate',
                ['linear'],
                ['heatmap-density'],
                0, 'rgba(14, 116, 144, 0)',
                0.22, 'rgba(56, 152, 184, 0.14)',
                0.50, 'rgba(14, 116, 144, 0.30)',
                0.78, 'rgba(11, 93, 122, 0.48)',
                1, 'rgba(15, 68, 98, 0.62)',
              ]
    map.setPaintProperty('ais-stationary-heat', 'heatmap-color', heatColor as never)
    map.setPaintProperty(
      'ais-stationary-heat',
      'heatmap-opacity',
      isSpotlighting
        ? ['interpolate', ['linear'], ['zoom'], 9, 0.18, 12, 0.12, 13.6, 0.04]
        : focus.bottleneckFocus
          ? ['interpolate', ['linear'], ['zoom'], 9, 0.85, 11.5, 0.72, 12.8, 0.34, 13.8, 0.10]
          : ['interpolate', ['linear'], ['zoom'], 9, 0.72, 11.5, 0.56, 12.6, 0.22, 13.6, 0.06],
    )
  }

  // 5. Port zones: Hub <-> Berth linkage & Anchorage bottleneck highlight
  if (map.getLayer('zone-fill') && map.getLayer('zone-outline')) {
    if (focus.selectedKind === 'hub' && focus.linkedZoneCode) {
      map.setPaintProperty('zone-fill', 'fill-opacity', [
        'case',
        ['==', ['get', 'zoneCode'], focus.linkedZoneCode],
        0.28,
        0.02,
      ])
      map.setPaintProperty('zone-outline', 'line-width', [
        'case',
        ['==', ['get', 'zoneCode'], focus.linkedZoneCode],
        3.0,
        1.0,
      ])
      map.setPaintProperty('zone-outline', 'line-opacity', [
        'case',
        ['==', ['get', 'zoneCode'], focus.linkedZoneCode],
        1.0,
        0.25,
      ])
    } else if (focus.bottleneckFocus && !isSpotlighting) {
      map.setPaintProperty('zone-fill', 'fill-opacity', [
        'match',
        ['get', 'zoneType'],
        'ANCHORAGE',
        0.16,
        'BERTH_AREA',
        0.06,
        0.01,
      ])
      map.setPaintProperty('zone-outline', 'line-width', [
        'match',
        ['get', 'zoneType'],
        'ANCHORAGE',
        2.2,
        1.2,
      ])
      map.setPaintProperty('zone-outline', 'line-opacity', [
        'match',
        ['get', 'zoneType'],
        'ANCHORAGE',
        0.95,
        0.35,
      ])
    } else {
      map.setPaintProperty('zone-fill', 'fill-opacity', [
        'match',
        ['get', 'zoneType'],
        'ANCHORAGE',
        isDark ? 0.12 : 0.08,
        'BERTH_AREA',
        isDark ? 0.14 : 0.10,
        0.01,
      ])
      map.setPaintProperty('zone-outline', 'line-width', [
        'match',
        ['get', 'zoneType'],
        'PORT_BOUNDARY',
        1.5,
        1.4,
      ])
      map.setPaintProperty('zone-outline', 'line-opacity', 1)
    }
  }
}

function fitHinterlandBounds(): void {
  const b = landStore.activeNetwork?.hinterlandBounds
  if (!map) return
  if (b && b.west !== undefined && b.south !== undefined && b.east !== undefined && b.north !== undefined) {
    map.fitBounds(
      [
        [b.west, b.south],
        [b.east, b.north],
      ],
      { padding: { top: 44, bottom: 104, left: 44, right: 44 }, duration: 550 },
    )
    return
  }
  fitToActivePort()
}

function fitPreferredBounds(): void {
  if (landStore.viewMode === 'sea_only') {
    fitToActivePort()
  } else {
    fitHinterlandBounds()
  }
}

function syncGeofencesLayer(): void {
  if (!map || !mapReady.value) return
  const features = workspaceStore.geofences
    .filter((g) => g.portCode === portStore.activePortCode)
    .map((g) => ({
      type: 'Feature',
      id: g.id,
      geometry: g.geometry,
      properties: { id: g.id, name: g.name, areaSqKm: g.areaSqKm },
    }))
  updateMapSource('user-geofences', { type: 'FeatureCollection', features })
  const vis = playbackStore.showGeofences ? 'visible' : 'none'
  for (const id of ['geofence-fill', 'geofence-outline']) {
    if (map.getLayer(id)) map.setLayoutProperty(id, 'visibility', vis)
  }
}

function syncSelectedTrackLayer(): void {
  if (!map || !mapReady.value) return
  const track = playbackStore.vesselTrack
  if (!track) {
    updateMapSource('selected-track', EMPTY_FC)
    return
  }
  updateMapSource('selected-track', {
    type: 'FeatureCollection',
    features: [track.trackGeoJson],
  })
}

function syncBasemapLayer(): void {
  if (!map || !mapReady.value) return
  const mode = playbackStore.basemapMode
  const showLabels = playbackStore.showBasemapLabels
  const isPixel = themeStore.isPixel
  const isDark = mode === 'dark' || mode === 'satellite'

  const bgColors: Record<typeof mode, string> = isPixel
    ? {
        ocean: '#3B8AB8',
        light: '#E9DFC6',
        dark: '#16263D',
        satellite: '#102033',
      }
    : {
        ocean: '#C8DCEB',
        light: '#EAECEF',
        dark: '#1A222C',
        satellite: '#101A24',
      }
  if (map.getLayer('ocean-bg')) {
    map.setPaintProperty('ocean-bg', 'background-color', bgColors[mode])
  }

  for (const m of ['ocean', 'light', 'dark', 'satellite'] as const) {
    const active = m === mode
    const baseId = `basemap-${m}-base`
    if (map.getLayer(baseId)) {
      map.setLayoutProperty(baseId, 'visibility', active ? 'visible' : 'none')
      map.setPaintProperty(baseId, 'raster-resampling', isPixel ? 'nearest' : 'linear')
      if (m === 'satellite') {
        map.setPaintProperty(baseId, 'raster-saturation', isPixel ? 0.22 : -0.1)
        map.setPaintProperty(baseId, 'raster-contrast', isPixel ? 0.16 : 0)
        map.setPaintProperty(baseId, 'raster-brightness-max', isPixel ? 0.90 : 0.84)
      } else if (m === 'dark') {
        map.setPaintProperty(baseId, 'raster-saturation', isPixel ? 0.25 : 0)
        map.setPaintProperty(baseId, 'raster-contrast', isPixel ? 0.18 : 0)
      } else {
        map.setPaintProperty(baseId, 'raster-saturation', isPixel ? 0.34 : 0)
        map.setPaintProperty(baseId, 'raster-contrast', isPixel ? 0.14 : 0)
        map.setPaintProperty(baseId, 'raster-brightness-max', isPixel ? 0.96 : 1)
      }
    }
    if (map.getLayer(`basemap-${m}-ref`)) {
      map.setLayoutProperty(
        `basemap-${m}-ref`,
        'visibility',
        active && showLabels ? 'visible' : 'none',
      )
      map.setPaintProperty(`basemap-${m}-ref`, 'raster-resampling', isPixel ? 'nearest' : 'linear')
    }
  }

  // Adaptive contrast styling for maritime overlays on dark/satellite vs light/ocean basemaps
  if (map.getLayer('zone-outline')) {
    map.setPaintProperty('zone-outline', 'line-color', [
      'match',
      ['get', 'zoneType'],
      'ANCHORAGE',
      isDark ? '#FBBF24' : '#B86E08',
      'BERTH_AREA',
      isDark ? '#38BDF8' : '#0B5D7A',
      isDark ? '#94A3B8' : '#4B6884',
    ])
  }
  if (map.getLayer('zone-fill')) {
    map.setPaintProperty('zone-fill', 'fill-opacity', [
      'match',
      ['get', 'zoneType'],
      'ANCHORAGE',
      isDark ? 0.12 : 0.08,
      'BERTH_AREA',
      isDark ? 0.14 : 0.10,
      0.01,
    ])
  }
  if (map.getLayer('ais-vessel-selected-ring')) {
    map.setPaintProperty(
      'ais-vessel-selected-ring',
      'circle-stroke-color',
      isDark ? '#F8FAFC' : '#0F2334',
    )
  }
  if (map.getLayer('selected-track-line')) {
    map.setPaintProperty(
      'selected-track-line',
      'line-color',
      isDark ? '#38BDF8' : '#0F2334',
    )
  }
  landLayer.applyTheme(map, isDark)
  syncSpotlightPaint()
}

function syncPixelMode(): void {
  if (!map || !mapReady.value) return
  const isPixel = themeStore.isPixel
  if (isPixel) registerAllPixelSprites(map)
  interpolation.setPixelMode(isPixel)
  landLayer.setPixelMode(map, isPixel)
  if (map.getLayer('ais-vessels-moving-layer')) {
    map.setLayoutProperty(
      'ais-vessels-moving-layer',
      'icon-size',
      isPixel
        ? ['interpolate', ['linear'], ['zoom'], 9, 0.68, 12, 0.92, 15, 1.15]
        : ['interpolate', ['linear'], ['zoom'], 9, 0.50, 12, 0.76, 15, 1.0],
    )
  }
  if (map.getLayer('ais-vessels-stationary-layer')) {
    map.setLayoutProperty(
      'ais-vessels-stationary-layer',
      'icon-size',
      isPixel
        ? ['interpolate', ['linear'], ['zoom'], 9, 0.34, 12, 0.44, 15, 0.58]
        : ['interpolate', ['linear'], ['zoom'], 9, 0.28, 12, 0.38, 15, 0.50],
    )
  }
  if (map.getLayer('land-flow-vehicles')) {
    map.setLayoutProperty(
      'land-flow-vehicles',
      'icon-size',
      isPixel
        ? ['interpolate', ['linear'], ['zoom'], 9, 0.60, 11, 0.78, 13, 0.98, 15, 1.12]
        : ['interpolate', ['linear'], ['zoom'], 9, 0.46, 11, 0.64, 13, 0.82, 15, 0.96],
    )
  }
  syncBasemapLayer()
}

function fitToActivePort(): void {
  const port = portStore.activePort
  if (!map || !port) return
  map.fitBounds(
    [
      [port.boundingBox.west, port.boundingBox.south],
      [port.boundingBox.east, port.boundingBox.north],
    ],
    { padding: 48, duration: 550 },
  )
}

function initMap(): void {
  if (!mapEl.value || map) return
  const initialPort = portStore.activePort

  const instance = new MapLibreMap({
    container: mapEl.value,
    center: initialPort?.center ?? [-118.21, 33.73],
    zoom: initialPort?.defaultZoom ?? 11.5,
    style: {
      version: 8,
      sources: {
        'esri-ocean-base': {
          type: 'raster',
          tiles: ['https://server.arcgisonline.com/ArcGIS/rest/services/Ocean/World_Ocean_Base/MapServer/tile/{z}/{y}/{x}'],
          tileSize: 256,
          maxzoom: 13,
          attribution: 'Tiles © Esri',
        },
        'esri-ocean-ref': {
          type: 'raster',
          tiles: ['https://server.arcgisonline.com/ArcGIS/rest/services/Ocean/World_Ocean_Reference/MapServer/tile/{z}/{y}/{x}'],
          tileSize: 256,
          maxzoom: 13,
        },
        'esri-light-base': {
          type: 'raster',
          tiles: ['https://server.arcgisonline.com/ArcGIS/rest/services/Canvas/World_Light_Gray_Base/MapServer/tile/{z}/{y}/{x}'],
          tileSize: 256,
          maxzoom: 16,
          attribution: 'Tiles © Esri',
        },
        'esri-light-ref': {
          type: 'raster',
          tiles: ['https://server.arcgisonline.com/ArcGIS/rest/services/Canvas/World_Light_Gray_Reference/MapServer/tile/{z}/{y}/{x}'],
          tileSize: 256,
          maxzoom: 16,
        },
        'esri-dark-base': {
          type: 'raster',
          tiles: ['https://server.arcgisonline.com/ArcGIS/rest/services/Canvas/World_Dark_Gray_Base/MapServer/tile/{z}/{y}/{x}'],
          tileSize: 256,
          maxzoom: 16,
          attribution: 'Tiles © Esri',
        },
        'esri-dark-ref': {
          type: 'raster',
          tiles: ['https://server.arcgisonline.com/ArcGIS/rest/services/Canvas/World_Dark_Gray_Reference/MapServer/tile/{z}/{y}/{x}'],
          tileSize: 256,
          maxzoom: 16,
        },
        'esri-sat-base': {
          type: 'raster',
          tiles: ['https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/{z}/{y}/{x}'],
          tileSize: 256,
          maxzoom: 18,
          attribution: 'Tiles © Esri',
        },
        'esri-sat-ref': {
          type: 'raster',
          tiles: ['https://server.arcgisonline.com/ArcGIS/rest/services/Reference/World_Boundaries_and_Places/MapServer/tile/{z}/{y}/{x}'],
          tileSize: 256,
          maxzoom: 18,
        },
      },
      layers: [
        {
          id: 'ocean-bg',
          type: 'background',
          paint: { 'background-color': '#C8DCEB' },
        },
        {
          id: 'basemap-ocean-base',
          type: 'raster',
          source: 'esri-ocean-base',
          layout: { visibility: playbackStore.basemapMode === 'ocean' ? 'visible' : 'none' },
        },
        {
          id: 'basemap-ocean-ref',
          type: 'raster',
          source: 'esri-ocean-ref',
          layout: {
            visibility:
              playbackStore.basemapMode === 'ocean' && playbackStore.showBasemapLabels
                ? 'visible'
                : 'none',
          },
        },
        {
          id: 'basemap-light-base',
          type: 'raster',
          source: 'esri-light-base',
          layout: { visibility: playbackStore.basemapMode === 'light' ? 'visible' : 'none' },
        },
        {
          id: 'basemap-light-ref',
          type: 'raster',
          source: 'esri-light-ref',
          layout: {
            visibility:
              playbackStore.basemapMode === 'light' && playbackStore.showBasemapLabels
                ? 'visible'
                : 'none',
          },
        },
        {
          id: 'basemap-dark-base',
          type: 'raster',
          source: 'esri-dark-base',
          layout: { visibility: playbackStore.basemapMode === 'dark' ? 'visible' : 'none' },
        },
        {
          id: 'basemap-dark-ref',
          type: 'raster',
          source: 'esri-dark-ref',
          layout: {
            visibility:
              playbackStore.basemapMode === 'dark' && playbackStore.showBasemapLabels
                ? 'visible'
                : 'none',
          },
        },
        {
          id: 'basemap-satellite-base',
          type: 'raster',
          source: 'esri-sat-base',
          paint: {
            'raster-brightness-max': 0.84,
            'raster-saturation': -0.1,
          },
          layout: { visibility: playbackStore.basemapMode === 'satellite' ? 'visible' : 'none' },
        },
        {
          id: 'basemap-satellite-ref',
          type: 'raster',
          source: 'esri-sat-ref',
          layout: {
            visibility:
              playbackStore.basemapMode === 'satellite' && playbackStore.showBasemapLabels
                ? 'visible'
                : 'none',
          },
        },
      ],
    },
  })

  map = instance
  instance.addControl(new ScaleControl({ maxWidth: 110, unit: 'nautical' }), 'bottom-left')

  instance.on('load', () => {
    mapReady.value = true
    registerVesselIcons(instance)
    registerAllPixelSprites(instance)

    instance.addSource('port-zones', { type: 'geojson', data: EMPTY_FC as never })
    instance.addSource('user-geofences', { type: 'geojson', data: EMPTY_FC as never })
    instance.addSource('geofence-draft', { type: 'geojson', data: EMPTY_FC as never })
    instance.addSource('selected-track', { type: 'geojson', data: EMPTY_FC as never })
    instance.addSource('ais-wakes', { type: 'geojson', data: EMPTY_FC as never })
    instance.addSource('ais-vessels-moving', { type: 'geojson', data: EMPTY_FC as never })
    instance.addSource('ais-vessels-stationary', { type: 'geojson', data: EMPTY_FC as never })

    // 1. Port functional zones
    instance.addLayer({
      id: 'zone-fill',
      type: 'fill',
      source: 'port-zones',
      paint: {
        'fill-color': [
          'match',
          ['get', 'zoneType'],
          'ANCHORAGE',
          '#D98A1A',
          'BERTH_AREA',
          '#0B5D7A',
          'rgba(58, 90, 120, 0)',
        ],
        'fill-opacity': [
          'match',
          ['get', 'zoneType'],
          'ANCHORAGE',
          0.08,
          'BERTH_AREA',
          0.10,
          0.01,
        ],
      },
    })

    instance.addLayer({
      id: 'zone-outline',
      type: 'line',
      source: 'port-zones',
      paint: {
        'line-color': [
          'match',
          ['get', 'zoneType'],
          'ANCHORAGE',
          '#B86E08',
          'BERTH_AREA',
          '#0B5D7A',
          '#4B6884',
        ],
        'line-width': [
          'match',
          ['get', 'zoneType'],
          'PORT_BOUNDARY',
          1.5,
          1.4,
        ],
        'line-dasharray': [
          'match',
          ['get', 'zoneType'],
          'BERTH_AREA',
          ['literal', [1, 0]],
          ['literal', [4, 3]],
        ],
      },
    })

    // 1.5 Soft stationary anchorage density glow (underneath geofences, land, cranes & moving ships)
    instance.addLayer({
      id: 'ais-stationary-heat',
      type: 'heatmap',
      source: 'ais-vessels-stationary',
      paint: {
        'heatmap-weight': ['coalesce', ['get', 'heatWeight'], 0.8],
        'heatmap-intensity': ['interpolate', ['linear'], ['zoom'], 9, 0.85, 11, 1.1, 13, 0.7],
        'heatmap-radius': ['interpolate', ['linear'], ['zoom'], 9, 16, 11, 22, 13, 18],
        'heatmap-color': [
          'interpolate',
          ['linear'],
          ['heatmap-density'],
          0, 'rgba(14, 116, 144, 0)',
          0.22, 'rgba(56, 152, 184, 0.14)',
          0.50, 'rgba(14, 116, 144, 0.30)',
          0.78, 'rgba(11, 93, 122, 0.48)',
          1, 'rgba(15, 68, 98, 0.62)',
        ],
        'heatmap-opacity': ['interpolate', ['linear'], ['zoom'], 9, 0.72, 11.5, 0.56, 12.6, 0.22, 13.6, 0.06],
      },
    })

    // 2. Saved user geofences
    instance.addLayer({
      id: 'geofence-fill',
      type: 'fill',
      source: 'user-geofences',
      paint: {
        'fill-color': '#C45A1C',
        'fill-opacity': 0.12,
      },
    })

    instance.addLayer({
      id: 'geofence-outline',
      type: 'line',
      source: 'user-geofences',
      paint: {
        'line-color': '#C45A1C',
        'line-width': 2,
      },
    })

    // 3. Active drawing polygon draft
    instance.addLayer({
      id: 'geofence-draft-fill',
      type: 'fill',
      source: 'geofence-draft',
      filter: ['==', ['geometry-type'], 'Polygon'],
      paint: {
        'fill-color': '#0B5D7A',
        'fill-opacity': 0.16,
      },
    })

    instance.addLayer({
      id: 'geofence-draft-line',
      type: 'line',
      source: 'geofence-draft',
      filter: ['in', ['geometry-type'], ['literal', ['LineString', 'Polygon']]],
      paint: {
        'line-color': '#0B5D7A',
        'line-width': 2,
        'line-dasharray': [3, 2],
      },
    })

    instance.addLayer({
      id: 'geofence-draft-points',
      type: 'circle',
      source: 'geofence-draft',
      filter: ['==', ['geometry-type'], 'Point'],
      paint: {
        'circle-radius': ['match', ['get', 'role'], 'first-vertex', 6.5, 4.5],
        'circle-color': ['match', ['get', 'role'], 'first-vertex', '#C45A1C', '#FFFFFF'],
        'circle-stroke-color': '#0B5D7A',
        'circle-stroke-width': 2,
      },
    })

    // 4. Selected vessel simplified trajectory
    instance.addLayer({
      id: 'selected-track-casing',
      type: 'line',
      source: 'selected-track',
      paint: {
        'line-color': '#FFFFFF',
        'line-width': 4.5,
        'line-opacity': 0.85,
      },
    })

    instance.addLayer({
      id: 'selected-track-line',
      type: 'line',
      source: 'selected-track',
      paint: {
        'line-color': '#0F2334',
        'line-width': 2.2,
      },
    })

    // 5. Dynamic wakes
    instance.addLayer({
      id: 'ais-wakes-layer',
      type: 'line',
      source: 'ais-wakes',
      paint: {
        'line-color': [
          'match',
          ['get', 'vesselCategory'],
          'CARGO', '#0B6E8C',
          'TANKER', '#B83B2A',
          'PASSENGER', '#7A4E9D',
          'TUG_SERVICE', '#C97A10',
          'FISHING', '#2D7A5E',
          'PLEASURE', '#4B7AA8',
          '#5E6E7D',
        ],
        'line-width': 1.8,
        'line-opacity': 0.45,
      },
    })

    // 6. Stationary vessels (continuous zoom cross-fade from heatmap glow to crisp small markers)
    instance.addLayer({
      id: 'ais-vessels-stationary-layer',
      type: 'symbol',
      source: 'ais-vessels-stationary',
      layout: {
        'icon-image': ['get', 'iconName'],
        'icon-allow-overlap': true,
        'icon-ignore-placement': true,
        'icon-size': [
          'interpolate',
          ['linear'],
          ['zoom'],
          9, 0.28,
          12, 0.38,
          15, 0.50,
        ],
      },
      paint: {
        'icon-opacity': ['interpolate', ['linear'], ['zoom'], 10.6, 0.14, 11.8, 0.36, 12.8, 0.54],
      },
    })

    // 7. Selected vessel highlight ring + directional foreground moving vessels
    instance.addLayer({
      id: 'ais-vessel-selected-ring',
      type: 'circle',
      source: 'ais-vessels-moving',
      filter: ['==', ['get', 'selected'], true],
      paint: {
        'circle-radius': 15,
        'circle-color': 'rgba(11, 93, 122, 0.14)',
        'circle-stroke-color': '#0F2334',
        'circle-stroke-width': 2,
      },
    })

    instance.addLayer({
      id: 'ais-vessels-moving-layer',
      type: 'symbol',
      source: 'ais-vessels-moving',
      layout: {
        'icon-image': ['get', 'iconName'],
        'icon-rotate': ['get', 'rotation'],
        'icon-rotation-alignment': 'map',
        'icon-allow-overlap': true,
        'icon-ignore-placement': true,
        'icon-size': [
          'interpolate',
          ['linear'],
          ['zoom'],
          9, 0.50,
          12, 0.76,
          15, 1.0,
        ],
      },
      paint: {
        'icon-opacity': ['coalesce', ['get', 'motionOpacity'], 1],
      },
    })

    for (const vLayer of ['ais-vessels-moving-layer', 'ais-vessels-stationary-layer']) {
      instance.on('mouseenter', vLayer, () => {
        if (!drawer.isDrawing.value) {
          instance.getCanvas().style.cursor = 'pointer'
        }
      })
      instance.on('mouseleave', vLayer, () => {
        if (!drawer.isDrawing.value) {
          instance.getCanvas().style.cursor = ''
        }
      })
      instance.on('click', vLayer, (e) => {
        if (drawer.isDrawing.value) return
        const mmsi = Number(e.features?.[0]?.properties?.mmsi)
        if (!Number.isNaN(mmsi)) {
          landStore.clearSelection()
          void handleSelectVessel(mmsi)
        }
      })
    }

    // Add Port Hinterland land corridors, rail leads, hubs, and flow particles below AIS vessels
    landLayer.addLayers(instance, 'ais-wakes-layer')

    const isVesselAtPoint = (pt: { x: number; y: number }): boolean => {
      if (!landStore.showMaritimeLayer) return false
      const activeLayers = [
        'ais-vessels-moving-layer',
        'ais-vessels-stationary-layer',
      ].filter((id) => Boolean(instance.getLayer(id)))
      if (!activeLayers.length) return false
      return instance.queryRenderedFeatures([pt.x, pt.y], { layers: activeLayers }).length > 0
    }

    for (const layerId of ['land-highway-line', 'land-rail-base', 'land-flow-vehicles']) {
      instance.on('mouseenter', layerId, () => {
        if (!drawer.isDrawing.value) instance.getCanvas().style.cursor = 'pointer'
      })
      instance.on('mouseleave', layerId, () => {
        if (!drawer.isDrawing.value) instance.getCanvas().style.cursor = ''
      })
      instance.on('click', layerId, (e) => {
        if (drawer.isDrawing.value || isVesselAtPoint(e.point)) return
        const code = String(e.features?.[0]?.properties?.corridorCode ?? '')
        if (code) {
          void handleSelectCorridor(code)
        }
      })
    }

    for (const hubLayerId of ['land-hub-core', 'land-hub-pixel']) {
      instance.on('mouseenter', hubLayerId, () => {
        if (!drawer.isDrawing.value) instance.getCanvas().style.cursor = 'pointer'
      })
      instance.on('mouseleave', hubLayerId, () => {
        if (!drawer.isDrawing.value) instance.getCanvas().style.cursor = ''
      })
      instance.on('click', hubLayerId, (e) => {
        if (drawer.isDrawing.value || isVesselAtPoint(e.point)) return
        const code = String(e.features?.[0]?.properties?.hubCode ?? '')
        if (code) {
          void handleSelectHub(code)
        }
      })
    }

    instance.on('mousemove', (e) => {
      cursorCoords.value = { lon: e.lngLat.lng, lat: e.lngLat.lat }
    })

    instance.on('zoomend', () => {
      const z = instance.getZoom()
      currentZoom.value = Math.round(z * 10) / 10
      void playbackStore.refreshTrackForZoom(z)
    })

    drawer.attachMap(instance)
    syncBasemapLayer()
    syncZonesLayer()
    syncGeofencesLayer()
    syncSelectedTrackLayer()
    syncMaritimeVisibility()
    syncLandLayers()
    syncPixelMode()
    landLayer.setPlaybackState(interpolation.isPlaying.value, interpolation.speedMultiplier.value)
    landLayer.startLoop()
    fitToActivePort()
    interpolation.setDataset(playbackStore.playbackData, playbackStore.selectedMmsi)
  })
}

async function handleSwitchPort(portCode: PortCode): Promise<void> {
  if (portCode !== portStore.activePortCode) {
    playbackStore.clearSelectedVessel()
    playbackStore.searchResults = []
    landStore.clearSelection()
  }
  portStore.setActivePort(portCode)
  fitPreferredBounds()
  await Promise.all([
    portStore.fetchZones(portCode),
    playbackStore.loadPlayback(portCode),
    playbackStore.searchVessels(portCode),
    landStore.loadNetwork(portCode),
    landStore.loadLandPlayback(portCode, playbackStore.start, playbackStore.end, playbackStore.bucketSeconds),
  ])
  syncZonesLayer()
  syncGeofencesLayer()
  syncLandLayers()
  fitPreferredBounds()
}

async function handleSelectCorridor(corridorCode: string): Promise<void> {
  playbackStore.clearSelectedVessel()
  const feat = landStore.activeNetwork?.corridors.features.find(
    (f) => f.properties.corridorCode === corridorCode,
  )
  if (feat && map) {
    const longest = [...feat.geometry.coordinates].sort((a, b) => b.length - a.length)[0]
    if (longest && longest.length) {
      const mid = longest[Math.floor(longest.length / 2)]!
      map.easeTo({ center: [mid[0]!, mid[1]!], duration: 480 })
    }
  }
  await landStore.selectCorridor(corridorCode, playbackStore.start, playbackStore.end)
}

async function handleSelectHub(hubCode: string): Promise<void> {
  playbackStore.clearSelectedVessel()
  const feat = landStore.activeNetwork?.hubs.features.find(
    (f) => f.properties.hubCode === hubCode,
  )
  if (feat && map) {
    const [lon, lat] = feat.geometry.coordinates
    map.easeTo({ center: [lon, lat], zoom: Math.max(map.getZoom(), 11.4), duration: 480 })
  }
  await landStore.selectHub(hubCode, playbackStore.start, playbackStore.end)
}

function handleChangeViewMode(mode: LandViewMode): void {
  landStore.viewMode = mode
  if (mode === 'sea_only') fitToActivePort()
  else fitHinterlandBounds()
}

async function handleApplyScenario(scenario: ExploreScenario): Promise<void> {
  playbackStore.start = scenario.start
  playbackStore.end = scenario.end
  landStore.viewMode = scenario.viewMode
  await handleSwitchPort(scenario.portCode)
  if (playbackStore.totalFrames >= 2 && !drawer.isDrawing.value) {
    interpolation.setSpeed(5)
    if (!interpolation.isPlaying.value) interpolation.togglePlay()
  }
}

async function handleFocusTopBottleneck(): Promise<void> {
  const corrs = landStore.currentFrame?.corridors ?? []
  const hubs = landStore.currentFrame?.hubs ?? []
  const worstHub = [...hubs].sort((a, b) => b[1] - a[1])[0]
  const worstCorr = [...corrs].sort((a, b) => b[3] - a[3])[0]
  if (worstHub && worstHub[1] >= 25) {
    await handleSelectHub(worstHub[0])
  } else if (worstCorr) {
    await handleSelectCorridor(worstCorr[0])
  } else if (worstHub) {
    await handleSelectHub(worstHub[0])
  }
}

async function handleReloadPlayback(): Promise<void> {
  await Promise.all([
    playbackStore.loadPlayback(),
    landStore.loadLandPlayback(
      portStore.activePortCode,
      playbackStore.start,
      playbackStore.end,
      playbackStore.bucketSeconds,
    ),
  ])
  syncLandLayers()
  if (playbackStore.selectedMmsi) {
    await playbackStore.selectVessel(playbackStore.selectedMmsi, map?.getZoom() ?? 11.5)
  }
}

async function handleSelectVessel(mmsi: number): Promise<void> {
  const zoom = map?.getZoom() ?? 11.5
  await playbackStore.selectVessel(mmsi, zoom)
  interpolation.setSelectedMmsi(mmsi)
  const coords = playbackStore.vesselTrack?.trackGeoJson.geometry.coordinates
  if (coords && coords.length && map) {
    const first = coords[0]!
    map.easeTo({ center: [first[0]!, first[1]!], duration: 450 })
  }
}

async function handleSaveViewBookmark(): Promise<void> {
  const center = map?.getCenter()
  const zoom = map?.getZoom() ?? 11.5
  const portLabel = portStore.activePort?.nameZh.split(' / ')[0] ?? portStore.activePortCode
  const title = `${portLabel} ${playbackStore.start.slice(5, 16).replace('T', ' ')} 回放视角`
  await workspaceStore.createBookmark({
    bookmarkType: 'PLAYBACK_VIEW',
    portCode: portStore.activePortCode,
    mmsi: playbackStore.selectedMmsi,
    title,
    payload: {
      start: playbackStore.start,
      end: playbackStore.end,
      bucketSeconds: playbackStore.bucketSeconds,
      center: center ? [Math.round(center.lng * 10000) / 10000, Math.round(center.lat * 10000) / 10000] : undefined,
      zoom: Math.round(zoom * 10) / 10,
      categories: playbackStore.selectedCategories,
    },
  })
}

async function handleSaveGeofence(payload: { name: string; description: string }, andScan: boolean): Promise<void> {
  if (!drawer.finishedGeometry.value) return
  if (!authStore.isAuthenticated) {
    authStore.openModal('login')
    return
  }
  savingGeofence.value = true
  try {
    const created = await workspaceStore.createGeofence({
      portCode: portStore.activePortCode,
      name: payload.name,
      description: payload.description || null,
      geometry: drawer.finishedGeometry.value,
    })
    drawer.cancelDrawing()
    syncGeofencesLayer()

    if (andScan) {
      await workspaceStore.submitGeofenceScan({
        portCode: portStore.activePortCode,
        geofenceId: created.id,
        start: playbackStore.start,
        end: playbackStore.end,
        categories: playbackStore.selectedCategories.length ? playbackStore.selectedCategories : undefined,
      })
      void router.push('/workspace')
    }
  } catch (err) {
    toastStore.push(err instanceof Error ? err.message : '电子围栏保存失败', 'error')
  } finally {
    savingGeofence.value = false
  }
}

function handleGlobalKeyDown(e: KeyboardEvent): void {
  if (e.code === 'Escape') {
    if (playbackStore.selectedMmsi !== null) {
      playbackStore.clearSelectedVessel()
    } else if (landStore.selectedFacility !== null) {
      landStore.clearSelection()
    } else if (playbackStore.bottleneckFocus) {
      playbackStore.bottleneckFocus = false
    }
    return
  }
  if (e.code !== 'Space') return
  const tag = (e.target as HTMLElement | null)?.tagName
  if (tag === 'INPUT' || tag === 'TEXTAREA' || tag === 'SELECT' || tag === 'BUTTON') return
  e.preventDefault()
  interpolation.togglePlay()
}

watch(
  () => playbackStore.playbackData,
  (data) => {
    interpolation.setDataset(data, playbackStore.selectedMmsi, { preservePlaying: true })
  },
)

watch(
  [() => interpolation.isPlaying.value, () => interpolation.speedMultiplier.value],
  ([playing, speed]) => {
    landLayer.setPlaybackState(playing, speed)
  },
)

watch(
  () => playbackStore.selectedMmsi,
  (mmsi) => {
    interpolation.setSelectedMmsi(mmsi)
  },
)

watch(() => playbackStore.vesselTrack, syncSelectedTrackLayer)
watch(() => playbackStore.showZones, syncZonesLayer)
watch(() => playbackStore.showGeofences, syncGeofencesLayer)
watch(() => playbackStore.basemapMode, syncBasemapLayer)
watch(() => playbackStore.showBasemapLabels, syncBasemapLayer)
watch(() => playbackStore.hideStationaryVessels, syncMaritimeVisibility)
watch(() => themeStore.isPixel, syncPixelMode)
watch(
  mapFocusState,
  () => {
    syncSpotlightPaint()
    syncLandLayers()
  },
  { deep: false },
)
watch(() => playbackStore.showTrails, () => {
  interpolation.setSelectedMmsi(playbackStore.selectedMmsi)
})
watch(
  () => interpolation.currentEpochMs.value,
  (epochMs) => {
    landStore.syncFrameByEpoch(epochMs)
  },
)
watch(
  [
    () => landStore.viewMode,
    () => landStore.showHighways,
    () => landStore.showRail,
    () => landStore.showHubs,
    () => landStore.showFlowParticles,
    () => landStore.currentFrameIndex,
    () => landStore.activeNetwork,
    () => landStore.selectedFacility?.code,
  ],
  () => {
    syncMaritimeVisibility()
    syncLandLayers()
  },
)
watch(() => workspaceStore.geofences, syncGeofencesLayer, { deep: true })
watch(() => playbackStore.sidebarCollapsed, () => {
  void nextTick(() => {
    map?.resize()
  })
})
watch(() => playbackStore.portSwitchTrigger, (trigger) => {
  if (trigger) void handleSwitchPort(trigger.portCode)
})
watch(() => playbackStore.viewModeTrigger, (trigger) => {
  if (trigger) handleChangeViewMode(trigger.mode)
})

onMounted(async () => {
  window.addEventListener('keydown', handleGlobalKeyDown)

  // Support deep-link from Bookmarks or Analytics
  const qPort = route.query.port as PortCode | undefined
  if (qPort === 'USLAX' || qPort === 'USNYC' || qPort === 'USHOU') {
    portStore.setActivePort(qPort)
  }
  if (typeof route.query.start === 'string') {
    playbackStore.start = route.query.start
  }
  if (typeof route.query.end === 'string') {
    playbackStore.end = route.query.end
  }
  if (typeof route.query.bucketSeconds === 'string') {
    const b = Number(route.query.bucketSeconds)
    if (b === 60 || b === 300 || b === 600 || b === 900) {
      playbackStore.bucketSeconds = b as BucketSeconds
    }
  }

  if (!portStore.ports.length) {
    await portStore.fetchPorts()
  }
  initMap()

  await Promise.all([
    portStore.fetchZones(portStore.activePortCode),
    playbackStore.loadPlayback(portStore.activePortCode),
    playbackStore.searchVessels(portStore.activePortCode),
    landStore.loadNetwork(portStore.activePortCode),
    landStore.loadLandPlayback(
      portStore.activePortCode,
      playbackStore.start,
      playbackStore.end,
      playbackStore.bucketSeconds,
    ),
  ])
  syncZonesLayer()
  syncGeofencesLayer()
  syncLandLayers()

  const qMmsi = Number(route.query.mmsi)
  const qCorridor = typeof route.query.focusCorridor === 'string' ? route.query.focusCorridor : ''
  const qHub = typeof route.query.focusHub === 'string' ? route.query.focusHub : ''
  if (!Number.isNaN(qMmsi) && qMmsi > 0) {
    await handleSelectVessel(qMmsi)
  } else if (qCorridor) {
    await handleSelectCorridor(qCorridor)
  } else if (qHub) {
    await handleSelectHub(qHub)
  } else {
    fitPreferredBounds()
  }
  if (route.query.draw === '1') {
    drawer.startDrawing()
  } else if (playbackStore.totalFrames >= 2 && !interpolation.isPlaying.value) {
    // 5x auto-play so vessels clearly advance along channels in sync with land freight
    interpolation.setSpeed(5)
    interpolation.togglePlay()
  }
})

let resizeRafId: number | null = null

function handleResizeMove(e: PointerEvent): void {
  if (!isResizingSidebar.value) return
  sidebarWidth.value = Math.round(Math.max(MIN_SIDEBAR_WIDTH, Math.min(MAX_SIDEBAR_WIDTH, e.clientX)))
  if (resizeRafId === null) {
    resizeRafId = window.requestAnimationFrame(() => {
      resizeRafId = null
      map?.resize()
    })
  }
}

function stopSidebarResize(): void {
  if (!isResizingSidebar.value) return
  isResizingSidebar.value = false
  document.body.style.cursor = ''
  document.body.style.userSelect = ''
  window.removeEventListener('pointermove', handleResizeMove)
  window.removeEventListener('pointerup', stopSidebarResize)
  window.removeEventListener('pointercancel', stopSidebarResize)
  localStorage.setItem(SIDEBAR_WIDTH_KEY, String(sidebarWidth.value))
  void nextTick(() => {
    map?.resize()
  })
}

function startSidebarResize(e: PointerEvent): void {
  if (e.button !== 0) return
  e.preventDefault()
  isResizingSidebar.value = true
  document.body.style.cursor = 'col-resize'
  document.body.style.userSelect = 'none'
  window.addEventListener('pointermove', handleResizeMove)
  window.addEventListener('pointerup', stopSidebarResize)
  window.addEventListener('pointercancel', stopSidebarResize)
}

function resetSidebarWidth(): void {
  sidebarWidth.value = DEFAULT_SIDEBAR_WIDTH
  localStorage.setItem(SIDEBAR_WIDTH_KEY, String(DEFAULT_SIDEBAR_WIDTH))
  void nextTick(() => {
    map?.resize()
  })
}

onBeforeUnmount(() => {
  if (resizeRafId !== null) window.cancelAnimationFrame(resizeRafId)
  stopSidebarResize()
  landLayer.stopLoop()
  window.removeEventListener('keydown', handleGlobalKeyDown)
  drawer.detachMap()
  map?.remove()
  map = null
})
</script>

<template>
  <div class="playback-layout" :class="{ 'drawer-open': playbackStore.selectedMmsi !== null || landStore.selectedFacility !== null }">
    <PlaybackSidebar
      :collapsed="playbackStore.sidebarCollapsed"
      :is-drawing-geofence="drawer.isDrawing.value"
      :width="sidebarWidth"
      :resizing="isResizingSidebar"
      :cursor-coords="cursorCoords"
      :current-zoom="currentZoom"
      @toggle-collapse="playbackStore.sidebarCollapsed = !playbackStore.sidebarCollapsed"
      @switch-port="handleSwitchPort"
      @reload-playback="handleReloadPlayback"
      @select-vessel="handleSelectVessel"
      @select-corridor="handleSelectCorridor"
      @select-hub="handleSelectHub"
      @apply-scenario="handleApplyScenario"
      @focus-top-bottleneck="handleFocusTopBottleneck"
      @start-draw-geofence="drawer.startDrawing()"
      @save-view-bookmark="handleSaveViewBookmark"
      @resize-start="startSidebarResize"
      @reset-width="resetSidebarWidth"
    />

    <div class="map-stage">
      <div ref="mapEl" class="map-canvas"></div>

      <div v-if="playbackStore.bottleneckFocus" class="focus-banner-pill" role="status" aria-live="polite">
        <span class="focus-dot"></span>
        <span>瓶颈聚焦中 · 突出拥堵走廊、慢闸口与锚地密集区</span>
        <button type="button" @click="playbackStore.bottleneckFocus = false">退出</button>
      </div>

      <MapRightRail
        :is-dark="playbackStore.basemapMode === 'dark' || playbackStore.basemapMode === 'satellite'"
        :drawer-open="playbackStore.selectedMmsi !== null || landStore.selectedFacility !== null"
        @zoom-in="map?.zoomIn({ duration: 220 })"
        @zoom-out="map?.zoomOut({ duration: 220 })"
        @reset-north="map?.resetNorthPitch({ duration: 260 })"
        @fit-panorama="fitHinterlandBounds()"
      />

      <GeofenceActionBar
        :is-drawing="drawer.isDrawing.value"
        :vertex-count="drawer.vertexCount.value"
        :area-sq-km="drawer.areaSqKm.value"
        :finished-geometry="drawer.finishedGeometry.value"
        :saving="savingGeofence"
        @undo="drawer.undoVertex()"
        @finish="drawer.finishDrawing()"
        @cancel="drawer.cancelDrawing()"
        @save="handleSaveGeofence($event, false)"
        @save-and-scan="handleSaveGeofence($event, true)"
      />

      <VesselDetailDrawer
        :live-sog="liveSelectedReadout.sog"
        :live-cog="liveSelectedReadout.cog"
        @close="playbackStore.clearSelectedVessel()"
      />

      <LandFacilityDrawer />

      <PlaybackTimeline
        :is-playing="interpolation.isPlaying.value"
        :speed-multiplier="interpolation.speedMultiplier.value"
        :current-epoch-ms="interpolation.currentEpochMs.value"
        :start-epoch-ms="interpolation.startEpochMs.value"
        :end-epoch-ms="interpolation.endEpochMs.value"
        :current-frame-index="interpolation.currentFrameIndex.value"
        :total-frames="playbackStore.totalFrames"
        :bucket-seconds="playbackStore.bucketSeconds"
        :timezone="activeTimezone"
        :stats="interpolation.stats.value"
        @toggle-play="interpolation.togglePlay()"
        @step="interpolation.stepFrame($event)"
        @seek-epoch="interpolation.seekToEpoch($event)"
        @set-speed="interpolation.setSpeed($event)"
      />
    </div>
  </div>
</template>

<style scoped>
.playback-layout {
  position: relative;
  display: flex;
  align-items: stretch;
  width: 100%;
  height: calc(100vh - var(--topbar-height));
  max-height: calc(100vh - var(--topbar-height));
  overflow: hidden;
}

.map-stage {
  position: relative;
  flex: 1;
  min-width: 0;
  height: calc(100vh - var(--topbar-height));
  background: var(--surface-ocean);
}

.playback-layout :deep(.maplibregl-ctrl-bottom-right),
.playback-layout :deep(.maplibregl-ctrl-bottom-left) {
  bottom: 100px;
}

@media (min-width: 820px) {
  .playback-layout.drawer-open :deep(.maplibregl-ctrl-top-right) {
    right: 400px;
  }
}

@media (max-width: 780px) {
  .playback-layout :deep(.maplibregl-ctrl-bottom-right),
  .playback-layout :deep(.maplibregl-ctrl-bottom-left) {
    bottom: 158px;
  }
}

.map-canvas {
  position: absolute;
  inset: 0;
}

.focus-banner-pill {
  position: absolute;
  top: 12px;
  left: 50%;
  transform: translateX(-50%);
  z-index: 19;
  display: inline-flex;
  align-items: center;
  gap: 8px;
  padding: 5px 8px 5px 12px;
  border-radius: 999px;
  background: rgba(254, 243, 199, 0.96);
  border: 1px solid #F59E0B;
  color: #92400E;
  font-size: 12px;
  font-weight: 500;
  white-space: nowrap;
  box-shadow: 0 4px 12px rgba(15, 35, 52, 0.14);
  backdrop-filter: blur(8px);
}

.focus-dot {
  width: 7px;
  height: 7px;
  border-radius: 50%;
  background: #D97706;
  flex-shrink: 0;
}

.focus-banner-pill button {
  height: 22px;
  padding: 0 9px;
  border: 1px solid #D97706;
  border-radius: 999px;
  background: #FFFFFF;
  color: #92400E;
  font-size: 11.5px;
  font-weight: 600;
  cursor: pointer;
}

.focus-banner-pill button:hover {
  background: #FDE68A;
}

.expand-sidebar-btn {
  position: absolute;
  top: 12px;
  left: 12px;
  z-index: 16;
  box-shadow: var(--shadow-floating);
}
</style>
