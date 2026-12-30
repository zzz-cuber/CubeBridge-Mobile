// SPDX-License-Identifier: GPL-3.0-only
// Usage: node qa/packet-review.cjs <CB_SYNTHETIC_LOG_DIR> [screenshots-directory] [standalone-html]
// Generate only synthetic input via qa/relay/run.py ... packets. Do not supply private traces.
'use strict';
const {chromium}=require('playwright'),assert=require('node:assert/strict');
const path=require('node:path'),fs=require('node:fs'),{pathToFileURL}=require('node:url');
const [, , fixtureDir, out, source='docs/packet-review.html']=process.argv;
if(out)fs.mkdirSync(out,{recursive:true});
const fixture=name=>fs.readFileSync(path.join(fixtureDir,'synthetic-'+name+'.txt'),'utf8');
const passive=fixture('passive'),active=fixture('query'),retry=fixture('retry');
const raw=passive.split('\n').find(x=>x.includes('\tWRITE\t')).split('\t').pop().match(/../g).join(' ');
const slice=passive.split('\n');
slice.splice(250,111,'# GAP first=245 last=355');
const cut=slice.join('\n').replaceAll('stored=786 dropped=0','stored=675 dropped=111').replace('rows=786','rows=675');
const vps=[[320,568],[360,720],[393,850],[1150,850]];
(async()=>{
 const b=await chromium.launch({executablePath:process.env.CB_BROWSER||undefined,headless:true});
 try{
  const p=await b.newPage(),errors=[];
  p.on('request',r=>{if(!r.url().startsWith('file:'))errors.push(r.url())});
  p.on('pageerror',e=>errors.push(String(e)));
  p.on('console',m=>{if(m.type()==='error')errors.push(m.text())});
  await p.route('https://**/*',r=>r.abort());
  const get=id=>p.locator('#'+id),txt=id=>get(id).innerText();
  const load=async s=>{
   await get('file').setInputFiles({name:'test.txt',mimeType:'text/plain',buffer:Buffer.from(s)});
   await p.waitForFunction(()=>!document.querySelector('#body').hidden||document.querySelector('#message').innerText.length>0);
  };
  async function visible(s,pattern){
   await load(s);assert.equal(await txt('message'),'');assert.match(await txt('finding'),pattern);
  }
  const fit=async()=>assert.equal(await p.evaluate(()=>document.documentElement.scrollWidth-innerWidth),0);
  for(const [width,height] of vps){
   await p.setViewportSize({width,height});
   await p.goto(pathToFileURL(path.resolve(source)).href);await fit();
   await visible('\uFEFF'+passive.replaceAll('\n','\r\n'),/未识别写入/);
   for(const item of ['3 / 1','3 / 3','157 / 157','154','126'])assert((await txt('counts')).includes(item),item);
   await fit();
   if(out)await p.screenshot({path:path.join(out,'review-'+width+'.png')});
   assert.match(await txt('perSub'),/收到 154 步，面转成功回调 154 次/);
   assert.match(await txt('perSub'),/步号 126.*步号 127.*步号相邻/);
   await get('filter').selectOption('unknown');assert.equal(await txt('result'),'3 条');
   assert.equal(await p.locator('#rows details').count(),3);assert(!(await txt('rows')).includes(raw));
   await p.locator('#rows summary').first().click();
   await p.locator('#rows details code').last().waitFor();
   assert((await txt('rows')).includes(raw));await fit();
   await get('scope').selectOption('u1');assert.equal(await txt('result'),'3 条');
   await get('filter').selectOption('turn');assert(await get('next').isEnabled());
   assert.match(await txt('rows'),/按时序 · 订阅 1/);
   await get('next').click();assert.match(await txt('page'),/第 2 /);await get('prev').click();
   await get('filter').selectOption('state');assert.match(await txt('rows'),/主动/);
   await visible(active,/图案问答/);assert((await txt('counts')).includes('1 / 1'));
   await get('filter').selectOption('state');assert.match(await txt('rows'),/图案回复/);
   await fit();await visible(retry,/图案查询和回复/);
   assert((await p.locator('#scope option').count())>=4);
   await get('filter').selectOption('tx');assert.match(await txt('rows'),/拒绝/);
   await visible(fixture('history'),/未识别写入/);assert.match(await txt('perSub'),/图案查询 0，对应回调 0/);
   await get('filter').selectOption('state');assert.match(await txt('rows'),/其他请求/);
   await visible(cut,/中段省略 111 条/);assert.match(await txt('perSub'),/跳过步号判断/);
   await get('clear').click();assert(await get('body').isHidden());assert.equal(await get('rows').textContent(),'');
   for(const invalid of ['CubeBridge Mobile · 本机诊断',passive.slice(0,-26),
     passive.replace('moveOK=154','moveOK=3'),passive.replace('kind=STATE','<script>alert(1)</script>'),
     passive.replace(raw.split(' ').join(''),'FF'),passive.replace('\tCALLBACK_OK\t','\tSTALE\t')]){
    await load(invalid);assert(await get('body').isHidden());assert.match(await txt('message'),/逐包/);
    assert.equal(await get('rows').textContent(),'');
   }
   assert.equal(await p.evaluate(()=>localStorage.length+sessionStorage.length),0);
   await fit();
  }
  assert.deepEqual(errors,[]);
  console.log('Packet review PASS: 4 viewports, passive, query, retry, history, gap, 6 invalid files each, raw match, zero network/errors.');
 }finally{await b.close()}
})().catch(e=>{console.error(e);process.exitCode=1});
