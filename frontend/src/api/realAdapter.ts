import type {
  AnalyticsOverviewResponse,
  AsyncJobCreated,
  AsyncJobItem,
  AuthResponse,
  BookmarkItem,
  BottleneckDiagnosticsResponse,
  CausalDiagnosticsResponse,
  CreateBookmarkRequest,
  CreateGeofenceRequest,
  ExportJobRequest,
  FaultSimulationRequest,
  FaultSimulationResponse,
  GeofenceItem,
  GeofenceScanJobRequest,
  IncidentDiagnosticsResponse,
  JobCompletedEventPayload,
  JobFailedEventPayload,
  JobHeartbeatEventPayload,
  JobProgressEventPayload,
  LandCorridorProfileResponse,
  LandHubProfileResponse,
  LandNetworkResponse,
  LandPlaybackQuery,
  LandPlaybackResponse,
  LandRecomputeJobRequest,
  LoginRequest,
  PageResult,
  PlaybackQuery,
  PlaybackResponse,
  PortCallItem,
  PortCallRecomputeJobRequest,
  PortCallsQuery,
  PortCode,
  PortDailyMetricsResponse,
  PortMetadata,
  PortSeaLandAnalyticsResponse,
  PortZonesCollection,
  RegisterRequest,
  SeaLandOverviewResponse,
  UserInfo,
  VesselDetail,
  VesselSearchQuery,
  VesselSummary,
  VesselTrackQuery,
  VesselTrackResponse,
} from '../types/api'
import {
  ApiError,
  createIdempotencyKey,
  getStoredToken,
  httpRequest,
  notifyUnauthorized,
  triggerBlobDownload,
} from './client'

export interface JobEventHandlers {
  onProgress?: (payload: JobProgressEventPayload) => void
  onHeartbeat?: (payload: JobHeartbeatEventPayload) => void
  onCompleted?: (payload: JobCompletedEventPayload) => void
  onFailed?: (payload: JobFailedEventPayload) => void
  onError?: (error: Error) => void
}

export interface JobEventSubscription {
  close: () => void
}

export interface AtlasApi {
  // Auth
  register(body: RegisterRequest): Promise<AuthResponse>
  login(body: LoginRequest): Promise<AuthResponse>
  logout(): Promise<void>
  me(): Promise<UserInfo>
  // Ports & Zones
  getPorts(): Promise<PortMetadata[]>
  getPortZones(portCode: PortCode): Promise<PortZonesCollection>
  // Playback
  getPlayback(query: PlaybackQuery): Promise<PlaybackResponse>
  // Vessels
  searchVessels(query: VesselSearchQuery): Promise<PageResult<VesselSummary>>
  getVessel(mmsi: number): Promise<VesselDetail>
  getVesselTrack(mmsi: number, query: VesselTrackQuery): Promise<VesselTrackResponse>
  // Analytics
  getAnalyticsOverview(start: string, end: string): Promise<AnalyticsOverviewResponse>
  getPortDailyMetrics(portCode: PortCode, start: string, end: string): Promise<PortDailyMetricsResponse>
  getPortCalls(query: PortCallsQuery): Promise<PageResult<PortCallItem>>
  // Geofences
  listGeofences(portCode?: PortCode): Promise<GeofenceItem[]>
  createGeofence(body: CreateGeofenceRequest): Promise<GeofenceItem>
  deleteGeofence(id: number): Promise<void>
  // Jobs & SSE
  submitGeofenceScan(body: GeofenceScanJobRequest, idempotencyKey?: string): Promise<AsyncJobCreated>
  submitExport(body: ExportJobRequest, idempotencyKey?: string): Promise<AsyncJobCreated>
  submitPortCallRecompute(body: PortCallRecomputeJobRequest, idempotencyKey?: string): Promise<AsyncJobCreated>
  listJobs(page?: number, size?: number): Promise<PageResult<AsyncJobItem>>
  getJob(jobId: string): Promise<AsyncJobItem>
  subscribeJobEvents(jobId: string, handlers: JobEventHandlers): JobEventSubscription
  downloadJobArtifact(jobId: string): Promise<void>
  // Bookmarks
  listBookmarks(): Promise<BookmarkItem[]>
  createBookmark(body: CreateBookmarkRequest): Promise<BookmarkItem>
  deleteBookmark(id: number): Promise<void>
  // Land Traffic & Sea-Land Intermodal (Phase 2)
  getLandNetwork(portCode: PortCode): Promise<LandNetworkResponse>
  getLandPlayback(query: LandPlaybackQuery): Promise<LandPlaybackResponse>
  getLandCorridorProfile(corridorCode: string, start: string, end: string): Promise<LandCorridorProfileResponse>
  getLandHubProfile(hubCode: string, start: string, end: string): Promise<LandHubProfileResponse>
  getSeaLandOverview(start: string, end: string): Promise<SeaLandOverviewResponse>
  getPortSeaLandAnalytics(portCode: PortCode, start: string, end: string): Promise<PortSeaLandAnalyticsResponse>
  submitLandRecompute(body: LandRecomputeJobRequest, idempotencyKey?: string): Promise<AsyncJobCreated>
  // Diagnostics Center (Causal · Bottleneck · Incident & What-If)
  getCausalDiagnostics(portCode: PortCode, startDate: string, endDate: string): Promise<CausalDiagnosticsResponse>
  getBottleneckDiagnostics(portCode: PortCode, startDate: string, endDate: string): Promise<BottleneckDiagnosticsResponse>
  getIncidentDiagnostics(portCode: PortCode, startDate: string, endDate: string): Promise<IncidentDiagnosticsResponse>
  runFaultSimulation(body: FaultSimulationRequest): Promise<FaultSimulationResponse>
}

