import { NOAA_BASE_EPOCH_MS, NOAA_RAW_POINTS, NOAA_VESSELS } from '../mocks/noaaUsLaxSample'
import {
  computeMockLandImpact,
  getMockCorridorProfile,
  getMockHubProfile,
  getMockLandNetwork,
  getMockLandPlayback,
  getMockPortSeaLand,
  getMockSeaLandOverview,
} from '../mocks/landSeeds'
import {
  ALL_MOCK_VESSELS_WITH_PORT,
  MOCK_PORT_CALLS,
  PORT_DAILY_SERIES,
  PORT_METADATA_LIST,
  PORT_ZONES_MAP,
  SYNTHETIC_PORT_ROUTES,
  type SyntheticVesselRoute,
} from '../mocks/portSeeds'
import type {
  AsyncJobItem,
  AuthResponse,
  BookmarkItem,
  BucketSeconds,
  GeofenceItem,
  JobCompletedEventPayload,
  JobTopVessel,
  PageResult,
  PlaybackFrame,
  PlaybackPointTuple,
  PlaybackResponse,
  PlaybackVesselMeta,
  PortCode,
  PortOverviewItem,
  TelemetryPoint,
  UserInfo,
  VesselDetail,
  VesselSummary,
} from '../types/api'
import { computePolygonAreaSqKm, getToleranceForZoom, isPointInPolygon, simplifyLineString } from '../utils/geometry'
import { ApiError, createIdempotencyKey, getStoredToken, setStoredToken, triggerBlobDownload } from './client'
import type { AtlasApi, JobEventHandlers, JobEventSubscription } from './realAdapter'

const MOCK_USER_KEY = 'atlastransit_mock_user'
const MOCK_USERS_KEY = 'atlastransit_mock_users'
const MOCK_GEOFENCES_KEY = 'atlastransit_mock_geofences'
const MOCK_BOOKMARKS_KEY = 'atlastransit_mock_bookmarks'
const MOCK_JOBS_KEY = 'atlastransit_mock_jobs'

interface StoredMockUser {
  user: UserInfo
  password: string
}

const DEFAULT_DEMO_USER: StoredMockUser = {
  user: {
    id: 1,
    username: 'port_analyst',
    email: 'analyst@atlastransit.dev',
    role: 'ANALYST',
  },
  password: 'Password123!',
}

const INITIAL_GEOFENCES: GeofenceItem[] = [
  {
    id: 12,
    portCode: 'USLAX',
    name: '外防波堤入口待泊区',
    description: "监测进入 Angel's Gate 航道前的高密度待泊区域（含 NOAA 真实锚泊样本）",
    areaSqKm: 18.42,
    geometry: {
      type: 'Polygon',
      coordinates: [
        [
          [-118.25, 33.69],
          [-118.17, 33.69],
          [-118.17, 33.725],
          [-118.25, 33.725],
          [-118.25, 33.69],
        ],
      ],
    },
    createdAt: '2026-12-12T05:40:00Z',
  },
  {
    id: 13,
    portCode: 'USNYC',
    name: 'Stapleton 锚地警戒区',
    description: '追踪纽约上湾至 Port Newark 进港前的油轮与集装箱锚泊排队',
    areaSqKm: 24.85,
    geometry: {
      type: 'Polygon',
      coordinates: [
        [
          [-74.08, 40.55],
          [-74.01, 40.55],
          [-74.01, 40.61],
          [-74.08, 40.61],
          [-74.08, 40.55],
        ],
      ],
    },
    createdAt: '2026-12-12T05:45:00Z',
  },
]

const INITIAL_BOOKMARKS: BookmarkItem[] = [
  {
    id: 3,
    bookmarkType: 'PLAYBACK_VIEW',
    portCode: 'USLAX',
    mmsi: 241326000,
    title: 'LA港 7月1日 SEA FALCON 等泊复盘',
    payload: {
      start: '2024-07-01T12:00:00Z',
      end: '2024-07-01T15:00:00Z',
      bucketSeconds: 300,
      center: [-118.21, 33.72],
      zoom: 12.2,
    },
    createdAt: '2026-12-12T05:50:00Z',
  },
  {
    id: 4,
    bookmarkType: 'VESSEL',
    portCode: 'USLAX',
    mmsi: 353260000,
    title: 'ATLANTIC TRAMP（杂货船进港航线）',
    payload: {
      start: '2024-07-01T12:00:00Z',
      end: '2024-07-01T15:00:00Z',
    },
    createdAt: '2026-12-12T05:55:00Z',
  },
]

const INITIAL_JOBS: AsyncJobItem[] = [
  {
    jobId: '6f8a1e20-5c41-4c9e-9b7a-1234567890ab',
    jobType: 'GEOFENCE_SCAN',
    status: 'COMPLETED',
    progressPct: 100,
    params: {
      portCode: 'USLAX',
      geofenceId: 12,
      start: '2024-07-01T12:00:00Z',
      end: '2024-07-01T15:00:00Z',
      categories: ['CARGO', 'TANKER', 'TUG_SERVICE'],
    },
    resultSummary: {
      matchedPointCount: 982,
      uniqueVesselCount: 28,
      topVessels: [
        { mmsi: 367648150, vesselName: 'CAITLIN', vesselCategory: 'TUG_SERVICE', pointCount: 147, avgSog: 3.1 },
        { mmsi: 241326000, vesselName: 'SEA FALCON', vesselCategory: 'TANKER', pointCount: 54, avgSog: 0.1 },
        { mmsi: 353260000, vesselName: 'ATLANTIC TRAMP', vesselCategory: 'CARGO', pointCount: 60, avgSog: 4.8 },
      ],
      downloadReady: true,
    },
    errorMessage: null,
    createdAt: '2026-12-12T05:45:00Z',
    finishedAt: '2026-12-12T05:45:03Z',
  },
]

function loadJson<T>(key: string, fallback: T): T {
  try {
    const raw = localStorage.getItem(key)
    if (!raw) return fallback
    return JSON.parse(raw) as T
  } catch {
    return fallback
  }
}

function saveJson<T>(key: string, val: T): void {
  localStorage.setItem(key, JSON.stringify(val))
}

function getMockUsers(): StoredMockUser[] {
  const list = loadJson<StoredMockUser[]>(MOCK_USERS_KEY, [])
  if (!list.some((u) => u.user.username === DEFAULT_DEMO_USER.user.username)) {
    list.unshift(DEFAULT_DEMO_USER)
    saveJson(MOCK_USERS_KEY, list)
  }
  return list
}

function getCurrentMockUser(): UserInfo | null {
  const token = getStoredToken()
  if (!token) return null
  return loadJson<UserInfo | null>(MOCK_USER_KEY, null)
}

function requireMockUser(): UserInfo {
  const user = getCurrentMockUser()
  if (!user) {
    throw new ApiError(401, 'UNAUTHORIZED', '请先登录工作台账号')
  }
  return user
}

function delay(ms = 90): Promise<void> {
  return new Promise((resolve) => window.setTimeout(resolve, ms))
}

function makeMockAuthResponse(user: UserInfo): AuthResponse {
  const token = `mock-jwt-${user.id}-${Date.now()}`
  setStoredToken(token)
  saveJson(MOCK_USER_KEY, user)
  return {
    accessToken: token,
    tokenType: 'Bearer',
    expiresInSeconds: 7200,
    user,
  }
}

function validatePortCode(portCode: string): PortCode {
  if (portCode === 'USLAX' || portCode === 'USNYC' || portCode === 'USHOU') {
    return portCode
  }
  throw new ApiError(404, 'NOT_FOUND', `港区 ${portCode} 不存在`)
}

function computeBearingDeg(lon1: number, lat1: number, lon2: number, lat2: number): number {
  const dLon = lon2 - lon1
  const dLat = lat2 - lat1
  if (Math.abs(dLon) < 1e-7 && Math.abs(dLat) < 1e-7) return 0
  const rad = Math.atan2(dLon * Math.cos((lat1 * Math.PI) / 180), dLat)
  const deg = (rad * 180) / Math.PI
  return Math.round(((deg + 360) % 360) * 10) / 10
}

