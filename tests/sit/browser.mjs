import assert from 'node:assert/strict';
import { randomUUID } from 'node:crypto';
import { spawn } from 'node:child_process';
import { readFileSync, writeFileSync, mkdirSync, existsSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import path from 'node:path';

const root=fileURLToPath(new URL('../../',import.meta.url));
const output=path.join(root,'backend/target/sit');
const apiReport=JSON.parse(readFileSync(path.join(output,'results.json'),'utf8'));
const base=process.env.SIT_BASE||apiReport.base;
const chromePath=process.env.SIT_CHROME||'C:/Program Files/Google/Chrome/Application/chrome.exe';
assert.ok(existsSync(chromePath),'Set SIT_CHROME to an installed Chrome/Edge executable');
assert.equal(new URL(base).hostname,'127.0.0.1');
const port=19333 + Math.floor(Math.random()*500);
const profile=path.join(output,'chrome-'+Date.now());
const chrome=spawn(chromePath,['--headless=new','--disable-gpu','--no-first-run','--no-default-browser-check',`--remote-debugging-port=${port}`,`--user-data-dir=${profile}`,'--window-size=1440,1000','about:blank'],{stdio:'ignore'});
const sleep=ms=>new Promise(r=>setTimeout(r,ms));
const results=[],errors=[];
let socket,session,counter=0;
const pending=new Map();
function send(method,params={},sessionId=session){
  return new Promise((resolve,reject)=>{
    const id=++counter;const timeout=setTimeout(()=>{pending.delete(id);reject(new Error('CDP timeout: '+method));},15000);
    pending.set(id,{resolve,reject,timeout});
    socket.send(JSON.stringify({id,method,params,...(sessionId?{sessionId}:{})}));
  });
}
async function evaluate(expression){
  const r=await send('Runtime.evaluate',{expression,awaitPromise:true,returnByValue:true});
  if(r.exceptionDetails)throw new Error(r.exceptionDetails.text+' '+(r.exceptionDetails.exception?.description||''));
  return r.result?.value;
}
async function until(expression,timeout=10000){
  const end=Date.now()+timeout;
  while(Date.now()<end){try{if(await evaluate(expression))return;}catch{}await sleep(100);}
  throw new Error('Browser condition timed out: '+expression.slice(0,100));
}
async function navigate(route){await send('Page.navigate',{url:base+route});await until('document.readyState === "complete" && document.querySelector("#app")?.children.length > 0');await sleep(250);}
async function check(name,run){
  try{await run();results.push({name,passed:true});console.log('PASS '+name);}
  catch(error){results.push({name,passed:false,error:error.message});console.log('FAIL '+name+': '+error.message);}
}
async function api(url,body,token){
  const r=await fetch(base+'/api'+url,{method:'POST',headers:{'Content-Type':'application/json','Idempotency-Key':randomUUID(),...(token?{Authorization:'Bearer '+token}:{})},body:JSON.stringify(body)});
  const json=await r.json();assert.ok(r.ok,'UI fixture HTTP failed: '+r.status);return json.data;
}
async function fill(selector,value){
  await evaluate(`(()=>{const input=document.querySelector(${JSON.stringify(selector)});if(!input)throw new Error('Input missing');input.value=${JSON.stringify(value)};input.dispatchEvent(new Event('input',{bubbles:true}));})()`);
}
async function uiLogin(user,password='staff123',student=false){
  await navigate(student?'/student/login?noscrub=1':'/login?noscrub=1');
  await until('!!document.querySelector("input[autocomplete=username]")');
  if(!student)await evaluate(`(()=>{const button=[...document.querySelectorAll('.kn-demo button')].find(b=>b.textContent.includes(${JSON.stringify(user+' /')}));if(button)button.click();})()`);
  if(student){await fill('#tenant-code','demo');}
  await fill('input[autocomplete=username]',user);await fill('input[autocomplete=current-password]',password);
  await evaluate('document.querySelector("form").requestSubmit()');
  await until('!["/login","/student/login"].includes(location.pathname)');
}
async function clear(){
  await evaluate('localStorage.clear();sessionStorage.clear();document.cookie="lixu_csrf=;path=/;Max-Age=0"');
  await send('Network.clearBrowserCookies');await navigate('/login?noscrub=1');
}
try{
  let version;
  for(let i=0;i<60;i++){try{version=await(await fetch(`http://127.0.0.1:${port}/json/version`)).json();break;}catch{await sleep(100);}}
  assert.ok(version?.webSocketDebuggerUrl,'Headless browser failed to start');
  socket=new WebSocket(version.webSocketDebuggerUrl);
  await new Promise((resolve,reject)=>{socket.addEventListener('open',resolve,{once:true});socket.addEventListener('error',reject,{once:true});});
  socket.addEventListener('message',e=>{
    const message=JSON.parse(e.data);
    if(message.id&&pending.has(message.id)){
      const {resolve,reject,timeout}=pending.get(message.id);pending.delete(message.id);clearTimeout(timeout);
      message.error?reject(new Error(message.error.message)):resolve(message.result);
    }
    if(message.method==='Runtime.exceptionThrown') errors.push(message.params.exceptionDetails.text);
    if(message.method==='Page.javascriptDialogOpening') void send('Page.handleJavaScriptDialog',{accept:true},message.sessionId).catch(()=>{});
  });
  const target=await send('Target.createTarget',{url:'about:blank'},null);
  session=(await send('Target.attachToTarget',{targetId:target.targetId,flatten:true},null)).sessionId;
  await send('Page.enable');await send('Runtime.enable');await send('Network.enable');
  await check('actual admin form login routes to tenant dashboard',async()=>{await uiLogin('admin','admin123');assert.equal(await evaluate('location.pathname'),'/dashboard');});
  const eventCode=apiReport.eventCode,eventId=apiReport.eventId;
  const routes=['/dashboard','/events',`/events/${eventCode}`,`/events/${eventCode}/participants`,`/events/${eventCode}/qr-print`,`/events/${eventCode}/checkin`,`/events/${eventCode}/entry`,`/events/${eventCode}/stage`,`/events/${eventCode}/stage-entry`,`/events/${eventCode}/approvals`,`/events/${eventCode}/members`,`/events/${eventCode}/audit`,`/events/${eventCode}/student-accounts`];
  for(const route of routes){
    await check('admin page '+route.replace(eventCode,'{event}'),async()=>{
      await navigate(route);assert.equal(await evaluate('location.pathname'),route);
      assert.equal(await evaluate('document.body.innerText.includes("服务器内部错误")'),false);
      assert.ok(await evaluate('document.body.innerText.trim().length > 40'));
    });
  }
  await check('admin roster displays actual SIT participant',async()=>{await navigate(`/events/${eventCode}/participants`);await until('document.body.innerText.includes("SIT-001")');});
  await check('390px mobile drawer opens and navigation works',async()=>{
    await send('Emulation.setDeviceMetricsOverride',{width:390,height:844,deviceScaleFactor:1,mobile:false});
    await navigate(`/events/${eventCode}/participants`);
    assert.ok(await evaluate('!!document.querySelector("button[aria-label]")'));
    const clicked=await evaluate(`(()=>{const b=[...document.querySelectorAll('button')].find(b=>/菜单|导航/.test(b.getAttribute('aria-label')||''));if(b)b.click();return !!b})()`);
    assert.ok(clicked,'Mobile navigation toggle missing');
    await sleep(200);
    const shot=await send('Page.captureScreenshot',{format:'png'});writeFileSync(path.join(output,'mobile-390.png'),Buffer.from(shot.data,'base64'));
    await send('Emulation.clearDeviceMetricsOverride');
  });
  await clear();
  await check('new login carries signature pencil branding and reference palette',async()=>{
    await navigate('/login');
    assert.equal(await evaluate('document.title'),'登录 · signature pencil');
    assert.equal(await evaluate('getComputedStyle(document.querySelector(".pencil-hero")).backgroundColor'),'rgb(245, 223, 64)');
    assert.equal(await evaluate('document.body.innerText.includes("SIGNATURE PLATFORM")'),false);
    assert.ok(await evaluate('document.body.innerText.includes("A point of")'));
  });
  await check('interactive pencil follows pointer and keyboard arrows',async()=>{
    const before=await evaluate('document.querySelector(".pencil-rotor").style.transform');
    const center=await evaluate('(()=>{const r=document.querySelector(".pencil-scene .axis").getBoundingClientRect();return {x:r.left,y:r.top}})()');
    await send('Input.dispatchMouseEvent',{type:'mouseMoved',x:center.x+180,y:center.y-120});
    await sleep(300);assert.notEqual(await evaluate('document.querySelector(".pencil-rotor").style.transform'),before);
    await evaluate('document.querySelector(".art-stage").focus()');
    await send('Input.dispatchKeyEvent',{type:'keyDown',key:'ArrowLeft',code:'ArrowLeft',windowsVirtualKeyCode:37});
    await sleep(200);assert.ok(await evaluate('document.querySelector(".pencil-angle").textContent.includes("°")'));
  });
  await check('pencil colour, auto spin and guide controls work',async()=>{
    await evaluate('document.querySelector("button[aria-label=蓝色]").click()');
    assert.equal(await evaluate('document.querySelector(".paint-mid").getAttribute("stop-color")'),'#47699c');
    await evaluate('document.querySelector(".spin-button").click()');
    assert.equal(await evaluate('document.querySelector(".spin-button").getAttribute("aria-pressed")'),'true');
    await sleep(120);await evaluate('document.querySelector(".spin-button").click()');
    await evaluate('document.querySelector(".pencil-controls .guide-button").click()');
    assert.equal(await evaluate('document.querySelector(".pencil-scene").classList.contains("orbit-hidden")'),true);
  });
  await check('reduced-motion preference prevents autonomous pencil spin',async()=>{
    await send('Emulation.setEmulatedMedia',{features:[{name:'prefers-reduced-motion',value:'reduce'}]});
    await navigate('/login');await evaluate('document.querySelector(".spin-button").click()');await sleep(200);
    const before=await evaluate('document.querySelector(".pencil-rotor").style.transform');await sleep(200);
    assert.equal(await evaluate('document.querySelector(".pencil-rotor").style.transform'),before);
    await send('Emulation.setEmulatedMedia',{features:[]});
  });
  await check('login role switch, password reveal and error feedback work',async()=>{
    await navigate('/login');
    await evaluate('document.querySelectorAll(".pencil-role-tabs button")[1].click()');await until('!!document.querySelector("#tenant-code")');
    await fill('input[autocomplete=username]','admin');await fill('input[autocomplete=current-password]','incorrect-password');await fill('#tenant-code','demo');
    await evaluate('document.querySelector("button[aria-label=显示密码]").click()');
    assert.equal(await evaluate('document.querySelector("#login-password").type'),'text');
    await evaluate('document.querySelector("form").requestSubmit()');await until('!!document.querySelector(".pencil-login-error")');
    assert.equal(await evaluate('location.pathname'),'/login');
  });
  for(const width of [360,390,768,1440]){
    await check('login fits viewport at '+width+'px with reachable form',async()=>{
      await send('Emulation.setDeviceMetricsOverride',{width,height:900,deviceScaleFactor:1,mobile:false});await navigate('/login');
      assert.ok(await evaluate('document.documentElement.scrollWidth <= innerWidth + 1'));
      await evaluate('document.querySelector(".header-cta").click()');await sleep(300);
      assert.ok(await evaluate('(()=>{const r=document.querySelector("#login-username").getBoundingClientRect();return r.top>=0 && r.bottom<innerHeight})()'));
    });
  }
  await send('Emulation.clearDeviceMetricsOverride');await clear();
  await check('door UI login hides stage control navigation',async()=>{await uiLogin('staff1');assert.equal(await evaluate('[...document.querySelectorAll(".nav-item")].some(n=>n.textContent.includes("舞台控制"))'),false);});
  await check('door direct stage route is blocked by router',async()=>{await navigate(`/events/${eventCode}/stage`);assert.notEqual(await evaluate('location.pathname'),`/events/${eventCode}/stage`);});
  await clear();
  await check('stage staff page uses readable event code successfully',async()=>{
    const actor=await api('/auth/login',{tenantCode:'demo',username:'staff2',password:'staff123'});
    const snapshot=await(await fetch(base+`/api/events/${eventId}/stage/state`,{headers:{Authorization:'Bearer '+actor.accessToken}})).json();
    if(!snapshot.data.current) await api(`/events/${eventId}/stage/call-next`,{},actor.accessToken);
    await uiLogin('staff2');await navigate(`/events/${eventCode}/stage`);await until('document.body.innerText.includes("SIT participant")');
  });
  await check('stage UI completes current person without reading cleared state',async()=>{
    await evaluate(`(()=>{const b=[...document.querySelectorAll('button')].find(b=>b.textContent.includes('完成授位'));if(!b)throw new Error('Complete control missing');b.click()})()`);
    await until('document.body.innerText.includes("暂无登台者")');
    await evaluate(`(()=>{const b=[...document.querySelectorAll('button')].find(b=>b.textContent.includes('呼叫下一位'));b.click()})()`);
    await until('!!document.querySelector("[data-testid=stage-current-name]")');
  });
  await check('stage UI cancellation uses explicit action and confirmation',async()=>{
    await evaluate(`(()=>{const b=[...document.querySelectorAll('button')].find(b=>b.textContent.includes('移出舞台'));if(!b)throw new Error('Cancel control missing');b.click()})()`);
    await until('document.body.innerText.includes("确认移出台上的")');
    await evaluate(`([...document.querySelectorAll('button')].find(b=>b.textContent.trim()==='确认移出')).click()`);
    await until('document.body.innerText.includes("暂无登台者")');
    await evaluate(`(()=>{const b=[...document.querySelectorAll('button')].find(b=>b.textContent.includes('呼叫下一位'));b.click()})()`);
    await until('!!document.querySelector("[data-testid=stage-current-name]")');
  });
  await check('stage UI skipped list permits restoring a skipped person',async()=>{
    await evaluate('document.querySelector("button[title=跳过]").click()');
    await until('document.body.innerText.includes("恢复到队尾")');
    await evaluate(`([...document.querySelectorAll('button')].find(b=>b.textContent.includes('恢复到队尾'))).click()`);
    await until('!document.body.innerText.includes("恢复到队尾")',9000);
  });
  await check('stage control reconciles HTTP state while WebSocket is blocked',async()=>{
    await send('Network.setBlockedURLs',{urls:['*://*/ws*']});await navigate(`/events/${eventCode}/stage`);
    const actor=await api('/auth/login',{tenantCode:'demo',username:'staff2',password:'staff123'});
    const snapshot=await(await fetch(base+`/api/events/${eventId}/stage/state`,{headers:{Authorization:'Bearer '+actor.accessToken}})).json();
    await api(`/events/${eventId}/stage/${snapshot.data.current.queueItemId}/complete`,{},actor.accessToken);
    const next=await api(`/events/${eventId}/stage/call-next`,{},actor.accessToken);
    await until(`document.querySelector('[data-testid=stage-current-name]')?.textContent === ${JSON.stringify(next.current.name)}`,9000);
    await send('Network.setBlockedURLs',{urls:[]});
  });
  await clear();
  await check('platform form login routes to platform overview',async()=>{await uiLogin('platform','platform123');assert.equal(await evaluate('location.pathname'),'/platform/overview');});
  for(const route of ['/platform/overview','/platform/tenants','/platform/accounts','/platform/audit']){
    await check('platform page '+route,async()=>{await navigate(route);assert.equal(await evaluate('location.pathname'),route);assert.ok(await evaluate('document.body.innerText.length>40'));});
  }
  await check('platform direct tenant business route stays in platform',async()=>{await navigate(`/events/${eventCode}/participants`);assert.ok((await evaluate('location.pathname')).startsWith('/platform/'));});
  await clear();
  const studentUser='sit-'+eventId.slice(0,8);
  const fixtureAdmin=await api('/auth/login',{tenantCode:'demo',username:'admin',password:'admin123'});
  const roster=await(await fetch(base+`/api/events/${eventId}/participants?search=SIT-001`,{headers:{Authorization:'Bearer '+fixtureAdmin.accessToken}})).json();
  await api(`/events/${eventId}/student-accounts/${roster.data.items[0].id}/reset-password`,{password:'SIT-Reset-2026!'},fixtureAdmin.accessToken);
  await check('actual student form login displays own event',async()=>{await uiLogin(studentUser,'SIT-Reset-2026!',true);assert.equal(await evaluate('location.pathname'),'/student');});
  await check('student first-login password form submits and QR loads',async()=>{
    await evaluate(`(()=>{const button=[...document.querySelectorAll('button')].find(b=>b.textContent.includes('立即修改'));if(!button)throw new Error('First-login password prompt missing');button.click()})()`);
    await until('document.querySelectorAll("input[type=password]").length === 3');
    await fill('input[autocomplete=current-password]','SIT-Reset-2026!');
    await fill('input[autocomplete=new-password]','SIT-UiChanged-2026!');
    await evaluate(`(()=>{const inputs=[...document.querySelectorAll('input[autocomplete=new-password]')];inputs[1].value='SIT-UiChanged-2026!';inputs[1].dispatchEvent(new Event('input',{bubbles:true}));const button=[...document.querySelectorAll('button')].find(b=>b.textContent.includes('确认修改'));button.click()})()`);
    await until('!document.querySelector("input[type=password]")');
    await until('[...document.images].some(img=>img.src.startsWith("blob:") && img.complete && img.naturalWidth>0)');
    assert.ok(await evaluate('document.body.innerText.includes("SIT-001")'));
  });
  await check('student direct admin route redirects to own portal',async()=>{await navigate(`/events/${eventCode}/participants`);assert.equal(await evaluate('location.pathname'),'/student');});
  await clear();
  const admin=await api('/auth/login',{username:'admin',password:'admin123',tenantCode:'demo'});
  const display=await api(`/events/${eventId}/display-token`,{},admin.accessToken);
  await check('anonymous paired display loads only with read-only fragment token',async()=>{
    await navigate(display.displayPath);await until('document.body.innerText.includes("SIT participant")');
    assert.equal(await evaluate('location.hash'),'');
    assert.equal(await evaluate('localStorage.getItem("lixu_access_token")'),null);
  });
  await check('paired display reload retains device session',async()=>{await send('Page.reload',{ignoreCache:true});await until('document.body.innerText.includes("SIT participant")');});
  await check('display HTTP polling survives blocked WebSocket and becomes visibly stale offline',async()=>{
    await send('Network.setBlockedURLs',{urls:['*://*/ws*']});await send('Page.reload',{ignoreCache:true});
    await until('document.body.innerText.includes("SIT participant")');
    await send('Network.emulateNetworkConditions',{offline:true,latency:0,downloadThroughput:0,uploadThroughput:0});
    await until('document.body.innerText.includes("连接中断")',9000);
    await send('Network.emulateNetworkConditions',{offline:false,latency:0,downloadThroughput:-1,uploadThroughput:-1});
    await until('document.body.innerText.includes("状态已同步")',9000);await send('Network.setBlockedURLs',{urls:[]});
  });
  await check('no unhandled JavaScript exceptions across tested pages',()=>assert.deepEqual(errors,[]));
}finally{
  mkdirSync(output,{recursive:true});
  const report={date:new Date().toISOString(),base,passed:results.filter(x=>x.passed).length,failed:results.filter(x=>!x.passed).length,results};
  writeFileSync(path.join(output,'browser-results.json'),JSON.stringify(report,null,2));
  console.log(`BROWSER: ${report.passed} passed, ${report.failed} failed`);
  try{await send('Browser.close',{},null);}catch{}
  socket?.close();
  chrome.kill();
  if(report.failed)process.exitCode=1;
}