function buildQuery(params: Record<string, string | number | undefined | null>): string {
  const sp = new URLSearchParams()
  for (const [k, v] of Object.entries(params)) {
    if (v !== undefined && v !== null && v !== '') {
      sp.set(k, String(v))
    }
  }
  const qs = sp.toString()
  return qs ? `?${qs}` : ''
}

export const realAdapter: AtlasApi = {
  register(body) {
    return httpRequest<AuthResponse>('/api/v1/auth/register', { method: 'POST', body, auth: false })
  },
  login(body) {
    return httpRequest<AuthResponse>('/api/v1/auth/login', { method: 'POST', body, auth: false })
  },
  async logout() {
    await httpRequest<null>('/api/v1/auth/logout', { method: 'POST' })
  },
  me() {
    return httpRequest<UserInfo>('/api/v1/auth/me')
  },
  getPorts() {
    return httpRequest<PortMetadata[]>('/api/v1/ports', { auth: false })
  },
  getPortZones(portCode) {
    return httpRequest<PortZonesCollection>(`/api/v1/ports/${portCode}/zones`, { auth: false })
  },
  getPlayback(query) {
    const qs = buildQuery({
      start: query.start,
      end: query.end,
      bucketSeconds: query.bucketSeconds,
      categories: query.categories?.length ? query.categories.join(',') : undefined,
      minSog: query.minSog,
      maxSog: query.maxSog,
    })
    return httpRequest<PlaybackResponse>(`/api/v1/ports/${query.portCode}/playback${qs}`, { auth: false })
  },
  searchVessels(query) {
    const qs = buildQuery({
      q: query.q,
      portCode: query.portCode,
      category: query.category,
      page: query.page,
      size: query.size,
    })
    return httpRequest<PageResult<VesselSummary>>(`/api/v1/vessels/search${qs}`, { auth: false })
  },
  getVessel(mmsi) {
    return httpRequest<VesselDetail>(`/api/v1/vessels/${mmsi}`, { auth: false })
  },
  getVesselTrack(mmsi, query) {
    const qs = buildQuery({
      start: query.start,
      end: query.end,
      portCode: query.portCode,
      zoom: query.zoom,
    })
    return httpRequest<VesselTrackResponse>(`/api/v1/vessels/${mmsi}/track${qs}`, { auth: false })
  },
  getAnalyticsOverview(start, end) {
    const qs = buildQuery({ start, end })
    return httpRequest<AnalyticsOverviewResponse>(`/api/v1/analytics/overview${qs}`, { auth: false })
  },
  getPortDailyMetrics(portCode, start, end) {
    const qs = buildQuery({ start, end })
    return httpRequest<PortDailyMetricsResponse>(`/api/v1/analytics/ports/${portCode}/daily${qs}`, {
      auth: false,
    })
  },
  getPortCalls(query) {
    const qs = buildQuery({
      start: query.start,
      end: query.end,
      stayType: query.stayType,
      category: query.category,
      sortBy: query.sortBy,
      sortDir: query.sortDir,
      page: query.page,
      size: query.size,
    })
    return httpRequest<PageResult<PortCallItem>>(`/api/v1/analytics/ports/${query.portCode}/port-calls${qs}`, {
      auth: false,
    })
  },
  listGeofences(portCode) {
    const qs = buildQuery({ portCode })
    return httpRequest<GeofenceItem[]>(`/api/v1/geofences${qs}`)
  },
  createGeofence(body) {
    return httpRequest<GeofenceItem>('/api/v1/geofences', { method: 'POST', body })
  },
  async deleteGeofence(id) {
    await httpRequest<null>(`/api/v1/geofences/${id}`, { method: 'DELETE' })
  },
  submitGeofenceScan(body, idempotencyKey = createIdempotencyKey()) {
    return httpRequest<AsyncJobCreated>('/api/v1/jobs/geofence-scan', {
      method: 'POST',
      body,
      headers: { 'Idempotency-Key': idempotencyKey },
    })
  },
  submitExport(body, idempotencyKey = createIdempotencyKey()) {
    return httpRequest<AsyncJobCreated>('/api/v1/jobs/export', {
      method: 'POST',
      body,
      headers: { 'Idempotency-Key': idempotencyKey },
    })
  },
  submitPortCallRecompute(body, idempotencyKey = createIdempotencyKey()) {
    return httpRequest<AsyncJobCreated>('/api/v1/jobs/port-call-recompute', {
      method: 'POST',
      body,
      headers: { 'Idempotency-Key': idempotencyKey },
    })
  },
  listJobs(page = 1, size = 20) {
    const qs = buildQuery({ page, size })
    return httpRequest<PageResult<AsyncJobItem>>(`/api/v1/jobs${qs}`)
  },
  getJob(jobId) {
    return httpRequest<AsyncJobItem>(`/api/v1/jobs/${jobId}`)
  },
  subscribeJobEvents(jobId, handlers) {
    const controller = new AbortController()
    const token = getStoredToken()

    void (async () => {
      try {
        const headers: Record<string, string> = {
          Accept: 'text/event-stream',
        }
        if (token) {
          headers.Authorization = `Bearer ${token}`
        }

        const res = await fetch(`/api/v1/jobs/${jobId}/events`, {
          method: 'GET',
          headers,
          signal: controller.signal,
        })

        if (res.status === 401 && token) {
          notifyUnauthorized()
        }
        if (!res.ok || !res.body) {
          throw new ApiError(res.status, 'INTERNAL_ERROR', `SSE 连接失败 (${res.status})`)
        }

        const reader = res.body.getReader()
        const decoder = new TextDecoder('utf-8')
        let buffer = ''

        while (true) {
          const { value, done } = await reader.read()
          if (done) break
          buffer += decoder.decode(value, { stream: true })
          const blocks = buffer.split(/\r?\n\r?\n/)
          buffer = blocks.pop() ?? ''

          for (const block of blocks) {
            if (!block.trim()) continue
            let eventName = 'message'
            const dataLines: string[] = []
            for (const line of block.split(/\r?\n/)) {
              if (line.startsWith('event:')) {
                eventName = line.slice(6).trim()
              } else if (line.startsWith('data:')) {
                dataLines.push(line.slice(5).trim())
              }
            }
            if (!dataLines.length) continue
            const rawJson = dataLines.join('\n')
            const parsed = JSON.parse(rawJson) as Record<string, unknown>

            if (eventName === 'progress') {
              handlers.onProgress?.(parsed as unknown as JobProgressEventPayload)
            } else if (eventName === 'heartbeat') {
              handlers.onHeartbeat?.(parsed as unknown as JobHeartbeatEventPayload)
            } else if (eventName === 'completed') {
              handlers.onCompleted?.(parsed as unknown as JobCompletedEventPayload)
              controller.abort()
              return
            } else if (eventName === 'failed') {
              handlers.onFailed?.(parsed as unknown as JobFailedEventPayload)
              controller.abort()
              return
            }
          }
        }
      } catch (err) {
        if (controller.signal.aborted) return
        handlers.onError?.(err instanceof Error ? err : new Error('SSE 订阅中断'))
      }
    })()

    return {
      close: () => controller.abort(),
    }
  },
  async downloadJobArtifact(jobId) {
    const token = getStoredToken()
    const headers: Record<string, string> = {}
    if (token) headers.Authorization = `Bearer ${token}`
    const response = await fetch(`/api/v1/jobs/${jobId}/download`, { headers })
    if (response.status === 401 && token) {
      notifyUnauthorized()
    }
    if (!response.ok) {
      throw new ApiError(response.status, 'NOT_FOUND', `下载产物失败 (${response.status})`)
    }
    const disposition = response.headers.get('Content-Disposition') || ''
    const match = disposition.match(/filename="?([^"]+)"?/i)
    const filename = match?.[1] ?? `atlastransit-${jobId}.csv`
    const blob = await response.blob()
    triggerBlobDownload(blob, filename)
  },
  listBookmarks() {
    return httpRequest<BookmarkItem[]>('/api/v1/bookmarks')
  },
  createBookmark(body) {
    return httpRequest<BookmarkItem>('/api/v1/bookmarks', { method: 'POST', body })
  },
  async deleteBookmark(id) {
    await httpRequest<null>(`/api/v1/bookmarks/${id}`, { method: 'DELETE' })
  },
  getLandNetwork(portCode) {
    return httpRequest<LandNetworkResponse>(`/api/v1/ports/${portCode}/land/network`, { auth: false })
  },
  getLandPlayback(query) {
    const qs = buildQuery({
      start: query.start,
      end: query.end,
      bucketSeconds: query.bucketSeconds,
      modes: query.modes?.length ? query.modes.join(',') : undefined,
    })
    return httpRequest<LandPlaybackResponse>(`/api/v1/ports/${query.portCode}/land/playback${qs}`, {
      auth: false,
    })
  },
  getLandCorridorProfile(corridorCode, start, end) {
    const qs = buildQuery({ start, end })
    return httpRequest<LandCorridorProfileResponse>(
      `/api/v1/land/corridors/${encodeURIComponent(corridorCode)}/profile${qs}`,
      { auth: false },
    )
  },
  getLandHubProfile(hubCode, start, end) {
    const qs = buildQuery({ start, end })
    return httpRequest<LandHubProfileResponse>(
      `/api/v1/land/hubs/${encodeURIComponent(hubCode)}/profile${qs}`,
      { auth: false },
    )
  },
  getSeaLandOverview(start, end) {
    const qs = buildQuery({ start, end })
    return httpRequest<SeaLandOverviewResponse>(`/api/v1/analytics/sea-land/overview${qs}`, {
      auth: false,
    })
  },
  getPortSeaLandAnalytics(portCode, start, end) {
    const qs = buildQuery({ start, end })
    return httpRequest<PortSeaLandAnalyticsResponse>(
      `/api/v1/analytics/ports/${portCode}/sea-land${qs}`,
      { auth: false },
    )
  },
  submitLandRecompute(body, idempotencyKey = createIdempotencyKey()) {
    return httpRequest<AsyncJobCreated>('/api/v1/jobs/land-recompute', {
      method: 'POST',
      body,
      headers: { 'Idempotency-Key': idempotencyKey },
    })
  },
  getCausalDiagnostics(portCode, startDate, endDate) {
    const qs = buildQuery({ portCode, startDate, endDate })
    return httpRequest<CausalDiagnosticsResponse>(`/api/v1/diagnostics/causal${qs}`, { auth: false })
  },
  getBottleneckDiagnostics(portCode, startDate, endDate) {
    const qs = buildQuery({ portCode, startDate, endDate })
    return httpRequest<BottleneckDiagnosticsResponse>(`/api/v1/diagnostics/bottlenecks${qs}`, { auth: false })
  },
  getIncidentDiagnostics(portCode, startDate, endDate) {
    const qs = buildQuery({ portCode, startDate, endDate })
    return httpRequest<IncidentDiagnosticsResponse>(`/api/v1/diagnostics/incidents${qs}`, { auth: false })
  },
  runFaultSimulation(body) {
    return httpRequest<FaultSimulationResponse>('/api/v1/diagnostics/fault-simulation', {
      method: 'POST',
      body,
      auth: false,
    })
  },
}
