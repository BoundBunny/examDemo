<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, useId, watch } from 'vue';
const uid = useId().replaceAll(':', '-');
const axis=ref<HTMLElement|null>(null), stage=ref<HTMLElement|null>(null), rotor=ref<HTMLElement|null>(null);
const pupil=ref<SVGGElement|null>(null), ticks=ref<SVGGElement|null>(null), iris=ref<SVGGElement|null>(null), lashes=ref<SVGGElement|null>(null);
const irisLayer=ref<SVGGElement|null>(null), blackPupil=ref<SVGGElement|null>(null);
const spinning=ref(false), guide=ref(true), color=ref('natural'), degrees=ref(270);
const palettes: Record<string,string[]>={natural:['#f0a468','#d88347','#994c2b'],blue:['#7998c6','#47699c','#233e64'],black:['#74756a','#414238','#24261f']};
const palette=computed(()=>palettes[color.value] || palettes.natural);
let angle=0,target=0,px=0,py=0,tx=0,ty=0,raf=0,last=0;
let observer:ResizeObserver|undefined, reduce:MediaQueryList|undefined;
let center={x:0,y:0};
// Keep the full-size white eyeball within the almond-shaped socket.
const gazeRange={x:24,y:14};
const irisFibers:{element:SVGPathElement;angle:number;variation:number}[]=[];
let gazeDistance=240;
const storageKey='signature-pencil.orbit-state';
let lastSavedState='', lastSaveTime=0;
function saveState(){
 const state=JSON.stringify({angle:((angle%(Math.PI*2))+Math.PI*2)%(Math.PI*2),spinning:spinning.value});
 if(state===lastSavedState)return;
 try{localStorage.setItem(storageKey,state);lastSavedState=state;}catch{/* Storage may be unavailable; keep the interaction working. */}
}
function restoreState(){
 try{
  const raw=localStorage.getItem(storageKey);
  if(!raw)return;
  const state:unknown=JSON.parse(raw);
  if(!state||typeof state!=='object'||!('angle' in state)||!('spinning' in state))return;
  if(typeof state.angle!=='number'||!Number.isFinite(state.angle)||typeof state.spinning!=='boolean')return;
  angle=target=((state.angle%(Math.PI*2))+Math.PI*2)%(Math.PI*2);
  if(rotor.value)rotor.value.style.transform=`rotate(${angle}rad)`;
  degrees.value=Math.round(((angle*180/Math.PI-90)%360+360)%360);
  spinning.value=state.spinning;
 }catch{/* Ignore invalid or inaccessible saved state. */}
}
watch(spinning,saveState,{flush:'sync'});
function updateCenter(){
 const r=axis.value?.getBoundingClientRect();if(r)center={x:r.left,y:r.top};
 const eye=stage.value?.querySelector('.eye')?.getBoundingClientRect();
 if(eye)gazeDistance=Math.max(1,eye.width*1.25);
}
function aim(x:number,y:number){
 const dx=x-center.x,dy=y-center.y,d=Math.hypot(dx,dy);
 if(d<1){tx=0;ty=0;return;}
 target=Math.atan2(dy,dx)+Math.PI/2;
 const reach=Math.min(1,d/gazeDistance);
 tx=dx/d*gazeRange.x*reach;ty=dy/d*gazeRange.y*reach;
}
function pointer(e:PointerEvent){if(spinning.value||document.hidden||reduce?.matches)return;if((e.target as Element)?.closest('button,a,input,select'))return;aim(e.clientX,e.clientY);}
function keys(e:KeyboardEvent){const moves:Record<string,number[]>={ArrowUp:[0,-200],ArrowRight:[200,0],ArrowDown:[0,200],ArrowLeft:[-200,0]};const move=moves[e.key];if(move){e.preventDefault();spinning.value=false;updateCenter();aim(center.x+move[0]!,center.y+move[1]!);}}
function animateEye(){
 const gx=px/gazeRange.x,gy=py/gazeRange.y;
 const distance=Math.min(1,Math.hypot(gx,gy));
 // Move the inner gaze independently, keeping the entire black pupil inside the white.
 const irisScale=1-distance*.3,blackScale=1-distance*.4;
 const travel=52-19*blackScale-2;
 const innerX=gx*travel,innerY=gy*travel;
 pupil.value?.setAttribute('transform',`translate(${px.toFixed(2)} ${py.toFixed(2)})`);
 irisLayer.value?.setAttribute('transform',`translate(${(150+innerX).toFixed(2)} ${(150+innerY).toFixed(2)}) scale(${irisScale.toFixed(4)}) translate(-150 -150)`);
 blackPupil.value?.setAttribute('transform',`translate(${(150+innerX).toFixed(2)} ${(150+innerY).toFixed(2)}) scale(${blackScale.toFixed(4)}) translate(-150 -150)`);
 // Reverse the flame sweep while the black pupil still tracks the pointer.
 const fx=-gx,fy=-gy;
 for(const fiber of irisFibers){
  const nx=Math.cos(fiber.angle),ny=Math.sin(fiber.angle);
  const alignment=fx*nx+fy*ny;
  const radius=34+fiber.variation*distance+alignment*2;
  const flow=8+alignment*6;
  const curl=Math.sin(fiber.angle*3)*distance*2.5;
  const x1=150+nx*22,y1=150+ny*22;
  const cx1=150+nx*26+fx*1.5,cy1=150+ny*26+fy*1.5;
  const cx2=150+nx*(radius-4)+fx*flow*.55-ny*curl;
  const cy2=150+ny*(radius-4)+fy*flow*.55+nx*curl;
  const x2=150+nx*radius+fx*flow,y2=150+ny*radius+fy*flow;
  fiber.element.setAttribute('d',`M${x1.toFixed(2)} ${y1.toFixed(2)} C${cx1.toFixed(2)} ${cy1.toFixed(2)} ${cx2.toFixed(2)} ${cy2.toFixed(2)} ${x2.toFixed(2)} ${y2.toFixed(2)}`);
 }
}
function frame(time:number){
 const dt=Math.min((time-last)/1000||.016,.05);last=time;
 if(spinning.value&&!reduce?.matches){
  target+=dt*.65;
  const reach=.72+.24*Math.sin(target*1.7);
  tx=Math.sin(target)*gazeRange.x*reach;ty=-Math.cos(target)*gazeRange.y*reach;
 }
 const s=reduce?.matches?1:1-Math.exp(-dt*12);
 angle+=Math.atan2(Math.sin(target-angle),Math.cos(target-angle))*s;
 px+=(tx-px)*s;py+=(ty-py)*s;
 if(rotor.value)rotor.value.style.transform=`rotate(${angle}rad)`;
 animateEye();
 degrees.value=Math.round(((angle*180/Math.PI-90)%360+360)%360);
 if(time-lastSaveTime>=500){saveState();lastSaveTime=time;}
 raf=requestAnimationFrame(frame);
}
function visibility(){cancelAnimationFrame(raf);if(document.hidden)saveState();if(!document.hidden){last=0;raf=requestAnimationFrame(frame);}}
function motionChange(){if(reduce?.matches)spinning.value=false;}
function svgLine(group:SVGGElement|null,x1:number,y1:number,x2:number,y2:number){if(!group)return;const el=document.createElementNS('http://www.w3.org/2000/svg','line');Object.entries({x1,y1,x2,y2}).forEach(([k,v])=>el.setAttribute(k,String(v)));group.append(el);return el;}
onMounted(()=>{
 restoreState();
 for(let i=0;i<72;i++){const a=i*Math.PI/36,r=i%6===0?200:205;svgLine(ticks.value,220+Math.cos(a)*r,220+Math.sin(a)*r,220+Math.cos(a)*209,220+Math.sin(a)*209);}
 for(let i=0;i<48;i++){
  const a=i*Math.PI/24;
  const element=document.createElementNS('http://www.w3.org/2000/svg','path');
  iris.value?.append(element);
  irisFibers.push({element,angle:a,variation:2*Math.sin(i*2.3)+Math.cos(i*.9)});
 }
 for(let i=0;i<25;i++){
  const a=(195+i*6.25)*Math.PI/180;
  svgLine(lashes.value,150+Math.cos(a)*112,150+Math.sin(a)*104,150+Math.cos(a)*118,150+Math.sin(a)*111);
 }
 animateEye();
 reduce=matchMedia('(prefers-reduced-motion: reduce)');reduce.addEventListener('change',motionChange);
 observer=new ResizeObserver(updateCenter);if(stage.value)observer.observe(stage.value);updateCenter();
 document.addEventListener('pointermove',pointer,{passive:true});window.addEventListener('scroll',updateCenter,{passive:true});window.addEventListener('resize',updateCenter,{passive:true});document.addEventListener('visibilitychange',visibility);window.addEventListener('pagehide',saveState);
 raf=requestAnimationFrame(frame);
});
onBeforeUnmount(()=>{saveState();cancelAnimationFrame(raf);observer?.disconnect();reduce?.removeEventListener('change',motionChange);document.removeEventListener('pointermove',pointer);window.removeEventListener('scroll',updateCenter);window.removeEventListener('resize',updateCenter);document.removeEventListener('visibilitychange',visibility);window.removeEventListener('pagehide',saveState);});
</script>
<template>
  <div class="pencil-scene" :class="{ 'orbit-hidden': !guide }">
      <div class="art-stage" ref="stage" @keydown="keys" @pointerdown="updateCenter(); aim($event.clientX,$event.clientY)" tabindex="0" role="group" aria-label="移动鼠标或手指控制铅笔方向，也可使用方向键">
        <div class="axis" ref="axis">
          <svg class="orbit" viewBox="0 0 440 440" aria-hidden="true"><circle cx="220" cy="220" r="209"/><circle class="orbit-inner" cx="220" cy="220" r="174"/><path d="M220 1V22M220 418V439M1 220H22M418 220H439"/><g ref="ticks"></g><text x="220" y="35">270°</text><text x="220" y="413">90°</text><text x="34" y="224">180°</text><text x="404" y="224">0°</text></svg>
          <div class="eye-medallion"><svg class="eye" viewBox="0 0 300 300" aria-hidden="true"><defs><clipPath :id="`${uid}-eye-clip`"><path d="M26 150C64 151 57 79 150 79S236 151 274 150C236 150 241 221 150 221S65 150 26 150Z"/></clipPath><clipPath :id="`${uid}-white-clip`"><circle cx="150" cy="150" r="52"/></clipPath></defs><circle cx="150" cy="150" r="146" fill="#f7f4e9"/><circle cx="150" cy="150" r="134" fill="none" stroke="#25251f" stroke-opacity=".14"/><g ref="lashes" stroke="#24241e" stroke-width="1.6" stroke-linecap="round"></g><path d="M26 150C64 151 57 79 150 79S236 151 274 150C236 150 241 221 150 221S65 150 26 150Z" fill="#23231e"/><g :clip-path="`url(#${uid}-eye-clip)`"><g ref="pupil" class="eye-gaze">
            <circle class="eye-white" cx="150" cy="150" r="52" fill="#f7f4e9"/>
            <g :clip-path="`url(#${uid}-white-clip)`" class="eye-inner-clip"><g ref="irisLayer" class="eye-iris-layer"><g ref="iris" class="eye-iris-fibers" fill="none" stroke="#292921" stroke-width="1.15" stroke-linecap="round"></g></g>
            <g ref="blackPupil" class="eye-black-layer"><circle cx="150" cy="150" r="19" fill="#24241e"/><circle cx="142" cy="139" r="4.5" fill="#faf6dc" opacity=".8"/></g></g>
          </g></g></svg></div>
          <div class="pencil-rotor" ref="rotor"><svg class="pencil" id="pencil-art" viewBox="-60 0 120 490" aria-hidden="true"><defs><linearGradient :id="`${uid}-wood`" x1="0" y1="0" x2="1" y2="0"><stop stop-color="#a87036"/><stop offset=".23" stop-color="#eed09b"/><stop offset=".52" stop-color="#e6c18b"/><stop offset=".76" stop-color="#be904f"/><stop offset="1" stop-color="#75481f"/></linearGradient><linearGradient :id="`${uid}-graphite`" x1="0" y1="0" x2="1" y2=".5"><stop stop-color="#55554e"/><stop offset=".5" stop-color="#25251f"/><stop offset="1" stop-color="#090a09"/></linearGradient><linearGradient :id="`${uid}-paint`" x1="0" y1="0" x2="1" y2="0"><stop class="paint-light" :stop-color="palette[0]"/><stop class="paint-mid" offset=".45" :stop-color="palette[1]"/><stop class="paint-dark" offset="1" :stop-color="palette[2]"/></linearGradient><linearGradient :id="`${uid}-metal`" x1="0" y1="0" x2="1" y2="0"><stop stop-color="#7b7150"/><stop offset=".22" stop-color="#ded3b0"/><stop offset=".45" stop-color="#a39a7d"/><stop offset=".63" stop-color="#f1e9cd"/><stop offset="1" stop-color="#736a50"/></linearGradient><linearGradient :id="`${uid}-eraser`" x1="0" y1="0" x2="1" y2="0"><stop stop-color="#db9d8e"/><stop offset=".45" stop-color="#eebcad"/><stop offset="1" stop-color="#b37469"/></linearGradient><filter :id="`${uid}-woodgrain`"><feTurbulence type="fractalNoise" baseFrequency=".24 .009" numOctaves="2" seed="6"/><feColorMatrix type="saturate" values="0"/><feComposite in2="SourceGraphic" operator="in"/><feBlend in="SourceGraphic" mode="soft-light"/></filter><clipPath :id="`${uid}-pencil-clip`"><path d="M0 0L48 112V463Q48 489 20 489H-20Q-48 489-48 463V112Z"/></clipPath></defs><g :clip-path="`url(#${uid}-pencil-clip)`"><path d="M0 0L48 112V130H-48V112Z" :fill="`url(#${uid}-wood)`"/><path d="M0 0L13 32Q0 37-13 32Z" :fill="`url(#${uid}-graphite)`"/><path d="M-48 116Q-34 82-19 112Q0 79 19 112Q34 82 48 116V421H-48Z" :fill="`url(#${uid}-paint)`"/><path d="M-48 116Q-34 82-19 112V421H-48Z" fill="#fff" opacity=".12"/><path d="M19 112Q34 82 48 116V421H19Z" fill="#291506" opacity=".23"/><path d="M-19 113V416M19 113V416" stroke="#50240c" stroke-opacity=".14"/><g opacity=".17" :filter="`url(#${uid}-woodgrain)`"><path d="M0 0L48 112V420H-48V112Z" fill="#cbb38f"/></g><path d="M-41 130V405" stroke="#fff" opacity=".24" stroke-width="1.6"/><text x="0" y="246" fill="#292820" font-family="Georgia,serif" font-size="14" letter-spacing="1" text-anchor="middle" transform="rotate(90 0 246)">signature pencil</text><text x="0" y="372" fill="#292820" font-family="Arial,sans-serif" font-size="10" text-anchor="middle">HB · 02</text><rect x="-48" y="418" width="96" height="40" :fill="`url(#${uid}-metal)`"/><path d="M-48 422H48M-48 427H48M-48 448H48M-48 453H48" stroke="#504b36" stroke-opacity=".45"/><path d="M-48 457H48V466Q48 491 20 491H-20Q-48 491-48 466Z" :fill="`url(#${uid}-eraser)`"/></g></svg></div>
          <span class="pivot-dot" aria-hidden="true"></span>
        </div>
      </div>

    <div class="pencil-controls"><span class="pencil-angle">{{ degrees }}°</span><div class="swatches"><button v-for="(p,name) in palettes" :key="name" :style="{background:p[1]}" :aria-pressed="color===name" :aria-label="({natural:'原木色',blue:'蓝色',black:'黑色'} as Record<string,string>)[name]" @click="color=String(name)"></button></div><span class="control-rule"></span><button class="spin-button" :aria-pressed="spinning" @click="spinning=!spinning">{{ spinning ? 'Ⅱ Pause' : '↻ Auto spin' }}</button><button class="guide-button" :aria-pressed="guide" aria-label="显示或隐藏环绕刻度" @click="guide=!guide">⊕</button></div>
  </div>
