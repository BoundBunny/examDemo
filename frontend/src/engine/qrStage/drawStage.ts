import type { SceneState, Viewport, Primitive, PointMapper, Pose, HatchRing, FinderPrimitive, PaletteConfig } from './types';
import {
  clamp,
  lerp,
  smoothstep,
  transformPoint,
  transformAndProject,
  buildRoundedRectLoop,
  drawPoly3D,
} from './math3d'

const DECK_TIER_0 = buildRoundedRectLoop(490, 276, 36, 6)
const DECK_TIER_1 = buildRoundedRectLoop(396, 208, 28, 5)
const DECK_TIER_2 = buildRoundedRectLoop(212, 114, 22, 5)

/**
 * 3D Architectural Stage evolving directly from the unfolded Smartphone footprint.
 */
export function collectStagePrimitives(state: SceneState, viewport: Viewport, out: Primitive[]) {
  const PALETTE = state.palette
  const { t, time, stagePose, stageMode } = state

  const stageEnter = smoothstep(2.14, 2.48, t)
  if (stageEnter <= 0.005) return

  // Clean staggered architectural choreography (single smoothstep per sub-element, no double easing!)
  const deckP = smoothstep(2.14, 2.6, t)
  const runwayP = smoothstep(2.28, 2.7, t)
  const trussP = smoothstep(2.34, 2.84, t)
  const screenP = smoothstep(2.44, 2.9, t)
  const lightsP = smoothstep(2.58, 2.99, t)

  const speed = stageMode === 2 ? 1.8 : stageMode === 1 ? 1.3 : 0.78
  const beamIntensity = stageMode === 2 ? 1.28 : stageMode === 1 ? 1.08 : 0.92

  // Seamless scale handoff from Phone's stretched size into exact Stage dimensions
  const sx = lerp(0.86, 1.0, deckP)
  const sy = lerp(1.06, 1.0, deckP)
  const pt = (x: number, y: number, z: number) => ({ x: x * sx, y: y * sy, z })

  // 0. Arena Floor Concentric Arcs
  if (lightsP > 0.02) {
    const floorDepth = transformPoint({ x: 0, y: 120, z: -26 }, stagePose).z
    out.push({
      z: floorDepth - 120,
      kind: 'fn',
      draw: (ctx) => {
        ctx.globalAlpha = lightsP * 0.28
        for (let r = 0; r < 4; r++) {
          const rx = 290 + r * 58
          const ry = 175 + r * 36
          ctx.beginPath()
          const segs = 32
          for (let i = 0; i <= segs; i++) {
            const a = lerp(-0.18 * Math.PI, 1.18 * Math.PI, i / segs)
            const p = transformAndProject(
              { x: Math.cos(a) * rx, y: Math.sin(a) * ry + 20, z: -24 },
              stagePose,
              viewport
            )
            if (i === 0) ctx.moveTo(p.x, p.y)
            else ctx.lineTo(p.x, p.y)
          }
          ctx.strokeStyle = r === 0 ? PALETTE.crimson : PALETTE.lavender
          ctx.lineWidth = r === 0 ? 1.1 : 0.85
          ctx.stroke()
        }
        ctx.globalAlpha = 1
      },
    })
  }

  // 1. Multi-Tiered Hatched Stage Deck
  const tiers = [
    { loop: DECK_TIER_0, zBottom: -24, zTop: 0, slices: 6, fill: '#3B4378', rim: PALETTE.lavender, delay: 0 },
    { loop: DECK_TIER_1, zBottom: 0, zTop: 15, slices: 5, fill: '#464F8B', rim: PALETTE.lavenderLight, delay: 0.14 },
    { loop: DECK_TIER_2, zBottom: 15, zTop: 28, slices: 4, fill: '#535D9D', rim: PALETTE.crimson, delay: 0.28 },
  ]

  for (const tier of tiers) {
    const tp = clamp((deckP - tier.delay) / (1 - tier.delay), 0, 1)
    if (tp <= 0.01) continue

    const curTop = lerp(tier.zBottom, tier.zTop, tp)
    const tierCenterZ = transformPoint(pt(0, 0, curTop), stagePose).z

    out.push({
      z: tierCenterZ - 18 + tier.zTop * 0.5,
      kind: 'fn',
      draw: (ctx) => {
        ctx.globalAlpha = stageEnter

        ctx.beginPath()
        for (let i = 0; i < tier.loop.length; i++) {
          const lp = tier.loop[i]
          const p = transformAndProject(pt(lp.x, lp.y, tier.zBottom), stagePose, viewport)
          if (i === 0) ctx.moveTo(p.x, p.y)
          else ctx.lineTo(p.x, p.y)
        }
        ctx.closePath()
        ctx.fillStyle = 'rgba(42, 48, 88, 0.92)'
        ctx.fill()

        for (let s = 0; s < tier.slices; s++) {
          const frac = s / Math.max(1, tier.slices - 1)
          const z = lerp(tier.zBottom, curTop, frac)
          ctx.beginPath()
          for (let i = 0; i < tier.loop.length; i++) {
            const lp = tier.loop[i]
            const p = transformAndProject(pt(lp.x, lp.y, z), stagePose, viewport)
            if (i === 0) ctx.moveTo(p.x, p.y)
            else ctx.lineTo(p.x, p.y)
          }
          ctx.closePath()
          if (s === tier.slices - 1) {
            ctx.fillStyle = tier.fill
            ctx.fill()
          }
          ctx.strokeStyle =
            s === tier.slices - 1
              ? tier.rim
              : `rgba(116, 127, 198, ${lerp(0.28, 0.72, frac)})`
          ctx.lineWidth = s === tier.slices - 1 ? 1.55 : 0.95
          ctx.stroke()
        }

        ctx.beginPath()
        for (let i = 0; i < tier.loop.length; i += 2) {
          const lp = tier.loop[i]
          const pBot = transformAndProject(pt(lp.x, lp.y, tier.zBottom), stagePose, viewport)
          const pTop = transformAndProject(pt(lp.x, lp.y, curTop), stagePose, viewport)
          ctx.moveTo(pBot.x, pBot.y)
          ctx.lineTo(pTop.x, pTop.y)
        }
        ctx.strokeStyle = 'rgba(130, 140, 212, 0.34)'
        ctx.lineWidth = 0.85
        ctx.stroke()
        ctx.globalAlpha = 1
      },
    })
  }

  // 2. Front Runway Catwalk
  if (runwayP > 0.02) {
    const rwW = 86
    const rwYStart = 96
    const rwYEnd = lerp(110, 238, runwayP)
    const rwZTop = 10
    const rwZBot = -12
    const rwDepth = transformPoint(pt(0, (rwYStart + rwYEnd) * 0.5, rwZTop), stagePose).z

    out.push({
      z: rwDepth + 4,
      kind: 'fn',
      draw: (ctx) => {
        ctx.globalAlpha = runwayP * stageEnter
        for (let s = 0; s < 4; s++) {
          const frac = s / 3
          const z = lerp(rwZBot, rwZTop, frac)
          drawPoly3D(
            ctx,
            [
              pt(-rwW / 2, rwYStart, z),
              pt(rwW / 2, rwYStart, z),
              pt(rwW / 2 - 6, rwYEnd, z),
              pt(-rwW / 2 + 6, rwYEnd, z),
            ],
            stagePose,
            viewport,
            {
              fill: s === 3 ? '#4B5594' : undefined,
              stroke: s === 3 ? PALETTE.lavenderLight : `rgba(104, 114, 184, ${0.32 + frac * 0.4})`,
              lineWidth: s === 3 ? 1.4 : 0.9,
            }
          )
        }

        const slats = 10
        ctx.beginPath()
        for (let i = 1; i < slats; i++) {
          const u = i / slats
          const y = lerp(rwYStart, rwYEnd, u)
          const hw = lerp(rwW / 2 - 4, rwW / 2 - 9, u)
          const p1 = transformAndProject(pt(-hw, y, rwZTop + 0.5), stagePose, viewport)
          const p2 = transformAndProject(pt(hw, y, rwZTop + 0.5), stagePose, viewport)
          ctx.moveTo(p1.x, p1.y)
          ctx.lineTo(p2.x, p2.y)
        }
        ctx.strokeStyle = 'rgba(130, 141, 214, 0.36)'
        ctx.lineWidth = 1
        ctx.stroke()

        for (const side of [-1, 1]) {
          drawPoly3D(
            ctx,
            [pt(side * (rwW / 2 - 2), rwYStart + 4, rwZTop + 1), pt(side * (rwW / 2 - 7), rwYEnd - 2, rwZTop + 1)],
            stagePose,
            viewport,
            { stroke: PALETTE.crimson, lineWidth: 2.2, close: false }
          )
        }

        drawPoly3D(
          ctx,
          [
            pt(0, rwYEnd - 18, rwZTop + 1.5),
            pt(10, rwYEnd - 10, rwZTop + 1.5),
            pt(0, rwYEnd - 2, rwZTop + 1.5),
            pt(-10, rwYEnd - 10, rwZTop + 1.5),
          ],
          stagePose,
          viewport,
          { fill: PALETTE.crimson }
        )
        ctx.globalAlpha = 1
      },
    })
  }

  // 3. Stage Floor Spotlight Pools
  if (lightsP > 0.02) {
    const poolDepth = transformPoint(pt(0, 10, 30), stagePose).z
    out.push({
      z: poolDepth + 6,
      kind: 'fn',
      draw: (ctx) => {
        for (let i = 0; i < 4; i++) {
          const phase = time * speed * 0.9 + i * 1.55
          const px = Math.sin(phase) * 145
          const py = Math.cos(phase * 0.72) * 58 + 18
          const isRed = stageMode === 2 ? i % 2 === 0 : i === 1 || i === 3
          const p = transformAndProject(pt(px, py, 29), stagePose, viewport)
          const radX = (46 + 10 * Math.sin(time * 2 + i)) * p.k
          const radY = radX * 0.44

          const grad = ctx.createRadialGradient(p.x, p.y, 2, p.x, p.y, radX)
          if (isRed) {
            grad.addColorStop(0, `rgba(231, 61, 79, ${0.38 * lightsP * beamIntensity})`)
            grad.addColorStop(1, 'rgba(231, 61, 79, 0)')
          } else {
            grad.addColorStop(0, `rgba(170, 182, 255, ${0.32 * lightsP * beamIntensity})`)
            grad.addColorStop(1, 'rgba(170, 182, 255, 0)')
          }

          ctx.save()
          ctx.translate(p.x, p.y)
          ctx.scale(1, radY / Math.max(1, radX))
          ctx.beginPath()
          ctx.arc(0, 0, radX, 0, Math.PI * 2)
          ctx.fillStyle = grad
          ctx.fill()
          ctx.restore()
        }
      },
    })
  }

  // 4. Giant Panoramic QR-Matrix LED Backdrop Screen
  if (screenP > 0.02) {
    const screenW = 324
    const screenBot = 20
    const screenTop = lerp(screenBot + 6, 212, screenP)
    const screenY = -114
    const screenDepth = transformPoint(pt(0, screenY, (screenBot + screenTop) * 0.5), stagePose).z

    out.push({
      z: screenDepth - 6,
      kind: 'fn',
      draw: (ctx) => {
        ctx.globalAlpha = screenP

        for (let b = 0; b < 3; b++) {
          const pad = b * 6
          drawPoly3D(
            ctx,
            [
              pt(-screenW / 2 - pad, screenY, screenBot - pad * 0.5),
              pt(screenW / 2 + pad, screenY, screenBot - pad * 0.5),
              pt(screenW / 2 + pad, screenY, screenTop + pad * 0.5),
              pt(-screenW / 2 - pad, screenY, screenTop + pad * 0.5),
            ],
            stagePose,
            viewport,
            {
              fill: b === 0 ? 'rgba(38, 44, 82, 0.92)' : undefined,
              stroke: b === 0 ? PALETTE.lavenderLight : `rgba(104, 114, 184, ${0.55 - b * 0.16})`,
              lineWidth: b === 0 ? 1.5 : 0.95,
            }
          )
        }

        const cols = 16
        const rows = 8
        const padX = 14
        const padZ = 14
        const cellW = (screenW - padX * 2) / cols
        const cellH = (screenTop - screenBot - padZ * 2) / rows

        if (cellH > 2.5) {
          for (let c = 0; c < cols; c++) {
            const normC = (c - (cols - 1) / 2) / (cols / 2)
            const wave1 = Math.sin(time * speed * 3.1 - Math.abs(normC) * 4.2)
            const wave2 = Math.cos(time * speed * 2.1 + c * 0.7)
            const barHeight =
              stageMode === 2
                ? 3.6 + (0.5 + 0.5 * wave1) * 4.2
                : stageMode === 1
                  ? 2.4 + (0.5 + 0.5 * wave1) * 4.8 + wave2 * 0.8
                  : 1.8 + (0.5 + 0.5 * wave1) * 3.4

            for (let r = 0; r < rows; r++) {
              const isCornerBadge = (c <= 1 || c >= cols - 2) && r >= rows - 2
              if (r >= barHeight && !isCornerBadge) continue

              const isPeak = r >= Math.floor(barHeight) - 1 || isCornerBadge
              const isCenterGlow = Math.abs(normC) < 0.28 && r >= 2 && r <= 5
              let fill = PALETTE.lavender
              if (isPeak) {
                fill = stageMode === 2 || (c + r) % 2 === 0 ? PALETTE.crimson : PALETTE.lavenderBright
              } else if (isCenterGlow && stageMode >= 1) {
                fill = PALETTE.lavenderLight
              }

              const inset = 2.2
              const xL = -screenW / 2 + padX + c * cellW + inset
              const xR = xL + cellW - inset * 2
              const zB = screenBot + padZ + r * cellH + inset
              const zT = zB + cellH - inset * 2

              drawPoly3D(
                ctx,
                [
                  pt(xL, screenY + 1, zB),
                  pt(xR, screenY + 1, zB),
                  pt(xR, screenY + 1, zT),
                  pt(xL, screenY + 1, zT),
                ],
                stagePose,
                viewport,
                { fill }
              )
            }
          }
        }

        const emblemZ = lerp(screenBot, screenTop, 0.56)
        drawPoly3D(
          ctx,
          [
            pt(-28, screenY + 2, emblemZ - 14),
            pt(-14, screenY + 2, emblemZ + 22),
            pt(0, screenY + 2, emblemZ - 4),
            pt(14, screenY + 2, emblemZ + 22),
            pt(28, screenY + 2, emblemZ - 14),
          ],
          stagePose,
          viewport,
          { stroke: 'rgba(242, 244, 252, 0.78)', lineWidth: 2.5, close: false }
        )
        ctx.globalAlpha = 1
      },
    })
  }

  // 5. Architectural 3D Truss Towers + Overhead Lighting Rig
  if (trussP > 0.02) {
    const trussH = lerp(12, 248, trussP)
    const pillars = [
      { x: -206, y: -102, w: 18 },
      { x: 206, y: -102, w: 18 },
      { x: -188, y: 78, w: 14 },
      { x: 188, y: 78, w: 14 },
    ]

    for (const pil of pillars) {
      const pDepth = transformPoint(pt(pil.x, pil.y, trussH * 0.5), stagePose).z
      out.push({
        z: pDepth,
        kind: 'fn',
        draw: (ctx) => {
          ctx.globalAlpha = trussP
          drawTrussTower(ctx, pt, stagePose, viewport, pil.x, pil.y, 0, trussH, pil.w)
          ctx.globalAlpha = 1
        },
      })
    }

    const rigZ = trussH
    const rigDepth = transformPoint(pt(0, -10, rigZ), stagePose).z
    out.push({
      z: rigDepth + 8,
      kind: 'fn',
      draw: (ctx) => {
        ctx.globalAlpha = trussP
        drawHorizontalTruss(ctx, pt, stagePose, viewport, -214, -102, 214, -102, rigZ, 16)
        drawHorizontalTruss(ctx, pt, stagePose, viewport, -196, 78, 196, 78, rigZ - 10, 14)
        drawHorizontalTruss(ctx, pt, stagePose, viewport, -206, -102, -188, 78, rigZ - 5, 10)
        drawHorizontalTruss(ctx, pt, stagePose, viewport, 206, -102, 188, 78, rigZ - 5, 10)

        for (const [nx, ny, nz] of [
          [-196, 78, rigZ - 4],
          [196, 78, rigZ - 4],
          [-214, -102, rigZ + 6],
          [214, -102, rigZ + 6],
        ]) {
          const p = transformAndProject(pt(nx, ny, nz), stagePose, viewport)
          ctx.save()
          ctx.translate(p.x, p.y)
          ctx.rotate(Math.PI / 4)
          ctx.fillStyle = PALETTE.crimson
          ctx.fillRect(-4, -4, 8, 8)
          ctx.restore()
        }
        ctx.globalAlpha = 1
      },
    })

    // Suspended Wing Speaker Pods
    if (lightsP > 0.02) {
      for (const side of [-1, 1]) {
        const px = side * 234
        const py = -14
        const pz = 135 + Math.sin(time * 1.6 + side) * 6
        const podDepth = transformPoint(pt(px, py, pz), stagePose).z
        out.push({
          z: podDepth + 4,
          kind: 'fn',
          draw: (ctx) => {
            ctx.globalAlpha = lightsP * 0.92
            for (let k = 0; k < 5; k++) {
              const sz = pz - k * 14
              const w = 22 - k * 1.2
              drawPoly3D(
                ctx,
                [pt(px - w, py - 10, sz), pt(px + w, py - 10, sz), pt(px + w, py + 10, sz), pt(px - w, py + 10, sz)],
                stagePose,
                viewport,
                {
                  fill: k === 0 ? PALETTE.crimson : 'rgba(91, 100, 164, 0.7)',
                  stroke: PALETTE.lavenderBright,
                  lineWidth: 1,
                }
              )
            }
            ctx.globalAlpha = 1
          },
        })
      }
    }
  }

  // 6. Center-Stage Levitating Holographic Core & Rotating Rings
  if (lightsP > 0.02) {
    const coreZ = 68 + Math.sin(time * 2.1) * 8
    const coreDepth = transformPoint(pt(0, 6, coreZ), stagePose).z
    out.push({
      z: coreDepth + 14,
      kind: 'fn',
      draw: (ctx) => {
        ctx.globalAlpha = lightsP
        for (let ring = 0; ring < 3; ring++) {
          const rad = 52 + ring * 20
          const rz = 32 + ring * 5
          const spin = time * (ring % 2 === 0 ? 0.55 : -0.42) * speed
          const segs = 28
          ctx.beginPath()
          for (let i = 0; i <= segs; i++) {
            const a = (i / segs) * Math.PI * 2 + spin
            const p = transformAndProject(
              pt(Math.cos(a) * rad, Math.sin(a) * rad * 0.62 + 6, rz),
              stagePose,
              viewport
            )
            if (i === 0) ctx.moveTo(p.x, p.y)
            else ctx.lineTo(p.x, p.y)
          }
          ctx.strokeStyle =
            ring === 0 ? 'rgba(231, 61, 79, 0.82)' : `rgba(149, 159, 222, ${0.58 - ring * 0.14})`
          ctx.lineWidth = ring === 0 ? 1.7 : 1.05
          ctx.stroke()
        }

        const spinA = time * 1.15 * speed
        const R = 24
        const H = 38
        const top = pt(0, 6, coreZ + H)
        const bot = pt(0, 6, coreZ - H * 0.72)
        const mid = []
        for (let i = 0; i < 4; i++) {
          const a = spinA + (i * Math.PI) / 2
          mid.push(pt(Math.cos(a) * R, 6 + Math.sin(a) * R, coreZ))
        }

        for (let i = 0; i < 4; i++) {
          const next = mid[(i + 1) % 4]
          drawPoly3D(ctx, [top, mid[i], next], stagePose, viewport, {
            fill: i % 2 === 0 ? 'rgba(231, 61, 79, 0.78)' : 'rgba(118, 128, 196, 0.68)',
            stroke: PALETTE.white,
            lineWidth: 1.1,
          })
          drawPoly3D(ctx, [bot, mid[i], next], stagePose, viewport, {
            fill: i % 2 === 0 ? 'rgba(91, 100, 164, 0.65)' : 'rgba(62, 70, 122, 0.72)',
            stroke: PALETTE.lavenderBright,
            lineWidth: 0.9,
          })
        }
        ctx.globalAlpha = 1
      },
    })
  }

  // 7. Volumetric Sweeping Stage Spotlights
  if (lightsP > 0.02) {
    const beamSources = [
      { x: -145, y: 76, z: 234, isRed: false, phase: 0.0 },
      { x: -58, y: 76, z: 234, isRed: true, phase: 1.1 },
      { x: 58, y: 76, z: 234, isRed: true, phase: 2.3 },
      { x: 145, y: 76, z: 234, isRed: false, phase: 3.4 },
      { x: -115, y: -98, z: 244, isRed: true, phase: 4.5 },
      { x: 115, y: -98, z: 244, isRed: false, phase: 5.4 },
    ]

    out.push({
      z: 360,
      kind: 'fn',
      draw: (ctx) => {
        ctx.save()
        ctx.globalCompositeOperation = 'lighter'

        for (let i = 0; i < beamSources.length; i++) {
          const b = beamSources[i]
          const sweep = Math.sin(time * speed * 0.95 + b.phase)
          const targetX = b.x * 0.35 + sweep * 135
          const targetY =
            b.y > 0 ? -15 + Math.cos(time * speed * 0.7 + b.phase) * 45 : 55 + sweep * 35

          const pSrc = transformAndProject(pt(b.x, b.y, b.z), stagePose, viewport)
          const pDst = transformAndProject(pt(targetX, targetY, 16), stagePose, viewport)

          const dx = pDst.x - pSrc.x
          const dy = pDst.y - pSrc.y
          const len = Math.hypot(dx, dy) || 1
          const nx = -dy / len
          const ny = dx / len
          const spread = (42 + (stageMode === 2 ? 16 : 0)) * pDst.k

          const grad = ctx.createLinearGradient(pSrc.x, pSrc.y, pDst.x, pDst.y)
          const redBeam = stageMode === 2 ? i % 2 === 0 : b.isRed
          const alphaPeak = (redBeam ? 0.24 : 0.2) * lightsP * beamIntensity

          if (redBeam) {
            grad.addColorStop(0, `rgba(255, 92, 112, ${alphaPeak * 1.45})`)
            grad.addColorStop(0.55, `rgba(231, 61, 79, ${alphaPeak * 0.65})`)
            grad.addColorStop(1, 'rgba(231, 61, 79, 0)')
          } else {
            grad.addColorStop(0, `rgba(195, 205, 255, ${alphaPeak * 1.35})`)
            grad.addColorStop(0.55, `rgba(130, 145, 235, ${alphaPeak * 0.55})`)
            grad.addColorStop(1, 'rgba(110, 125, 215, 0)')
          }

          ctx.beginPath()
          ctx.moveTo(pSrc.x - nx * 3.5, pSrc.y - ny * 3.5)
          ctx.lineTo(pSrc.x + nx * 3.5, pSrc.y + ny * 3.5)
          ctx.lineTo(pDst.x + nx * spread, pDst.y + ny * spread)
          ctx.lineTo(pDst.x - nx * spread, pDst.y - ny * spread)
          ctx.closePath()
          ctx.fillStyle = grad
          ctx.fill()

          ctx.beginPath()
          ctx.arc(pSrc.x, pSrc.y, 3.2, 0, Math.PI * 2)
          ctx.fillStyle = redBeam ? PALETTE.crimsonBright : PALETTE.white
          ctx.fill()
        }

        ctx.restore()
      },
    })
  }
}

