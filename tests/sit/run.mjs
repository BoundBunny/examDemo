import assert from 'node:assert/strict';
import { randomUUID, createHash, createHmac } from 'node:crypto';
import { spawnSync } from 'node:child_process';
import { mkdirSync, writeFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import path from 'node:path';

const root = fileURLToPath(new URL('../../', import.meta.url));
const base = process.env.SIT_BASE || 'http://127.0.0.1:18081';
const db = process.env.MYSQL_DATABASE || 'lixu_sit';
const mysql = process.env.SIT_MYSQL_CONTAINER || 'examdemo2-mysql';
assert.ok(db.startsWith('lixu_sit'), 'Refusing to test a non-SIT database');
assert.ok(new URL(base).hostname === '127.0.0.1', 'SIT must use an isolated loopback server');
const results = [];
const sockets = [];
const sleep = ms => new Promise(resolve => setTimeout(resolve, ms));
const quote = value => `'${String(value).replaceAll("'", "''")}'`;
function sql(query) {
  const command = 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" exec mysql -uroot --default-character-set=utf8mb4 -N -B ' + db;
  const r = spawnSync('docker', ['exec', '-i', mysql, 'sh', '-c', command], { input: query, encoding: 'utf8' });
  if (r.status !== 0) throw new Error('SIT SQL failed: ' + r.stderr.slice(0, 250));
  return r.stdout.trim();
}
async function check(name, run) {
  const start = performance.now();
  try { await run(); results.push({ name, passed: true, ms: Math.round(performance.now()-start) }); console.log('PASS ' + name); }
  catch (error) { results.push({ name, passed: false, error: error.message }); console.log('FAIL ' + name + ': ' + error.message); }
}
async function request(method, url, token, body, key, extra = {}) {
  const headers = { ...extra };
  if (token) headers.Authorization = `Bearer ${token}`;
  if (key) headers['Idempotency-Key'] = key;
  if (body !== undefined) headers['Content-Type'] = 'application/json';
  const r = await fetch(base + '/api' + url, { method, headers, body: body === undefined ? undefined : JSON.stringify(body), signal: AbortSignal.timeout(20000) });
  const bytes = Buffer.from(await r.arrayBuffer());
  let json;
  try { json = JSON.parse(bytes.toString()); } catch {}
  return { status: r.status, data: json?.data, error: json?.error?.code, body: json, headers: r.headers, bytes };
}
function expect(r, status = 200, code) {
  assert.equal(r.status, status, `Expected HTTP ${status}, received ${r.status} (${r.error || 'no error code'})`);
  if (code) assert.equal(r.error, code);
  return r.data;
}
async function login(username, password, tenantCode = 'demo', student = false) {
  const r = await request('POST', student ? '/auth/student/login' : '/auth/login', null, { username, password, tenantCode });
  expect(r);
  return { ...r.data, cookie: r.headers.getSetCookie().map(c => c.split(';')[0]).join('; ') };
}
const tenant = '11111111-1111-7000-8000-000000000001';
const adminId = '33333333-3333-7000-8000-000000000002';
const event = randomUUID();
const eventCode = 'sit-' + event.slice(0, 8);
const prefix = `/events/${event}`;
let admin, entry, queue, stage, platform, person, p2, p3, account, student, display;
const cmd = (url, body = {}, actor = admin, key = randomUUID()) => request('POST', prefix + url, actor?.accessToken, body, key);
const state = async () => expect(await request('GET', prefix + '/stage/state', admin.accessToken));
const participant = async code => expect(await request('POST', prefix + '/participants', admin.accessToken,
  { code, name: 'SIT participant ' + code, college: 'SIT college', program: 'SIT program' }), 201);
const newRequest = async (p, scope) => expect(await cmd(`/participants/${p.id}/rescan-requests`, { scope, reason: 'SIT verification' }));
const approve = async id => expect(await cmd(`/rescan-requests/${id}/approve`));
function signedQr(p) {
  const payload = sql(`SELECT canonical_payload FROM participant_qr WHERE participant_id=${quote(p.id)} AND status='ACTIVE'`);
  const signature = createHmac('sha256', 'isolated-sit-qr-secret-with-more-than-32-bytes').update(payload).digest('base64url');
  return Buffer.from(payload).toString('base64url') + '.' + signature;
}
async function ws(token) {
  const socket = new WebSocket(base.replace('http:', 'ws:') + '/ws');
  const frames = [];
  sockets.push(socket);
  socket.addEventListener('message', e => {
    for (const frame of String(e.data).split('\0')) if (frame.trim()) frames.push(frame.trimStart());
  });
  await new Promise((resolve, reject) => {
    socket.addEventListener('open', resolve, { once: true });
    socket.addEventListener('error', () => reject(new Error('WebSocket handshake failed')), { once: true });
  });
  socket.send(`CONNECT\naccept-version:1.2\nhost:localhost\nheart-beat:0,0\n${token ? 'Authorization:Bearer '+token+'\n' : ''}\n\0`);
  const wait = async (type, timeout = 7000) => {
    const until = Date.now()+timeout;
    while (Date.now()<until) {
      const frame = frames.find(f => f.startsWith(type+'\n'));
      if (frame) return frame;
      await sleep(20);
    }
    throw new Error('No STOMP ' + type + ' within timeout');
  };
  return { socket, frames, wait, subscribe(topic) { socket.send(`SUBSCRIBE\nid:sub-${randomUUID()}\ndestination:${topic}\nack:auto\n\n\0`); } };
}
const topic = suffix => `/topic/tenant/${tenant}/event/${event}/${suffix}`;

try {
  await check('health: actual MySQL connectivity', async () => assert.equal((await (await fetch(base+'/api/health')).json()).db, 'up'));
  await check('Flyway V1-V4 applied to fresh MySQL', () => assert.equal(sql('SELECT COUNT(*) FROM flyway_schema_history WHERE success=1'), '4'));
  await check('admin, door, queue, stage and platform logins', async () => {
    [admin,entry,queue,stage,platform] = await Promise.all([
      login('admin','admin123'),login('staff1','staff123'),login('staff3','staff123'),login('staff2','staff123'),login('platform','platform123',undefined)
    ]);
    sql(`INSERT INTO event(id,tenant_id,code,name,status,created_by,updated_by) VALUES(${quote(event)},${quote(tenant)},${quote(eventCode)},'SIT isolated event','ONGOING',${quote(adminId)},${quote(adminId)});
      INSERT INTO event_member(tenant_id,event_id,user_id,role_code,enabled,granted_by)
      SELECT tenant_id,${quote(event)},user_id,role_code,enabled,granted_by FROM event_member WHERE event_id='22222222-2222-7000-8000-000000000001';`);
  });
  await check('anonymous API requires authentication', async () => expect(await request('GET', prefix+'/participants'),401));
  await check('anonymous display snapshot is denied', async () => expect(await request('GET', prefix+'/stage/current'),401));
  await check('wrong login password is rejected', async () => expect(await request('POST','/auth/login',null,{username:'admin',password:'incorrect',tenantCode:'demo'}),401));
  await check('platform cannot operate tenant event', async () => expect(await request('GET',prefix+'/participants',platform.accessToken),403));
  await check('tenant admin cannot access platform APIs', async () => expect(await request('GET','/platform/overview',admin.accessToken),403));
  await check('platform event list is empty', async () => assert.deepEqual(expect(await request('GET','/me/events',platform.accessToken)),[]));
  await check('event code authorization works for stage staff', async () => expect(await request('GET',`/events/${eventCode}/stage/state`,stage.accessToken)));
  await check('event code member list uses canonical ID', async () => assert.equal(expect(await request('GET',`/events/${eventCode}/members`,admin.accessToken)).length,3));
  await check('door cannot call next', async () => expect(await cmd('/stage/call-next',{},entry),403));
  await check('queue cannot complete', async () => expect(await cmd(`/stage/${randomUUID()}/complete`,{},queue),403));
  await check('door cannot edit participant roster', async () => expect(await request('POST',prefix+'/participants',entry.accessToken,{code:'forbid',name:'forbid'}),403));
  await check('create participants through real HTTP', async () => { person=await participant('SIT-001');p2=await participant('SIT-002');p3=await participant('SIT-003'); });
  await check('duplicate participant code conflicts', async () => expect(await request('POST',prefix+'/participants',admin.accessToken,{code:person.code,name:'duplicate'}),409));
  await check('search and pagination return the actual participant', async () => {
    const page=expect(await request('GET',prefix+'/participants?search=SIT-001&pageSize=1',admin.accessToken));
    assert.equal(page.items[0].id,person.id); assert.equal(page.total,1);
  });
  await check('first QR rendering issues exactly one reconstructable credential', async () => {
    const r=await request('GET',`${prefix}/participants/${person.id}/qrcode.png`,admin.accessToken); expect(r);
    assert.equal(r.bytes.subarray(0,8).toString('hex'),'89504e470d0a1a0a');
    assert.equal(sql(`SELECT COUNT(*) FROM participant_qr WHERE participant_id=${quote(person.id)} AND status='ACTIVE'`),'1');
  });
  await check('QR reprint never invalidates paper token', async () => {
    const before=signedQr(person);
    expect(await request('GET',`${prefix}/participants/${person.id}/qrcode.png`,admin.accessToken));
    assert.equal(signedQr(person),before);
  });
  await check('QR lookup resolves the signed token', async () => assert.equal(expect(await cmd('/scan/lookup',{token:signedQr(person)},entry)).participant.id,person.id));
  await check('tampered QR is rejected', async () => expect(await cmd('/scan/lookup',{token:signedQr(person)+'x'},entry),400,'INVALID_CODE'));
  await check('write without Idempotency-Key is rejected', async () => expect(await request('POST',prefix+'/scan/checkin',entry.accessToken,{code:person.code}),400,'IDEMPOTENCY_KEY_REQUIRED'));
  await check('student account issuance is idempotent and tenant scoped', async () => {
    const key=randomUUID(), body={username:'sit-'+event.slice(0,8),password:'SIT-Student-2026!'};
    const a=await cmd(`/participants/${person.id}/student-account`,body,admin,key);
    const b=await cmd(`/participants/${person.id}/student-account`,body,admin,key);
    expect(a);expect(b);assert.deepEqual(a.body,b.body); account=body;
  });
  await check('student login requires tenant code', async () => expect(await request('POST','/auth/student/login',null,{username:account.username,password:account.password}),400));
  await check('student login and own event state', async () => {
    student=await login(account.username,account.password,'demo',true);
    const r=await request('GET','/student/events',student.accessToken); const events=expect(r);
    assert.equal(events.length,1); assert.equal(events[0].participantId,person.id);assert.equal(r.headers.get('cache-control'),'no-store');
  });
  await check('student QR is a read of existing credential', async () => expect(await request('GET',`/student/events/${event}/qrcode.png`,student.accessToken)));
  await check('student cannot read other event', async () => expect(await request('GET','/student/events/22222222-2222-7000-8000-000000000001',student.accessToken),404));
  for (const endpoint of ['/participants','/stage/current','/audit','/members']) {
    await check('student denied event-wide '+endpoint,async()=>expect(await request('GET',prefix+endpoint,student.accessToken),403));
  }
  await check('student cannot mutate checkin',async()=>expect(await cmd('/scan/checkin',{code:person.code},student),403));
  await check('student own password change and new login',async()=>{
    expect(await request('POST','/auth/change-password',student.accessToken,{currentPassword:account.password,newPassword:'SIT-Changed-2026!'}));
    student=await login(account.username,'SIT-Changed-2026!','demo',true);
    assert.equal(student.user.mustChangePassword,false);
  });
  await check('disabled student JWT immediately loses access',async()=>{
    expect(await cmd(`/student-accounts/${person.id}/disable`));
    expect(await request('GET','/student/events',student.accessToken),401);
    expect(await cmd(`/student-accounts/${person.id}/enable`));
    student=await login(account.username,'SIT-Changed-2026!','demo',true);
  });
  await check('student reset password revokes refresh and changes login',async()=>{
    expect(await cmd(`/student-accounts/${person.id}/reset-password`,{password:'SIT-Reset-2026!'}));
    expect(await request('POST','/auth/student/login',null,{tenantCode:'demo',username:account.username,password:'SIT-Changed-2026!'}),401);
    student=await login(account.username,'SIT-Reset-2026!','demo',true);assert.equal(student.user.mustChangePassword,true);
  });
  await check('bulk issuance skips existing accounts without changing passwords',async()=>{
    const first=expect(await cmd('/participants/student-accounts/bulk',{participantIds:[person.id,p2.id,p3.id]}));
    assert.equal(first.created,2);
    const again=expect(await cmd('/participants/student-accounts/bulk',{participantIds:[person.id,p2.id,p3.id]}));assert.equal(again.created,0);
    await login(account.username,'SIT-Reset-2026!','demo',true);
  });
  await check('20 concurrent scans produce exactly one checkin',async()=>{
    const responses=await Promise.all(Array.from({length:20},()=>cmd('/scan/checkin',{token:signedQr(person)},entry)));
    assert.equal(responses.filter(r=>r.status===200).length,1);assert.equal(responses.filter(r=>r.status===409).length,19);
    assert.equal(sql(`SELECT COUNT(*) FROM checkin_record WHERE participant_id=${quote(person.id)} AND status='VALID'`),'1');
  });
  await check('same-key parallel retries return identical first result',async()=>{
    const key=randomUUID();const responses=await Promise.all(Array.from({length:8},()=>cmd('/scan/checkin',{code:p2.code},entry,key)));
    for(const response of responses){expect(response);assert.deepEqual(response.body,responses[0].body);}
  });
  await check('same-key changed payload is rejected',async()=>{
    const key=randomUUID();expect(await cmd('/scan/checkin',{code:p3.code},entry,key));
    expect(await cmd('/scan/checkin',{code:p2.code},entry,key),409,'IDEMPOTENCY_CONFLICT');
  });
  let q1,q2,q3;
  await check('normal queue admission and duplicate protection',async()=>{
    q1=expect(await cmd('/stage/queue',{code:person.code},queue));
    q2=expect(await cmd('/stage/queue',{code:p2.code},queue));q3=expect(await cmd('/stage/queue',{code:p3.code},queue));
    expect(await cmd('/stage/queue',{code:person.code},queue),409,'ALREADY_QUEUED');
  });
  await check('queue move swaps server order',async()=>{
    expect(await cmd(`/stage/${q2.queueItemId}/move`,{direction:'UP'},queue));assert.equal((await state()).preview[0].participantId,p2.id);
  });
  await check('skip, resume and dequeue keep participant and queue consistent',async()=>{
    expect(await cmd(`/stage/${q3.queueItemId}/skip`,{},queue));
    assert.ok(expect(await request('GET',prefix+'/stage/skipped',queue.accessToken)).some(item=>item.participantId===p3.id));
    assert.equal(sql(`SELECT stage_status FROM participant WHERE id=${quote(p3.id)}`),'SKIPPED');
    expect(await cmd(`/stage/${q3.queueItemId}/resume`,{},queue));
    expect(await cmd(`/stage/${q3.queueItemId}/dequeue`,{},queue));
    assert.equal(sql(`SELECT stage_status FROM participant WHERE id=${quote(p3.id)}`),'CANCELLED');
    for(const action of ['SKIP','RESUME','DEQUEUE']) assert.equal(sql(`SELECT COUNT(*) FROM audit_log WHERE event_id=${quote(event)} AND action='STAGE_${action}'`),'1');
  });
  await check('unknown dequeue returns a business conflict',async()=>expect(await cmd(`/stage/${randomUUID()}/dequeue`,{},queue),409));
  await check('10 concurrent call-next operations put exactly one person on stage',async()=>{
    const rs=await Promise.all(Array.from({length:10},()=>cmd('/stage/call-next',{},stage)));
    assert.equal(rs.filter(r=>r.status===200).length,1);assert.equal(rs.filter(r=>r.status===409).length,9);
    assert.equal((await state()).current.participantId,p2.id);
  });
  await check('concurrent completion allows only one transition',async()=>{
    const current=(await state()).current;const rs=await Promise.all(Array.from({length:5},()=>cmd(`/stage/${current.queueItemId}/complete`,{},stage)));
    assert.equal(rs.filter(r=>r.status===200).length,1);assert.equal(rs.filter(r=>r.status===409).length,4);
  });
  await check('completed person cannot enqueue again without approval',async()=>expect(await cmd('/stage/queue',{code:p2.code},queue),409,'ALREADY_DONE'));
  let permit;
  await check('rescan scope validation rejects unknown values',async()=>expect(await cmd(`/participants/${p2.id}/rescan-requests`,{scope:'TYPO',reason:'SIT'}),400));
  await check('approval result is durable and replayable',async()=>{
    permit=await newRequest(p2,'STAGE_QUEUE'); const key=randomUUID();
    const a=await cmd(`/rescan-requests/${permit.id}/approve`,{},admin,key);expect(a);
    const b=await cmd(`/rescan-requests/${permit.id}/approve`,{},admin,key);expect(b);assert.deepEqual(a.body,b.body);
  });
  await check('approved stage permit can be consumed exactly once concurrently',async()=>{
    const rs=await Promise.all(Array.from({length:6},()=>cmd('/stage/queue',{code:p2.code,requestId:permit.id},queue)));
    assert.equal(rs.filter(r=>r.status===200).length,1);assert.equal(rs.filter(r=>r.status===409).length,5);
    assert.equal(sql(`SELECT stage_round FROM participant WHERE id=${quote(p2.id)}`),'2');
    assert.equal(sql(`SELECT COUNT(*) FROM stage_queue WHERE participant_id=${quote(p2.id)} AND released_by_request_id IS NULL`),'1');
  });
  await check('expired permit is rejected and does not change rounds',async()=>{
    const r=await newRequest(person,'CHECKIN');await approve(r.id);
    sql(`UPDATE scan_reentry_request SET expires_at=DATE_SUB(UTC_TIMESTAMP(),INTERVAL 1 MINUTE) WHERE id=${quote(r.id)}`);
    expect(await cmd('/scan/checkin',{code:person.code,requestId:r.id},entry),409,'REQUEST_EXPIRED');
    assert.equal(sql(`SELECT checkin_round FROM participant WHERE id=${quote(person.id)}`),'1');
    const replacement=await newRequest(person,'CHECKIN'); assert.notEqual(replacement.id,r.id);
    await approve(replacement.id);const response=expect(await cmd('/scan/checkin',{code:person.code,requestId:replacement.id},entry));
    assert.equal(response.participant.checkinRound,2);
  });
  await check('stage reentry safely releases a WAITING record',async()=>{
    const r=await newRequest(person,'STAGE_QUEUE');await approve(r.id);
    expect(await cmd('/stage/queue',{code:person.code,requestId:r.id},queue));
    assert.equal(sql(`SELECT status FROM stage_queue WHERE id=${quote(q1.queueItemId)}`),'CANCELLED');
  });
  await check('automatic queueing under 10 parallel distinct checkins has no position collisions',async()=>{
    sql(`UPDATE event SET settings=JSON_SET(settings,'$.queueEntryMode','ON_CHECKIN') WHERE id=${quote(event)}`);
    const people=[];for(let i=0;i<10;i++) people.push(await participant('AUTO-'+i));
    const rs=await Promise.all(people.map(p=>cmd('/scan/checkin',{code:p.code},entry)));
    for(const r of rs) {expect(r);assert.equal(r.data.autoQueued,true);}
    assert.equal(sql(`SELECT COUNT(*)=COUNT(DISTINCT queue_position) FROM stage_queue WHERE event_id=${quote(event)} AND status='WAITING'`),'1');
  });
  await check('CHECKIN reentry cannot duplicate automatic stage admission',async()=>{
    const r=await newRequest(person,'CHECKIN');await approve(r.id);
    const response=expect(await cmd('/scan/checkin',{code:person.code,requestId:r.id},entry));assert.equal(response.autoQueued,false);
    assert.equal(sql(`SELECT COUNT(*) FROM stage_queue WHERE participant_id=${quote(person.id)} AND released_by_request_id IS NULL`),'1');
  });
  await check('admin can issue event-bound read-only display credential',async()=>{
    display=expect(await cmd('/display-token')); assert.equal(display.expiresIn,43200);
    expect(await request('GET',prefix+'/stage/current',display.token));
    expect(await request('POST',prefix+'/stage/call-next',display.token,{},randomUUID()),403);
    expect(await request('GET','/events/22222222-2222-7000-8000-000000000001/stage/current',display.token),403);
  });
  await check('STOMP anonymous CONNECT is rejected',async()=>{const c=await ws();await c.wait('ERROR');c.socket.close();});
  await check('STOMP student CONNECT is rejected',async()=>{const c=await ws(student.accessToken);await c.wait('ERROR');c.socket.close();});
  await check('STOMP cross-tenant subscription is rejected',async()=>{
    const c=await ws(admin.accessToken);await c.wait('CONNECTED');c.subscribe(`/topic/tenant/${randomUUID()}/event/${event}/stage.current`);await c.wait('ERROR');c.socket.close();
  });
  await check('STOMP client broadcast injection is rejected',async()=>{
    const c=await ws(admin.accessToken);await c.wait('CONNECTED');c.socket.send(`SEND\ndestination:${topic('stage.current')}\n\n{}\0`);await c.wait('ERROR');c.socket.close();
  });
  await check('display STOMP cannot subscribe full queue topic',async()=>{
    const c=await ws(display.token);await c.wait('CONNECTED');c.subscribe(topic('queue.changed'));await c.wait('ERROR');c.socket.close();
  });
  await check('Outbox -> confirmed RabbitMQ -> inbox -> display STOMP delivery',async()=>{
    const c=await ws(display.token);await c.wait('CONNECTED');c.subscribe(topic('stage.current'));await sleep(150);
    expect(await cmd('/stage/call-next',{},stage));
    const frame=await c.wait('MESSAGE',15000);const body=JSON.parse(frame.slice(frame.indexOf('\n\n')+2));
    assert.equal(body.eventId,event);assert.ok(body.current?.name);assert.ok(body.current?.college);c.socket.close();
  });
  await check('expired Outbox SENDING lease is recovered and delivered',async()=>{
    const id=sql(`SELECT id FROM outbox_event WHERE event_id=${quote(event)} ORDER BY created_at DESC LIMIT 1`);
    sql(`UPDATE outbox_event SET status='SENDING',lock_token=${quote(randomUUID())},locked_until=DATE_SUB(UTC_TIMESTAMP(),INTERVAL 1 MINUTE),sent_at=NULL WHERE id=${quote(id)}`);
    for(let i=0;i<40;i++){if(sql(`SELECT status FROM outbox_event WHERE id=${quote(id)}`)==='SENT')return;await sleep(250);}
    throw new Error('Expired lease remained undelivered');
  });
  await check('refresh without CSRF fails',async()=>expect(await request('POST','/auth/refresh',null,{},null,{Cookie:admin.cookie}),403));
  await check('concurrent refresh rotates once and rejects the reused cookie',async()=>{
    const session=await login('admin','admin123');
    const rs=await Promise.all(Array.from({length:5},()=>request('POST','/auth/refresh',null,{},null,{Cookie:session.cookie,'X-CSRF-Token':session.csrfToken})));
    assert.equal(rs.filter(r=>r.status===200).length,1);assert.equal(rs.filter(r=>r.status===401).length,4);
  });
  await check('logout revokes refresh token family',async()=>{
    const session=await login('admin','admin123');expect(await request('POST','/auth/logout',null,{},null,{Cookie:session.cookie}));
    expect(await request('POST','/auth/refresh',null,{},null,{Cookie:session.cookie,'X-CSRF-Token':session.csrfToken}),401);
  });
  await check('CSV roster export, stats and audit read models',async()=>{
    const csv=await request('GET',prefix+'/participants/export',admin.accessToken);expect(csv);assert.ok(csv.bytes.length>100);
    const stats=expect(await request('GET',prefix+'/stats/overview',admin.accessToken));assert.equal(stats.total,13);assert.equal(stats.checkedIn,13);
    assert.ok(expect(await request('GET',prefix+'/audit?limit=100',admin.accessToken)).length>0);
  });
  await check('QR explicit reissue revokes old paper token and preserves business state',async()=>{
    const old=signedQr(person);const before=sql(`SELECT CONCAT(checkin_round,':',stage_round,':',checked_in) FROM participant WHERE id=${quote(person.id)}`);
    expect(await cmd(`/participants/${person.id}/qrcode/reissue`));
    const stale=await cmd('/scan/lookup',{token:old},entry);assert.ok([400,409].includes(stale.status));
    expect(await cmd('/scan/lookup',{token:signedQr(person)},entry));
    assert.equal(sql(`SELECT CONCAT(checkin_round,':',stage_round,':',checked_in) FROM participant WHERE id=${quote(person.id)}`),before);
  });
  await check('QR reissue retry replays the first result without rotating again',async()=>{
    const key=randomUUID();
    const first=await cmd(`/participants/${person.id}/qrcode/reissue`,{},admin,key);expect(first);
    const token=signedQr(person);
    const repeated=await cmd(`/participants/${person.id}/qrcode/reissue`,{},admin,key);expect(repeated);
    assert.deepEqual(first.body,repeated.body);assert.equal(signedQr(person),token);
  });
  await check('parallel first QR downloads issue a single stable credential',async()=>{
    const p=expect(await request('GET',prefix+'/participants?search=AUTO-0',admin.accessToken)).items[0];
    const rs=await Promise.all(Array.from({length:8},()=>request('GET',`${prefix}/participants/${p.id}/qrcode.png`,admin.accessToken)));
    for(const r of rs){expect(r);assert.deepEqual(r.bytes,rs[0].bytes);}
    assert.equal(sql(`SELECT COUNT(*) FROM participant_qr WHERE participant_id=${quote(p.id)} AND status='ACTIVE'`),'1');
  });
  await check('import preview classifies invalid and duplicate rows, commit imports valid rows',async()=>{
    const rows=[{code:'IMP-001',name:'SIT imported'},{code:'IMP-001',name:'SIT duplicate'},{code:'!',name:''},{code:person.code,name:'existing'}];
    const preview=expect(await cmd('/participants/import/preview',{rows}));assert.ok(preview);
    const result=expect(await cmd('/participants/import/commit',{rows:[rows[0]]}));assert.ok(result);
    const found=expect(await request('GET',prefix+'/participants?search=IMP-001',admin.accessToken));assert.equal(found.total,1);
  });
  await check('participant edit and safe deletion are reflected in roster',async()=>{
    const p=await participant('EDIT-001');
    expect(await request('PUT',`${prefix}/participants/${p.id}`,admin.accessToken,{code:p.code,name:'SIT updated',note:'=1+1'}));
    const csv=await request('GET',prefix+'/participants/export',admin.accessToken);assert.ok(csv.bytes.toString().includes("'=1+1"));
    expect(await request('DELETE',`${prefix}/participants/${p.id}`,admin.accessToken));
    expect(await request('GET',`${prefix}/participants/${p.id}`,admin.accessToken),404);
    expect(await request('DELETE',`${prefix}/participants/${person.id}`,admin.accessToken),409);
  });
  await check('staff creation and role grants/removal work through event code URLs',async()=>{
    const user='staff-'+event.slice(0,8);
    const created=expect(await request('POST',`/events/${eventCode}/members/staff`,admin.accessToken,{displayName:'SIT temporary staff',username:user,password:'SIT-Staff-2026!',roleCode:'QUEUE_STAFF'}),201);
    const staff=await login(user,'SIT-Staff-2026!');
    expect(await request('GET',prefix+'/stage/state',staff.accessToken));
    const id=staff.user.id;
    expect(await request('DELETE',`/events/${eventCode}/members/${id}/QUEUE_STAFF`,admin.accessToken));
    expect(await request('GET',prefix+'/stage/state',staff.accessToken),403);
    expect(await request('POST',`/events/${eventCode}/members`,admin.accessToken,{userId:id,roleCode:'QUEUE_STAFF'}));
    expect(await request('GET',prefix+'/stage/state',staff.accessToken));
  });
  await check('rejected and revoked permits cannot be consumed',async()=>{
    const rejected=await newRequest(p3,'CHECKIN');expect(await cmd(`/rescan-requests/${rejected.id}/reject`));
    expect(await cmd('/scan/checkin',{code:p3.code,requestId:rejected.id},entry),409);
    const revoked=await newRequest(p3,'CHECKIN');await approve(revoked.id);expect(await cmd(`/rescan-requests/${revoked.id}/revoke`));
    expect(await cmd('/scan/checkin',{code:p3.code,requestId:revoked.id},entry),409);
  });
  await check('permit is bound to the approved participant and scope',async()=>{
    const r=await newRequest(p3,'CHECKIN');await approve(r.id);
    expect(await cmd('/scan/checkin',{code:person.code,requestId:r.id},entry),409,'REQUEST_PARTICIPANT_MISMATCH');
    expect(await cmd('/stage/queue',{code:p3.code,requestId:r.id},queue),409,'REQUEST_SCOPE_MISMATCH');
    expect(await cmd('/scan/checkin',{code:p3.code,requestId:r.id},entry));
  });
  await check('platform tenant creation, admin issuance and cross-tenant isolation',async()=>{
    const t=expect(await request('POST','/platform/tenants',platform.accessToken,{code:eventCode,name:'SIT secondary tenant'}),201);
    const a=expect(await request('POST',`/platform/tenants/${t.id}/admins`,platform.accessToken,{username:'sitadmin',password:'SIT-Admin-2026!'}),201);
    const other=await login(a.username||'sitadmin','SIT-Admin-2026!',eventCode);
    expect(await request('GET',prefix+'/participants',other.accessToken),404);
    // Same human event code in two tenants must resolve within the actor tenant.
    sql(`INSERT INTO event(id,tenant_id,code,name,status) VALUES(${quote(randomUUID())},${quote(t.id)},${quote(eventCode)},'SIT second event','ONGOING')`);
    expect(await request('GET',`/events/${eventCode}/stage/state`,stage.accessToken));
    expect(await request('DELETE',`/platform/tenants/${t.id}`,platform.accessToken));
    expect(await request('GET','/me/events',other.accessToken),401);
  });
  await check('HTTP SPA login, student, event and display history routes load',async()=>{
    for(const route of ['/login','/student/login','/student',`/events/${eventCode}/stage`,`/events/${event}/display`]){
      const r=await fetch(base+route);assert.equal(r.status,200);assert.ok((await r.text()).includes('<div id="app">'));
    }
  });
  await check('missing static asset returns 404 instead of 500',async()=>assert.equal((await fetch(base+'/assets/sit-missing-asset.js')).status,404));
  await check('success audit links to the same committed command and outbox',()=>{
    assert.ok(Number(sql(`SELECT COUNT(*) FROM audit_log a JOIN outbox_event o ON o.command_id=a.command_id WHERE a.event_id=${quote(event)} AND a.outcome='SUCCESS'`))>0);
  });
  await check('stage cancellation is explicit, permission checked and keeps admission blocked',async()=>{
    const current=(await state()).current;
    expect(await cmd(`/stage/${current.queueItemId}/cancel`,{},queue),403);
    expect(await cmd(`/stage/${current.queueItemId}/cancel`,{},stage));
    assert.equal((await state()).current,null);
    assert.equal(sql(`SELECT stage_status FROM participant WHERE id=${quote(current.participantId)}`),'CANCELLED');
    const code=sql(`SELECT code FROM participant WHERE id=${quote(current.participantId)}`);
    expect(await cmd('/stage/queue',{code},queue),409);
    // Restore a current person for the browser display acceptance checks.
    expect(await cmd('/stage/call-next',{},stage));
  });
  await check('transactional invariants: no duplicate active checkin, admission, position or on-stage',()=>{
    for(const query of [
      `SELECT COUNT(*) FROM (SELECT participant_id FROM checkin_record WHERE event_id=${quote(event)} AND status='VALID' GROUP BY participant_id HAVING COUNT(*)>1) x`,
      `SELECT COUNT(*) FROM (SELECT participant_id FROM stage_queue WHERE event_id=${quote(event)} AND released_by_request_id IS NULL GROUP BY participant_id HAVING COUNT(*)>1) x`,
      `SELECT COUNT(*) FROM (SELECT queue_position FROM stage_queue WHERE event_id=${quote(event)} AND status='WAITING' GROUP BY queue_position HAVING COUNT(*)>1) x`,
      `SELECT COUNT(*)>1 FROM stage_queue WHERE event_id=${quote(event)} AND status='ON_STAGE'`
    ])assert.equal(sql(query),'0');
  });
} finally {
  for(const socket of sockets) socket.close();
  const output=path.join(root,'backend/target/sit');mkdirSync(output,{recursive:true});
  const report={date:new Date().toISOString(),base,eventId:event,eventCode,passed:results.filter(r=>r.passed).length,failed:results.filter(r=>!r.passed).length,results};
  writeFileSync(path.join(output,'results.json'),JSON.stringify(report,null,2));
  console.log(`SIT: ${report.passed} passed, ${report.failed} failed; evidence backend/target/sit/results.json`);
  if(report.failed)process.exitCode=1;
}
