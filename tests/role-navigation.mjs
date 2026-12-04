import assert from 'node:assert/strict';
import {spawn} from 'node:child_process';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
const out=path.resolve('test-results/role-permissions');
const profile=fs.mkdtempSync(path.join(os.tmpdir(),'signature-pencil-site-'));
const chrome=spawn('C:/Program Files/Google/Chrome/Application/chrome.exe',['--headless=new','--disable-gpu','--no-first-run','--no-default-browser-check','--remote-debugging-port=0',`--user-data-dir=${profile}`,'about:blank'],{stdio:'ignore'});
const sleep=ms=>new Promise(r=>setTimeout(r,ms));
let ws,seq=0;const pending=new Map(),errors=[],report=[];
function send(method,params={},sessionId){return new Promise((resolve,reject)=>{const id=++seq,timer=setTimeout(()=>{pending.delete(id);reject(new Error('Timeout '+method))},20000);pending.set(id,{resolve,reject,timer});ws.send(JSON.stringify({id,method,params,...(sessionId?{sessionId}:{})}));})}
try{
 const active=path.join(profile,'DevToolsActivePort');for(let i=0;!fs.existsSync(active)&&i<100;i++)await sleep(100);
 const [port,endpoint]=fs.readFileSync(active,'utf8').trim().split(/\r?\n/);ws=new WebSocket(`ws://127.0.0.1:${port}${endpoint}`);
 await new Promise((r,j)=>{ws.addEventListener('open',r,{once:true});ws.addEventListener('error',j,{once:true})});
 ws.addEventListener('message',e=>{const m=JSON.parse(e.data),w=pending.get(m.id);if(w){pending.delete(m.id);clearTimeout(w.timer);m.error?w.reject(new Error(JSON.stringify(m.error))):w.resolve(m.result)}if(m.method==='Runtime.exceptionThrown')errors.push(m.params.exceptionDetails)});
 const {targetId}=await send('Target.createTarget',{url:'about:blank'}),{sessionId}=await send('Target.attachToTarget',{targetId,flatten:true});
 const call=(method,params)=>send(method,params,sessionId);
 const evaluate=async expression=>{const r=await call('Runtime.evaluate',{expression,returnByValue:true,awaitPromise:true});if(r.exceptionDetails)throw new Error(JSON.stringify(r.exceptionDetails));return r.result.value};
 const screenshot=async name=>{const {data}=await call('Page.captureScreenshot',{format:'png'});fs.writeFileSync(path.join(out,name),Buffer.from(data,'base64'))};
 await call('Page.enable');await call('Runtime.enable');
 await call('Emulation.setDeviceMetricsOverride',{width:1920,height:900,deviceScaleFactor:1,mobile:false});


 fs.mkdirSync(out,{recursive:true});
 await call('Page.navigate',{url:'http://127.0.0.1:5173/login'});
 for(let i=0;i<120;i++){try{if(await evaluate('!!document.querySelector(".pencil-signin")'))break}catch{}await sleep(80)}
 await evaluate(String.raw`(async()=>{
   const url=p=>performance.getEntriesByType('resource').find(r=>new URL(r.name).pathname===p)?.name||p;
   const {http}=await import(url('/src/api/client.ts'));
   const {authState}=await import(url('/src/stores/auth.ts'));
   const {syncEventList,selectEvent}=await import(url('/src/stores/events.ts'));
   window.__auth=authState;window.__sync=syncEventList;window.__select=selectEvent;
   window.__router=document.getElementById('app').__vue_app__.config.globalProperties.$router;
   window.__requests=[];
   window.__event={id:'event-1',code:'GRAD-2026',name:'2026 毕业典礼',tenantId:'tenant-1',status:'ONGOING',venue:'礼堂',stats:{total:3,checkedIn:2}};
   window.__person={id:'p1',code:'A001',name:'测试参与者',email:'student@example.com',seatNo:'A-01',college:'设计学院',program:'设计',note:'',checkedIn:true,checkedInAt:new Date().toISOString(),checkedInByName:'签到人员',stageStatus:'WAITING',stageRound:1,checkinRound:1,createdAt:new Date().toISOString(),updatedAt:new Date().toISOString(),tokenVersion:1};
   window.__state={tenantId:'tenant-1',eventId:'event-1',stateVersion:1,queueVersion:1,stageVersion:1,generatedAt:new Date().toISOString(),current:{...window.__person,participantId:'p1',queueItemId:'onstage'},preview:[{...window.__person,participantId:'p1',queueItemId:'q1',status:'WAITING',position:1,joinedAt:new Date().toISOString(),waitedSeconds:3}],waitingTotal:1,completedTotal:1,participantTotal:3};
   http.defaults.adapter=async config=>{
     const u=config.url;window.__requests.push({url:u,method:config.method});let data;
     if(u==='/auth/me') data={user:authState.user,events:authState.events,memberships:authState.memberships};
     else if(u==='/me/events')data=authState.events;
     else if(u==='/me/active-event')data=authState.events[0];
     else if(u.endsWith('/stats/overview'))data={total:3,checkedIn:2,notCheckedIn:1,waiting:1,onStage:1,done:1,checkinRate:67,trend:[],recent:[]};
     else if(/\/stage\/(state|current)$/.test(u))data=window.__state;
     else if(u.endsWith('/stage/skipped'))data=[];
     else if(u.endsWith('/participants'))data={items:[window.__person],total:1,page:1,pageSize:20};
     else if(u.endsWith('/participants/p1'))data=window.__person;
     else if(u.endsWith('/scan/lookup'))data={participant:window.__person};
     else if(u.endsWith('/student-account'))data={exists:false};
     else if(u.endsWith('/qrcode.png'))return {data:new Blob([Uint8Array.from(atob('iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+a2ioAAAAASUVORK5CYII='),c=>c.charCodeAt(0))],{type:'image/png'}),status:200,statusText:'OK',headers:{},config};
     else if(u==='/platform/overview')data={tenants:1,activeTenants:1,events:1,users:2,participants:3,checkedIn:2,byTenant:[]};
     else if(u==='/events/event-1')data=window.__event;
     else data=[];
     return {data:{data},status:200,statusText:'OK',headers:{},config};
   };
 })()`);
 const route=()=>evaluate('__router.currentRoute.value.path');
 const go=async p=>{await evaluate('__router.push('+JSON.stringify(p)+')');await sleep(430)};
 const labels=()=>evaluate('[...document.querySelectorAll(".liquid-link")].map(e=>e.getAttribute("aria-label"))');
 const pageText=()=>evaluate('document.querySelector(".content")?.innerText||document.body.innerText');
 const test=async(name,fn)=>{await fn();report.push({name});console.log('PASS '+name)};
 const profileFor=async(sysRole,roles=[])=>{
   await go('/not-found');
   await evaluate(`(()=>{sessionStorage.clear();const a=__auth;a.user={id:'tester',username:'tester',displayName:'测试账号',sysRole:${JSON.stringify(sysRole)},tenantId:'tenant-1',tenantName:'设计学院'};a.events=${sysRole==='PLATFORM_ADMIN'?'[]':'[{...__event,roleCode:'+JSON.stringify(sysRole==='TENANT_ADMIN'?'TENANT_ADMIN':roles[0]||null)+'}]'};a.memberships=${JSON.stringify(roles.map(roleCode=>({eventId:'event-1',roleCode,eventName:'2026 毕业典礼'})))};a.ready=true;a.loading=false;__sync(a.events);__select(a.events[0]?.id||null)})()`);
   await go(sysRole==='PLATFORM_ADMIN'?'/platform/overview':'/dashboard');
 };
 const expected={
  PLATFORM_ADMIN:['运营看板','租户管理','平台审计','平台账号'],
  TENANT_ADMIN:['数据看板','活动管理','参与者名录','签到台','舞台控制','现场大屏','重扫审批','二维码与补发','学生账号','成员与权限','审计日志'],
  ENTRY_STAFF:['数据看板','参与者名录','签到台'],
  QUEUE_STAFF:['数据看板','参与者名录','候场队列'],
  STAGE_STAFF:['数据看板','参与者名录','舞台控制','现场大屏']
 };
 for(const role of Object.keys(expected)){
   const staff=role.endsWith('_STAFF');
   await profileFor(staff?'EVENT_STAFF':role,staff?[role]:[]);
   await test(role+' exact navigation',async()=>assert.deepEqual(await labels(),expected[role]));
   await evaluate('document.querySelector(".liquid-account").click()');await sleep(50);
   await test(role+' localized account role',async()=>{
    const label=await evaluate('document.querySelector(".workspace-menu-heading")?.innerText');
    assert(label.includes(({PLATFORM_ADMIN:'平台管理员',TENANT_ADMIN:'院校管理员',ENTRY_STAFF:'签到工作人员',QUEUE_STAFF:'队列工作人员',STAGE_STAFF:'舞台工作人员'})[role]));
   });
   await evaluate('document.querySelector(".liquid-account").click()');
   await screenshot(role+'-dashboard.png');
   if(staff){
     const text=await pageText();assert(!text.includes('管理活动'));assert(!text.includes('前往活动管理'));
     await test(role+' blocked admin URLs',async()=>{
       for(const tail of ['approvals','qr-print','members','student-accounts','audit']){await go('/events/GRAD-2026/'+tail);assert.equal(await route(),'/dashboard');}
       await go('/events');assert.equal(await route(),'/dashboard');
       await go('/platform/accounts');assert.equal(await route(),'/dashboard');
     });
     await test(role+' participant read-only actions',async()=>{
       await go('/events/GRAD-2026/participants');
       let text=await pageText();for(const s of ['导入名册','批量出码','手动建档','编辑','发放学生账号'])assert(!text.includes(s),'Unexpected '+s);
       assert(text.includes('导出 CSV'));assert(text.includes('详情'));
       await go('/events/GRAD-2026/participants/p1');text=await pageText();
       assert(text.includes('专属二维码'));for(const s of ['补发新码','打印','编辑资料'])assert(!text.includes(s),'Unexpected '+s);
     });
     await test(role+' direct URL and event scope guards',async()=>{
       await go('/events/UNASSIGNED/participants');assert.equal(await route(),'/dashboard');
       await go('/events/GRAD-2026/checkin');assert.equal(await route(),role==='ENTRY_STAFF'?'/events/GRAD-2026/checkin':'/dashboard');
       await go('/events/GRAD-2026/stage');assert.equal(await route(),role==='ENTRY_STAFF'?'/dashboard':'/events/GRAD-2026/stage');
       await go('/events/GRAD-2026/display');assert.equal(await route(),role==='STAGE_STAFF'?'/events/GRAD-2026/display':'/dashboard');
       await go('/events/GRAD-2026/stage-entry');assert.equal(await route(),role==='STAGE_STAFF'?'/dashboard':'/events/GRAD-2026/stage-entry');
     });
     if(role!=='ENTRY_STAFF'){
       await go('/events/GRAD-2026/stage');
       await test(role+' stage vs queue operation buttons',async()=>{
         const actions=await evaluate('Array.from(document.querySelectorAll(".content button, .content a")).map(el=>el.textContent.trim())');
         for(const s of ['手动入队','手机扫码入队'])assert.equal(actions.includes(s),role==='QUEUE_STAFF',s);
         for(const s of ['呼叫下一位','完成授位','移出舞台'])assert.equal(actions.includes(s),role==='STAGE_STAFF',s);
         assert(!await evaluate('Array.from(document.querySelectorAll(".content a")).some(el=>el.pathname.endsWith("/audit"))'));
       });
       await screenshot(role+'-stage.png');
     }else{
       await go('/events/GRAD-2026/checkin');
       await test('Check-in exposes authorized queue shortcut only',async()=>{
         const text=await pageText();assert(text.includes('扫码入队'));assert(!text.includes('前往重扫审批'));
       });
     }
   }else if(role==='PLATFORM_ADMIN'){
     await test('Platform admin isolated from event business',async()=>{await go('/events/GRAD-2026/checkin');assert.equal(await route(),'/platform/overview')});
   }else{
     await test('Tenant admin retains management controls',async()=>{
       await go('/events/GRAD-2026/participants');let text=await pageText();for(const s of ['导入名册','批量出码','手动建档','编辑','发放学生账号'])assert(text.includes(s),s);
       await go('/events/GRAD-2026/participants/p1');text=await pageText();for(const s of ['补发新码','打印','编辑资料'])assert(text.includes(s),s);
       await go('/events/GRAD-2026/stage');text=await pageText();for(const s of ['手动入队','手机扫码入队','呼叫下一位','完成授位','移出舞台'])assert(text.includes(s),s);
     });
   }
 }
 await profileFor('EVENT_STAFF',['ENTRY_STAFF','STAGE_STAFF']);
 await test('Multiple roles merge without management modules',async()=>{
   assert.deepEqual(await labels(),['数据看板','参与者名录','签到台','舞台控制','现场大屏']);
 });
 await profileFor('EVENT_STAFF',['ENTRY_STAFF']);
 await test('Switching events recalculates visible modules',async()=>{
   await evaluate(`(()=>{const event={...__event,id:'event-2',code:'OTHER',roleCode:'QUEUE_STAFF'};__auth.events.push(event);__auth.memberships.push({eventId:'event-2',eventName:'另一场活动',roleCode:'QUEUE_STAFF'});__sync(__auth.events);__select('event-2')})()`);await sleep(60);
   assert.deepEqual(await labels(),expected.QUEUE_STAFF);
   await go('/events/OTHER/checkin');assert.equal(await route(),'/dashboard');
 });
 await test('Staff without events sees only dashboard and useful empty state',async()=>{
   await go('/not-found');await evaluate('__auth.events=[];__auth.memberships=[];__sync([]);__select(null)');await go('/dashboard');
   assert.deepEqual(await labels(),['数据看板']);assert((await pageText()).includes('联系院校管理员'));
 });
 await profileFor('EVENT_STAFF',['ENTRY_STAFF']);
 await test('Device display token and alias remain reloadable',async()=>{
   await go('/events/GRAD-2026/display#token=device-test-token');assert.equal(await route(),'/events/GRAD-2026/display');
   assert.equal(await evaluate('sessionStorage.getItem("lixu_display_GRAD-2026")'),'device-test-token');
   await go('/dashboard');await go('/events/GRAD-2026/display');assert.equal(await route(),'/events/GRAD-2026/display');
   await go('/dashboard');await evaluate('sessionStorage.clear()');await go('/events/GRAD-2026/display');assert.equal(await route(),'/dashboard');
 });
 await test('Narrow navigation fits a mobile viewport',async()=>{
   await call('Emulation.setDeviceMetricsOverride',{width:390,height:844,deviceScaleFactor:1,mobile:false});
   await go('/dashboard');await sleep(400);
   assert.deepEqual(await labels(),expected.ENTRY_STAFF);
   assert(await evaluate('document.documentElement.scrollWidth<=innerWidth+1'));
   await screenshot('entry-mobile.png');
 });
 assert.equal(errors.length,0,JSON.stringify(errors));
 fs.writeFileSync(path.join(out,'verification.json'),JSON.stringify({scenarios:report.length,report,runtimeErrors:errors.length,mockApi:true},null,2));
 fs.rmSync(path.join(out,'failure.json'),{force:true});
 console.log('Passed '+report.length+' role/navigation browser scenarios; no runtime errors.');
}catch(error){
 fs.mkdirSync(out,{recursive:true});
 fs.writeFileSync(path.join(out,'failure.json'),JSON.stringify({error:String(error),stack:error.stack,report,errors},null,2));throw error;
}finally{
 ws?.close();chrome.kill();for(const w of pending.values())clearTimeout(w.timer);
 const resolved=path.resolve(profile);if(resolved.startsWith(path.resolve(os.tmpdir())+path.sep)&&path.basename(resolved).startsWith('signature-pencil-site-')){await sleep(200);try{fs.rmSync(resolved,{recursive:true,force:true,maxRetries:3,retryDelay:100})}catch{}}
}
