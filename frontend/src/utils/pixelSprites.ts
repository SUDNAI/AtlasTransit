import type { Map as MapLibreMap } from 'maplibre-gl'
import type { LandMode, TrafficStatus, VesselCategory } from '../types/api'
import { ALL_VESSEL_CATEGORIES } from './format'

const STATUS_LIST: TrafficStatus[] = ['FREE', 'MODERATE', 'CONGESTED', 'SEVERE']

export function getPixelVesselIconName(category: VesselCategory, isMoving: boolean): string {
  return `px-vessel-${category}-${isMoving ? 'moving' : 'anchored'}`
}

export function getPixelVehicleIconName(mode: LandMode, status: TrafficStatus): string {
  return `px-land-${mode === 'RAIL' ? 'train' : 'truck'}-${status}`
}

export function getPixelHubIconName(hubType: string, status: TrafficStatus): string {
  const kind = hubType === 'INTERMODAL_YARD' ? 'yard' : 'gate'
  return `px-hub-${kind}-${status}`
}

function gridToImageData(
  grid: string[],
  palette: Record<string, string>,
  pixelSize = 3,
): ImageData {
  const rows = grid.length
  const cols = grid[0]?.length ?? 16
  const canvas = document.createElement('canvas')
  canvas.width = cols * pixelSize
  canvas.height = rows * pixelSize
  const ctx = canvas.getContext('2d')!
  ctx.imageSmoothingEnabled = false
  ctx.clearRect(0, 0, canvas.width, canvas.height)

  for (let r = 0; r < rows; r++) {
    const row = grid[r]!
    for (let c = 0; c < cols; c++) {
      const ch = row[c]
      if (!ch || ch === '.') continue
      const color = palette[ch]
      if (!color) continue
      ctx.fillStyle = color
      ctx.fillRect(c * pixelSize, r * pixelSize, pixelSize, pixelSize)
    }
  }
  return ctx.getImageData(0, 0, canvas.width, canvas.height)
}

const OUTLINE = '#142238'
const CREAM = '#F7F1E1'
const WHITE = '#FFFFFF'
const STEEL = '#A6B4C4'
const DARK_DECK = '#2B3E54'
const GLASS = '#7CE0F4'
const GOLD = '#F7C948'

const VESSEL_ACCENTS: Record<VesselCategory, string> = {
  CARGO: '#1A7FA6',
  TANKER: '#D93829',
  PASSENGER: '#7A4E9D',
  TUG_SERVICE: '#E89F24',
  FISHING: '#2E8B57',
  PLEASURE: '#4A82B5',
  OTHER: '#5F7182',
}

// 16x16 top-down hulls pointing North (0 deg)
const CARGO_GRID = [
  '.......OO.......',
  '......OHHO......',
  '.....OHCCHO.....',
  '....OHBBBBHO....',
  '....OARRGBBO....',
  '....OARRGBBO....',
  '....OAYYCCBO....',
  '....OARRYYBO....',
  '....OAGGCCBO....',
  '....OABBRRBO....',
  '....OOWWWWOO....',
  '....OWGGGGWO....',
  '....OOWWWWOO....',
  '....OHHKKHHO....',
  '.....OOOOOO.....',
  '................',
]

const TANKER_GRID = [
  '.......OO.......',
  '......OHHO......',
  '.....OHSSHO.....',
  '....OHDDDDOO....',
  '....OHDSSDHO....',
  '....OHWSSWHO....',
  '....OHDSSDHO....',
  '....OHWSSWHO....',
  '....OHDSSDHO....',
  '....OHWSSWHO....',
  '....OHDSSDHO....',
  '....OOWWWWOO....',
  '....OWGGGGWO....',
  '....OHDDDDHO....',
  '.....OOOOOO.....',
  '................',
]

const PASSENGER_GRID = [
  '.......OO.......',
  '......OWWO......',
  '.....OWGGWO.....',
  '....OWWWWWWO....',
  '....OWAAAAWO....',
  '....OWWGGWWO....',
  '....OWGYYGWO....',
  '....OWWGGWWO....',
  '....OWWWWWWO....',
  '....OWAAAAWO....',
  '....OWWWWWWO....',
  '....OWAAAAWO....',
  '....OWWWWWWO....',
  '.....OWWWWO.....',
  '......OOOO......',
  '................',
]

const TUG_GRID = [
  '................',
  '......OOOO......',
  '.....OKKKKO.....',
  '....OKAAAAKO....',
  '....OAAWWAAO....',
  '....OAWGGWAO....',
  '....OAWWWWAO....',
  '....OAAKKAAO....',
  '....OADDDDAO....',
  '....OADSSDAO....',
  '....OADDDDAO....',
  '....OAAAAAAO....',
  '.....OAAAAO.....',
  '......OOOO......',
  '................',
  '................',
]

