import type {
  BoundingBox,
  BucketSeconds,
  GeoJsonMultiLineStringGeometry,
  GeoJsonPointGeometry,
  GeoJsonPolygonGeometry,
  GeofenceLandImpact,
  HubMode,
  LandBottleneckCorridor,
  LandBottleneckHub,
  LandCorridorFeature,
  LandCorridorMeta,
  LandCorridorProfileResponse,
  LandCorridorSeriesPoint,
  LandCorridorTuple,
  LandHubFeature,
  LandHubMeta,
  LandHubProfileResponse,
  LandHubSeriesPoint,
  LandHubTuple,
  LandMode,
  LandNetworkResponse,
  LandPlaybackFrame,
  LandPlaybackResponse,
  PortCode,
  PortSeaLandAnalyticsResponse,
  SeaLandDailyPoint,
  SeaLandOverviewItem,
  SeaLandOverviewResponse,
  TrafficStatus,
} from '../types/api'
import { isPointInPolygon } from '../utils/geometry'
import { LAND_NETWORK_GEOJSON } from './landNetworkGeojson'
import { PORT_DAILY_SERIES, PORT_METADATA_LIST, PORT_ZONES_MAP } from './portSeeds'

function clamp(v: number, lo: number, hi: number): number {
  return Math.max(lo, Math.min(hi, v))
}

function round1(v: number): number {
  return Math.round(v * 10) / 10
}

function round3(v: number): number {
  return Math.round(v * 1000) / 1000
}

function statusOf(ci: number): TrafficStatus {
  if (ci < 30) return 'FREE'
  if (ci < 55) return 'MODERATE'
  if (ci < 75) return 'CONGESTED'
  return 'SEVERE'
}

function hashSeed(input: string): number {
  let h = 2166136261
  for (let i = 0; i < input.length; i++) {
    h ^= input.charCodeAt(i)
    h = Math.imul(h, 16777619)
  }
  return ((h >>> 0) % 1000) / 1000
}

function localOffsetHours(portCode: PortCode): number {
  if (portCode === 'USLAX') return -7 // PDT
  if (portCode === 'USNYC') return -4 // EDT
  return -5 // CDT
}

function diurnalFactor(localHour: number, isRail: boolean): number {
  if (isRail) {
    return 0.44 + 0.25 * Math.sin(((localHour + 2) / 24) * Math.PI * 2) ** 2 + 0.14
  }
  const am = Math.exp(-(((localHour - 8.8) / 2.2) ** 2)) * 0.56
  const pm = Math.exp(-(((localHour - 16.4) / 2.4) ** 2)) * 0.62
  return 0.28 + am + pm
}

function computeBounds(
  portCode: PortCode,
  corridors: LandCorridorFeature[],
  hubs: LandHubFeature[],
): Partial<BoundingBox> {
  let west = Infinity
  let south = Infinity
  let east = -Infinity
  let north = -Infinity
  const zones = PORT_ZONES_MAP[portCode]?.features ?? []
  for (const z of zones) {
    for (const poly of z.geometry.coordinates) {
      for (const ring of poly) {
        for (const pt of ring) {
          west = Math.min(west, pt[0]!)
          east = Math.max(east, pt[0]!)
          south = Math.min(south, pt[1]!)
          north = Math.max(north, pt[1]!)
        }
      }
    }
  }
  for (const c of corridors) {
    for (const line of c.geometry.coordinates) {
      for (const pt of line) {
        west = Math.min(west, pt[0]!)
        east = Math.max(east, pt[0]!)
        south = Math.min(south, pt[1]!)
        north = Math.max(north, pt[1]!)
      }
    }
  }
  for (const h of hubs) {
    const [lon, lat] = h.geometry.coordinates
    west = Math.min(west, lon)
    east = Math.max(east, lon)
    south = Math.min(south, lat)
    north = Math.max(north, lat)
  }
  if (!Number.isFinite(west)) return {}
  return { west, south, east, north }
}

