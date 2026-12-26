export type ApiMode = 'mock' | 'real'

export type ApiErrorCode =
  | 'OK'
  | 'VALIDATION_ERROR'
  | 'UNAUTHORIZED'
  | 'FORBIDDEN'
  | 'NOT_FOUND'
  | 'CONFLICT'
  | 'RATE_LIMITED'
  | 'INTERNAL_ERROR'

export interface ApiResponse<T> {
  code: ApiErrorCode
  message: string
  data: T
  timestamp: string
}

export interface PageResult<T> {
  items: T[]
  page: number
  size: number
  total: number
  totalPages: number
}

export type PortCode = 'USLAX' | 'USNYC' | 'USHOU'
export type ZoneType = 'PORT_BOUNDARY' | 'ANCHORAGE' | 'BERTH_AREA'
export type VesselCategory =
  | 'CARGO'
  | 'TANKER'
  | 'PASSENGER'
  | 'TUG_SERVICE'
  | 'FISHING'
  | 'PLEASURE'
  | 'OTHER'
export type StayType = 'ANCHOR_AND_BERTH' | 'DIRECT_BERTH' | 'ANCHOR_ONLY'
export type JobType = 'GEOFENCE_SCAN' | 'DATA_EXPORT' | 'PORT_CALL_RECOMPUTE' | 'LAND_RECOMPUTE'
export type JobStatus = 'PENDING' | 'RUNNING' | 'COMPLETED' | 'FAILED'
export type BookmarkType = 'VESSEL' | 'PLAYBACK_VIEW'
export type BucketSeconds = 60 | 300 | 600 | 900
export type ExportDataset = 'POSITIONS' | 'PORT_CALLS' | 'LAND_CORRIDOR_METRICS' | 'LAND_HUB_METRICS'
export type ExportFormat = 'CSV' | 'GEOJSON'

export type LandMode = 'HIGHWAY' | 'RAIL'
export type HubType = 'PORT_GATE' | 'INTERMODAL_YARD'
export type HubMode = 'ROAD' | 'RAIL' | 'MULTIMODAL'
export type TrafficStatus = 'FREE' | 'MODERATE' | 'CONGESTED' | 'SEVERE'
export type LandViewMode = 'sea_land' | 'sea_only' | 'land_only'
export type BasemapMode = 'ocean' | 'light' | 'dark' | 'satellite'

// ─── Auth ───────────────────────────────────────────────────
export interface UserInfo {
  id: number
  username: string
  email: string
  role: string
}

export interface AuthResponse {
  accessToken: string
  tokenType: string
  expiresInSeconds: number
  user: UserInfo
}

export interface RegisterRequest {
  username: string
  email: string
  password: string
}

export interface LoginRequest {
  account: string
  password: string
}

// ─── Ports & Zones ──────────────────────────────────────────
export interface BoundingBox {
  west: number
  south: number
  east: number
  north: number
}

export interface AvailableTimeRange {
  start: string
  endExclusive: string
}

export interface PortMetadata {
  portCode: PortCode
  nameEn: string
  nameZh: string
  timezone: string
  boundingBox: BoundingBox
  center: [number, number]
  defaultZoom: number
  availableTimeRange: AvailableTimeRange | null
}

export interface GeoJsonMultiPolygonGeometry {
  type: 'MultiPolygon'
  coordinates: number[][][][]
}

export interface GeoJsonPolygonGeometry {
  type: 'Polygon'
  coordinates: number[][][]
}

export interface GeoJsonLineStringGeometry {
  type: 'LineString'
  coordinates: number[][]
}

export interface PortZoneFeature {
  type: 'Feature'
  id: string
  geometry: GeoJsonMultiPolygonGeometry
  properties: {
    portCode: PortCode
    zoneCode: string
    zoneName: string
    zoneType: ZoneType
  }
}

export interface PortZonesCollection {
  type: 'FeatureCollection'
  features: PortZoneFeature[]
}

