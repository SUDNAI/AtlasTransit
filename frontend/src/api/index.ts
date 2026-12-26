import { getApiMode } from './client'
import { mockAdapter } from './mockAdapter'
import { realAdapter, type AtlasApi } from './realAdapter'

export function activeAdapter(): AtlasApi {
  return getApiMode() === 'real' ? realAdapter : mockAdapter
}

export const api: AtlasApi = {
  register: (body) => activeAdapter().register(body),
  login: (body) => activeAdapter().login(body),
  logout: () => activeAdapter().logout(),
  me: () => activeAdapter().me(),
  getPorts: () => activeAdapter().getPorts(),
  getPortZones: (portCode) => activeAdapter().getPortZones(portCode),
  getPlayback: (query) => activeAdapter().getPlayback(query),
  searchVessels: (query) => activeAdapter().searchVessels(query),
  getVessel: (mmsi) => activeAdapter().getVessel(mmsi),
  getVesselTrack: (mmsi, query) => activeAdapter().getVesselTrack(mmsi, query),
  getAnalyticsOverview: (start, end) => activeAdapter().getAnalyticsOverview(start, end),
  getPortDailyMetrics: (portCode, start, end) => activeAdapter().getPortDailyMetrics(portCode, start, end),
  getPortCalls: (query) => activeAdapter().getPortCalls(query),
  listGeofences: (portCode) => activeAdapter().listGeofences(portCode),
  createGeofence: (body) => activeAdapter().createGeofence(body),
  deleteGeofence: (id) => activeAdapter().deleteGeofence(id),
  submitGeofenceScan: (body, key) => activeAdapter().submitGeofenceScan(body, key),
  submitExport: (body, key) => activeAdapter().submitExport(body, key),
  submitPortCallRecompute: (body, key) => activeAdapter().submitPortCallRecompute(body, key),
  listJobs: (page, size) => activeAdapter().listJobs(page, size),
  getJob: (jobId) => activeAdapter().getJob(jobId),
  subscribeJobEvents: (jobId, handlers) => activeAdapter().subscribeJobEvents(jobId, handlers),
  downloadJobArtifact: (jobId) => activeAdapter().downloadJobArtifact(jobId),
  listBookmarks: () => activeAdapter().listBookmarks(),
  createBookmark: (body) => activeAdapter().createBookmark(body),
  deleteBookmark: (id) => activeAdapter().deleteBookmark(id),
  getLandNetwork: (portCode) => activeAdapter().getLandNetwork(portCode),
  getLandPlayback: (query) => activeAdapter().getLandPlayback(query),
  getLandCorridorProfile: (corridorCode, start, end) =>
    activeAdapter().getLandCorridorProfile(corridorCode, start, end),
  getLandHubProfile: (hubCode, start, end) => activeAdapter().getLandHubProfile(hubCode, start, end),
  getSeaLandOverview: (start, end) => activeAdapter().getSeaLandOverview(start, end),
  getPortSeaLandAnalytics: (portCode, start, end) =>
    activeAdapter().getPortSeaLandAnalytics(portCode, start, end),
  submitLandRecompute: (body, key) => activeAdapter().submitLandRecompute(body, key),
  getCausalDiagnostics: (portCode, startDate, endDate) =>
    activeAdapter().getCausalDiagnostics(portCode, startDate, endDate),
  getBottleneckDiagnostics: (portCode, startDate, endDate) =>
    activeAdapter().getBottleneckDiagnostics(portCode, startDate, endDate),
  getIncidentDiagnostics: (portCode, startDate, endDate) =>
    activeAdapter().getIncidentDiagnostics(portCode, startDate, endDate),
  runFaultSimulation: (body) => activeAdapter().runFaultSimulation(body),
}

export * from './client'
export type { AtlasApi, JobEventHandlers, JobEventSubscription } from './realAdapter'
