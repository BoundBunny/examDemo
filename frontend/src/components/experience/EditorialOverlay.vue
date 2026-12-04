<template>
  <section class="editorial-layer">
    <!-- SCENE 0: Centered Hero Typography over 3D Isometric QR Field -->
    <div class="scene-block scene-hero" :class="stateClass(0)" :inert="activeScene !== 0" :aria-hidden="activeScene !== 0">
      <h2 class="display-title">
        <span class="clip-line">
          <span class="clip-inner">A new generation</span>
        </span>
        <span class="clip-line">
          <span class="clip-inner delay-1">of stagecraft</span>
        </span>
      </h2>
      <p class="hero-sub">
        <span class="clip-line">
          <span class="clip-inner delay-2">从一次扫码，到你的高光时刻。</span>
        </span>
      </p>
      <button type="button" class="scroll-cue" @click="$emit('jump', 1)">
        <span class="cue-line"></span>
        <span>向下滚动，开启体验</span>
      </button>
    </div>

    <!-- SCENE 1: Right-Side Editorial Copy (QR inside Left 3D Hatched Phone) -->
    <div class="scene-block scene-right" :class="stateClass(1)" :inert="activeScene !== 1" :aria-hidden="activeScene !== 1">
      <h2 class="section-title">
        <span class="clip-line">
          <span class="clip-inner">About</span>
        </span>
      </h2>
      <p class="section-lead">
        <span class="clip-line">
          <span class="clip-inner delay-1">一个二维码，连接属于你的典礼。</span>
        </span>
      </p>
      <p class="section-body">
        从个人二维码到现场签到，从候场到登台，让每一个人都能找到自己的下一步。
      </p>
    </div>

    <!-- SCENE 2: Left-Side Copy + Diamond Step Switcher (Phone on Right + Exploded Shards) -->
    <div class="scene-block scene-left" :class="stateClass(2)" :inert="activeScene !== 2" :aria-hidden="activeScene !== 2">
      <h2 class="section-title">
        <span class="clip-line">
          <span class="clip-inner">How it works</span>
        </span>
      </h2>

      <div class="diamond-steps" role="group" aria-label="选择演示步骤">
        <button type="button"
          v-for="idx in [0, 1, 2]"
          :key="idx"
          class="step-btn"
          :class="{ active: phoneStep === idx }"
          :aria-pressed="phoneStep === idx" :aria-label="`第 ${idx + 1} 步`"
          @click="$emit('update-phone-step', idx)"
        >
          <span class="step-bg"></span>
          <span class="step-num">{{ idx + 1 }}</span>
        </button>
      </div>

      <p class="section-body step-copy" :key="`p-${phoneStep}`">
        {{ phoneStepTexts[phoneStep] }}
      </p>

      <button type="button" class="stage-cta" @click="$emit('jump', 3)">
        <span class="cta-diamond"></span>
        <span>走向舞台</span>
      </button>
    </div>

    <!-- SCENE 3: Left-Side Stage Showcase Copy + Live Stage Lighting Modes -->
    <div class="scene-block scene-left scene-stage" :class="stateClass(3)" :inert="activeScene !== 3" :aria-hidden="activeScene !== 3">
      <div class="stage-kicker">
        <span class="kicker-dot"></span>
        <span>从签到，到登台</span>
      </div>
      <h2 class="section-title">
        <span class="clip-line">
          <span class="clip-inner">The Stage</span>
        </span>
      </h2>

      <div class="diamond-steps" role="group" aria-label="选择演示步骤">
        <button type="button"
          v-for="(modeLabel, idx) in stageModeLabels"
          :key="idx"
          class="step-btn"
          :class="{ active: stageMode === idx }"
          :aria-pressed="stageMode === idx" :aria-label="modeLabel"
          @click="$emit('update-stage-mode', idx)"
          :title="modeLabel"
        >
          <span class="step-bg"></span>
          <span class="step-num">{{ idx + 1 }}</span>
        </button>
        <span class="mode-tag">{{ stageModeLabels[stageMode] }}</span>
      </div>

      <p class="section-body step-copy" :key="`s-${stageMode}`">
        {{ stageModeTexts[stageMode] }}
      </p>
    </div>
  </section>
</template>

<script setup lang="ts">
const props = defineProps<{ activeScene: number; phoneStep: number; stageMode: number }>()
defineEmits<{
  'update-phone-step': [step: number]
  'update-stage-mode': [mode: number]
  jump: [scene: number]
}>()

