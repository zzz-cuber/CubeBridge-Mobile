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
  assert.match(await loc('how').innerText(),/两台已有设备.*无需开发板/);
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
  await paint({carryRoute:true,carryBoard:true});
  assert(await shown('carryOptions') && await loc('carryBoard').getAttribute('aria-pressed')==='true');
  assert.match(await loc('speedHint').innerText(),/等待安卓回调/);
  await snap('carry-default');
  await paint({carryRoute:true,carryBoard:true,packetMode:'off'});
  assert(await shown('packetStart') && !await shown('packetBar'));
  await snap('packet-select');await tap('packetStart',['packets','']);
  await paint({carryRoute:true,carryBoard:true,packetMode:'armed'});
  assert(await shown('packetBar') && !await shown('packetMark'));
  await snap('packet-armed');await tap('packetOpen',['packets','']);
  await paint({...live,packetMode:'active',ganStateReplies:0});
  assert(await shown('packetMark'));assert(!await p.locator('#out.ganReady').count());
  await paint({...live,packetMode:'active',ganStateReplies:1,tx:30});
  assert.equal(await p.locator('#out.ganReady').count(),1);
  await paint({...invalid,packetMode:'active',ganStateReplies:0,brand:'moyu',protocol:'魔域 MY3',
    selected:{...device,brand:'moyu',name:'WCU_MY3_1234'},turns:4,submitted:4,linkMoves:4,tx:7,
    ganInvalid:2,ganBeforeFirst:2,carryRoute:true,carryBoard:true});
  assert(!/undefined|NaN/.test(await p.locator('body').innerText()));
  await snap('packet-live');await tap('packetMark',['markAttempt','']);await tap('packetOpen',['packets','']);
  await paint({lastTest:true,packetMode:'waiting'});assert(await loc('packetOpen').isDisabled());
  await paint({note:'转译已停，安卓已报告目标设备断开。',closeState:'ack',lastTest:true,packetMode:'ready'});
  assert(!await shown('packetMark') && await shown('packetOpen'));
  await snap('packet-save');await tap('packetOpen',['packets','']);
  await paint({carryRoute:true,carryBoard:true});
  await tap('carryCompat',['carryStyle','compat']);
  await paint({carryRoute:true,carryBoard:false});
  assert.match(await loc('carryHint').innerText(),/2\.5/);
  await tap('carryBoard',['carryStyle','board']);
  await paint({scI3:true,scAuto:false,carryRoute:false});
  assert(!await shown('carryOptions') && await loc('carryBoard').isDisabled());
  await paint({...live,carryRoute:true,carryBoard:true,carryStyle:'开发板顺序'});
  assert(!await shown('carryOptions') && await loc('carryCompat').isDisabled());
  await paint({note:'转译已停，等待安卓报告目标设备断开。',closeState:'waiting',lastTest:true});
  assert(await shown('stopResult') && await loc('stopText').isVisible());
  await paint({carryRoute:true,carryBoard:true,scAuto:false,note:'转译已停，安卓已报告目标设备断开。',closeState:'ack',lastTest:true});
  assert.equal(await loc('stopResult').getAttribute('data-result'),'ack');
  assert.match(await loc('stopText').innerText(),/已报告/);
  await snap('stop-ack');
  await tap('stopReport',['report','']);
  await paint({carryRoute:true,carryBoard:true,scAuto:false,note:'转译已停，目标断开未确认。请在原版 App 断开并刷新设备页。',closeState:'warning',lastTest:true});
  assert.equal(await loc('stopResult').getAttribute('data-result'),'warning');
  assert.match(await loc('stopText').innerText(),/未确认/);
  await snap('stop-warning');
  await paint({});assert(!await shown('stopResult'));
  await tap('fullPanel',null);
  // Load using the same native-injected preference, then return to the default layout.
  await load('full');
  assert(!await shown('motionChoice')&&await shown('speedChoice'));
  assert.equal(await loc('fullPanel').getAttribute('aria-pressed'),'true');
  await change('simple');
  await paint({scAuto:false,scFour:true,autoMotion:false});
  assert.match(await loc('optionsText').innerText(),/i4/);
  await tap('savedOptions',['panel','full']);
  assert.equal(await loc('scCompat').getAttribute('aria-pressed'),'true');
  assert.equal(await loc('motionSwitch').count(),0);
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
  const opening={...invalid,ganInvalid:2,ganIssue:true,ganOpenTitle:'首步回执前有写入未识别',
    ganOpenCounts:'有效指令 0 · 图案查询 0 次\n未识别 2 条（首步回执前 2 条）',
    ganOpenHelp:'请先保存摘要。若练习页不跟转，停手后换方式直连一次，再用魔方星球重连。',
    directTicket:'open-2',fourPhase:'idle',fourKey:'9-8',canMini:true};
  await paint(opening);
  assert(await shown('ganOpening')&&await shown('ganOpenReport')&&!await shown('syncGan'));
  assert.match(await loc('ganOpenCounts').innerText(),/首步回执前 2 条/);
  assert(await p.evaluate(()=>document.getElementById('ganOpening').getBoundingClientRect().bottom<=document.getElementById('oneTools').getBoundingClientRect().top+1));
  await snap('gan-opening');await tap('ganOpenReport',['report','']);
  await tap('retryDirect',['retryDirect','open-2']);await tap('rescueGan',['rescueGan','9-3-1']);
  await paint({...opening,ganCommands:1,ganIssue:false,exchange:true,directTicket:'',rescueTicket:''});
  assert(!await shown('ganOpening')&&!await shown('retryDirect')&&!await shown('rescueGan')&&await shown('syncGan'));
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
  const nameless={...broadcast,brand:'gan',app:'moyu',alias:'WCU_MY32_1122',selected:{name:'GANi4_1234',tail:'1234'},protocol:'GAN Gen4',namedAdv:false,match:false,ganTicket:''};
  await paint(nameless);
  assert.match(await loc('advLabel').innerText(),/建议名.*未带名称/);
  assert(await shown('tempName'));await snap('steps-unnamed');
  await paint({...nameless,match:true,namedAdv:true});
  assert.match(await loc('advLabel').innerText(),/广播已带名称/);
  assert(!await shown('tempName'));
  const session3={...live,solo:true,stage:'OFF',checked:24,canMini:true};
  const four={...live,turns:0,submitted:0,linkMoves:0,moves:[],canMini:true,fourKey:'9-10',fourPhase:'idle',fourCount:0,
    fourHint:'先在原版 App 打开练习，核对起始图案。白顶绿前，慢拧四步。'};
  const moving={...four,turns:2,submitted:2,linkMoves:2,moves:['R','U'],solved:false,
    faces:'UUUUUUFFFUBBRRRRRRRRRFFDFFDDDBDDBDDBFFDLLLLLLLLLUBBUBB',fourKey:'9-13',fourPhase:'move',fourCount:2,fourHint:'现在拧 U′，等下一步提示。'};
  const ask={...four,turns:4,submitted:4,linkMoves:4,moves:['R','U','U′','R′'],fourKey:'9-19',fourPhase:'ask',fourCount:4,
    fourHint:'手机已收到四次发送回调。原版练习页是否每步都跟转，并回到起始图案？'};
  for(const [width,height] of [[320,568],[360,720],[393,850]]){
   await p.setViewportSize({width,height});
   await paint(session3);
   assert(await shown('oneTools')&&!await shown('stepsBegin')&&await shown('mini'));
   await tap('mini',['mini','9']);
   await paint(four);
   assert(await shown('stepsBegin')&&await shown('mini')&&!await shown('fourTest'));
   for(const name of ['mini','stepsBegin']){
     const box=await loc(name).boundingBox();
     assert(box.x>=0 && box.x+box.width<=width+0.1 && box.height>=40,name);
     await tap(name,[name,name==='mini'?'9':'9-10']);
   }
   await paint(moving);
   assert(await shown('fourTest')&&await shown('stepsStop')&&!await shown('stepsYes'));
   assert.equal(await loc('fourStrip').locator('.ok').count(),2);
   assert.equal(await loc('fourStrip').locator('.now').textContent(),'U′');
   await tap('stepsStop',['stepsStop','9-13']);
   await paint(ask);
   assert(await shown('stepsYes')&&await shown('stepsNo')&&!await shown('stepsBegin'));
   assert(await p.evaluate(()=>document.documentElement.scrollWidth<=window.innerWidth));
   await snap('steps-'+width);
   await tap('stepsNo',['stepsNo','9-19']);
  }
  await p.setViewportSize({width:390,height:844});
  await paint(moving);await snap('steps-move');
  await paint({...moving,fourPhase:'sent'});assert.equal(await loc('fourStrip').locator('.hold').count(),1);
  await paint(ask);await snap('steps-ask');await tap('stepsYes',['stepsYes','9-19']);
  for(const fourPhase of ['retry','match','miss']){
   await paint({...(fourPhase==='retry'?moving:ask),fourPhase,fourKey:'9-20',fourHint:'上一步还没有发送回调。请跟着提示慢拧，一次只转一面。'});
   assert(await shown('stepsBegin')&&!await shown('askSteps')&&!await shown('stepsStop'));
   if(fourPhase==='retry')await snap('steps-retry');
   await tap('stepsBegin',['stepsBegin','9-20']);
  }
  await paint({...g2mlive,canMini:true,fourKey:'10-1',fourPhase:'idle'});
  await tap('mini',['mini','10']);await tap('stepsBegin',['stepsBegin','10-1']);
  for(const prevent of [{approval:true},{writing:true},{recovering:true},{ready:false},{solo:true},{stage:'CONNECTED'},{fourKey:''}]){
   await paint({...ask,...prevent});
   assert(!await shown('stepsBegin')&&!await shown('stepsYes')&&!await shown('stepsNo'));
   if(prevent.approval||prevent.writing||prevent.recovering||prevent.ready===false)assert(!await shown('mini'));
   await p.evaluate(()=>{for(const id of ['stepsBegin','stepsYes','stepsStop','stepsNo'])document.getElementById(id).click()});
   assert.deepEqual(await p.evaluate(()=>actions.splice(0)),[]);
  }
  await paint(idle);await tap('viewSimple',['viewSimple','']);
  await paint(g2m);await snap('simple-g2m');
  assert(!await shown('gyroSwitch')&&await shown('twoCredits')&&!await shown('assistGan'));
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
  assert.equal(await loc('gyroSwitch').count(),0);
  await paint({...g2m,brand:'moyu',app:'gan'});assert(await shown('unverified'));
  await paint({...live,poseOnline:true,poseCount:8,forwardPose:true,motionSupported:true});
  assert(!await shown('motion')&&!await shown('poseOff'));
  const checked={...live,brand:'moyu',selected:{name:'WCU_MY32_2713',tail:'2713'},protocol:'魔域 MY3',
    carryRoute:true,carryBoard:true,carryStyle:'开发板顺序',ganPort:'iCarry · 28BE4CB6',ganTurns:24,ganPictures:1,ganLevels:2,ganPoses:0,
    ganLast:'上一步 R′ · 步号 24 · 最近发送电量 81%',ganTrace:'本次订阅的手机发送回执。已收到图案查询。请在练习页核对。'};
  await paint(checked);
  assert(await shown('ganCheck'));
   assert.match(await loc('ganPort').innerText(),/28BE4CB6.*开发板顺序/);
  assert.deepEqual(await p.locator('.ganCounts b').allTextContents(),['24','1','2','0']);
  assert.match(await loc('ganLast').innerText(),/R′.*81%/);
  await snap('gan-frames');
  await paint({...checked,ganBound:false,rescueTicket:'review-12',fourPhase:'miss',fourKey:'8',fourCount:4,
     fourHint:'你反馈原版没有跟转。先检查所选设备和图案，再看下方连接提示。',ganTrace:'四步未跟转。请先保存摘要，停手后点「重开并核对广播」。'});
  assert(await shown('rescueGan'));
  await snap('gan-review');
  await tap('rescueGan',['rescueGan','review-12']);
  await paint({...checked,stage:'ADVERTISING'});assert(!await shown('ganCheck'));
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
   {packetMode:'off'},{packetMode:'armed'},{...live,packetMode:'active'},{packetMode:'waiting'},{packetMode:'ready'},
   g2m,{...g2m,brand:'moyu',app:'gan'},scan,broadcast,invalid,live,g2mlive,qi,remembered,ready,waiting,help,expired,pending,fresh,alternate,failed,proof,other,{...broadcast,ganStale:true},{...invalid,ganReuse:true,buddyRole:1},
   {...live,approval:true,ticket:95},{...live,queued:10},{...scan,devices:[{...device,name:'QY-'+('x'.repeat(56))}]},
   {brand:'qiyi',app:'gan',autoMotion:false,scAuto:false,scI3:true,fast:false},{carryRoute:true,carryBoard:true},{carryRoute:true,carryBoard:false,scAuto:false},checked,
   {note:'转译已停，等待安卓报告目标设备断开。',closeState:'waiting',lastTest:true},
   {note:'转译已停，安卓已报告目标设备断开。',closeState:'ack',lastTest:true},
   {note:'转译已停，目标断开未确认，系统仍显示该设备有连接。请在原版 App 断开并刷新。',closeState:'warning',lastTest:true},
   {...live,turns:20000,selected:{...device,name:'a'.repeat(44)}}]);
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
      if(simple&&(n<9||n===14||n===15||(!v.running&&v.packetMode))&&innerHeight>=568&&(cta>innerHeight||cta<1))throw Error('primary action below fold '+JSON.stringify([n,innerWidth,cta]));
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
   'saved view injection, search, approval, sync, GAN broadcast and recovery, timing warning, G2M, solo, picture in picture, native fallback and four-turn checks, '+
   '640 live updates and 128 panel changes with no relay actions, zero network calls.');
 }finally{await browser.close()}
}
run().catch(e=>{console.error(e.stack);process.exitCode=1});
