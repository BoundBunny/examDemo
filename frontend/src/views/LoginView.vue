<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref } from 'vue';
import { useRoute, useRouter } from 'vue-router';
import PencilOrbit from '../components/PencilOrbit.vue';
import StageExperience from '../components/experience/StageExperience.vue';
import BottomRail from '../components/experience/BottomRail.vue';
import Icon from '../components/Icon.vue';
import { login, roleHome } from '../stores/auth';
import eyeMark from '../assets/brand/pencil-eye.svg';

const router=useRouter(), route=useRoute();
const studentMode=computed(()=>route.name==='student-login');
const activeRole=ref(0), tenantCode=ref(''), username=ref(''), password=ref('');
const showPassword=ref(false), loading=ref(false), formError=ref('');
const platformMode=computed(()=>!studentMode.value && activeRole.value===0);
const usernameInput=ref<HTMLInputElement|null>(null);
const heroRef=ref<HTMLElement|null>(null);
const experienceRef=ref<InstanceType<typeof StageExperience>|null>(null);
const railProgress=ref(0), experienceBoundary=ref(Number.POSITIVE_INFINITY);
const railLabels=computed(()=>[studentMode.value?'学生登录':'账号登录','01 · QR 矩阵','02 · 线条手机','03 · 交互爆裂','04 · 立体舞台']);
let pageResizeObserver:ResizeObserver|null=null;
const navHidden=ref(false), experienceInHeader=ref(false), activeSection=ref<'experience'|'sign-in'>('sign-in');
function updateActiveSection(){
 const experience=document.getElementById('experience');
 const atPageEnd=window.scrollY>0&&Math.ceil(window.scrollY+window.innerHeight)>=document.documentElement.scrollHeight;
 const experienceTop=experience?.getBoundingClientRect().top;
 experienceBoundary.value=experienceTop??Number.POSITIVE_INFINITY;
 const scrollState=experienceRef.value?.getScrollState();
 if(scrollState){
  const y=Math.max(0,window.scrollY);
  railProgress.value=y<scrollState.top?y/Math.max(1,scrollState.top):1+scrollState.progress;
 }
 experienceInHeader.value=experienceTop!==undefined&&experienceTop<=1;
 activeSection.value=experienceTop!==undefined&&(experienceTop<=window.innerHeight*.45||atPageEnd)?'experience':'sign-in';
}
let lastScrollY=0, scrollDistance=0, touchY:number|null=null;
function updateNavDirection(delta:number){
 if(Math.abs(delta)<2)return;
 navHidden.value=delta>0;
}
function onPageScroll(){
 updateActiveSection();
 const y=Math.max(0,Math.min(window.scrollY,document.documentElement.scrollHeight-window.innerHeight));
 const delta=y-lastScrollY;
 lastScrollY=y;
 if(y<=0){navHidden.value=false;scrollDistance=0;return;}
 if(!delta)return;
 scrollDistance=Math.sign(delta)===Math.sign(scrollDistance)?scrollDistance+delta:delta;
 if(Math.abs(scrollDistance)>=6){updateNavDirection(scrollDistance);scrollDistance=0;}
}
function onWheelIntent(event:WheelEvent){
 if(event.ctrlKey||Math.abs(event.deltaY)<=Math.abs(event.deltaX))return;
 updateNavDirection(event.deltaY);
}
function onTouchStart(event:TouchEvent){touchY=event.touches.length===1?event.touches[0]!.clientY:null;}
function onTouchMove(event:TouchEvent){
 if(event.touches.length!==1){touchY=null;return;}
 const y=event.touches[0]!.clientY;
 if(touchY!==null&&Math.abs(touchY-y)>=2){updateNavDirection(touchY-y);touchY=y;}
}
function onTouchEnd(){touchY=null;}
onMounted(()=>{
 lastScrollY=window.scrollY;
 updateActiveSection();
 pageResizeObserver=new ResizeObserver(updateActiveSection);
 if(heroRef.value)pageResizeObserver.observe(heroRef.value);
 window.addEventListener('resize',updateActiveSection,{passive:true});
 window.addEventListener('scroll',onPageScroll,{passive:true});
 window.addEventListener('wheel',onWheelIntent,{passive:true});
 window.addEventListener('touchstart',onTouchStart,{passive:true});
 window.addEventListener('touchmove',onTouchMove,{passive:true});
 window.addEventListener('touchend',onTouchEnd,{passive:true});
 window.addEventListener('touchcancel',onTouchEnd,{passive:true});
});
onBeforeUnmount(()=>{
 pageResizeObserver?.disconnect();
 window.removeEventListener('resize',updateActiveSection);
 window.removeEventListener('scroll',onPageScroll);
 window.removeEventListener('wheel',onWheelIntent);
 window.removeEventListener('touchstart',onTouchStart);
 window.removeEventListener('touchmove',onTouchMove);
 window.removeEventListener('touchend',onTouchEnd);
 window.removeEventListener('touchcancel',onTouchEnd);
});
const roles=['平台管理员','院校管理员','现场工作人员'];
const demoAccounts=[
 {label:'平台管理员',username:'platform',password:'platform123',role:0},
 {label:'院校管理员',username:'admin',password:'admin123',role:1},
 {label:'签到工作人员',username:'staff1',password:'staff123',role:2},
 {label:'舞台工作人员',username:'staff2',password:'staff123',role:2},
];
function fill(account:(typeof demoAccounts)[number]){username.value=account.username;password.value=account.password;activeRole.value=account.role;tenantCode.value=account.role===0?'':'demo';formError.value='';}
function selectRole(index:number){activeRole.value=index;formError.value='';if(index===0)tenantCode.value='';}
function scrollToSection(id:string,block:ScrollLogicalPosition='start'){
 document.getElementById(id)?.scrollIntoView({behavior:matchMedia('(prefers-reduced-motion: reduce)').matches?'auto':'smooth',block});
}
function jumpToPageStop(stop:number){
 if(stop<=0)window.scrollTo({top:0,behavior:matchMedia('(prefers-reduced-motion: reduce)').matches?'instant':'smooth'});
 else experienceRef.value?.jumpToScene(stop-1);
}
async function focusLogin(){scrollToSection('sign-in','center');await nextTick();usernameInput.value?.focus({preventScroll:true});}
async function navigateLogin(student:boolean,event:MouseEvent){
 if(event.defaultPrevented||event.button!==0||event.metaKey||event.ctrlKey||event.shiftKey||event.altKey)return;
 event.preventDefault();
 if(student!==studentMode.value)await router.push(student?'/student/login':'/login');
 await focusLogin();
}
async function submit(){
 formError.value='';
 if(!username.value.trim()||!password.value){formError.value='请输入登录账号和密码。';return;}
 if(studentMode.value&&!tenantCode.value.trim()){formError.value='请输入管理员提供的院校编码。';return;}
 loading.value=true;
 try{
  const user=await login(username.value.trim(),password.value,platformMode.value?'':tenantCode.value.trim(),studentMode.value);
  const redirect=typeof route.query.redirect==='string'?route.query.redirect:undefined;
  const safe=redirect?.startsWith('/')&&!redirect.startsWith('//')&&!['/login','/student/login'].includes(redirect);
  await router.replace(user.sysRole==='STUDENT'?'/student':safe?redirect!:roleHome(user.sysRole));
  password.value='';
 }catch(error){formError.value=(error as {message?:string}).message||'登录失败，请检查账号信息后重试。';}
 finally{loading.value=false;}
}
</script>