export function getMockLandNetwork(portCode: PortCode): LandNetworkResponse {
  const corridors: LandCorridorFeature[] = []
  const hubs: LandHubFeature[] = []
  for (const f of LAND_NETWORK_GEOJSON.features) {
    if (f.properties.portCode !== portCode) continue
    if (f.properties.entityType === 'CORRIDOR') {
      const p = f.properties
      corridors.push({
        type: 'Feature',
        id: f.id,
        geometry: f.geometry as GeoJsonMultiLineStringGeometry,
        properties: {
          corridorCode: p.corridorCode!,
          portCode: p.portCode,
          nameEn: p.nameEn,
          nameZh: p.nameZh,
          mode: p.mode as LandMode,
          roadRef: p.roadRef ?? null,
          direction: p.direction ?? 'BIDIRECTIONAL',
          freeFlowSpeedKph: p.freeFlowSpeedKph ?? 90,
          capacityVehPerHr: p.capacityVehPerHr ?? 8000,
          lengthKm: p.lengthKm ?? 12,
          geometrySource: p.geometrySource ?? 'OSM',
        },
      })
    } else {
      const p = f.properties
      hubs.push({
        type: 'Feature',
        id: f.id,
        geometry: f.geometry as GeoJsonPointGeometry,
        properties: {
          hubCode: p.hubCode!,
          portCode: p.portCode,
          linkedZoneCode: p.linkedZoneCode ?? null,
          nameEn: p.nameEn,
          nameZh: p.nameZh,
          hubType: p.hubType!,
          mode: p.mode as HubMode,
          capacityTeuPerHr: p.capacityTeuPerHr ?? 350,
          lon: p.lon ?? 0,
          lat: p.lat ?? 0,
        },
      })
    }
  }
  return {
    portCode,
    hinterlandBounds: computeBounds(portCode, corridors, hubs),
    corridors: { type: 'FeatureCollection', features: corridors },
    hubs: { type: 'FeatureCollection', features: hubs },
  }
}

function getSeaLoadForDate(portCode: PortCode, dateStr: string): number {
  const series = PORT_DAILY_SERIES[portCode] ?? []
  const match = series.find((d) => d.metricDate === dateStr)
  const ci = match?.congestionIndex ?? (portCode === 'USLAX' ? 62 : portCode === 'USNYC' ? 54 : 49)
  return clamp(ci / 72, 0.35, 1.25)
}

function corridorPointAt(meta: LandCorridorMeta, tsMs: number): LandCorridorSeriesPoint {
  const dt = new Date(tsMs)
  const utcHour = dt.getUTCHours() + dt.getUTCMinutes() / 60
  const localHour = (utcHour + localOffsetHours(meta.portCode) + 24) % 24
  const prevDate = new Date(tsMs - 86_400_000).toISOString().slice(0, 10)
  const seaLoad = getSeaLoadForDate(meta.portCode, prevDate)
  const bias = 0.88 + hashSeed(meta.corridorCode) * 0.25
  const noise = (hashSeed(`${meta.corridorCode}:${Math.floor(tsMs / 600_000)}`) - 0.5) * 0.1
  const isRail = meta.mode === 'RAIL'
  const vc = clamp(diurnalFactor(localHour, isRail) * (0.65 + 0.72 * seaLoad) * bias + noise, 0.18, 1.15)
  const vol = Math.round(meta.capacityVehPerHr * vc)
  const speed = round1(
    clamp(
      meta.freeFlowSpeedKph * (isRail ? 1 - 0.4 * Math.max(0, vc - 0.25) : 1 - 0.16 * vc ** 3 - 0.25 * Math.max(0, vc - 0.5)),
      meta.freeFlowSpeedKph * 0.26,
      meta.freeFlowSpeedKph,
    ),
  )
  const speedDrop = clamp(1 - speed / meta.freeFlowSpeedKph, 0, 1)
  const ci = round1(clamp((0.65 * speedDrop + 0.35 * (Math.min(vc, 1.25) / 1.25)) * 100, 0, 100))
  return {
    ts: dt.toISOString().replace('.000Z', 'Z'),
    avgSpeedKph: speed,
    volumeVehPerHr: vol,
    truckSharePct: isRail ? 0 : round1(clamp(16 + seaLoad * 18, 10, 44)),
    congestionIndex: ci,
    status: statusOf(ci),
    sourceType: 'CALIBRATED',
  }
}