// ─── Playback ───────────────────────────────────────────────
export interface PlaybackVesselMeta {
  vesselName: string | null
  vesselCategory: VesselCategory
  length: number | null
  width: number | null
  draft: number | null
}

/** [mmsi, lon, lat, sog, cog, heading, navStatus] */
export type PlaybackPointTuple = [
  number,
  number,
  number,
  number | null,
  number | null,
  number | null,
  number | null,
]

export interface PlaybackFrame {
  ts: string
  points: PlaybackPointTuple[]
}

export interface PlaybackResponse {
  portCode: PortCode
  start: string
  end: string
  bucketSeconds: BucketSeconds
  pointSchema: ['mmsi', 'lon', 'lat', 'sog', 'cog', 'heading', 'navStatus']
  vessels: Record<string, PlaybackVesselMeta>
  frames: PlaybackFrame[]
}

export interface PlaybackQuery {
  portCode: PortCode
  start: string
  end: string
  bucketSeconds?: BucketSeconds
  categories?: VesselCategory[]
  minSog?: number
  maxSog?: number
}

// ─── Vessels & Track ────────────────────────────────────────
export interface VesselSummary {
  mmsi: number
  vesselName: string | null
  imo: string | null
  callSign: string | null
  vesselType: number | null
  vesselCategory: VesselCategory
  length: number | null
  width: number | null
  draft: number | null
  lastSeenAt: string | null
}

export interface VesselDetail extends VesselSummary {
  transceiver: string | null
  cargo: number | null
}

export interface VesselSearchQuery {
  q?: string
  portCode?: PortCode
  category?: VesselCategory
  page?: number
  size?: number
}

export interface TelemetryPoint {
  ts: string
  sog: number | null
  cog: number | null
  heading: number | null
  navStatus: number | null
}

export interface VesselPortCallBrief {
  id: number
  portCode: PortCode
  enteredAt: string
  exitedAt: string
  anchorageWaitMin: number
  berthStayMin: number
  stayType: StayType
}

export interface VesselTrackResponse {
  mmsi: number
  vesselName: string | null
  vesselCategory: VesselCategory
  rawPointCount: number
  simplifiedPointCount: number
  toleranceDegrees: number
  trackGeoJson: {
    type: 'Feature'
    geometry: GeoJsonLineStringGeometry
    properties: {
      mmsi: number
    }
  }
  telemetry: TelemetryPoint[]
  portCalls: VesselPortCallBrief[]
}

export interface VesselTrackQuery {
  start: string
  end: string
  portCode?: PortCode
  zoom?: number
}

// ─── Analytics ──────────────────────────────────────────────
export interface PortOverviewItem {
  portCode: PortCode
  nameZh: string
  totalPortCalls: number
  avgDailyActiveVessels: number
  avgAnchoredVessels: number
  avgAnchorageWaitMin: number
  avgCongestionIndex: number
  peakCongestionDate: string
  peakCongestionIndex: number
}

export interface AnalyticsOverviewResponse {
  startDate: string
  endDate: string
  ports: PortOverviewItem[]
}

export interface DailyMetricPoint {
  metricDate: string
  activeVessels: number
  anchoredVessels: number
  berthedVessels: number
  arrivals: number
  departures: number
  avgAnchorageWaitMin: number
  congestionIndex: number
  typeBreakdown: Partial<Record<VesselCategory, number>>
}

export interface PortDailyMetricsResponse {
  portCode: PortCode
  series: DailyMetricPoint[]
}

export interface PortCallItem {
  id: number
  portCode: PortCode
  mmsi: number
  vesselName: string | null
  vesselCategory: VesselCategory
  enteredAt: string
  exitedAt: string
  anchorageWaitMin: number
  berthStayMin: number
  totalStayMin: number
  stayType: StayType
  maxDraft: number | null
}

export interface PortCallsQuery {
  portCode: PortCode
  start: string
  end: string
  stayType?: StayType
  category?: VesselCategory
  sortBy?: 'enteredAt' | 'anchorageWaitMin' | 'berthStayMin'
  sortDir?: 'asc' | 'desc'
  page?: number
  size?: number
}

