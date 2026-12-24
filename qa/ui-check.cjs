// Local HTML panel tests. Run from CubeBridgeMobile with node and Playwright.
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
  const snap=async name=>{if(capture)await page.screenshot({path:path.join(capture,name+'.png'),fullPage:true})};
  await paint({});
  assert.equal(await page.locator('#creator').innerText(),'制作者：z的三次方');
  assert(await page.locator('#creator').isVisible());
  await snap('phone');
  await page.locator('#brandsqiyi').tap();await page.locator('#appsmoyu').tap();
  assert.deepEqual(await page.evaluate(()=>commands.pop()),['select','qiyi|moyu|B']);
  await paint({brand:'qiyi',app:'moyu'});await page.locator('#a').tap();
  assert.deepEqual(await page.evaluate(()=>commands.pop()),['select','qiyi|moyu|A']);
  await paint({});await page.locator('#solo').tap();await page.locator('#start').tap();
  assert.deepEqual(await page.evaluate(()=>commands.slice(-2)),[['solo',''],['start','']]);
  await paint({running:true,phase:'SCAN',devices:[{name:'WCU_MY32_1234',address:'example',known:true,rssi:-51}]});
  await snap('select');await page.locator('.device').tap();
  assert.deepEqual(await page.evaluate(()=>commands.pop()),['connect','example']);
  const live={running:true,phase:'RUN',stage:'SUBSCRIBED',ready:true,battery:85,turns:4,checked:4,tx:7,
     faces:'URFDLB'.split('').map(c=>c.repeat(9)).join(''),solved:true,moves:['R','R′','U','U′'],outDetail:'平板已订阅，MTU 247',lastTest:true};
  await paint(live);await snap('connected');assert.equal(await page.locator('.face i').count(),54);
  await paint({...live,solo:true,stage:'OFF'});await snap('single');
  assert(!(await page.locator('#out').isVisible()));assert(!(await page.locator('#aliasCard').isVisible()));
  await paint({...live,approval:true});await page.locator('[data-cmd=reject]').tap();
  assert.deepEqual(await page.evaluate(()=>commands.pop()),['reject','']);
  await paint({phase:'ERROR',detail:'手机未提供广播'});assert(await page.locator('#msg').isVisible());
  for(const width of [320,360,390,430,600]){
   await page.setViewportSize({width,height:800});
   for(const brand of ['moyu','gan','qiyi'])for(const app of ['moyu','gan','qiyi']){
     await paint({brand,app,suggestion:'QY-QYSC-S-A3BD'});
     const rect=await page.evaluate(()=>{
      const a=document.getElementById('right').getBoundingClientRect(),b=document.getElementById('drawing').getBoundingClientRect();
      return [document.documentElement.scrollWidth, a.right, b.left,b.width];
     });
     assert(await page.locator('#creator').isVisible());
     assert(await page.evaluate(()=>document.getElementById('creator').getBoundingClientRect().bottom < document.querySelector('.hero').getBoundingClientRect().top));
     assert(rect[0]<=width,'overflow '+width);
     if(rect[3]>0)assert(rect[1]<rect[2]+1,'overlap '+[width,brand,app,rect]);
     assert.equal(await page.locator('#start').isVisible(),brand!==app);
   }
   if(width===320)await snap('narrow');
  }
  assert.deepEqual(errors,[]);console.log('Panel PASS: 45 layouts, relay, solo, scan, profile, errors, reset confirmation, zero network calls.');
 }finally{await browser.close();}
}
run().catch(e=>{console.error(e.stack);process.exitCode=1});