function hubPointAt(meta: LandHubMeta, tsMs: number): LandHubSeriesPoint {
  const dt = new Date(tsMs)
  const utcHour = dt.getUTCHours() + dt.getUTCMinutes() / 60
  const localHour = (utcHour + localOffsetHours(meta.portCode) + 24) % 24
  const prevDate = new Date(tsMs - 86_400_000).toISOString().slice(0, 10)
  const seaLoad = getSeaLoadForDate(meta.portCode, prevDate)
  const bias = 0.88 + hashSeed(meta.hubCode) * 0.24
  const noise = (hashSeed(`${meta.hubCode}:${Math.floor(tsMs / 600_000)}`) - 0.5) * 0.08
  const isRail = meta.hubType === 'INTERMODAL_YARD'
  const utilRatio = clamp(diurnalFactor(localHour, isRail) * (0.62 + 0.78 * seaLoad) * bias + noise, 0.18, 1.08)
  const utilPct = round1(clamp(utilRatio * 100, 15, 100))
  const queueMin = round1(clamp((isRail ? 9 : 12) + 56 * Math.max(0, utilRatio - 0.35) ** 1.75, 4, 105))
  const ci = round1(clamp((0.55 * Math.min(1, queueMin / 90) + 0.45 * (utilPct / 100)) * 100, 0, 100))
  return {
    ts: dt.toISOString().replace('.000Z', 'Z'),
    queueWaitMin: queueMin,
    throughputTeuPerHr: Math.round(meta.capacityTeuPerHr * Math.min(utilRatio, 1.02)),
    utilizationPct: utilPct,
    congestionIndex: ci,
    status: statusOf(ci),
    sourceType: 'CALIBRATED',
  }
}

export function getMockLandPlayback(
  portCode: PortCode,
  startIso: string,
  endIso: string,
  bucketSeconds: BucketSeconds,
  modes?: LandMode[],
): LandPlaybackResponse {
  const net = getMockLandNetwork(portCode)
  const startMs = Date.parse(startIso)
  const endMs = Date.parse(endIso)
  const stepMs = bucketSeconds * 1000
  const modeSet = modes?.length ? new Set(modes) : null
  const corridors = net.corridors.features.filter((f) => !modeSet || modeSet.has(f.properties.mode))
  const frames: LandPlaybackFrame[] = []
  for (let ts = startMs; ts < endMs; ts += stepMs) {
    const corrTuples: LandCorridorTuple[] = corridors.map((c) => {
      const p = corridorPointAt(c.properties, ts)
      return [c.properties.corridorCode, p.avgSpeedKph, p.volumeVehPerHr, p.congestionIndex, p.status]
    })
    const hubTuples: LandHubTuple[] = net.hubs.features.map((h) => {
      const p = hubPointAt(h.properties, ts)
      return [h.properties.hubCode, p.queueWaitMin, p.throughputTeuPerHr, p.utilizationPct, p.congestionIndex, p.status]
    })
    frames.push({
      ts: new Date(ts).toISOString().replace('.000Z', 'Z'),
      corridors: corrTuples,
      hubs: hubTuples,
    })
  }
  return {
    portCode,
    start: startIso,
    end: endIso,
    bucketSeconds,
    corridorSchema: ['corridorCode', 'avgSpeedKph', 'volumeVehPerHr', 'congestionIndex', 'status'],
    hubSchema: ['hubCode', 'queueWaitMin', 'throughputTeuPerHr', 'utilizationPct', 'congestionIndex', 'status'],
    frames,
  }
}

function findCorridorMeta(code: string): LandCorridorMeta | null {
  for (const port of ['USLAX', 'USNYC', 'USHOU'] as PortCode[]) {
    const hit = getMockLandNetwork(port).corridors.features.find((f) => f.properties.corridorCode === code)
    if (hit) return hit.properties
  }
  return null
}

function findHubMeta(code: string): LandHubMeta | null {
  for (const port of ['USLAX', 'USNYC', 'USHOU'] as PortCode[]) {
    const hit = getMockLandNetwork(port).hubs.features.find((f) => f.properties.hubCode === code)
    if (hit) return hit.properties
  }
  return null
}

