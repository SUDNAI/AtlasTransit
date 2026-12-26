import type {
  DailyMetricPoint,
  PortCallItem,
  PortCode,
  PortMetadata,
  PortZonesCollection,
  StayType,
  VesselCategory,
  VesselDetail,
} from '../types/api'
import { NOAA_VESSELS } from './noaaUsLaxSample'

export const PORT_METADATA_LIST: PortMetadata[] = [
  {
    portCode: 'USLAX',
    nameEn: 'Los Angeles / Long Beach',
    nameZh: '洛杉矶 / 长滩港',
    timezone: 'America/Los_Angeles',
    boundingBox: {
      west: -118.35,
      south: 33.62,
      east: -118.08,
      north: 33.8,
    },
    center: [-118.21, 33.73],
    defaultZoom: 11.5,
    availableTimeRange: {
      start: '2024-06-01T00:00:00Z',
      endExclusive: '2024-09-01T00:00:00Z',
    },
  },
  {
    portCode: 'USNYC',
    nameEn: 'New York / New Jersey',
    nameZh: '纽约 / 新泽西港',
    timezone: 'America/New_York',
    boundingBox: {
      west: -74.22,
      south: 40.46,
      east: -73.92,
      north: 40.72,
    },
    center: [-74.08, 40.62],
    defaultZoom: 11.2,
    availableTimeRange: {
      start: '2024-06-01T00:00:00Z',
      endExclusive: '2024-09-01T00:00:00Z',
    },
  },
  {
    portCode: 'USHOU',
    nameEn: 'Houston',
    nameZh: '休斯敦港',
    timezone: 'America/Chicago',
    boundingBox: {
      west: -95.32,
      south: 29.24,
      east: -94.68,
      north: 29.78,
    },
    center: [-94.96, 29.58],
    defaultZoom: 10.2,
    availableTimeRange: {
      start: '2024-06-01T00:00:00Z',
      endExclusive: '2024-09-01T00:00:00Z',
    },
  },
]

export const PORT_BASELINE_WAIT_MIN: Record<PortCode, number> = {
  USLAX: 240,
  USNYC: 210,
  USHOU: 260,
}