function sampleRouteAtEpoch(
  route: SyntheticVesselRoute,
  epochMs: number,
): { lon: number; lat: number; sog: number; cog: number; heading: number; navStatus: number } {
  const pts = route.waypoints
  if (route.anchored || pts.length < 2) {
    const base = pts[0]!
    const jitter = Math.sin(epochMs / 180_000 + route.vessel.mmsi) * 0.00022
    const jitterLat = Math.cos(epochMs / 210_000 + route.vessel.mmsi) * 0.00018
    const hdg = Math.round(((route.vessel.mmsi % 360) + Math.sin(epochMs / 300_000) * 8 + 360) % 360)
    return {
      lon: Math.round((base[0] + jitter) * 100000) / 100000,
      lat: Math.round((base[1] + jitterLat) * 100000) / 100000,
      sog: route.speedKn,
      cog: hdg,
      heading: hdg,
      navStatus: 1,
    }
  }

  // Complete one traversal every ~2.5 hours, ping-ponging smoothly
  const cycleMs = 9_000_000
  const rawPhase = ((epochMs / cycleMs + route.phaseOffset) % 2 + 2) % 2
  const t = rawPhase <= 1 ? rawPhase : 2 - rawPhase
  const segCount = pts.length - 1
  const scaled = t * segCount
  const idx = Math.min(segCount - 1, Math.floor(scaled))
  const localT = scaled - idx
  const p0 = pts[idx]!
  const p1 = pts[idx + 1]!
  const lon = p0[0] + (p1[0] - p0[0]) * localT
  const lat = p0[1] + (p1[1] - p0[1]) * localT
  const forward = rawPhase <= 1
  const cog = forward
    ? computeBearingDeg(p0[0], p0[1], p1[0], p1[1])
    : computeBearingDeg(p1[0], p1[1], p0[0], p0[1])
  const sog = Math.round((route.speedKn * (0.88 + 0.24 * Math.sin(epochMs / 420_000 + idx))) * 10) / 10

  return {
    lon: Math.round(lon * 100000) / 100000,
    lat: Math.round(lat * 100000) / 100000,
    sog,
    cog,
    heading: Math.round(cog),
    navStatus: 0,
  }
}

const NOAA_WINDOW_START_MS = NOAA_BASE_EPOCH_MS
const NOAA_WINDOW_END_MS = NOAA_BASE_EPOCH_MS + 3 * 3600 * 1000

const idempotencyCache = new Map<string, string>()

function getStoredJobs(): AsyncJobItem[] {
  const jobs = loadJson<AsyncJobItem[]>(MOCK_JOBS_KEY, [])
  if (!jobs.length) {
    saveJson(MOCK_JOBS_KEY, INITIAL_JOBS)
    return [...INITIAL_JOBS]
  }
  return jobs
}

function saveJob(job: AsyncJobItem): void {
  const jobs = getStoredJobs()
  const idx = jobs.findIndex((j) => j.jobId === job.jobId)
  if (idx >= 0) {
    jobs[idx] = job
  } else {
    jobs.unshift(job)
  }
  saveJson(MOCK_JOBS_KEY, jobs)
}

function buildVesselMapForPort(portCode: PortCode): Map<number, VesselDetail> {
  const map = new Map<number, VesselDetail>()
  for (const item of ALL_MOCK_VESSELS_WITH_PORT) {
    if (item.portCode === portCode) {
      map.set(item.vessel.mmsi, item.vessel)
    }
  }
  return map
}

function generatePlaybackData(
  portCode: PortCode,
  startIso: string,
  endIso: string,
  bucketSeconds: BucketSeconds,
  categories?: string[],
  minSog?: number,
  maxSog?: number,
): PlaybackResponse {
  const startMs = Date.parse(startIso)
  const endMs = Date.parse(endIso)
  if (Number.isNaN(startMs) || Number.isNaN(endMs) || endMs <= startMs) {
    throw new ApiError(400, 'VALIDATION_ERROR', '回放结束时间必须晚于开始时间')
  }
  if (endMs - startMs > 24 * 3600 * 1000) {
    throw new ApiError(400, 'VALIDATION_ERROR', '单次历史回放时间跨度不得超过 24 小时')
  }
  if (![60, 300, 600, 900].includes(bucketSeconds)) {
    throw new ApiError(400, 'VALIDATION_ERROR', 'bucketSeconds 仅允许 60 / 300 / 600 / 900')
  }

  const bucketMs = bucketSeconds * 1000
  const categorySet = categories?.length ? new Set(categories) : null
  const portVesselMap = buildVesselMapForPort(portCode)
  const usedVessels: Record<string, PlaybackVesselMeta> = {}
  const frames: PlaybackFrame[] = []

  const overlapsNoaaWindow =
    portCode === 'USLAX' && startMs < NOAA_WINDOW_END_MS && endMs > NOAA_WINDOW_START_MS

  if (overlapsNoaaWindow) {
    const bucketed = new Map<number, Map<number, PlaybackPointTuple>>()
    for (const raw of NOAA_RAW_POINTS) {
      const mmsi = raw[0]
      const tsMs = NOAA_BASE_EPOCH_MS + raw[1] * 1000
      if (tsMs < startMs || tsMs >= endMs) continue

      const vessel = portVesselMap.get(mmsi)
      if (!vessel) continue
      if (categorySet && !categorySet.has(vessel.vesselCategory)) continue

      const sog = raw[4]
      if (minSog !== undefined && (sog === null || sog < minSog)) continue
      if (maxSog !== undefined && (sog === null || sog > maxSog)) continue

      const bucketStartMs = startMs + Math.floor((tsMs - startMs) / bucketMs) * bucketMs
      let frameMap = bucketed.get(bucketStartMs)
      if (!frameMap) {
        frameMap = new Map<number, PlaybackPointTuple>()
        bucketed.set(bucketStartMs, frameMap)
      }
      // Contract §4.1: same MMSI in same bucket keeps latest observation
      frameMap.set(mmsi, [mmsi, raw[2], raw[3], raw[4], raw[5], raw[6], raw[7]])
      usedVessels[String(mmsi)] = {
        vesselName: vessel.vesselName,
        vesselCategory: vessel.vesselCategory,
        length: vessel.length,
        width: vessel.width,
        draft: vessel.draft,
      }
    }

    for (let t = startMs; t < endMs; t += bucketMs) {
      const frameMap = bucketed.get(t)
      frames.push({
        ts: new Date(t).toISOString().replace('.000Z', 'Z'),
        points: frameMap ? Array.from(frameMap.values()) : [],
      })
    }

    return {
      portCode,
      start: startIso,
      end: endIso,
      bucketSeconds,
      pointSchema: ['mmsi', 'lon', 'lat', 'sog', 'cog', 'heading', 'navStatus'],
      vessels: usedVessels,
      frames,
    }
  }

  // Synthetic deterministic routes for USNYC / USHOU / other USLAX windows
  const routes: SyntheticVesselRoute[] =
    portCode === 'USLAX'
      ? NOAA_VESSELS.slice(0, 18).map((v, idx) => {
          const basePt = NOAA_RAW_POINTS.find((p) => p[0] === v.mmsi)
          const lon = basePt ? basePt[2] : -118.21
          const lat = basePt ? basePt[3] : 33.72
          const anchored = idx % 3 === 0
          return {
            portCode: 'USLAX',
            vessel: v,
            waypoints: anchored
              ? [[lon, lat]]
              : [
                  [lon - 0.018, lat - 0.012],
                  [lon, lat],
                  [lon + 0.016, lat + 0.01],
                ],
            speedKn: anchored ? 0.1 : 6.5 + (idx % 6),
            phaseOffset: (idx * 0.13) % 1,
            anchored,
          }
        })
      : SYNTHETIC_PORT_ROUTES[portCode]

  for (let t = startMs; t < endMs; t += bucketMs) {
    const pts: PlaybackPointTuple[] = []
    for (const r of routes) {
      if (categorySet && !categorySet.has(r.vessel.vesselCategory)) continue
      const sample = sampleRouteAtEpoch(r, t)
      if (minSog !== undefined && sample.sog < minSog) continue
      if (maxSog !== undefined && sample.sog > maxSog) continue
      pts.push([
        r.vessel.mmsi,
        sample.lon,
        sample.lat,
        sample.sog,
        sample.cog,
        sample.heading,
        sample.navStatus,
      ])
      usedVessels[String(r.vessel.mmsi)] = {
        vesselName: r.vessel.vesselName,
        vesselCategory: r.vessel.vesselCategory,
        length: r.vessel.length,
        width: r.vessel.width,
        draft: r.vessel.draft,
      }
    }
    frames.push({
      ts: new Date(t).toISOString().replace('.000Z', 'Z'),
      points: pts,
    })
  }

  return {
    portCode,
    start: startIso,
    end: endIso,
    bucketSeconds,
    pointSchema: ['mmsi', 'lon', 'lat', 'sog', 'cog', 'heading', 'navStatus'],
    vessels: usedVessels,
    frames,
  }
}