export function getMockCorridorProfile(
  corridorCode: string,
  startIso: string,
  endIso: string,
): LandCorridorProfileResponse | null {
  const meta = findCorridorMeta(corridorCode)
  if (!meta) return null
  const startMs = Date.parse(startIso)
  const endMs = Date.parse(endIso)
  const stepMs = Math.max(300_000, Math.ceil((endMs - startMs) / 96))
  const series: LandCorridorSeriesPoint[] = []
  for (let ts = startMs; ts < endMs; ts += stepMs) {
    series.push(corridorPointAt(meta, ts))
  }
  const n = series.length || 1
  const avgSpeed = round1(series.reduce((s, p) => s + p.avgSpeedKph, 0) / n)
  const avgVol = Math.round(series.reduce((s, p) => s + p.volumeVehPerHr, 0) / n)
  const avgCi = round1(series.reduce((s, p) => s + p.congestionIndex, 0) / n)
  const sorted = [...series].sort((a, b) => b.congestionIndex - a.congestionIndex)
  return {
    corridor: meta,
    summary: {
      avgSpeedKph: avgSpeed,
      avgVolumeVehPerHr: avgVol,
      avgCongestionIndex: avgCi,
      peakCongestionIndex: sorted[0]?.congestionIndex ?? 0,
      peakTimestamp: sorted[0]?.ts ?? null,
      sampleCount: series.length,
    },
    peakPeriods: sorted.slice(0, 5),
    series,
  }
}

export function getMockHubProfile(
  hubCode: string,
  startIso: string,
  endIso: string,
): LandHubProfileResponse | null {
  const meta = findHubMeta(hubCode)
  if (!meta) return null
  const startMs = Date.parse(startIso)
  const endMs = Date.parse(endIso)
  const stepMs = Math.max(300_000, Math.ceil((endMs - startMs) / 96))
  const series: LandHubSeriesPoint[] = []
  for (let ts = startMs; ts < endMs; ts += stepMs) {
    series.push(hubPointAt(meta, ts))
  }
  const n = series.length || 1
  const sorted = [...series].sort((a, b) => b.queueWaitMin - a.queueWaitMin)
  return {
    hub: meta,
    linkedMaritime: {
      linkedZoneCode: meta.linkedZoneCode,
      portCallCount: meta.portCode === 'USLAX' ? 28 : meta.portCode === 'USNYC' ? 22 : 19,
      avgBerthStayMin: meta.portCode === 'USLAX' ? 1280 : 1040,
      avgAnchorageWaitMin: meta.portCode === 'USLAX' ? 245 : 190,
    },
    summary: {
      avgQueueWaitMin: round1(series.reduce((s, p) => s + p.queueWaitMin, 0) / n),
      peakQueueWaitMin: sorted[0]?.queueWaitMin ?? 0,
      avgThroughputTeuPerHr: Math.round(series.reduce((s, p) => s + p.throughputTeuPerHr, 0) / n),
      avgUtilizationPct: round1(series.reduce((s, p) => s + p.utilizationPct, 0) / n),
      avgCongestionIndex: round1(series.reduce((s, p) => s + p.congestionIndex, 0) / n),
      peakTimestamp: sorted[0]?.ts ?? null,
      sampleCount: series.length,
    },
    series,
  }
}

function pearson(x: number[], y: number[], lag: number): number | null {
  const n = Math.min(x.length, y.length) - lag
  if (n < 3) return null
  let sx = 0
  let sy = 0
  for (let i = 0; i < n; i++) {
    sx += x[i]!
    sy += y[i + lag]!
  }
  const mx = sx / n
  const my = sy / n
  let num = 0
  let dx2 = 0
  let dy2 = 0
  for (let i = 0; i < n; i++) {
    const dx = x[i]! - mx
    const dy = y[i + lag]! - my
    num += dx * dy
    dx2 += dx * dx
    dy2 += dy * dy
  }
  const den = Math.sqrt(dx2 * dy2)
  if (den <= 1e-12) return null
  return round3(clamp(num / den, -1, 1))
}

