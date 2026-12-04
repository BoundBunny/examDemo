import type { createQRData } from './qrData';
import type { SceneState, Viewport, Primitive, PointMapper, Pose, HatchRing, FinderPrimitive, PaletteConfig } from './types';
import {
  clamp,
  lerp,
  smoothstep,
  transformPoint,
  projectPoint,
} from './math3d'
import { QR_CELL } from './qrData'

const UNIT_SQ = [
  { x: -0.5, y: -0.5, z: 0 },
  { x: 0.5, y: -0.5, z: 0 },
  { x: 0.5, y: 0.5, z: 0 },
  { x: -0.5, y: 0.5, z: 0 },
]

function rotateLocal3D(x: number, y: number, rx: number, ry: number, rz: number) {
  let z = 0
  if (rz) {
    const c = Math.cos(rz)
    const s = Math.sin(rz)
    const nx = x * c - y * s
    y = x * s + y * c
    x = nx
  }
  if (rx) {
    const c = Math.cos(rx)
    const s = Math.sin(rx)
    const ny = y * c - z * s
    z = y * s + z * c
    y = ny
  }
  if (ry) {
    const c = Math.cos(ry)
    const s = Math.sin(ry)
    const nx = x * c + z * s
    z = -x * s + z * c
    x = nx
  }
  return { x, y, z }
}

/**
 * High-performance 3D QR renderer (zero per-tile ctx.save/restore, flat projected quad queue).
 */