function drawTrussTower(ctx: CanvasRenderingContext2D, pt: PointMapper, pose: Pose, viewport: Viewport, cx: number, cy: number, z0: number, z1: number, size: number) {
  const h = size / 2
  const corners = [
    [-h, -h],
    [h, -h],
    [h, h],
    [-h, h],
  ]

  ctx.beginPath()
  for (const [dx, dy] of corners) {
    const pBot = transformAndProject(pt(cx + dx, cy + dy, z0), pose, viewport)
    const pTop = transformAndProject(pt(cx + dx, cy + dy, z1), pose, viewport)
    ctx.moveTo(pBot.x, pBot.y)
    ctx.lineTo(pTop.x, pTop.y)
  }
  ctx.strokeStyle = 'rgba(130, 141, 214, 0.82)'
  ctx.lineWidth = 1.25
  ctx.stroke()

  const rungs = 10
  ctx.beginPath()
  for (let i = 0; i < rungs; i++) {
    const za = lerp(z0, z1, i / rungs)
    const zb = lerp(z0, z1, (i + 1) / rungs)
    const a1 = transformAndProject(pt(cx - h, cy + h, za), pose, viewport)
    const b1 = transformAndProject(pt(cx + h, cy + h, zb), pose, viewport)
    const a2 = transformAndProject(pt(cx + h, cy - h, za), pose, viewport)
    const b2 = transformAndProject(pt(cx + h, cy + h, zb), pose, viewport)
    ctx.moveTo(a1.x, a1.y)
    ctx.lineTo(b1.x, b1.y)
    ctx.moveTo(a2.x, a2.y)
    ctx.lineTo(b2.x, b2.y)
    const rR = transformAndProject(pt(cx + h, cy + h, za), pose, viewport)
    ctx.moveTo(a1.x, a1.y)
    ctx.lineTo(rR.x, rR.y)
  }
  ctx.strokeStyle = 'rgba(104, 114, 184, 0.56)'
  ctx.lineWidth = 0.85
  ctx.stroke()
}

