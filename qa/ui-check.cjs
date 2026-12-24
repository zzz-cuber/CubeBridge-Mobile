// Local HTML panel tests. Run at the repository root with Node and Playwright.
const {chromium}=require('playwright'), fs=require('fs'),assert=require('node:assert/strict'),path=require("path");
const read=name=>fs.readFileSync('assets/'+name,'utf8');
const html=read('index.html').replace('/*STYLE*/',()=>read('style.css')).replace('/*SCRIPT*/',()=>read('panel.js'));
const main={
  brand:'moyu',app:'gan',profile:'B',phase:'IDLE',stage:'OFF',running:false,solo:false,
  moves:[],devices:[],suggestion:'GAN356iCarry',detail:'',outDetail:'',faces:'',battery:-1,tx:0,turns:0,
  ready:false,approval:false,solved:false,writing:false,cap:'ON',health:'',note:'',reset:'',lastTest:false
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
  assert(await page.locator('#creator').isVisible());
  await snap('phone');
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
  await paint({running:true,phase:'SCAN',devices:[{name:'WCU_MY32_1234',address:'example',known:true,rssi:-51}]});
  assert.equal(await page.locator('#sync').isVisible(),false);
  assert.equal(await page.locator('#order2').isDisabled(),true);
  await snap('select');await page.locator('.device').tap();
  assert.deepEqual(await page.evaluate(()=>commands.pop()),['connect','example']);
  const live={running:true,phase:'RUN',stage:'SUBSCRIBED',ready:true,battery:85,turns:4,checked:4,tx:7,
     faces:'URFDLB'.split('').map(c=>c.repeat(9)).join(''),solved:true,moves:['R','R′','U','U′'],outDetail:'平板已订阅，MTU 247',lastTest:true};
  await paint(live);await snap('connected');assert.equal(await page.locator('.face i').count(),54);
  assert.equal(await page.locator('#sync').isEnabled(),true);
  await page.locator('#sync').tap();assert.deepEqual(await lastCommand(),['reset','']);
  await paint({...live,approval:true,fromPhone:true,ticket:33});
  assert.equal(await approval.isDisabled(),true);
  await snap('confirm');
  assert.match(await page.locator('#prompt').innerText(),/写回魔方芯片/);
  await approval.tap();
  assert.deepEqual(await lastCommand(),['approve','33']);
  await paint({...live,approval:true,fromPhone:true,ticket:33});
  assert.equal(await approval.isDisabled(),true);
  await paint({...live,writing:true,reset:'等待回读'});
  assert.equal(await page.locator('#sync').isVisible(),false);
  assert.equal(await page.locator('#reset').innerText(),'等待回读');
  await paint({...live,solo:true,stage:'OFF'});await snap('single');
  assert(!(await page.locator('#out').isVisible()));assert(!(await page.locator('#aliasCard').isVisible()));
  await page.locator('#sync').tap();assert.deepEqual(await lastCommand(),['reset','']);
  await paint({...live,approval:true,ticket:34});
  assert.match(await page.locator('#syncTitle').innerText(),/平板请求/);
  await cancel.tap();assert.deepEqual(await lastCommand(),['reject','34']);
  const twoLive={...live,...two,solo:true,stage:'OFF',turns:6,checked:6,moves:['R','R′','U','U′','F','F′'],faces:'UUUURRRRFFFFDDDDLLLLBBBB'};
  await paint(twoLive);await snap('twoLive');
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
     assert.equal(await page.locator('#brandsqiyi').isVisible(),order===3);
     assert.equal(await page.locator('#appsqiyi').isVisible(),order===3);
     assert.equal(await page.locator('#order'+order).getAttribute('aria-pressed'),'true');
   }
   if(width===320)await snap('narrow');
   for(const state of [live,twoLive]){
     await paint({...state,approval:true,fromPhone:true,ticket:52});
     assert(await page.evaluate(()=>document.documentElement.scrollWidth)<=width,'confirmation overflow '+width);
     assert(await approval.isVisible());
     const cols=await page.locator('.face').first().evaluate(f=>getComputedStyle(f).gridTemplateColumns.split(' ').length);
     assert.equal(cols,state.order||3);
   }
  }
  assert.deepEqual(errors,[]);console.log('Panel PASS: 65 route layouts + 10 confirmation layouts, 2x2/3x3, relay, solo, scan, profile, errors, ticketed reset, zero network calls.');
 }finally{await browser.close();}
}
run().catch(e=>{console.error(e.stack);process.exitCode=1});
