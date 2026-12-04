import type { PaletteConfig, Point3, Pose, Viewport, PolyStyle } from './types';
export const PALETTE: PaletteConfig = {
  bg: '#313866',
  bgCenter: '#373F73',
  bgEdge: '#272D54',
  lavender: '#5B64A4',
  lavenderLight: '#7680C4',
  lavenderBright: '#959FDE',
  lavenderMid: '#4D5691',
  lavenderDark: '#3E467A',
  lavenderDeep: '#2C335E',
  crimson: '#E73D4F',
  crimsonBright: '#FF5366',
  crimsonSoft: 'rgba(231, 61, 79, 0.35)',
  white: '#F2F4FC',
  mutedText: '#8A93C7',
}

export function clamp(v: number, min = 0, max = 1) {
  return Math.max(min, Math.min(max, v))
}

export function lerp(a: number, b: number, t: number) {
  return a + (b - a) * t
}

export function invLerp(a: number, b: number, v: number) {
  if (a === b) return 0
  return clamp((v - a) / (b - a), 0, 1)
}

export function smoothstep(edge0: number, edge1: number, x: number) {
  const t = clamp((x - edge0) / (edge1 - edge0), 0, 1)
  return t * t * (3 - 2 * t)
}

export function easeInOutCubic(t: number) {
  const c = clamp(t, 0, 1)
  return c < 0.5 ? 4 * c * c * c : 1 - Math.pow(-2 * c + 2, 3) / 2
}

export function easeOutCubic(t: number) {
  const c = clamp(t, 0, 1)
  return 1 - Math.pow(1 - c, 3)
}

export function easeInOutQuart(t: number) {
  const c = clamp(t, 0, 1)
  return c < 0.5 ? 8 * c * c * c * c : 1 - Math.pow(-2 * c + 2, 4) / 2
}

export function easeOutBack(t: number, s = 1.35) {
  const c = clamp(t, 0, 1)
  const f = c - 1
  return 1 + (s + 1) * f * f * f + s * f * f
}

/**
 * Transform a 3D point using a Z -> X -> Y Euler transform + translation.
 * Local coordinates: +X right, +Y down, +Z out of screen / UP from stage floor.
 */
export function transformPoint(p: Point3, pose: Pose) {
  let x = p.x * (pose.scale ?? 1)
  let y = p.y * (pose.scale ?? 1)
  let z = p.z * (pose.scale ?? 1)

  // 1. Local Z rotation (spin in plane)
  if (pose.rz) {
    const cz = Math.cos(pose.rz)
    const sz = Math.sin(pose.rz)
    const nx = x * cz - y * sz
    const ny = x * sz + y * cz
    x = nx
    y = ny
  }

  // 2. X rotation (pitch: positive pitches top away into screen, +Z points UP)
  if (pose.rx) {
    const cx = Math.cos(pose.rx)
    const sx = Math.sin(pose.rx)
    const ny = y * cx - z * sx
    const nz = y * sx + z * cx
    y = ny
    z = nz
  }

  // 3. Y rotation (yaw)
  if (pose.ry) {
    const cy = Math.cos(pose.ry)
    const sy = Math.sin(pose.ry)
    const nx = x * cy + z * sy
    const nz = -x * sy + z * cy
    x = nx
    z = nz
  }

  // 4. World roll (optional screen-plane tilt after yaw)
  if (pose.roll) {
    const cr = Math.cos(pose.roll)
    const sr = Math.sin(pose.roll)
    const nx = x * cr - y * sr
    const ny = x * sr + y * cr
    x = nx
    y = ny
  }

  return {
    x: x + (pose.tx ?? 0),
    y: y + (pose.ty ?? 0),
    z: z + (pose.tz ?? 0),
  }
}

/**
 * Project a world 3D point onto 2D viewport coordinates.
 * Camera sits at (0, 0, focal) looking toward -Z.
 */
export function projectPoint(wp: Point3, viewport: Viewport) {
  const focal = viewport.focal
  const denom = Math.max(80, focal - wp.z)
  const k = focal / denom
  return {
    x: viewport.cx + wp.x * k,
    y: viewport.cy + wp.y * k,
    z: wp.z,
    k,
  }
}

export function transformAndProject(localPt: Point3, pose: Pose, viewport: Viewport) {
  return projectPoint(transformPoint(localPt, pose), viewport)
}

/**
 * Draw a 3D polygon on 2D canvas given an array of local 3D points.
 */
export function drawPoly3D(ctx: CanvasRenderingContext2D, pts3D: Point3[], pose: Pose, viewport: Viewport, { fill, stroke, lineWidth = 1, close = true }: PolyStyle = {}) {
  if (!pts3D.length) return
  ctx.beginPath()
  for (let i = 0; i < pts3D.length; i++) {
    const p = transformAndProject(pts3D[i], pose, viewport)
    if (i === 0) ctx.moveTo(p.x, p.y)
    else ctx.lineTo(p.x, p.y)
  }
  if (close) ctx.closePath()
  if (fill) {
    ctx.fillStyle = fill
    ctx.fill()
  }
  if (stroke) {
    ctx.strokeStyle = stroke
    ctx.lineWidth = lineWidth
    ctx.stroke()
  }
}

/**
 * Draw a 3D world-space polygon (already transformed).
 */
export function drawWorldPoly(ctx: CanvasRenderingContext2D, worldPts: Point3[], viewport: Viewport, { fill, stroke, lineWidth = 1, close = true }: PolyStyle = {}) {
  if (!worldPts.length) return
  ctx.beginPath()
  for (let i = 0; i < worldPts.length; i++) {
    const p = projectPoint(worldPts[i], viewport)
    if (i === 0) ctx.moveTo(p.x, p.y)
    else ctx.lineTo(p.x, p.y)
  }
  if (close) ctx.closePath()
  if (fill) {
    ctx.fillStyle = fill
    ctx.fill()
  }
  if (stroke) {
    ctx.strokeStyle = stroke
    ctx.lineWidth = lineWidth
    ctx.stroke()
  }
}

/**
 * Generate evenly sampled 2D points around a rounded rectangle centered at (0,0).
 */
export function buildRoundedRectLoop(w: number, h: number, r: number, segmentsPerCorner = 7) {
  const hw = w / 2
  const hh = h / 2
  const cr = Math.min(r, hw, hh)
  const pts = []

  const corners = [
    { cx: hw - cr, cy: -hh + cr, start: -Math.PI / 2, end: 0 }, // top-right
    { cx: hw - cr, cy: hh - cr, start: 0, end: Math.PI / 2 }, // bottom-right
    { cx: -hw + cr, cy: hh - cr, start: Math.PI / 2, end: Math.PI }, // bottom-left
    { cx: -hw + cr, cy: -hh + cr, start: Math.PI, end: (3 * Math.PI) / 2 }, // top-left
  ]

  for (const c of corners) {
    for (let i = 0; i <= segmentsPerCorner; i++) {
      const a = lerp(c.start, c.end, i / segmentsPerCorner)
      pts.push({
        x: c.cx + Math.cos(a) * cr,
        y: c.cy + Math.sin(a) * cr,
      })
    }
  }
  return pts
}