const FISHING_GRID = [
  '................',
  '.......OO.......',
  '......OAAO......',
  '.....OAWWAO.....',
  '.....OWGGWO.....',
  '.....OWWWWO.....',
  '.....OAAAAO.....',
  '.....OASSAO.....',
  '.....OASSAO.....',
  '.....OAAAAO.....',
  '.....OADDAO.....',
  '......OOOO......',
  '................',
  '................',
  '................',
  '................',
]

const PLEASURE_GRID = [
  '................',
  '.......OO.......',
  '......OWWO......',
  '.....OWGGWO.....',
  '.....OWAAWO.....',
  '.....OWGGWO.....',
  '.....OWWWWO.....',
  '.....OWAAWO.....',
  '.....OWWWWO.....',
  '.....OWSSWO.....',
  '......OWWO......',
  '......OOOO......',
  '................',
  '................',
  '................',
  '................',
]

const OTHER_GRID = [
  '................',
  '.......OO.......',
  '......OAAO......',
  '.....OAASAO.....',
  '.....OAWWAO.....',
  '.....OAYYAO.....',
  '.....OAWWAO.....',
  '.....OASSAO.....',
  '.....OADDAO.....',
  '.....OAAAAO.....',
  '......OOOO......',
  '................',
  '................',
  '................',
  '................',
  '................',
]

// Anchored / moored octagonal pixel buoy ring
const ANCHORED_GRID = [
  '................',
  '................',
  '................',
  '......OOOO......',
  '.....OWWWWO.....',
  '....OWWAAWWO....',
  '...OWWAAAAWWO...',
  '...OWAAWWAAWO...',
  '...OWAAWWAAWO...',
  '...OWWAAAAWWO...',
  '....OWWAAWWO....',
  '.....OWWWWO.....',
  '......OOOO......',
  '................',
  '................',
  '................',
]

// 16x16 Semi-truck pointing North
const TRUCK_GRID = [
  '................',
  '.....OOOOOO.....',
  '....OYYYYYYO....',
  '....OWGGGGWO....',
  '....OOKKKKOO....',
  '.....OKKKKO.....',
  '....OOWWWWOO....',
  '....OSSTSSSO....',
  '....OSTTTTTO....',
  '....OSTWWTTO....',
  '....OSTWWTTO....',
  '....OSTTTTTO....',
  '....OSTTTTTO....',
  '....OSSSSSSO....',
  '.....OOOOOO.....',
  '................',
]

// 16x16 Freight train (locomotive + coupled container car) pointing North
const TRAIN_GRID = [
  '......OOOO......',
  '.....OKYYKO.....',
  '.....OGGGGO.....',
  '.....OSSSSO.....',
  '.....OKKKKO.....',
  '.....OSSSSO.....',
  '.....OOKKOO.....',
  '......OKKO......',
  '.....OOOOOO.....',
  '.....OSTTSO.....',
  '.....OSTWWO.....',
  '.....OSTTSO.....',
  '.....OSTWWO.....',
  '.....OSTTSO.....',
  '.....OOOOOO.....',
  '................',
]

// 16x16 Harbor gatehouse / mini gantry crane
const HUB_GATE_GRID = [
  '..OOOOOOOOOOOO..',
  '.OSSSSSSSSSSSSO.',
  '.OSRRRRRRRRRRSO.',
  '.OSSSSSOOSSSSSO.',
  '..OOOOOYYOOOOO..',
  '...OCCCCCCCCO...',
  '...OCWWCCWWCO...',
  '...OCGGCCGGCO...',
  '...OCCCCCCCCO...',
  '...OOKKCCKKOO...',
  '..OOKKCCCCKKOO..',
  '.OOKKKKKKKKKKOO.',
  '.OOWWWWWWWWWWOO.',
  '..OOOOOOOOOOOO..',
  '................',
  '................',
]

// 16x16 Intermodal rail yard depot with stacked containers
const HUB_YARD_GRID = [
  '.OOOOOOOOOOOOOO.',
  'OSSSSYYYYYYSSSSO',
  'OSRRRRRRRRRRRRSO',
  'OSSSSOOKKOOSSSSO',
  '.OOKKOBBBBOAKKO.',
  '.OOKKOBBBBOAKKO.',
  '.OOKKOCRRCOAKKO.',
  '.OOKKOCRRCOAKKO.',
  '.OOWWOOOOOOWWOO.',
  '.OOKKGGGGGGKKOO.',
  '.OOKKGGGGGGKKOO.',
  '.OSSSSSSSSSSSSO.',
  '..OOOOOOOOOOOO..',
  '................',
  '................',
  '................',
]

