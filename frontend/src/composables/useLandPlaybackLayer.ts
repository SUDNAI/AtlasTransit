import type { GeoJSONSource, Map as MapLibreMap } from 'maplibre-gl'
import type { LandCorridorTuple, LandHubTuple, LandMode, LandNetworkResponse, TrafficStatus } from '../types/api'
import {
  getPixelHubIconName,
  getPixelVehicleIconName,
  registerAllPixelSprites,
} from '../utils/pixelSprites'

export interface MapFocusState {
  bottleneckFocus: boolean
  selectedKind: 'none' | 'vessel' | 'corridor' | 'hub'
  selectedCode: string | null
  linkedZoneCode: string | null
}

interface ParticleTrack {
  corridorCode: string
  mode: LandMode
  coords: number[][]
  cumDist: number[]
  totalDist: number
  offsets: number[]
  directions: number[] // 1 = forward, -1 = reverse
}

const EMPTY_FC = { type: 'FeatureCollection', features: [] as unknown[] }
const STATUS_LIST: TrafficStatus[] = ['FREE', 'MODERATE', 'CONGESTED', 'SEVERE']

export function congestionColorHex(ci: number, isRail = false): string {
  if (isRail) {
    if (ci < 30) return '#0891b2' // cyan-600
    if (ci < 55) return '#0284c7' // sky-600
    if (ci < 75) return '#d97706' // amber-600
    return '#dc2626' // red-600
  }
  if (ci < 30) return '#10b981' // emerald-500
  if (ci < 55) return '#f59e0b' // amber-500
  if (ci < 75) return '#f97316' // orange-500
  return '#ef4444' // red-500
}

function statusFromCi(ci: number, explicit?: TrafficStatus): TrafficStatus {
  if (explicit) return explicit
  if (ci < 30) return 'FREE'
  if (ci < 55) return 'MODERATE'
  if (ci < 75) return 'CONGESTED'
  return 'SEVERE'
}

function colorForStatus(status: TrafficStatus, isRail: boolean): string {
  if (isRail) {
    if (status === 'FREE') return '#0891b2'
    if (status === 'MODERATE') return '#0284c7'
    if (status === 'CONGESTED') return '#d97706'
    return '#dc2626'
  }
  if (status === 'FREE') return '#10b981'
  if (status === 'MODERATE') return '#f59e0b'
  if (status === 'CONGESTED') return '#f97316'
  return '#ef4444'
}

function drawTruckIcon(color: string): ImageData {
  const size = 48
  const canvas = document.createElement('canvas')
  canvas.width = size
  canvas.height = size
  const ctx = canvas.getContext('2d')!
  const cx = size / 2

  ctx.clearRect(0, 0, size, size)

  // Soft outer shadow/halo for clear contrast on daylight OSM/Carto maps
  ctx.fillStyle = 'rgba(15, 23, 42, 0.32)'
  ctx.beginPath()
  ctx.roundRect(cx - 8.5, 6.5, 17, 36, 4)
  ctx.fill()

  // Trailer body (rear cargo box)
  ctx.fillStyle = color
  ctx.strokeStyle = '#FFFFFF'
  ctx.lineWidth = 2.6
  ctx.beginPath()
  ctx.roundRect(cx - 7, 18, 14, 23, 2.5)
  ctx.fill()
  ctx.stroke()

  // Tractor cab (pointing North = 0 deg)
  ctx.fillStyle = '#0F172A'
  ctx.strokeStyle = '#FFFFFF'
  ctx.lineWidth = 2.2
  ctx.beginPath()
  ctx.moveTo(cx - 5.5, 17)
  ctx.lineTo(cx - 5.5, 10)
  ctx.quadraticCurveTo(cx, 5.5, cx + 5.5, 10)
  ctx.lineTo(cx + 5.5, 17)
  ctx.closePath()
  ctx.fill()
  ctx.stroke()

  // Windshield highlight
  ctx.fillStyle = '#E0F2FE'
  ctx.fillRect(cx - 3.6, 10.2, 7.2, 2.6)

  // White cargo stripe on trailer for instant "truck" recognition
  ctx.fillStyle = 'rgba(255, 255, 255, 0.72)'
  ctx.fillRect(cx - 2.2, 21.5, 4.4, 15.5)

  return ctx.getImageData(0, 0, size, size)
}

