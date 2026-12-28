// SPDX-License-Identifier: GPL-3.0-only
// Run with Node and Playwright at the repository root. No radio or network access.
'use strict';
const {chromium}=require('playwright');
const assert=require('node:assert/strict'),fs=require('fs'),path=require('path');
const read=name=>fs.readFileSync('assets/'+name,'utf8');
const documentHTML=read('index.html').replace('/*STYLE*/',()=>read('style.css')).replace('/*SCRIPT*/',()=>read('panel.js'));
assert.equal(documentHTML.split('/*PANEL*/').length,2);
const output=process.argv[2];
if(output)fs.mkdirSync(output,{recursive:true});
const idle={brand:'moyu',app:'gan',order:3,phase:'IDLE',profile:'B',stage:'OFF',cap:'ON',running:false,
   ready:false,autoMotion:true,fast:true,scAuto:true,devices:[],moves:[],suggestion:'GAN356iCarry',battery:-1};
const solved=n=>Array.from('URFDLB',f=>f.repeat(n*n)).join('');
const device={id:'9-1',name:'QY-QYSC-S-1234',tail:'1234',brand:'qiyi',target:'gan',order:3,known:true,available:true,rssi:-52};
const scan={order:3,running:true,brand:'qiyi',phase:'SCAN',session:'9',devices:[device],lastTest:true};
const broadcast={...scan,ready:true,phase:'RUN',stage:'ADVERTISING',alias:'GAN356iCarry',namedAdv:true,
  protocol:'奇艺 QYSC',selected:device,ganTicket:'9-1',turns:0,battery:81,solved:true,faces:solved(3)};
const live={...broadcast,stage:'SUBSCRIBED',ganTicket:'',ganStateSent:true,exchange:true,ganCommands:2,
  ganStateAsked:true,linkMoves:24,turns:24,submitted:24,moves:['R','U','U′','R′'],ganBound:true};
const invalid={...live,exchange:false,ganStateAsked:false,ganCommands:0,ganInvalid:3,ganBound:false,rescueTicket:'9-3-1'};
const pending={...broadcast,stage:'NAME',namedAdv:false,ganTicket:'',match:false};
const fresh={...broadcast,directTicket:'9-direct-1-0-1-ADVERTISING'};
const alternate={...broadcast,serviceFirst:true,directBoth:true};
const other={...alternate,directModelTicket:'9-switch-2-0-2-ADVERTISING',directModel:'GAN Gen4 (i4)'};
const failed={...invalid,directTicket:'9-direct-1-1-1-SUBSCRIBED'};
const proof={...live,ganBound:false,directVerified:true,directKnown:true};
const g2m={order:2,brand:'gan',app:'moyu',g2mGyro:true};
const g2mlive={...live,...g2m,ganBound:false,session:'10',protocol:'GAN Gen4',alias:'WCU_MY22_A012',faces:solved(2),
  selected:{name:'GAN251Ui_A012',tail:'A012'},g2mLog:'已连接\n已订阅',poseCount:186,poseSent:180};
const qi={...live,brand:'gan',app:'qiyi',alias:'QY-QYSC-S-2345',protocol:'GAN Gen4',
  selected:{name:'GAN356iCarry',tail:'2345'},ganBound:false,outputMtu:247,qyHello:1,qyUncertain:1,qyCleared:1};
const remembered={...broadcast,ganReuse:true,ganSaved:true,ganTicket:'',forgetTicket:'9-reset-3-1'};
const ready={...live,ganBound:false,ganReuse:true,ganSaved:true,ganVerified:true};
const waiting={...remembered,buddyRole:1,buddyWaiting:true,
  buddyText:'常用协助已开启 30 秒。可直接连接，也可打开协助设备自动核对。'};
