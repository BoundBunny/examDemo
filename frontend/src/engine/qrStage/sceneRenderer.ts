import type { PaletteConfig, Primitive, SceneState } from './types';
import { PALETTE, clamp, lerp, smoothstep } from './math3d'
import { createQRData } from './qrData'
import { collectQRPrimitives, renderFinderPrimitive } from './drawQR'
import { collectPhonePrimitives } from './drawPhone'
import { collectStagePrimitives } from './drawStage'

export class SceneRenderer {
  canvas: HTMLCanvasElement;
  ctx: CanvasRenderingContext2D;
  qrData: ReturnType<typeof createQRData>;
  palette: PaletteConfig;
  width: number; height: number; dpr: number;
  bgGrad: CanvasGradient | null;
  time: number; lastTs: number; rafId: number | null;
  progress: number; velocity: number; targetProgress: number; lastReportedScene: number;
  phoneStep: number; stageMode: number;
  mouseTarget: { x: number; y: number }; mouse: { x: number; y: number };
  primitives: Primitive[];
  onRailProgress: ((progress: number) => void) | null;
  onActiveSceneChange: ((scene: number) => void) | null;
  burstLife = 0;

  constructor(canvas: HTMLCanvasElement, palette: Partial<PaletteConfig> = {}) {
    this.palette = { ...PALETTE, ...palette };
    this.canvas = canvas
    const context = canvas.getContext('2d', { alpha: false });
    if (!context) throw new Error('Canvas 2D is unavailable');
    this.ctx = context
    this.qrData = createQRData()

    this.width = 1280
    this.height = 720
    this.dpr = Math.min(window.devicePixelRatio || 1, 2)
    this.bgGrad = null

    this.time = 0
    this.lastTs = 0
    this.rafId = null

    // Critically-damped spring state for silky, interruption-safe transitions
    this.progress = 0
    this.velocity = 0
    this.targetProgress = 0
    this.lastReportedScene = 0

    this.phoneStep = 0
    this.stageMode = 0

    // Smooth mouse parallax
    this.mouseTarget = { x: 0, y: 0 }
    this.mouse = { x: 0, y: 0 }

    // Reusable primitive queue (zero array churn)
    this.primitives = []

    // Lightweight callbacks (avoid triggering Vue reactivity at 60fps!)
    this.onRailProgress = null // direct DOM transform update
    this.onActiveSceneChange = null // fires only when discrete scene changes

    this.resize()
  }

  resize() {
    const rect = this.canvas.getBoundingClientRect()
    this.width = Math.max(1, rect.width || 320)
    this.height = Math.max(1, rect.height || 240)
    this.dpr = Math.min(window.devicePixelRatio || 1, 2)
    this.canvas.width = Math.round(this.width * this.dpr)
    this.canvas.height = Math.round(this.height * this.dpr)

    // Pre-cache static background gradient (avoids creating CanvasGradient every frame)
    const grad = this.ctx.createRadialGradient(
      this.width * 0.5,
      this.height * 0.46,
      40,
      this.width * 0.5,
      this.height * 0.5,
      Math.max(this.width, this.height) * 0.78
    )
    grad.addColorStop(0, this.palette.bgCenter)
    grad.addColorStop(0.6, this.palette.bg)
    grad.addColorStop(1, this.palette.bgEdge)
    this.bgGrad = grad
  }

  setTargetProgress(v: number) {
    this.targetProgress = clamp(v, 0, 3)
  }

  setProgress(value: number, immediate = false) {
    this.setTargetProgress(value);
    if (immediate) { this.progress = this.targetProgress; this.velocity = 0; }
  }

  triggerBurst() { this.burstLife = 1.2; }

  setPointer(nx: number, ny: number) {
    this.mouseTarget.x = clamp(nx, -1, 1)
    this.mouseTarget.y = clamp(ny, -1, 1)
  }

  setPhoneStep(step: number) {
    this.phoneStep = step
  }

  setStageMode(mode: number) {
    this.stageMode = mode
  }

  start() {
    if (this.rafId) return
    this.lastTs = performance.now()
    const tick = (ts: number) => {
      const dt = Math.min(0.033, Math.max(0.001, (ts - this.lastTs) / 1000))
      this.lastTs = ts
      this.update(dt)
      this.render()
      this.rafId = requestAnimationFrame(tick)
    }
    this.rafId = requestAnimationFrame(tick)
  }

  stop() {
    if (this.rafId) {
      cancelAnimationFrame(this.rafId)
      this.rafId = null
    }
  }