export function getMockPortSeaLand(
  portCode: PortCode,
  startDate: string,
  endDate: string,
): PortSeaLandAnalyticsResponse {
  const seaList = (PORT_DAILY_SERIES[portCode] ?? []).filter(
    (d) => d.metricDate >= startDate && d.metricDate <= endDate,
  )
  const series: SeaLandDailyPoint[] = seaList.map((d, idx) => {
    const laggedSea = seaList[Math.max(0, idx - 1)]!.congestionIndex
    const wave = (hashSeed(`${portCode}:${d.metricDate}`) - 0.5) * 9
    const landCi = round1(clamp(laggedSea * 0.84 + 10 + wave, 18, 92))
    const hwyCi = round1(clamp(landCi + 5.5, 20, 96))
    const railUtil = round1(clamp(48 + laggedSea * 0.42 + wave * 0.6, 25, 96))
    const avgQ = round1(clamp(12 + laggedSea * 0.56 + wave * 0.5, 8, 72))
    const railShare = round1(clamp((portCode === 'USLAX' ? 31 : portCode === 'USNYC' ? 24 : 21) + wave * 0.25, 14, 42))
    return {
      metricDate: d.metricDate,
      seaCongestionIndex: d.congestionIndex,
      berthedVessels: d.berthedVessels,
      landCongestionIndex: landCi,
      highwayCongestionIndex: hwyCi,
      railUtilizationPct: railUtil,
      avgGateQueueMin: avgQ,
      peakGateQueueMin: round1(avgQ * 1.48),
      railModeSharePct: railShare,
      totalFreightVolume: Math.round(14000 + laggedSea * 120),
    }
  })

  const seaArr = series.map((s) => s.seaCongestionIndex)
  const landArr = series.map((s) => s.landCongestionIndex)
  const lags = [0, 1, 2].map((lagDays) => ({
    lagDays,
    correlation: pearson(seaArr, landArr, lagDays),
    sampleSize: Math.max(0, series.length - lagDays),
  }))
  const best = lags.reduce<{ lagDays: number | null; r: number | null }>(
    (acc, cur) => (cur.correlation !== null && (acc.r === null || cur.correlation > acc.r) ? { lagDays: cur.lagDays, r: cur.correlation } : acc),
    { lagDays: null, r: null },
  )

  const avgRail = series.length
    ? round1(series.reduce((s, p) => s + p.railModeSharePct, 0) / series.length)
    : 26
  const net = getMockLandNetwork(portCode)
  const topCorridors: LandBottleneckCorridor[] = net.corridors.features
    .map((f) => {
      const base = 36 + hashSeed(f.properties.corridorCode) * 34 + (f.properties.mode === 'HIGHWAY' ? 6 : -4)
      const ci = round1(clamp(base, 24, 84))
      return {
        corridorCode: f.properties.corridorCode,
        nameEn: f.properties.nameEn,
        nameZh: f.properties.nameZh,
        mode: f.properties.mode,
        roadRef: f.properties.roadRef,
        freeFlowSpeedKph: f.properties.freeFlowSpeedKph,
        avgSpeedKph: round1(f.properties.freeFlowSpeedKph * (1 - (ci / 100) * 0.62)),
        avgVolumeVehPerHr: Math.round(f.properties.capacityVehPerHr * (0.35 + (ci / 100) * 0.6)),
        avgCongestionIndex: ci,
        peakCongestionIndex: round1(clamp(ci + 16, 40, 98)),
        status: statusOf(ci),
      }
    })
    .sort((a, b) => b.avgCongestionIndex - a.avgCongestionIndex)

  const topHubs: LandBottleneckHub[] = net.hubs.features
    .map((h) => {
      const q = round1(16 + hashSeed(h.properties.hubCode) * 34 + (h.properties.hubType === 'PORT_GATE' ? 6 : -4))
      const util = round1(clamp(48 + q * 0.85, 32, 96))
      const ci = round1(clamp((0.55 * Math.min(1, q / 90) + 0.45 * (util / 100)) * 100, 0, 100))
      return {
        hubCode: h.properties.hubCode,
        nameEn: h.properties.nameEn,
        nameZh: h.properties.nameZh,
        hubType: h.properties.hubType,
        mode: h.properties.mode,
        capacityTeuPerHr: h.properties.capacityTeuPerHr,
        avgQueueWaitMin: q,
        peakQueueWaitMin: round1(q * 1.55),
        avgUtilizationPct: util,
        avgCongestionIndex: ci,
        status: statusOf(ci),
      }
    })
    .sort((a, b) => b.avgQueueWaitMin - a.avgQueueWaitMin)

  return {
    portCode,
    startDate,
    endDate,
    lagCorrelation: {
      bestLagDays: best.lagDays,
      bestCorrelation: best.r,
      lags,
    },
    modeSplit: {
      railSharePct: avgRail,
      roadSharePct: round1(100 - avgRail),
    },
    series,
    topCorridors,
    topHubs,
  }
}

