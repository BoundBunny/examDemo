#!/usr/bin/env node
// 轻量扫描压测：登录 -> 取参与者 -> 以目标 QPS 调用 scan/lookup（只读路径）
// 用法: node scripts/loadtest.mjs [durationSec] [targetQps]
// 环境变量: BASE_URL, USERNAME, PASSWORD

const BASE = process.env.BASE_URL || 'http://127.0.0.1:8080';
// 注意：Windows 自带 USERNAME 环境变量，不能用作账号，故使用 LIXU_USER
const USER = process.env.LIXU_USER || process.env.USER_NAME || 'admin';
const PASS = process.env.LIXU_PASS || process.env.PASSWORD || 'admin123';
const durationSec = Number(process.argv[2] || 30);
const targetQps = Number(process.argv[3] || 30);

function percentile(sorted, p) {
  if (!sorted.length) return 0;
  const idx = Math.min(sorted.length - 1, Math.floor((p / 100) * sorted.length));
  return sorted[idx];
}

async function login() {
  const res = await fetch(`${BASE}/api/auth/login`, {
    method: 'POST',
    headers: { 'content-type': 'application/json' },
    body: JSON.stringify({ username: USER, password: PASS }),
  });
  if (!res.ok) throw new Error(`login failed ${res.status}: ${await res.text()}`);
  const body = await res.json();
  return body.data.accessToken;
}

async function pickEventAndCodes(token) {
  const headers = { authorization: `Bearer ${token}` };
  const ev = await (await fetch(`${BASE}/api/me/events`, { headers })).json();
  const event = ev.data[0];
  const list = await (await fetch(`${BASE}/api/events/${event.id}/participants?pageSize=200`, { headers })).json();
  return { eventId: event.id, codes: list.data.items.map((p) => p.code) };
}

async function main() {
  const token = await login();
  const { eventId, codes } = await pickEventAndCodes(token);
  console.log(JSON.stringify({ base: BASE, eventId, codes: codes.length, durationSec, targetQps }));

  const latencies = [];
  const statuses = new Map();
  const total = targetQps * durationSec;
  let sent = 0;
  const startedAt = Date.now();

  async function one(i) {
    const code = codes[i % codes.length];
    const t0 = performance.now();
    try {
      const res = await fetch(`${BASE}/api/events/${eventId}/scan/lookup`, {
        method: 'POST',
        headers: { authorization: `Bearer ${token}`, 'content-type': 'application/json' },
        body: JSON.stringify({ code }),
      });
      await res.arrayBuffer();
      latencies.push(performance.now() - t0);
      statuses.set(res.status, (statuses.get(res.status) || 0) + 1);
    } catch (e) {
      latencies.push(performance.now() - t0);
      statuses.set('ERR', (statuses.get('ERR') || 0) + 1);
    }
  }

  // 20 个并发 worker + 匀速令牌，避免瞬时洪峰
  const workerCount = 20;
  let next = 0;
  async function worker() {
    while (true) {
      const i = next++;
      if (i >= total) return;
      const due = startedAt + (i * 1000) / targetQps;
      const wait = due - Date.now();
      if (wait > 0) await new Promise((r) => setTimeout(r, wait));
      await one(i);
      sent++;
      if (sent % 300 === 0) {
        console.log(`progress ${sent}/${total} elapsed=${((Date.now() - startedAt) / 1000).toFixed(1)}s`);
      }
    }
  }

  await Promise.all(Array.from({ length: workerCount }, worker));
  latencies.sort((a, b) => a - b);
  const wall = (Date.now() - startedAt) / 1000;
  const result = {
    sent,
    wallSec: Number(wall.toFixed(2)),
    achievedQps: Number((sent / wall).toFixed(1)),
    p50ms: Number(percentile(latencies, 50).toFixed(1)),
    p95ms: Number(percentile(latencies, 95).toFixed(1)),
    p99ms: Number(percentile(latencies, 99).toFixed(1)),
    maxMs: Number(Math.max(...latencies).toFixed(1)),
    statuses: Object.fromEntries(statuses),
  };
  console.log('RESULT ' + JSON.stringify(result));
  const bad = [...statuses.keys()].filter((s) => s !== 200 && s !== 404);
  process.exitCode = bad.length ? 1 : 0;
}

main().catch((e) => {
  console.error('LOADTEST FAILED', e);
  process.exit(2);
});
