import type { Map as MapLibreMap } from 'maplibre-gl'
import type { VesselCategory } from '../types/api'
import { ALL_VESSEL_CATEGORIES, VESSEL_CATEGORY_META } from './format'

export function getVesselIconName(category: VesselCategory, isMoving: boolean): string {
  return `vessel-${category}-${isMoving ? 'moving' : 'anchored'}`
}

function drawShipHullImage(color: string, isMoving: boolean): ImageData {
  const size = 48
  const canvas = document.createElement('canvas')
  canvas.width = size
  canvas.height = size
  const ctx = canvas.getContext('2d')!
  const cx = size / 2
  const cy = size / 2

  ctx.clearRect(0, 0, size, size)

  if (isMoving) {
    // Crisp directional maritime vessel hull pointing North (0 deg)
    ctx.beginPath()
    ctx.moveTo(cx, 6)
    ctx.lineTo(cx + 10, 20)
    ctx.lineTo(cx + 9, 39)
    ctx.lineTo(cx, 35)
    ctx.lineTo(cx - 9, 39)
    ctx.lineTo(cx - 10, 20)
    ctx.closePath()

    ctx.fillStyle = color
    ctx.fill()
    ctx.lineWidth = 2.4
    ctx.strokeStyle = '#FFFFFF'
    ctx.stroke()

    // Subtle dark outer halo for daylight chart legibility
    ctx.lineWidth = 0.8
    ctx.strokeStyle = 'rgba(15, 35, 52, 0.45)'
    ctx.stroke()
  } else {
    // Anchored / moored precision ring marker
    ctx.beginPath()
    ctx.arc(cx, cy, 10, 0, Math.PI * 2)
    ctx.fillStyle = '#FFFFFF'
    ctx.fill()
    ctx.lineWidth = 3.2
    ctx.strokeStyle = color
    ctx.stroke()

    ctx.beginPath()
    ctx.arc(cx, cy, 3.5, 0, Math.PI * 2)
    ctx.fillStyle = color
    ctx.fill()
  }

  return ctx.getImageData(0, 0, size, size)
}

export function registerVesselIcons(map: MapLibreMap): void {
  for (const cat of ALL_VESSEL_CATEGORIES) {
    const color = VESSEL_CATEGORY_META[cat].color
    for (const isMoving of [true, false]) {
      const name = getVesselIconName(cat, isMoving)
      if (!map.hasImage(name)) {
        const imgData = drawShipHullImage(color, isMoving)
        map.addImage(name, imgData, { pixelRatio: 2 })
      }
    }
  }
}
