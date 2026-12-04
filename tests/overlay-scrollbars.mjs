import assert from 'node:assert/strict';
import {spawn} from 'node:child_process';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
const out=path.resolve('test-results/overlay-scrollbars');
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

 await profileFor('TENANT_ADMIN');
 await evaluate(`(async()=>{
   const url=p=>performance.getEntriesByType('resource').find(r=>new URL(r.name).pathname===p)?.name||p;
   const {http}=await import(url('/src/api/client.ts'));const fallback=http.defaults.adapter;
   http.defaults.adapter=async config=>config.url.endsWith('/audit')?{data:{data:Array.from({length:100},(_,i)=>({id:'log-'+i,actorName:['王老师','陈老师','张老师'][i%3],roleCode:'TENANT_ADMIN',participantName:'测试参与者',action:['CHECKIN','STAGE_CALL_NEXT','APPROVE_REENTRY'][i%3],targetType:'PARTICIPANT',resultCode:'OK',outcome:'SUCCESS',createdAt:new Date(Date.now()-i*3600000).toISOString()}))},status:200,statusText:'OK',headers:{},config}:fallback(config);
 })()`);
 await go('/events/GRAD-2026/audit');
 const metrics=()=>evaluate(`(()=>{const rect=s=>{const r=document.querySelector(s).getBoundingClientRect();return {x:r.x,y:r.y,width:r.width,height:r.height,bottom:r.bottom}};const list=document.querySelector('.audit-records-scroll');return {workspace:rect('.audit-workspace'),records:rect('.audit-records'),overview:rect('.audit-overview'),actors:rect('.audit-actors'),list:rect('.audit-records-scroll'),clientWidth:list.clientWidth,offsetWidth:list.offsetWidth,scrollWidth:list.scrollWidth,clientHeight:list.clientHeight,scrollHeight:list.scrollHeight,pageWidth:document.documentElement.scrollWidth}})()`);
 for(const [width,height] of [[1920,900],[1366,768],[390,844],[320,568]]){
   await test(`Audit ${width}x${height}: full-height layout, no gutter, hover and native wheel`,async()=>{
     await call('Emulation.setDeviceMetricsOverride',{width,height,deviceScaleFactor:1,mobile:false});
     await evaluate('window.scrollTo(0,0)');await sleep(120);
     let m=await metrics();assert(Math.abs(m.workspace.height-height)<1,JSON.stringify(m));
     assert(m.pageWidth<=width);assert(m.scrollHeight>m.clientHeight);assert.equal(m.clientWidth,m.offsetWidth);
     assert(m.records.bottom<=m.workspace.bottom+1);assert(m.actors.bottom<=m.workspace.bottom+1);
     if(width>600){assert(Math.abs(m.records.y-m.overview.y)<1);assert(Math.abs(m.records.bottom-m.actors.bottom)<1)}
     await evaluate(`window.scrollTo(0,document.querySelector('.audit-records-scroll').getBoundingClientRect().top+scrollY-100)`);await sleep(100);
     m=await metrics();const oldWidth=m.clientWidth;
     await call('Input.dispatchMouseEvent',{type:'mouseMoved',x:m.list.x+20,y:m.list.y+30});await sleep(100);
     const track=()=>evaluate(`(()=>{const el=document.querySelector('.audit-records-scroll');return [...document.querySelectorAll('[role=scrollbar]')].find(t=>t.getAttribute('aria-controls')===el.id)?.getBoundingClientRect().toJSON()})()`);
     assert(await track(),'hover track missing');assert.equal((await metrics()).clientWidth,oldWidth);
     const pageTop=await evaluate('scrollY');
     await call('Input.dispatchMouseEvent',{type:'mouseWheel',x:m.list.x+20,y:m.list.y+30,deltaY:250,deltaX:0});await sleep(150);
     assert(await evaluate(`document.querySelector('.audit-records-scroll').scrollTop>0`));assert.equal(await evaluate('scrollY'),pageTop);
     await screenshot('audit-'+width+'.png');
     await call('Input.dispatchMouseEvent',{type:'mouseMoved',x:1,y:1});await sleep(1020);
     assert.equal(await track(),undefined,'idle audit track must hide');
     assert.equal((await metrics()).clientWidth,oldWidth);
     assert(await evaluate('innerWidth===document.documentElement.clientWidth'));
   });
 }
 await call('Emulation.setDeviceMetricsOverride',{width:1366,height:768,deviceScaleFactor:1,mobile:false});
 await evaluate(`(()=>{const box=document.createElement('div');box.id='scroll-test';box.style='position:fixed;left:80px;top:140px;width:340px;height:220px;overflow:auto;border:2px solid #888;z-index:1700;background:#fff';const content=document.createElement('div');content.style='width:1000px;height:1800px;padding:12px';content.textContent='滚动验证';box.append(content);document.body.append(box)})()`);
 const fixture=()=>evaluate(`(()=>{const el=document.getElementById('scroll-test');return {x:el.scrollLeft,y:el.scrollTop,width:el.clientWidth,height:el.clientHeight,outerWidth:el.offsetWidth,outerHeight:el.offsetHeight}})()`);
 const rail=async(axis)=>evaluate(`(()=>{const t=[...document.querySelectorAll('[role=scrollbar]')].find(t=>t.getAttribute('aria-controls')==='scroll-test'&&t.classList.contains('${axis}'));if(!t)return null;return {track:t.getBoundingClientRect().toJSON(),thumb:t.firstElementChild.getBoundingClientRect().toJSON()}})()`);
 await call('Input.dispatchMouseEvent',{type:'mouseMoved',x:120,y:180});await sleep(100);
 await test('Nested two-axis scrollport reserves zero width and height',async()=>{
   const m=await fixture();assert.equal(m.outerWidth-m.width,4);assert.equal(m.outerHeight-m.height,4);
   assert(await rail('x'));assert(await rail('y'));
 });
 const mouse=(type,x,y,extra={})=>call('Input.dispatchMouseEvent',{type,x,y,...extra});
 for(const axis of ['y','x']){
   await test(axis+' scrollbar supports dragging',async()=>{
     const r=await rail(axis),t=r.thumb;const x=t.x+t.width/2,y=t.y+t.height/2;
     await mouse('mouseMoved',x,y);await mouse('mousePressed',x,y,{button:'left',clickCount:1});
     await mouse('mouseMoved',x+(axis==='x'?85:0),y+(axis==='y'?85:0),{button:'left',buttons:1});
     await mouse('mouseReleased',x+(axis==='x'?85:0),y+(axis==='y'?85:0),{button:'left',clickCount:1});await sleep(120);
     assert((await fixture())[axis]>100,JSON.stringify(await fixture()));
   });
 }
 await test('Track keyboard focus persists after pointer leaves, End/Home scroll correctly',async()=>{
   await evaluate(`document.querySelector('[aria-controls="scroll-test"].y').focus()`);
   await mouse('mouseMoved',1,1);await sleep(1050);assert(await rail('y'));
   await call('Input.dispatchKeyEvent',{type:'keyDown',key:'End',code:'End'});await call('Input.dispatchKeyEvent',{type:'keyUp',key:'End',code:'End'});await sleep(80);
   assert((await fixture()).y>1500);
   await call('Input.dispatchKeyEvent',{type:'keyDown',key:'Home',code:'Home'});await call('Input.dispatchKeyEvent',{type:'keyUp',key:'Home',code:'Home'});await sleep(80);
   assert.equal((await fixture()).y,0);
 });
 await test('Track click and track wheel operate the native scrollport',async()=>{
   const r=(await rail('y')).track;const x=r.x+r.width/2,y=r.y+r.height*.65;
   await mouse('mouseMoved',x,y);await mouse('mousePressed',x,y,{button:'left',clickCount:1});await mouse('mouseReleased',x,y,{button:'left',clickCount:1});await sleep(80);
   const before=(await fixture()).y;assert(before>300);
   await mouse('mouseWheel',x,y,{deltaY:-180,deltaX:0});await sleep(100);assert((await fixture()).y<before);
 });
 await test('Touch swipe retains native scrolling without a gutter',async()=>{
   await evaluate(`document.activeElement.blur();document.getElementById('scroll-test').scrollTop=0`);
   await call('Emulation.setTouchEmulationEnabled',{enabled:true,maxTouchPoints:1});
   await sleep(120);
   await call('Input.dispatchTouchEvent',{type:'touchStart',touchPoints:[{x:220,y:300,id:1}]});
   for(let y=280;y>=170;y-=20){await call('Input.dispatchTouchEvent',{type:'touchMove',touchPoints:[{x:220,y,id:1}]});await sleep(35)}
   await call('Input.dispatchTouchEvent',{type:'touchEnd',touchPoints:[]});await sleep(250);
   assert((await fixture()).y>0);await call('Emulation.setTouchEmulationEnabled',{enabled:false});
 });
 await evaluate(`document.getElementById('scroll-test').remove()`);await sleep(120);
 await test('Removed scrollports leave no floating tracks',async()=>assert.equal(await evaluate(`document.querySelectorAll('[aria-controls="scroll-test"]').length`),0));
 await go('/events/GRAD-2026/participants/p1');
 await call('Emulation.setDeviceMetricsOverride',{width:900,height:500,deviceScaleFactor:1,mobile:false});await sleep(150);
 await evaluate(`Array.from(document.querySelectorAll('button')).find(b=>b.textContent.includes('编辑资料')).click()`);await sleep(280);
 await test('Real edit modal scrolls independently, with no body gutter or background track',async()=>{
   const m=await evaluate(`(()=>{const e=document.querySelector('.modal-body');const r=e.getBoundingClientRect();return {x:r.x,y:r.y,height:e.clientHeight,extent:e.scrollHeight,width:e.clientWidth,outer:e.offsetWidth,body:getComputedStyle(document.body).overflow}})()`);
   assert(m.extent>m.height,JSON.stringify(m));assert.equal(m.width,m.outer);assert.equal(m.body,'hidden');
   await mouse('mouseMoved',m.x+30,m.y+30);await sleep(100);
   const info=await evaluate(`Array.from(document.querySelectorAll('[role=scrollbar]')).map(t=>({id:t.getAttribute('aria-controls'),inModal:!!document.getElementById(t.getAttribute('aria-controls'))?.closest('.modal-mask')}))`);
   assert(info.length);assert(info.every(t=>t.inModal),JSON.stringify(info));
   const before=await evaluate('scrollY');await mouse('mouseWheel',m.x+30,m.y+30,{deltaY:200,deltaX:0});await sleep(150);
   assert(await evaluate(`document.querySelector('.modal-body').scrollTop>0`));assert.equal(await evaluate('scrollY'),before);
   await screenshot('edit-modal.png');
 });
 await evaluate(`document.querySelector('.modal-head button').click()`);await sleep(280);
 await test('Modal close restores normal page scrolling',async()=>{
   assert.notEqual(await evaluate('getComputedStyle(document.body).overflow'),'hidden');
   await evaluate('window.scrollTo(0,0)');await mouse('mouseWheel',450,350,{deltaY:250,deltaX:0});await sleep(150);assert(await evaluate('scrollY>0'));
 });
 await go('/dashboard');await sleep(1000);
 await test('Route change removes stale scrollbar targets and keeps the viewport width',async()=>{
   assert(await evaluate(`Array.from(document.querySelectorAll('[role=scrollbar]')).every(t=>!!document.getElementById(t.getAttribute('aria-controls')))`));
   assert(await evaluate('innerWidth===document.documentElement.clientWidth'));
 });
 assert.equal(errors.length,0,JSON.stringify(errors));
 fs.writeFileSync(path.join(out,'verification.json'),JSON.stringify({scenarios:report.length,report,runtimeErrors:errors.length,mockApi:true},null,2));
 fs.rmSync(path.join(out,'failure.json'),{force:true});
 console.log('Passed '+report.length+' overlay scrollbar browser scenarios; no runtime errors.');
}catch(error){
 fs.mkdirSync(out,{recursive:true});fs.writeFileSync(path.join(out,'failure.json'),JSON.stringify({error:String(error),stack:error.stack,report,errors},null,2));throw error;
}finally{
 ws?.close();chrome.kill();for(const w of pending.values())clearTimeout(w.timer);
 const resolved=path.resolve(profile);if(resolved.startsWith(path.resolve(os.tmpdir())+path.sep)&&path.basename(resolved).startsWith('signature-pencil-site-')){await sleep(200);try{fs.rmSync(resolved,{recursive:true,force:true,maxRetries:3,retryDelay:100})}catch{}}
}
