/** Canvas engine adapted from UICompositionCreator / QR n stage. */
export class SceneRenderer {
  constructor(canvas: HTMLCanvasElement);
  onRailProgress: ((progress: number) => void) | null;
  onActiveSceneChange: ((scene: number) => void) | null;
  resize(): void;
  setTargetProgress(progress: number): void;
  setPointer(x: number, y: number): void;
  setPhoneStep(step: number): void;
  setStageMode(mode: number): void;
  setReducedMotion(value: boolean): void;
  settle(): void;
  render(): void;
  start(): void;
  stop(): void;
}
