import { nextTick, onBeforeUnmount, onMounted, type Ref } from 'vue';

/** Only scroll position controls expansion; pointer movement changes the glass highlight. */
export function useLiquidNavigation(bar: Ref<HTMLElement | null>) {
  let frame = 0, p = 0, velocity = 0, previous = 0, measuredWidth = 0;
  let texts: { el: HTMLElement; width: number; margin: number }[] = [];
  let resize: ResizeObserver | undefined;
  let motion: MediaQueryList;
  let target = 0, revealActive = false;
  let pillReady = false;
  const clamp = (v: number, a = 0, b = 1) => Math.min(b, Math.max(a, v));
  function measure() {
    const el = bar.value; if (!el) return;
    measuredWidth = document.documentElement.clientWidth;
    texts = Array.from(el.querySelectorAll<HTMLElement>('[data-collapse]')).map(node => ({
      el: node, width: Number(node.dataset.width || node.scrollWidth), margin: Number(node.dataset.margin || 0),
    }));
    revealActive = true;
    request();
  }
  function paint() {
    const el = bar.value; if (!el) return;
    const v = clamp(p), mobile = measuredWidth < 900;
    const itemCount = el.querySelectorAll('.liquid-link').length;
    const compact = Math.min(measuredWidth - 20, Math.max(326, itemCount * 41 + 120));
    el.style.width = `${measuredWidth + (compact-measuredWidth)*v}px`;
    el.style.height = `${66-14*v}px`;
    el.style.borderRadius = `${28*v}px`;
    el.style.paddingInline = `${(mobile?10:28)*(1-v)+8*v}px`;
    el.style.setProperty('--glass-p', String(v));
    const stretch = motion.matches ? 1 : 1 + clamp(-velocity*.036,-.06,.07);
    el.style.transform = `translate3d(0,${14*v}px,0) scale3d(${stretch},${1/Math.sqrt(stretch)},1)`;
    el.classList.toggle('is-compact', v > .78);
    for (const item of texts) {
      const amount = mobile ? 0 : 1-v;
      item.el.style.maxWidth = `${item.width*amount}px`;
      item.el.style.marginLeft = `${item.margin*amount}px`;
      item.el.style.opacity = String(amount);
      item.el.style.filter = `blur(${(1-amount)*4}px)`;
    }
    positionPill();
  }
  function revealItem(item?: HTMLElement) {
    const links = bar.value?.querySelector<HTMLElement>('.liquid-links');
    const active = item || links?.querySelector<HTMLElement>('.active');
    if (!links || !active) return;
    if (active.offsetLeft < links.scrollLeft) links.scrollLeft = active.offsetLeft;
    else if (active.offsetLeft + active.offsetWidth > links.scrollLeft + links.clientWidth) {
      links.scrollLeft = active.offsetLeft + active.offsetWidth - links.clientWidth;
    }
  }
  function focusLink(event: FocusEvent) {
    if (event.target instanceof HTMLElement && event.target.matches('.liquid-link')) revealItem(event.target);
  }
  function positionPill() {
    const el = bar.value;
    const active = el?.querySelector<HTMLElement>('.liquid-links .active');
    const pill = el?.querySelector<HTMLElement>('.liquid-nav-pill');
    if (!pill) return;
    pill.style.opacity = active ? '1' : '0';
    if (active) {
      // First paint has no previous selection; later paints animate from the live position.
      if (!pillReady) pill.style.transition = 'none';
      pill.style.width = `${active.offsetWidth}px`;
      pill.style.transform = `translate3d(${active.offsetLeft}px,0,0)`;
      if (!pillReady) {
        void pill.offsetWidth;
        pill.style.transition = '';
        pillReady = true;
      }
    }
  }
  function tick(now: number) {
    frame = 0;
    const dt = Math.min(.033, Math.max(.001,(now-(previous || now-16))/1000)); previous=now;
    if (motion.matches) { p=target; velocity=0; }
    else { velocity += (44*(target-p)-11.4*velocity)*dt; p=clamp(p+velocity*dt,0,1.03); }
    if (Math.abs(target-p)<.0005 && Math.abs(velocity)<.0005) { p=target; velocity=0; }
    paint();
    if (p !== target || velocity !== 0) request();
    else { previous=0; if (revealActive) { revealItem(); revealActive=false; } }
  }
  function request() { if (!frame) frame=requestAnimationFrame(tick); }
  function scroll() {
    const next = window.scrollY > 0 ? 1 : 0;
    if (next !== target) revealActive = true;
    target=next; request();
  }
  function sheen(event: PointerEvent) {
    if (!bar.value) return; const rect=bar.value.getBoundingClientRect();
    bar.value.style.setProperty('--sheen-x', `${clamp((event.clientX-rect.left)/rect.width,.06,.94)*100}%`);
  }
  onMounted(() => {
    motion=matchMedia('(prefers-reduced-motion: reduce)');
    measure(); scroll();
    resize=new ResizeObserver(measure); if (bar.value?.parentElement) resize.observe(bar.value.parentElement);
    window.addEventListener('scroll',scroll,{passive:true}); window.addEventListener('resize',measure);
    motion.addEventListener('change',scroll); bar.value?.addEventListener('pointermove',sheen);
    bar.value?.addEventListener('focusin',focusLink);
  });
  onBeforeUnmount(() => {
    cancelAnimationFrame(frame); resize?.disconnect();
    window.removeEventListener('scroll',scroll); window.removeEventListener('resize',measure);
    motion?.removeEventListener('change',scroll); bar.value?.removeEventListener('pointermove',sheen);
    bar.value?.removeEventListener('focusin',focusLink);
  });
  return { refresh: () => nextTick(() => { measure(); positionPill(); }) };
}