  update(dt: number) {
    this.burstLife = Math.max(0, this.burstLife - dt);
    this.time += dt

    // Critically damped 2nd-order spring (stiffness = 32, damping = 2*sqrt(32) ≈ 11.31)
    // Produces natural ease-in/ease-out with zero jerk, zero overshoot, and smooth reversals!
    const stiffness = 32
    const damping = 11.4
    const disp = this.targetProgress - this.progress
    const accel = stiffness * disp - damping * this.velocity
    this.velocity += accel * dt
    this.progress += this.velocity * dt

    if (Math.abs(disp) < 0.0005 && Math.abs(this.velocity) < 0.0005) {
      this.progress = this.targetProgress
      this.velocity = 0
    } else {
      this.progress = clamp(this.progress, 0, 3)
    }

    // Smooth pointer parallax
    const pFactor = 1 - Math.exp(-7.5 * dt)
    this.mouse.x += (this.mouseTarget.x - this.mouse.x) * pFactor
    this.mouse.y += (this.mouseTarget.y - this.mouse.y) * pFactor

    // Direct GPU DOM update for vertical rail slider (0 Vue reactivity overhead)
    if (this.onRailProgress) {
      this.onRailProgress(this.progress)
    }

    // Only notify Vue when active scene index actually switches
    const nearest = Math.round(this.progress)
    if (nearest !== this.lastReportedScene && Math.abs(this.progress - nearest) < 0.42) {
      this.lastReportedScene = nearest
      if (this.onActiveSceneChange) {
        this.onActiveSceneChange(nearest)
      }
    }
  }

  computeState(): SceneState {
    const t = this.progress
    const baseScale = Math.min(this.width / 1180, this.height / 720)
    const unitScale = clamp(baseScale, 0.12, 1.34)

    const viewport = {
      cx: this.width * 0.5,
      cy: this.height * 0.5,
      focal: 1080 * unitScale,
    }

    const mx = this.mouse.x
    const my = this.mouse.y
    const breatheY = Math.sin(this.time * 1.25) * 4 * unitScale

    // Linear segment mapping — the spring physics already provides silky ease-in/out,
    // eliminating double/triple-easing sluggishness!
    const p01 = clamp(t, 0, 1)
    const p12 = clamp(t - 1, 0, 1)
    const p23 = clamp(t - 2, 0, 1)

    // --- 1. Smartphone Pose (Scene 1 Left -> Scene 2 Right -> Scene 3 Unfolds Flat) ---
    const leftX = 0
    const rightX = 0
    const stageX = 0

    const phoneTx = t <= 2 ? lerp(leftX, rightX, p12) : lerp(rightX, stageX, p23)
    const phoneTy =
      (t <= 2 ? 14 * unitScale : lerp(14 * unitScale, 82 * unitScale, p23)) +
      breatheY * lerp(1, 0.45, p23)

    const swingTz = -Math.sin(p12 * Math.PI) * 84 * unitScale
    const phoneTz = t <= 2 ? swingTz : lerp(0, -30 * unitScale, p23)

    const phoneRx = (t <= 2 ? 0.11 : lerp(0.11, 1.03, p23)) + my * lerp(0.08, 0.055, p23)
    const phoneRy =
      (t <= 2 ? lerp(0.47, -0.47, p12) : lerp(-0.47, -0.32, p23)) + mx * 0.12
    const phoneRoll = t <= 2 ? lerp(-0.21, 0.21, p12) : lerp(0.21, 0.0, p23)

    const phonePose = {
      tx: phoneTx,
      ty: phoneTy,
      tz: phoneTz,
      rx: phoneRx,
      ry: phoneRy,
      rz: 0,
      roll: phoneRoll,
      scale: lerp(0.96, 0.94, p23) * unitScale,
    }

    // --- 2. QR Pose (Scene 0 Isometric Floor -> Scene 1 Floating In Front of Phone) ---
    const qrHeroPose = {
      tx: 0,
      ty: 34 * unitScale + breatheY * 0.6,
      tz: 0,
      rx: 1.12 + my * 0.05,
      ry: 0.02 + mx * 0.09,
      rz: -0.74,
      roll: 0,
      scale: 2.08 * unitScale,
    }

    const qrPhonePose = {
      tx: leftX + 26 * unitScale,
      ty: 6 * unitScale + breatheY,
      tz: 38 * unitScale,
      rx: 0.11 + my * 0.08,
      ry: 0.47 + mx * 0.12,
      rz: 0,
      roll: -0.19,
      scale: 0.72 * unitScale,
    }

    const qrPose = {
      tx: lerp(qrHeroPose.tx, qrPhonePose.tx, p01),
      ty: lerp(qrHeroPose.ty, qrPhonePose.ty, p01),
      tz: lerp(qrHeroPose.tz, qrPhonePose.tz, p01),
      rx: lerp(qrHeroPose.rx, qrPhonePose.rx, p01),
      ry: lerp(qrHeroPose.ry, qrPhonePose.ry, p01),
      rz: lerp(qrHeroPose.rz, qrPhonePose.rz, p01),
      roll: lerp(qrHeroPose.roll, qrPhonePose.roll, p01),
      scale: lerp(qrHeroPose.scale, qrPhonePose.scale, p01),
    }

    // --- 3. Stage Pose (locks 1:1 to phonePose so Phone -> Stage morph has ZERO jump!) ---
    const stagePose = phonePose

    return {
      t,
      time: this.time,
      unitScale,
      viewport,
      qrPose,
      phonePose,
      stagePose,
      phoneStep: this.phoneStep,
      stageMode: this.burstLife > 0 ? 2 : this.stageMode,
      palette: this.palette,
    }
  }

