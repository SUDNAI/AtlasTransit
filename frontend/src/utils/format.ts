import type { JobStatus, JobType, PortCode, StayType, VesselCategory } from '../types/api'

export const PORT_LABELS: Record<PortCode, string> = {
  USLAX: '洛杉矶 / 长滩港',
  USNYC: '纽约 / 新泽西港',
  USHOU: '休斯敦港',
}

export const PORT_COLORS: Record<PortCode, string> = {
  USLAX: '#0B5D7A',
  USNYC: '#C45A1C',
  USHOU: '#3D6B4F',
}

export const VESSEL_CATEGORY_META: Record<VesselCategory, { label: string; color: string }> = {
  CARGO: { label: '货轮 Cargo', color: '#0B6E8C' },
  TANKER: { label: '油轮 Tanker', color: '#B83B2A' },
  PASSENGER: { label: '客船 Passenger', color: '#7A4E9D' },
  TUG_SERVICE: { label: '拖轮 / 港作', color: '#C97A10' },
  FISHING: { label: '渔船 Fishing', color: '#2D7A5E' },
  PLEASURE: { label: '游艇 Pleasure', color: '#4B7AA8' },
  OTHER: { label: '其他 Other', color: '#5E6E7D' },
}

export const ALL_VESSEL_CATEGORIES: VesselCategory[] = [
  'CARGO',
  'TANKER',
  'TUG_SERVICE',
  'PASSENGER',
  'FISHING',
  'PLEASURE',
  'OTHER',
]

export const STAY_TYPE_LABELS: Record<StayType, string> = {
  ANCHOR_AND_BERTH: '锚地等泊后靠泊',
  DIRECT_BERTH: '直靠泊位',
  ANCHOR_ONLY: '仅锚地等待',
}

export const JOB_TYPE_LABELS: Record<JobType, string> = {
  GEOFENCE_SCAN: '围栏空间扫描',
  DATA_EXPORT: '数据异步导出',
  PORT_CALL_RECOMPUTE: 'Port Call 重算',
  LAND_RECOMPUTE: '陆路日级重算',
}

export const JOB_STATUS_LABELS: Record<JobStatus, string> = {
  PENDING: '排队中',
  RUNNING: '执行中',
  COMPLETED: '已完成',
  FAILED: '失败',
}

const AIS_NAV_STATUS_LABELS: Record<number, string> = {
  0: '主机推进航行',
  1: '锚泊 (At Anchor)',
  2: '失控',
  3: '操纵受限',
  4: '吃水受限',
  5: '系泊 (Moored)',
  6: '搁浅',
  7: '捕鱼作业',
  8: '帆船航行',
  15: '未定义 (15)',
}

export function formatNavStatus(code: number | null | undefined): string {
  if (code === null || code === undefined) return '未知状态'
  return AIS_NAV_STATUS_LABELS[code] ?? `AIS 状态 ${code}`
}

export function formatUtcTimestamp(isoOrEpoch: string | number): string {
  const d = typeof isoOrEpoch === 'number' ? new Date(isoOrEpoch) : new Date(isoOrEpoch)
  if (Number.isNaN(d.getTime())) return '—'
  const yyyy = d.getUTCFullYear()
  const mm = String(d.getUTCMonth() + 1).padStart(2, '0')
  const dd = String(d.getUTCDate()).padStart(2, '0')
  const hh = String(d.getUTCHours()).padStart(2, '0')
  const mi = String(d.getUTCMinutes()).padStart(2, '0')
  const ss = String(d.getUTCSeconds()).padStart(2, '0')
  return `${yyyy}-${mm}-${dd} ${hh}:${mi}:${ss} UTC`
}

export function formatPortLocalTime(isoOrEpoch: string | number, timezone: string): string {
  const d = typeof isoOrEpoch === 'number' ? new Date(isoOrEpoch) : new Date(isoOrEpoch)
  if (Number.isNaN(d.getTime())) return '—'
  try {
    return new Intl.DateTimeFormat('zh-CN', {
      timeZone: timezone,
      month: '2-digit',
      day: '2-digit',
      hour: '2-digit',
      minute: '2-digit',
      hour12: false,
    }).format(d)
  } catch {
    return formatUtcTimestamp(d.getTime())
  }
}

export function formatDurationMinutes(minutes: number | null | undefined): string {
  if (minutes === null || minutes === undefined || Number.isNaN(minutes)) return '—'
  const rounded = Math.round(minutes)
  if (rounded < 60) return `${rounded}m`
  const h = Math.floor(rounded / 60)
  const m = rounded % 60
  return m === 0 ? `${h}h` : `${h}h ${m}m`
}

export function formatCoords(lon: number, lat: number): string {
  const latDir = lat >= 0 ? 'N' : 'S'
  const lonDir = lon >= 0 ? 'E' : 'W'
  return `${Math.abs(lat).toFixed(4)}°${latDir} ${Math.abs(lon).toFixed(4)}°${lonDir}`
}

export function toDatetimeLocalUtcValue(iso: string): string {
  const d = new Date(iso)
  if (Number.isNaN(d.getTime())) return '2024-07-01T12:00'
  return d.toISOString().slice(0, 16)
}

export function fromDatetimeLocalUtcValue(val: string): string {
  if (!val) return '2024-07-01T12:00:00Z'
  return val.length === 16 ? `${val}:00Z` : `${val}Z`
}