export const PORT_ZONES_MAP: Record<PortCode, PortZonesCollection> = {
  USLAX: {
    type: 'FeatureCollection',
    features: [
      {
        type: 'Feature',
        id: 'USLAX_BOUNDARY',
        geometry: {
          type: 'MultiPolygon',
          coordinates: [
            [
              [
                [-118.35, 33.62],
                [-118.08, 33.62],
                [-118.08, 33.8],
                [-118.35, 33.8],
                [-118.35, 33.62],
              ],
            ],
          ],
        },
        properties: {
          portCode: 'USLAX',
          zoneCode: 'USLAX_BOUNDARY',
          zoneName: 'San Pedro Bay Port Boundary',
          zoneType: 'PORT_BOUNDARY',
        },
      },
      {
        type: 'Feature',
        id: 'USLAX_ANCHORAGE',
        geometry: {
          type: 'MultiPolygon',
          coordinates: [
            [
              [
                [-118.24, 33.66],
                [-118.12, 33.66],
                [-118.12, 33.715],
                [-118.24, 33.715],
                [-118.24, 33.66],
              ],
            ],
          ],
        },
        properties: {
          portCode: 'USLAX',
          zoneCode: 'USLAX_ANCHORAGE',
          zoneName: 'San Pedro Bay Outer Anchorage',
          zoneType: 'ANCHORAGE',
        },
      },
      {
        type: 'Feature',
        id: 'USLAX_BERTH',
        geometry: {
          type: 'MultiPolygon',
          coordinates: [
            [
              [
                [-118.29, 33.718],
                [-118.18, 33.718],
                [-118.18, 33.78],
                [-118.29, 33.78],
                [-118.29, 33.718],
              ],
            ],
          ],
        },
        properties: {
          portCode: 'USLAX',
          zoneCode: 'USLAX_BERTH',
          zoneName: 'LA / Long Beach Container & Bulk Terminals',
          zoneType: 'BERTH_AREA',
        },
      },
    ],
  },
  USNYC: {
    type: 'FeatureCollection',
    features: [
      {
        type: 'Feature',
        id: 'USNYC_BOUNDARY',
        geometry: {
          type: 'MultiPolygon',
          coordinates: [
            [
              [
                [-74.22, 40.46],
                [-73.92, 40.46],
                [-73.92, 40.72],
                [-74.22, 40.72],
                [-74.22, 40.46],
              ],
            ],
          ],
        },
        properties: {
          portCode: 'USNYC',
          zoneCode: 'USNYC_BOUNDARY',
          zoneName: 'NY/NJ Harbor Port Boundary',
          zoneType: 'PORT_BOUNDARY',
        },
      },
      {
        type: 'Feature',
        id: 'USNYC_ANCHORAGE',
        geometry: {
          type: 'MultiPolygon',
          coordinates: [
            [
              [
                [-74.08, 40.54],
                [-73.98, 40.54],
                [-73.98, 40.63],
                [-74.08, 40.63],
                [-74.08, 40.54],
              ],
            ],
          ],
        },
        properties: {
          portCode: 'USNYC',
          zoneCode: 'USNYC_ANCHORAGE',
          zoneName: 'Gravesend & Stapleton Anchorage',
          zoneType: 'ANCHORAGE',
        },
      },
      {
        type: 'Feature',
        id: 'USNYC_BERTH',
        geometry: {
          type: 'MultiPolygon',
          coordinates: [
            [
              [
                [-74.17, 40.64],
                [-74.05, 40.64],
                [-74.05, 40.71],
                [-74.17, 40.71],
                [-74.17, 40.64],
              ],
            ],
          ],
        },
        properties: {
          portCode: 'USNYC',
          zoneCode: 'USNYC_BERTH',
          zoneName: 'Port Newark / Elizabeth / Bayonne Terminals',
          zoneType: 'BERTH_AREA',
        },
      },
    ],
  },
  USHOU: {
    type: 'FeatureCollection',
    features: [
      {
        type: 'Feature',
        id: 'USHOU_BOUNDARY',
        geometry: {
          type: 'MultiPolygon',
          coordinates: [
            [
              [
                [-95.32, 29.24],
                [-94.68, 29.24],
                [-94.68, 29.78],
                [-95.32, 29.78],
                [-95.32, 29.24],
              ],
            ],
          ],
        },
        properties: {
          portCode: 'USHOU',
          zoneCode: 'USHOU_BOUNDARY',
          zoneName: 'Galveston Bay & Houston Ship Channel',
          zoneType: 'PORT_BOUNDARY',
        },
      },
      {
        type: 'Feature',
        id: 'USHOU_ANCHORAGE',
        geometry: {
          type: 'MultiPolygon',
          coordinates: [
            [
              [
                [-94.82, 29.26],
                [-94.69, 29.26],
                [-94.69, 29.38],
                [-94.82, 29.38],
                [-94.82, 29.26],
              ],
            ],
          ],
        },
        properties: {
          portCode: 'USHOU',
          zoneCode: 'USHOU_ANCHORAGE',
          zoneName: 'Galveston Entrance & Bolivar Roads Anchorage',
          zoneType: 'ANCHORAGE',
        },
      },
      {
        type: 'Feature',
        id: 'USHOU_BERTH',
        geometry: {
          type: 'MultiPolygon',
          coordinates: [
            [
              [
                [-95.06, 29.6],
                [-94.96, 29.6],
                [-94.96, 29.7],
                [-95.06, 29.7],
                [-95.06, 29.6],
              ],
            ],
            [
              [
                [-95.28, 29.69],
                [-95.05, 29.69],
                [-95.05, 29.77],
                [-95.28, 29.77],
                [-95.28, 29.69],
              ],
            ],
          ],
        },
        properties: {
          portCode: 'USHOU',
          zoneCode: 'USHOU_BERTH',
          zoneName: 'Bayport / Barbours Cut & Turning Basin Terminals',
          zoneType: 'BERTH_AREA',
        },
      },
    ],
  },
}

