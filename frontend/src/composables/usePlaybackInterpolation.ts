import { computed, onBeforeUnmount, ref } from 'vue'
import type { PlaybackFrame, PlaybackResponse, VesselCategory } from '../types/api'
import { getPixelVesselIconName } from '../utils/pixelSprites'
import { getVesselIconName } from '../utils/vesselIcons'

export interface InterpolatedStats {
  activeCount: number
  movingCount: number
  anchoredCount: number
}

export interface GeoJsonFeatureCollection {
  type: 'FeatureCollection'
  features: Array<{
    type: 'Feature'
    geometry: {
      type: 'Point' | 'LineString'
      coordinates: number[] | number[][]
    }
    properties: Record<string, unknown>
  }>
}

function lerpAngleDeg(a: number, b: number, t: number): number {
  const diff = ((((b - a) % 360) + 540) % 360) - 180
  return ((a + diff * t) % 360 + 360) % 360
}

function buildFrameLookup(frames: PlaybackFrame[]): Array<{ tsMs: number; map: Map<number, PlaybackFrame['points'][number]> }> {
  return frames.map((f) => {
    const map = new Map<number, PlaybackFrame['points'][number]>()
    for (const pt of f.points) {
      map.set(pt[0], pt)
    }
    return { tsMs: Date.parse(f.ts), map }
  })
}

