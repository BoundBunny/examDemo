// Procedural, deterministic 17x17 QR-inspired matrix matching demoQR.mp4 aesthetics:
// 3 classic 7x7 finder corners (hatched outer frame + solid crimson 3x3 inner core)
// + curated lavender-blue & crimson-red data modules + explosion trajectories & stage LED targets.

function seededRandom(seed: number) {
  let s = seed >>> 0
  return () => {
    s = (s * 1664525 + 1013904223) >>> 0
    return s / 4294967296
  }
}

export const QR_GRID = 17
export const QR_CELL = 15.5 // local unit size per module
export const QR_SPAN = QR_GRID * QR_CELL

// The 3 classic finder positions (in 0..16 grid indices, top-left corner of each 7x7 block)
export const FINDER_ORIGINS = [
  { id: 'tl', gx: 0, gy: 0 },
  { id: 'tr', gx: QR_GRID - 7, gy: 0 },
  { id: 'bl', gx: 0, gy: QR_GRID - 7 },
]

function isInsideFinderZone(gx: number, gy: number) {
  // Include 1-cell quiet separator around each 7x7 finder
  if (gx <= 7 && gy <= 7) return true
  if (gx >= QR_GRID - 8 && gy <= 7) return true
  if (gx <= 7 && gy >= QR_GRID - 8) return true
  return false
}

export function createQRData() {
  const rand = seededRandom(20261204)
  const cells = []

  // Hand-tuned pattern density so it looks unmistakably like an iconic geometric QR code
  for (let gy = 0; gy < QR_GRID; gy++) {
    for (let gx = 0; gx < QR_GRID; gx++) {
      if (isInsideFinderZone(gx, gy)) continue

      // Create balanced clusters (like real QR code L-shapes & blocks)
      const timingLine = gx === 6 || gy === 6
      const distCenter = Math.hypot(gx - 8, gy - 8)
      let active = false
      if (timingLine) {
        active = (gx + gy) % 2 === 0
      } else {
        const threshold = distCenter < 5 ? 0.44 : 0.48
        active = rand() > threshold
      }

      if (!active) continue

      // ~33% crimson red, ~67% lavender-blue (matching demoQR.mp4 visual ratio)
      const isRed = rand() < 0.34
      const lx = (gx - (QR_GRID - 1) / 2) * QR_CELL
      const ly = (gy - (QR_GRID - 1) / 2) * QR_CELL

      // Deterministic 3D scatter orbit around the right-side phone in Scene 2
      const angle = rand() * Math.PI * 2
      const radius = 115 + rand() * 145
      const orbitY = (rand() - 0.5) * 300
      const orbitZ = (rand() - 0.5) * 190
      const spinSpeed = (rand() - 0.5) * 2.2
      const phase = rand() * Math.PI * 2
      const scaleJitter = 0.65 + rand() * 0.72

      // Stage LED backdrop target OR ambient floating stage spark
      const isBackdropPixel = rand() < 0.58
      const ledCol = Math.floor(rand() * 18)
      const ledRow = Math.floor(rand() * 8)

      // Ambient spark around stage
      const stageAngle = rand() * Math.PI * 2
      const stageRadius = 190 + rand() * 170
      const stageHeight = 35 + rand() * 220

      cells.push({
        gx,
        gy,
        lx,
        ly,
        isRed,
        phase,
        scaleJitter,
        spinSpeed,
        // Explosion vector when transitioning Scene 1 -> 2
        explode: {
          x: Math.cos(angle) * radius + 165, // centered around right-side phone
          y: orbitY,
          z: orbitZ,
          rx: (rand() - 0.5) * Math.PI * 2,
          ry: (rand() - 0.5) * Math.PI * 2,
          rz: (rand() - 0.5) * Math.PI * 2,
        },
        // Stage destination in Scene 3
        stage: {
          isBackdropPixel,
          ledCol,
          ledRow,
          angle: stageAngle,
          radius: stageRadius,
          height: stageHeight,
        },
      })
    }
  }

  // Finder frame explosion targets (look at frames 5-8: hollow lavender finder frames float near phone bottom-right!)
  const finders = FINDER_ORIGINS.map((f, idx) => {
    const cx = (f.gx + 3 - (QR_GRID - 1) / 2) * QR_CELL
    const cy = (f.gy + 3 - (QR_GRID - 1) / 2) * QR_CELL
    const scatterTargets = [
      // Bottom-right floating hollow frame (prominent in demoQR frames 5-7)
      { x: 255, y: 185, z: 45, rx: 0.25, ry: -0.45, rz: 0.32, scale: 0.78 },
      // Top-right distant hollow frame
      { x: 320, y: -115, z: -85, rx: -0.4, ry: -0.35, rz: -0.22, scale: 0.58 },
      // Lower-left subtle drifting frame
      { x: 85, y: 205, z: -95, rx: 0.35, ry: 0.5, rz: 0.4, scale: 0.52 },
    ]
    return {
      ...f,
      cx,
      cy,
      outerSize: 7 * QR_CELL,
      innerSize: 3 * QR_CELL,
      scatter: scatterTargets[idx],
      phase: idx * 2.1,
    }
  })

  return { cells, finders }
}