export function collectQRPrimitives(qrData: ReturnType<typeof createQRData>, state: SceneState, viewport: Viewport, out: Primitive[]) {
  const PALETTE = state.palette
  const { t, time, unitScale, qrPose, phoneStep, stagePose, stageMode } = state

  // Single clean ramp (spring physics already supplies silky ease-in/out!)
  const explodeT = smoothstep(1.02, 1.62, t)
  const stageT = smoothstep(2.04, 2.86, t)
  const hatchFactor = 1 - smoothstep(0.06, 0.72, t)
  const heroWaveAmp = 4.2 * (1 - smoothstep(0.08, 0.75, t))

  const energyBoost =
    t >= 2.0 ? (stageMode === 2 ? 1.5 : stageMode === 1 ? 1.2 : 0.88) : 1 + phoneStep * 0.22

  // 1. Render the 3 QR Finder Patterns
  for (let i = 0; i < qrData.finders.length; i++) {
    const f = qrData.finders[i]
    const waveZ = Math.sin(time * 1.4 + f.phase) * 3.2 * (1 - explodeT)
    const sx = f.scatter.x * unitScale
    const sy = f.scatter.y * unitScale
    const sz = f.scatter.z * unitScale

    const frameAlpha = clamp(1 - stageT * 0.94, 0, 1)
    if (frameAlpha <= 0.015) continue

    const coreAlpha = clamp(1 - smoothstep(1.04, 1.36, t), 0, 1)
    const localScale = lerp(1, f.scatter.scale, explodeT)
    const sOuter = f.outerSize * localScale
    const sMid = sOuter * 0.72
    const sInner = f.innerSize * localScale

    const floatY = Math.sin(time * 1.15 + f.phase) * 9 * unitScale
    const floatX = Math.cos(time * 0.85 + f.phase) * 5 * unitScale
    const frx = f.scatter.rx + Math.sin(time * 0.72 + f.phase) * 0.14
    const fry = f.scatter.ry + Math.cos(time * 0.62 + f.phase) * 0.18
    const frz = f.scatter.rz + Math.sin(time * 0.48 + f.phase) * 0.1

    const mapCorner = (lx: number, ly: number, lz = 0) => {
      if (explodeT <= 0.001) {
        return transformPoint({ x: f.cx + lx, y: f.cy + ly, z: waveZ + lz }, qrPose)
      }
      const rot = rotateLocal3D(lx * unitScale, ly * unitScale, frx, fry, frz)
      const p1 = { x: sx + floatX + rot.x, y: sy + floatY + rot.y, z: sz + rot.z }
      if (explodeT >= 0.999) return p1
      const p0 = transformPoint({ x: f.cx + lx, y: f.cy + ly, z: waveZ + lz }, qrPose)
      return {
        x: lerp(p0.x, p1.x, explodeT),
        y: lerp(p0.y, p1.y, explodeT),
        z: lerp(p0.z, p1.z, explodeT),
      }
    }

    const baseCenter = transformPoint({ x: f.cx, y: f.cy, z: waveZ }, qrPose)
    const depth = lerp(baseCenter.z, sz, explodeT)

    // Precompute projected corners right now (avoids re-running 3D transforms inside draw)
    const outerProj = UNIT_SQ.map((u) => projectPoint(mapCorner(u.x * sOuter, u.y * sOuter, 0), viewport))
    const holeProj = UNIT_SQ.map((u) => projectPoint(mapCorner(u.x * sMid, u.y * sMid, 0), viewport))
    const coreProj =
      coreAlpha > 0.02
        ? UNIT_SQ.map((u) => projectPoint(mapCorner(u.x * sInner, u.y * sInner, 2), viewport))
        : null

    let hatchRings: HatchRing[] | null = null
    if (hatchFactor > 0.04 && explodeT < 0.85) {
      hatchRings = []
      const ringCount = 8
      for (let r = 0; r < ringCount; r++) {
        const frac = r / (ringCount - 1)
        const szR = lerp(sMid, sOuter, frac)
        hatchRings.push({
          alpha: lerp(0.85, 0.42, frac) * hatchFactor * (1 - explodeT),
          lw: lerp(1.3, 0.95, frac),
          pts: UNIT_SQ.map((u) => projectPoint(mapCorner(u.x * szR, u.y * szR, 0), viewport)),
        })
      }
    }

    const frameSolidAlpha = clamp(1 - hatchFactor * 0.82, 0.18, 1) * (explodeT > 0.5 ? 0.82 : 1)

    out.push({
      z: depth - 2,
      kind: 'finder',
      frameAlpha,
      frameSolidAlpha,
      coreAlpha,
      outerProj,
      holeProj,
      coreProj,
      hatchRings,
    })
  }

  // 2. Render QR Data Modules -> Exploding Shards -> Stage Sparks (fast flat struct, zero closures!)
  const tileSize = QR_CELL * 0.94
  const halfTile = tileSize * 0.5
  const cosTimeSpin = time * 0.35 * energyBoost

  for (let i = 0; i < qrData.cells.length; i++) {
    const c = qrData.cells[i]

    // Backdrop pixels hand off smoothly to the crisp Stage LED wall
    const alpha = c.stage.isBackdropPixel
      ? clamp(1 - smoothstep(2.42, 2.82, t), 0, 1)
      : lerp(1, 0.82, stageT)
    if (alpha <= 0.02) continue

    const heroFloat = heroWaveAmp > 0.02 ? Math.sin(time * 1.55 + c.phase + c.gx * 0.25) * heroWaveAmp : 0
    let p0, p1, p2, p3, wz

    if (explodeT <= 0.002) {
      // Pure intact QR (fast path!)
      const w0 = transformPoint({ x: c.lx - halfTile, y: c.ly - halfTile, z: heroFloat }, qrPose)
      const w1 = transformPoint({ x: c.lx + halfTile, y: c.ly - halfTile, z: heroFloat }, qrPose)
      const w2 = transformPoint({ x: c.lx + halfTile, y: c.ly + halfTile, z: heroFloat }, qrPose)
      const w3 = transformPoint({ x: c.lx - halfTile, y: c.ly + halfTile, z: heroFloat }, qrPose)
      p0 = projectPoint(w0, viewport)
      p1 = projectPoint(w1, viewport)
      p2 = projectPoint(w2, viewport)
      p3 = projectPoint(w3, viewport)
      wz = (w0.z + w2.z) * 0.5
    } else {
      // Orbiting 3D shard -> Stage destination
      const orbitA = cosTimeSpin * c.spinSpeed + c.phase
      const bx = (c.explode.x + Math.cos(orbitA) * 18) * unitScale
      const by = (c.explode.y + Math.sin(orbitA * 1.2) * 16) * unitScale
      const bz = (c.explode.z + Math.sin(orbitA * 0.8) * 24) * unitScale

      let wx = bx
      let wy = by
      wz = bz

      if (stageT > 0.002) {
        let cx, cy, cz
        if (c.stage.isBackdropPixel) {
          const ledX = ((c.stage.ledCol - 8.5) / 18) * 310
          const ledZ = 42 + (c.stage.ledRow / 8) * 150
          const wp = transformPoint({ x: ledX, y: -112, z: ledZ }, stagePose)
          cx = wp.x
          cy = wp.y
          cz = wp.z
        } else {
          const sa = c.stage.angle + time * (0.28 * energyBoost) * (c.isRed ? 1 : -0.7)
          const sr = c.stage.radius + Math.sin(time * 1.2 + c.phase) * 18
          const sh = c.stage.height + Math.sin(time * 1.8 + c.phase) * 16
          const wp = transformPoint(
            { x: Math.cos(sa) * sr, y: Math.sin(sa) * sr * 0.65 - 20, z: sh },
            stagePose
          )
          cx = wp.x
          cy = wp.y
          cz = wp.z
        }
        wx = lerp(bx, cx, stageT)
        wy = lerp(by, cy, stageT)
        wz = lerp(bz, cz, stageT)
      }

      const half =
        lerp(tileSize * (qrPose.scale ?? 1), tileSize * c.scaleJitter * 0.88 * unitScale, explodeT) *
        lerp(1, 0.6, stageT) *
        0.5
      const rx = c.explode.rx + time * 0.55 * c.spinSpeed
      const ry = c.explode.ry + time * 0.45 * c.spinSpeed
      const rz = c.explode.rz + time * 0.35 * c.spinSpeed

      // Compute 2 rotated basis vectors (u, v) for the square — only 2 trig transforms instead of 4!
      const u = rotateLocal3D(half, 0, rx, ry, rz)
      const v = rotateLocal3D(0, half, rx, ry, rz)

      if (explodeT < 0.998) {
        const i0 = transformPoint({ x: c.lx - halfTile, y: c.ly - halfTile, z: heroFloat }, qrPose)
        const i1 = transformPoint({ x: c.lx + halfTile, y: c.ly - halfTile, z: heroFloat }, qrPose)
        const i2 = transformPoint({ x: c.lx + halfTile, y: c.ly + halfTile, z: heroFloat }, qrPose)
        const i3 = transformPoint({ x: c.lx - halfTile, y: c.ly + halfTile, z: heroFloat }, qrPose)

        const s0 = { x: wx - u.x - v.x, y: wy - u.y - v.y, z: wz - u.z - v.z }
        const s1 = { x: wx + u.x - v.x, y: wy + u.y - v.y, z: wz + u.z - v.z }
        const s2 = { x: wx + u.x + v.x, y: wy + u.y + v.y, z: wz + u.z + v.z }
        const s3 = { x: wx - u.x + v.x, y: wy - u.y + v.y, z: wz - u.z + v.z }

        p0 = projectPoint(
          { x: lerp(i0.x, s0.x, explodeT), y: lerp(i0.y, s0.y, explodeT), z: lerp(i0.z, s0.z, explodeT) },
          viewport
        )
        p1 = projectPoint(
          { x: lerp(i1.x, s1.x, explodeT), y: lerp(i1.y, s1.y, explodeT), z: lerp(i1.z, s1.z, explodeT) },
          viewport
        )
        p2 = projectPoint(
          { x: lerp(i2.x, s2.x, explodeT), y: lerp(i2.y, s2.y, explodeT), z: lerp(i2.z, s2.z, explodeT) },
          viewport
        )
        p3 = projectPoint(
          { x: lerp(i3.x, s3.x, explodeT), y: lerp(i3.y, s3.y, explodeT), z: lerp(i3.z, s3.z, explodeT) },
          viewport
        )
        wz = lerp((i0.z + i2.z) * 0.5, wz, explodeT)
      } else {
        p0 = projectPoint({ x: wx - u.x - v.x, y: wy - u.y - v.y, z: wz - u.z - v.z }, viewport)
        p1 = projectPoint({ x: wx + u.x - v.x, y: wy + u.y - v.y, z: wz + u.z - v.z }, viewport)
        p2 = projectPoint({ x: wx + u.x + v.x, y: wy + u.y + v.y, z: wz + u.z + v.z }, viewport)
        p3 = projectPoint({ x: wx - u.x + v.x, y: wy - u.y + v.y, z: wz - u.z + v.z }, viewport)
      }
    }

    const depthFade = explodeT > 0.1 ? clamp(1 - -wz / 440, 0.28, 1) : 1

    out.push({
      z: wz,
      kind: 'quad',
      fill: c.isRed ? PALETTE.crimson : PALETTE.lavender,
      alpha: alpha * depthFade,
      x0: p0.x,
      y0: p0.y,
      x1: p1.x,
      y1: p1.y,
      x2: p2.x,
      y2: p2.y,
      x3: p3.x,
      y3: p3.y,
    })
  }
}