export function usePlaybackInterpolation(
  onRenderFrame: (
    movingVessels: GeoJsonFeatureCollection,
    stationaryVessels: GeoJsonFeatureCollection,
    wakes: GeoJsonFeatureCollection,
  ) => void,
) {
  const isPlaying = ref(false)
  /** Multiplier: 1 -> 60 real sec/sec (1m/s), 2 -> 2m/s, 5 -> 5m/s, 15 -> 15m/s */
  const speedMultiplier = ref<1 | 2 | 5 | 15>(5)
  const currentEpochMs = ref(0)
  const startEpochMs = ref(0)
  const endEpochMs = ref(0)
  const currentFrameIndex = ref(0)
  const stats = ref<InterpolatedStats>({ activeCount: 0, movingCount: 0, anchoredCount: 0 })

  let dataset: PlaybackResponse | null = null
  let parsedFrames: Array<{ tsMs: number; map: Map<number, PlaybackFrame['points'][number]> }> = []
  let selectedMmsiRef: number | null = null
  let pixelMode = false
  let rafId: number | null = null
  let lastPerfMs = 0
  let lastHudSyncPerfMs = 0
  let simEpochMs = 0

  const progressRatio = computed(() => {
    const span = endEpochMs.value - startEpochMs.value
    if (span <= 0) return 0
    return Math.max(0, Math.min(1, (currentEpochMs.value - startEpochMs.value) / span))
  })

  function setDataset(
    data: PlaybackResponse | null,
    selectedMmsi: number | null = null,
    options?: { preservePlaying?: boolean },
  ): void {
    const wasPlaying = isPlaying.value
    pause()
    dataset = data
    selectedMmsiRef = selectedMmsi
    if (!data || !data.frames.length) {
      parsedFrames = []
      startEpochMs.value = Date.parse(data?.start ?? '2024-07-01T12:00:00Z')
      endEpochMs.value = Date.parse(data?.end ?? '2024-07-01T15:00:00Z')
      simEpochMs = startEpochMs.value
      currentEpochMs.value = simEpochMs
      currentFrameIndex.value = 0
      stats.value = { activeCount: 0, movingCount: 0, anchoredCount: 0 }
      onRenderFrame(
        { type: 'FeatureCollection', features: [] },
        { type: 'FeatureCollection', features: [] },
        { type: 'FeatureCollection', features: [] },
      )
      return
    }

    parsedFrames = buildFrameLookup(data.frames)
    startEpochMs.value = parsedFrames[0]!.tsMs
    endEpochMs.value = parsedFrames[parsedFrames.length - 1]!.tsMs
    simEpochMs = startEpochMs.value
    currentEpochMs.value = simEpochMs
    currentFrameIndex.value = 0
    emitAtEpoch(simEpochMs, true)
    if (options?.preservePlaying && wasPlaying && parsedFrames.length >= 2) {
      play()
    }
  }

  function setSelectedMmsi(mmsi: number | null): void {
    selectedMmsiRef = mmsi
    if (dataset && parsedFrames.length) {
      emitAtEpoch(simEpochMs, true)
    }
  }

  function setPixelMode(enabled: boolean): void {
    if (pixelMode === enabled) return
    pixelMode = enabled
    if (dataset && parsedFrames.length) {
      emitAtEpoch(simEpochMs, true)
    }
  }

  function findBracket(epochMs: number): { idx0: number; idx1: number; alpha: number } {
    const n = parsedFrames.length
    if (n <= 1) return { idx0: 0, idx1: 0, alpha: 0 }
    if (epochMs <= parsedFrames[0]!.tsMs) return { idx0: 0, idx1: 1, alpha: 0 }
    if (epochMs >= parsedFrames[n - 1]!.tsMs) return { idx0: n - 1, idx1: n - 1, alpha: 0 }

    let lo = 0
    let hi = n - 1
    while (lo + 1 < hi) {
      const mid = (lo + hi) >> 1
      if (parsedFrames[mid]!.tsMs <= epochMs) lo = mid
      else hi = mid
    }
    const t0 = parsedFrames[lo]!.tsMs
    const t1 = parsedFrames[hi]!.tsMs
    const alpha = t1 > t0 ? Math.max(0, Math.min(1, (epochMs - t0) / (t1 - t0))) : 0
    return { idx0: lo, idx1: hi, alpha }
  }

  function emitAtEpoch(epochMs: number, forceHudSync = false): void {
    if (!dataset || !parsedFrames.length) return
    const { idx0, idx1, alpha } = findBracket(epochMs)
    const frame0 = parsedFrames[idx0]!
    const frame1 = parsedFrames[idx1]!

    const movingFeatures: GeoJsonFeatureCollection['features'] = []
    const stationaryFeatures: GeoJsonFeatureCollection['features'] = []
    const wakeFeatures: GeoJsonFeatureCollection['features'] = []

    let movingCount = 0
    let anchoredCount = 0

    for (const [mmsi, pt0] of frame0.map.entries()) {
      const pt1 = frame1.map.get(mmsi)
      const lon = pt1 ? pt0[1] + (pt1[1] - pt0[1]) * alpha : pt0[1]
      const lat = pt1 ? pt0[2] + (pt1[2] - pt0[2]) * alpha : pt0[2]

      const sog0 = pt0[3] ?? 0
      const sog1 = pt1?.[3] ?? sog0
      const sog = Math.round((sog0 + (sog1 - sog0) * alpha) * 10) / 10

      const rot0 = pt0[5] ?? pt0[4] ?? 0
      const rot1 = pt1?.[5] ?? pt1?.[4] ?? rot0
      const rotation = Math.round(lerpAngleDeg(rot0, rot1, alpha) * 10) / 10

      const meta = dataset.vessels[String(mmsi)]
      const category: VesselCategory = meta?.vesselCategory ?? 'OTHER'
      const isMoving = sog >= 0.8
      const isSelected = selectedMmsiRef === mmsi
      if (isMoving) movingCount++
      else anchoredCount++

      // Smooth fade weights avoid hard pop-in/out across the 0.8 kn boundary
      const heatWeight = isMoving
        ? 0
        : Math.max(0.25, Math.min(1, (0.85 - sog) / 0.45))
      const motionOpacity = isSelected
        ? 1
        : isMoving
          ? Math.round((0.72 + 0.28 * Math.min(1, Math.max(0, (sog - 0.8) / 1.2))) * 100) / 100
          : 1

      const feature: GeoJsonFeatureCollection['features'][number] = {
        type: 'Feature',
        geometry: { type: 'Point', coordinates: [lon, lat] },
        properties: {
          mmsi,
          vesselName: meta?.vesselName ?? `MMSI ${mmsi}`,
          vesselCategory: category,
          sog,
          cog: pt0[4] ?? rotation,
          heading: pt0[5] ?? null,
          navStatus: pt0[6] ?? null,
          rotation,
          iconName: pixelMode
            ? getPixelVesselIconName(category, isMoving)
            : getVesselIconName(category, isMoving),
          isMoving,
          selected: isSelected,
          heatWeight: Math.round(heatWeight * 100) / 100,
          motionOpacity,
        },
      }

      if (isMoving || isSelected) {
        movingFeatures.push(feature)
      } else {
        stationaryFeatures.push(feature)
      }

      // Short recent wake (up to 3 prior frame steps)
      if (isMoving) {
        const wakeCoords: number[][] = []
        const backStart = Math.max(0, idx0 - 3)
        for (let bi = backStart; bi <= idx0; bi++) {
          const prev = parsedFrames[bi]!.map.get(mmsi)
          if (prev) wakeCoords.push([prev[1], prev[2]])
        }
        wakeCoords.push([lon, lat])
        if (wakeCoords.length >= 2) {
          wakeFeatures.push({
            type: 'Feature',
            geometry: { type: 'LineString', coordinates: wakeCoords },
            properties: {
              mmsi,
              vesselCategory: category,
              selected: isSelected,
            },
          })
        }
      }
    }

    onRenderFrame(
      { type: 'FeatureCollection', features: movingFeatures },
      { type: 'FeatureCollection', features: stationaryFeatures },
      { type: 'FeatureCollection', features: wakeFeatures },
    )

    const nowPerf = performance.now()
    if (forceHudSync || nowPerf - lastHudSyncPerfMs >= 85) {
      lastHudSyncPerfMs = nowPerf
      currentEpochMs.value = epochMs
      currentFrameIndex.value = idx0
      stats.value = {
        activeCount: movingFeatures.length + stationaryFeatures.length,
        movingCount,
        anchoredCount,
      }
    }
  }

  function tick(nowPerf: number): void {
    if (!isPlaying.value || !parsedFrames.length) return
    const dtSec = Math.min(0.1, (nowPerf - lastPerfMs) / 1000)
    lastPerfMs = nowPerf

    // speedMultiplier 1x = 60 real seconds per 1 wall-clock second
    const simDeltaMs = dtSec * speedMultiplier.value * 60_000
    simEpochMs += simDeltaMs

    if (simEpochMs >= endEpochMs.value) {
      const span = Math.max(1, endEpochMs.value - startEpochMs.value)
      simEpochMs = startEpochMs.value + ((simEpochMs - startEpochMs.value) % span)
      emitAtEpoch(simEpochMs, true)
    } else {
      emitAtEpoch(simEpochMs, false)
    }
    rafId = window.requestAnimationFrame(tick)
  }

  function play(): void {
    if (!parsedFrames.length || parsedFrames.length < 2) return
    if (simEpochMs >= endEpochMs.value) {
      simEpochMs = startEpochMs.value
    }
    isPlaying.value = true
    lastPerfMs = performance.now()
    rafId = window.requestAnimationFrame(tick)
  }

  function pause(): void {
    isPlaying.value = false
    if (rafId !== null) {
      window.cancelAnimationFrame(rafId)
      rafId = null
    }
  }

  function togglePlay(): void {
    if (isPlaying.value) pause()
    else play()
  }

  function seekToEpoch(epochMs: number): void {
    simEpochMs = Math.max(startEpochMs.value, Math.min(endEpochMs.value, epochMs))
    emitAtEpoch(simEpochMs, true)
  }

  function seekToFrame(index: number): void {
    if (!parsedFrames.length) return
    const clamped = Math.max(0, Math.min(parsedFrames.length - 1, index))
    seekToEpoch(parsedFrames[clamped]!.tsMs)
  }

  function stepFrame(delta: number): void {
    pause()
    seekToFrame(currentFrameIndex.value + delta)
  }

  function setSpeed(mult: 1 | 2 | 5 | 15): void {
    speedMultiplier.value = mult
  }

  onBeforeUnmount(() => {
    pause()
  })

  return {
    isPlaying,
    speedMultiplier,
    currentEpochMs,
    startEpochMs,
    endEpochMs,
    currentFrameIndex,
    progressRatio,
    stats,
    setDataset,
    setSelectedMmsi,
    setPixelMode,
    play,
    pause,
    togglePlay,
    seekToEpoch,
    seekToFrame,
    stepFrame,
    setSpeed,
  }
}
