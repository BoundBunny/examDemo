import assert from 'node:assert/strict';
import { readFileSync,writeFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { spawnSync } from 'node:child_process';
import { randomUUID } from 'node:crypto';
import path from 'node:path';
const root=fileURLToPath(new URL('../../',import.meta.url));
const output=path.join(root,'backend/target/sit');
const config=JSON.parse(readFileSync(path.join(output,'config.local.json'),'utf8').replace(/^\uFEFF/,''));
assert.equal(config.sharedContainers, false, 'Broker outage tests are disabled: the project reuses its existing containers. Do not stop a shared broker for fault injection.');
const previous=JSON.parse(readFileSync(path.join(output,'results.json'),'utf8'));
const base=process.env.SIT_BASE||previous.base;
assert.equal(new URL(base).hostname,'127.0.0.1');
const results=[];const sleep=ms=>new Promise(r=>setTimeout(r,ms));
let latency;
const event=previous.eventId;
function sql(query){const r=spawnSync('docker',['exec','-i','examdemo2-sit-mysql','sh','-c','MYSQL_PWD="$MYSQL_ROOT_PASSWORD" exec mysql -uroot -N -B lixu_sit'],{input:query,encoding:'utf8'});assert.equal(r.status,0,r.stderr);return r.stdout.trim();}
function docker(...args){const r=spawnSync('docker',args,{encoding:'utf8',timeout:30000});assert.equal(r.status,0,'SIT container command failed');return r.stdout;}
async function check(name,run){try{await run();results.push({name,passed:true});console.log('PASS '+name);}catch(error){results.push({name,passed:false,error:error.message});console.log('FAIL '+name+': '+error.message);}}
async function api(url,body,token){const start=performance.now();const r=await fetch(base+'/api'+url,{method:body===undefined?'GET':'POST',headers:{'Content-Type':'application/json','Idempotency-Key':randomUUID(),...(token?{Authorization:'Bearer '+token}:{})},body:body===undefined?undefined:JSON.stringify(body),signal:AbortSignal.timeout(15000)});const json=await r.json();return {status:r.status,...json,ms:performance.now()-start};}
const admin=(await api('/auth/login',{tenantCode:'demo',username:'admin',password:'admin123'})).data;
const management=`http://127.0.0.1:${config.mqManagementPort}/api`;
async function mq(url,method='GET',body){const r=await fetch(management+url,{method,headers:{Authorization:'Basic '+Buffer.from('sit:'+config.mqPassword).toString('base64'),'Content-Type':'application/json'},body:body?JSON.stringify(body):undefined,signal:AbortSignal.timeout(3000)});assert.ok(r.ok,'SIT broker management HTTP '+r.status);return r.status===204?null:r.json();}
let stopped=false;
try{
  await check('broker outage: database checkin succeeds while RabbitMQ is stopped',async()=>{
    const code='FAIL-'+randomUUID().slice(0,8);
    const created=await api(`/events/${event}/participants`,{code,name:'SIT broker outage'},admin.accessToken);assert.equal(created.status,201);
    docker('stop','-t','5','examdemo2-sit-rabbitmq');stopped=true;
    const result=await api(`/events/${event}/scan/checkin`,{code},admin.accessToken);assert.equal(result.status,200);assert.ok(result.ms<1500,'Checkin blocked on broker: '+result.ms);
    assert.equal(sql(`SELECT COUNT(*) FROM checkin_record WHERE participant_id='${created.data.id}' AND status='VALID'`),'1');
    assert.equal(sql(`SELECT COUNT(*) FROM outbox_event WHERE event_id='${event}' AND status IN ('NEW','RETRY','SENDING')`),'1');
    docker('start','examdemo2-sit-rabbitmq');stopped=false;
  });
  await check('broker recovery: stored Outbox is eventually confirmed and consumed',async()=>{
    for(let i=0;i<100;i++){
      const pending=sql(`SELECT COUNT(*) FROM outbox_event WHERE event_id='${event}' AND status NOT IN ('SENT')`);
      const inbox=sql(`SELECT COUNT(*) FROM outbox_event o LEFT JOIN consumer_inbox i ON i.message_id=o.id AND i.consumer_name='realtime' WHERE o.event_id='${event}' AND i.message_id IS NULL`);
      if(pending==='0'&&inbox==='0')return;await sleep(300);
    }throw new Error('Outbox/inbox did not converge after broker restart');
  });
  await check('Rabbit redelivery uses inbox to avoid duplicate processing',async()=>{
    const id=sql(`SELECT id FROM outbox_event WHERE event_id='${event}' AND status='SENT' LIMIT 1`);
    const before=sql(`SELECT COUNT(*) FROM consumer_inbox WHERE consumer_name='realtime' AND message_id='${id}'`);
    assert.equal(before,'1');
    const response=await mq('/exchanges/%2Fsit/lixu.events/publish','POST',{properties:{message_id:id,content_type:'application/json',headers:{eventId:event,tenantId:'11111111-1111-7000-8000-000000000001'}},routing_key:'event.stage.changed',payload:'{}',payload_encoding:'string'});
    assert.equal(response.routed,true);await sleep(800);assert.equal(sql(`SELECT COUNT(*) FROM consumer_inbox WHERE consumer_name='realtime' AND message_id='${id}'`),'1');
  });
  await check('malformed broker message is quarantined without infinite requeue',async()=>{
    const before=(await mq('/queues/%2Fsit/lixu.realtime.dead')).messages||0;
    await mq('/exchanges/%2Fsit/lixu.events/publish','POST',{properties:{content_type:'application/json'},routing_key:'event.invalid',payload:'{}',payload_encoding:'string'});
    for(let i=0;i<45;i++){if(((await mq('/queues/%2Fsit/lixu.realtime.dead')).messages||0)>before)return;await sleep(300);}
    throw new Error('Malformed message did not reach the dead-letter queue');
  });
  await check('100 snapshot reads at concurrency 20 return coherent versions and no server errors',async()=>{
    const timings=[];
    for(let batch=0;batch<5;batch++){
      const responses=await Promise.all(Array.from({length:20},()=>api(`/events/${event}/stage/state`,undefined,admin.accessToken)));
      for(const r of responses){assert.equal(r.status,200);assert.ok(r.data.stateVersion>=r.data.stageVersion);timings.push(r.ms);}
    }
    timings.sort((a,b)=>a-b);latency={concurrency:20,requests:100,p95:Math.round(timings[94]),p99:Math.round(timings[98])};
  });
}finally{
  if(stopped)docker('start','examdemo2-sit-rabbitmq');
  const report={date:new Date().toISOString(),passed:results.filter(x=>x.passed).length,failed:results.filter(x=>!x.passed).length,latency,results};
  writeFileSync(path.join(output,'resilience-results.json'),JSON.stringify(report,null,2));
  console.log(`RESILIENCE: ${report.passed} passed, ${report.failed} failed`);if(report.failed)process.exitCode=1;
}