function executeMockGeofenceScan(job: AsyncJobItem): JobCompletedEventPayload['resultSummary'] {
  const params = job.params
  const portCode = validatePortCode(String(params.portCode ?? 'USLAX'))
  const geofenceId = params.geofenceId as number | undefined
  const inlineGeom = params.geometry as GeofenceItem['geometry'] | undefined
  const categories = Array.isArray(params.categories) ? (params.categories as string[]) : undefined

  const geofences = loadJson<GeofenceItem[]>(MOCK_GEOFENCES_KEY, INITIAL_GEOFENCES)
  const targetGeom = inlineGeom ?? geofences.find((g) => g.id === geofenceId)?.geometry ?? INITIAL_GEOFENCES[0]!.geometry

  const start = String(params.start ?? '2024-07-01T12:00:00Z')
  const end = String(params.end ?? '2024-07-01T15:00:00Z')
  const clampedEndMs = Math.min(Date.parse(end), Date.parse(start) + 24 * 3600 * 1000)
  const clampedEnd = new Date(clampedEndMs).toISOString().replace('.000Z', 'Z')

  const playback = generatePlaybackData(portCode, start, clampedEnd, 60, categories)
  const vesselStats = new Map<number, { count: number; sogSum: number; sogCount: number }>()
  let matchedPointCount = 0

  for (const frame of playback.frames) {
    for (const pt of frame.points) {
      if (isPointInPolygon(pt[1], pt[2], targetGeom)) {
        matchedPointCount++
        const prev = vesselStats.get(pt[0]) ?? { count: 0, sogSum: 0, sogCount: 0 }
        prev.count++
        if (pt[3] !== null) {
          prev.sogSum += pt[3]
          prev.sogCount++
        }
        vesselStats.set(pt[0], prev)
      }
    }
  }

  const topVessels: JobTopVessel[] = Array.from(vesselStats.entries())
    .sort((a, b) => b[1].count - a[1].count)
    .slice(0, 8)
    .map(([mmsi, st]) => {
      const meta = playback.vessels[String(mmsi)]
      return {
        mmsi,
        vesselName: meta?.vesselName ?? null,
        vesselCategory: meta?.vesselCategory ?? 'OTHER',
        pointCount: st.count,
        avgSog: st.sogCount ? Math.round((st.sogSum / st.sogCount) * 10) / 10 : 0,
      }
    })

  return {
    matchedPointCount,
    uniqueVesselCount: vesselStats.size,
    topVessels,
    landImpact: computeMockLandImpact(portCode, targetGeom, Date.parse(start)),
    downloadReady: true,
  }
}