function statusColors(status: TrafficStatus, isRail: boolean): { primary: string; roof: string } {
  if (isRail) {
    if (status === 'FREE') return { primary: '#0D9488', roof: '#5EC2DC' }
    if (status === 'MODERATE') return { primary: '#1A659E', roof: '#60A5FA' }
    if (status === 'CONGESTED') return { primary: '#D97706', roof: '#FBBF24' }
    return { primary: '#C02626', roof: '#F87171' }
  }
  if (status === 'FREE') return { primary: '#2E8B57', roof: '#4ADE80' }
  if (status === 'MODERATE') return { primary: '#E89F24', roof: '#FCD34D' }
  if (status === 'CONGESTED') return { primary: '#E06620', roof: '#FB923C' }
  return { primary: '#C02626', roof: '#F87171' }
}

function drawVesselPixelSprite(category: VesselCategory, isMoving: boolean): ImageData {
  const accent = VESSEL_ACCENTS[category]
  if (!isMoving) {
    return gridToImageData(ANCHORED_GRID, {
      O: OUTLINE,
      W: WHITE,
      A: accent,
    })
  }

  const basePalette: Record<string, string> = {
    O: OUTLINE,
    H: DARK_DECK,
    K: '#1F2F42',
    W: WHITE,
    C: CREAM,
    S: STEEL,
    G: GLASS,
    A: accent,
    D: category === 'TANKER' ? '#D93829' : '#3C4F63',
    R: '#D93829',
    B: '#1A659E',
    Y: GOLD,
  }

  const gridMap: Record<VesselCategory, string[]> = {
    CARGO: CARGO_GRID,
    TANKER: TANKER_GRID,
    PASSENGER: PASSENGER_GRID,
    TUG_SERVICE: TUG_GRID,
    FISHING: FISHING_GRID,
    PLEASURE: PLEASURE_GRID,
    OTHER: OTHER_GRID,
  }

  return gridToImageData(gridMap[category], basePalette)
}

function drawVehiclePixelSprite(mode: LandMode, status: TrafficStatus): ImageData {
  const isRail = mode === 'RAIL'
  const c = statusColors(status, isRail)
  return gridToImageData(isRail ? TRAIN_GRID : TRUCK_GRID, {
    O: OUTLINE,
    K: '#24354B',
    W: WHITE,
    G: GLASS,
    Y: GOLD,
    S: STEEL,
    T: c.primary,
  })
}

function drawHubPixelSprite(hubType: 'PORT_GATE' | 'INTERMODAL_YARD', status: TrafficStatus): ImageData {
  const isYard = hubType === 'INTERMODAL_YARD'
  const c = statusColors(status, isYard)
  return gridToImageData(isYard ? HUB_YARD_GRID : HUB_GATE_GRID, {
    O: OUTLINE,
    K: '#24354B',
    W: CREAM,
    S: STEEL,
    G: GLASS,
    Y: GOLD,
    C: isYard ? '#2A3F59' : '#E9DFC6',
    R: c.primary,
    B: '#1A659E',
    A: '#E89F24',
  })
}

export function registerAllPixelSprites(map: MapLibreMap): void {
  for (const cat of ALL_VESSEL_CATEGORIES) {
    for (const isMoving of [true, false]) {
      const name = getPixelVesselIconName(cat, isMoving)
      if (!map.hasImage(name)) {
        map.addImage(name, drawVesselPixelSprite(cat, isMoving), { pixelRatio: 2 })
      }
    }
  }
  for (const status of STATUS_LIST) {
    const truckName = getPixelVehicleIconName('HIGHWAY', status)
    if (!map.hasImage(truckName)) {
      map.addImage(truckName, drawVehiclePixelSprite('HIGHWAY', status), { pixelRatio: 2 })
    }
    const trainName = getPixelVehicleIconName('RAIL', status)
    if (!map.hasImage(trainName)) {
      map.addImage(trainName, drawVehiclePixelSprite('RAIL', status), { pixelRatio: 2 })
    }
    const gateName = getPixelHubIconName('PORT_GATE', status)
    if (!map.hasImage(gateName)) {
      map.addImage(gateName, drawHubPixelSprite('PORT_GATE', status), { pixelRatio: 2 })
    }
    const yardName = getPixelHubIconName('INTERMODAL_YARD', status)
    if (!map.hasImage(yardName)) {
      map.addImage(yardName, drawHubPixelSprite('INTERMODAL_YARD', status), { pixelRatio: 2 })
    }
  }
}
