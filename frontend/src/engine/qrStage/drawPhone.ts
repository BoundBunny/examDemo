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

const PHONE_W = 196
const PHONE_H = 390
const PHONE_R = 28
const PHONE_DEPTH = 26

const BASE_LOOP = buildRoundedRectLoop(PHONE_W, PHONE_H, PHONE_R, 6)
const INNER_SCREEN_LOOP = buildRoundedRectLoop(PHONE_W - 18, PHONE_H - 18, PHONE_R - 8, 5)

/**
 * 3D parallel-line hatched Smartphone with seamless morph into Stage deck.
 */
export function collectPhonePrimitives(state: SceneState, viewport: Viewport, out: Primitive[]) {
  const PALETTE = state.palette
  const { t, time, phonePose, phoneStep } = state

  // Smooth single-curve reveal & handoff (spring supplies the macro ease!)
  const appear = smoothstep(0.36, 0.94, t)
  const dissolveIntoStage = smoothstep(2.26, 2.58, t)
  const masterAlpha = appear * (1 - dissolveIntoStage)

  if (masterAlpha <= 0.01) return

  const uiReveal = smoothstep(1.36, 1.9, t) * (1 - smoothstep(2.04, 2.38, t))
  // Stretch phone silhouette right into exact Stage Tier 0 footprint (490 x 276)
  const unfoldMorph = smoothstep(2.0, 2.58, t)
  const scaleX = lerp(1, 490 / PHONE_W, unfoldMorph)
  const scaleY = lerp(1, 276 / PHONE_H, unfoldMorph)

  const mapPt = (x: number, y: number, z: number) => ({ x: x * scaleX, y: y * scaleY, z })
  const centerWorld = transformPoint({ x: 0, y: 0, z: 0 }, phonePose)

  // 1. 3D Extruded Hatched Slices (batched back-to-front in a single custom primitive for speed)
  out.push({
    z: centerWorld.z - 6,
    kind: 'fn',
    draw: (ctx) => {
      const slices = 8
      for (let s = 0; s < slices; s++) {
        const frac = s / (slices - 1)
        const zPos = lerp(-PHONE_DEPTH, 0, frac)
        const sliceReveal = clamp(appear * 1.35 - (1 - frac) * 0.28, 0, 1)
        if (sliceReveal <= 0.01) continue

        const strokeAlpha = lerp(0.28, 0.92, frac) * masterAlpha * sliceReveal

        ctx.beginPath()
        for (let i = 0; i < BASE_LOOP.length; i++) {
          const p = transformAndProject(mapPt(BASE_LOOP[i].x, BASE_LOOP[i].y, zPos), phonePose, viewport)
          if (i === 0) ctx.moveTo(p.x, p.y)
          else ctx.lineTo(p.x, p.y)
        }
        ctx.closePath()

        if (s === 1) {
          ctx.fillStyle = `rgba(45, 52, 96, ${0.8 * masterAlpha})`
          ctx.fill()
        }

        ctx.strokeStyle =
          frac > 0.85
            ? `rgba(116, 127, 198, ${strokeAlpha})`
            : `rgba(92, 102, 168, ${strokeAlpha})`
        ctx.lineWidth = frac > 0.85 ? 1.55 : 1.0
        ctx.stroke()
      }

      // Connecting side bevel rib ticks (single batched path!)
      ctx.beginPath()
      for (let i = 0; i < BASE_LOOP.length; i += 2) {
        const pt = BASE_LOOP[i]
        const pFront = transformAndProject(mapPt(pt.x, pt.y, 0), phonePose, viewport)
        const pBack = transformAndProject(mapPt(pt.x, pt.y, -PHONE_DEPTH), phonePose, viewport)
        ctx.moveTo(pFront.x, pFront.y)
        ctx.lineTo(pBack.x, pBack.y)
      }
      ctx.strokeStyle = `rgba(104, 114, 184, ${0.42 * masterAlpha})`
      ctx.lineWidth = 0.9
      ctx.stroke()
    },
  })

  // 2. Front Face: Top Hatched Notch + Lavender App UI
  out.push({
    z: centerWorld.z + 2,
    kind: 'fn',
    draw: (ctx) => {
      const notchW = 78
      const notchH = 16
      const topY = -PHONE_H / 2 + 8

      if (uiReveal > 0.02) {
        ctx.globalAlpha = uiReveal * masterAlpha

        ctx.beginPath()
        for (let i = 0; i < INNER_SCREEN_LOOP.length; i++) {
          const p = transformAndProject(
            mapPt(INNER_SCREEN_LOOP[i].x, INNER_SCREEN_LOOP[i].y, 0.5),
            phonePose,
            viewport
          )
          if (i === 0) ctx.moveTo(p.x, p.y)
          else ctx.lineTo(p.x, p.y)
        }
        ctx.closePath()
        ctx.fillStyle = PALETTE.lavender
        ctx.fill()

        const notchPoly = [
          mapPt(-notchW / 2 - 4, topY - 1, 1.0),
          mapPt(notchW / 2 + 4, topY - 1, 1.0),
          mapPt(notchW / 2 - 6, topY + notchH + 1, 1.0),
          mapPt(-notchW / 2 + 6, topY + notchH + 1, 1.0),
        ]
        drawPoly3D(ctx, notchPoly, phonePose, viewport, { fill: PALETTE.bg })

        drawPhoneAppUI(ctx, phonePose, viewport, mapPt, phoneStep, time, PALETTE)
        ctx.globalAlpha = 1
      }

      // Parallel vertical stripes in top speaker notch
      const hatchCount = 15
      ctx.beginPath()
      for (let i = 0; i <= hatchCount; i++) {
        const u = i / hatchCount
        const x = lerp(-notchW / 2 + 4, notchW / 2 - 4, u)
        const edgeCurve = Math.sin(u * Math.PI)
        const yBottom = topY + notchH * (0.45 + 0.55 * edgeCurve)
        const p1 = transformAndProject(mapPt(x, topY - 2, 1.5), phonePose, viewport)
        const p2 = transformAndProject(mapPt(x, yBottom, 1.5), phonePose, viewport)
        ctx.moveTo(p1.x, p1.y)
        ctx.lineTo(p2.x, p2.y)
      }
      ctx.strokeStyle = `rgba(116, 127, 198, ${0.72 * masterAlpha})`
      ctx.lineWidth = 1.15
      ctx.stroke()

      // Inner bezel hairline
      ctx.beginPath()
      for (let i = 0; i < INNER_SCREEN_LOOP.length; i++) {
        const p = transformAndProject(
          mapPt(INNER_SCREEN_LOOP[i].x, INNER_SCREEN_LOOP[i].y, 0.8),
          phonePose,
          viewport
        )
        if (i === 0) ctx.moveTo(p.x, p.y)
        else ctx.lineTo(p.x, p.y)
      }
      ctx.closePath()
      ctx.strokeStyle = `rgba(116, 127, 198, ${0.35 * masterAlpha})`
      ctx.lineWidth = 0.9
      ctx.stroke()
    },
  })
}