function drawTrainIcon(color: string): ImageData {
  const size = 48
  const canvas = document.createElement('canvas')
  canvas.width = size
  canvas.height = size
  const ctx = canvas.getContext('2d')!
  const cx = size / 2

  ctx.clearRect(0, 0, size, size)

  // Two coupled railcars / locomotive pointing North (0 deg)
  ctx.fillStyle = 'rgba(15, 23, 42, 0.34)'
  ctx.beginPath()
  ctx.roundRect(cx - 7, 4, 14, 41, 3.5)
  ctx.fill()

  // Rear container car
  ctx.fillStyle = color
  ctx.strokeStyle = '#FFFFFF'
  ctx.lineWidth = 2.4
  ctx.beginPath()
  ctx.roundRect(cx - 5.8, 25.5, 11.6, 18.5, 2)
  ctx.fill()
  ctx.stroke()

  // Front locomotive unit
  ctx.fillStyle = '#0F172A'
  ctx.strokeStyle = '#FFFFFF'
  ctx.lineWidth = 2.2
  ctx.beginPath()
  ctx.moveTo(cx - 5.8, 22.5)
  ctx.lineTo(cx - 5.8, 10)
  ctx.lineTo(cx, 4.2)
  ctx.lineTo(cx + 5.8, 10)
  ctx.lineTo(cx + 5.8, 22.5)
  ctx.closePath()
  ctx.fill()
  ctx.stroke()

  // Bright rail accent band on loco
  ctx.fillStyle = color
  ctx.fillRect(cx - 4.0, 13.5, 8.0, 5.8)

  // Headlight glow dot
  ctx.fillStyle = '#FEF08A'
  ctx.beginPath()
  ctx.arc(cx, 8.8, 1.8, 0, Math.PI * 2)
  ctx.fill()

  // Coupler bar
  ctx.fillStyle = '#FFFFFF'
  ctx.fillRect(cx - 1.5, 22.5, 3, 3)

  return ctx.getImageData(0, 0, size, size)
}

export function getLandVehicleIconName(mode: LandMode, status: TrafficStatus): string {
  return `land-${mode === 'RAIL' ? 'train' : 'truck'}-${status}`
}

function registerLandVehicleIcons(map: MapLibreMap): void {
  for (const status of STATUS_LIST) {
    const truckName = getLandVehicleIconName('HIGHWAY', status)
    if (!map.hasImage(truckName)) {
      map.addImage(truckName, drawTruckIcon(colorForStatus(status, false)), { pixelRatio: 2 })
    }
    const trainName = getLandVehicleIconName('RAIL', status)
    if (!map.hasImage(trainName)) {
      map.addImage(trainName, drawTrainIcon(colorForStatus(status, true)), { pixelRatio: 2 })
    }
  }
}

function buildParticleTracks(network: LandNetworkResponse | null): ParticleTrack[] {
  if (!network) return []
  const tracks: ParticleTrack[] = []
  for (const feat of network.corridors.features) {
    // Keep the top 2 longest segments per corridor so overview stays calm and uncluttered
    const segs = [...feat.geometry.coordinates]
      .filter((l) => l.length >= 2)
      .map((line) => {
        const cumDist: number[] = [0]
        let total = 0
        for (let i = 1; i < line.length; i++) {
          const dx = line[i]![0]! - line[i - 1]![0]!
          const dy = line[i]![1]! - line[i - 1]![1]!
          total += Math.hypot(dx, dy)
          cumDist.push(total)
        }
        return { line, cumDist, total }
      })
      .filter((s) => s.total >= 0.018)
      .sort((a, b) => b.total - a.total)
      .slice(0, 2)

    for (const seg of segs) {
      const count = feat.properties.mode === 'RAIL'
        ? Math.min(3, Math.max(2, Math.round(seg.total * 14)))
        : Math.min(3, Math.max(2, Math.round(seg.total * 16)))
      const offsets: number[] = []
      const directions: number[] = []
      for (let k = 0; k < count; k++) {
        offsets.push(k / count)
        // Alternate directions for lively bidirectional corridor traffic
        directions.push(k % 2 === 0 ? 1 : -1)
      }
      tracks.push({
        corridorCode: feat.properties.corridorCode,
        mode: feat.properties.mode,
        coords: seg.line,
        cumDist: seg.cumDist,
        totalDist: seg.total,
        offsets,
        directions,
      })
    }
  }
  return tracks
}

function computeBearingDeg(a: number[], b: number[], dir: number): number {
  const from = dir >= 0 ? a : b
  const to = dir >= 0 ? b : a
  const midLatRad = ((from[1]! + to[1]!) / 2) * (Math.PI / 180)
  const dx = (to[0]! - from[0]!) * Math.cos(midLatRad)
  const dy = to[1]! - from[1]!
  const rad = Math.atan2(dx, dy)
  return ((rad * 180) / Math.PI + 360) % 360
}

function sampleAlongTrack(
  track: ParticleTrack,
  t: number,
  dir: number,
): { coords: [number, number]; bearing: number } {
  const frac = ((t % 1) + 1) % 1
  const target = frac * track.totalDist
  const { cumDist, coords } = track
  for (let i = 1; i < cumDist.length; i++) {
    if (cumDist[i]! >= target) {
      const prev = cumDist[i - 1]!
      const segLen = Math.max(1e-9, cumDist[i]! - prev)
      const ratio = (target - prev) / segLen
      const a = coords[i - 1]!
      const b = coords[i]!
      return {
        coords: [a[0]! + (b[0]! - a[0]!) * ratio, a[1]! + (b[1]! - a[1]!) * ratio],
        bearing: computeBearingDeg(a, b, dir),
      }
    }
  }
  const n = coords.length
  return {
    coords: [coords[n - 1]![0]!, coords[n - 1]![1]!],
    bearing: computeBearingDeg(coords[n - 2]!, coords[n - 1]!, dir),
  }
}