export interface SyntheticVesselRoute {
  vessel: VesselDetail
  portCode: PortCode
  waypoints: [number, number][]
  speedKn: number
  phaseOffset: number
  anchored: boolean
}

function makeSyntheticVessel(
  mmsi: number,
  vesselName: string,
  imo: string,
  callSign: string,
  vesselType: number,
  vesselCategory: VesselCategory,
  length: number,
  width: number,
  draft: number,
): VesselDetail {
  return {
    mmsi,
    vesselName,
    imo,
    callSign,
    vesselType,
    vesselCategory,
    length,
    width,
    draft,
    lastSeenAt: '2024-07-01T14:55:00Z',
    transceiver: 'A',
    cargo: vesselType,
  }
}

export const SYNTHETIC_PORT_ROUTES: Record<'USNYC' | 'USHOU', SyntheticVesselRoute[]> = {
  USNYC: [
    {
      portCode: 'USNYC',
      vessel: makeSyntheticVessel(367812400, 'ATLANTIC BRIDGE', 'IMO9482103', 'WDE4219', 74, 'CARGO', 298, 48, 14.2),
      waypoints: [
        [-74.028, 40.485],
        [-74.041, 40.558],
        [-74.045, 40.618],
        [-74.072, 40.648],
        [-74.132, 40.672],
        [-74.148, 40.684],
      ],
      speedKn: 11.4,
      phaseOffset: 0.05,
      anchored: false,
    },
    {
      portCode: 'USNYC',
      vessel: makeSyntheticVessel(356901200, 'HUDSON EXPRESS', 'IMO9523194', '3FKL8', 70, 'CARGO', 334, 48, 14.8),
      waypoints: [
        [-74.142, 40.678],
        [-74.105, 40.654],
        [-74.061, 40.642],
        [-74.044, 40.595],
        [-74.032, 40.515],
        [-74.005, 40.472],
      ],
      speedKn: 12.1,
      phaseOffset: 0.22,
      anchored: false,
    },
    {
      portCode: 'USNYC',
      vessel: makeSyntheticVessel(244670900, 'NORTHERN DAWN', 'IMO9411280', 'PBQR', 80, 'TANKER', 244, 42, 12.9),
      waypoints: [
        [-74.054, 40.588],
        [-74.055, 40.589],
        [-74.054, 40.587],
      ],
      speedKn: 0.1,
      phaseOffset: 0,
      anchored: true,
    },
    {
      portCode: 'USNYC',
      vessel: makeSyntheticVessel(368290100, 'BAYONNE TITAN', 'IMO9601142', 'WDJ8821', 52, 'TUG_SERVICE', 32, 11, 5.1),
      waypoints: [
        [-74.088, 40.652],
        [-74.118, 40.664],
        [-74.145, 40.674],
        [-74.112, 40.658],
      ],
      speedKn: 7.4,
      phaseOffset: 0.4,
      anchored: false,
    },
    {
      portCode: 'USNYC',
      vessel: makeSyntheticVessel(366945200, 'STATEN ISLAND FERRY II', 'IMO9221904', 'WDB7712', 60, 'PASSENGER', 94, 21, 4.3),
      waypoints: [
        [-74.015, 40.701],
        [-74.042, 40.672],
        [-74.072, 40.644],
        [-74.042, 40.672],
        [-74.015, 40.701],
      ],
      speedKn: 14.2,
      phaseOffset: 0.1,
      anchored: false,
    },
    {
      portCode: 'USNYC',
      vessel: makeSyntheticVessel(538007120, 'NEWARK HORIZON', 'IMO9711092', 'V7AP4', 71, 'CARGO', 266, 37, 11.9),
      waypoints: [
        [-74.032, 40.562],
        [-74.033, 40.563],
        [-74.031, 40.561],
      ],
      speedKn: 0.2,
      phaseOffset: 0.3,
      anchored: true,
    },
    {
      portCode: 'USNYC',
      vessel: makeSyntheticVessel(311048200, 'RARITAN VENTURE', 'IMO9398711', 'C6YM9', 82, 'TANKER', 183, 32, 11.1),
      waypoints: [
        [-74.038, 40.495],
        [-74.065, 40.505],
        [-74.122, 40.508],
        [-74.185, 40.522],
      ],
      speedKn: 9.8,
      phaseOffset: 0.65,
      anchored: false,
    },
    {
      portCode: 'USNYC',
      vessel: makeSyntheticVessel(367550810, 'KILL VAN PILOT', 'IMO9508831', 'WDF2014', 50, 'TUG_SERVICE', 24, 7, 3.2),
      waypoints: [
        [-74.068, 40.641],
        [-74.095, 40.644],
        [-74.132, 40.645],
        [-74.092, 40.642],
      ],
      speedKn: 16.5,
      phaseOffset: 0.5,
      anchored: false,
    },
    {
      portCode: 'USNYC',
      vessel: makeSyntheticVessel(636019440, 'ELIZABETH STAR', 'IMO9810345', 'D5RP2', 74, 'CARGO', 300, 48, 13.8),
      waypoints: [
        [-74.151, 40.681],
        [-74.151, 40.6812],
      ],
      speedKn: 0.0,
      phaseOffset: 0,
      anchored: true,
    },
    {
      portCode: 'USNYC',
      vessel: makeSyntheticVessel(367118900, 'SANDY HOOK MARINER', 'IMO9351120', 'WDC9031', 30, 'FISHING', 38, 9, 4.1),
      waypoints: [
        [-73.988, 40.482],
        [-73.962, 40.515],
        [-73.948, 40.542],
        [-73.975, 40.511],
      ],
      speedKn: 6.4,
      phaseOffset: 0.15,
      anchored: false,
    },
  ],
  USHOU: [
    {
      portCode: 'USHOU',
      vessel: makeSyntheticVessel(538008410, 'GALVESTON ENERGY', 'IMO9642218', 'V7KQ9', 80, 'TANKER', 274, 48, 14.5),
      waypoints: [
        [-94.715, 29.305],
        [-94.775, 29.342],
        [-94.848, 29.405],
        [-94.922, 29.495],
        [-94.985, 29.615],
        [-95.012, 29.655],
      ],
      speedKn: 11.8,
      phaseOffset: 0.08,
      anchored: false,
    },
    {
      portCode: 'USHOU',
      vessel: makeSyntheticVessel(367901320, 'BAYPORT CARRIER', 'IMO9590211', 'WDK5520', 74, 'CARGO', 294, 32, 12.6),
      waypoints: [
        [-95.018, 29.618],
        [-94.988, 29.585],
        [-94.935, 29.512],
        [-94.862, 29.418],
        [-94.782, 29.348],
      ],
      speedKn: 12.6,
      phaseOffset: 0.3,
      anchored: false,
    },
    {
      portCode: 'USHOU',
      vessel: makeSyntheticVessel(255806140, 'BOLIVAR VOYAGER', 'IMO9477812', 'CQAL4', 84, 'TANKER', 228, 38, 12.1),
      waypoints: [
        [-94.748, 29.318],
        [-94.749, 29.319],
        [-94.747, 29.317],
      ],
      speedKn: 0.1,
      phaseOffset: 0,
      anchored: true,
    },
    {
      portCode: 'USHOU',
      vessel: makeSyntheticVessel(311092340, 'SABINE CHEMICAL', 'IMO9534190', 'C6ZT3', 80, 'TANKER', 185, 32, 10.9),
      waypoints: [
        [-94.778, 29.302],
        [-94.779, 29.301],
        [-94.777, 29.303],
      ],
      speedKn: 0.2,
      phaseOffset: 0,
      anchored: true,
    },
    {
      portCode: 'USHOU',
      vessel: makeSyntheticVessel(367441200, 'CHANNEL ESCORT IV', 'IMO9621901', 'WDG1108', 52, 'TUG_SERVICE', 34, 12, 5.4),
      waypoints: [
        [-95.002, 29.642],
        [-95.068, 29.708],
        [-95.142, 29.732],
        [-95.215, 29.742],
      ],
      speedKn: 8.1,
      phaseOffset: 0.45,
      anchored: false,
    },
    {
      portCode: 'USHOU',
      vessel: makeSyntheticVessel(368112900, 'BARBOURS PILOT', 'IMO9550012', 'WDL4490', 50, 'TUG_SERVICE', 22, 6, 2.9),
      waypoints: [
        [-94.735, 29.325],
        [-94.795, 29.358],
        [-94.845, 29.392],
        [-94.795, 29.358],
      ],
      speedKn: 17.8,
      phaseOffset: 0.2,
      anchored: false,
    },
    {
      portCode: 'USHOU',
      vessel: makeSyntheticVessel(477912300, 'PACIFIC HARMONY', 'IMO9744510', 'VRQP7', 70, 'CARGO', 255, 43, 13.1),
      waypoints: [
        [-95.128, 29.735],
        [-95.128, 29.7352],
      ],
      speedKn: 0.0,
      phaseOffset: 0,
      anchored: true,
    },
    {
      portCode: 'USHOU',
      vessel: makeSyntheticVessel(366881400, 'SAN JACINTO BARGE', 'IMO9310045', 'WDA3319', 31, 'TUG_SERVICE', 42, 14, 4.8),
      waypoints: [
        [-95.195, 29.739],
        [-95.125, 29.728],
        [-95.055, 29.704],
        [-95.125, 29.728],
      ],
      speedKn: 5.9,
      phaseOffset: 0.55,
      anchored: false,
    },
    {
      portCode: 'USHOU',
      vessel: makeSyntheticVessel(367209440, 'TRINITY SHRIMPER', 'IMO9188210', 'WDC4120', 30, 'FISHING', 28, 8, 3.4),
      waypoints: [
        [-94.865, 29.455],
        [-94.912, 29.485],
        [-94.888, 29.525],
        [-94.845, 29.482],
      ],
      speedKn: 4.8,
      phaseOffset: 0.35,
      anchored: false,
    },
  ],
}