</template>
<style scoped>
.pencil-scene{position:relative;height:440px;isolation:isolate;--eye-size:210px;--orbit-size:330px;--pencil-width:66px}
.art-stage{position:absolute;inset:0;z-index:2;outline:none;touch-action:pan-y}
.art-stage:focus-visible{outline:2px dashed var(--login-ink,#272720);outline-offset:-12px;border-radius:20px}
.axis{position:absolute;left:48%;top:45%;width:0;height:0}
.orbit{position:absolute;left:calc(var(--orbit-size)/-2);top:calc(var(--orbit-size)/-2);width:var(--orbit-size);height:var(--orbit-size);fill:none;stroke:var(--login-ink,#272720);stroke-width:.6;stroke-opacity:.3;transition:opacity .3s}
.orbit-inner{stroke-dasharray:2 6;stroke-opacity:.3}.orbit text{stroke:none;fill:var(--login-ink,#272720);fill-opacity:.6;font-size:8px;text-anchor:middle;font-family:Arial,sans-serif;letter-spacing:1px}.orbit-hidden .orbit{opacity:0}
.eye-medallion{position:absolute;left:calc(var(--eye-size)/-2);top:calc(var(--eye-size)/-2);width:var(--eye-size);height:var(--eye-size);border-radius:50%;box-shadow:0 0 0 8px var(--login-bg,#f5df40),0 0 0 9px #f7f4e9;z-index:1}.eye{width:100%;height:100%;display:block}
.pencil-rotor{position:absolute;left:calc(var(--pencil-width)/-2);top:0;width:var(--pencil-width);height:calc(var(--pencil-width)*490/120);transform-origin:50% 0;z-index:2;pointer-events:none}.pencil{width:100%;height:100%;overflow:visible;filter:drop-shadow(11px 9px 7px #49360b30)}.pivot-dot{position:absolute;width:5px;height:5px;left:-2.5px;top:-2.5px;z-index:4;border-radius:50%;background:#161713}
.pencil-controls{position:absolute;bottom:1px;left:50%;transform:translateX(-50%);display:flex;align-items:center;gap:16px;padding:10px 18px;border:1px solid #f2f4fc40;border-radius:40px;background:var(--login-bg,#f5df40);z-index:3;font-size:11px;white-space:nowrap;backdrop-filter:blur(8px)}
.pencil-controls button{border:0;color:var(--login-ink,#272720);cursor:pointer;background:transparent;font:inherit;padding:3px}.pencil-angle{font-variant-numeric:tabular-nums;opacity:.65;min-width:30px}.swatches{display:flex;gap:10px}.swatches button{width:16px;height:16px;border-radius:50%;padding:0}.swatches button[aria-pressed=true]{outline:1px solid var(--login-ink,#272720);outline-offset:3px}.control-rule{height:18px;border-left:1px solid #f2f4fc40}.pencil-controls .guide-button{font-size:23px;line-height:1}.spin-button{min-width:74px}
@media(max-width:600px){.pencil-scene{height:330px;--eye-size:170px;--orbit-size:260px;--pencil-width:53px}.axis{top:44%;left:50%}.pencil-controls{bottom:0;gap:12px}}
@media(prefers-reduced-motion:reduce){.orbit{transition:none}}
</style>
