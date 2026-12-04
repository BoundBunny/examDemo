export interface Point3 { x: number; y: number; z: number }
export interface ProjectedPoint extends Point3 { k: number }
export interface Pose { tx?: number; ty?: number; tz?: number; rx?: number; ry?: number; rz?: number; roll?: number; scale?: number }
export interface Viewport { cx: number; cy: number; focal: number }
export type PointMapper = (x: number, y: number, z: number) => Point3;
export interface PaletteConfig {
 bg: string; bgCenter: string; bgEdge: string; lavender: string; lavenderLight: string;
 lavenderBright: string; lavenderMid: string; lavenderDark: string; lavenderDeep: string;
 crimson: string; crimsonBright: string; crimsonSoft: string; white: string; mutedText: string;
}
export interface SceneState {
 t: number; time: number; unitScale: number; viewport: Viewport; qrPose: Pose; phonePose: Pose;
 stagePose: Pose; phoneStep: number; stageMode: number; palette: PaletteConfig;
}
export interface PolyStyle { fill?: string | CanvasGradient; stroke?: string; lineWidth?: number; close?: boolean }
export interface HatchRing { alpha: number; lw: number; pts: ProjectedPoint[] }
export interface FinderPrimitive {
 kind: 'finder'; z: number; frameAlpha: number; frameSolidAlpha: number; coreAlpha: number;
 outerProj: ProjectedPoint[]; holeProj: ProjectedPoint[]; coreProj: ProjectedPoint[] | null; hatchRings: HatchRing[] | null;
}
export interface QuadPrimitive { kind: 'quad'; z: number; alpha: number; fill: string; x0: number; y0: number; x1: number; y1: number; x2: number; y2: number; x3: number; y3: number }
export interface DrawPrimitive { kind: 'fn'; z: number; draw: (ctx: CanvasRenderingContext2D) => void }
export type Primitive = FinderPrimitive | QuadPrimitive | DrawPrimitive;
