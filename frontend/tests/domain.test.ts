import { expect, test } from 'vitest'
import { computePolygonAreaSqKm, getToleranceForZoom, isPointInPolygon, simplifyLineString } from '../src/utils/geometry'
import { formatPortLocalTime, formatUtcTimestamp, toDatetimeLocalUtcValue, fromDatetimeLocalUtcValue, formatDurationMinutes } from '../src/utils/format'

test('a fence excludes its holes and exterior', () => {
  const polygon = { type: 'Polygon' as const, coordinates: [
    [[0,0],[5,0],[5,5],[0,5],[0,0]], [[1,1],[2,1],[2,2],[1,2],[1,1]],
  ] }
  expect(isPointInPolygon(3, 3, polygon)).toBe(true)
  expect(isPointInPolygon(1.5, 1.5, polygon)).toBe(false)
  expect(isPointInPolygon(6, 1, polygon)).toBe(false)
})

test('a one-degree square shrinks with latitude, independent of winding', () => {
  const box = (y: number) => [[0,y],[1,y],[1,y+1],[0,y+1],[0,y]]
  const area = computePolygonAreaSqKm(box(0))
  expect(area).toBeCloseTo(12391.4, 0)
  expect(computePolygonAreaSqKm(box(0).reverse())).toBe(area)
  expect(computePolygonAreaSqKm(box(60)) / area).toBeCloseTo(0.4924, 3)
})

test('zoom thresholds agree with the track API', () => {
  expect([8, 8.1, 11, 11.1, 13, 14].map(getToleranceForZoom))
    .toEqual([0.005, 0.001, 0.001, 0.0002, 0.0002, 0])
})

test('simplification retains a sharp turn and both endpoints', () => {
  const line = [[0,0],[1,0],[2,0],[2,1],[2,2]]
  expect(simplifyLineString(line, 0.01)).toEqual([[0,0],[2,0],[2,2]])
  expect(simplifyLineString(line, 0)).toHaveLength(5)
})

test('local form values retain UTC across day boundaries', () => {
  const t = toDatetimeLocalUtcValue('2024-07-01T20:35:00-07:00')
  expect(t).toBe('2024-07-02T03:35')
  expect(fromDatetimeLocalUtcValue(t)).toBe('2024-07-02T03:35:00Z')
  expect(formatUtcTimestamp('bad')).toBe('—')
})

test('Los Angeles follows seasonal clock changes', () => {
  const local = (date: string) => formatPortLocalTime(date+'T12:00:00Z', 'America/Los_Angeles')
  expect(local('2024-01-01')).toContain('04:00')
  expect(local('2024-07-01')).toContain('05:00')
})

test('missing duration is distinct from zero waiting time', () => {
  expect([null,0,59.9,61].map(formatDurationMinutes)).toEqual(['—','0m','1h','1h 1m'])
})
