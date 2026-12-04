import { PALETTE } from './math3d';
import type { PaletteConfig } from './types';
import type { WorkspacePalette } from '../../stores/palette';
export const palettes: Record<WorkspacePalette, PaletteConfig> = {
  indigo: { ...PALETTE, bg: '#2a315c', bgCenter: '#333d70', bgEdge: '#1f2547' },
  obsidian: { ...PALETTE, bg: '#1a1d23', bgCenter: '#2a2e37', bgEdge: '#121419', lavender: '#707680', lavenderLight: '#9a9fa8', lavenderBright: '#c3c8d0', crimson: '#d9383a', crimsonBright: '#ff6165' },
  glacier: { ...PALETTE, bg: '#121b2f', bgCenter: '#1e3151', bgEdge: '#0b1221', lavender: '#4a74b4', lavenderLight: '#74a7ea', lavenderBright: '#a2cbff', crimson: '#3b82f6', crimsonBright: '#8ac9ff', crimsonSoft: 'rgba(59,130,246,.35)' },
};