function stateClass(sceneIdx: number) {
  if (props.activeScene === sceneIdx) return 'is-active'
  return props.activeScene > sceneIdx ? 'is-past' : 'is-future'
}

const phoneStepTexts = [
  '01 / 核对签到：扫码或输入编号，核对参与者信息，确认到场。',
  '02 / 有序候场：查看当前状态，让每一位参与者知道自己的下一步。',
  '03 / 准备登台：从候场到叫号，继续向下，见证手机展开为舞台。',
]

const stageModeLabels = ['聚光', '律动', '终章']

const stageModeTexts = [
  '聚光落下，舞台就绪。切换灯光，体验属于这一刻的舞台氛围。',
  '像素汇聚为背景，光线跟随节奏。在有序流转中，让现场保持活力。',
  '当灯光交汇，把高光留给主角。每一个视角，都值得被看见。',
]
</script>

<style scoped>
.editorial-layer {
  position: absolute;
  inset: 0;
  z-index: 20;
  pointer-events: none;
}

.scene-block {
  position: absolute;
  pointer-events: none;
  opacity: 0;
  will-change: transform, opacity;
  transition: opacity 0.52s cubic-bezier(0.22, 1, 0.36, 1),
    transform 0.62s cubic-bezier(0.22, 1, 0.36, 1);
}

.scene-block.is-active {
  opacity: 1;
  pointer-events: auto;
}

.scene-hero {
  top: 50%;
  left: 50%;
  transform: translate(-50%, -48%);
  text-align: center;
  width: min(760px, 88vw);
}

.scene-hero.is-past {
  transform: translate(-50%, -60%);
}

.display-title {
  font-family: var(--experience-serif);
  font-weight: 200;
  font-size: clamp(38px, 5.2vw, 64px);
  line-height: 1.18;
  letter-spacing: 0.015em;
  color: var(--experience-white);
  text-shadow: 0 8px 28px rgba(27, 32, 62, 0.55);
}

.hero-sub {
  margin-top: 16px;
  font-size: 14px;
  font-weight: 300;
  letter-spacing: 0.06em;
  color: rgba(242, 244, 252, 0.72);
}

.scroll-cue {
  margin-top: 34px;
  display: inline-flex;
  align-items: center;
  gap: 10px;
  font-size: 11px;
  letter-spacing: 0.12em;
  text-transform: uppercase;
  color: rgba(242, 244, 252, 0.55);
  transition: color 0.2s ease;
}

.scroll-cue:hover {
  color: var(--experience-white);
}

.cue-line {
  width: 24px;
  height: 1px;
  background: var(--experience-accent);
}

.scene-right {
  top: 50%;
  left: 52%;
  transform: translateY(-48%);
  width: min(410px, 40vw);
}

.scene-right.is-future {
  transform: translateY(-38%);
}

.scene-right.is-past {
  transform: translateY(-58%);
}

.scene-left {
  top: 48%;
  left: clamp(44px, 9.5vw, 136px);
  transform: translateY(-50%);
  width: min(390px, 38vw);
}

.scene-left.is-future {
  transform: translateY(-40%);
}

.scene-left.is-past {
  transform: translateY(-60%);
}

.section-title {
  font-family: var(--experience-serif);
  font-weight: 200;
  font-size: clamp(36px, 4.4vw, 54px);
  line-height: 1.15;
  color: var(--experience-white);
  letter-spacing: 0.01em;
}

.section-lead {
  margin-top: 12px;
  font-size: 14px;
  font-weight: 400;
  color: rgba(154, 163, 214, 0.85);
}

.section-body {
  margin-top: 26px;
  font-size: 13.5px;
  line-height: 1.75;
  color: var(--experience-muted);
  max-width: 360px;
}

.clip-line {
  display: block;
  overflow: hidden;
  padding-bottom: 4px;
}

.clip-inner {
  display: inline-block;
  transform: translateY(108%);
  opacity: 0;
  transition: transform 0.68s cubic-bezier(0.19, 1, 0.22, 1), opacity 0.42s ease;
}

.is-active .clip-inner {
  transform: translateY(0%);
  opacity: 1;
}

.is-past .clip-inner {
  transform: translateY(-108%);
  opacity: 0;
}

.clip-inner.delay-1 {
  transition-delay: 0.07s;
}