function drawPhoneAppUI(ctx: CanvasRenderingContext2D, phonePose: Pose, viewport: Viewport, mapPt: PointMapper, phoneStep: number, time: number, PALETTE: PaletteConfig) {
  const ink = '#333A6A'
  const inkSoft = 'rgba(51, 58, 106, 0.72)'
  const pulse = 0.5 + 0.5 * Math.sin(time * 2.6)

  const eye = []
  for (let i = 0; i <= 40; i++) {
    const angle = i / 40 * Math.PI * 2;
    eye.push(mapPt(Math.cos(angle) * 29, -98 + Math.sin(angle) * 15, 1.5));
  }
  drawPoly3D(ctx, eye, phonePose, viewport, { stroke: ink, lineWidth: 2.5 });
  const pupil = [];
  for (let i = 0; i <= 24; i++) { const a = i / 24 * Math.PI * 2; pupil.push(mapPt(Math.cos(a) * 7, -98 + Math.sin(a) * 7, 2)); }
  drawPoly3D(ctx, pupil, phonePose, viewport, { fill: ink });

  const barW = phoneStep === 0 ? 52 : phoneStep === 1 ? 68 : 82
  drawPoly3D(
    ctx,
    [
      mapPt(-barW / 2, -46, 1.5),
      mapPt(barW / 2, -46, 1.5),
      mapPt(barW / 2, -37, 1.5),
      mapPt(-barW / 2, -37, 1.5),
    ],
    phonePose,
    viewport,
    { fill: ink }
  )

  if (phoneStep === 2) {
    drawPoly3D(
      ctx,
      [mapPt(-52, 62, 1.5), mapPt(-52, 6, 1.5), mapPt(52, 6, 1.5), mapPt(52, 62, 1.5)],
      phonePose,
      viewport,
      { stroke: ink, lineWidth: 2.1, close: false }
    )
    for (let b = -3; b <= 3; b++) {
      const h = 14 + Math.abs(Math.sin(time * 3.5 + b * 0.9)) * 28
      const x = b * 12
      drawPoly3D(
        ctx,
        [mapPt(x, 56, 1.5), mapPt(x, 56 - h, 1.5)],
        phonePose,
        viewport,
        { stroke: b === 0 ? PALETTE.crimson : ink, lineWidth: 3.3, close: false }
      )
    }
  } else {
    const lineYs = [12, 34, 56]
    const widths = phoneStep === 0 ? [108, 108, 108] : [116, 92, 104]
    for (let idx = 0; idx < lineYs.length; idx++) {
      const w = widths[idx]
      drawPoly3D(
        ctx,
        [mapPt(-w / 2, lineYs[idx], 1.5), mapPt(w / 2, lineYs[idx], 1.5)],
        phonePose,
        viewport,
        { stroke: inkSoft, lineWidth: 2.0, close: false }
      )
    }

    if (phoneStep === 1) {
      const dot = transformAndProject(mapPt(-44, -41.5, 2), phonePose, viewport)
      ctx.beginPath()
      ctx.arc(dot.x, dot.y, 4.2 + pulse * 1.4, 0, Math.PI * 2)
      ctx.fillStyle = PALETTE.crimson
      ctx.fill()
    }
  }

  // Hatched rounded pill button
  const btnY = 114
  const btnW = 68
  const btnH = 26
  const pillLines = 18
  ctx.beginPath()
  for (let i = 0; i <= pillLines; i++) {
    const u = i / pillLines
    const x = lerp(-btnW / 2, btnW / 2, u)
    const cap = Math.sqrt(Math.max(0, 1 - Math.pow((u - 0.5) * 2, 4)))
    const halfH = (btnH / 2) * (0.35 + 0.65 * cap)
    const p1 = transformAndProject(mapPt(x, btnY - halfH, 1.8), phonePose, viewport)
    const p2 = transformAndProject(mapPt(x, btnY + halfH, 1.8), phonePose, viewport)
    ctx.moveTo(p1.x, p1.y)
    ctx.lineTo(p2.x, p2.y)
  }
  ctx.strokeStyle = ink
  ctx.lineWidth = 1.4
  ctx.stroke()
}
