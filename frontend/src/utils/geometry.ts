import type { GeoJsonPolygonGeometry } from '../types/api'

/**
 * Computes spherical geodesic polygon area in square kilometers for EPSG:4326 ring.
 */
export function computePolygonAreaSqKm(ring: number[][]): number {
  if (ring.length < 4) return 0
  const EARTH_RADIUS_KM = 6378.137
  const rad = (deg: number) => (deg * Math.PI) / 180
  let total = 0
  for (let i = 0; i < ring.length - 1; i++) {
    const p1 = ring[i]!
    const p2 = ring[i + 1]!
    total += rad(p2[0]! - p1[0]!) * (2 + Math.sin(rad(p1[1]!)) + Math.sin(rad(p2[1]!)))
  }
  return Math.round(Math.abs((total * EARTH_RADIUS_KM * EARTH_RADIUS_KM) / 2) * 100) / 100
}

/**
 * Ray-casting point-in-polygon check (supports outer ring + optional hole rings).
 */
export function isPointInPolygon(lon: number, lat: number, polygon: GeoJsonPolygonGeometry): boolean {
  const rings = polygon.coordinates
  if (!rings.length || !pointInRing(lon, lat, rings[0]!)) {
    return false
  }
  for (let i = 1; i < rings.length; i++) {
    if (pointInRing(lon, lat, rings[i]!)) return false
  }
  return true
}

function pointInRing(x: number, y: number, ring: number[][]): boolean {
  let inside = false
  for (let i = 0, j = ring.length - 1; i < ring.length; j = i++) {
    const xi = ring[i]![0]!
    const yi = ring[i]![1]!
    const xj = ring[j]![0]!
    const yj = ring[j]![1]!
    const intersect = yi > y !== yj > y && x < ((xj - xi) * (y - yi)) / (yj - yi + 1e-15) + xi
    if (intersect) inside = !inside
  }
  return inside
}

/**
 * Douglas-Peucker polyline simplification (EPSG:4326 tolerance in degrees).
 */
export function simplifyLineString(coords: number[][], tolerance: number): number[][] {
  if (coords.length <= 2 || tolerance <= 0) return coords

  let maxDist = 0
  let index = 0
  const start = coords[0]!
  const end = coords[coords.length - 1]!

  for (let i = 1; i < coords.length - 1; i++) {
    const d = perpendicularDistance(coords[i]!, start, end)
    if (d > maxDist) {
      maxDist = d
      index = i
    }
  }

  if (maxDist > tolerance) {
    const left = simplifyLineString(coords.slice(0, index + 1), tolerance)
    const right = simplifyLineString(coords.slice(index), tolerance)
    return left.slice(0, -1).concat(right)
  }

  return [start, end]
}

function perpendicularDistance(pt: number[], lineStart: number[], lineEnd: number[]): number {
  const dx = lineEnd[0]! - lineStart[0]!
  const dy = lineEnd[1]! - lineStart[1]!
  const magSq = dx * dx + dy * dy
  if (magSq === 0) {
    return Math.hypot(pt[0]! - lineStart[0]!, pt[1]! - lineStart[1]!)
  }
  const u = Math.max(0, Math.min(1, ((pt[0]! - lineStart[0]!) * dx + (pt[1]! - lineStart[1]!) * dy) / magSq))
  const projX = lineStart[0]! + u * dx
  const projY = lineStart[1]! + u * dy
  return Math.hypot(pt[0]! - projX, pt[1]! - projY)
}

/**
 * Tolerance mapping aligned with docs/ARCHITECTURE.md §7.3.
 */
export function getToleranceForZoom(zoom: number): number {
  if (zoom <= 8) return 0.005
  if (zoom <= 11) return 0.001
  if (zoom <= 13) return 0.0002
  return 0
}
