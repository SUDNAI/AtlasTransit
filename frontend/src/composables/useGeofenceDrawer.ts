import type { Map as MapLibreMap, MapMouseEvent } from 'maplibre-gl'
import { computed, onBeforeUnmount, ref } from 'vue'
import type { GeoJsonPolygonGeometry } from '../types/api'
import { computePolygonAreaSqKm } from '../utils/geometry'

export interface DrawerGeoJson {
  type: 'FeatureCollection'
  features: Array<{
    type: 'Feature'
    geometry: {
      type: 'Point' | 'LineString' | 'Polygon'
      coordinates: number[] | number[][] | number[][][]
    }
    properties: Record<string, unknown>
  }>
}

export function useGeofenceDrawer(onUpdateSource: (fc: DrawerGeoJson) => void) {
  const isDrawing = ref(false)
  const vertices = ref<Array<[number, number]>>([])
  const cursorCoord = ref<[number, number] | null>(null)
  const finishedGeometry = ref<GeoJsonPolygonGeometry | null>(null)

  let boundMap: MapLibreMap | null = null

  const vertexCount = computed(() => vertices.value.length)
  const areaSqKm = computed(() => {
    if (finishedGeometry.value) {
      return computePolygonAreaSqKm(finishedGeometry.value.coordinates[0] ?? [])
    }
    if (vertices.value.length >= 3) {
      const closed = [...vertices.value, vertices.value[0]!]
      return computePolygonAreaSqKm(closed)
    }
    return 0
  })

  function emitPreview(): void {
    const features: DrawerGeoJson['features'] = []
    if (finishedGeometry.value) {
      features.push({
        type: 'Feature',
        geometry: finishedGeometry.value,
        properties: { role: 'finished' },
      })
      for (const v of finishedGeometry.value.coordinates[0]!.slice(0, -1)) {
        features.push({
          type: 'Feature',
          geometry: { type: 'Point', coordinates: v },
          properties: { role: 'vertex' },
        })
      }
      onUpdateSource({ type: 'FeatureCollection', features })
      return
    }

    const pts = [...vertices.value]
    if (pts.length >= 3) {
      features.push({
        type: 'Feature',
        geometry: {
          type: 'Polygon',
          coordinates: [[...pts, pts[0]!]],
        },
        properties: { role: 'draft-poly' },
      })
    }

    const linePts = cursorCoord.value && pts.length >= 1 ? [...pts, cursorCoord.value] : pts
    if (linePts.length >= 2) {
      features.push({
        type: 'Feature',
        geometry: { type: 'LineString', coordinates: linePts },
        properties: { role: 'draft-line' },
      })
    }

    for (let i = 0; i < pts.length; i++) {
      features.push({
        type: 'Feature',
        geometry: { type: 'Point', coordinates: pts[i]! },
        properties: { role: i === 0 ? 'first-vertex' : 'vertex' },
      })
    }

    onUpdateSource({ type: 'FeatureCollection', features })
  }

  function handleClick(e: MapMouseEvent): void {
    if (!isDrawing.value || finishedGeometry.value) return
    const pt: [number, number] = [
      Math.round(e.lngLat.lng * 100000) / 100000,
      Math.round(e.lngLat.lat * 100000) / 100000,
    ]

    // Close polygon if clicking close to the first vertex with >= 3 points
    if (vertices.value.length >= 3 && boundMap) {
      const firstScreen = boundMap.project(vertices.value[0]!)
      const clickScreen = e.point
      if (Math.hypot(firstScreen.x - clickScreen.x, firstScreen.y - clickScreen.y) <= 14) {
        finishDrawing()
        return
      }
    }

    if (vertices.value.length >= 195) return
    vertices.value = [...vertices.value, pt]
    emitPreview()
  }

  function handleMouseMove(e: MapMouseEvent): void {
    if (!isDrawing.value || finishedGeometry.value || !vertices.value.length) return
    cursorCoord.value = [e.lngLat.lng, e.lngLat.lat]
    emitPreview()
  }

  function handleDblClick(e: MapMouseEvent): void {
    if (!isDrawing.value || finishedGeometry.value) return
    e.preventDefault()
    if (vertices.value.length >= 3) {
      finishDrawing()
    }
  }

  function handleKeyDown(e: KeyboardEvent): void {
    if (!isDrawing.value) return
    if (e.key === 'Escape') {
      cancelDrawing()
    } else if ((e.key === 'Backspace' || e.key === 'z') && !finishedGeometry.value) {
      undoVertex()
    }
  }

  function attachMap(map: MapLibreMap): void {
    boundMap = map
    map.on('click', handleClick)
    map.on('mousemove', handleMouseMove)
    map.on('dblclick', handleDblClick)
    window.addEventListener('keydown', handleKeyDown)
  }

  function detachMap(): void {
    if (boundMap) {
      boundMap.off('click', handleClick)
      boundMap.off('mousemove', handleMouseMove)
      boundMap.off('dblclick', handleDblClick)
      boundMap.getCanvas().style.cursor = ''
    }
    window.removeEventListener('keydown', handleKeyDown)
    boundMap = null
  }

  function startDrawing(): void {
    isDrawing.value = true
    vertices.value = []
    cursorCoord.value = null
    finishedGeometry.value = null
    if (boundMap) {
      boundMap.getCanvas().style.cursor = 'crosshair'
      boundMap.doubleClickZoom.disable()
    }
    emitPreview()
  }

  function undoVertex(): void {
    if (!vertices.value.length || finishedGeometry.value) return
    vertices.value = vertices.value.slice(0, -1)
    emitPreview()
  }

  function finishDrawing(): boolean {
    if (vertices.value.length < 3) return false
    const ring = [...vertices.value, vertices.value[0]!]
    finishedGeometry.value = {
      type: 'Polygon',
      coordinates: [ring],
    }
    cursorCoord.value = null
    if (boundMap) {
      boundMap.getCanvas().style.cursor = ''
      boundMap.doubleClickZoom.enable()
    }
    emitPreview()
    return true
  }

  function cancelDrawing(): void {
    isDrawing.value = false
    vertices.value = []
    cursorCoord.value = null
    finishedGeometry.value = null
    if (boundMap) {
      boundMap.getCanvas().style.cursor = ''
      boundMap.doubleClickZoom.enable()
    }
    emitPreview()
  }

  onBeforeUnmount(() => {
    detachMap()
  })

  return {
    isDrawing,
    vertices,
    vertexCount,
    areaSqKm,
    finishedGeometry,
    attachMap,
    detachMap,
    startDrawing,
    undoVertex,
    finishDrawing,
    cancelDrawing,
  }
}