export const ALL_MOCK_VESSELS_WITH_PORT: Array<{ portCode: PortCode; vessel: VesselDetail }> = [
  ...NOAA_VESSELS.map((vessel) => ({ portCode: 'USLAX' as PortCode, vessel })),
  ...SYNTHETIC_PORT_ROUTES.USNYC.map((r) => ({ portCode: 'USNYC' as PortCode, vessel: r.vessel })),
  ...SYNTHETIC_PORT_ROUTES.USHOU.map((r) => ({ portCode: 'USHOU' as PortCode, vessel: r.vessel })),
]

export function computeCongestionIndex(
  portCode: PortCode,
  avgAnchorageWaitMin: number,
  anchoredVessels: number,
  activeVessels: number,
): number {
  const baseline = PORT_BASELINE_WAIT_MIN[portCode]
  const waitRatio = Math.min(2.0, avgAnchorageWaitMin / baseline)
  const anchorShare = anchoredVessels / Math.max(1, activeVessels)
  const raw = (0.6 * (waitRatio / 2.0) + 0.4 * Math.min(1.0, anchorShare / 0.5)) * 100.0
  return Math.round(Math.min(100.0, raw) * 10) / 10
}

function generateDailySeriesForPort(portCode: PortCode): DailyMetricPoint[] {
  const startMs = Date.parse('2024-06-01T00:00:00Z')
  const endMs = Date.parse('2024-08-31T00:00:00Z')
  const dayMs = 86_400_000
  const result: DailyMetricPoint[] = []

  const portProfile =
    portCode === 'USLAX'
      ? { baseActive: 92, baseAnchor: 14, baseWait: 245, amp: 1.0, phase: 0.4 }
      : portCode === 'USNYC'
        ? { baseActive: 78, baseAnchor: 10, baseWait: 185, amp: 0.85, phase: 1.8 }
        : { baseActive: 84, baseAnchor: 15, baseWait: 268, amp: 1.15, phase: 3.1 }

  let dayIdx = 0
  for (let ms = startMs; ms <= endMs; ms += dayMs) {
    const d = new Date(ms)
    const metricDate = d.toISOString().slice(0, 10)
    // Mid-July congestion wave + weekly operational rhythm
    const julyPeak = Math.exp(-Math.pow((dayIdx - 47) / 11, 2))
    const augWave = Math.exp(-Math.pow((dayIdx - 76) / 9, 2)) * 0.65
    const weekly = Math.sin((dayIdx + portProfile.phase) * ((2 * Math.PI) / 7))
    const micro = Math.cos((dayIdx * 1.7) + portProfile.phase)

    const activeVessels = Math.round(
      portProfile.baseActive + weekly * 7 + julyPeak * 18 * portProfile.amp + augWave * 11 + micro * 3,
    )
    const anchoredVessels = Math.max(
      4,
      Math.round(portProfile.baseAnchor + julyPeak * 14 * portProfile.amp + augWave * 7 + weekly * 2.5 + micro * 1.8),
    )
    const berthedVessels = Math.max(
      18,
      Math.round(activeVessels * 0.58 - julyPeak * 3 + weekly * 3),
    )
    const arrivals = Math.max(8, Math.round(activeVessels * 0.21 + weekly * 3 + micro * 2))
    const departures = Math.max(8, Math.round(activeVessels * 0.20 - weekly * 2 + micro * 2))
    const avgAnchorageWaitMin = Math.round(
      (portProfile.baseWait + julyPeak * 165 * portProfile.amp + augWave * 85 + weekly * 22 + micro * 14) * 10,
    ) / 10

    const congestionIndex = computeCongestionIndex(
      portCode,
      avgAnchorageWaitMin,
      anchoredVessels,
      activeVessels,
    )

    // Vessel category composition
    const cargo =
      portCode === 'USHOU'
        ? Math.round(activeVessels * 0.31)
        : portCode === 'USNYC'
          ? Math.round(activeVessels * 0.44)
          : Math.round(activeVessels * 0.47)
    const tanker =
      portCode === 'USHOU'
        ? Math.round(activeVessels * 0.39)
        : portCode === 'USNYC'
          ? Math.round(activeVessels * 0.21)
          : Math.round(activeVessels * 0.19)
    const tug = Math.round(activeVessels * 0.21)
    const passenger = portCode === 'USNYC' ? Math.round(activeVessels * 0.07) : Math.round(activeVessels * 0.04)
    const other = Math.max(2, activeVessels - cargo - tanker - tug - passenger)

    result.push({
      metricDate,
      activeVessels,
      anchoredVessels,
      berthedVessels,
      arrivals,
      departures,
      avgAnchorageWaitMin,
      congestionIndex,
      typeBreakdown: {
        CARGO: cargo,
        TANKER: tanker,
        TUG_SERVICE: tug,
        PASSENGER: passenger,
        OTHER: other,
      },
    })
    dayIdx++
  }

  return result
}

