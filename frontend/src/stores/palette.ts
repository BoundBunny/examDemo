import { readonly, ref } from 'vue';

export type WorkspacePalette = 'indigo' | 'obsidian' | 'glacier';

// All workspaces use the same palette, regardless of previously saved preferences.
export const workspacePalette = readonly(ref<WorkspacePalette>('indigo'));
