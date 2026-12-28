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
 const browser=await chromium.launch({headless:true,args:['--disable-gpu',...(process.env.CB_LOW_MEMORY?['--disable-extensions','--renderer-process-limit=1','--disable-background-networking','--js-flags=--max-old-space-size=64']:[])],executablePath:process.env.CB_BROWSER||undefined});
 try{
  const page=await browser.newPage({viewport:{width:390,height:844},deviceScaleFactor:process.env.CB_LOW_MEMORY?1:1.5,isMobile:true,hasTouch:true});
  const errors=[];page.on('pageerror',e=>errors.push(e.message));page.on('request',r=>errors.push(r.url()));
  await page.setContent(html);page.setDefaultTimeout(15000);
  await page.evaluate(()=>{window.commands=[];window.Native={send:(cmd,arg)=>commands.push([cmd,arg])}});
  const paint=async m=>page.evaluate(state=>window.update(state),{...main,...m});
  const snap=async name=>{
    if(!capture)return;
    await page.evaluate(()=>window.scrollTo(0,0));
    if(name==='confirm')await page.waitForSelector('[data-cmd=approve]:enabled');
    await page.screenshot({path:path.join(capture,name+'.png'),fullPage:name!=='qiyi-policy',timeout:50000});
  };
  const lastCommand=()=>page.evaluate(()=>commands.pop());
  const approval=page.locator('[data-cmd=approve]'), cancel=page.locator('[data-cmd=reject]');
  await paint({});
  assert.equal(await page.locator('#simplePanel').getAttribute('aria-pressed'),'true');
  await page.locator('#fullPanel').tap();assert.deepEqual(await lastCommand(),['panel','full']);
  assert.equal(await page.locator('#creator').innerText(),'制作者：z的三次方');
  await page.locator('#about').tap();assert.deepEqual(await lastCommand(),['about','']);
  assert(await page.locator('#creator').isVisible());
  await paint({order:3,scAuto:true,fast:true,autoMotion:true});
  await snap('phone');
  await paint({checkingOffline:true,health:'正在离线自检…'});
  assert(await page.locator('[data-cmd=self]').isDisabled());
  await paint({order:3,scAuto:true,fast:true,autoMotion:true});
  assert(await page.locator('[data-cmd=self]').isEnabled());
  const autogyro=page.locator('#motionSwitch');
  assert.equal(await autogyro.getAttribute('aria-checked'),'true');
  assert.match(await page.locator('#motionHint').innerText(),/魔域上报/);
  await autogyro.tap();assert.deepEqual(await lastCommand(),['autoMotion','off']);
  await paint({order:3,scAuto:true,fast:true,autoMotion:false});
  await autogyro.tap();assert.deepEqual(await lastCommand(),['autoMotion','on']);
  await paint({order:3,scAuto:false});assert(await autogyro.isDisabled());
  await page.locator('#scAuto').tap();assert.deepEqual(await lastCommand(),['scMode','auto']);
  await paint({});
  assert.match(await page.locator('footer').innerText(),/0\.2\.0-beta\.24/);
  const gyro=page.locator('#gyroSwitch');
  const g2mBlocked=async()=>{
    assert(!await gyro.isVisible());assert(await gyro.isDisabled());
    assert(!await page.locator('#twoCredits').isVisible());
    assert(!await page.locator('#twoLogs').isVisible());
    assert(await page.evaluate(()=>{
      const n=commands.length;
      document.getElementById('gyroSwitch').dispatchEvent(new MouseEvent('click'));
      document.getElementById('clearG2m').dispatchEvent(new MouseEvent('click'));
      return commands.length===n;
    }));
  };
  const twoPanel=async reverse=>{
    assert(await gyro.isVisible());assert(await gyro.isEnabled());
    assert.match(await page.locator('#twoCredits').innerText(),/G2M Bridge V1.1 · 原作者 hjleva/);
    assert.match(await page.locator('#twoCredits').innerText(),/z的三次方/);
    assert.equal(await page.locator('#twoApp').innerText(),reverse?'魔方星球':'WCU CUBE');
    assert.equal(await page.locator('#unverified').isVisible(),reverse);
    assert.equal(await page.locator('#start').innerText(),'蓝牙搜索魔方');
    for(const id of ['scMode','speedChoice','variant','apps','aliasCard','motion','performancePanel'])assert(!await page.locator('#'+id).isVisible());
    assert.equal(await page.locator('#g2m,#my22gan,#twoRoutes,#keepPanel,#marker').count(),0);
  };
  await g2mBlocked();assert.equal(await page.locator('#order3').getAttribute('aria-pressed'),'true');
  await page.locator('#order2').tap();assert.deepEqual(await lastCommand(),['select','moyu|gan|B|2']);
  const gan2={order:2,brand:'gan',app:'moyu',session:'12',fast:true,suggestion:'WCU_MY22_9876'};
  await paint(gan2);await twoPanel(false);await snap('g2m-entry');
  assert.match(await page.locator('#how').innerText(),/六面复原/);
  await paint({...gan2,app:'gan'});await twoPanel(false);
  await paint({order:2,app:'moyu'});await twoPanel(true);
  await paint(gan2);
  assert.equal(await gyro.getAttribute('aria-checked'),'true');
  await gyro.tap();assert.deepEqual(await lastCommand(),['g2mOff','12']);
  await paint({...gan2,g2mGyro:false});assert.equal(await gyro.getAttribute('aria-checked'),'false');
  await gyro.tap();assert.deepEqual(await lastCommand(),['g2mOn','12']);
  await page.locator('#brandsmoyu').tap();assert.deepEqual(await lastCommand(),['select','moyu|gan|B|2']);
  await paint({order:2,brand:'moyu',app:'gan'});await twoPanel(true);
  await page.locator('#brandsgan').tap();assert.deepEqual(await lastCommand(),['select','gan|moyu|B|2']);
  await paint(gan2);await page.locator('#start').tap();assert.deepEqual(await lastCommand(),['start','']);
  assert.equal(await lastCommand(),undefined,'single start command');
  await paint({});await g2mBlocked();
const normal=page.locator('#speedNormal'), fast=page.locator('#speedFast'), perf=page.locator('#performancePanel');
assert(await normal.isVisible());assert.equal(await normal.getAttribute('aria-pressed'),'true');
assert.equal(await fast.getAttribute('aria-pressed'),'false');
assert(!await perf.isVisible());
await fast.tap();assert.deepEqual(await lastCommand(),['speed','fast']);
await paint({fast:true});assert.equal(await fast.getAttribute('aria-pressed'),'true');
assert.match(await page.locator('#speedHint').innerText(),/魔方星球.*每 90° 单独发送.*优先.*姿态.*最新/);
await paint({brand:'gan',app:'moyu',fast:true});
assert.match(await page.locator('#speedHint').innerText(),/排队.*合发.*最多 3 步.*转动优先.*姿态.*最新.*漏步/);
await paint({fast:true});
await snap('speed-choice');
await paint({app:'moyu',fast:true});assert(!await fast.isVisible());assert(await fast.isDisabled());
await page.evaluate(()=>document.getElementById('speedNormal').click());
assert.equal(await lastCommand(),undefined);
await paint({order:2,fast:true});assert(!await fast.isVisible());assert(await fast.isDisabled());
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
  const two={order:2,suggestion:'GAN251Ui_0123',g2mGyro:true};
  await paint(two);await snap('two');
  assert.equal(await page.locator('.brands button:visible').count(),2);
  assert.equal(await page.locator('#brandsmoyu path').count(),12);
  assert.equal(await page.locator('#appsqiyi').isVisible(),false);
  assert.match(await page.locator('#brandsmoyu').innerText(),/威魄 V5 AI/);
  assert.match(await page.locator('#brandsgan').innerText(),/251 UI/);
  await page.locator('#solo').tap();assert.deepEqual(await lastCommand(),['solo','']);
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
  const twoSearch={...search,...two,brand:'gan',app:'moyu',devices:[{...devices[2],id:'8-3',known:false},
    {...devices[2],id:'8-4',name:'GAN251Ui_028B',tail:'028B',known:false,rssi:-68}]};
  await paint(twoSearch);
  assert(await page.locator('#solveFirst').isVisible());
  assert.match(await row(0).innerText(),/连接这只魔方/);
  const before=await page.evaluate(()=>commands.length);
  await row(0).evaluate(b=>b.click());
  assert.equal(await page.evaluate(()=>commands.length),before);
  await page.waitForTimeout(500);await snap('g2m-scan');
  await row(0).tap();
  assert.deepEqual(await lastCommand(),['connect','8-3']);
  await page.waitForTimeout(710);
  assert(await row(0).isEnabled(),'retry after cancelling system-name confirmation');
  await row(0).tap();assert.deepEqual(await lastCommand(),['connect','8-3']);
  await paint({...search,devices:[]});await page.locator('#rescan').tap();
  assert.deepEqual(await lastCommand(),['replace','7']);
  await page.locator('#back').tap();assert.deepEqual(await lastCommand(),['stop','']);
  await paint({cap:'PERMISSION',permissionHint:'请允许附近设备权限。'});
  assert.match(await page.locator('#msg').innerText(),/附近设备/);
  await page.locator('#ble').tap();assert.deepEqual(await lastCommand(),['permissions','']);
  const live={running:true,session:'9',selected:{name:'WCU_MY32_1234',tail:'5F89'},phase:'RUN',stage:'SUBSCRIBED',ready:true,battery:85,turns:4,checked:4,tx:7,tps:0,peakTps:4,submitted:4,peakQueue:1,waitMean:0,waitPeak:2,ackMean:19,ackPeak:28,
     faces:'URFDLB'.split('').map(c=>c.repeat(9)).join(''),solved:true,moves:['R','R′','U','U′'],outDetail:'平板已订阅，MTU 247',lastTest:true};
  const scOpts={brand:'qiyi',app:'gan',order:3};
  const compat={...scOpts,scFour:true,suggestion:'GANi4_48B1'};
  await paint(scOpts);
  const mode4=page.locator('#scCompat'),syncSc=page.locator('#syncGan');
  assert.equal(await mode4.getAttribute('aria-pressed'),'false');
  await mode4.tap();assert.deepEqual(await lastCommand(),['scMode','gen4']);
  await paint(compat);await snap('sc-choice');
  assert.equal(await mode4.getAttribute('aria-pressed'),'true');
  assert(!await normal.isVisible());assert.equal(await page.locator('#alias').innerText(),compat.suggestion);
  await page.locator('#scDefault').tap();assert.deepEqual(await lastCommand(),['scMode','gen2']);
  await paint({...scOpts,brand:'moyu'});
  await page.locator('#scI3').tap();assert.deepEqual(await lastCommand(),['scMode','i3']);
  await paint({...scOpts,brand:'moyu',scI3:true,suggestion:'GANi30rb'});
  assert.equal(await page.locator('#scI3').getAttribute('aria-pressed'),'true');
  assert.equal(await page.locator('#scDefault').getAttribute('aria-pressed'),'false');
  await snap('gan-i3');
  const scActive={...live,...compat,alias:compat.suggestion,selected:{name:'QY-QYSC-S-1234',tail:'1234'},
    ganCommands:1,ganStateAsked:true,ganStateSent:true,linkMoves:4,protocol:'奇艺 QYSC'};
  await paint({...scActive,stage:'CONNECTED'});
  assert.match(await page.locator('#scStatus').innerText(),/尚未订阅/);assert(!await syncSc.isVisible());
  await paint({...scActive,ganStateSent:false});assert(!await syncSc.isVisible());
  await paint({...scActive,ganCommands:0,ganInvalid:2});
  assert.match(await page.locator('#scStatus').innerText(),/指令未识别/);
  assert(!await syncSc.isVisible()); assert.match(await page.locator('#how').innerText(),/指令未识别/);
  assert.match(await page.locator('#steps span:last-child').innerText(),/核对指令/);
  const carryCheck={...scActive,scFour:false,scI3:false,scAuto:true,suggestion:'GAN356iCarry',alias:'GAN356iCarry',
    ganCommands:0,ganInvalid:3,ganStateAsked:false,linkMoves:8,submitted:8,turns:8,tx:18,waitMean:2,waitPeak:5,ackMean:5,ackPeak:10,
    moves:['U','U′','F','F′','R','R′','D','D′'],peakTps:3};
  await paint(carryCheck);
  assert.match(await page.locator('#scStatus').innerText(),/GAN356iCarry.*另一台安卓设备/);
  assert.match(await page.locator('#outInfo').innerText(),/8 条转动通知.*0 条有效指令.*3 条/);
  assert(!await syncSc.isVisible());
  await snap('sc-check');
  const rescue=page.locator('#rescueGan');
  assert(!await rescue.isVisible());
  const unrecognized={...carryCheck,rescueTicket:'9-2-1',namedAdv:true,queued:0};
  for(const brand of ['qiyi','moyu']){
    const source=brand==='moyu'?{protocol:'魔域 MY32',selected:{name:'WCU_MY32_1234',tail:'1234'}}:{};
    await paint({...unrecognized,brand,...source});
    assert(await rescue.isVisible());assert(await rescue.isEnabled());
    assert((await rescue.boundingBox()).height>=44);
    assert.match(await page.locator('#how').innerText(),/重开并核对/);
    assert.doesNotMatch(await page.locator('#packetTotals').innerText(),/合并/);
    assert.match(await page.locator('#packetTotals').innerText(),/单独发送/);
    await rescue.tap();assert.deepEqual(await lastCommand(),['rescueGan','9-2-1']);
    await snap('gan-retry-'+brand);
  }
  await paint({...unrecognized,queued:1});assert(await rescue.isDisabled());
  for(const diff of [{order:2},{stage:'ADVERTISING'},{rescueTicket:''},{app:'moyu'},{namedAdv:false},{ganBound:true},
    {ganCommands:1},{ganControls:1},{recovering:true},{approval:true},{writing:true},{solo:true}]){
    await paint({...unrecognized,...diff});assert(!await rescue.isVisible(),JSON.stringify(diff));
    assert(await page.evaluate(()=>{const n=commands.length;document.getElementById('rescueGan').click();return n===commands.length;}));
  }
  await paint({...scActive,exchange:true});
  assert.match(await page.locator('#stage').innerText(),/已识别请求/);
  assert.match(await page.locator('#outInfo').innerText(),/初始图案有系统回执/);
  await snap('gan-exchange');
  for(const app of ['gan','moyu']){
    const slow={...scActive,app,brand:'qiyi',queued:4,ganInvalid:0,myCommands:1};
    await paint(slow);
    assert.match(await page.locator('#stage').innerText(),/4 步待发/);
    assert.match(await page.locator('#how').innerText(),/发送落后/);
    await paint({...slow,queued:0});
    assert.doesNotMatch(await page.locator('#how').innerText(),/发送落后/);
  }
  await paint({...unrecognized,queued:5});
  assert.match(await page.locator('#stage').innerText(),/未识别/);
  await paint(scActive);await snap('sc-live');
  assert(!await mode4.isVisible());assert(await syncSc.isEnabled());
  await syncSc.tap();assert.deepEqual(await lastCommand(),['syncGan','9']);
  await paint({...scActive,brand:'moyu'});assert(await syncSc.isEnabled());
  await syncSc.tap();assert.deepEqual(await lastCommand(),['syncGan','9']);
  assert(!await page.locator('#assistGan').isVisible());
  await paint({...scActive,ganCommands:0,ganInvalid:5,ganStateAsked:false,ganBound:true});
  assert.match(await page.locator('#scStatus').innerText(),/已核对广播，指令未识别/);
  await paint({...scActive,ganCommands:0,ganInvalid:3,ganStateAsked:false});
  assert.match(await page.locator('#scStatus').innerText(),/核对本次广播/);
  await paint({...scOpts,running:false,order:3});
  assert(await page.locator('#assistHelp').isVisible());
  assert.match(await page.locator('#assistHelp').innerText(),/不用搜索/);
  await page.locator('#assistGan').tap();assert.deepEqual(await lastCommand(),['assistGan','']);
  await paint({...scOpts,running:false,order:2});assert(!await page.locator('#assistGan').isVisible());
  const checkAd={...carryCheck,stage:'ADVERTISING',ganTicket:'33',namedAdv:true,outDetail:'带名称广播已开启，等待魔方星球连接。'};
  await paint(checkAd);await page.locator('#ganAddress').tap();assert.deepEqual(await lastCommand(),['ganAddress','33']);
  assert.match(await page.locator('#nameHint').innerText(),/先直接连接/);
  assert(await page.locator('#ganCheckHelp').isVisible());
  assert.match(await page.locator('#ganCheckHelp').innerText(),/另一台安卓设备.*iPad/);
  await snap('gan-match');
  for(const diff of [{ganBound:true},{ganTicket:''},{namedAdv:false},{stage:'CONNECTED'},{order:2},{brand:'gan'},{approval:true}]){
    await paint({...checkAd,...diff});assert(!await page.locator('#ganAddress').isVisible());assert(!await page.locator('#ganCheckHelp').isVisible());
  }
  for(const diff of [{approval:true},{writing:true},{recovering:true},{solo:true},{order:2,brand:'moyu'},{brand:'gan'}]){
    await paint({...scActive,...diff});assert(!await syncSc.isVisible());
  }
  await paint({...scActive,queued:3});assert(await syncSc.isDisabled());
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
  assert.match(await page.locator('#syncTitle').innerText(),/魔方星球 请求复原同步/);
  await cancel.tap();assert.deepEqual(await lastCommand(),['reject','34']);
  const twoLive={...live,...two,phase:'RUN',selected:{name:'WCU_MY22_1234',tail:'1234'},solo:true,stage:'OFF',turns:6,checked:-1,moves:[],faces:'UUUURRRRFFFFDDDDLLLLBBBB',outDetail:'',poseCount:48,poseSent:0};
  const reverseLive={...twoLive,solo:false,stage:'SUBSCRIBED',alias:'GAN251Ui_0123',linkMoves:6,tx:10,poseSent:37,nameStatus:'正在临时使用魔方名称，停止时会尝试恢复手机原名。',g2mLog:'已连接\n目标 App 已订阅'};
  await paint(reverseLive);await snap('two-reverse');
  assert.match(await page.locator('#sent').innerText(),/已转发 6 步/);
  assert.match(await page.locator('#rateNote').innerText(),/回执.*核对/);
  assert(await page.locator('#inputRate').isVisible());
  assert.equal(await page.locator('#alias').innerText(),'GAN251Ui_0123');
  assert.equal(await page.locator('.face i').count(),24);
  assert.match(await page.locator('#gyroStats').innerText(),/48 帧.*37 帧/);
  assert.match(await page.locator('#twoCredits').innerText(),/反向适配.*待实测/);
  await page.locator('[data-cmd=copy]').tap();assert.deepEqual(await lastCommand(),['copy','']);
  const my22={...reverseLive,brand:'gan',app:'moyu',selected:{name:'GAN251Ui_1234',tail:'1234'},alias:'WCU_MY22_6743',
      stage:'ADVERTISING',linkMoves:0,poseSent:0};
  await paint(my22);await snap('my22');
  assert.equal(await page.locator('#alias').innerText(),'WCU_MY22_6743');
  assert(!await page.locator('#tempName').isVisible());
  await paint({...my22,order:3,alias:'WCU_MY32_6743'});assert(await page.locator('#tempName').isVisible());
  const ganMotion={...live,brand:'gan',order:3,app:'qiyi',running:true,ready:true,solo:false,stage:'ADVERTISING',session:'29',
    protocol:'GAN Gen4',hardware:'GANi4',selected:{name:'GANi4_3141',tail:'3141'},alias:'QY-QYSC-S-5108',match:false,namedAdv:false,
    poseOnline:true,poseCount:165,poseAngle:65,poseDescription:'已收到姿态',poseSent:0,tx:0,turns:8,outDetail:'请在另一台设备上搜索虚拟魔方。'};
  await paint({...ganMotion,motionSupported:false,poseModel:'奇艺 SC'});
  assert(await page.locator('#qiNotice').isVisible());
  assert(!await page.locator('#poseOn').isVisible());
  for(const brand of ['moyu','gan']){
    await paint({brand,app:brand==='gan'?'moyu':'gan',order:3,running:false});
    await page.locator('#appsqiyi').tap();
    assert.match((await lastCommand())[1],new RegExp('^'+brand+'[|]qiyi[|]'));
    await paint({brand,app:'qiyi',order:3,running:false,suggestion:'QY-QYSC-S-5108'});
    assert(await page.locator('#qiPolicy').isVisible());
    assert.match(await page.locator('#qiExplain').innerText(),/不转发陀螺仪/);
    assert(!await page.locator('#motionChoice').isVisible());
    if(brand==='gan')await snap('qiyi-policy');
    await page.locator('#qiAccept').tap();
    assert(!(await page.locator('#qiPolicy').isVisible()));
    await page.locator('#start').tap();assert.deepEqual(await lastCommand(),['start','']);
    await paint({...ganMotion,brand,stage:'SUBSCRIBED',motionSupported:true,poseSent:22,forwardPose:true});
    for(const id of ['motion','poseOn','poseOff','sensor','changeProfile'])assert(!await page.locator('#'+id).isVisible());
    assert(await page.locator('#qiNotice').isVisible());
  }
  // Keep the profile-change checks on GAN output, which still supports both modes.
  const late={...ganMotion,app:'gan',brand:'moyu',scAuto:true,motionSupported:false,poseModel:'GAN Gen2 (iCarry)',
    alias:'GAN356iCarry',modelTicket:'29-9-1-ADVERTISING',modelNext:'GAN Gen2 (i3)'};
  const switchModel=page.locator('#changeProfile');
  await paint(late);assert.match(await switchModel.innerText(),/转发姿态/);
  await snap('late-sensor');
  await switchModel.tap();assert.deepEqual(await lastCommand(),['changeProfile',late.modelTicket]);
  for(const diff of [{recovering:true},{detecting:true},{naming:true},{poseCount:0},{approval:true},{stage:'CONNECTED'},{modelTicket:''},{order:2}]){
    await paint({...late,...diff});assert(!await switchModel.isVisible());
  }
  await paint({...late,motionSupported:true,stage:'SUBSCRIBED',modelNext:'GAN Gen2 (iCarry)'});
  assert.match(await switchModel.innerText(),/仅发面转动/);
  const gyroOut={...ganMotion,app:'moyu',alias:'WCU_MY32_5108',motionSupported:true,poseModel:'WCU MY32 B'};
  await paint(gyroOut);
  assert(!await page.locator('#qiNotice').isVisible());assert(await autogyro.isDisabled());
  assert(await page.locator('#tempName').isVisible());await page.locator('#tempName').tap();
  assert.deepEqual(await lastCommand(),['tempName','29']);
  await snap('gyro-gan');
  await paint({...gyroOut,stage:'SUBSCRIBED',tx:9,namedAdv:true,match:true});
  assert(!await page.locator('#tempName').isVisible());assert(await page.locator('#poseOn').isVisible());
  await page.locator('#poseOn').tap();assert.deepEqual(await lastCommand(),['poseOn','29']);
  await paint({...gyroOut,stage:'SUBSCRIBED',forwardPose:true,poseSent:22,tx:9});
  assert(!await page.locator('#qiNotice').isVisible());await page.locator('#poseOff').tap();
  assert.deepEqual(await lastCommand(),['poseOff','29']);
  await paint({...gyroOut,poseOnline:false,poseCount:0,poseDescription:'尚未检测到姿态',stage:'SUBSCRIBED'});
  assert(!await page.locator('#poseOn').isVisible());assert(!await page.locator('#angleMeter').isVisible());
  await paint({...gyroOut,brand:'moyu',app:'gan',solo:true,stage:'OFF',poseOnline:false,poseCount:0,hardware:'WCU_MY32',protocol:'魔域 MY3'});
  assert(!await page.locator('#tempName').isVisible());await page.locator('#sensor').tap();
  assert.deepEqual(await lastCommand(),['sensor','29']);
  await paint(gyroOut);
  await page.locator('#center').tap();assert.deepEqual(await lastCommand(),['center','29']);
  const my32={...live,order:3,brand:'gan',app:'moyu',alias:'WCU_MY32_6190',selected:{name:'GAN356iCarry',tail:'5F89'},
     turns:365,tx:379,linkMoves:361,submitted:361,tps:5,peakTps:8,peakQueue:2,waitMean:5,waitPeak:41,ackMean:31,ackPeak:60,myCommands:8,wcuTicket:'9-3-1'};
  const watch={...my22,session:'31',stage:'SUBSCRIBED',protocol:'GAN Gen4',hardware:'251Ui',
      poseCount:716,peakTps:15,tps:10,turns:28,linkMoves:28,poseSent:684,
      g2mLog:'已连接\n已订阅'};
  await paint(watch);await snap('g2m-live');
  const steady=await page.evaluate(state=>{
    const cells=Array.from(document.querySelectorAll('#net .face i'));
    const element=document.getElementById('gyroSwitch');
    const records=new MutationObserver(()=>{});records.observe(document.querySelector('main'),{childList:true,subtree:true});
    for(let n=1;n<=120;n++)window.update({...state,turns:state.turns+n,tps:n%20,poseCount:state.poseCount+n,
      faces:n%2?state.faces.slice(4)+state.faces.slice(0,4):state.faces});
    const changes=records.takeRecords();records.disconnect();
    return [cells.length,cells.every(c=>c.isConnected),element===document.getElementById('gyroSwitch'),changes.length];
  },{...main,...watch});
  assert.deepEqual(steady,[24,true,true,0]);
  assert(await page.locator('#aliasCard').isVisible());
  assert(!await page.locator('#nameMessage').isVisible());
  assert.match(await page.locator('#nameHint').innerText(),/尝试恢复/);
  await paint({...watch,phase:'RECONNECT',ready:false,recovering:true});
  assert.match(await page.locator('#how').innerText(),/重连/);
  assert(!await page.locator('#net').isVisible());
  await paint(watch);
  assert.match(await page.locator('#stage').innerText(),/WCU CUBE 已订阅/);
  assert.match(await page.locator('#gyroStats').innerText(),/716 帧.*684 帧/);
  for (const state of [watch,reverseLive,twoLive]){
    await paint(state);assert(await page.locator('#sync').isEnabled());
    await page.locator('#sync').tap();assert.deepEqual(await lastCommand(),['reset','']);
    await paint({...state,approval:true,ticket:386,fromPhone:state.solo});
    assert(await approval.isDisabled());
    await page.waitForSelector('[data-cmd=approve]:enabled');
    if(state===watch)await snap('pocket-confirm');
    await approval.tap();assert.deepEqual(await lastCommand(),['approve','386']);
    await paint({...state,writing:true,reset:'已请求写回，等待实体读回确认…'});
    assert(!await page.locator('#sync').isVisible());assert(await page.locator('#reset').isVisible());
    await paint({...state,reset:'实体回读已确认复原。'});
    assert.match(await page.locator('#reset').innerText(),/回读已确认/);
  }
  await paint(watch);
  for(const id of ['retry','restartWcu','motion','performancePanel','speedChoice'])assert(!await page.locator('#'+id).isVisible());
  assert(!await page.locator('[data-cmd=refresh]').isVisible());
  await gyro.tap();assert.deepEqual(await lastCommand(),['g2mOff','31']);
  await paint({...watch,g2mGyro:false,turns:29,linkMoves:29});
  assert.equal(await gyro.getAttribute('aria-checked'),'false');assert.equal(await page.locator('#turns').innerText(),'29');
  await gyro.tap();assert.deepEqual(await lastCommand(),['g2mOn','31']);
  await page.locator('#twoLogs summary').tap();
  assert.match(await page.locator('#logText').innerText(),/已订阅/);
  await paint({...watch,g2mLog:'<img src=bogus>测试'});
  assert.equal(await page.locator('#logText img').count(),0);assert.match(await page.locator('#logText').innerText(),/<img/);
  await page.locator('#clearG2m').tap();assert.deepEqual(await lastCommand(),['clearG2m','31']);
  await paint({...watch,g2mLog:''});assert(await page.locator('#clearG2m').isDisabled());
  await page.locator('#twoLogs summary').tap();
  await paint({...watch,stage:'ADVERTISING',hasDrop:true});assert(await drop.isVisible());
  await page.locator('#replace').tap();assert.deepEqual(await lastCommand(),['replace','31']);
  await paint(twoLive);assert(!await gyro.isVisible());assert(await gyro.isDisabled());
  assert(!await page.locator('#aliasCard').isVisible());assert(!await page.locator('#out').isVisible());
  await snap('twoLive');await page.locator('#stop').tap();assert.deepEqual(await lastCommand(),['stop','']);
// Simulate a delayed phone-side callback in both modes. These are UI fixtures, not device results.
const burst={...my32,motionSupported:true,poseModel:'WCU MY32 B',forwardPose:true,poseSent:621,protocol:'GAN Gen4',hardware:'GANi4',selected:ganMotion.selected,fast:true,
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
assert(!await page.locator('#poseOn').isVisible());assert(await page.locator('#poseOff').isVisible());
assert(await page.locator('#center').isVisible());assert.match(await page.locator('#poseHint').innerText(),/转动优先/);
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
await paint({...ganMotion,stage:'SUBSCRIBED',outputMtu:23});
assert.match(await page.locator('#stage').innerText(),/等待协商/);
await paint({...ganMotion,stage:'SUBSCRIBED',outputMtu:247,ganInvalid:2});
assert.match(await page.locator('#stage').innerText(),/指令未识别/);
await paint({...ganMotion,stage:'SUBSCRIBED',outputMtu:247,qyHello:1,qyQueries:1,qyAcks:4,linkMoves:4,tx:7,modelTicket:'29-9-3-SUBSCRIBED',modelNext:'奇艺 SC',fast:true,forwardPose:true,poseSent:21});
assert.match(await page.locator('#outInfo').innerText(),/1 次初始化、1 次图案查询、4 次确认/);
assert.equal(await page.locator('#steps span:last-child').innerText(),'App 订阅');
assert(!await page.locator('#poseOff').isVisible());assert(await page.locator('#qiNotice').isVisible());
assert(!await page.locator('#motion').isVisible());
await snap('qiyi-live');
for(const fast of [false,true]){
  const qi={...ganMotion,running:true,stage:'SUBSCRIBED',fast,outputMtu:185,qyHello:1,qyEnqueued:24,submitted:24,linkMoves:24,turns:24,tx:26,peakTps:15,peakQueue:3};
  await paint({...qi,running:false});
  assert.match(await page.locator('#speedHint').innerText(),/两种模式都逐步发送/);
  const qToggle=page.locator('#qyHistorySwitch');
  assert(await page.locator('#qyTiming').isVisible());
  assert.equal(await page.locator('#qyPolicy').innerText(),'仅当前步');
  assert(!await qToggle.isVisible());
  await page.locator('#qyTiming summary').tap();
  assert.equal(await qToggle.getAttribute('aria-checked'),'false');
  await qToggle.tap();assert.deepEqual(await lastCommand(),['qyHistory','on']);
  await paint({...qi,running:false,qyHistory:true});
  assert.equal(await qToggle.getAttribute('aria-checked'),'true');
  assert.equal(await page.locator('#qyPolicy').innerText(),'附带历史');
  await qToggle.tap();assert.deepEqual(await lastCommand(),['qyHistory','off']);
  await paint({brand:'moyu',order:3,app:'qiyi',suggestion:'QY-QYSC-S-5108',fast});
  assert(await qToggle.isEnabled());
  if(fast)await snap('qiyi-timing');
  await paint({...qi,qyHistory:true});
  assert(!await qToggle.isVisible());assert(!await qToggle.isEnabled());
  assert.match(await page.locator('#packetTotals').innerText(),/附带历史/);
  await paint(qi);
  assert.match(await page.locator('#packetTotals').innerText(),/24 步.*单独发送.*仅当前步/);
  assert.doesNotMatch(await page.locator('#packetTotals').innerText(),/合并/);
  assert.match(await page.locator('#outInfo').innerText(),/入队 24 步，手机回调成功 24 步/);
  assert(!await page.locator('#qyWarning').isVisible());
  await paint({...qi,queued:5,tps:15,peakQueue:5,submitted:19,linkMoves:18,tx:20,waitMean:32,waitPeak:175,ackMean:33,ackPeak:260});
  assert.match(await page.locator('#how').innerText(),/停手/);
  assert.match(await page.locator('#stage').innerText(),/5 步待发/);
  if(fast)await snap('qiyi-slow');
  await paint({...qi,qyResyncs:1,qyCleared:2,qyUncertain:1,submitted:22,linkMoves:21,tx:24,waitMean:7,waitPeak:53,ackPeak:74});
  assert.match(await page.locator('#how').innerText(),/保存摘要/);
  assert.match(await page.locator('#qyWarning').innerText(),/取消发送 2 步，回调报错 1 次/);
  assert.equal(await page.locator('#steps span:last-child').innerText(),'App 订阅');
  if(fast)await snap('qiyi-warning');
  await paint(qi);
  assert(!await page.locator('#qyWarning').isVisible());
}

await paint({...burst,targetPoseOff:true,forwardPose:false});
assert(!await page.locator('#poseOn').isVisible());assert.match(await page.locator('#poseHint').innerText(),/目标 App 已关闭/);
await paint({...burst,posePaused:true,forwardPose:false});
assert(!await page.locator('#poseOn').isVisible());assert.match(await page.locator('#poseHint').innerText(),/三次/);
await paint({...burst,forwardPose:false,fast:false,packed:0,waitMean:0,waitPeak:0,ackMean:-1,ackPeak:-1});
assert.equal(await page.locator('#speedStatus').innerText(),'标准');
assert.deepEqual(await page.locator('#metrics b').allTextContents(),['2 步','0 ms','—']);
assert(await page.locator('#poseOn').isVisible());
await paint({...my32,linkMoves:0,submitted:0,peakQueue:0,waitMean:-1,waitPeak:-1,ackMean:-1,ackPeak:-1});
assert.deepEqual(await page.locator('#metrics b').allTextContents(),['0 步','—','—']);
assert.deepEqual(await page.locator('#metrics span').allTextContents(),['0 步','—','—']);
await paint(my32);await snap('my32');
  assert(!await gyro.isVisible());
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
  await paint({restorable:true,nameStatus:'等待恢复蓝牙名'});
  await page.locator('#restoreName').tap();assert.deepEqual(await lastCommand(),['restoreName','']);
  await paint({...live,approval:true,fromPhone:true});
  await page.waitForTimeout(500);
  assert.equal(await approval.isDisabled(),true);
  await cancel.tap();assert.deepEqual(await lastCommand(),['reject','']);
  await paint({...live,approval:true,fromPhone:true,ticket:37});
  await paint({...live,ready:false,phase:'RECONNECT',approval:true,ticket:37});
  assert.equal(await approval.isVisible(),false);
  await paint({...twoLive,faces:'',moves:[]});
  assert(!await page.locator('#net').isVisible());assert(await page.locator('#turns').isVisible());
  await paint({...twoLive,faces:live.faces});
  assert.equal(await page.locator('.face i').count(),0);
  await paint({...live,faces:twoLive.faces});
  assert.equal(await page.locator('.face i').count(),0);
  await paint({phase:'ERROR',detail:'手机未提供广播'});assert(await page.locator('#msg').isVisible());
  for(const width of [320,360,390,430,600]){
   await page.setViewportSize({width,height:800});
   for(const view of [compat,scActive,checkAd,{...scOpts,brand:'moyu',scI3:true,suggestion:'GANi30rb'},{...scActive,brand:'moyu',ganControls:147,ganInvalid:16,ganCommands:0}]){
     await paint(view);
     assert(await page.evaluate(()=>document.documentElement.scrollWidth)<=width,'SC overflow '+width);
   }
   for(const order of [2,3])for(const brand of ['moyu','gan','qiyi'])for(const app of ['moyu','gan','qiyi']){
     if(order===2&&(brand==='qiyi'||app==='qiyi'||app===brand))continue;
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
       await twoPanel(brand==='moyu');
       assert(await page.evaluate(()=>{
         const box=id=>document.getElementById(id).getBoundingClientRect();
         return box('gyroTitle').right<=box('gyroSwitch').left && box('start').bottom<innerHeight &&
          box('gyroSwitch').height>=44 && box('start').height>=44 && box('twoCredits').bottom<innerHeight;
       }),'two-layer UI fits at '+width);
     }else await g2mBlocked();
     const timing=order===3&&app==='qiyi'&&brand!=='qiyi';
     assert.equal(await page.locator('#qyTiming').isVisible(),timing);
     if(timing){
       await page.locator('#qyTiming').evaluate(el=>{el.open=true});
       assert(await page.locator('#qyHistorySwitch').isEnabled());
       assert(await page.evaluate(()=>document.documentElement.scrollWidth)<=width,'timer settings '+width);
       await page.locator('#qyTiming').evaluate(el=>{el.open=false});
     }
     assert.equal(await fast.isVisible(),order===3&&brand!==app);
     assert.equal(await fast.isEnabled(),order===3&&brand!==app);
     assert.equal(await page.locator('#brandsqiyi').isVisible(),order===3);
     assert.equal(await page.locator('#appsqiyi').isVisible(),order===3);
     assert.equal(await page.locator('#order'+order).getAttribute('aria-pressed'),'true');
   }
   if(width===320)await snap('narrow');
   await paint(my22);assert(await page.evaluate(()=>document.documentElement.scrollWidth)<=width,'MY22 overflow '+width);
   await paint({...watch,hasDrop:true,poseCount:63680,poseSent:3412,g2mLog:'abc'.repeat(380)});
   assert(await drop.isVisible());assert(await gyro.isVisible());
   await page.locator('#twoLogs summary').tap();
   assert(await page.evaluate(()=>document.documentElement.scrollWidth)<=width,'MY22 diagnostic overflow '+width);
   await page.locator('#twoLogs summary').tap();
   await paint(twoSearch);
  assert(await page.locator('#solveFirst').isVisible());assert(await page.evaluate(()=>document.documentElement.scrollWidth)<=width,'two search overflow '+width);
   await paint(reverseLive);assert(await page.evaluate(()=>document.documentElement.scrollWidth)<=width,'reverse overflow '+width);
   await paint(my32);assert(await page.evaluate(()=>document.documentElement.scrollWidth)<=width,'MY32 overflow '+width);
await paint({...burst,waitPeak:2999,ackPeak:3888,submitted:74224,packed:32913});
assert(await page.evaluate(()=>document.documentElement.scrollWidth)<=width,'performance overflow '+width);
   await paint({...search,devices:[...devices,{...devices[1],id:'7-5',name:'GAN'+'9'.repeat(45)}]});
   assert(await page.evaluate(()=>document.documentElement.scrollWidth)<=width,'scan overflow '+width);
   for(const state of [live,twoLive]){
     await paint({...state,approval:true,fromPhone:true,ticket:52});
     assert(await page.evaluate(()=>document.documentElement.scrollWidth)<=width,'confirmation overflow '+width);
     assert.equal(await approval.isVisible(),true);
     const cols=await page.locator('.face').first().evaluate(f=>getComputedStyle(f).gridTemplateColumns.split(' ').length);
     assert.equal(cols,state.order||3);
   }
  }
  assert.deepEqual(errors,[]);console.log('Panel PASS: 55 layouts plus 25 GAN output layouts (5 widths), initial 3x3, G2M selection for 2x2 both directions, single-action search, session guard, device selection, gyro toggles, live counters, escaped logs and clear, copy name, solo, saved diagnostic, permissions, ticketed 3x3 reset, 120 G2M and 81 3x3 in-place updates, speed metrics, QiYi timing choice on both sources, zero network calls.');
 }finally{await browser.close();}
}
run().catch(e=>{console.error(e.stack);process.exitCode=1});