export const mockAdapter: AtlasApi = {
  async register(body) {
    await delay()
    const users = getMockUsers()
    if (users.some((u) => u.user.username === body.username || u.user.email === body.email)) {
      throw new ApiError(409, 'CONFLICT', '用户名或邮箱已被注册')
    }
    if (body.username.length < 3 || body.password.length < 8) {
      throw new ApiError(400, 'VALIDATION_ERROR', '用户名至少 3 位且密码不少于 8 位')
    }
    const nextId = Math.max(1, ...users.map((u) => u.user.id)) + 1
    const created: StoredMockUser = {
      user: {
        id: nextId,
        username: body.username.trim(),
        email: body.email.trim(),
        role: 'ANALYST',
      },
      password: body.password,
    }
    users.push(created)
    saveJson(MOCK_USERS_KEY, users)
    return makeMockAuthResponse(created.user)
  },

  async login(body) {
    await delay()
    const users = getMockUsers()
    const match = users.find(
      (u) =>
        (u.user.username === body.account || u.user.email === body.account) &&
        u.password === body.password,
    )
    if (!match) {
      throw new ApiError(401, 'UNAUTHORIZED', '账号或密码不正确（演示账号 port_analyst / Password123!）')
    }
    return makeMockAuthResponse(match.user)
  },

  async logout() {
    await delay(50)
    setStoredToken(null)
    localStorage.removeItem(MOCK_USER_KEY)
  },

  async me() {
    await delay(40)
    return requireMockUser()
  },

  async getPorts() {
    await delay(40)
    return PORT_METADATA_LIST
  },

  async getPortZones(portCode) {
    await delay(50)
    const valid = validatePortCode(portCode)
    return PORT_ZONES_MAP[valid]
  },

  async getPlayback(query) {
    await delay(100)
    const valid = validatePortCode(query.portCode)
    return generatePlaybackData(
      valid,
      query.start,
      query.end,
      query.bucketSeconds ?? 300,
      query.categories,
      query.minSog,
      query.maxSog,
    )
  },

  async searchVessels(query) {
    await delay(70)
    const q = query.q?.trim().toUpperCase() ?? ''
    const page = Math.max(1, query.page ?? 1)
    const size = Math.min(100, Math.max(1, query.size ?? 20))

    let items = ALL_MOCK_VESSELS_WITH_PORT.filter((entry) => {
      if (query.portCode && entry.portCode !== query.portCode) return false
      if (query.category && entry.vessel.vesselCategory !== query.category) return false
      if (q) {
        const nameMatch = entry.vessel.vesselName?.toUpperCase().includes(q) ?? false
        const mmsiMatch = String(entry.vessel.mmsi).includes(q)
        const imoMatch = entry.vessel.imo?.toUpperCase().includes(q) ?? false
        if (!nameMatch && !mmsiMatch && !imoMatch) return false
      }
      return true
    }).map((entry) => entry.vessel as VesselSummary)

    const total = items.length
    const totalPages = Math.max(1, Math.ceil(total / size))
    const offset = (page - 1) * size
    items = items.slice(offset, offset + size)

    return { items, page, size, total, totalPages }
  },

  async getVessel(mmsi) {
    await delay(50)
    const found = ALL_MOCK_VESSELS_WITH_PORT.find((e) => e.vessel.mmsi === mmsi)
    if (!found) {
      throw new ApiError(404, 'NOT_FOUND', `未找到 MMSI 为 ${mmsi} 的船舶档案`)
    }
    return found.vessel
  },

  async getVesselTrack(mmsi, query) {
    await delay(90)
    const found = ALL_MOCK_VESSELS_WITH_PORT.find((e) => e.vessel.mmsi === mmsi)
    if (!found) {
      throw new ApiError(404, 'NOT_FOUND', `未找到 MMSI 为 ${mmsi} 的船舶轨迹`)
    }
    const startMs = Date.parse(query.start)
    const endMs = Date.parse(query.end)
    if (Number.isNaN(startMs) || Number.isNaN(endMs) || endMs <= startMs) {
      throw new ApiError(400, 'VALIDATION_ERROR', '无效的时间窗口')
    }
    if (endMs - startMs > 14 * 86_400_000) {
      throw new ApiError(400, 'VALIDATION_ERROR', '单船轨迹查询最大跨度不得超过 14 天')
    }

    const portCode = query.portCode ?? found.portCode
    const zoom = query.zoom ?? 11.0
    const tolerance = getToleranceForZoom(zoom)

    const coords: number[][] = []
    const telemetry: TelemetryPoint[] = []

    if (found.portCode === 'USLAX' && startMs < NOAA_WINDOW_END_MS && endMs > NOAA_WINDOW_START_MS) {
      for (const raw of NOAA_RAW_POINTS) {
        if (raw[0] !== mmsi) continue
        const tsMs = NOAA_BASE_EPOCH_MS + raw[1] * 1000
        if (tsMs < startMs || tsMs > endMs) continue
        coords.push([raw[2], raw[3]])
        telemetry.push({
          ts: new Date(tsMs).toISOString().replace('.000Z', 'Z'),
          sog: raw[4],
          cog: raw[5],
          heading: raw[6],
          navStatus: raw[7],
        })
      }
    }

    if (coords.length === 0) {
      const route =
        found.portCode !== 'USLAX'
          ? SYNTHETIC_PORT_ROUTES[found.portCode].find((r) => r.vessel.mmsi === mmsi)
          : undefined
      const fallbackRoute: SyntheticVesselRoute = route ?? {
        portCode,
        vessel: found.vessel,
        waypoints: [
          [-118.23, 33.69],
          [-118.21, 33.715],
          [-118.20, 33.735],
        ],
        speedKn: 5.2,
        phaseOffset: 0.1,
        anchored: false,
      }
      const steps = 72
      const stepMs = (endMs - startMs) / steps
      for (let i = 0; i <= steps; i++) {
        const tsMs = startMs + i * stepMs
        const sample = sampleRouteAtEpoch(fallbackRoute, tsMs)
        coords.push([sample.lon, sample.lat])
        telemetry.push({
          ts: new Date(tsMs).toISOString().replace('.000Z', 'Z'),
          sog: sample.sog,
          cog: sample.cog,
          heading: sample.heading,
          navStatus: sample.navStatus,
        })
      }
    }

    const simplified = coords.length > 2 ? simplifyLineString(coords, tolerance) : coords

    // Downsample telemetry to <= 240 points per contract §5.3
    const stride = telemetry.length > 240 ? Math.ceil(telemetry.length / 240) : 1
    const sampledTelemetry =
      stride > 1 ? telemetry.filter((_, idx) => idx % stride === 0 || idx === telemetry.length - 1) : telemetry

    const portCalls = MOCK_PORT_CALLS.filter((pc) => pc.mmsi === mmsi).slice(0, 6).map((pc) => ({
      id: pc.id,
      portCode: pc.portCode,
      enteredAt: pc.enteredAt,
      exitedAt: pc.exitedAt,
      anchorageWaitMin: pc.anchorageWaitMin,
      berthStayMin: pc.berthStayMin,
      stayType: pc.stayType,
    }))

    return {
      mmsi,
      vesselName: found.vessel.vesselName,
      vesselCategory: found.vessel.vesselCategory,
      rawPointCount: coords.length,
      simplifiedPointCount: simplified.length,
      toleranceDegrees: tolerance,
      trackGeoJson: {
        type: 'Feature',
        geometry: {
          type: 'LineString',
          coordinates: simplified.length >= 2 ? simplified : [coords[0]!, coords[0]!],
        },
        properties: { mmsi },
      },
      telemetry: sampledTelemetry,
      portCalls,
    }
  },

  async getAnalyticsOverview(start, end) {
    await delay(90)
    if (!start || !end || end < start) {
      throw new ApiError(400, 'VALIDATION_ERROR', '统计日期范围无效')
    }
    const ports: PortOverviewItem[] = PORT_METADATA_LIST.map((meta) => {
      const series = PORT_DAILY_SERIES[meta.portCode].filter(
        (d) => d.metricDate >= start && d.metricDate <= end,
      )
      const count = Math.max(1, series.length)
      const avgDailyActiveVessels =
        Math.round((series.reduce((s, d) => s + d.activeVessels, 0) / count) * 10) / 10
      const avgAnchoredVessels =
        Math.round((series.reduce((s, d) => s + d.anchoredVessels, 0) / count) * 10) / 10
      const avgAnchorageWaitMin =
        Math.round((series.reduce((s, d) => s + d.avgAnchorageWaitMin, 0) / count) * 10) / 10
      const avgCongestionIndex =
        Math.round((series.reduce((s, d) => s + d.congestionIndex, 0) / count) * 10) / 10

      let peak = series[0] ?? PORT_DAILY_SERIES[meta.portCode][0]!
      for (const d of series) {
        if (d.congestionIndex > peak.congestionIndex) peak = d
      }
      const totalPortCalls = series.reduce((s, d) => s + d.arrivals, 0)

      return {
        portCode: meta.portCode,
        nameZh: meta.nameZh,
        totalPortCalls,
        avgDailyActiveVessels,
        avgAnchoredVessels,
        avgAnchorageWaitMin,
        avgCongestionIndex,
        peakCongestionDate: peak.metricDate,
        peakCongestionIndex: peak.congestionIndex,
      }
    })

    return {
      startDate: start,
      endDate: end,
      ports,
    }
  },

  async getPortDailyMetrics(portCode, start, end) {
    await delay(70)
    const valid = validatePortCode(portCode)
    const series = PORT_DAILY_SERIES[valid].filter(
      (d) => d.metricDate >= start && d.metricDate <= end,
    )
    return {
      portCode: valid,
      series,
    }
  },

  async getPortCalls(query) {
    await delay(80)
    const valid = validatePortCode(query.portCode)
    const startMs = Date.parse(query.start)
    const endMs = Date.parse(query.end)
    const page = Math.max(1, query.page ?? 1)
    const size = Math.min(100, Math.max(1, query.size ?? 20))

    let items = MOCK_PORT_CALLS.filter((pc) => {
      if (pc.portCode !== valid) return false
      const enteredMs = Date.parse(pc.enteredAt)
      if (!Number.isNaN(startMs) && enteredMs < startMs) return false
      if (!Number.isNaN(endMs) && enteredMs > endMs) return false
      if (query.stayType && pc.stayType !== query.stayType) return false
      if (query.category && pc.vesselCategory !== query.category) return false
      return true
    })

    const sortBy = query.sortBy ?? 'enteredAt'
    const dir = query.sortDir === 'asc' ? 1 : -1
    items = [...items].sort((a, b) => {
      if (sortBy === 'anchorageWaitMin') return (a.anchorageWaitMin - b.anchorageWaitMin) * dir
      if (sortBy === 'berthStayMin') return (a.berthStayMin - b.berthStayMin) * dir
      return (Date.parse(a.enteredAt) - Date.parse(b.enteredAt)) * dir
    })

    const total = items.length
    const totalPages = Math.max(1, Math.ceil(total / size))
    const offset = (page - 1) * size
    return {
      items: items.slice(offset, offset + size),
      page,
      size,
      total,
      totalPages,
    }
  },

  async listGeofences(portCode) {
    await delay(50)
    requireMockUser()
    const list = loadJson<GeofenceItem[]>(MOCK_GEOFENCES_KEY, [])
    const items = list.length ? list : INITIAL_GEOFENCES
    if (!list.length) saveJson(MOCK_GEOFENCES_KEY, items)
    return portCode ? items.filter((g) => g.portCode === portCode) : items
  },

  async createGeofence(body) {
    await delay(90)
    requireMockUser()
    const ring = body.geometry.coordinates[0] ?? []
    if (ring.length < 4 || ring.length > 200) {
      throw new ApiError(400, 'VALIDATION_ERROR', '电子围栏多边形顶点数必须在 4 至 200 之间')
    }
    const areaSqKm = computePolygonAreaSqKm(ring)
    if (areaSqKm <= 0 || areaSqKm > 2500) {
      throw new ApiError(400, 'VALIDATION_ERROR', `围栏投影面积 ${areaSqKm} km² 超出 2500 km² 限制`)
    }
    const list = loadJson<GeofenceItem[]>(MOCK_GEOFENCES_KEY, INITIAL_GEOFENCES)
    const nextId = Math.max(10, ...list.map((g) => g.id)) + 1
    const created: GeofenceItem = {
      id: nextId,
      portCode: validatePortCode(body.portCode),
      name: body.name.trim(),
      description: body.description?.trim() || null,
      areaSqKm,
      geometry: body.geometry,
      createdAt: new Date().toISOString().replace('.000Z', 'Z'),
    }
    list.unshift(created)
    saveJson(MOCK_GEOFENCES_KEY, list)
    return created
  },

  async deleteGeofence(id) {
    await delay(60)
    requireMockUser()
    const list = loadJson<GeofenceItem[]>(MOCK_GEOFENCES_KEY, INITIAL_GEOFENCES)
    const filtered = list.filter((g) => g.id !== id)
    if (filtered.length === list.length) {
      throw new ApiError(404, 'NOT_FOUND', '围栏不存在')
    }
    saveJson(MOCK_GEOFENCES_KEY, filtered)
  },

  async submitGeofenceScan(body, idempotencyKey = createIdempotencyKey()) {
    await delay(90)
    const user = requireMockUser()
    const cacheKey = `${user.id}:${idempotencyKey}`
    const existingId = idempotencyCache.get(cacheKey)
    if (existingId) {
      const existing = getStoredJobs().find((j) => j.jobId === existingId)
      if (existing) {
        return {
          jobId: existing.jobId,
          jobType: existing.jobType,
          status: existing.status,
          progressPct: existing.progressPct,
          createdAt: existing.createdAt,
        }
      }
    }
    const jobId = createIdempotencyKey()
    const createdAt = new Date().toISOString().replace('.000Z', 'Z')
    const job: AsyncJobItem = {
      jobId,
      jobType: 'GEOFENCE_SCAN',
      status: 'PENDING',
      progressPct: 0,
      params: { ...body },
      resultSummary: null,
      errorMessage: null,
      createdAt,
      finishedAt: null,
    }
    idempotencyCache.set(cacheKey, jobId)
    saveJob(job)
    return { jobId, jobType: job.jobType, status: 'PENDING', progressPct: 0, createdAt }
  },

  async submitExport(body, idempotencyKey = createIdempotencyKey()) {
    await delay(90)
    const user = requireMockUser()
    const cacheKey = `${user.id}:${idempotencyKey}`
    const existingId = idempotencyCache.get(cacheKey)
    if (existingId) {
      const existing = getStoredJobs().find((j) => j.jobId === existingId)
      if (existing) {
        return {
          jobId: existing.jobId,
          jobType: existing.jobType,
          status: existing.status,
          progressPct: existing.progressPct,
          createdAt: existing.createdAt,
        }
      }
    }
    const jobId = createIdempotencyKey()
    const createdAt = new Date().toISOString().replace('.000Z', 'Z')
    const job: AsyncJobItem = {
      jobId,
      jobType: 'DATA_EXPORT',
      status: 'PENDING',
      progressPct: 0,
      params: { ...body },
      resultSummary: null,
      errorMessage: null,
      createdAt,
      finishedAt: null,
    }
    idempotencyCache.set(cacheKey, jobId)
    saveJob(job)
    return { jobId, jobType: job.jobType, status: 'PENDING', progressPct: 0, createdAt }
  },

  async submitPortCallRecompute(body, idempotencyKey = createIdempotencyKey()) {
    await delay(90)
    const user = requireMockUser()
    const cacheKey = `${user.id}:${idempotencyKey}`
    const existingId = idempotencyCache.get(cacheKey)
    if (existingId) {
      const existing = getStoredJobs().find((j) => j.jobId === existingId)
      if (existing) {
        return {
          jobId: existing.jobId,
          jobType: existing.jobType,
          status: existing.status,
          progressPct: existing.progressPct,
          createdAt: existing.createdAt,
        }
      }
    }
    const jobId = createIdempotencyKey()
    const createdAt = new Date().toISOString().replace('.000Z', 'Z')
    const job: AsyncJobItem = {
      jobId,
      jobType: 'PORT_CALL_RECOMPUTE',
      status: 'PENDING',
      progressPct: 0,
      params: { ...body },
      resultSummary: null,
      errorMessage: null,
      createdAt,
      finishedAt: null,
    }
    idempotencyCache.set(cacheKey, jobId)
    saveJob(job)
    return { jobId, jobType: job.jobType, status: 'PENDING', progressPct: 0, createdAt }
  },

  async listJobs(page = 1, size = 20): Promise<PageResult<AsyncJobItem>> {
    await delay(60)
    requireMockUser()
    const all = getStoredJobs()
    const total = all.length
    const totalPages = Math.max(1, Math.ceil(total / size))
    const offset = (page - 1) * size
    return {
      items: all.slice(offset, offset + size),
      page,
      size,
      total,
      totalPages,
    }
  },

  async getJob(jobId) {
    await delay(40)
    requireMockUser()
    const found = getStoredJobs().find((j) => j.jobId === jobId)
    if (!found) {
      throw new ApiError(404, 'NOT_FOUND', '任务不存在')
    }
    return found
  },

  subscribeJobEvents(jobId: string, handlers: JobEventHandlers): JobEventSubscription {
    let closed = false
    const timers: number[] = []

    const job = getStoredJobs().find((j) => j.jobId === jobId)
    if (!job) {
      handlers.onError?.(new ApiError(404, 'NOT_FOUND', '任务不存在'))
      return { close: () => {} }
    }

    if (job.status === 'COMPLETED') {
      const t = window.setTimeout(() => {
        if (!closed) {
          handlers.onCompleted?.({
            jobId,
            status: 'COMPLETED',
            progressPct: 100,
            resultSummary: job.resultSummary ?? {},
          })
        }
      }, 60)
      timers.push(t)
      return {
        close: () => {
          closed = true
          timers.forEach((id) => window.clearTimeout(id))
        },
      }
    }

    const stages: Array<{ delay: number; pct: number; msg: string }> =
      job.jobType === 'GEOFENCE_SCAN'
        ? [
            { delay: 350, pct: 18, msg: '正在定位时间分区表与 GIST 空间索引...' },
            { delay: 1100, pct: 48, msg: '正在执行 ST_Within 电子围栏空间过滤...' },
            { delay: 2050, pct: 82, msg: '正在聚合船舶点位密度与平均航速...' },
          ]
        : job.jobType === 'DATA_EXPORT'
          ? [
              { delay: 350, pct: 22, msg: '正在流式读取分区表轨迹记录...' },
              { delay: 1150, pct: 56, msg: '正在序列化 CSV / GeoJSON 数据流...' },
              { delay: 2100, pct: 88, msg: '正在写入导出归档产物...' },
            ]
          : [
              { delay: 350, pct: 20, msg: '已获取 Redis 分布式锁，扫描 Port Call 轨迹...' },
              { delay: 1200, pct: 58, msg: '正在执行锚泊/靠泊状态机与容错合并...' },
              { delay: 2150, pct: 86, msg: '正在刷新日级拥堵指标并清理分析缓存...' },
            ]

    stages.forEach((st) => {
      const id = window.setTimeout(() => {
        if (closed) return
        const latest = getStoredJobs().find((j) => j.jobId === jobId)
        if (latest) {
          latest.status = 'RUNNING'
          latest.progressPct = st.pct
          saveJob(latest)
        }
        handlers.onProgress?.({
          jobId,
          status: 'RUNNING',
          progressPct: st.pct,
          message: st.msg,
        })
      }, st.delay)
      timers.push(id)
    })

    const hbId = window.setTimeout(() => {
      if (!closed) {
        handlers.onHeartbeat?.({ ts: new Date().toISOString().replace('.000Z', 'Z') })
      }
    }, 1550)
    timers.push(hbId)

    const doneId = window.setTimeout(() => {
      if (closed) return
      const latest = getStoredJobs().find((j) => j.jobId === jobId)
      let resultSummary: JobCompletedEventPayload['resultSummary'] = {}
      if (latest) {
        if (latest.jobType === 'GEOFENCE_SCAN') {
          resultSummary = executeMockGeofenceScan(latest)
        } else if (latest.jobType === 'DATA_EXPORT') {
          const ds = String(latest.params.dataset ?? 'POSITIONS')
          const isPortCalls = ds === 'PORT_CALLS'
          resultSummary = {
            exportedRowCount: isPortCalls ? 65 : ds.startsWith('LAND_') ? 216 : 1941,
            downloadReady: true,
          }
        } else if (latest.jobType === 'LAND_RECOMPUTE') {
          resultSummary = {
            recomputedDays: 31,
            corridorRowsScanned: 53568,
            hubRowsScanned: 35712,
            downloadReady: false,
          }
        } else {
          resultSummary = {
            recomputedPortCalls: 65,
            recomputedDays: 31,
            downloadReady: false,
          }
        }
        latest.status = 'COMPLETED'
        latest.progressPct = 100
        latest.resultSummary = resultSummary
        latest.finishedAt = new Date().toISOString().replace('.000Z', 'Z')
        saveJob(latest)
      }
      handlers.onCompleted?.({
        jobId,
        status: 'COMPLETED',
        progressPct: 100,
        resultSummary,
      })
    }, 2850)
    timers.push(doneId)

    return {
      close: () => {
        closed = true
        timers.forEach((id) => window.clearTimeout(id))
      },
    }
  },

  async downloadJobArtifact(jobId) {
    await delay(120)
    requireMockUser()
    const job = getStoredJobs().find((j) => j.jobId === jobId)
    if (!job) throw new ApiError(404, 'NOT_FOUND', '任务产物不存在')

    const format = String(job.params.format ?? 'CSV').toUpperCase()
    if (format === 'GEOJSON') {
      const geojson = {
        type: 'FeatureCollection',
        features: NOAA_RAW_POINTS.slice(0, 120).map((pt) => ({
          type: 'Feature',
          geometry: { type: 'Point', coordinates: [pt[2], pt[3]] },
          properties: {
            mmsi: pt[0],
            ts: new Date(NOAA_BASE_EPOCH_MS + pt[1] * 1000).toISOString(),
            sog: pt[4],
            cog: pt[5],
            heading: pt[6],
          },
        })),
      }
      const blob = new Blob([JSON.stringify(geojson, null, 2)], { type: 'application/geo+json;charset=utf-8' })
      triggerBlobDownload(blob, `atlastransit-${jobId}.geojson`)
      return
    }

    const lines = ['mmsi,ts,lon,lat,sog,cog,heading,nav_status']
    for (const pt of NOAA_RAW_POINTS.slice(0, 240)) {
      const ts = new Date(NOAA_BASE_EPOCH_MS + pt[1] * 1000).toISOString()
      lines.push(`${pt[0]},${ts},${pt[2]},${pt[3]},${pt[4] ?? ''},${pt[5] ?? ''},${pt[6] ?? ''},${pt[7] ?? ''}`)
    }
    const blob = new Blob([lines.join('\n')], { type: 'text/csv;charset=utf-8' })
    triggerBlobDownload(blob, `atlastransit-${jobId}.csv`)
  },

  async listBookmarks() {
    await delay(50)
    requireMockUser()
    const list = loadJson<BookmarkItem[]>(MOCK_BOOKMARKS_KEY, [])
    if (!list.length) {
      saveJson(MOCK_BOOKMARKS_KEY, INITIAL_BOOKMARKS)
      return [...INITIAL_BOOKMARKS]
    }
    return list
  },

  async createBookmark(body) {
    await delay(80)
    requireMockUser()
    const list = loadJson<BookmarkItem[]>(MOCK_BOOKMARKS_KEY, INITIAL_BOOKMARKS)
    const nextId = Math.max(1, ...list.map((b) => b.id)) + 1
    const created: BookmarkItem = {
      id: nextId,
      bookmarkType: body.bookmarkType,
      portCode: validatePortCode(body.portCode),
      mmsi: body.mmsi ?? null,
      title: body.title.trim(),
      payload: body.payload,
      createdAt: new Date().toISOString().replace('.000Z', 'Z'),
    }
    list.unshift(created)
    saveJson(MOCK_BOOKMARKS_KEY, list)
    return created
  },

  async deleteBookmark(id) {
    await delay(60)
    requireMockUser()
    const list = loadJson<BookmarkItem[]>(MOCK_BOOKMARKS_KEY, INITIAL_BOOKMARKS)
    const filtered = list.filter((b) => b.id !== id)
    if (filtered.length === list.length) {
      throw new ApiError(404, 'NOT_FOUND', '书签不存在')
    }
    saveJson(MOCK_BOOKMARKS_KEY, filtered)
  },

  async getLandNetwork(portCode) {
    await delay(60)
    return getMockLandNetwork(validatePortCode(portCode))
  },

  async getLandPlayback(query) {
    await delay(70)
    const portCode = validatePortCode(query.portCode)
    return getMockLandPlayback(
      portCode,
      query.start,
      query.end,
      query.bucketSeconds ?? 300,
      query.modes,
    )
  },

  async getLandCorridorProfile(corridorCode, start, end) {
    await delay(60)
    const res = getMockCorridorProfile(corridorCode, start, end)
    if (!res) throw new ApiError(404, 'NOT_FOUND', `走廊 ${corridorCode} 不存在`)
    return res
  },

  async getLandHubProfile(hubCode, start, end) {
    await delay(60)
    const res = getMockHubProfile(hubCode, start, end)
    if (!res) throw new ApiError(404, 'NOT_FOUND', `场站 ${hubCode} 不存在`)
    return res
  },

  async getSeaLandOverview(start, end) {
    await delay(70)
    return getMockSeaLandOverview(start, end)
  },

  async getPortSeaLandAnalytics(portCode, start, end) {
    await delay(70)
    return getMockPortSeaLand(validatePortCode(portCode), start, end)
  },

  async submitLandRecompute(body, idempotencyKey = createIdempotencyKey()) {
    await delay(90)
    const user = requireMockUser()
    const cacheKey = `${user.id}:${idempotencyKey}`
    const existingId = idempotencyCache.get(cacheKey)
    if (existingId) {
      const existing = getStoredJobs().find((j) => j.jobId === existingId)
      if (existing) {
        return {
          jobId: existing.jobId,
          jobType: existing.jobType,
          status: existing.status,
          progressPct: existing.progressPct,
          createdAt: existing.createdAt,
        }
      }
    }
    const jobId = createIdempotencyKey()
    const createdAt = new Date().toISOString().replace('.000Z', 'Z')
    const job: AsyncJobItem = {
      jobId,
      jobType: 'LAND_RECOMPUTE',
      status: 'PENDING',
      progressPct: 0,
      params: { ...body },
      resultSummary: null,
      errorMessage: null,
      createdAt,
      finishedAt: null,
    }
    idempotencyCache.set(cacheKey, jobId)
    saveJob(job)
    return { jobId, jobType: job.jobType, status: 'PENDING', progressPct: 0, createdAt }
  },

  async getCausalDiagnostics(portCode, startDate, endDate) {
    await delay(90)
    const valid = validatePortCode(portCode)
    const seaLand = getMockPortSeaLand(valid, startDate, endDate)
    const lag = seaLand.lagCorrelation.bestLagDays ?? 1
    const r = seaLand.lagCorrelation.bestCorrelation ?? 0.56
    return {
      portCode: valid,
      startDate,
      endDate,
      sampleDays: Math.max(1, seaLand.series.length),
      nodes: [
        { id: 'ARRIVALS', label: '到港波峰', metricLabel: '日均到港', avgValue: 48.2, unit: '艘/日', stage: 0 },
        { id: 'ANCHORAGE', label: '锚地排队', metricLabel: '平均等泊', avgValue: 184.5, unit: 'min', stage: 1 },
        { id: 'BERTH', label: '靠泊作业', metricLabel: '日均在泊', avgValue: 32.4, unit: '艘', stage: 2 },
        { id: 'GATE', label: '闸口排队', metricLabel: '闸口均等', avgValue: 21.6, unit: 'min', stage: 3 },
        { id: 'CORRIDOR', label: '干线走廊', metricLabel: '陆路拥堵', avgValue: 31.4, unit: '分', stage: 4 },
      ],
      edges: [
        { from: 'ARRIVALS', to: 'ANCHORAGE', fromLabel: '到港波峰', toLabel: '锚地排队', bestLagDays: 0, correlation: 0.62, grangerLiftR2: 0.14, fStat: 8.4, sampleSize: seaLand.series.length, strength: 'STRONG' },
        { from: 'ANCHORAGE', to: 'BERTH', fromLabel: '锚地积压', toLabel: '靠泊作业', bestLagDays: 1, correlation: 0.54, grangerLiftR2: 0.11, fStat: 6.2, sampleSize: seaLand.series.length, strength: 'STRONG' },
        { from: 'BERTH', to: 'GATE', fromLabel: '靠泊作业', toLabel: '闸口排队', bestLagDays: lag, correlation: r, grangerLiftR2: 0.13, fStat: 7.5, sampleSize: seaLand.series.length, strength: 'STRONG' },
        { from: 'GATE', to: 'CORRIDOR', fromLabel: '闸口排队', toLabel: '干线走廊', bestLagDays: 0, correlation: 0.68, grangerLiftR2: 0.17, fStat: 10.1, sampleSize: seaLand.series.length, strength: 'STRONG' },
      ],
      attribution: [
        { stageId: 'GATE', label: '闸口提箱瓶颈', domain: '海陆接口', contributionPct: 33.4, description: '靠泊卸船波峰叠合集卡到闸引发排队' },
        { stageId: 'CORRIDOR', label: '外围干线拥堵', domain: '陆路疏运', contributionPct: 26.8, description: '闸口放行洪峰向高速/铁路走廊扩散' },
        { stageId: 'ARRIVALS', label: '集中到港脉冲', domain: '海上输入', contributionPct: 21.3, description: '到港艘次集中到达后推升锚地等待时长' },
        { stageId: 'ANCHORAGE', label: '锚地—泊位衔接', domain: '海上缓冲', contributionPct: 18.5, description: '锚地积压船舶向靠泊区波峰传导' },
      ],
      peakEpisodes: seaLand.series.slice(0, 4).map((s) => ({
        date: s.metricDate,
        replayStart: `${s.metricDate}T12:00:00Z`,
        replayEnd: `${s.metricDate}T15:00:00Z`,
        seaCongestionIndex: s.seaCongestionIndex,
        landCongestionIndex: s.landCongestionIndex,
        avgGateQueueMin: s.avgGateQueueMin,
        arrivals: Math.round(s.berthedVessels * 0.7),
        reason: `海陆双向高位叠加共振，闸口排队升至 ${s.avgGateQueueMin} min`,
      })),
      summary: {
        primaryDriverId: 'GATE',
        primaryDriverLabel: '闸口提箱瓶颈',
        primaryDriverPct: 33.4,
        seaToLand: { from: 'SEA', to: 'LAND', fromLabel: '海上综合拥堵', toLabel: '陆路综合拥堵', bestLagDays: lag, correlation: r, grangerLiftR2: 0.14, fStat: 8.2, sampleSize: seaLand.series.length, strength: 'STRONG' },
        reverseFeedback: { from: 'LAND', to: 'SEA', fromLabel: '陆路综合拥堵', toLabel: '海上综合拥堵', bestLagDays: 2, correlation: 0.21, grangerLiftR2: 0.02, fStat: 1.4, sampleSize: seaLand.series.length, strength: 'WEAK' },
        reverseSignificant: false,
        headline: `主导传导环节为「闸口提箱瓶颈」（贡献 33.4%），海→陆最佳滞后 +${lag} 天（r = ${r.toFixed(3)}，ΔR² = 0.14）。`,
      },
    }
  },

  async getBottleneckDiagnostics(portCode, startDate, endDate) {
    await delay(90)
    const valid = validatePortCode(portCode)
    const net = getMockLandNetwork(valid)
    const weeklyHeatmap: Array<[number, number, number]> = []
    for (let d = 0; d < 7; d++) {
      for (let h = 0; h < 24; h++) {
        const rush = (h >= 13 && h <= 17) || (h >= 21 && h <= 23) ? 18 : 0
        const wknd = d >= 5 ? -9 : 0
        weeklyHeatmap.push([d, h, Math.max(8, Math.min(82, Math.round((24 + rush + wknd + ((d * 5 + h * 3) % 11)) * 10) / 10))])
      }
    }
    return {
      portCode: valid,
      startDate,
      endDate,
      funnel: [
        { stageId: 'ANCHORAGE', label: '锚地待泊', pressureScore: 34.2, avgValue: 112.4, unit: 'min', utilizationPct: 46.8, description: '进港等待缓冲区', isPrimaryConstraint: false },
        { stageId: 'BERTH', label: '泊位作业', pressureScore: 52.6, avgValue: 12.8, unit: 'h', utilizationPct: 48.2, description: '码头装卸核心区', isPrimaryConstraint: false },
        { stageId: 'GATE', label: '闸口 / 场站', pressureScore: 68.4, avgValue: 22.8, unit: 'min', utilizationPct: 68.4, description: '海陆集疏运咽喉', isPrimaryConstraint: true },
        { stageId: 'CORRIDOR', label: '外围干线', pressureScore: 38.9, avgValue: 38.9, unit: '分', utilizationPct: 44.7, description: '高速与铁路外输走廊', isPrimaryConstraint: false },
      ],
      weeklyHeatmap,
      corridors: net.corridors.features.map((f, idx) => ({
        corridorCode: f.properties.corridorCode,
        nameZh: f.properties.nameZh,
        mode: f.properties.mode,
        roadRef: f.properties.roadRef,
        avgSpeedKph: Math.round(f.properties.freeFlowSpeedKph * (0.64 + (idx % 3) * 0.08) * 10) / 10,
        freeFlowSpeedKph: f.properties.freeFlowSpeedKph,
        avgVolumeVehPerHr: Math.round(f.properties.capacityVehPerHr * (0.58 + (idx % 3) * 0.09)),
        capacityVehPerHr: f.properties.capacityVehPerHr,
        avgCongestionIndex: 48 - idx * 4,
        peakCongestionIndex: 76 - idx * 5,
        saturatedHours: 140 - idx * 18,
        saturationPct: Math.max(8, 36 - idx * 5),
        status: idx === 0 ? 'MODERATE' : 'FREE',
      })),
      hubs: net.hubs.features.map((h, idx) => ({
        hubCode: h.properties.hubCode,
        nameZh: h.properties.nameZh,
        hubType: h.properties.hubType,
        mode: h.properties.mode,
        avgQueueWaitMin: Math.round((26 - idx * 3.5) * 10) / 10,
        peakQueueWaitMin: Math.round((54 - idx * 5) * 10) / 10,
        avgThroughputTeuPerHr: Math.round(h.properties.capacityTeuPerHr * (0.72 - idx * 0.06)),
        capacityTeuPerHr: h.properties.capacityTeuPerHr,
        avgUtilizationPct: 72 - idx * 6,
        avgCongestionIndex: 52 - idx * 5,
        saturatedHours: 120 - idx * 20,
        saturationPct: Math.max(10, 32 - idx * 6),
        status: idx === 0 ? 'MODERATE' : 'FREE',
      })),
      longStayVessels: MOCK_PORT_CALLS.filter((pc) => pc.portCode === valid)
        .sort((a, b) => b.totalStayMin - a.totalStayMin)
        .slice(0, 8)
        .map((pc) => ({
          id: pc.id,
          mmsi: pc.mmsi,
          vesselName: pc.vesselName ?? `MMSI ${pc.mmsi}`,
          vesselCategory: pc.vesselCategory,
          enteredAt: pc.enteredAt,
          exitedAt: pc.exitedAt,
          anchorageWaitMin: pc.anchorageWaitMin,
          berthStayMin: pc.berthStayMin,
          totalStayMin: pc.totalStayMin,
          stayType: pc.stayType,
        })),
      constraintSummary: {
        primaryStageId: 'GATE',
        primaryStageLabel: '闸口 / 场站',
        pressureScore: 68.4,
        railModeSharePct: 26.2,
        shiftReliefPct: 19.8,
        recommendation: '依据约束理论（TOC），全链路首要卡点位于「闸口 / 场站」。若将 15% 公路集卡负荷转由铁路夜班班列分担，预计可缓解约 19.8% 闸口与干线峰值压力。',
      },
    }
  },

  async getIncidentDiagnostics(portCode, startDate, endDate) {
    await delay(90)
    const valid = validatePortCode(portCode)
    const net = getMockLandNetwork(valid)
    const firstCorr = net.corridors.features[0]?.properties
    const firstHub = net.hubs.features[0]?.properties
    const incidents = [
      {
        id: `CORR-${firstCorr?.corridorCode ?? valid}-MOCK1`,
        type: 'LAND_SPEED_DROP' as const,
        typeLabel: '路阻突降',
        facilityKind: 'CORRIDOR' as const,
        facilityCode: firstCorr?.corridorCode ?? `${valid}-CORR-1`,
        facilityName: firstCorr?.nameZh ?? '核心疏运高速',
        startTime: '2024-07-12T14:00:00Z',
        endTime: '2024-07-12T18:00:00Z',
        replayStart: '2024-07-12T14:00:00Z',
        replayEnd: '2024-07-12T17:00:00Z',
        durationHours: 4.0,
        severity: 'CRITICAL' as const,
        confidencePct: 91,
        metricLabel: '均速跌至 32.4 km/h（基线 78.6 km/h）',
        deviationPct: -58.8,
        clue: '疑为事故占道或集卡集中出港波峰，较常规时段降速 58.8%。',
      },
      {
        id: `HUB-${firstHub?.hubCode ?? valid}-MOCK2`,
        type: 'GATE_DEGRADATION' as const,
        typeLabel: '闸口/场站退化',
        facilityKind: 'HUB' as const,
        facilityCode: firstHub?.hubCode ?? `${valid}-HUB-1`,
        facilityName: firstHub?.nameZh ?? '主力码头闸口',
        startTime: '2024-07-18T16:00:00Z',
        endTime: '2024-07-18T21:00:00Z',
        replayStart: '2024-07-18T16:00:00Z',
        replayEnd: '2024-07-18T19:00:00Z',
        durationHours: 5.0,
        severity: 'HIGH' as const,
        confidencePct: 86,
        metricLabel: '排队飙升至 46.8 min（基线 18.2 min）',
        deviationPct: 157.1,
        clue: '疑为查验/吊装通道能力骤降或集中还提箱，排队较基线拉长 157.1%。',
      },
      {
        id: `SEA-${valid}-2024-07-22`,
        type: 'MARITIME_ANOMALY' as const,
        typeLabel: '海上异常脉冲',
        facilityKind: 'PORT' as const,
        facilityCode: valid,
        facilityName: `${valid} 港区锚地与航道`,
        startTime: '2024-07-22T12:00:00Z',
        endTime: '2024-07-22T15:00:00Z',
        replayStart: '2024-07-22T12:00:00Z',
        replayEnd: '2024-07-22T15:00:00Z',
        durationHours: 3.0,
        severity: 'MEDIUM' as const,
        confidencePct: 79,
        metricLabel: '海运拥堵冲至 72.4 分（基线 44.0 分）',
        deviationPct: 64.5,
        clue: '疑为船舶集中抵港、气象降速或泊位周转受限，触发锚地高密度待泊。',
      },
    ]
    return {
      portCode: valid,
      startDate,
      endDate,
      counts: { total: 3, LAND_SPEED_DROP: 1, GATE_DEGRADATION: 1, MARITIME_ANOMALY: 1 },
      incidents,
    }
  },

  async runFaultSimulation(body) {
    await delay(110)
    const valid = validatePortCode(body.portCode)
    const net = getMockLandNetwork(valid)
    const drop = body.capacityDropPct / 100
    return {
      portCode: valid,
      targetType: body.targetType,
      targetCode: body.targetCode,
      targetName: body.targetCode,
      capacityDropPct: body.capacityDropPct,
      durationHours: body.durationHours,
      displacedDemand: Math.round(920 * drop),
      addedGateQueueMin: Math.round((14 * drop + body.durationHours * 0.6) * 10) / 10,
      addedAnchorageVessels: Math.round((3.4 * drop + body.durationHours * 0.15) * 10) / 10,
      estimatedRecoveryHours: Math.round((body.durationHours * (0.5 + drop * 0.6)) * 10) / 10,
      resilienceScore: Math.max(22, Math.round((92 - drop * 45 - body.durationHours * 0.4) * 10) / 10),
      focusCorridorCode: net.corridors.features[0]?.properties.corridorCode ?? null,
      focusHubCode: net.hubs.features[0]?.properties.hubCode ?? null,
      corridorImpacts: net.corridors.features.map((f) => {
        const isTarget = body.targetType === 'CORRIDOR' && f.properties.corridorCode === body.targetCode
        const beforeCi = 28
        const afterCi = isTarget ? Math.round(28 + 68 * drop) : Math.round(28 + 18 * drop)
        return {
          corridorCode: f.properties.corridorCode,
          nameZh: f.properties.nameZh,
          mode: f.properties.mode,
          isTarget,
          beforeSpeedKph: 76,
          afterSpeedKph: isTarget ? Math.round(76 * (1 - drop * 0.85)) : Math.round(76 * (1 - drop * 0.18)),
          beforeVolumeVehPerHr: 1200,
          afterVolumeVehPerHr: isTarget ? Math.round(1200 * (1 - drop)) : Math.round(1200 + 260 * drop),
          beforeCongestion: beforeCi,
          afterCongestion: afterCi,
          deltaCongestion: afterCi - beforeCi,
          afterStatus: afterCi >= 75 ? 'SEVERE' : afterCi >= 55 ? 'CONGESTED' : 'MODERATE',
        }
      }),
      hubImpacts: net.hubs.features.map((h) => {
        const isTarget = body.targetType === 'HUB' && h.properties.hubCode === body.targetCode
        const delta = Math.round((isTarget ? 28 : 9) * drop * 10) / 10
        return {
          hubCode: h.properties.hubCode,
          nameZh: h.properties.nameZh,
          hubType: h.properties.hubType,
          isTarget,
          beforeQueueMin: 16,
          afterQueueMin: 16 + delta,
          deltaQueueMin: delta,
          beforeUtilizationPct: 58,
          afterUtilizationPct: Math.min(100, Math.round(58 + delta * 0.8)),
          afterCongestion: Math.min(100, Math.round(38 + delta * 1.1)),
          afterStatus: delta >= 18 ? 'CONGESTED' : 'MODERATE',
        }
      }),
      recommendations: [
        `将受阻节点的约 25% 集疏运量错峰分流至低负荷替代走廊。`,
        `未来 ${body.durationHours} 小时建议启动预约提箱限流以缓冲闸口排队。`,
        '启用铁公多式联运夜班班列作为缓冲，缩短系统恢复窗口。',
      ],
    }
  },
}