export function renderFinderPrimitive(ctx: CanvasRenderingContext2D, item: FinderPrimitive, PALETTE: PaletteConfig) {
  ctx.globalAlpha = item.frameAlpha

  if (item.hatchRings) {
    for (let r = 0; r < item.hatchRings.length; r++) {
      const ring = item.hatchRings[r]
      const pts = ring.pts
      ctx.beginPath()
      ctx.moveTo(pts[0].x, pts[0].y)
      ctx.lineTo(pts[1].x, pts[1].y)
      ctx.lineTo(pts[2].x, pts[2].y)
      ctx.lineTo(pts[3].x, pts[3].y)
      ctx.closePath()
      ctx.strokeStyle = `rgba(104, 114, 184, ${ring.alpha})`
      ctx.lineWidth = ring.lw
      ctx.stroke()
    }
  }

  const o = item.outerProj
  const h = item.holeProj
  ctx.beginPath()
  ctx.moveTo(o[0].x, o[0].y)
  ctx.lineTo(o[1].x, o[1].y)
  ctx.lineTo(o[2].x, o[2].y)
  ctx.lineTo(o[3].x, o[3].y)
  ctx.closePath()
  ctx.moveTo(h[3].x, h[3].y)
  ctx.lineTo(h[2].x, h[2].y)
  ctx.lineTo(h[1].x, h[1].y)
  ctx.lineTo(h[0].x, h[0].y)
  ctx.closePath()
  ctx.fillStyle = `rgba(91, 100, 164, ${item.frameSolidAlpha})`
  ctx.fill('evenodd')

  if (item.coreProj) {
    const cp = item.coreProj
    ctx.globalAlpha = item.frameAlpha * item.coreAlpha
    ctx.beginPath()
    ctx.moveTo(cp[0].x, cp[0].y)
    ctx.lineTo(cp[1].x, cp[1].y)
    ctx.lineTo(cp[2].x, cp[2].y)
    ctx.lineTo(cp[3].x, cp[3].y)
    ctx.closePath()
    ctx.fillStyle = PALETTE.crimson
    ctx.fill()
  }
}
