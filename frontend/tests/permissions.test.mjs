import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import vm from 'node:vm';
import ts from 'typescript';

// Execute the real policy with isolated auth/event stores; no DOM or server needed.
const source = fs.readFileSync(new URL('../src/utils/permissions.ts', import.meta.url), 'utf8');
const compiled = ts.transpileModule(source, { compilerOptions: { module: ts.ModuleKind.CommonJS, target: ts.ScriptTarget.ES2022 } }).outputText;
const all = ['dashboard', 'events', 'participants', 'checkin', 'stage', 'stage-entry', 'display', 'approvals', 'qr-print', 'student-accounts', 'members', 'audit', 'platform-overview', 'tenants', 'platform-audit', 'platform-accounts'];
const tenant = all.slice(0, 12);
const platform = all.slice(12);
function setup(sysRole = 'EVENT_STAFF', roles = ['ENTRY_STAFF']) {
  const event = { id: 'e1', code: 'GRAD-2026', roleCode: roles[0] };
  const authState = { user: sysRole ? { sysRole } : null, events: [event], memberships: roles.map(roleCode => ({ eventId: 'e1', roleCode })) };
  const eventState = { selectedId: 'e1' };
  const exports = {};
  vm.runInNewContext(compiled, { exports, require: name => {
    if (name === '../stores/auth') return { authState };
    if (name === '../stores/events') return { eventState };
    throw new Error('Unexpected import: ' + name);
  } });
  return { ...exports, authState, eventState, visible: id => all.filter(key => exports.canAccessNav(key, id)) };
}

for (const [role, roles, expected, label] of [
  ['PLATFORM_ADMIN', [], platform, '平台管理员'],
  ['TENANT_ADMIN', [], tenant, '院校管理员'],
  ['EVENT_STAFF', ['ENTRY_STAFF'], ['dashboard', 'participants', 'checkin', 'stage-entry'], '签到工作人员'],
  ['EVENT_STAFF', ['QUEUE_STAFF'], ['dashboard', 'participants', 'stage', 'stage-entry'], '队列工作人员'],
  ['EVENT_STAFF', ['STAGE_STAFF'], ['dashboard', 'participants', 'stage', 'display'], '舞台工作人员'],
  ['STUDENT', [], [], '学生'],
  ['DISPLAY', [], [], '大屏设备'],
]) test(`${label}: exact page permissions`, () => {
  const state = setup(role, roles);
  assert.deepEqual(state.visible('e1'), expected);
  assert.equal(state.currentRoleLabel('e1'), label);
});

test('Guest, unknown roles and unregistered keys fail closed', () => {
  for (const role of ['', 'CUSTOM_ROLE', 'ENTRY_STAFF']) assert.deepEqual(setup(role).visible(), []);
  for (const role of ['PLATFORM_ADMIN', 'TENANT_ADMIN', 'EVENT_STAFF']) assert.equal(setup(role).canAccessNav('unknown'), false);
});
test('Multiple assignments merge and deduplicate without admin privileges', () => {
  const s = setup('EVENT_STAFF', ['ENTRY_STAFF', 'QUEUE_STAFF', 'STAGE_STAFF', 'QUEUE_STAFF']);
  assert.deepEqual(s.visible(), ['dashboard', 'participants', 'checkin', 'stage', 'stage-entry', 'display']);
  assert.equal(s.currentRoleLabel(), '签到工作人员 / 队列工作人员 / 舞台工作人员');
});
test('Event codes and UUIDs resolve to the same role set', () => {
  const s = setup();
  assert.deepEqual(s.visible('GRAD-2026'), s.visible('e1'));
});
test('Unknown event never falls back to selected event privileges', () => {
  const s = setup();
  assert.deepEqual(s.visible('NOT-MY-EVENT'), ['dashboard']);
});
test('Switching events uses each event assignment independently', () => {
  const s = setup();
  s.authState.events.push({ id: 'e2', code: 'OTHER', roleCode: 'STAGE_STAFF' });
  s.authState.memberships.push({ eventId: 'e2', roleCode: 'STAGE_STAFF' });
  s.eventState.selectedId = 'e2';
  assert.equal(s.canAccessNav('checkin'), false);
  assert.equal(s.canAccessNav('display'), true);
  assert.equal(s.canAccessNav('checkin', 'e1'), true);
  assert.equal(s.canAccessNav('display', 'e1'), false);
});
test('Full membership list takes precedence over summary role', () => {
  const s = setup();
  s.authState.events[0].roleCode = 'STAGE_STAFF';
  assert.equal(s.canAccessNav('display'), false);
  assert.equal(s.canAccessNav('checkin'), true);
});
test('Summary-only session supports known event role, never TENANT_ADMIN elevation', () => {
  const s = setup();
  s.authState.memberships = [];
  assert.equal(s.canAccessNav('checkin'), true);
  s.authState.events[0].roleCode = 'TENANT_ADMIN';
  assert.equal(s.canAccessNav('checkin'), false);
  assert.equal(s.canAccessNav('members'), false);
});
test('Staff without assigned events sees only empty dashboard', () => {
  const s = setup();
  s.authState.events = []; s.authState.memberships = []; s.eventState.selectedId = null;
  assert.deepEqual(s.visible(), ['dashboard']);
  assert.equal(s.currentRoleLabel(), '未分配岗位');
});
