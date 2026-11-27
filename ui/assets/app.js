/* ============================================================
   礼序 LIXU — shared shell + micro-components
   Renders sidebar / topbar / icons / charts from data attributes.
   ============================================================ */
(function () {
  "use strict";

  /* ---------------- icon library (24x24, stroke) ---------------- */
  const P = {
    grid: '<rect x="3" y="3" width="7" height="7" rx="1.6"/><rect x="14" y="3" width="7" height="7" rx="1.6"/><rect x="3" y="14" width="7" height="7" rx="1.6"/><rect x="14" y="14" width="7" height="7" rx="1.6"/>',
    calendar: '<rect x="3" y="4.5" width="18" height="16" rx="2.4"/><path d="M3 9h18M8 2.5v4M16 2.5v4"/><path d="M7.5 13h2M11 13h2M14.5 13h2M7.5 16.5h2M11 16.5h2"/>',
    users: '<circle cx="9" cy="8" r="3.2"/><path d="M3 20c0-3.2 2.7-5.4 6-5.4s6 2.2 6 5.4"/><path d="M16.5 5.2a3.2 3.2 0 0 1 0 6.1M18 19.6c0-2.2-.8-3.7-2-4.8 3 .3 5 2.3 5 4.8"/>',
    user: '<circle cx="12" cy="8" r="3.6"/><path d="M5 20.5c0-3.6 3.1-6 7-6s7 2.4 7 6"/>',
    scan: '<path d="M4 8V6a2 2 0 0 1 2-2h2M16 4h2a2 2 0 0 1 2 2v2M20 16v2a2 2 0 0 1-2 2h-2M8 20H6a2 2 0 0 1-2-2v-2"/><path d="M4 12h16"/>',
    mic: '<rect x="9" y="3" width="6" height="11" rx="3"/><path d="M5.5 11a6.5 6.5 0 0 0 13 0M12 17.5V21M8.5 21h7"/>',
    monitor: '<rect x="2.5" y="4" width="19" height="13" rx="2"/><path d="M8.5 21h7M12 17v4"/>',
    shield: '<path d="M12 3l7.5 3v5.4c0 4.6-3.1 8.4-7.5 9.6-4.4-1.2-7.5-5-7.5-9.6V6z"/><path d="M8.8 11.8l2.2 2.2 4.2-4.4"/>',
    qr: '<rect x="3.5" y="3.5" width="6" height="6" rx="1.2"/><rect x="14.5" y="3.5" width="6" height="6" rx="1.2"/><rect x="3.5" y="14.5" width="6" height="6" rx="1.2"/><path d="M14.5 14.5h2.5v2.5M20.5 14.5v6h-6M14.5 20.5h.01"/>',
    history: '<path d="M3.5 12a8.5 8.5 0 1 0 2.6-6.1"/><path d="M3.5 4.5V9h4.5"/><path d="M12 7.5V12l3 1.8"/>',
    building: '<path d="M4 21V5.5a1.5 1.5 0 0 1 1.5-1.5h7A1.5 1.5 0 0 1 14 5.5V21"/><path d="M14 9h4.5A1.5 1.5 0 0 1 20 10.5V21M2.5 21h19"/><path d="M7 8h3M7 11.5h3M7 15h3M17 12.5h.01M17 16h.01"/>',
    chart: '<path d="M3.5 20.5h17"/><path d="M6.5 20.5v-6M11 20.5V8M15.5 20.5v-9M20 20.5V5"/>',
    settings: '<circle cx="12" cy="12" r="3"/><path d="M19.4 13a1.7 1.7 0 0 0 .3 1.9l.1.1a2 2 0 1 1-2.8 2.8l-.1-.1a1.7 1.7 0 0 0-2.9 1.2v.3a2 2 0 1 1-4 0v-.2a1.7 1.7 0 0 0-1.1-1.6 1.7 1.7 0 0 0-1.9.3l-.1.1a2 2 0 1 1-2.8-2.8l.1-.1a1.7 1.7 0 0 0-1.2-2.9H3a2 2 0 1 1 0-4h.2a1.7 1.7 0 0 0 1.6-1.1 1.7 1.7 0 0 0-.3-1.9l-.1-.1a2 2 0 1 1 2.8-2.8l.1.1a1.7 1.7 0 0 0 1.9.3H9.5a1.7 1.7 0 0 0 1-1.5V3a2 2 0 1 1 4 0v.2a1.7 1.7 0 0 0 2.9 1.2l.1-.1a2 2 0 1 1 2.8 2.8l-.1.1a1.7 1.7 0 0 0-.3 1.9V10a1.7 1.7 0 0 0 1.5 1H21a2 2 0 1 1 0 4h-.2a1.7 1.7 0 0 0-1.4 1z"/>',
    search: '<circle cx="11" cy="11" r="6.5"/><path d="M20 20l-3.6-3.6"/>',
    bell: '<path d="M18 8.5a6 6 0 1 0-12 0c0 6-2.5 7.5-2.5 7.5h17S18 14.5 18 8.5z"/><path d="M13.7 20a2 2 0 0 1-3.4 0"/>',
    help: '<circle cx="12" cy="12" r="8.5"/><path d="M9.5 9.2a2.6 2.6 0 0 1 5 .9c0 1.8-2.5 2-2.5 3.7"/><path d="M12 16.8h.01"/>',
    down: '<path d="M6 9.5l6 6 6-6"/>',
    right: '<path d="M9.5 6l6 6-6 6"/>',
    arrow: '<path d="M4.5 12h15M13.5 6l6 6-6 6"/>',
    plus: '<path d="M12 5v14M5 12h14"/>',
    check: '<path d="M4.5 12.5l5 5 10-11"/>',
    checkCircle: '<circle cx="12" cy="12" r="8.5"/><path d="M8.2 12.4l2.6 2.6 5-5.4"/>',
    x: '<path d="M6 6l12 12M18 6L6 18"/>',
    upload: '<path d="M12 15.5V4M7 8.5l5-4.5 5 4.5"/><path d="M4.5 15v3.5a2 2 0 0 0 2 2h11a2 2 0 0 0 2-2V15"/>',
    download: '<path d="M12 4v11.5M7 11l5 4.5 5-4.5"/><path d="M4.5 15v3.5a2 2 0 0 0 2 2h11a2 2 0 0 0 2-2V15"/>',
    printer: '<path d="M7 9V3.5h10V9"/><rect x="3.5" y="9" width="17" height="7.5" rx="2"/><path d="M7 14.5h10V21H7z"/>',
    refresh: '<path d="M20 11.5A8 8 0 0 0 6 6.2L3.5 8.5M4 12.5A8 8 0 0 0 18 17.8l2.5-2.3"/><path d="M3.5 4v4.5H8M20.5 20v-4.5H16"/>',
    play: '<path d="M8 5.5l11 6.5-11 6.5z"/>',
    clock: '<circle cx="12" cy="12" r="8.5"/><path d="M12 7.5V12l3 1.8"/>',
    mail: '<rect x="3" y="5" width="18" height="14" rx="2.2"/><path d="M3.5 7l8.5 6 8.5-6"/>',
    seat: '<path d="M6 10V6.5A2.5 2.5 0 0 1 8.5 4h7A2.5 2.5 0 0 1 18 6.5V10"/><path d="M4.5 10h15v6.5a1.5 1.5 0 0 1-1.5 1.5H6a1.5 1.5 0 0 1-1.5-1.5z"/><path d="M6 18v2.5M18 18v2.5"/>',
    more: '<circle cx="5" cy="12" r="1.4"/><circle cx="12" cy="12" r="1.4"/><circle cx="19" cy="12" r="1.4"/>',
    filter: '<path d="M3.5 5.5h17l-6.5 7.6V20l-4 1.5v-8.4z"/>',
    edit: '<path d="M15.5 4.5l4 4M4 20l1-4L16 5a1.8 1.8 0 0 1 2.5 0l.5.5a1.8 1.8 0 0 1 0 2.5L8 19z"/>',
    trash: '<path d="M4.5 6.5h15M9 6.5V4.5h6v2M6 6.5l1 14h10l1-14"/>',
    link: '<path d="M9.5 14.5l5-5"/><path d="M8 11L6 13a3.5 3.5 0 0 0 5 5l2-2M16 13l2-2a3.5 3.5 0 0 0-5-5l-2 2"/>',
    copy: '<rect x="8.5" y="8.5" width="11" height="11" rx="2"/><path d="M5.5 15.5h-1a1.5 1.5 0 0 1-1.5-1.5V4.5A1.5 1.5 0 0 1 4.5 3h9A1.5 1.5 0 0 1 15 4.5v1"/>',
    warn: '<path d="M12 4l9 16H3z"/><path d="M12 10v4M12 17h.01"/>',
    info: '<circle cx="12" cy="12" r="8.5"/><path d="M12 11v5M12 8h.01"/>',
    star: '<path d="M12 3.5l2.6 5.6 6 .7-4.5 4.1 1.3 5.9L12 16.9 6.6 19.8l1.3-5.9L3.4 9.8l6-.7z"/>',
    trophy: '<path d="M8 4h8v5a4 4 0 0 1-8 0z"/><path d="M8 5H5v2a3 3 0 0 0 3 3M16 5h3v2a3 3 0 0 1-3 3M12 13v4M8.5 20h7M10 17h4l.5 3h-5z"/>',
    sparkle: '<path d="M12 3.5l1.9 5.1 5.1 1.9-5.1 1.9L12 17.5l-1.9-5.1L5 10.5l5.1-1.9z"/><path d="M18.5 15.5l.8 2.2 2.2.8-2.2.8-.8 2.2-.8-2.2-2.2-.8 2.2-.8z"/>',
    menu: '<path d="M4 7h16M4 12h16M4 17h16"/>',
    up: '<path d="M12 19V5M6 11l6-6 6 6"/>',
    downArrow: '<path d="M12 5v14M6 13l6 6 6-6"/>',
    external: '<path d="M14 4.5h5.5V10M19 5l-7.5 7.5"/><path d="M18 14v4.5a1.5 1.5 0 0 1-1.5 1.5h-11A1.5 1.5 0 0 1 4 18.5v-11A1.5 1.5 0 0 1 5.5 6H10"/>',
    logout: '<path d="M14.5 4.5H18a1.5 1.5 0 0 1 1.5 1.5v12a1.5 1.5 0 0 1-1.5 1.5h-3.5"/><path d="M10 12h9M16 8.5l3.5 3.5L16 15.5"/><path d="M4 5.5v13"/>',
    flag: '<path d="M5 21V4M5 4h12l-2.5 3.5L17 11H5"/>',
    list: '<path d="M8 6h12M8 12h12M8 18h12M4 6h.01M4 12h.01M4 18h.01"/>',
    dots: '<circle cx="12" cy="5" r="1.3"/><circle cx="12" cy="12" r="1.3"/><circle cx="12" cy="19" r="1.3"/>',
    location: '<path d="M12 21s7-5.5 7-11a7 7 0 1 0-14 0c0 5.5 7 11 7 11z"/><circle cx="12" cy="10" r="2.6"/>',
    heart: '<path d="M12 20s-7-4.4-7-9.4A3.9 3.9 0 0 1 12 7a3.9 3.9 0 0 1 7 3.6C19 15.6 12 20 12 20z"/>'
  };
  const NS = "http://www.w3.org/2000/svg";
  function icSvg(name, cls) {
    const d = P[name] || P.info;
    return '<svg class="' + (cls || "ic") + '" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">' + d + "</svg>";
  }
  window.icSvg = icSvg;
  function hydrate(root) {
    (root || document).querySelectorAll("i[data-ic]").forEach(function (el) {
      const tmp = document.createElement("div");
      tmp.innerHTML = icSvg(el.getAttribute("data-ic"), el.className || "ic");
      const svg = tmp.firstChild;
      if (el.getAttribute("style")) svg.setAttribute("style", el.getAttribute("style"));
      if (el.getAttribute("title")) svg.setAttribute("title", el.getAttribute("title"));
      el.replaceWith(svg);
    });
  }

  /* ---------------- nav config ---------------- */
  const NAV = [
    { label: "工作台", items: [
      { key: "dashboard", label: "数据看板", ic: "grid", href: "dashboard.html" },
      { key: "events", label: "活动管理", ic: "calendar", href: "events.html" },
      { key: "participants", label: "参与者名录", ic: "users", href: "participants.html" }
    ]},
    { label: "现场执行", items: [
      { key: "checkin", label: "签到台", ic: "scan", href: "checkin.html" },
      { key: "stage", label: "舞台控制", ic: "mic", href: "stage.html", badge: "3" },
      { key: "display", label: "现场大屏", ic: "monitor", href: "display.html" }
    ]},
    { label: "运营管理", items: [
      { key: "approvals", label: "重扫审批", ic: "shield", href: "approvals.html", badge: "2", badgeCls: "red" },
      { key: "qr-print", label: "二维码与补发", ic: "qr", href: "qr-print.html" },
      { key: "members", label: "成员与权限", ic: "user", href: "members.html" },
      { key: "audit", label: "审计日志", ic: "history", href: "audit.html" }
    ]},
    { label: "平台", items: [
      { key: "tenants", label: "租户管理", ic: "building", href: "tenants.html" }
    ]}
  ];

  function renderSidebar(activeKey) {
    const el = document.querySelector("[data-sidebar]");
    if (!el) return;
    let h = '<div class="brand"><div class="brand-mark">礼</div><div class="brand-text"><strong>礼序</strong><span>LIXU · Ceremony OS</span></div></div>';
    h += '<nav class="nav">';
    NAV.forEach(function (g) {
      h += '<div class="nav-label">' + g.label + "</div>";
      g.items.forEach(function (it) {
        const on = it.key === activeKey ? " active" : "";
        h += '<a class="nav-item' + on + '" href="' + it.href + '">' + icSvg(it.ic) + "<span>" + it.label + "</span>";
        if (it.badge) h += '<span class="nav-badge ' + (it.badgeCls || "") + '">' + it.badge + "</span>";
        h += "</a>";
      });
    });
    h += "</nav>";
    h += '<div class="sidebar-foot"><div class="side-user"><span class="avatar gold">张</span><div class="su-meta"><b>张明远</b><span>典礼运营 · TENANT_ADMIN</span></div>' + icSvg("down") + "</div></div>";
    el.innerHTML = h;
  }

  function renderTopbar(crumb) {
    const el = document.querySelector("[data-topbar]");
    if (!el) return;
    const parts = (crumb || "").split("/").map(function (s) { return s.trim(); }).filter(Boolean);
    let path = '<span>' + icSvg("grid") + "</span>";
    parts.forEach(function (p, i) {
      path += '<span style="opacity:.5;margin:0 2px">/</span><span' + (i === parts.length - 1 ? ' style="color:var(--ink-2);font-weight:600"' : "") + ">" + p + "</span>";
    });
    el.innerHTML =
      '<div class="crumbs"><div class="path">' + path + '</div></div>' +
      '<div class="top-actions">' +
        '<div class="searchbox">' + icSvg("search") + '<input placeholder="搜索参与者、活动或编号…" aria-label="搜索"><kbd>⌘K</kbd></div>' +
        '<button class="icon-btn" title="帮助">' + icSvg("help") + "</button>" +
        '<button class="icon-btn" title="通知">' + icSvg("bell") + '<span class="dotred"></span></button>' +
        '<div class="user-chip"><span class="avatar gold">张</span><div class="uc-meta"><b>张明远</b><span>运营管理员</span></div>' + icSvg("down") + "</div>" +
      "</div>";
  }

  /* ---------------- charts ---------------- */
  function lineChart(slot) {
    const series = (slot.dataset.series || "10,20,15,30").split(",").map(Number);
    const labels = (slot.dataset.labels || "").split(",").filter(Boolean);
    const W = 640, H = Number(slot.dataset.height || 220), padL = 34, padR = 12, padT = 14, padB = 26;
    const max = Math.max.apply(null, series) * 1.18 || 1;
    const min = 0;
    const x = function (i) { return padL + (W - padL - padR) * (series.length === 1 ? 0.5 : i / (series.length - 1)); };
    const y = function (v) { return padT + (H - padT - padB) * (1 - (v - min) / (max - min)); };
    let g = "";
    const rows = 4;
    for (let r = 0; r <= rows; r++) {
      const yy = padT + (H - padT - padB) * r / rows;
      g += '<line class="grid-line" x1="' + padL + '" y1="' + yy + '" x2="' + (W - padR) + '" y2="' + yy + '"/>';
      g += '<text class="axis" x="' + (padL - 8) + '" y="' + (yy + 3.5) + '" text-anchor="end">' + Math.round(max * (1 - r / rows)) + "</text>";
    }
    let line = "", area = "";
    series.forEach(function (v, i) {
      line += (i ? "L" : "M") + x(i).toFixed(1) + " " + y(v).toFixed(1) + " ";
    });
    area = "M" + x(0).toFixed(1) + " " + y(min).toFixed(1) + " L" + line.slice(1) + " L" + x(series.length - 1).toFixed(1) + " " + y(min).toFixed(1) + " Z";
    let pts = "";
    series.forEach(function (v, i) { pts += '<circle class="pt" cx="' + x(i).toFixed(1) + '" cy="' + y(v).toFixed(1) + '" r="3.6"/>'; });
    let xl = "";
    labels.forEach(function (l, i) { if (i % 1 === 0) xl += '<text class="axis" x="' + x(i).toFixed(1) + '" y="' + (H - 6) + '" text-anchor="middle">' + l + "</text>"; });
    slot.innerHTML = '<svg class="chart" viewBox="0 0 ' + W + " " + H + '" preserveAspectRatio="none">' +
      '<defs><linearGradient id="areaGold" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#C9A463" stop-opacity=".42"/><stop offset="1" stop-color="#C9A463" stop-opacity="0"/></linearGradient></defs>' +
      g + '<path class="area" d="' + area + '"/><path class="line" d="' + line + '"/>' + pts + xl + "</svg>";
  }
  function donutChart(slot) {
    const segs = (slot.dataset.segments || "42:#3B5878,28:#C9A463,18:#8FA6C0,12:#DCC188").split(",").map(function (s) {
      const p = s.split(":"); return { v: Number(p[0]), c: p[1] };
    });
    const total = segs.reduce(function (a, b) { return a + b.v; }, 0) || 1;
    let acc = 0, parts = [];
    segs.forEach(function (s) {
      const from = acc / total * 100;
      acc += s.v;
      const to = acc / total * 100;
      parts.push(s.c + " " + from.toFixed(2) + "% " + to.toFixed(2) + "%");
    });
    const center = slot.dataset.center || "";
    const csub = slot.dataset.csub || "";
    const size = Number(slot.dataset.size || 148);
    slot.innerHTML = '<div class="donut" style="width:' + size + 'px;height:' + size + 'px;background:conic-gradient(' + parts.join(",") + ')">' +
      '<div class="d-hole"></div>' +
      '<div class="d-center"><b>' + center + "</b><span>" + csub + "</span></div></div>";
  }

  /* ---------------- pseudo QR ---------------- */
  function qrSvg(text, size) {
    size = size || 84;
    let seed = 0;
    for (let i = 0; i < text.length; i++) seed = (seed * 31 + text.charCodeAt(i)) >>> 0;
    const n = 21, cell = size / n;
    function rnd() { seed = (seed * 1103515245 + 12345) & 0x7fffffff; return seed / 0x7fffffff; }
    let rects = "";
    const finder = function (fx, fy) {
      let s = '<rect x="' + (fx * cell) + '" y="' + (fy * cell) + '" width="' + (7 * cell) + '" height="' + (7 * cell) + '" fill="#1D2A38"/>';
      s += '<rect x="' + ((fx + 1) * cell) + '" y="' + ((fy + 1) * cell) + '" width="' + (5 * cell) + '" height="' + (5 * cell) + '" fill="#fff"/>';
      s += '<rect x="' + ((fx + 2) * cell) + '" y="' + ((fy + 2) * cell) + '" width="' + (3 * cell) + '" height="' + (3 * cell) + '" fill="#1D2A38"/>';
      return s;
    };
    for (let yy = 0; yy < n; yy++) for (let xx = 0; xx < n; xx++) {
      const inFinder = (xx < 7 && yy < 7) || (xx > n - 8 && yy < 7) || (xx < 7 && yy > n - 8);
      if (inFinder) continue;
      if (rnd() > 0.52) rects += '<rect x="' + (xx * cell).toFixed(2) + '" y="' + (yy * cell).toFixed(2) + '" width="' + cell.toFixed(2) + '" height="' + cell.toFixed(2) + '" fill="#1D2A38"/>';
    }
    return '<svg width="' + size + '" height="' + size + '" viewBox="0 0 ' + size + " " + size + '" shape-rendering="crispEdges"><rect width="' + size + '" height="' + size + '" fill="#fff"/>' + rects + finder(0, 0) + finder(n - 7, 0) + finder(0, n - 7) + "</svg>";
  }
  window.qrSvg = qrSvg;

  /* ---------------- interactions ---------------- */
  function bind() {
    document.addEventListener("click", function (e) {
      const tab = e.target.closest(".chip[data-tab],.role-tab,.auth-check");
      if (tab && tab.classList.contains("chip")) {
        const grp = tab.parentElement;
        grp.querySelectorAll(".chip").forEach(function (c) { c.classList.remove("active"); });
        tab.classList.add("active");
      }
      if (tab && tab.classList.contains("role-tab")) {
        tab.parentElement.querySelectorAll(".role-tab").forEach(function (c) { c.classList.remove("active"); });
        tab.classList.add("active");
      }
      if (tab && tab.classList.contains("auth-check")) tab.classList.toggle("on");
      const sw = e.target.closest(".switch");
      if (sw) sw.classList.toggle("on");
    });
  }

  /* ---------------- boot ---------------- */
  document.addEventListener("DOMContentLoaded", function () {
    renderSidebar(document.body.dataset.nav || "");
    renderTopbar(document.body.dataset.crumb || "");
    hydrate(document);
    document.querySelectorAll("[data-chart='line']").forEach(lineChart);
    document.querySelectorAll("[data-chart='donut']").forEach(donutChart);
    document.querySelectorAll("[data-qr]").forEach(function (el) {
      el.innerHTML = qrSvg(el.getAttribute("data-qr"), Number(el.dataset.size || 84));
    });
    bind();
  });
})();
