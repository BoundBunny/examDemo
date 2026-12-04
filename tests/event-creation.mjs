import assert from 'node:assert/strict';
import {spawn} from 'node:child_process';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
const out=path.resolve('test-results/event-creation');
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
 await call('Emulation.setLocaleOverride',{locale:'en-US'});
 await call('Emulation.setDeviceMetricsOverride',{width:1920,height:900,deviceScaleFactor:1,mobile:false});


 fs.mkdirSync(out,{recursive:true});
 await call('Page.navigate',{url:'http://127.0.0.1:5173/login'});
 for(let i=0;i<120;i++){try{if(await evaluate('!!document.querySelector(".pencil-signin")'))break}catch{}await sleep(80)}
 await evaluate(String.raw`(async()=>{
   const url=p=>performance.getEntriesByType('resource').find(r=>new URL(r.name).pathname===p)?.name||p;
   const {http}=await import(url('/src/api/client.ts'));
   const {authState}=await import(url('/src/stores/auth.ts'));
   const {syncEventList,selectEvent}=await import(url('/src/stores/events.ts'));
   window.__http=http;window.__auth=authState;window.__sync=syncEventList;window.__select=selectEvent;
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

 await evaluate(`(()=>{
   const base=__http.defaults.adapter;
   window.__creates=[];window.__createMode='success';
   __http.defaults.adapter=async config=>{
     if(config.url!=='/events'||config.method!=='post')return base(config);
     const input=JSON.parse(config.data);__creates.push(input);
     if(__createMode==='duplicate')throw {config,response:{status:409,data:{error:{code:'EVENT_CODE_EXISTS',message:'本院校已存在相同活动编码，请更换编码'}}}};
     if(__createMode==='pending')await new Promise(resolve=>window.__release=resolve);
     const data={...input,id:'created-'+__creates.length,tenantId:'tenant-1',roleCode:'TENANT_ADMIN',status:'DRAFT',stats:{total:0,checkedIn:0}};
     return {data:{data},status:201,statusText:'Created',headers:{},config};
   };
 })()`);
 const fill=async values=>{
   await evaluate(`(async()=>{for(const [id,value] of Object.entries(${JSON.stringify(values)})){
     const el=document.getElementById(id);if(!el)throw Error('Missing '+id);
     if(el.type==='date'){
       const [date,time]=value.split('T');el.value=date;el.dispatchEvent(new Event('input',{bubbles:true}));await Promise.resolve();
       if(time)for(const [part,v] of [['hour',time.slice(0,2)],['minute',time.slice(3,5)]]){
         const select=document.getElementById(id+'-'+part);select.value=v;select.dispatchEvent(new Event('change',{bubbles:true}));await Promise.resolve();
       }
     }else{el.value=value;el.dispatchEvent(new Event('input',{bubbles:true}));}
   }})()`);
   await sleep(40);
 };
 const open=async()=>{await evaluate('[...document.querySelectorAll(".head-actions button")].find(e=>e.textContent.includes("新建活动")).click()');await sleep(260)};
 const submit=async(native=true)=>{await evaluate(native?'document.querySelector("#create-event-form").requestSubmit()':'document.querySelector("#create-event-form").dispatchEvent(new Event("submit",{bubbles:true,cancelable:true}))');await sleep(120)};
 const creations=()=>evaluate('__creates.length');
 const modal=()=>evaluate('!!document.querySelector("#create-event-form")');
 await profileFor('TENANT_ADMIN');
 await evaluate('__auth.events=[];__sync([]);__select(null)');
 await go('/events');
 await test('Tenant administrator can create the first activity',async()=>{
   assert((await pageText()).includes('暂无活动'));await open();assert(await modal());
 });
 await test('24-hour selectors expose 00-23 hours and 00-59 minutes even in an English locale',async()=>{
   assert.equal(await evaluate('document.querySelectorAll("#create-event-form input[type=datetime-local], #create-event-form input[type=time]").length'),0);
   for(const id of ['event-start','event-end']){
     assert.deepEqual(await evaluate(`[...document.getElementById('${id}-hour').options].map(o=>o.text)`),Array.from({length:24},(_,i)=>String(i).padStart(2,'0')));
     assert.deepEqual(await evaluate(`[...document.getElementById('${id}-minute').options].map(o=>o.text)`),Array.from({length:60},(_,i)=>String(i).padStart(2,'0')));
     assert(await evaluate(`document.getElementById('${id}-hour').disabled`));
   }
   for(const time of ['00:00','12:00','23:59']){
     await fill({'event-start':'2027-06-01T'+time,'event-end':'2027-06-01T'+time});
     assert.equal(await evaluate(`document.getElementById('event-start-hour').value+':'+document.getElementById('event-start-minute').value`),time);
     assert(await evaluate('document.getElementById("event-end").checkValidity()'));
   }
   await fill({'event-start':'2027-06-01T10:00','event-end':'2027-06-01T09:59'});
   assert.equal(await evaluate('document.getElementById("event-end").checkValidity()'),false);
   await fill({'event-end':'2027-06-01T10:00'});
   assert(await evaluate('document.getElementById("event-end").checkValidity()'));
   await screenshot('events-create-24h-desktop.png');
   await fill({'event-start':'','event-end':''});
   assert(await evaluate('document.getElementById("event-start-hour").disabled'));
 });
 await test('Required fields prevent empty submissions',async()=>{
   await submit();assert.equal(await creations(),0);assert(await modal());
 });
 await test('Unsafe activity code is rejected before API request',async()=>{
   await fill({'event-name':'测试毕业典礼','event-code':'bad/code'});await submit();
   assert.equal(await creations(),0);assert.equal(await evaluate('document.getElementById("event-code").checkValidity()'),false);
 });
 await test('End time earlier than start is rejected',async()=>{
   await fill({'event-code':'GRAD-2027','event-start':'2027-06-01T10:00','event-end':'2027-06-01T09:00'});
   await submit(false);assert.equal(await creations(),0);assert((await evaluate('document.body.innerText')).includes('结束时间不能早于开始时间'));
 });
 await test('Duplicate code keeps entered information for correction',async()=>{
   await fill({'event-venue':'学校大礼堂','event-end':'2027-06-01T12:00'});
   await evaluate('__createMode="duplicate"');await submit();
   assert.equal(await creations(),1);assert(await modal());
   assert.equal(await evaluate('document.getElementById("event-name").value'),'测试毕业典礼');
   assert.equal(await evaluate('__auth.events.length'),0);
   assert((await evaluate('document.body.innerText')).includes('本院校已存在相同活动编码'));
 });
 await test('Pending request locks form and prevents duplicate submission or dismissal',async()=>{
   await evaluate('__createMode="pending"');await submit();await submit(false);
   assert.equal(await creations(),2);assert(await modal());
   assert(await evaluate('document.querySelector(".event-create-fields").disabled'));
   assert(await evaluate('document.querySelector("button[form=create-event-form]").disabled'));
   await evaluate('document.querySelector(".modal-head button").click()');await sleep(50);assert(await modal());
 });
 await test('Creation selects the activity and displays it immediately',async()=>{
   await evaluate('__release()');await sleep(480);assert.equal(await modal(),false);
   assert.equal(await evaluate('__auth.events.length'),1);
   assert.equal(await evaluate('localStorage.getItem("lixu_event_id")'),'created-2');
   assert((await pageText()).includes('测试毕业典礼'));assert((await pageText()).includes('草稿'));
   assert.equal(await evaluate('getComputedStyle(document.body).position'), 'static');
   await evaluate('[...document.querySelectorAll(".toast-item .tx")].forEach(button=>button.click())');await sleep(250);
   await screenshot('events-created-desktop.png');
 });
 await test('24-hour date and time values are sent as UTC instants without tenant or status fields',async()=>{
   const input=await evaluate('__creates[1]');
   assert.equal(input.startsAt,await evaluate('new Date("2027-06-01T10:00").toISOString()'));
   assert.equal(input.endsAt,await evaluate('new Date("2027-06-01T12:00").toISOString()'));
   assert.deepEqual(Object.keys(input).sort(),['code','endsAt','name','startsAt','venue']);
 });
 await test('Draft and ready activities appear in preparation filter; closed and archived in ended filter',async()=>{
   await evaluate(`(()=>{const seed=__auth.events[0];__auth.events=['DRAFT','READY','CLOSED','ARCHIVED','ONGOING'].map((status,i)=>({...seed,id:'s'+i,code:'S'+i,name:status,status}));__sync(__auth.events)})()`);
   await evaluate('[...document.querySelectorAll(".chip-row .chip")].find(e=>e.textContent.includes("筹备中")).click()');await sleep(80);
   assert.equal(await evaluate('document.querySelectorAll(".tbl tbody tr").length'),2);
   assert((await pageText()).includes('待开始'));
   await evaluate('[...document.querySelectorAll(".chip-row .chip")].find(e=>e.textContent.includes("已结束")).click()');await sleep(80);
   assert.equal(await evaluate('document.querySelectorAll(".tbl tbody tr").length'),2);assert((await pageText()).includes('已归档'));
 });
 await test('Mobile create form fits viewport with a scrollable body',async()=>{
   await call('Emulation.setDeviceMetricsOverride',{width:390,height:740,deviceScaleFactor:1,mobile:true});
   await open();await sleep(300);await screenshot('events-create-mobile.png');
   const dims=await evaluate(`(()=>{const m=document.querySelector('.modal-card').getBoundingClientRect();const b=document.querySelector('.modal-body');return {x:m.left,right:m.right,bottom:m.bottom,width:innerWidth,height:innerHeight,gutter:b.offsetWidth-b.clientWidth,overflow:document.documentElement.scrollWidth>innerWidth+1}})()`);
   assert(dims.x>=0&&dims.right<=dims.width&&dims.bottom<=dims.height);assert.equal(dims.gutter,0);assert.equal(dims.overflow,false);
   await evaluate('document.querySelector(".modal-head button").click()');await sleep(240);
 });
 for(const [device,width,height] of [['desktop',1920,900],['mobile',390,740]]){
   await test('Activity detail return button clears navigation and works on '+device,async()=>{
     await call('Emulation.setDeviceMetricsOverride',{width,height,deviceScaleFactor:1,mobile:device==='mobile'});
     await profileFor('TENANT_ADMIN');
     await go('/events/GRAD-2026');
     assert.equal(await route(),'/events/GRAD-2026');
     const position=await evaluate(`(()=>{
       const link=document.querySelector('.page a[href="/events"]');
       const rect=link.getBoundingClientRect(),nav=document.querySelector('.liquid-bar').getBoundingClientRect();
       const x=rect.left+rect.width/2,y=rect.top+rect.height/2;
       return {x,y,top:rect.top,navBottom:nav.bottom,clickable:link.contains(document.elementFromPoint(x,y))};
     })()`);
     assert(position.top>=position.navBottom+12,JSON.stringify(position));
     assert(position.clickable,'Return button must be reachable without navigation overlap');
     await screenshot('event-detail-return-'+device+'.png');
     await call('Input.dispatchMouseEvent',{type:'mouseMoved',x:position.x,y:position.y});
     await call('Input.dispatchMouseEvent',{type:'mousePressed',x:position.x,y:position.y,button:'left',clickCount:1});
     await call('Input.dispatchMouseEvent',{type:'mouseReleased',x:position.x,y:position.y,button:'left',clickCount:1});
     await sleep(450);
     assert.equal(await route(),'/events');
     assert((await pageText()).includes('全部活动'));
   });
 }
 await test('Student account issuance uses the participant code unchanged, including leading zeros',async()=>{
   await call('Emulation.setDeviceMetricsOverride',{width:1920,height:900,deviceScaleFactor:1,mobile:false});
   await profileFor('TENANT_ADMIN');
   await evaluate(`(()=>{
     window.__accountBase=__http.defaults.adapter;
     window.__issuedAccounts=[];
     window.__originalPersonCode=__person.code;
     __person.code='00123456';
     __http.defaults.adapter=async config=>{
       if(!config.url.endsWith('/student-account')||config.method!=='post')return __accountBase(config);
       const input=JSON.parse(config.data);__issuedAccounts.push(input);
       return {data:{data:{exists:true,userId:'student-user',username:input.username,tenantCode:'demo',status:1,mustChangePassword:true,loginPath:'/student/login'}},status:200,statusText:'OK',headers:{},config};
     };
   })()`);
   try{
     await go('/events/GRAD-2026/participants/p1');
     await evaluate('[...document.querySelectorAll(".page button")].find(e=>e.textContent.trim()==="发放学生账号").click()');await sleep(280);
     assert.equal(await evaluate('document.getElementById("student-username").value'),'00123456');
     await evaluate('[...document.querySelectorAll(".modal-card button")].find(e=>e.textContent.includes("确认发放")).click()');await sleep(180);
     assert.equal(await evaluate('__issuedAccounts.length'),1);
     assert.equal(await evaluate('__issuedAccounts[0].username'),'00123456');
     assert((await evaluate('document.querySelector(".modal-body").innerText')).includes('00123456'));
     assert(!(await evaluate('document.querySelector(".modal-body").innerText')).includes('student-00123456'));
     await evaluate('[...document.querySelectorAll(".modal-card button")].find(e=>e.textContent.trim()==="完成").click()');await sleep(250);
     assert((await pageText()).includes('已发放：00123456'));
   }finally{
     await evaluate('__http.defaults.adapter=__accountBase;__person.code=__originalPersonCode');
   }
 });
 await test('Staff and platform administrators cannot enter activity management',async()=>{
   await call('Emulation.setDeviceMetricsOverride',{width:1920,height:900,deviceScaleFactor:1,mobile:false});
   for(const role of ['ENTRY_STAFF','QUEUE_STAFF','STAGE_STAFF']){
     await profileFor('EVENT_STAFF',[role]);await go('/events');assert.equal(await route(),'/dashboard');
     assert(!(await pageText()).includes('新建活动'));
   }
   await profileFor('PLATFORM_ADMIN');await go('/events');assert.equal(await route(),'/platform/overview');
 });
 assert.equal(errors.length,0,JSON.stringify(errors));
 fs.writeFileSync(path.join(out,'verification.json'),JSON.stringify({scenarios:report.length,report,runtimeErrors:errors.length,mockApi:true},null,2));
 console.log('Passed '+report.length+' event creation browser scenarios; no runtime errors.');
}catch(error){
 fs.mkdirSync(out,{recursive:true});
 fs.writeFileSync(path.join(out,'failure.json'),JSON.stringify({error:String(error),stack:error.stack,report,errors},null,2));throw error;
}finally{
 ws?.close();chrome.kill();for(const w of pending.values())clearTimeout(w.timer);
 const resolved=path.resolve(profile);if(resolved.startsWith(path.resolve(os.tmpdir())+path.sep)&&path.basename(resolved).startsWith('signature-pencil-site-')){await sleep(200);try{fs.rmSync(resolved,{recursive:true,force:true,maxRetries:3,retryDelay:100})}catch{}}
}