// ─── Geofences ──────────────────────────────────────────────
export interface GeofenceItem {
  id: number
  portCode: PortCode
  name: string
  description: string | null
  areaSqKm: number
  geometry: GeoJsonPolygonGeometry
  createdAt: string
}

export interface CreateGeofenceRequest {
  portCode: PortCode
  name: string
  description?: string | null
  geometry: GeoJsonPolygonGeometry
}

// ─── Async Jobs & SSE ───────────────────────────────────────
export interface JobTopVessel {
  mmsi: number
  vesselName: string | null
  vesselCategory: VesselCategory
  pointCount: number
  avgSog: number
}

export interface GeofenceLandCorridorImpact {
  corridorCode: string
  nameZh: string
  mode: LandMode
  avgCongestionIndex: number
  avgSpeedKph: number
}

export interface GeofenceLandHubImpact {
  hubCode: string
  nameZh: string
  hubType: HubType
  avgQueueWaitMin: number
  maxQueueWaitMin: number
}

export interface GeofenceLandImpact {
  matchedCorridorCount: number
  matchedHubCount: number
  avgCorridorCongestion: number
  maxHubQueueMin: number
  corridors: GeofenceLandCorridorImpact[]
  hubs: GeofenceLandHubImpact[]
}

export interface JobResultSummary {
  matchedPointCount?: number
  uniqueVesselCount?: number
  topVessels?: JobTopVessel[]
  landImpact?: GeofenceLandImpact
  exportedRowCount?: number
  recomputedPortCalls?: number
  recomputedDays?: number
  corridorRowsScanned?: number
  hubRowsScanned?: number
  downloadReady?: boolean
  [key: string]: unknown
}

export interface AsyncJobCreated {
  jobId: string
  jobType: JobType
  status: JobStatus
  progressPct: number
  createdAt: string
}

export interface AsyncJobItem {
  jobId: string
  jobType: JobType
  status: JobStatus
  progressPct: number
  params: Record<string, unknown>
  resultSummary: JobResultSummary | null
  errorMessage: string | null
  createdAt: string
  finishedAt: string | null
}

export interface GeofenceScanJobRequest {
  portCode: PortCode
  geofenceId?: number | null
  geometry?: GeoJsonPolygonGeometry | null
  start: string
  end: string
  categories?: VesselCategory[]
}

export interface ExportJobRequest {
  portCode: PortCode
  dataset: ExportDataset
  format: ExportFormat
  start: string
  end: string
  categories?: VesselCategory[]
  mmsi?: number | null
}

export interface PortCallRecomputeJobRequest {
  portCode: PortCode
  startDate: string
  endDate: string
}

export interface JobProgressEventPayload {
  jobId: string
  status: JobStatus
  progressPct: number
  message?: string
}

export interface JobHeartbeatEventPayload {
  ts: string
}

export interface JobCompletedEventPayload {
  jobId: string
  status: 'COMPLETED'
  progressPct: 100
  resultSummary: JobResultSummary
}

export interface JobFailedEventPayload {
  jobId: string
  status: 'FAILED'
  progressPct: number
  errorMessage: string
}

// ─── Bookmarks ──────────────────────────────────────────────
export interface BookmarkPayload {
  start?: string
  end?: string
  bucketSeconds?: BucketSeconds
  center?: [number, number]
  zoom?: number
  categories?: VesselCategory[]
  [key: string]: unknown
}

export interface BookmarkItem {
  id: number
  bookmarkType: BookmarkType
  portCode: PortCode
  mmsi: number | null
  title: string
  payload: BookmarkPayload
  createdAt: string
}

export interface CreateBookmarkRequest {
  bookmarkType: BookmarkType
  portCode: PortCode
  mmsi?: number | null
  title: string
  payload: BookmarkPayload
}

// ─── Land Traffic & Sea-Land Intermodal (Phase 2) ───────────
export interface GeoJsonMultiLineStringGeometry {
  type: 'MultiLineString'
  coordinates: number[][][]
}