  render() {
    const ctx = this.ctx
    ctx.setTransform(this.dpr, 0, 0, this.dpr, 0, 0)

    // 1. Cached Background Fill
    ctx.fillStyle = this.bgGrad || this.palette.bg
    ctx.fillRect(0, 0, this.width, this.height)

    // Subtle ambient stage glow in Scene 3
    const stageGlow = smoothstep(2.35, 3.0, this.progress)
    if (stageGlow > 0.01) {
      const gx = this.width * 0.6
      const gy = this.height * 0.44
      const rad = Math.min(this.width, this.height) * 0.5
      const g = ctx.createRadialGradient(gx, gy, 10, gx, gy, rad)
      g.addColorStop(0, `rgba(231, 61, 79, ${0.12 * stageGlow})`)
      g.addColorStop(0.45, `rgba(118, 128, 196, ${0.14 * stageGlow})`)
      g.addColorStop(1, 'rgba(49, 56, 102, 0)')
      ctx.fillStyle = g
      ctx.fillRect(0, 0, this.width, this.height)
    }

    // 2. Collect & Depth-Sort All 3D Primitives (reused array)
    const state = this.computeState()
    const list = this.primitives
    list.length = 0

    collectQRPrimitives(this.qrData, state, state.viewport, list)
    collectPhonePrimitives(state, state.viewport, list)
    collectStagePrimitives(state, state.viewport, list)

    list.sort((a, b) => a.z - b.z)

    // 3. Fast Flat Dispatch (no ctx.save/restore per QR cell!)
    let lastFill = ''
    for (let i = 0; i < list.length; i++) {
      const item = list[i]
      if (item.kind === 'quad') {
        ctx.globalAlpha = item.alpha
        if (item.fill !== lastFill) {
          ctx.fillStyle = item.fill
          lastFill = item.fill
        }
        ctx.beginPath()
        ctx.moveTo(item.x0, item.y0)
        ctx.lineTo(item.x1, item.y1)
        ctx.lineTo(item.x2, item.y2)
        ctx.lineTo(item.x3, item.y3)
        ctx.closePath()
        ctx.fill()
      } else if (item.kind === 'finder') {
        renderFinderPrimitive(ctx, item, this.palette)
        ctx.globalAlpha = 1
        lastFill = ''
      } else if (item.kind === 'fn') {
        ctx.globalAlpha = 1
        item.draw(ctx)
        ctx.globalAlpha = 1
        lastFill = ''
      }
    }
    if (this.burstLife > 0) {
      const p = 1 - this.burstLife / 1.2;
      ctx.fillStyle = this.palette.crimsonBright;
      ctx.globalAlpha = Math.max(0, (1 - p) * 0.85);
      for (let i = 0; i < 36; i++) {
        const angle = i * 2.399963;
        const distance = p * (80 + i % 7 * 18) * state.unitScale;
        const x = this.width / 2 + Math.cos(angle) * distance;
        const y = this.height * 0.44 + Math.sin(angle) * distance * 0.7;
        const r = (2.5 + i % 3) * state.unitScale;
        ctx.beginPath(); ctx.moveTo(x, y-r); ctx.lineTo(x+r, y); ctx.lineTo(x, y+r); ctx.lineTo(x-r, y); ctx.closePath(); ctx.fill();
      }
    }
    ctx.globalAlpha = 1
  }
}