const help={buddyRole:2,buddyText:'正在等常用中转手机。请保持此页打开，最多等待 45 秒。',buddyWaiting:true};
const expired={...remembered,buddyRole:1,buddyWaiting:false,buddyText:'未收到常用设备回传，可直接试连或手动核对。'};
const cubeApps=['moyu','gan','qiyi'];
const widths=[[320,568],[360,720],[390,844],[393,850],[412,915],[768,1024],[844,390]];
async function run(){
 const browser=await chromium.launch({headless:true,executablePath:process.env.CB_BROWSER||undefined,
   args:['--disable-gpu','--disable-background-networking']});
 try{
  const p=await browser.newPage({viewport:{width:390,height:844},isMobile:true,hasTouch:true});
  p.setDefaultTimeout(8000);
  const issues=[];
  p.on('pageerror',e=>issues.push(e.message));
  p.on('request',r=>issues.push(r.url()));
  const loc=id=>p.locator('#'+id);
  const shown=id=>loc(id).isVisible();
  const paint=v=>p.evaluate(state=>window.update(state),{...idle,...v});
  const tap=async (id,expected)=>{
   await loc(id).tap();
   assert.deepEqual(await p.evaluate(()=>window.actions.splice(0)),expected?[expected]:[],id);
  };
  const change=async name=>{
   await tap(name+'Panel',['panel',name]);
   for(const value of ['simple','full'])
    assert.equal(await loc(value+'Panel').getAttribute('aria-pressed'),String(value===name));
  };
  async function load(value){
   await p.goto('about:blank');
   await p.setContent(documentHTML.replace('/*PANEL*/',value));
   await p.evaluate(()=>{window.actions=[];window.Native={send:(cmd,arg)=>window.actions.push([cmd,arg])}});
   await paint({});
  }
  const snap=async name=>{
   if(output){
    await p.evaluate(()=>window.scrollTo(0,0));
    await p.screenshot({path:path.join(output,name+'.png'),fullPage:true});
   }
  };
  await load('simple');
  assert(await shown('start')&&await shown('assistGan')&&await shown('solo'));
  assert.equal(await loc('order3').getAttribute('aria-pressed'),'true');
  for(const id of ['scMode','motionChoice','speedChoice','aliasCard','variant','twoLogs','savedOptions','performancePanel','healthRow'])
   assert(!await shown(id),id);
  assert.match(await loc('how').innerText(),/只装中转端.*魔方星球/);
  await snap('simple-home');
  assert(await shown('buddySetup')&&!await shown('buddyStatus')&&!await shown('forgetGan'));
  await tap('buddySetup',['buddySetup','']);
  await paint({...help,forgetTicket:'3-all-moyu'});
  assert(await shown('buddyStatus')&&!await shown('buddyRetry')&&await shown('forgetGan'));
  assert.match(await loc('how').innerText(),/本机协助/);
  assert((await loc('buddyStatus').boundingBox()).y<(await loc('brands').boundingBox()).y);
  await tap('forgetGan',['forgetGan','3-all-moyu']);
  await paint(help);await snap('helper-home');
  await paint({...help,buddyWaiting:false,buddyText:'未发现相符的请求，请再试一次。'});
  await tap('buddyRetry',['buddyRetry','']);
  await paint(remembered);
  assert(!await shown('ganAddress')&&await shown('forgetGan')&&!await shown('buddySetup'));
  assert.match(await loc('nameHint').innerText(),/已载入/);
  await snap('simple-reuse');
  await change('full');await tap('forgetGan',['forgetGan','9-reset-3-1']);
  await paint(waiting);
  assert(await shown('buddyStatus')&&!await shown('buddyRetry'));
  await change('simple');await snap('relay-check');
  await paint(expired);await tap('buddyRetry',['buddyRetry','']);
  await paint({...ready,ganVerified:false,ganCommands:0});
  assert.match(await loc('boundNote').innerText(),/等待/);
  await paint(ready);
  assert(!await shown('forgetGan')&&!await shown('buddyStatus'));
  assert.match(await loc('boundNote').innerText(),/已沿用/);
  await snap('simple-verified');
  await paint({...live,ganRemember:true,ganVerified:true,ganSaved:true});
  assert.match(await loc('boundNote').innerText(),/已记住/);
  await paint({...invalid,ganReuse:true,buddyRole:1});
  assert.match(await loc('scStatus').innerText(),/常用协助设备/);
  assert(await shown('rescueGan')&&!await shown('buddyStatus'));
  await paint({...broadcast,ganStale:true});
  assert.match(await loc('nameHint').innerText(),/已失效/);
  await paint({...g2m,...help,forgetTicket:'expired'});
  assert(!await shown('buddySetup')&&!await shown('forgetGan')&&!await shown('buddyStatus'));
  await paint({});
  await tap('simplePanel',null);
  await tap('assistGan',['assistGan','']);
  await tap('start',['start','']);await tap('solo',['solo','']);
  await change('full');assert(await shown('scMode')&&await shown('aliasCard'));
  await tap('fullPanel',null);
  // Load using the same native-injected preference, then return to the default layout.
  await load('full');
  assert(await shown('motionChoice')&&await shown('speedChoice'));
  assert.equal(await loc('fullPanel').getAttribute('aria-pressed'),'true');
  await change('simple');
  await paint({scAuto:false,scFour:true,autoMotion:false});
  assert.match(await loc('optionsText').innerText(),/i4.*陀螺仪已关/);
  await tap('savedOptions',['panel','full']);
  assert.equal(await loc('scCompat').getAttribute('aria-pressed'),'true');
  assert.equal(await loc('motionSwitch').getAttribute('aria-checked'),'false');
  await change('simple');
  for(const [s,expected] of [[{brand:'gan',app:'moyu',profile:'A'},'方案 A'],
        [{brand:'gan',app:'qiyi',qyHistory:true},'历史步骤'],[{fast:false},'标准模式']]){
    await paint(s);assert((await loc('optionsText').innerText()).includes(expected));
    assert(!await shown('scMode')&&!await shown('variant')&&!await shown('speedChoice'));
  }
  await paint({cap:'PERMISSION',permissionHint:'搜索前需允许附近设备。'});
  assert(await shown('msg'));await tap('ble',['permissions','']);
  await paint({restorable:true,nameStatus:'请检查系统蓝牙名。',hasDrop:true});
  assert(await shown('restoreName')&&await shown('viewDrop'));
  await paint(scan);await snap('simple-scan');
  const row=await p.locator('.device').first().elementHandle();
  await change('full');await change('simple');
  assert(await row.evaluate(el=>el.isConnected));
  await row.tap();
  assert.deepEqual(await p.evaluate(()=>actions.splice(0)),[['connect','9-1']]);
  for(const mode of ['simple','full']){
   if(mode==='full')await change(mode);
   await paint(pending);
   assert(await shown('tempName')&&await shown('keepName')&&!await shown('retryDirect')&&!await shown('ganAddress'));
   await snap(mode+'-name');
   await tap('tempName',['tempName','9']);await tap('keepName',['keepName','9']);
   await paint({...pending,naming:true});
   assert(!await shown('tempName')&&!await shown('keepName')&&!await shown('retry'));
   await paint(fresh);await snap(mode+'-direct');
   assert.match(await loc('how').innerText(),/iPad.*GAN356iCarry/);
   if(mode==='simple'){
    assert(await shown('directSummary')&&!await shown('retryDirect')&&!await shown('ganAddress'));
    await loc('directSummary').tap();
    await paint({...fresh,battery:80});
    assert(await shown('ganAddress'));await snap('simple-options');
   }
   assert(await shown('retryDirect')&&!await shown('rescueGan'));
   await tap('retryDirect',['retryDirect',fresh.directTicket]);
   await paint(failed);await snap(mode+'-alternate');
   assert(await shown('retryDirect')&&await shown('rescueGan'));
   await tap('retryDirect',['retryDirect',failed.directTicket]);
   for(const diff of [{ganReuse:true},{ganBound:true},{directBoth:true},{ganCommands:1},{ganControls:1},{directTicket:''},
     {recovering:true},{writing:true},{approval:true},{stage:'CONNECTED'},{order:2},{app:'qiyi'},{solo:true}]){
      await paint({...failed,...diff});assert(!await shown('retryDirect'),JSON.stringify(diff));
   }
   await paint({...failed,queued:1});assert(await loc('retryDirect').isDisabled());
   await paint(alternate);assert(!await shown('retryDirect'));assert.match(await loc('stage').innerText(),/服务优先/);
   await paint(other);assert(await shown('retryDirectModel')&&!await shown('retryDirect'));
   assert.match(await loc('retryDirectModel').innerText(),/GAN Gen4/);await snap(mode+'-model');
   await tap('retryDirectModel',['retryDirectModel',other.directModelTicket]);
   const errorModel={...failed,directTicket:'',directBoth:true,directModelTicket:'9-switch-2-1-2-SUBSCRIBED',directModel:'GAN Gen4 (i4)'};
   await paint(errorModel);assert(await shown('retryDirectModel')&&await shown('rescueGan'));
   await tap('retryDirectModel',['retryDirectModel',errorModel.directModelTicket]);
   for(const diff of [{scAuto:false},{directBoth:false},{ganReuse:true},{ganBound:true},{ganCommands:1},{writing:true},{order:2},{stage:'CONNECTED'}]){
    await paint({...errorModel,...diff});assert(!await shown('retryDirectModel'),JSON.stringify(diff));
   }
   await paint(proof);assert(!await shown('retryDirect')&&!await shown('rescueGan'));
   assert.match(await loc('how').innerText(),/查询.*回执.*跟转/);
   await snap(mode+'-confirmed');
   await paint({...proof,directVerified:false,ganStateAsked:false,ganCommands:0,ganControls:1});
   assert(await shown('scStatus'));assert.match(await loc('how').innerText(),/等待图案查询/);
   if(mode==='full')await change('simple');
  }
  await paint(broadcast);
  assert(await shown('ganAddress')&&await shown('ganCheckHelp'));
  assert(!await shown('assistGan'));await snap('simple-verify');
  await change('full');await change('simple');
  await tap('ganAddress',['ganAddress','9-1']);
  await paint({...broadcast,ganBound:true});assert(!await shown('ganAddress'));
  assert.match(await loc('nameHint').innerText(),/复查/);
  await paint(invalid);
  assert(await shown('rescueGan')&&!await shown('syncGan'));
  await change('full');await change('simple');
  await tap('rescueGan',['rescueGan','9-3-1']);
  await paint({...invalid,ganBound:true});
  assert(!await shown('rescueGan'));assert.match(await loc('scStatus').innerText(),/无需再次/);
  await paint(live);await snap('simple-live');
  assert(await shown('boundNote')&&await shown('state')&&await shown('report')&&!await shown('rescueGan'));
  assert(!await shown('performancePanel')&&!await shown('scStatus'));
  await tap('syncGan',['syncGan','9']);
  const cells=await p.locator('.face i').elementHandles();
  assert.equal(cells.length,54);
  await change('full');assert(await shown('performancePanel')&&await shown('scStatus'));
  await change('simple');assert(await cells[0].evaluate(e=>e.isConnected));
  for(const n of [7,2,0]){
   await paint({...live,queued:n});
   assert.equal(await shown('queueAlert'),n>0);
   assert.equal(await loc('syncGan').isDisabled(),n>0);
  }
  await paint({...live,approval:true,ticket:15});
  assert(await shown('approve'));assert(await p.locator('[data-cmd=approve]').isDisabled());
  await change('full');await change('simple');
  assert(await shown('approve'));
  await p.waitForSelector('[data-cmd=approve]:enabled');
  await p.locator('[data-cmd=approve]').tap();
  assert.deepEqual(await p.evaluate(()=>actions.splice(0)),[['approve','15']]);
  await change('full');await change('simple');
  assert(await p.locator('[data-cmd=approve]').isDisabled());
  await paint({...live,approval:false,writing:true});
  assert(!await shown('approve')&&!await shown('syncRow'));
  await paint(qi);
  assert(await shown('qyWarning')&&await shown('qiNotice'));
  await paint({...live,app:'moyu',wcuTicket:'9-1-3',myCommands:1});
  assert(await shown('restartWcu'));await tap('restartWcu',['restartWcu','9-1-3']);
  await paint({...live,solo:true,stage:'OFF',checked:24});
  assert(await shown('loop')&&!await shown('out')&&!await shown('aliasCard'));
  await paint(g2m);await snap('simple-g2m');
  assert(await shown('gyroSwitch')&&await shown('twoCredits')&&!await shown('assistGan'));
  await tap('start',['start','']);
  await paint(g2mlive);
  assert(await shown('sync'));
  await paint({...g2mlive,approval:true,ticket:387,fromPhone:false});
  assert(await shown('approve') && !await shown('sync'));
  assert.match(await loc('syncTitle').innerText(),/WCU CUBE.*复原/);
  await paint({...g2mlive,reset:'实体回读已确认复原。'});
  assert(await shown('reset') && await shown('sync'));
  await paint(g2mlive);
  await change('full');assert(await shown('twoLogs'));
  await change('simple');assert(!await shown('twoLogs'));
  assert.match(await loc('twoCredits').innerText(),/hjleva/);
  await tap('gyroSwitch',['g2mOff','10']);
  await paint({...g2mlive,g2mGyro:false});await tap('gyroSwitch',['g2mOn','10']);
  await paint({...g2m,brand:'moyu',app:'gan'});assert(await shown('unverified'));
  await paint({...live,poseOnline:true,poseCount:8,forwardPose:true,motionSupported:true});
  assert(await shown('motion')&&await shown('poseOff'));
  await paint({...live,recovering:true});assert(await shown('phase')&&!await shown('syncGan'));
  await tap('report',['report','']);await tap('stop',['stop','']);

  // Repeated in-place transitions during bursts must never change the relay or replace the net.
  for(const state of [live,g2mlive]){
   await paint(state);
   const result=await p.evaluate(v=>{
    const cells=Array.from(document.querySelectorAll('.face i'));
    for(let i=1;i<=320;i++){
     if(i%5===0)document.getElementById(i%10===0?'simplePanel':'fullPanel').click();
     window.update({...v,turns:i,linkMoves:i,poseCount:2*i,tx:i+1,tps:20,submitted:i});
    }
    return {connected:cells.every(el=>el.isConnected),count:cells.length,
      turns:document.getElementById('turns').textContent,actions:actions.splice(0)};
   },{...idle,...state});
   assert.equal(result.turns,'320');assert(result.connected);assert.equal(result.count,6*state.order*state.order);
   assert.deepEqual(result.actions,Array.from({length:64},(_,i)=>['panel',i%2===0?'full':'simple']));
  }
  const fixtures=cubeApps.flatMap(brand=>cubeApps.map(app=>({brand,app}))).concat([
   g2m,{...g2m,brand:'moyu',app:'gan'},scan,broadcast,invalid,live,g2mlive,qi,remembered,ready,waiting,help,expired,pending,fresh,alternate,failed,proof,other,{...broadcast,ganStale:true},{...invalid,ganReuse:true,buddyRole:1},
   {...live,approval:true,ticket:95},{...live,queued:10},{...scan,devices:[{...device,name:'QY-'+('x'.repeat(56))}]},
   {brand:'qiyi',app:'gan',autoMotion:false,scAuto:false,scI3:true,fast:false},{...live,turns:20000,selected:{...device,name:'a'.repeat(44)}}]);
  const measures=[];
  for(const [width,height] of widths){
   await p.setViewportSize({width,height});
   for(const simple of [true,false]){
    if(!simple)await change('full');
    const measurements=await p.evaluate(({idle,fixtures,simple})=>{
     const el=id=>document.getElementById(id);
     const rows=[];
     for(const [n,v] of fixtures.entries()){
      const state={...idle,...v};window.update(state);window.scrollTo(0,0);
      const button=el(state.brand===state.app?'solo':'start');
      const cta=Math.round(button.getBoundingClientRect().bottom);
      const overflow=document.documentElement.scrollWidth-window.innerWidth;
      const art=el('drawing').getBoundingClientRect(),heading=el('right').getBoundingClientRect();
      const overlap=art.width>0&&heading.right>art.left+1&&heading.top<art.bottom&&heading.bottom>art.top;
      if(overflow>0||overlap)throw new Error(JSON.stringify({simple,n,w:innerWidth,overflow,overlap,art,heading}));
      if(simple&&n<=10&&innerHeight>=568&&(cta>innerHeight||cta<1))throw Error('primary action below fold '+JSON.stringify([n,innerWidth,cta]));
      if(simple&&v.running&&el('stop').offsetHeight<44)throw Error('stop is inaccessible');
      if(el('simplePanel').offsetHeight<40||el('fullPanel').offsetHeight<40)throw Error('panel choice too small');
      if(n===1)rows.push({height:document.documentElement.scrollHeight,cta});
     }
     return rows[0];
    },{idle,fixtures,simple});
    measures.push({width,simple,...measurements});
    if(!simple)await change('simple');
   }
  }
  // Simulate increased WebView text sizes independently from viewport scaling.
  let large=0;
  for(const [width,height] of widths){
   await p.setViewportSize({width,height});
   large+=await p.evaluate(({idle,fixtures})=>{
    const css=document.createElement('style');document.head.appendChild(css);
    let count=0;
    for(const ratio of [125,140]){
     css.textContent='body{-webkit-text-size-adjust:'+ratio+'%}';
     for(const mode of ['full','simple']){
      document.getElementById(mode+'Panel').click();
      for(const v of fixtures){
       window.update({...idle,...v});
       const box=id=>document.getElementById(id).getBoundingClientRect();
       const overlap=(a,b)=>a.width&&b.width&&a.right>b.left&&a.left<b.right&&a.bottom>b.top&&a.top<b.bottom;
       for(const [a,b] of [['right','drawing'],['how','drawing'],['creator','ble'],['creator','panelChoice'],['syncHint','sync'],['syncHint','replace']]){
        if(overlap(box(a),box(b)))throw Error([innerWidth,mode,ratio,a,b,v.brand,v.app].join(' '));
       }
       if(document.documentElement.scrollWidth>innerWidth)throw Error('overflow '+[innerWidth,mode,ratio,v.brand,v.app]);
       count++;
      }
     }
    }
    css.remove();
    return count;
   },{idle,fixtures});
  }
  assert.deepEqual(issues,[]);
  if(output)fs.writeFileSync(path.join(output,'panels.json'),JSON.stringify(measures,null,2));
  console.log('Panel modes PASS: '+(fixtures.length*widths.length*2)+' layouts across '+widths.length+' viewports, '+large+' larger-font cases, '+
   'saved view injection, search, approval, sync, GAN broadcast and recovery, timing warning, G2M, solo, '+
   '640 live updates and 128 panel changes with no relay actions, zero network calls.');
 }finally{await browser.close()}
}
run().catch(e=>{console.error(e.stack);process.exitCode=1});