export interface GeoJsonPointGeometry {
  type: 'Point'
  coordinates: [number, number]
}

export interface LandCorridorMeta {
  corridorCode: string
  portCode: PortCode
  nameEn: string
  nameZh: string
  mode: LandMode
  roadRef: string | null
  direction: string
  freeFlowSpeedKph: number
  capacityVehPerHr: number
  lengthKm: number
  geometrySource: string
}

export interface LandHubMeta {
  hubCode: string
  portCode: PortCode
  linkedZoneCode: string | null
  nameEn: string
  nameZh: string
  hubType: HubType
  mode: HubMode
  capacityTeuPerHr: number
  lon: number
  lat: number
}

export interface LandCorridorFeature {
  type: 'Feature'
  id: string
  geometry: GeoJsonMultiLineStringGeometry
  properties: LandCorridorMeta
}

export interface LandHubFeature {
  type: 'Feature'
  id: string
  geometry: GeoJsonPointGeometry
  properties: LandHubMeta
}

export interface LandNetworkResponse {
  portCode: PortCode
  hinterlandBounds: Partial<BoundingBox>
  corridors: {
    type: 'FeatureCollection'
    features: LandCorridorFeature[]
  }
  hubs: {
    type: 'FeatureCollection'
    features: LandHubFeature[]
  }
}

/** [corridorCode, avgSpeedKph, volumeVehPerHr, congestionIndex, status] */
export type LandCorridorTuple = [string, number, number, number, TrafficStatus]

/** [hubCode, queueWaitMin, throughputTeuPerHr, utilizationPct, congestionIndex, status] */
export type LandHubTuple = [string, number, number, number, number, TrafficStatus]

export interface LandPlaybackFrame {
  ts: string
  corridors: LandCorridorTuple[]
  hubs: LandHubTuple[]
}

export interface LandPlaybackResponse {
  portCode: PortCode
  start: string
  end: string
  bucketSeconds: BucketSeconds
  corridorSchema: ['corridorCode', 'avgSpeedKph', 'volumeVehPerHr', 'congestionIndex', 'status']
  hubSchema: ['hubCode', 'queueWaitMin', 'throughputTeuPerHr', 'utilizationPct', 'congestionIndex', 'status']
  frames: LandPlaybackFrame[]
}

export interface LandPlaybackQuery {
  portCode: PortCode
  start: string
  end: string
  bucketSeconds?: BucketSeconds
  modes?: LandMode[]
}

export interface LandCorridorSeriesPoint {
  ts: string
  avgSpeedKph: number
  volumeVehPerHr: number
  truckSharePct: number
  congestionIndex: number
  status: TrafficStatus
  sourceType: string
}

export interface LandCorridorProfileResponse {
  corridor: LandCorridorMeta
  summary: {
    avgSpeedKph?: number
    avgVolumeVehPerHr?: number
    avgCongestionIndex?: number
    peakCongestionIndex?: number
    peakTimestamp?: string | null
    sampleCount?: number
  }
  peakPeriods: LandCorridorSeriesPoint[]
  series: LandCorridorSeriesPoint[]
}

export interface LandHubSeriesPoint {
  ts: string
  queueWaitMin: number
  throughputTeuPerHr: number
  utilizationPct: number
  congestionIndex: number
  status: TrafficStatus
  sourceType: string
}

export interface LandHubProfileResponse {
  hub: LandHubMeta
  linkedMaritime: {
    linkedZoneCode?: string | null
    portCallCount?: number
    avgBerthStayMin?: number
    avgAnchorageWaitMin?: number
  }
  summary: {
    avgQueueWaitMin?: number
    peakQueueWaitMin?: number
    avgThroughputTeuPerHr?: number
    avgUtilizationPct?: number
    avgCongestionIndex?: number
    peakTimestamp?: string | null
    sampleCount?: number
  }
  series: LandHubSeriesPoint[]
}