.clip-inner.delay-2 {
  transition-delay: 0.14s;
}

.diamond-steps {
  margin-top: 34px;
  display: flex;
  align-items: center;
  gap: 20px;
}

.step-btn {
  position: relative;
  width: 28px;
  height: 28px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
}

.step-bg {
  position: absolute;
  width: 22px;
  height: 22px;
  background: var(--experience-accent);
  transform: rotate(45deg) scale(0.15);
  opacity: 0;
  transition: transform 0.35s cubic-bezier(0.22, 1, 0.36, 1), opacity 0.25s ease;
}

.step-btn.active .step-bg {
  transform: rotate(45deg) scale(1);
  opacity: 1;
}

.step-num {
  position: relative;
  z-index: 1;
  font-size: 12.5px;
  font-weight: 500;
  color: #c8b7d7;
  transition: color 0.25s ease;
}

.step-btn:hover .step-num {
  color: rgba(242, 244, 252, 0.9);
}

.step-btn.active .step-num {
  color: var(--experience-white);
}

.mode-tag {
  margin-left: 6px;
  font-size: 11.5px;
  letter-spacing: 0.1em;
  text-transform: uppercase;
  color: rgba(242, 244, 252, 0.72);
  padding-left: 12px;
  border-left: 1px solid rgba(138, 147, 199, 0.35);
}

.step-copy {
  animation: fadeCopy 0.35s ease;
}

@keyframes fadeCopy {
  from {
    opacity: 0;
    transform: translateY(6px);
  }
  to {
    opacity: 1;
    transform: translateY(0);
  }
}

.stage-cta {
  margin-top: 28px;
  display: inline-flex;
  align-items: center;
  gap: 11px;
  padding: 9px 18px;
  font-size: 12.5px;
  letter-spacing: 0.06em;
  color: var(--experience-white);
  border: 1px solid rgba(231, 61, 79, 0.65);
  background: rgba(231, 61, 79, 0.14);
  transition: all 0.25s ease;
}

.stage-cta:hover {
  background: rgba(231, 61, 79, 0.3);
  border-color: var(--experience-accent);
  transform: translateX(4px);
}

.cta-diamond {
  width: 7px;
  height: 7px;
  background: var(--experience-accent);
  transform: rotate(45deg);
}

.stage-kicker {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 12px;
  font-size: 11px;
  letter-spacing: 0.14em;
  color: var(--experience-accent);
  font-weight: 500;
}

.kicker-dot {
  width: 6px;
  height: 6px;
  background: var(--experience-accent);
  transform: rotate(45deg);
}

@media (max-width: 900px) {
  .scene-hero { top: max(216px, 30%); width: calc(100% - 56px); transform: translate(-50%, -50%); }
  .display-title { font-size: clamp(30px, 6vw, 52px); }
  .scene-right, .scene-left {
    top: 53%; bottom: auto; left: 7%; right: 58px; width: auto; transform: none;
  }
  .scene-right.is-future, .scene-right.is-past,
  .scene-left.is-future, .scene-left.is-past { transform: translateY(14px); }
  .section-title { font-size: clamp(30px, 5vw, 44px); }
  .section-lead { line-height: 1.6; }
  .section-body { margin-top: 16px; max-width: 430px; font-size: 13px; }
  .diamond-steps { margin-top: 22px; }
  .stage-cta { margin-top: 18px; }
  .stage-kicker { font-size: 10px; }
}
@media (max-height: 600px) and (min-width: 901px) {
  .section-title { font-size: 34px; }
  .section-body { margin-top: 14px; }
  .diamond-steps { margin-top: 20px; }
}
@media (min-width: 601px) and (max-width: 900px) and (max-height: 600px) {
  .scene-hero { top: 50%; }
  .scene-right { top: 44%; left: 52%; right: 50px; width: auto; transform: translateY(-50%); }
  .scene-left { top: 48%; left: 6%; right: auto; width: 36%; transform: translateY(-50%); }
  .scene-right.is-future, .scene-right.is-past,
  .scene-left.is-future, .scene-left.is-past { transform: translateY(-45%); }
  .section-title { font-size: 30px; }
  .section-body { font-size: 12px; margin-top: 12px; }
  .diamond-steps { margin-top: 16px; }
  .stage-cta { margin-top: 14px; }
}
@media (prefers-reduced-motion: reduce) {
  *, *::before, *::after { animation: none !important; transition: none !important; }
}
</style>