<template>
  <main class="pencil-login" :class="{'is-experience-active':experienceInHeader}">
    <header class="pencil-header">
      <router-link class="pencil-wordmark" to="/login" aria-label="signature pencil 首页">
        <svg viewBox="0 0 42 30" aria-hidden="true"><path d="M2 15Q21-8 40 15Q21 38 2 15Z" fill="currentColor"/><circle cx="21" cy="15" r="8" fill="#f5df40"/><circle cx="21" cy="15" r="4" fill="currentColor"/></svg>
        <span>signature<br/><b>pencil</b></span>
      </router-link>
      <nav class="pencil-top-nav" :class="{'is-hidden':navHidden}" :inert="navHidden" aria-label="页面导航" @focusin="navHidden=false">
        <a href="#experience" @click.prevent="scrollToSection('experience')" :class="{active:activeSection==='experience'}" :aria-current="activeSection==='experience'?'location':undefined">体验介绍</a>
        <router-link to="/login" custom v-slot="{href}">
          <a :href="href" :class="{active:activeSection==='sign-in'&&!studentMode}" :aria-current="activeSection==='sign-in'&&!studentMode?'page':undefined" @click="navigateLogin(false,$event)">账号登录</a>
        </router-link>
        <router-link to="/student/login" custom v-slot="{href}">
          <a :href="href" :class="{active:activeSection==='sign-in'&&studentMode}" :aria-current="activeSection==='sign-in'&&studentMode?'page':undefined" @click="navigateLogin(true,$event)">学生入口</a>
        </router-link>
      </nav>
      <button class="pencil-dark-button header-cta" @click="focusLogin">进入工作台 <Icon name="edit" :size="22" class="pencil-button-icon"/></button>
    </header>
    <section ref="heroRef" class="pencil-hero" aria-label="signature pencil 登录">
      <div class="pencil-grain" aria-hidden="true"></div>
      <div class="pencil-heading">
        <h1>A point of <em>view.</em><span aria-hidden="true">✳</span></h1>
      </div>
      <div class="pencil-login-grid">
        <section class="pencil-art-column" aria-label="眼睛与铅笔互动">
          <PencilOrbit />
          <div class="pencil-art-note"><span>THE CEREMONY / YOUR PERSPECTIVE</span><p>目光所至，每一刻都有序。</p><small>移动鼠标，让好奇心找到自己的方向。</small></div>
        </section>
        <section id="sign-in" class="pencil-signin" aria-labelledby="login-title">
          <h2 id="login-title">{{ studentMode?'学生登录':'账号登录' }}</h2>
          <p class="pencil-form-intro">{{ studentMode?'登录，查看属于你的典礼。':'登录，让每一场典礼有序发生。' }}</p>
          <div v-if="!studentMode" class="pencil-role-tabs kn-tabs" aria-label="登录身份">
            <button v-for="(role,index) in roles" :key="role" type="button" class="kn-tab" :class="{selected:activeRole===index}" :aria-pressed="activeRole===index" @click="selectRole(index)">{{ role }}</button>
          </div>
          <div v-else class="pencil-student-label">STUDENT ACCESS <span>学生专属入口</span></div>
          <form class="pencil-login-form" @submit.prevent="submit" :aria-busy="loading">
            <div class="pencil-field pencil-tenant-field" :class="{'is-reserved':platformMode}" :inert="platformMode" :aria-hidden="platformMode?true:undefined">
              <label for="tenant-code">院校编码 <span>{{ studentMode?'必填':'同名账号需填写' }}</span></label>
              <div class="pencil-input-shell">
                <Icon name="building" class="pencil-input-icon"/>
                <input id="tenant-code" v-model="tenantCode" placeholder="请输入院校编码" :required="studentMode" :disabled="platformMode" autocomplete="organization"/>
              </div>
            </div>
            <div class="pencil-field">
              <label for="login-username">登录账号</label>
              <div class="pencil-input-shell">
                <Icon name="user" class="pencil-input-icon"/>
                <input id="login-username" ref="usernameInput" v-model="username" placeholder="请输入账号" autocomplete="username" autocapitalize="none" spellcheck="false" required/>
              </div>
            </div>
            <div class="pencil-field">
              <label for="login-password">密码</label>
              <div class="pencil-input-shell pencil-password-wrap"><svg class="pencil-input-icon" viewBox="0 0 16 16" fill="currentColor" aria-hidden="true"><path d="M8 1a2 2 0 0 1 2 2v4H6V3a2 2 0 0 1 2-2zm3 6V3a3 3 0 0 0-6 0v4a2 2 0 0 0-2 2v5a2 2 0 0 0 2 2h6a2 2 0 0 0 2-2V9a2 2 0 0 0-2-2z"/></svg><input id="login-password" v-model="password" :type="showPassword?'text':'password'" placeholder="请输入密码" autocomplete="current-password" required/><button type="button" :aria-label="showPassword?'隐藏密码':'显示密码'" :title="showPassword?'隐藏密码':'显示密码'" :aria-pressed="showPassword" aria-controls="login-password" @click="showPassword=!showPassword"><svg class="pencil-password-eye" viewBox="0 0 42 30" aria-hidden="true"><path d="M2 15Q21-8 40 15Q21 38 2 15Z" fill="currentColor"/><circle cx="21" cy="15" r="8" fill="#f5df40"/><circle cx="21" cy="15" :r="showPassword?4:5.5" fill="currentColor"/></svg></button></div>
            </div>
            <p v-if="formError" class="pencil-login-error" role="alert">{{ formError }}</p>
            <button class="pencil-dark-button pencil-submit" type="submit" :disabled="loading"><span>{{ loading?'登录中…':studentMode?'进入我的典礼':'登录工作台' }}</span><Icon name="edit" :size="22" class="pencil-button-icon"/></button>
          </form>
          <p class="pencil-access-note">{{ studentMode?'账号由管理员发放，学生仅可查看本人二维码与状态。':'账号由所属院校管理员发放。如需开通，请联系管理员。' }}</p>
          <details v-if="!studentMode" class="pencil-demo"><summary>体验演示账号 <span>+</span></summary><div class="kn-demo"><button v-for="account in demoAccounts" :key="account.username" type="button" @click="fill(account)"><b>{{ account.label }}</b><span>{{ account.username }} / 演示</span></button></div></details>
          <div class="pencil-form-foot"><img :src="eyeMark" alt=""/><span>YOUR PERSPECTIVE IS YOUR SIGNATURE.</span></div>
        </section>
      </div>
    </section>
    <StageExperience ref="experienceRef" @sign-in="focusLogin" />
    <BottomRail :progress="railProgress" :labels="railLabels" :experience-boundary="experienceBoundary" @jump="jumpToPageStop" />
  </main>
</template>