export interface SeaLandOverviewItem {
  portCode: PortCode
  nameZh: string
  seaCongestionIndex: number
  avgAnchorageWaitMin: number
  avgBerthedVessels: number
  landCongestionIndex: number
  highwayCongestionIndex: number
  railUtilizationPct: number
  avgGateQueueMin: number
  peakGateQueueMin: number
  railModeSharePct: number
  seaLandLagHours: number
}

export interface SeaLandOverviewResponse {
  startDate: string
  endDate: string
  ports: SeaLandOverviewItem[]
}

export interface SeaLandDailyPoint {
  metricDate: string
  seaCongestionIndex: number
  berthedVessels: number
  landCongestionIndex: number
  highwayCongestionIndex: number
  railUtilizationPct: number
  avgGateQueueMin: number
  peakGateQueueMin: number
  railModeSharePct: number
  totalFreightVolume: number
}

export interface SeaLandLagEntry {
  lagDays: number
  correlation: number | null
  sampleSize: number
}

export interface LandBottleneckCorridor {
  corridorCode: string
  nameEn: string
  nameZh: string
  mode: LandMode
  roadRef: string | null
  freeFlowSpeedKph: number
  avgSpeedKph: number
  avgVolumeVehPerHr: number
  avgCongestionIndex: number
  peakCongestionIndex: number
  status: TrafficStatus
}

export interface LandBottleneckHub {
  hubCode: string
  nameEn: string
  nameZh: string
  hubType: HubType
  mode: HubMode
  capacityTeuPerHr: number
  avgQueueWaitMin: number
  peakQueueWaitMin: number
  avgUtilizationPct: number
  avgCongestionIndex: number
  status: TrafficStatus
}

export interface PortSeaLandAnalyticsResponse {
  portCode: PortCode
  startDate: string
  endDate: string
  lagCorrelation: {
    bestLagDays: number | null
    bestCorrelation: number | null
    lags: SeaLandLagEntry[]
  }
  modeSplit: {
    railSharePct: number
    roadSharePct: number
  }
  series: SeaLandDailyPoint[]
  topCorridors: LandBottleneckCorridor[]
  topHubs: LandBottleneckHub[]
}

export interface LandRecomputeJobRequest {
  portCode: PortCode
  startDate: string
  endDate: string
}

// ─── Diagnostics Center (Causal · Bottleneck · Incident & What-If) ───
export type CausalStrength = 'STRONG' | 'MODERATE' | 'WEAK'
export type IncidentType = 'LAND_SPEED_DROP' | 'GATE_DEGRADATION' | 'MARITIME_ANOMALY'
export type IncidentSeverity = 'CRITICAL' | 'HIGH' | 'MEDIUM'

export interface CausalNode {
  id: string
  label: string
  metricLabel: string
  avgValue: number
  unit: string
  stage: number
}

export interface CausalEdge {
  from: string
  to: string
  fromLabel: string
  toLabel: string
  bestLagDays: number
  correlation: number
  grangerLiftR2: number
  fStat: number
  sampleSize: number
  strength: CausalStrength
}

export interface CausalDriverShare {
  stageId: string
  label: string
  domain: string
  description: string
  contributionPct: number
}

export interface CausalPeakEpisode {
  date: string
  replayStart: string
  replayEnd: string
  seaCongestionIndex: number
  landCongestionIndex: number
  avgGateQueueMin: number
  arrivals: number
  reason: string
}

export interface CausalDiagnosticsResponse {
  portCode: PortCode
  startDate: string
  endDate: string
  sampleDays: number
  nodes: CausalNode[]
  edges: CausalEdge[]
  attribution: CausalDriverShare[]
  peakEpisodes: CausalPeakEpisode[]
  summary: {
    primaryDriverId?: string
    primaryDriverLabel?: string
    primaryDriverPct?: number
    seaToLand?: CausalEdge
    reverseFeedback?: CausalEdge
    reverseSignificant?: boolean
    headline?: string
  }
}

export interface BottleneckFunnelStage {
  stageId: string
  label: string
  pressureScore: number
  avgValue: number
  unit: string
  utilizationPct: number
  description: string
  isPrimaryConstraint: boolean
}

