// Local HTML panel tests. Run at the repository root with Node and Playwright.
const {chromium}=require('playwright'), fs=require('fs'),assert=require('node:assert/strict'),path=require("path");
const read=name=>fs.readFileSync('assets/'+name,'utf8');
const html=read('index.html').replace('/*STYLE*/',()=>read('style.css')).replace('/*SCRIPT*/',()=>read('panel.js'));
const main={
  brand:'moyu',app:'gan',profile:'B',phase:'IDLE',stage:'OFF',running:false,solo:false,
  moves:[],devices:[],suggestion:'GAN356iCarry',detail:'',outDetail:'',faces:'',battery:-1,tx:0,turns:0,
  ready:false,approval:false,solved:false,writing:false,cap:'ON',health:'',note:'',reset:'',lastTest:false,hasDrop:false,fast:false,
tps:0,peakTps:0,queued:0,peakQueue:0,submitted:0,packed:0,waitMean:-1,waitPeak:-1,ackMean:-1,ackPeak:-1
};
const capture=process.argv[2];if(capture)fs.mkdirSync(capture,{recursive:true});
async function run(){
 const browser=await chromium.launch({headless:true,executablePath:process.env.CB_BROWSER||undefined});
 try{
  const page=await browser.newPage({viewport:{width:390,height:844},deviceScaleFactor:1.5,isMobile:true,hasTouch:true});
  const errors=[];page.on('pageerror',e=>errors.push(e.message));page.on('request',r=>errors.push(r.url()));
  await page.setContent(html);
  await page.evaluate(()=>{window.commands=[];window.Native={send:(cmd,arg)=>commands.push([cmd,arg])}});
  const paint=async m=>page.evaluate(state=>window.update(state),{...main,...m});
  const snap=async name=>{
    if(!capture)return;
    await page.evaluate(()=>window.scrollTo(0,0));
    if(name==='confirm'||name==='twoConfirm')await page.waitForSelector('[data-cmd=approve]:enabled');
    await page.screenshot({path:path.join(capture,name+'.png'),fullPage:true});
  };
  const lastCommand=()=>page.evaluate(()=>commands.pop());
  const approval=page.locator('[data-cmd=approve]'), cancel=page.locator('[data-cmd=reject]');
  await paint({});
  assert.equal(await page.locator('#creator').innerText(),'制作者：z的三次方');
  await page.locator('#about').tap();assert.deepEqual(await lastCommand(),['about','']);
  assert(await page.locator('#creator').isVisible());
  await snap('phone');
  assert.match(await page.locator('footer').innerText(),/0\.2\.0-beta\.12/);
const g2m=page.getByRole('button',{name:'进入 G2M',exact:true});
const g2mCard=page.locator('#g2mEntry');
const reverse=page.locator('#my22gan');
const routeCard=page.locator('#twoRoutes');
const visibleRoutes=async()=>{
 assert(await routeCard.isVisible());
 assert(await g2m.isVisible() && await g2m.isEnabled());
 assert(await reverse.isVisible() && await reverse.isEnabled());
 assert.equal(await page.locator('#g2mTitle').textContent(),'G2M Bridge V1.1');
 assert.match(await g2mCard.innerText(),/原作者 hjleva/);
 assert.match(await g2mCard.innerText(),/GAN 251 UI → WCU CUBE/);
 assert.match(await page.locator('#reverseEntry').innerText(),/威魄 V5 AI → 魔方星球/);
 assert.match(await page.locator('#reverseEntry').innerText(),/待实测/);
 assert.match(await page.locator('#experiment').innerText(),/仅 GAN → 魔域有真机测试反馈/);
};
const testG2m=async()=>{
const before=await page.evaluate(()=>commands.length);
await g2m.tap();
assert.deepEqual(await lastCommand(),['g2m','']);
assert.equal(await page.evaluate(()=>commands.length),before,'no stop, switch or speed command');
};
const g2mBlocked=async()=>{
 assert(!await routeCard.isVisible() && !await g2mCard.isVisible() && !await reverse.isVisible());
 assert(await page.locator('#g2m').isDisabled() && await reverse.isDisabled());
 const leaked=await page.evaluate(()=>{
   const before=commands.length;
   for(const id of ['g2m','my22gan']){
     const button=document.getElementById(id);
     button.click();button.dispatchEvent(new MouseEvent('click',{bubbles:true}));
   }
   return commands.length-before;
 });
 assert.equal(leaked,0,'shortcuts blocked on three-layer and during active sessions');
};
await g2mBlocked();
await page.locator('#order2').tap();
assert.deepEqual(await lastCommand(),['select','moyu|gan|B|2']);
await paint({order:2,brand:'gan',app:'moyu',suggestion:'WCU_MY22_0123',fast:true});
await visibleRoutes();await snap('g2m-entry');await testG2m();
assert.equal(await page.locator('#order2').getAttribute('aria-pressed'),'true');
assert.equal(await page.locator('#speedFast').getAttribute('aria-pressed'),'true');
await reverse.tap();assert.deepEqual(await lastCommand(),['my22gan','']);
assert.equal(await lastCommand(),undefined,'reverse issues only one command');
await paint({order:2,brand:'moyu',app:'gan',running:true,phase:'SCAN',devices:[]});
await g2mBlocked();
assert.equal(await page.locator('#right').innerText(),'魔方星球');
await paint({order:2,brand:'moyu',app:'gan',suggestion:'GAN251Ui_0123'});
await visibleRoutes();
await page.locator('#order3').tap();
assert.deepEqual(await lastCommand(),['select','moyu|gan|B|3']);
await paint({});await g2mBlocked();
const normal=page.locator('#speedNormal'), fast=page.locator('#speedFast'), perf=page.locator('#performancePanel');
assert(await normal.isVisible());assert.equal(await normal.getAttribute('aria-pressed'),'true');
assert.equal(await fast.getAttribute('aria-pressed'),'false');
assert(!await perf.isVisible());
await fast.tap();assert.deepEqual(await lastCommand(),['speed','fast']);
await paint({fast:true});assert.equal(await fast.getAttribute('aria-pressed'),'true');
assert.match(await page.locator('#speedHint').innerText(),/排队.*合发.*姿态.*补帧.*漏步/);
await snap('speed-choice');
await paint({app:'moyu',fast:true});assert(!await fast.isVisible());assert(await fast.isDisabled());
await page.evaluate(()=>document.getElementById('speedNormal').click());
assert.equal(await lastCommand(),undefined);
await paint({order:2,fast:true});assert.match(await page.locator('#speedHint').innerText(),/魔域二阶转 GAN.*逐步.*不合发/);
await paint({fast:true});assert.equal(await fast.getAttribute('aria-pressed'),'true');
await normal.tap();assert.deepEqual(await lastCommand(),['speed','normal']);
await paint({});
  const drop=page.locator('#savedDrop');
  assert(!await drop.isVisible());
  // Re-open with a saved diagnostic, before a session, self-check or permission.
  await paint({hasDrop:true,cap:'PERMISSION'});
  assert(await drop.isVisible());assert(await page.locator('#report').isDisabled());
  for(const cmd of ['viewDrop','copyDrop','clearDrop']){
    await page.locator('#'+cmd).tap();assert.deepEqual(await lastCommand(),[cmd,'']);
  }
  await paint({hasDrop:true});
  await snap('my22-last-drop');
  await paint({});assert(!await drop.isVisible());
  await page.evaluate(()=>document.getElementById('viewDrop').click());
  assert.equal(await lastCommand(),undefined);
  await page.locator('#brandsqiyi').tap();await page.locator('#appsmoyu').tap();
  assert.deepEqual(await lastCommand(),['select','qiyi|moyu|B|3']);
  await paint({brand:'qiyi',app:'moyu'});await page.locator('#a').tap();
  assert.deepEqual(await lastCommand(),['select','qiyi|moyu|A|3']);
  await page.locator('#order2').tap();
  assert.deepEqual(await lastCommand(),['select','gan|moyu|A|2']);
  const two={order:2,suggestion:'GAN251Ui_0123',localReset:true};
  await paint(two);await snap('two');
  assert.equal(await page.locator('.brands button:visible').count(),2);
  assert.equal(await page.locator('#brandsmoyu path').count(),12);
  assert.equal(await page.locator('#appsqiyi').isVisible(),false);
  assert.equal(await page.locator('#alias').innerText(),'GAN251Ui_0123');
  await paint({...two,brand:'gan',app:'moyu',suggestion:'',alias:'WCU_MY22_0123'});
  await page.locator('#a').tap();
  assert.deepEqual(await lastCommand(),['select','gan|moyu|A|2']);
  assert.equal(await page.locator('#alias').innerText(),'WCU_MY22_0123');
  await paint({...two,suggestion:''});
  assert.equal(await page.locator('#alias').innerText(),'GAN251Ui_XXXX');
  assert.equal(await page.locator('[data-cmd=copy]').isVisible(),false);
  await page.locator('#order3').tap();
  assert.deepEqual(await lastCommand(),['select','moyu|gan|B|3']);
  await paint({});await page.locator('#solo').tap();await page.locator('#start').tap();
  assert.deepEqual(await page.evaluate(()=>commands.slice(-2)),[['solo',''],['start','']]);
  const devices=[
   {id:'7-1',name:'WCU_MY32_1234',brand:'moyu',order:3,target:'gan',known:true,tail:'1234',available:true,rssi:-51},
   {id:'7-2',name:'WCU_MY32_1234',brand:'moyu',order:3,target:'gan',known:false,tail:'5F89',available:true,rssi:-66},
   {id:'7-3',name:'GAN251Ui_0102',brand:'gan',order:2,target:'moyu',known:true,tail:'0102',available:true,rssi:-64},
   {id:'7-4',name:'QY-QYSC-S-<img>',brand:'qiyi',order:3,target:'gan',known:false,tail:'F121',available:false,rssi:127}
  ];
  const search={running:true,phase:'SCAN',devices,session:'7'};
  await paint(search);
await g2mBlocked();
  assert.equal(await page.locator('#sync').isVisible(),false);
  assert.equal(await page.locator('#order2').isDisabled(),true);
  assert.equal(await page.locator('.device').count(),4);
  const row=i=>page.locator('.device').nth(i);
  assert.match(await row(0).innerText(),/上次同步/);
  assert.match(await row(1).innerText(),/5F89/);
  assert.match(await row(2).innerText(),/GAN二阶/);
  assert.match(await row(2).innerText(),/切换组合.*WCU CUBE/);
  assert.equal(await row(3).isDisabled(),true);
  assert.equal(await page.locator('.device img').count(),0);
  assert.equal(await page.locator('#rescan').isVisible(),true);
  await paint({...search,devices:devices.map(d=>({...d,name:d.name.replace('<img>','89AB')}))});
  await snap('select');
  const labels=['AA1234 #1','AA1234 #2'];
  await paint({...search,devices:devices.slice(0,2).map((d,i)=>({...d,tail:labels[i]}))});
  for(let i=0;i<2;i++)assert((await row(i).innerText()).includes(labels[i]));
  await row(1).tap();
  assert.deepEqual(await lastCommand(),['connect','7-2']);
  await paint({...search,phase:'CONNECT',selected:{name:devices[1].name,tail:labels[1]}});
  assert((await page.locator('#chosen').innerText()).includes(labels[1]));
  await paint({...search,devices:devices.map(d=>({...d,rssi:-75}))});
  assert.match(await row(1).innerText(),/-75 dBm/);
  await row(1).tap();
  assert.deepEqual(await lastCommand(),['connect','7-2']);
  await row(2).tap();
  assert.deepEqual(await lastCommand(),['nearby','7-3']);
  await paint({...search,...two,brand:'gan',app:'moyu',devices:[{...devices[2],id:'8-3'}]});
  assert.match(await row(0).innerText(),/连接这只魔方/);
  const before=await page.evaluate(()=>commands.length);
  await row(0).evaluate(b=>b.click());
  assert.equal(await page.evaluate(()=>commands.length),before);
  await page.waitForTimeout(500);
  await row(0).tap();
  assert.deepEqual(await lastCommand(),['connect','8-3']);
  await paint({...search,devices:[]});await page.locator('#rescan').tap();
  assert.deepEqual(await lastCommand(),['replace','7']);
  await page.locator('#back').tap();assert.deepEqual(await lastCommand(),['stop','']);
  await paint({cap:'PERMISSION',permissionHint:'请允许附近设备权限。'});
  assert.match(await page.locator('#msg').innerText(),/附近设备/);
  await page.locator('#ble').tap();assert.deepEqual(await lastCommand(),['permissions','']);
  const live={running:true,session:'9',selected:{name:'WCU_MY32_1234',tail:'5F89'},phase:'RUN',stage:'SUBSCRIBED',ready:true,battery:85,turns:4,checked:4,tx:7,tps:0,peakTps:4,submitted:4,peakQueue:1,waitMean:0,waitPeak:2,ackMean:19,ackPeak:28,
     faces:'URFDLB'.split('').map(c=>c.repeat(9)).join(''),solved:true,moves:['R','R′','U','U′'],outDetail:'平板已订阅，MTU 247',lastTest:true};
  for(const phase of ['CONNECT','SYNC','RUN','RECONNECT']){
    await paint({...live,phase,ready:phase==='RUN'});
await g2mBlocked();
    assert.match(await page.locator('#chosen').innerText(),/5F89/);
    assert.equal(await page.locator('#replace').isVisible(),true);
    await page.locator('#replace').tap();
    assert.deepEqual(await lastCommand(),['replace','9']);
  }
  await paint({...live,linkMoves:4,ganCommands:2});await snap('connected');assert.equal(await page.locator('.face i').count(),54);
  assert.match(await page.locator('#outInfo').innerText(),/4 条转动通知，收到 2 条有效指令/);
  await paint({...live,linkMoves:4,ganCommands:0,ganInvalid:3});
  assert.match(await page.locator('#outInfo').innerText(),/未识别指令/);
  assert.equal(await page.locator('#sync').isEnabled(),true);
  await page.locator('#sync').tap();assert.deepEqual(await lastCommand(),['reset','']);
  await paint({...live,approval:true,fromPhone:true,ticket:33});
  assert.equal(await approval.isDisabled(),true);
  assert.equal(await page.locator('#replace').isDisabled(),true);
  await snap('confirm');
  assert.match(await page.locator('#prompt').innerText(),/写回魔方芯片/);
  await approval.tap();
  assert.deepEqual(await lastCommand(),['approve','33']);
  await paint({...live,approval:true,fromPhone:true,ticket:33});
  assert.equal(await approval.isDisabled(),true);
  await paint({...live,writing:true,reset:'等待回读'});
  assert.equal(await page.locator('#sync').isVisible(),false);
  assert.equal(await page.locator('#reset').innerText(),'等待回读');
  assert.equal(await page.locator('#replace').isDisabled(),true);
  await page.locator('#stop').tap();
  assert.deepEqual(await lastCommand(),['stop','']);
  await paint({note:'已断开，复原写回结果未确认。请重新连接并核对实物。',lastTest:true,
    cap:'PERMISSION',permissionHint:'请允许附近设备权限。'});
  assert.match(await page.locator('#msg').innerText(),/写回结果未确认.*附近设备/);
  assert(await page.locator('#report').isEnabled());
  await paint({...live,solo:true,stage:'OFF'});await g2mBlocked();await snap('single');
assert(!await perf.isVisible());assert(await page.locator('#inputRate').isVisible());
  assert(!(await page.locator('#out').isVisible()));assert(!(await page.locator('#aliasCard').isVisible()));
  await page.locator('#sync').tap();assert.deepEqual(await lastCommand(),['reset','']);
  await paint({...live,approval:true,ticket:34});
  assert.match(await page.locator('#syncTitle').innerText(),/平板请求/);
  await cancel.tap();assert.deepEqual(await lastCommand(),['reject','34']);
  const twoLive={...live,...two,selected:{name:'WCU_MY22_1234',tail:'5F89'},solo:true,stage:'OFF',turns:6,checked:6,moves:['R','R′','U','U′','F','F′'],faces:'UUUURRRRFFFFDDDDLLLLBBBB'};
  const reverseLive={...twoLive,solo:false,stage:'SUBSCRIBED',alias:'GAN251Ui_0123',ganCommands:2,linkMoves:6,tx:10};
  await paint(reverseLive);await g2mBlocked();await snap('two-reverse');
  assert.match(await page.locator('#outInfo').innerText(),/6 条转动通知，收到 2 条有效指令/);
  assert.equal(await page.locator('#alias').innerText(),'GAN251Ui_0123');
  assert.equal(await page.locator('.face i').count(),24);
  await paint({...reverseLive,ganCommands:0,ganInvalid:1});
  assert.match(await page.locator('#outInfo').innerText(),/未识别指令/);
  const my22={...twoLive,brand:'gan',app:'moyu',selected:{name:'GAN251Ui_1234',tail:'5F89'},alias:'WCU_MY22_6743',
      localReset:false,solo:false,stage:'ADVERTISING',tx:0,namedAdv:false,match:false,
      outDetail:'先在 WCU 刷新设备列表。只有搜不到时，才需要试用建议名。'};
  await paint(my22);await snap('my22');
  assert.match(await page.locator('#markerText').innerText(),/二阶识别实验/);
  await page.locator('#marker').tap();assert.deepEqual(await lastCommand(),['marker','9']);
  await page.locator('#tempName').tap();assert.deepEqual(await lastCommand(),['tempName','9']);
  await paint({...my22,oldMarker:true,namedAdv:true,match:true});
  assert.match(await page.locator('#markerText').innerText(),/旧版对照/);
  assert.equal(await page.locator('#tempName').isVisible(),false);
  assert.equal(await page.locator('#marker').innerText(),'切回二阶识别实验');
  await paint({...my22,stage:'SUBSCRIBED',myCommands:3});
  assert.match(await page.locator('#markerText').innerText(),/有效指令 3 条/);
  assert.equal(await page.locator('#marker').isVisible(),false);
  assert.equal(await page.locator('#tempName').isVisible(),false);
  await paint({...my22,order:3,alias:'WCU_MY32_6743'});assert.equal(await page.locator('#myInfo').isVisible(),false);
  assert.equal(await page.locator('#tempName').isVisible(),true);
  const ganMotion={...live,brand:'gan',order:3,app:'qiyi',running:true,ready:true,solo:false,stage:'ADVERTISING',session:'29',
    protocol:'GAN Gen4',hardware:'GANi4',selected:{name:'GANi4_3141',tail:'3141'},alias:'QY-QYSC-S-5108',match:false,namedAdv:false,
    poseOnline:true,poseCount:165,poseAngle:65,poseDescription:'已收到姿态',poseSent:0,tx:0,turns:8,outDetail:'请在另一台设备上搜索虚拟魔方。'};
  await paint(ganMotion);assert(await page.locator('#qiNotice').isVisible());
  assert(await page.locator('#tempName').isVisible());await page.locator('#tempName').tap();
  assert.deepEqual(await lastCommand(),['tempName','29']);
  await snap('gyro-gan');
  await paint({...ganMotion,stage:'SUBSCRIBED',tx:9,namedAdv:true,match:true});
  assert(!await page.locator('#tempName').isVisible());assert(await page.locator('#poseOn').isVisible());
  await page.locator('#poseOn').tap();assert.deepEqual(await lastCommand(),['poseOn','29']);
  await paint({...ganMotion,stage:'SUBSCRIBED',forwardPose:true,poseSent:22,tx:9});
  assert(!await page.locator('#qiNotice').isVisible());await page.locator('#poseOff').tap();
  assert.deepEqual(await lastCommand(),['poseOff','29']);
  await paint({...ganMotion,poseOnline:false,poseCount:0,poseDescription:'尚未检测到姿态',stage:'SUBSCRIBED'});
  assert(!await page.locator('#poseOn').isVisible());assert(!await page.locator('#angleMeter').isVisible());
  await paint({...ganMotion,brand:'moyu',app:'gan',solo:true,stage:'OFF',poseOnline:false,poseCount:0,hardware:'WCU_MY32',protocol:'魔域 MY3'});
  assert(!await page.locator('#tempName').isVisible());await page.locator('#sensor').tap();
  assert.deepEqual(await lastCommand(),['sensor','29']);
  await paint({...ganMotion,order:2,app:'moyu',stage:'SUBSCRIBED'});
  assert(!await page.locator('#poseOn').isVisible());assert(!await page.locator('#qiNotice').isVisible());
  await page.locator('#center').tap();assert.deepEqual(await lastCommand(),['center','29']);
  const my32={...live,order:3,brand:'gan',app:'moyu',alias:'WCU_MY32_6190',selected:{name:'GAN356iCarry',tail:'5F89'},
     turns:365,tx:379,linkMoves:361,submitted:361,tps:5,peakTps:8,peakQueue:2,waitMean:5,waitPeak:41,ackMean:31,ackPeak:60,myCommands:8,wcuTicket:'9-3-1'};
  const watch={...my22,session:'31',stage:'SUBSCRIBED',protocol:'GAN Gen4',hardware:'251Ui',
      poseCount:716,poseOnline:true,poseAngle:70,turns:29,tx:216,linkMoves:29,submitted:29,tps:0,peakTps:6,peakQueue:1,waitMean:2,waitPeak:28,ackMean:29,ackPeak:48,myCommands:3,
      pocketKeep:true,pocketSeen:true,pocketReady:true,pocketLive:176,pocketMerged:42,pocketIdle:3,namedAdv:true,match:true,
      outDetail:'平板已订阅，MTU 23'};
  await paint(watch);await snap('my22-keep');
  assert.deepEqual(await page.locator('#keepCounts span').allTextContents(),['176','42','3']);
  assert.match(await page.locator('#keepReport').innerText(),/核对整方朝向/);
  assert.equal(await page.locator('#keepState').textContent(),'已发姿态');
  assert(await page.locator('#keepState.active').isVisible());
  assert(!await drop.isVisible());
  await page.locator('#pocketOff').tap();assert.deepEqual(await lastCommand(),['pocketOff','31']);
  await paint({...watch,pocketKeep:false});
  assert.equal(await page.locator('#keepState').textContent(),'本次已关闭');
  await page.locator('#pocketOn').tap();assert.deepEqual(await lastCommand(),['pocketOn','31']);
  for(const [extra,label] of [[{pocketOff:true},'WCU 已要求关闭'],[{pocketPaused:true},'通知暂停'],
      [{pocketSeen:false,pocketReady:false},'等待图案请求'],[{pocketReady:false},'等待图案确认'],
      [{pocketLive:0,pocketIdle:0},'等待姿态'],[{pocketLive:0},'仅空闲补帧'],[{recovering:true},'等待同步']]){
    await paint({...watch,...extra});
    assert.equal(await page.locator('#keepState').textContent(),label);
    assert(!await page.locator('#keepState.active').isVisible());
  }
  await paint({...watch,stage:'ADVERTISING',wcuDown:true,hasDrop:true});
  assert(await drop.isVisible());assert(await page.locator('#report').isEnabled());
  await snap('my22-drop');
  assert.match(await page.locator('#keepReport').innerText(),/上次订阅/);
  await paint({...watch,solo:true,stage:'OFF'});assert(!await page.locator('#keepPanel').isVisible());
// Simulate a delayed phone-side callback in both modes. These are UI fixtures, not device results.
const burst={...my32,protocol:'GAN Gen4',hardware:'GANi4',selected:ganMotion.selected,fast:true,
poseCount:1790,poseOnline:true,poseAngle:72,tps:18,peakTps:20,queued:2,peakQueue:4,
submitted:363,packed:141,linkMoves:222,tx:232,waitMean:57,waitPeak:119,ackMean:90,ackPeak:120};
await paint({...burst,stage:'ADVERTISING'});
assert(await perf.isVisible());assert(!await page.locator('#subMetrics').isVisible());
assert(await page.locator('#waitSubscription').isVisible());
assert(!await normal.isVisible());assert(await fast.isDisabled());assert(await normal.isDisabled());
await paint(burst);
assert.equal(await page.locator('#speedStatus').innerText(),'极速');
assert.deepEqual(await page.locator('#inputRate b').allTextContents(),['18','20']);
assert.match(await page.locator('#rateNote').innerText(),/含补步.*官方 TPS/);
assert.deepEqual(await page.locator('#metrics b').allTextContents(),['2 步','57 ms','90 ms']);
assert.deepEqual(await page.locator('#metrics span').allTextContents(),['4 步','119 ms','120 ms']);
assert.deepEqual(await page.locator('#packetTotals b').allTextContents(),['363','141']);
assert(!await page.locator('#poseOn').isVisible());assert(!await page.locator('#poseOff').isVisible());
assert(await page.locator('#center').isVisible());assert.match(await page.locator('#poseHint').innerText(),/本机.*暂停/);
await snap('speed-live');
await page.locator('#perfDetail summary').tap();
assert.match(await page.locator('#perfDetail summary').innerText(),/非端到端/);
assert.match(await page.locator('#perfDetail').innerText(),/不含目标 App 显示耗时/);
const stable=await page.evaluate(state=>{
const id=x=>document.getElementById(x);
const cells=Array.from(document.querySelectorAll('#net .face i')),hero=id('drawing').firstChild;
const bg=cells[0].style.backgroundColor;
const watch=new MutationObserver(()=>{});watch.observe(document.querySelector('main'),{childList:true,subtree:true});
for(let i=1;i<=81;i++)window.update({...state,turns:state.turns+i,tps:i%20,queued:i%4,
faces:i%2?state.faces.slice(9)+state.faces.slice(0,9):state.faces});
const records=watch.takeRecords();watch.disconnect();
return [cells.length,cells.every(c=>c.isConnected),hero===id('drawing').firstChild,
bg!==cells[0].style.backgroundColor,id('perfDetail').open,records.length];
},{...main,...burst});
assert.deepEqual(stable,[54,true,true,true,true,0]);
await page.locator('#perfDetail summary').tap();
await paint({...watch,fast:true,pocketLive:0,pocketIdle:0,pocketMerged:0,tx:23,linkMoves:17,tps:13,peakTps:16,
queued:1,peakQueue:3,submitted:28,packed:11,waitMean:34,waitPeak:92,ackMean:70,ackPeak:96});
assert(!await page.locator('#keepPanel').isVisible());assert(!await page.locator('#pocketOff').isVisible());
assert(await page.locator('#center').isVisible());assert.equal(await page.locator('.face i').count(),24);
await snap('speed-two');
await paint({...watch,fast:true,pocketKeep:false});assert(!await page.locator('#pocketOn').isVisible());
await paint({...twoLive,solo:false,fast:true,stage:'SUBSCRIBED'});
assert.match(await page.locator('#speedAdvice').innerText(),/魔域二阶转 GAN.*逐步.*不合发/);
await paint({...ganMotion,stage:'SUBSCRIBED',fast:true,forwardPose:true,poseSent:21});
assert(!await page.locator('#poseOff').isVisible());assert(await page.locator('#qiNotice').isVisible());
assert(!/已发/.test(await page.locator('#poseInfo').innerText()));
await paint({...burst,fast:false,packed:0,waitMean:0,waitPeak:0,ackMean:-1,ackPeak:-1});
assert.equal(await page.locator('#speedStatus').innerText(),'标准');
assert.deepEqual(await page.locator('#metrics b').allTextContents(),['2 步','0 ms','—']);
assert(await page.locator('#poseOn').isVisible());
await paint({...my32,linkMoves:0,submitted:0,peakQueue:0,waitMean:-1,waitPeak:-1,ackMean:-1,ackPeak:-1});
assert.deepEqual(await page.locator('#metrics b').allTextContents(),['0 步','—','—']);
assert.deepEqual(await page.locator('#metrics span').allTextContents(),['0 步','—','—']);
await paint(my32);await snap('my32');
  assert(!await page.locator('#keepPanel').isVisible());
  const restart=page.locator('#restartWcu');
  assert.match(await page.locator('#outInfo').innerText(),/361 条转动通知.*8 条有效/);
  assert.match(await page.locator('#stage').innerText(),/WCU 已订阅/);
  await restart.tap();assert.deepEqual(await lastCommand(),['restartWcu','9-3-1']);
  await paint({...my32,wcuBusy:true});assert.match(await page.locator('#stage').innerText(),/等待/);
  for(const extra of [{writing:true},{approval:true},{wcuTicket:''},{solo:true},{app:'gan'},{recovering:true}]){
    await paint({...my32,...extra});assert(!await restart.isVisible());
  }
  assert.equal(await page.locator('#phase').innerText(),'正在重读三阶图案');
  assert(!await page.locator('#sync').isVisible());
  await paint({...my32,stage:'ADVERTISING',wcuDown:true,wcuTicket:''});
  assert.match(await page.locator('#outInfo').innerText(),/广播已恢复/);
  assert(!await restart.isVisible());assert(await page.locator('#retry').isVisible());
  await paint({...my32,stage:'ADVERTISING',wcuDown:false,wcuTicket:''});
  assert(!/已断开/.test(await page.locator('#outInfo').innerText()));
  const wcu2={...my22,stage:'SUBSCRIBED',myCommands:5,linkMoves:6,tx:10,wcuTicket:'9-4-1'};
  await paint(wcu2);assert(await restart.isVisible());
  await restart.tap();assert.deepEqual(await lastCommand(),['restartWcu','9-4-1']);
  assert.match(await page.locator('#outInfo').innerText(),/6 条转动通知/);
  await paint({...wcu2,wcuBusy:true});assert.match(await page.locator('#stage').innerText(),/等待/);
  await paint({...wcu2,stage:'ADVERTISING',wcuDown:true,wcuTicket:''});
  assert(!await restart.isVisible());assert(await page.locator('#retry').isVisible());
  assert.match(await page.locator('#outInfo').innerText(),/广播已恢复/);
  assert.match(await page.locator('#how').innerText(),/刷新并重连/);
  await snap('my22-reconnect');
  await paint({...my22,match:true,namedAdv:false});
  assert.match(await page.locator('#nameHint').innerText(),/未带名称/);
  assert(!await page.locator('#tempName').isVisible());
  await paint({restorable:true,nameStatus:'等待恢复蓝牙名'});
  await page.locator('#restoreName').tap();assert.deepEqual(await lastCommand(),['restoreName','']);
  await paint({...twoLive,selected:{name:'GAN251Ui_1234',tail:'5F89'},brand:'gan',app:'moyu',solo:false,stage:'SUBSCRIBED',recovering:true});
  assert.match(await page.locator('#phase').innerText(),/正在重读/);
  assert.equal(await page.locator('#sync').isVisible(),false);
  assert.equal(await page.locator('[data-cmd=refresh]').isDisabled(),true);
  assert.equal(await page.locator('#replace').isEnabled(),true);
  assert.match(await page.locator('#outInfo').innerText(),/暂缓转译/);
  await snap('recovering');
  await paint(twoLive);await snap('twoLive');
  assert.equal(await page.locator('[data-cmd=refresh]').isEnabled(),true);
  assert.equal(await page.locator('.face i').count(),24);
  assert.match(await page.locator('#loop').innerText(),/6 \/ 6/);
  assert.match(await page.locator('#syncHint').innerText(),/不写入实物/);
  await page.locator('#sync').tap();assert.deepEqual(await lastCommand(),['reset','']);
  await paint({...twoLive,approval:true,fromPhone:true,ticket:35});await snap('twoConfirm');
  assert.match(await page.locator('#prompt').innerText(),/只校准本次连接/);
  await approval.tap();assert.deepEqual(await lastCommand(),['approve','35']);
  await paint({...twoLive,approval:true,fromPhone:true,localReset:false,brand:'gan',app:'moyu',ticket:36});
  assert.match(await page.locator('#prompt').innerText(),/写回魔方芯片/);
  await cancel.tap();assert.deepEqual(await lastCommand(),['reject','36']);
  await paint({...twoLive,approval:true,fromPhone:true});
  await page.waitForTimeout(500);
  assert.equal(await approval.isDisabled(),true);
  await cancel.tap();assert.deepEqual(await lastCommand(),['reject','']);
  await paint({...twoLive,approval:true,fromPhone:true,ticket:37});
  await paint({...twoLive,ready:false,phase:'RECONNECT',approval:true,ticket:37});
  assert.equal(await approval.isVisible(),false);
  await paint({...twoLive,faces:live.faces});
  assert.equal(await page.locator('.face i').count(),0);
  await paint({...live,faces:twoLive.faces});
  assert.equal(await page.locator('.face i').count(),0);
  await paint({phase:'ERROR',detail:'手机未提供广播'});assert(await page.locator('#msg').isVisible());
  for(const width of [320,360,390,430,600]){
   await page.setViewportSize({width,height:800});
   for(const order of [2,3])for(const brand of ['moyu','gan','qiyi'])for(const app of ['moyu','gan','qiyi']){
     if(order===2&&(brand==='qiyi'||app==='qiyi'))continue;
     await paint({brand,app,order,suggestion:order===2?'WCU_MY22_0123':'QY-QYSC-S-A3BD'});
     const rect=await page.evaluate(()=>{
      const a=document.getElementById('right').getBoundingClientRect(),b=document.getElementById('drawing').getBoundingClientRect();
      return [document.documentElement.scrollWidth, a.right, b.left,b.width];
     });
     assert(await page.locator('#creator').isVisible());
     assert(await page.evaluate(()=>document.getElementById('creator').getBoundingClientRect().bottom < document.querySelector('.hero').getBoundingClientRect().top));
     assert(rect[0]<=width,'overflow '+width);
     if(rect[3]>0)assert(rect[1]<rect[2]+1,'overlap '+[width,brand,app,rect]);
     assert.equal(await page.locator('#start').isVisible(),brand!==app);
if(order===2){
 await visibleRoutes();
 assert(await page.evaluate(()=>{
   const box=id=>document.getElementById(id).getBoundingClientRect();
   return box('g2mTitle').right<=box('g2m').left && box('reverseNote').right<=box('my22gan').left &&
          box('g2m').bottom<box('my22gan').top && box('my22gan').bottom<innerHeight &&
          box('twoRoutes').bottom<box('brands').top;
 }),'both shortcuts fit at '+width);
}else await g2mBlocked();
assert.equal(await fast.isVisible(),brand!==app);
assert.equal(await fast.isEnabled(),brand!==app);
     assert.equal(await page.locator('#brandsqiyi').isVisible(),order===3);
     assert.equal(await page.locator('#appsqiyi').isVisible(),order===3);
     assert.equal(await page.locator('#order'+order).getAttribute('aria-pressed'),'true');
   }
   if(width===320)await snap('narrow');
   await paint(my22);assert(await page.evaluate(()=>document.documentElement.scrollWidth)<=width,'MY22 overflow '+width);
   await paint({...watch,hasDrop:true,pocketLive:63680,pocketIdle:3412,pocketMerged:234021});
   assert(await drop.isVisible());
   assert(await page.evaluate(()=>document.documentElement.scrollWidth)<=width,'MY22 saved diagnostic overflow '+width);
   assert(await page.locator('#keepCounts').isVisible());
   await paint(my32);assert(await page.evaluate(()=>document.documentElement.scrollWidth)<=width,'MY32 overflow '+width);
await paint({...burst,waitPeak:2999,ackPeak:3888,submitted:74224,packed:32913});
assert(await page.evaluate(()=>document.documentElement.scrollWidth)<=width,'performance overflow '+width);
   await paint({...search,devices:[...devices,{...devices[1],id:'7-5',name:'GAN'+'9'.repeat(45)}]});
   assert(await page.evaluate(()=>document.documentElement.scrollWidth)<=width,'scan overflow '+width);
   for(const state of [live,twoLive]){
     await paint({...state,approval:true,fromPhone:true,ticket:52});
     assert(await page.evaluate(()=>document.documentElement.scrollWidth)<=width,'confirmation overflow '+width);
     assert(await approval.isVisible());
     const cols=await page.locator('.face').first().evaluate(f=>getComputedStyle(f).gridTemplateColumns.split(' ').length);
     assert.equal(cols,state.order||3);
   }
  }
  assert.deepEqual(errors,[]);console.log('Panel PASS: 65 route layouts + 10 confirmation layouts, 2x2/3x3, relay, solo, 5 scan layouts, duplicate names, switch, reconnect, permissions, profile, errors, ticketed reset, MY22 handshake, pose counters, saved diagnostic (idle, restart and connected), speed mode, 81 in-place updates, phone timing metrics, two-only G2M and MY22-to-GAN shortcuts, reverse counters and active-session guard, zero network calls.');
 }finally{await browser.close();}
}
run().catch(e=>{console.error(e.stack);process.exitCode=1});