function drawHorizontalTruss(ctx: CanvasRenderingContext2D, pt: PointMapper, pose: Pose, viewport: Viewport, x1: number, y1: number, x2: number, y2: number, z: number, depth: number) {
  const zTop = z + depth * 0.5
  const zBot = z - depth * 0.5

  ctx.beginPath()
  for (const zz of [zBot, zTop]) {
    const p1 = transformAndProject(pt(x1, y1, zz), pose, viewport)
    const p2 = transformAndProject(pt(x2, y2, zz), pose, viewport)
    ctx.moveTo(p1.x, p1.y)
    ctx.lineTo(p2.x, p2.y)
  }
  ctx.strokeStyle = 'rgba(142, 152, 224, 0.88)'
  ctx.lineWidth = 1.35
  ctx.stroke()

  const segs = 14
  ctx.beginPath()
  for (let i = 0; i < segs; i++) {
    const u0 = i / segs
    const u1 = (i + 1) / segs
    const pA = transformAndProject(
      pt(lerp(x1, x2, u0), lerp(y1, y2, u0), i % 2 === 0 ? zBot : zTop),
      pose,
      viewport
    )
    const pB = transformAndProject(
      pt(lerp(x1, x2, u1), lerp(y1, y2, u1), i % 2 === 0 ? zTop : zBot),
      pose,
      viewport
    )
    ctx.moveTo(pA.x, pA.y)
    ctx.lineTo(pB.x, pB.y)
  }
  ctx.strokeStyle = 'rgba(108, 118, 188, 0.62)'
  ctx.lineWidth = 0.9
  ctx.stroke()
}