export interface BottleneckCorridorRow {
  corridorCode: string
  nameZh: string
  mode: LandMode
  roadRef: string | null
  avgSpeedKph: number
  freeFlowSpeedKph: number
  avgVolumeVehPerHr: number
  capacityVehPerHr: number
  avgCongestionIndex: number
  peakCongestionIndex: number
  saturatedHours: number
  saturationPct: number
  status: TrafficStatus
}

export interface BottleneckHubRow {
  hubCode: string
  nameZh: string
  hubType: HubType
  mode: HubMode
  avgQueueWaitMin: number
  peakQueueWaitMin: number
  avgThroughputTeuPerHr: number
  capacityTeuPerHr: number
  avgUtilizationPct: number
  avgCongestionIndex: number
  saturatedHours: number
  saturationPct: number
  status: TrafficStatus
}

export interface LongStayVesselRow {
  id: number
  mmsi: number
  vesselName: string
  vesselCategory: VesselCategory
  enteredAt: string
  exitedAt: string
  anchorageWaitMin: number
  berthStayMin: number
  totalStayMin: number
  stayType: StayType
}

export interface BottleneckDiagnosticsResponse {
  portCode: PortCode
  startDate: string
  endDate: string
  funnel: BottleneckFunnelStage[]
  /** [dayIdx (0=Mon..6=Sun), hourOfDay (0..23), avgCongestion] */
  weeklyHeatmap: Array<[number, number, number]>
  corridors: BottleneckCorridorRow[]
  hubs: BottleneckHubRow[]
  longStayVessels: LongStayVesselRow[]
  constraintSummary: {
    primaryStageId?: string
    primaryStageLabel?: string
    pressureScore?: number
    railModeSharePct?: number
    shiftReliefPct?: number
    recommendation?: string
  }
}

export interface DiagnosticIncident {
  id: string
  type: IncidentType
  typeLabel: string
  facilityKind: 'CORRIDOR' | 'HUB' | 'PORT'
  facilityCode: string
  facilityName: string
  startTime: string
  endTime: string
  replayStart: string
  replayEnd: string
  durationHours: number
  severity: IncidentSeverity
  confidencePct: number
  metricLabel: string
  deviationPct: number
  clue: string
}

export interface IncidentDiagnosticsResponse {
  portCode: PortCode
  startDate: string
  endDate: string
  counts: {
    total: number
    LAND_SPEED_DROP: number
    GATE_DEGRADATION: number
    MARITIME_ANOMALY: number
  }
  incidents: DiagnosticIncident[]
}

export interface FaultSimulationRequest {
  portCode: PortCode
  targetType: 'CORRIDOR' | 'HUB'
  targetCode: string
  capacityDropPct: number
  durationHours: number
  startDate?: string
  endDate?: string
}

export interface FaultCorridorImpact {
  corridorCode: string
  nameZh: string
  mode: LandMode
  isTarget: boolean
  beforeSpeedKph: number
  afterSpeedKph: number
  beforeVolumeVehPerHr: number
  afterVolumeVehPerHr: number
  beforeCongestion: number
  afterCongestion: number
  deltaCongestion: number
  afterStatus: TrafficStatus
}

export interface FaultHubImpact {
  hubCode: string
  nameZh: string
  hubType: HubType
  isTarget: boolean
  beforeQueueMin: number
  afterQueueMin: number
  deltaQueueMin: number
  beforeUtilizationPct: number
  afterUtilizationPct: number
  afterCongestion: number
  afterStatus: TrafficStatus
}

export interface FaultSimulationResponse {
  portCode: PortCode
  targetType: 'CORRIDOR' | 'HUB'
  targetCode: string
  targetName: string
  capacityDropPct: number
  durationHours: number
  displacedDemand: number
  addedGateQueueMin: number
  addedAnchorageVessels: number
  estimatedRecoveryHours: number
  resilienceScore: number
  focusCorridorCode: string | null
  focusHubCode: string | null
  corridorImpacts: FaultCorridorImpact[]
  hubImpacts: FaultHubImpact[]
  recommendations: string[]
}