export function getMockSeaLandOverview(startDate: string, endDate: string): SeaLandOverviewResponse {
  const ports: SeaLandOverviewItem[] = PORT_METADATA_LIST.map((p) => {
    const detail = getMockPortSeaLand(p.portCode, startDate, endDate)
    const n = detail.series.length || 1
    return {
      portCode: p.portCode,
      nameZh: p.nameZh,
      seaCongestionIndex: round1(detail.series.reduce((s, x) => s + x.seaCongestionIndex, 0) / n),
      avgAnchorageWaitMin: p.portCode === 'USLAX' ? 248 : p.portCode === 'USNYC' ? 196 : 168,
      avgBerthedVessels: round1(detail.series.reduce((s, x) => s + x.berthedVessels, 0) / n),
      landCongestionIndex: round1(detail.series.reduce((s, x) => s + x.landCongestionIndex, 0) / n),
      highwayCongestionIndex: round1(detail.series.reduce((s, x) => s + x.highwayCongestionIndex, 0) / n),
      railUtilizationPct: round1(detail.series.reduce((s, x) => s + x.railUtilizationPct, 0) / n),
      avgGateQueueMin: round1(detail.series.reduce((s, x) => s + x.avgGateQueueMin, 0) / n),
      peakGateQueueMin: round1(Math.max(0, ...detail.series.map((x) => x.peakGateQueueMin))),
      railModeSharePct: detail.modeSplit.railSharePct,
      seaLandLagHours: p.portCode === 'USLAX' ? 5.0 : p.portCode === 'USNYC' ? 4.5 : 4.0,
    }
  })
  return { startDate, endDate, ports }
}

export function computeMockLandImpact(
  portCode: PortCode,
  polygon: GeoJsonPolygonGeometry,
  tsMs: number,
): GeofenceLandImpact {
  const net = getMockLandNetwork(portCode)
  const matchedCorridors = net.corridors.features
    .filter((c) => c.geometry.coordinates.some((line) => line.some((pt) => isPointInPolygon(pt[0]!, pt[1]!, polygon))))
    .map((c) => {
      const p = corridorPointAt(c.properties, tsMs)
      return {
        corridorCode: c.properties.corridorCode,
        nameZh: c.properties.nameZh,
        mode: c.properties.mode,
        avgCongestionIndex: p.congestionIndex,
        avgSpeedKph: p.avgSpeedKph,
      }
    })
  const matchedHubs = net.hubs.features
    .filter((h) => isPointInPolygon(h.geometry.coordinates[0], h.geometry.coordinates[1], polygon))
    .map((h) => {
      const p = hubPointAt(h.properties, tsMs)
      return {
        hubCode: h.properties.hubCode,
        nameZh: h.properties.nameZh,
        hubType: h.properties.hubType,
        avgQueueWaitMin: p.queueWaitMin,
        maxQueueWaitMin: round1(p.queueWaitMin * 1.18),
      }
    })
  const avgCi = matchedCorridors.length
    ? round1(matchedCorridors.reduce((s, c) => s + c.avgCongestionIndex, 0) / matchedCorridors.length)
    : 0
  const maxQ = matchedHubs.length
    ? round1(Math.max(...matchedHubs.map((h) => h.maxQueueWaitMin)))
    : 0
  return {
    matchedCorridorCount: matchedCorridors.length,
    matchedHubCount: matchedHubs.length,
    avgCorridorCongestion: avgCi,
    maxHubQueueMin: maxQ,
    corridors: matchedCorridors,
    hubs: matchedHubs,
  }
}