export const PORT_DAILY_SERIES: Record<PortCode, DailyMetricPoint[]> = {
  USLAX: generateDailySeriesForPort('USLAX'),
  USNYC: generateDailySeriesForPort('USNYC'),
  USHOU: generateDailySeriesForPort('USHOU'),
}

function buildMockPortCalls(): PortCallItem[] {
  const calls: PortCallItem[] = []
  let nextId = 101

  // Anchor with exact API_CONTRACT.md example SEA FALCON
  calls.push({
    id: nextId++,
    portCode: 'USLAX',
    mmsi: 241326000,
    vesselName: 'SEA FALCON',
    vesselCategory: 'TANKER',
    enteredAt: '2024-07-01T08:10:00Z',
    exitedAt: '2024-07-02T14:20:00Z',
    anchorageWaitMin: 185,
    berthStayMin: 1420,
    totalStayMin: 1810,
    stayType: 'ANCHOR_AND_BERTH',
    maxDraft: 13.7,
  })

  // Real USLAX vessels across June-Aug 2024
  const uslaxCandidates = NOAA_VESSELS.filter((v) => v.mmsi !== 241326000 && v.vesselName)
  const stayTypes: StayType[] = ['ANCHOR_AND_BERTH', 'DIRECT_BERTH', 'ANCHOR_ONLY']

  for (let i = 0; i < 64; i++) {
    const v = uslaxCandidates[i % uslaxCandidates.length]!
    const dayOffset = (i * 1.38) % 88
    const enteredMs = Date.parse('2024-06-02T03:00:00Z') + Math.round(dayOffset * 86_400_000) + ((i * 37) % 18) * 3_600_000
    const stayType = stayTypes[i % 5 === 0 ? 2 : i % 3 === 0 ? 1 : 0]!
    const anchorageWaitMin =
      stayType === 'DIRECT_BERTH' ? 12 : 95 + ((i * 53) % 420)
    const berthStayMin =
      stayType === 'ANCHOR_ONLY' ? 0 : 420 + ((i * 131) % 1920)
    const totalStayMin = anchorageWaitMin + berthStayMin + (stayType === 'ANCHOR_AND_BERTH' ? 65 : 20)
    const exitedMs = enteredMs + totalStayMin * 60_000

    calls.push({
      id: nextId++,
      portCode: 'USLAX',
      mmsi: v.mmsi,
      vesselName: v.vesselName,
      vesselCategory: v.vesselCategory,
      enteredAt: new Date(enteredMs).toISOString().replace('.000Z', 'Z'),
      exitedAt: new Date(exitedMs).toISOString().replace('.000Z', 'Z'),
      anchorageWaitMin,
      berthStayMin,
      totalStayMin,
      stayType,
      maxDraft: v.draft,
    })
  }

  for (const pCode of ['USNYC', 'USHOU'] as const) {
    const fleet = SYNTHETIC_PORT_ROUTES[pCode]
    for (let i = 0; i < 48; i++) {
      const route = fleet[i % fleet.length]!
      const v = route.vessel
      const dayOffset = (i * 1.85) % 88
      const enteredMs = Date.parse('2024-06-02T06:00:00Z') + Math.round(dayOffset * 86_400_000) + ((i * 29) % 16) * 3_600_000
      const stayType = stayTypes[i % 4 === 0 ? 2 : i % 3 === 0 ? 1 : 0]!
      const baseWait = pCode === 'USHOU' ? 140 : 85
      const anchorageWaitMin =
        stayType === 'DIRECT_BERTH' ? 8 : baseWait + ((i * 61) % 390)
      const berthStayMin =
        stayType === 'ANCHOR_ONLY' ? 0 : 380 + ((i * 113) % 1750)
      const totalStayMin = anchorageWaitMin + berthStayMin + 45
      const exitedMs = enteredMs + totalStayMin * 60_000

      calls.push({
        id: nextId++,
        portCode: pCode,
        mmsi: v.mmsi,
        vesselName: v.vesselName,
        vesselCategory: v.vesselCategory,
        enteredAt: new Date(enteredMs).toISOString().replace('.000Z', 'Z'),
        exitedAt: new Date(exitedMs).toISOString().replace('.000Z', 'Z'),
        anchorageWaitMin,
        berthStayMin,
        totalStayMin,
        stayType,
        maxDraft: v.draft,
      })
    }
  }

  return calls
}

export const MOCK_PORT_CALLS: PortCallItem[] = buildMockPortCalls()