export function useLandPlaybackLayer() {
  let tracks: ParticleTrack[] = []
  let speedByCorridor = new Map<string, number>()
  let statusByCorridor = new Map<string, TrafficStatus>()
  let dimmedByCorridor = new Map<string, boolean>()
  let currentFocus: MapFocusState = {
    bottleneckFocus: false,
    selectedKind: 'none',
    selectedCode: null,
    linkedZoneCode: null,
  }
  let rafId: number | null = null
  let lastTickMs = 0
  let lastRenderMs = 0
  let activeMap: MapLibreMap | null = null
  let particlesEnabled = true
  let landVisible = true
  let highwaysVisible = true
  let railVisible = true
  let hubsVisible = true
  let pixelMode = false
  let playbackRunning = false
  let playbackSpeed = 5

  function setPlaybackState(running: boolean, speedMultiplier: number): void {
    playbackRunning = running
    playbackSpeed = Math.max(1, speedMultiplier)
    if (!running) {
      renderParticles()
    }
  }

  function minDistToHub(coords: number[][][], hx: number, hy: number): number {
    let best = Infinity
    for (const seg of coords) {
      for (const pt of seg) {
        const d = Math.hypot((pt[0] ?? 0) - hx, (pt[1] ?? 0) - hy)
        if (d < best) best = d
      }
    }
    return best
  }

  function applyHubLayerVisibility(map: MapLibreMap): void {
    const showAnyHub = landVisible && hubsVisible
    if (map.getLayer('land-hub-spotlight')) {
      map.setLayoutProperty('land-hub-spotlight', 'visibility', showAnyHub ? 'visible' : 'none')
    }
    if (map.getLayer('land-hub-pulse')) {
      map.setLayoutProperty('land-hub-pulse', 'visibility', showAnyHub && !pixelMode ? 'visible' : 'none')
    }
    if (map.getLayer('land-hub-core')) {
      map.setLayoutProperty('land-hub-core', 'visibility', showAnyHub && !pixelMode ? 'visible' : 'none')
    }
    if (map.getLayer('land-hub-pixel')) {
      map.setLayoutProperty('land-hub-pixel', 'visibility', showAnyHub && pixelMode ? 'visible' : 'none')
    }
    if (map.getLayer('land-hub-labels')) {
      map.setLayoutProperty('land-hub-labels', 'visibility', showAnyHub ? 'visible' : 'none')
    }
  }

  function setPixelMode(map: MapLibreMap, enabled: boolean): void {
    pixelMode = enabled
    if (enabled) registerAllPixelSprites(map)
    for (const id of ['land-highway-casing', 'land-highway-line']) {
      if (map.getLayer(id)) {
        map.setLayoutProperty(id, 'line-cap', enabled ? 'butt' : 'round')
        map.setLayoutProperty(id, 'line-join', enabled ? 'miter' : 'round')
      }
    }
    for (const id of ['land-rail-base', 'land-rail-tie']) {
      if (map.getLayer(id)) {
        map.setLayoutProperty(id, 'line-join', enabled ? 'miter' : 'round')
      }
    }
    applyHubLayerVisibility(map)
    renderParticles()
  }

  function applyTheme(map: MapLibreMap, isDark: boolean): void {
    if (map.getLayer('land-highway-casing')) {
      map.setPaintProperty(
        'land-highway-casing',
        'line-color',
        isDark ? 'rgba(2, 6, 23, 0.88)' : 'rgba(15, 23, 42, 0.50)',
      )
    }
    for (const id of ['land-corridor-labels', 'land-hub-labels']) {
      if (map.getLayer(id)) {
        map.setPaintProperty(id, 'text-color', isDark ? '#F8FAFC' : '#0F172A')
        map.setPaintProperty(
          id,
          'text-halo-color',
          isDark ? 'rgba(15, 23, 42, 0.92)' : 'rgba(255, 255, 255, 0.92)',
        )
      }
    }
    if (map.getLayer('land-hub-pulse')) {
      map.setPaintProperty('land-hub-pulse', 'circle-opacity', [
        '*',
        ['coalesce', ['get', 'hubOpacity'], 1],
        isDark ? 0.24 : 0.16,
      ])
    }
  }

  function addLayers(map: MapLibreMap, beforeLayerId?: string): void {
    activeMap = map
    registerLandVehicleIcons(map)
    registerAllPixelSprites(map)

    if (!map.getSource('land-corridors')) {
      map.addSource('land-corridors', {
        type: 'geojson',
        data: EMPTY_FC as never,
        attribution: 'Roads & rail © <a href="https://www.openstreetmap.org/copyright">OpenStreetMap contributors</a>',
      })
    }
    if (!map.getSource('land-flow-particles')) {
      map.addSource('land-flow-particles', { type: 'geojson', data: EMPTY_FC as never })
    }
    if (!map.getSource('land-hubs')) {
      map.addSource('land-hubs', { type: 'geojson', data: EMPTY_FC as never })
    }

    const before = beforeLayerId && map.getLayer(beforeLayerId) ? beforeLayerId : undefined

    if (!map.getLayer('land-highway-casing')) {
      map.addLayer(
        {
          id: 'land-highway-casing',
          type: 'line',
          source: 'land-corridors',
          filter: ['==', ['get', 'mode'], 'HIGHWAY'],
          layout: { 'line-cap': 'round', 'line-join': 'round' },
          paint: {
            'line-color': 'rgba(15, 23, 42, 0.55)',
            'line-width': [
              'interpolate',
              ['linear'],
              ['zoom'],
              9, ['+', 3.2, ['coalesce', ['get', 'widthBoost'], 0.8]],
              12, ['+', 5.0, ['*', ['coalesce', ['get', 'widthBoost'], 0.8], 1.2]],
              14, ['+', 7.2, ['*', ['coalesce', ['get', 'widthBoost'], 0.8], 1.5]],
            ],
            'line-opacity': ['coalesce', ['get', 'casingOpacity'], 0.55],
          },
        },
        before,
      )
    }

    if (!map.getLayer('land-highway-line')) {
      map.addLayer(
        {
          id: 'land-highway-line',
          type: 'line',
          source: 'land-corridors',
          filter: ['==', ['get', 'mode'], 'HIGHWAY'],
          layout: { 'line-cap': 'round', 'line-join': 'round' },
          paint: {
            'line-color': ['coalesce', ['get', 'color'], '#10b981'],
            'line-width': [
              'interpolate',
              ['linear'],
              ['zoom'],
              9, ['+', 1.8, ['coalesce', ['get', 'widthBoost'], 0.8]],
              12, ['+', 2.8, ['*', ['coalesce', ['get', 'widthBoost'], 0.8], 1.2]],
              14, ['+', 4.2, ['*', ['coalesce', ['get', 'widthBoost'], 0.8], 1.5]],
            ],
            'line-opacity': ['coalesce', ['get', 'lineOpacity'], 0.72],
          },
        },
        before,
      )
    }

    if (!map.getLayer('land-rail-base')) {
      map.addLayer(
        {
          id: 'land-rail-base',
          type: 'line',
          source: 'land-corridors',
          filter: ['==', ['get', 'mode'], 'RAIL'],
          layout: { 'line-cap': 'butt', 'line-join': 'round' },
          paint: {
            'line-color': ['coalesce', ['get', 'color'], '#0891b2'],
            'line-width': [
              'interpolate',
              ['linear'],
              ['zoom'],
              9, ['+', 2.0, ['*', ['coalesce', ['get', 'widthBoost'], 0.8], 0.7]],
              12, ['+', 3.0, ['*', ['coalesce', ['get', 'widthBoost'], 0.8], 0.9]],
              14, ['+', 4.4, ['*', ['coalesce', ['get', 'widthBoost'], 0.8], 1.2]],
            ],
            'line-opacity': ['coalesce', ['get', 'lineOpacity'], 0.8],
          },
        },
        before,
      )
    }

    if (!map.getLayer('land-rail-tie')) {
      map.addLayer(
        {
          id: 'land-rail-tie',
          type: 'line',
          source: 'land-corridors',
          filter: ['==', ['get', 'mode'], 'RAIL'],
          layout: { 'line-cap': 'butt', 'line-join': 'round' },
          paint: {
            'line-color': '#f8fafc',
            'line-width': ['interpolate', ['linear'], ['zoom'], 9, 1.0, 12, 1.6, 14, 2.3],
            'line-dasharray': [1.6, 2.6],
            'line-opacity': ['coalesce', ['get', 'tieOpacity'], 0.76],
          },
        },
        before,
      )
    }

    if (!map.getLayer('land-corridor-labels')) {
      map.addLayer(
        {
          id: 'land-corridor-labels',
          type: 'symbol',
          source: 'land-corridors',
          minzoom: 10.8,
          layout: {
            'symbol-placement': 'line',
            'text-field': ['coalesce', ['get', 'roadRef'], ['get', 'nameZh']],
            'text-size': 10.5,
            'symbol-spacing': 320,
            'text-allow-overlap': false,
          },
          paint: {
            'text-color': '#0f172a',
            'text-halo-color': 'rgba(255,255,255,0.92)',
            'text-halo-width': 1.5,
            'text-opacity': ['coalesce', ['get', 'labelOpacity'], 0.9],
          },
        },
        before,
      )
    }

    if (!map.getLayer('land-hub-spotlight')) {
      map.addLayer(
        {
          id: 'land-hub-spotlight',
          type: 'circle',
          source: 'land-hubs',
          filter: ['==', ['get', 'isEmphasized'], true],
          paint: {
            'circle-radius': ['interpolate', ['linear'], ['zoom'], 9, 15, 12, 22, 14, 28],
            'circle-color': ['coalesce', ['get', 'color'], '#f59e0b'],
            'circle-opacity': 0.22,
            'circle-stroke-color': ['coalesce', ['get', 'color'], '#f59e0b'],
            'circle-stroke-width': 2.5,
            'circle-stroke-opacity': 0.92,
          },
        },
        before,
      )
    }

    if (!map.getLayer('land-hub-pulse')) {
      map.addLayer(
        {
          id: 'land-hub-pulse',
          type: 'circle',
          source: 'land-hubs',
          paint: {
            'circle-radius': ['+', 11, ['*', ['coalesce', ['get', 'queueWaitMin'], 12], 0.2]],
            'circle-color': ['coalesce', ['get', 'color'], '#10b981'],
            'circle-opacity': ['*', ['coalesce', ['get', 'hubOpacity'], 1], 0.16],
            'circle-stroke-color': ['coalesce', ['get', 'color'], '#10b981'],
            'circle-stroke-width': 1.2,
            'circle-stroke-opacity': ['*', ['coalesce', ['get', 'hubOpacity'], 1], 0.45],
          },
        },
        before,
      )
    }

    if (!map.getLayer('land-hub-core')) {
      map.addLayer(
        {
          id: 'land-hub-core',
          type: 'circle',
          source: 'land-hubs',
          paint: {
            'circle-radius': ['case', ['==', ['get', 'hubType'], 'INTERMODAL_YARD'], 7.8, 6.5],
            'circle-color': ['case', ['==', ['get', 'hubType'], 'INTERMODAL_YARD'], '#0f172a', '#ffffff'],
            'circle-stroke-color': ['coalesce', ['get', 'color'], '#10b981'],
            'circle-stroke-width': 2.8,
            'circle-opacity': ['coalesce', ['get', 'hubOpacity'], 1],
            'circle-stroke-opacity': ['coalesce', ['get', 'hubOpacity'], 1],
          },
        },
        before,
      )
    }

    if (!map.getLayer('land-hub-pixel')) {
      map.addLayer(
        {
          id: 'land-hub-pixel',
          type: 'symbol',
          source: 'land-hubs',
          layout: {
            visibility: 'none',
            'icon-image': ['get', 'hubIconName'],
            'icon-allow-overlap': true,
            'icon-ignore-placement': true,
            'icon-size': [
              'interpolate',
              ['linear'],
              ['zoom'],
              9, 0.72,
              11, 0.92,
              13, 1.12,
              15, 1.28,
            ],
          },
          paint: {
            'icon-opacity': ['coalesce', ['get', 'hubOpacity'], 1],
          },
        },
        before,
      )
    }

    if (!map.getLayer('land-hub-labels')) {
      map.addLayer(
        {
          id: 'land-hub-labels',
          type: 'symbol',
          source: 'land-hubs',
          minzoom: 10.6,
          layout: {
            'text-field': [
              'concat',
              ['get', 'shortLabel'],
              '\n',
              ['to-string', ['round', ['coalesce', ['get', 'queueWaitMin'], 0]]],
              'm',
            ],
            'text-size': 10,
            'text-offset': [0, 1.6],
            'text-anchor': 'top',
            'text-allow-overlap': false,
          },
          paint: {
            'text-color': '#0f172a',
            'text-halo-color': 'rgba(255,255,255,0.92)',
            'text-halo-width': 1.4,
            'text-opacity': ['coalesce', ['get', 'hubOpacity'], 1],
          },
        },
        before,
      )
    }

    // Directional semi-truck & freight train markers moving smoothly along corridors
    if (!map.getLayer('land-flow-vehicles')) {
      map.addLayer(
        {
          id: 'land-flow-vehicles',
          type: 'symbol',
          source: 'land-flow-particles',
          layout: {
            'icon-image': ['get', 'iconName'],
            'icon-rotate': ['get', 'bearing'],
            'icon-rotation-alignment': 'map',
            'icon-allow-overlap': true,
            'icon-ignore-placement': true,
            'icon-size': [
              'interpolate',
              ['linear'],
              ['zoom'],
              9, 0.46,
              11, 0.64,
              13, 0.82,
              15, 0.96,
            ],
          },
          paint: {
            'icon-opacity': ['case', ['==', ['get', 'dimmed'], true], 0.16, 1],
          },
        },
        before,
      )
    }
  }

  function applyVisibility(
    map: MapLibreMap,
    opts: { showLand: boolean; showHighways: boolean; showRail: boolean; showHubs: boolean; showParticles: boolean },
  ): void {
    landVisible = opts.showLand
    highwaysVisible = opts.showHighways
    railVisible = opts.showRail
    hubsVisible = opts.showHubs
    particlesEnabled = opts.showParticles

    const hwyVis = opts.showLand && opts.showHighways ? 'visible' : 'none'
    const railVis = opts.showLand && opts.showRail ? 'visible' : 'none'
    const lblVis = opts.showLand && (opts.showHighways || opts.showRail) ? 'visible' : 'none'
    const vehVis = opts.showLand && opts.showParticles && (opts.showHighways || opts.showRail) ? 'visible' : 'none'

    for (const id of ['land-highway-casing', 'land-highway-line']) {
      if (map.getLayer(id)) map.setLayoutProperty(id, 'visibility', hwyVis)
    }
    for (const id of ['land-rail-base', 'land-rail-tie']) {
      if (map.getLayer(id)) map.setLayoutProperty(id, 'visibility', railVis)
    }
    applyHubLayerVisibility(map)
    if (map.getLayer('land-corridor-labels')) {
      map.setLayoutProperty('land-corridor-labels', 'visibility', lblVis)
    }
    if (map.getLayer('land-flow-vehicles')) {
      map.setLayoutProperty('land-flow-vehicles', 'visibility', vehVis)
    }
    if (!opts.showLand || !opts.showParticles) {
      const src = map.getSource('land-flow-particles') as GeoJSONSource | undefined
      src?.setData(EMPTY_FC as never)
    }
  }

  function updateData(
    map: MapLibreMap,
    network: LandNetworkResponse | null,
    corridorMap: Map<string, LandCorridorTuple>,
    hubMap: Map<string, LandHubTuple>,
    selectedCode?: string | null,
    focus?: MapFocusState,
  ): void {
    activeMap = map
    const resolvedFocus: MapFocusState = focus ?? {
      bottleneckFocus: false,
      selectedKind: selectedCode ? 'corridor' : 'none',
      selectedCode: selectedCode ?? null,
      linkedZoneCode: null,
    }
    currentFocus = resolvedFocus

    if (!network) {
      tracks = []
      ;(map.getSource('land-corridors') as GeoJSONSource | undefined)?.setData(EMPTY_FC as never)
      ;(map.getSource('land-hubs') as GeoJSONSource | undefined)?.setData(EMPTY_FC as never)
      ;(map.getSource('land-flow-particles') as GeoJSONSource | undefined)?.setData(EMPTY_FC as never)
      return
    }

    if (
      tracks.length === 0 ||
      tracks[0]?.corridorCode.slice(0, 5) !== network.portCode
    ) {
      tracks = buildParticleTracks(network)
    }

    // Per-frame congestion ranks so bottleneck focus always highlights real pressure points
    const rankedCorridors = network.corridors.features
      .map((f) => ({
        code: f.properties.corridorCode,
        ci: corridorMap.get(f.properties.corridorCode)?.[3] ?? 28,
      }))
      .sort((a, b) => b.ci - a.ci)
    const topCorridorSet = new Set(rankedCorridors.slice(0, 2).map((r) => r.code))

    const rankedHubs = network.hubs.features
      .map((h) => ({
        code: h.properties.hubCode,
        queue: hubMap.get(h.properties.hubCode)?.[1] ?? 14,
        ci: hubMap.get(h.properties.hubCode)?.[4] ?? 34,
      }))
      .sort((a, b) => b.queue - a.queue)
    const topHubCode = rankedHubs[0]?.code ?? null

    // Find feeder corridors related to the currently selected hub
    const relatedCorridorSet = new Set<string>()
    if (resolvedFocus.selectedKind === 'hub' && resolvedFocus.selectedCode) {
      const selHub = network.hubs.features.find(
        (h) => h.properties.hubCode === resolvedFocus.selectedCode,
      )
      if (selHub) {
        const [hx, hy] = selHub.geometry.coordinates
        const withDist = network.corridors.features
          .map((c) => {
            const modeOk =
              selHub.properties.mode === 'MULTIMODAL' ||
              (selHub.properties.mode === 'RAIL' && c.properties.mode === 'RAIL') ||
              (selHub.properties.mode === 'ROAD' && c.properties.mode === 'HIGHWAY')
            return {
              code: c.properties.corridorCode,
              dist: minDistToHub(c.geometry.coordinates, hx, hy),
              modeOk,
            }
          })
          .sort((a, b) => a.dist - b.dist)
        for (const item of withDist) {
          if (item.modeOk && item.dist <= 0.025) {
            relatedCorridorSet.add(item.code)
          }
        }
        if (relatedCorridorSet.size === 0) {
          for (const item of withDist.slice(0, 2)) {
            relatedCorridorSet.add(item.code)
          }
        }
      }
    }

    const nextSpeed = new Map<string, number>()
    const nextStatus = new Map<string, TrafficStatus>()
    const nextDimmed = new Map<string, boolean>()

    const corridorFeatures = network.corridors.features.map((f) => {
      const code = f.properties.corridorCode
      const tuple = corridorMap.get(code)
      const ci = tuple ? tuple[3] : 28
      const speed = tuple ? tuple[1] : f.properties.freeFlowSpeedKph * 0.78
      const volume = tuple ? tuple[2] : Math.round(f.properties.capacityVehPerHr * 0.45)
      const status = statusFromCi(ci, tuple?.[4])
      const color = congestionColorHex(ci, f.properties.mode === 'RAIL')
      const isBottleneck = ci >= 45 || topCorridorSet.has(code)

      // Compute congestion-scaled base hierarchy
      let lineOpacity = ci >= 55 ? 0.98 : ci >= 30 ? 0.78 : 0.50
      let casingOpacity = ci >= 55 ? 0.85 : ci >= 30 ? 0.62 : 0.36
      let tieOpacity = ci >= 55 ? 0.94 : ci >= 30 ? 0.78 : 0.52
      let labelOpacity = ci >= 55 ? 1.0 : ci >= 30 ? 0.88 : 0.68
      let widthBoost = ci >= 55 ? 2.4 : ci >= 30 ? 1.2 : 0.3
      let isDimmed = false
      let isEmphasized = false

      if (resolvedFocus.selectedKind === 'corridor') {
        if (code === resolvedFocus.selectedCode) {
          lineOpacity = 1
          casingOpacity = 0.92
          tieOpacity = 0.96
          labelOpacity = 1
          widthBoost = 2.8
          isEmphasized = true
        } else {
          lineOpacity = 0.18
          casingOpacity = 0.12
          tieOpacity = 0.18
          labelOpacity = 0.18
          widthBoost = 0
          isDimmed = true
        }
      } else if (resolvedFocus.selectedKind === 'hub') {
        if (relatedCorridorSet.has(code)) {
          lineOpacity = 0.96
          casingOpacity = 0.86
          tieOpacity = 0.95
          labelOpacity = 1
          widthBoost = 2.2
          isEmphasized = true
        } else {
          lineOpacity = 0.18
          casingOpacity = 0.12
          tieOpacity = 0.18
          labelOpacity = 0.18
          widthBoost = 0
          isDimmed = true
        }
      } else if (resolvedFocus.selectedKind === 'vessel') {
        lineOpacity = 0.22
        casingOpacity = 0.14
        tieOpacity = 0.20
        labelOpacity = 0.20
        widthBoost = 0
        isDimmed = true
      } else if (resolvedFocus.bottleneckFocus) {
        if (isBottleneck) {
          lineOpacity = 1
          casingOpacity = 0.90
          tieOpacity = 0.96
          labelOpacity = 1
          widthBoost = 2.6
          isEmphasized = true
        } else {
          lineOpacity = 0.16
          casingOpacity = 0.10
          tieOpacity = 0.16
          labelOpacity = 0.16
          widthBoost = 0
          isDimmed = true
        }
      }

      nextSpeed.set(code, speed)
      nextStatus.set(code, status)
      nextDimmed.set(code, isDimmed)
      return {
        type: 'Feature',
        id: f.id,
        geometry: f.geometry,
        properties: {
          ...f.properties,
          avgSpeedKph: speed,
          volumeVehPerHr: volume,
          congestionIndex: ci,
          status,
          color,
          isBottleneck,
          isDimmed,
          isEmphasized,
          lineOpacity,
          casingOpacity,
          tieOpacity,
          labelOpacity,
          widthBoost,
          selected: resolvedFocus.selectedKind === 'corridor' && resolvedFocus.selectedCode === code,
        },
      }
    })

    const hubFeatures = network.hubs.features.map((h) => {
      const code = h.properties.hubCode
      const tuple = hubMap.get(code)
      const queueWaitMin = tuple ? tuple[1] : 14
      const throughput = tuple ? tuple[2] : Math.round(h.properties.capacityTeuPerHr * 0.52)
      const utilizationPct = tuple ? tuple[3] : 52
      const ci = tuple ? tuple[4] : 34
      const status = statusFromCi(ci, tuple?.[5])
      const color = congestionColorHex(ci, false)
      const isBottleneck = queueWaitMin >= 18 || ci >= 45 || code === topHubCode
      const shortLabel = h.properties.nameZh
        .replace(/码头闸口|内陆场站|铁水联运场站|码头铁路场站|内陆多式联运场站|内陆铁路编组场|集装箱/g, '')
        .trim()

      let hubOpacity = 1
      let isEmphasized = false
      if (resolvedFocus.selectedKind === 'hub') {
        if (code === resolvedFocus.selectedCode) {
          hubOpacity = 1
          isEmphasized = true
        } else {
          hubOpacity = 0.22
        }
      } else if (resolvedFocus.selectedKind === 'corridor' || resolvedFocus.selectedKind === 'vessel') {
        hubOpacity = 0.22
      } else if (resolvedFocus.bottleneckFocus) {
        if (isBottleneck) {
          hubOpacity = 1
          isEmphasized = true
        } else {
          hubOpacity = 0.16
        }
      }

      return {
        type: 'Feature',
        id: h.id,
        geometry: h.geometry,
        properties: {
          ...h.properties,
          shortLabel: shortLabel.slice(0, 12),
          queueWaitMin,
          throughputTeuPerHr: throughput,
          utilizationPct,
          congestionIndex: ci,
          status,
          color,
          isBottleneck,
          isEmphasized,
          hubOpacity,
          hubIconName: getPixelHubIconName(h.properties.hubType, status),
          selected: resolvedFocus.selectedKind === 'hub' && resolvedFocus.selectedCode === code,
        },
      }
    })

    speedByCorridor = nextSpeed
    statusByCorridor = nextStatus
    dimmedByCorridor = nextDimmed
    ;(map.getSource('land-corridors') as GeoJSONSource | undefined)?.setData({
      type: 'FeatureCollection',
      features: corridorFeatures,
    } as never)
    ;(map.getSource('land-hubs') as GeoJSONSource | undefined)?.setData({
      type: 'FeatureCollection',
      features: hubFeatures,
    } as never)
    // Paint moving vehicles immediately whenever data changes
    renderParticles()
  }

  function renderParticles(): void {
    if (!activeMap || !landVisible || !particlesEnabled || !tracks.length) return
    const features: unknown[] = []
    for (const track of tracks) {
      if (track.mode === 'HIGHWAY' && !highwaysVisible) continue
      if (track.mode === 'RAIL' && !railVisible) continue
      const dimmed = dimmedByCorridor.get(track.corridorCode) ?? false
      // Hide clutter vehicles on non-bottleneck corridors during Bottleneck Focus mode
      if (currentFocus.bottleneckFocus && currentFocus.selectedKind === 'none' && dimmed) {
        continue
      }
      const status = statusByCorridor.get(track.corridorCode) ?? 'FREE'
      const iconName = pixelMode
        ? getPixelVehicleIconName(track.mode, status)
        : getLandVehicleIconName(track.mode, status)
      for (let i = 0; i < track.offsets.length; i++) {
        const dir = track.directions[i] ?? 1
        const sample = sampleAlongTrack(track, track.offsets[i]!, dir)
        features.push({
          type: 'Feature',
          geometry: { type: 'Point', coordinates: sample.coords },
          properties: {
            corridorCode: track.corridorCode,
            mode: track.mode,
            iconName,
            bearing: sample.bearing,
            dimmed,
          },
        })
      }
    }
    ;(activeMap.getSource('land-flow-particles') as GeoJSONSource | undefined)?.setData({
      type: 'FeatureCollection',
      features,
    } as never)
  }

  function startLoop(): void {
    if (rafId !== null) return
    lastTickMs = performance.now()
    lastRenderMs = lastTickMs
    const tick = (now: number) => {
      const dtSec = Math.min(0.1, (now - lastTickMs) / 1000)
      lastTickMs = now
      if (activeMap && landVisible && particlesEnabled && tracks.length && playbackRunning) {
        const speedScale = 0.25 + Math.sqrt(Math.max(1, playbackSpeed)) * 0.20
        for (const track of tracks) {
          const speed = speedByCorridor.get(track.corridorCode) ?? (track.mode === 'RAIL' ? 42 : 68)
          // Visual speed proportional to real corridor speed AND timeline playback multiplier
          const progressPerSec = (speed / 100) * speedScale * (track.mode === 'RAIL' ? 0.030 : 0.044) / Math.max(0.1, track.totalDist * 3.8)
          for (let i = 0; i < track.offsets.length; i++) {
            const dir = track.directions[i] ?? 1
            track.offsets[i] = ((track.offsets[i]! + dir * progressPerSec * dtSec) % 1 + 1) % 1
          }
        }
        // Throttle GeoJSON push to ~25 fps for buttery smoothness without starving vessels
        if (now - lastRenderMs >= 40) {
          lastRenderMs = now
          renderParticles()
        }
      }
      rafId = window.requestAnimationFrame(tick)
    }
    rafId = window.requestAnimationFrame(tick)
  }

  function stopLoop(): void {
    if (rafId !== null) {
      window.cancelAnimationFrame(rafId)
      rafId = null
    }
  }

  return {
    addLayers,
    applyVisibility,
    applyTheme,
    setPixelMode,
    setPlaybackState,
    updateData,
    startLoop,
    stopLoop,
    renderParticles,
  }
}
