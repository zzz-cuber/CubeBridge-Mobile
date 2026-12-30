'use strict';
const $=id=>document.getElementById(id);
const txt=(id,value)=>{
const e=$(id),s=String(value),node=e.firstChild;
if(node&&node.nodeType===3&&!node.nextSibling){if(node.nodeValue!==s)node.nodeValue=s}
else if(e.textContent!==s)e.textContent=s;
};
const show=(id,open)=>{const e=$(id);if(e.hidden===!!open)e.hidden=!open};
const send=(action,arg='')=>{if(window.Native)Native.send(action,arg)};
const defs={
 moyu:['魔域','WCU CUBE','#E44853','#FFF2F3','#ff9b96','#ff6369','#cb364b'],
 gan:['GAN','魔方星球','#3068DE','#EDF4FF','#90c5ff','#458eff','#2457d0'],
 qiyi:['奇艺','Smart Player Pro','#009570','#EAFAF4','#77edd3','#22c99a','#069478']
};
let current=null;
const panel=document.querySelector('main');
// Both layouts use the very same controls, listeners, network-free document
// and session. Switching must not replay an action or re-arm a pending reset.
function placeBroadcast(two){
 const first=two||panel.dataset.panel==='simple';
 const anchor=$(first?'state':'performancePanel');
 const out=$('out'),name=$('aliasCard');
 if(out.nextElementSibling!==anchor)$('running').insertBefore(out,anchor);
 if(first){
   if(name.parentNode!==out)out.appendChild(name);
 }else if(name.parentNode!==panel)panel.insertBefore(name,$('nameMessage'));
}
function usePanel(choice,save){
 const full=choice==='full',mode=full?'full':'simple';
 if(save&&panel.dataset.panel===mode)return;
 panel.dataset.panel=mode;
 panel.classList.toggle('simple',!full);
 $('simplePanel').setAttribute('aria-pressed',String(!full));
 $('fullPanel').setAttribute('aria-pressed',String(full));
 if(current)placeBroadcast(current.order===2);
 if(save){
   send('panel',mode);
   if(current&&current.approval&&!$('approve').hidden)$('approve').scrollIntoView({block:'center'});
   else window.scrollTo(0,0);
 }
}
$('simplePanel').onclick=()=>usePanel('simple',true);
$('fullPanel').onclick=()=>usePanel('full',true);
$('savedOptions').onclick=()=>{usePanel('full',true);$('fullPanel').focus()};
usePanel(panel.dataset.panel,false);
function savedOptions(v){
 const flags=[];
 if(!v.running&&v.order===3&&v.brand!==v.app){
   const gan=v.app==='gan';
   if(gan&&!v.scAuto)flags.push(v.scI3?'i3':v.scFour?'i4':'iCarry');
   if(gan&&v.carryRoute&&!v.carryBoard)flags.push('兼容补图');
   if(v.app==='moyu'&&v.profile==='A')flags.push('方案 A');
   if(v.app==='qiyi'&&v.qyHistory)flags.push('附带历史步骤');
   if(!v.fast&&!(gan&&v.scFour))flags.push('标准模式');
 }
 txt('optionsText',flags.join(' · '));
 show('savedOptions',flags.length>0);
}
let lastArt='',lastNet='',lastDevices='',lastOrder=0,lastSearch,connectAfter=0;
function tile(id,order){
 let parts='',palette=defs[id];
 const face=(x,y,ax,ay,bx,by,color)=>{
   const scale=3/order;ax*=scale;ay*=scale;bx*=scale;by*=scale;
   for(let i=0;i<order;i++)for(let j=0;j<order;j++){
     let u=x+ax*i+bx*j,v=y+ay*i+by*j;
     parts+='<path fill="'+color+'" d="M'+u+' '+v+'l'+ax+' '+ay+' '+bx+' '+by+' '+(-ax)+' '+(-ay)+'Z"/>';
   }
 };
 face(30,0,10,5,-10,5,palette[4]);face(0,15,10,5,0,10,palette[5]);face(30,30,10,-5,0,10,palette[6]);
 return '<g stroke="currentColor" stroke-width=".95" stroke-linejoin="round">'+parts+'</g>';
}
function phone(id,order){
 const step=21/order;
 return '<rect x="1" y="1" width="30" height="50" rx="6" stroke="currentColor" stroke-width="2.7" fill="none"/><path d="M11 4H21M12 47H20" stroke="currentColor" stroke-width="2.4" stroke-linecap="round"/>'+
 Array.from({length:order*order},(_,i)=>'<rect x="'+(6+i%order*step)+'" y="'+(16+step*Math.floor(i/order))+'" width="'+(step-1.5)+'" height="'+(step-1.5)+'" rx="1" fill="'+defs[id][5]+'"/>').join('');
}
function hero(c,a,solo,order){
 let key=c+a+solo+order;if(lastArt===key)return;lastArt=key;
 $('drawing').innerHTML='<svg viewBox="0 0 119 70" aria-hidden="true"><g style="color:#173760" transform="translate('+(solo?40:2)+' 5)">'+tile(c,order)+'</g>'+
 (solo?'':'<path d="M66 35h13" stroke="#b2d0ff" stroke-width="3" stroke-dasharray="2,3"/><g style="color:#d5e9ff" transform="translate(83 9)">'+phone(a,order)+'</g>')+'</svg>';
}
let qiSeen=false,qiStart=false;
function qiWarning(start){
 const dialog=$('qiPolicy');
 if(dialog.open)return;
 qiStart=start;
 txt('qiAccept',start?'知道了，继续搜索':'知道了');
 dialog.showModal();
}
$('qiPolicy').oncancel=()=>{qiStart=false;};
$('qiAccept').onclick=()=>{
 const start=qiStart;
 qiSeen=true;qiStart=false;
 $('qiPolicy').close();
 if(start&&current&&!current.running&&current.order===3&&current.app==='qiyi'&&
    current.brand!=='qiyi'&&!$('start').disabled)send('start');
};
function pick(c,a,p,order=current.order,explicit=false){
 if(!current||current.running)return;
 if(order===2){
   if(c==='qiyi')c=a==='moyu'?'gan':'moyu';
   a=c==='moyu'?'gan':'moyu';
 }
 const notice=order===3&&a==='qiyi'&&c!=='qiyi'&&
   (explicit||current.app!==a||current.brand!==c||current.order!==3);
 current.brand=c;current.app=a;current.profile=p;current.order=order;
 send('select',[c,a,p,order].join('|'));
 if(notice)qiWarning(false);
}
for(let id of Object.keys(defs)){
 const d=defs[id];
 for(let kind of ['brands','apps']){
  const b=document.createElement('button');b.id=kind+id;b.className='pick';b.dataset.brand=id;
  b.style.setProperty('--color',d[2]);b.style.setProperty('--tint',d[3]);b.disabled=true;
  b.innerHTML=kind==='brands'?'<svg viewBox="-1 -1 62 62" style="color:white" aria-hidden="true"></svg><span class="name">'+d[0]+'<span class="model" hidden></span></span>':
     '<svg viewBox="-1 -1 34 54" style="color:'+d[2]+'" aria-hidden="true"></svg>'+d[1]+'<span class="by">'+d[0]+'</span>';
  b.onclick=()=>{
    if(!current||b.disabled||b.hidden||(current.order===2&&kind==='apps'))return;
    pick(kind==='brands'?id:current.brand,kind==='apps'?id:current.app,current.profile,current.order,kind==='apps');
  };
  $(kind).appendChild(b);
 }
}
for(let n of [2,3])$('order'+n).onclick=()=>pick(current.brand,current.app,current.profile,n);
$('a').onclick=()=>pick(current.brand,current.app,'A');
$('b').onclick=()=>pick(current.brand,current.app,'B');
for(const [id,value] of [['scAuto','auto'],['scDefault','gen2'],['scI3','i3'],['scCompat','gen4']]){
 $(id).onclick=()=>{
  if(!current||current.order!==3||current.running||!['qiyi','moyu'].includes(current.brand)||current.app!=='gan'||$(id).disabled)return;
  send('scMode',value);
 };
}
for(const [id,value] of [['carryBoard','board'],['carryCompat','compat']]){
 $(id).onclick=()=>{
  if(!current||!current.carryRoute||current.running||$(id).disabled)return;
  send('carryStyle',value);
 };
}
for(const [id,value] of [['speedNormal','normal'],['speedFast','fast']]){
$(id).onclick=()=>{
if(!current||current.order===2||current.running||current.brand===current.app||$(id).disabled)return;
send('speed',value);
};
}
$('qyHistorySwitch').onclick=()=>{
 if(!current||current.order!==3||current.running||current.app!=='qiyi'||current.brand===current.app||$('qyHistorySwitch').disabled)return;
 send('qyHistory',current.qyHistory?'off':'on');
};
const approveButton=document.querySelector('[data-cmd=approve]');
const rejectButton=document.querySelector('[data-cmd=reject]');
let sentTicket=null,promptTicket=null,armTimer=null;
document.querySelectorAll('[data-cmd]').forEach(b=>b.onclick=()=>{
 const cmd=b.dataset.cmd;
 if(cmd==='clearG2m'){
   if(current&&current.order===2&&current.g2mLog&&!b.disabled)send(cmd,String(current.session||''));
 }else if(cmd==='solo'||cmd==='start'){
   if(current&&!current.running&&!b.disabled&&!b.hidden){
     if(cmd==='start'&&!qiSeen&&current.order===3&&current.app==='qiyi'&&current.brand!=='qiyi')qiWarning(true);
     else send(cmd);
   }
 }else if(cmd==='reset'){
   if(current&&current.running&&current.ready&&!current.approval&&!current.writing&&
      !current.recovering&&!b.disabled&&!$('syncRow').hidden)send(cmd);
 }else if(current&&current.order===2&&['refresh','restartWcu','retry','tempName'].includes(cmd)){
   return;
 }else if(cmd==='approve'||cmd==='reject'){
   if(!current||!current.approval||b.disabled)return;
   sentTicket=current.ticket;
   approveButton.disabled=rejectButton.disabled=true;
   send(cmd,Number.isSafeInteger(sentTicket)?String(sentTicket):'');
 }else if(['viewDrop','copyDrop','clearDrop'].includes(cmd)){
  if(current&&current.hasDrop&&!b.disabled)send(cmd);
 }else if(cmd==='forgetGan'){
   if(current&&current.order===3&&current.forgetTicket&&current.app==='gan'&&!b.hidden&&!b.disabled)
     send(cmd,String(current.forgetTicket));
 }else if(cmd==='buddyRetry'){
   if(current&&current.order===3&&current.buddyRole&&current.buddyText&&!current.buddyWaiting&&!b.hidden&&!b.disabled)send(cmd);
 }else if(cmd==='assistGan'||cmd==='buddySetup'){
   if(current&&current.order===3&&!current.running&&!b.hidden&&!b.disabled)send(cmd);
 }else if(cmd==='ganAddress'){
   if(current&&current.order===3&&current.ganTicket&&current.stage==='ADVERTISING'&&!b.hidden&&!b.disabled)
      send(cmd,String(current.ganTicket));
 }else if(cmd==='retryDirect'){
   if(current&&current.order===3&&current.directTicket&&current.app==='gan'&&
      ['ADVERTISING','SUBSCRIBED'].includes(current.stage)&&!b.hidden&&!b.disabled)
      send(cmd,String(current.directTicket));
 }else if(cmd==='retryDirectModel'){
   if(current&&current.order===3&&current.directModelTicket&&current.app==='gan'&&current.scAuto&&
      ['ADVERTISING','SUBSCRIBED'].includes(current.stage)&&!b.hidden&&!b.disabled)
      send(cmd,String(current.directModelTicket));
 }else if(cmd==='keepName'){
   if(current&&current.order===3&&current.stage==='NAME'&&current.running&&!b.hidden&&!b.disabled)
      send(cmd,String(current.session));
 }else if(cmd==='rescueGan'){
   if(current&&current.order===3&&current.rescueTicket&&current.app==='gan'&&current.stage==='SUBSCRIBED'&&!b.hidden&&!b.disabled)
      send(cmd,String(current.rescueTicket));
 }else if(cmd==='syncGan'){
   if(current&&current.order===3&&['qiyi','moyu'].includes(current.brand)&&current.app==='gan'&&current.stage==='SUBSCRIBED'&&!b.disabled&&!b.hidden)send(cmd,String(current.session));
 }else if(cmd==='restartWcu'){
   if(!current||!current.wcuTicket||current.stage!=='SUBSCRIBED'||b.disabled||b.hidden)return;
   send(cmd,current.wcuTicket);
 }else if(['stepsBegin','stepsYes','stepsNo','stepsStop'].includes(cmd)){
   if(!current||!current.fourKey||!current.running||current.solo||current.stage!=='SUBSCRIBED'||b.disabled||b.hidden||!b.getClientRects().length)return;
   b.disabled=true;send(cmd,String(current.fourKey));
 }else if(cmd==='packets'||cmd==='markAttempt'){
   if(current&&!b.disabled&&!b.hidden&&b.getClientRects().length)send(cmd);
 }else if(['mini'].includes(cmd)){
   if(current&&current.running&&current.ready&&!b.hidden&&!b.disabled)send(cmd,String(current.session));
 }else if(cmd==='tempName'){
   if(!current||!current.running||!['ADVERTISING','NAME'].includes(current.stage)||b.disabled||b.hidden)return;
   send(cmd,String(current.session));
 }else if(cmd==='replace'){
   if(!current||!current.running||current.approval||current.writing||b.disabled)return;
   connectAfter=performance.now()+450;
   b.disabled=true;send(cmd,String(current.session));
 }else send(cmd);
});
// Reuse all 24/54 cells while the order stays the same, even during bursts.
const colors={U:'#fff',R:'#ef4557',F:'#1bc88b',D:'#ffdf40',L:'#ff9435',B:'#3d83ff'};
let squares=[],lastFaces='';
function drawNet(f,order){
const key=order+'-'+f;
if(lastNet===key)return;
lastNet=key;
const cells=order*order;
if(!f||f.length!==6*cells||!/^[URFDLB]+$/.test(f)){
$('net').textContent='';squares=[];lastFaces='';return;
}
if(squares.length!==f.length){
$('net').textContent='';squares=[];lastFaces='';
[[2,1],[3,2],[2,2],[2,3],[1,2],[4,2]].forEach(([col,row])=>{
const face=document.createElement('div');face.className='face';face.style.gridColumn=col;face.style.gridRow=row;
for(let i=0;i<cells;i++){const sq=document.createElement('i');squares.push(sq);face.appendChild(sq)}
$('net').appendChild(face);
});
}
for(let i=0;i<f.length;i++)if(lastFaces[i]!==f[i])squares[i].style.backgroundColor=colors[f[i]];
lastFaces=f;
}
function choices(list,v){
 // Scan order stays stable while the signal refreshes. The native side also
 // rechecks each opaque token so a delayed tap cannot connect another cube.
 const key=JSON.stringify([v.session,v.brand,v.order,v.app,v.solo,list.map(d=>
   [d.id,d.known,d.name,d.tail,d.available,d.brand,d.order,d.target])]);
 const wrap=$('devices');
 if(key!==lastDevices){
  lastDevices=key;wrap.textContent='';
  for(let d of list){
   const compatible=d.brand===v.brand&&d.order===v.order;
   const b=document.createElement('button');b.className='device'+(compatible?'':' other');
   const top=document.createElement('span');top.className='row';
   const label=document.createElement('span');label.className='label';label.textContent=d.name;
   top.appendChild(label);
   if(d.known){
    const known=document.createElement('span');known.className='known';known.textContent='上次同步';
    top.appendChild(known);
   }
   b.appendChild(top);
   const meta=document.createElement('span');meta.className='meta';
   b.appendChild(meta);
   const act=document.createElement('span');act.className='act';
   const target=d.order===2?(d.brand==='gan'?'moyu':'gan'):d.target;
   const to=target===d.brand?'本机验转':defs[target][1];
   act.textContent=!d.available?'暂不可连接，请唤醒或断开其他设备':compatible?'连接这只魔方 ›':
    '切换组合 · '+defs[d.brand][0]+' → '+to+(v.solo&&target!==d.brand?'（单机）':'')+' ›';
   b.appendChild(act);b.disabled=!d.available;
   b.onclick=()=>{
     if(b.disabled || !b.isConnected || !current || current.phase!=='SCAN'||v.session!==current.session)return;
     if(performance.now()<connectAfter)return;
     if(!compatible)connectAfter=performance.now()+450;
     b.disabled=true;send(compatible?'connect':'nearby',d.id);
     if(!compatible&&!v.solo&&d.order===3&&target==='qiyi'&&d.brand!=='qiyi'&&current.app!==target)
       qiWarning(false);
     // Cancelling the native temporary-name prompt leaves the same scan active.
     // Allow a new tap on the same physical cube without restarting the scan.
     if(compatible&&d.order===2)setTimeout(()=>{
       if(b.isConnected&&current.phase==='SCAN'&&current.session===v.session)b.disabled=false;
     },650);
   };
   wrap.appendChild(b);
  }
 }
 list.forEach((d,i)=>{
  const model=(d.name==='GAN'?'GAN（按三阶试连）':defs[d.brand][0]+(d.order===2?'二阶':'三阶'));
  const signal=d.rssi===127?'信号未知':d.rssi+' dBm';
  const text=model+' · 尾号 '+d.tail+' · '+signal;
  const e=wrap.children[i].children[1];if(e.textContent!==text)e.textContent=text;
 });
}
function syncPanel(v){
 const available=v.running&&v.ready&&!v.recovering;
 const prompt=available&&v.approval;
 const fresh=prompt&&($('approve').hidden||promptTicket!==v.ticket);
 if(!prompt||fresh){
   sentTicket=null;
   promptTicket=prompt?v.ticket:null;
   clearTimeout(armTimer);armTimer=null;
   approveButton.disabled=true;
 }
 const inFlight=sentTicket!==null&&sentTicket===v.ticket;
 show('syncRow',available&&!prompt&&!v.writing);
 $('sync').disabled=!available||v.canReset===false||prompt||v.writing;
 txt('syncHint','先把实物六面复原，停手两秒。');
 show('approve',prompt);
 if(prompt){
   txt('syncTitle',v.fromPhone?'确认复原同步？':defs[v.app][1]+' 请求复原同步');
   txt('prompt','请核对实物六面均已复原。确认后会写回魔方芯片并回读状态。请保持魔方静止。15 秒内未确认将取消。');
   approveButton.textContent='已复原，写回实物';
   // A second tap on the original button must not count as consent after a layout shift.
   if(fresh){
     armTimer=setTimeout(()=>{
       armTimer=null;
       if(current&&current.approval&&current.ticket===v.ticket)syncPanel(current);
     },450);
   }
   approveButton.disabled=armTimer!==null||inFlight||!Number.isSafeInteger(v.ticket)||v.ticket<=0||v.writing;
   rejectButton.disabled=inFlight;
   if(fresh)$('approve').scrollIntoView({block:'center'});
 }
 const refresh=document.querySelector('[data-cmd=refresh]');
 refresh.hidden=v.order===2;
 refresh.disabled=v.order===2||prompt||v.writing||!!v.recovering;
 show('reset',v.running&&!prompt&&!!v.reset);txt('reset',v.reset||'');
 $('reset').classList.toggle('verified',v.reset==='实体回读已确认复原。');
}
$('ble').onclick=()=>send(!current||current.cap==='PERMISSION'||current.permissionHint?'permissions':'settings');
function speedControls(v,fast,two){
const sc=!two&&['qiyi','moyu'].includes(v.brand)&&v.app==='gan';
const selectable=!two&&!v.running&&v.brand!==v.app&&!(sc&&v.scFour);
const scOpen=sc&&!v.running;
show('scMode',scOpen);
const carryOpen=scOpen&&!!v.carryRoute;
show('carryOptions',carryOpen);
$('carryBoard').disabled=$('carryCompat').disabled=!carryOpen;
$('carryBoard').setAttribute('aria-pressed',String(!!v.carryBoard));
$('carryCompat').setAttribute('aria-pressed',String(!v.carryBoard));
txt('carryHint',v.carryBoard?'按开发板顺序发送，不自动补图。无需开发板。':'沿用上版，停手 2.5 秒后按需补图。');
show('qiChoice',!two&&!v.running&&v.app==='qiyi'&&v.brand!=='qiyi');
$('scAuto').disabled=$('scDefault').disabled=$('scI3').disabled=$('scCompat').disabled=!scOpen;
$('scAuto').setAttribute('aria-pressed',String(!!v.scAuto));
$('scDefault').setAttribute('aria-pressed',String(sc&&!v.scAuto&&!v.scI3&&!v.scFour));
$('scI3').setAttribute('aria-pressed',String(!!v.scI3));
$('scCompat').setAttribute('aria-pressed',String(!!v.scFour));
 txt('scHint',v.scAuto?'默认使用 GAN356iCarry。已验证过 i4 直连时沿用 i4。只同步拧面，不同步整颗魔方朝向。':v.scI3?'请选择 GANi30rb。':v.scFour?'请按名称和尾号选择 GANi4。':'请在魔方星球选择 GAN356iCarry。');
show('speedChoice',selectable);
$('speedFast').disabled=$('speedNormal').disabled=!selectable;
$('speedNormal').setAttribute('aria-pressed',String(!fast));
$('speedFast').setAttribute('aria-pressed',String(fast));
const advice='若目标 App 漏步，请停止转译并切回标准。';
const qi=!two&&v.app==='qiyi'&&v.brand!==v.app;
const timing=qi&&selectable;
show('qyTiming',timing);
if(!timing)$('qyTiming').open=false;
$('qyHistorySwitch').disabled=!timing;
$('qyHistorySwitch').setAttribute('aria-checked',String(!!v.qyHistory));
txt('qyPolicy',v.qyHistory?'附带历史':'仅当前步');
txt('qyHistoryState',v.qyHistory?'开启':'关闭');
txt('qyHistoryHint',v.qyHistory?'与 beta.18 一样，每步附带最多 11 步历史。若提示复原步骤不完整，请关闭后重试。':
 '默认每次只发当前一步。若练习时仍漏步，可打开此项对照。切换后会记住选择。');
txt('speedHint',qi?'转到奇艺时，两种模式都逐步发送。极速会降低中转端的画面刷新频率，减轻手机负担。':v.carryRoute&&v.carryBoard?
  '每 90° 发一步，两种模式都等待安卓回调后继续。极速会减少中转界面的刷新。':v.app==='gan'?
  '魔方星球每 90° 发一步，极速模式缩短连续步间隔。':fast?
  'WCU 排队时合发连续步，每包最多 3 步。'+advice:
'标准逐步发送。快速连拧或对战可试极速。手机会记住选择。');
txt('speedStatus',fast?'极速':'标准');
$('speedStatus').classList.toggle('fast',fast);
show('speedAdvice',qi||(fast&&v.app!=='gan'));
txt('speedAdvice',qi?'手机回调只表示蓝牙发送结果。请在奇艺核对每一步和计时记录。':advice);
}
function meter(v,active,subscribed){
if(v.ready){
txt('tps',v.tps||0);
txt('peakTps',v.peakTps||0);
}
show('performancePanel',active);
show('subMetrics',active&&subscribed);
show('waitSubscription',active&&!subscribed);
if(!active||!subscribed)return;
txt('queued',(v.queued||0)+' 步');txt('peakQueue',(v.peakQueue||0)+' 步');
for(const key of ['waitMean','waitPeak','ackMean','ackPeak']){
txt(key,Number.isFinite(v[key])&&v[key]>=0?v[key]+' ms':'—');
}
show('packedNote',v.app==='moyu');show('qyNote',v.app!=='moyu');
if(v.app==='gan')txt('qyNote','，每 90° 单独发送');
if(v.app==='qiyi')txt('qyNote','，每 90° 单独发送 · '+(v.qyHistory?'附带历史':'仅当前步'));
txt('submitted',v.submitted||0);txt('packed',v.packed||0);
}
function twoPanel(v,first,third,alone){
 const two=v.order===2;
 const active=two&&v.running&&first;
 show('twoPanel',two&&(!alone||active));
 show('twoCredits',two);
 const logs=two&&(v.running||!!v.g2mLog);
 show('twoLogs',logs);
 if(!logs)$('twoLogs').open=false;
 $('clearG2m').disabled=!two||!v.g2mLog;
 if(!two)return;
 const log=$('logText'),content=v.g2mLog||'暂无记录';
 if(log.textContent!==content){
   const tail=$('twoLogs').open&&log.scrollTop+log.clientHeight>=log.scrollHeight-20;
   txt('logText',content);
   if(tail)log.scrollTop=log.scrollHeight;
 }
}
$('twoLogs').addEventListener('toggle',()=>{
 if($('twoLogs').open)$('logText').scrollTop=$('logText').scrollHeight;
});
let lastRoute='';
window.update=function(v){
 const two=v.order===2;
 v.order=two?2:3;
 if(two)v.app=v.brand==='gan'?'moyu':'gan';
 const landing=!!current&&current.running&&!v.running;
 current=v;
 let c=v.brand,a=v.app,r=v.running,alone=r&&v.solo,direct=c===a&&!alone;
let first=v.ready||two&&v.phase==='READY', second=['ADV','ADVERTISING','CONNECTED','SUBSCRIBED'].includes(v.stage),third=v.stage==='SUBSCRIBED';
twoPanel(v,first,third,alone);
const fast=!two&&!!v.fast&&!alone&&!direct;
meter(v,!two&&r&&first&&!alone&&!direct,third);
// Keep route controls and the hero unchanged while only counters or the net change.
const scInvalid=!two&&third&&a==='gan'&&!v.exchange&&!v.ganCommands&&!v.ganControls&&!!(v.ganInvalid||v.ganBadLength);
const qiSmall=!two&&third&&a==='qiyi'&&v.outputMtu>0&&v.outputMtu<99;
const busy=!two&&third&&!direct&&!alone&&(v.queued||0)>=4;
const invalid=scInvalid||(!two&&third&&!!v.ganInvalid&&
  ((a==='qiyi'&&!v.qyHello&&!v.qyQueries&&!v.qyAcks&&!v.qyOther)||(a==='moyu'&&!v.myCommands)));
const route=[c,a,v.order,v.profile,r,alone,first,second,third,invalid,qiSmall,busy,fast,!!v.qyHistory,!!v.scFour,!!v.scI3,!!v.scAuto,!!v.carryRoute,!!v.carryBoard].join('|');
if(route!==lastRoute){
lastRoute=route;
speedControls(v,fast,two);
savedOptions(v);
 panel.classList.toggle('two',two);
 panel.classList.toggle('idle',!r);
 if(lastOrder!==v.order)placeBroadcast(two);
 for(let n of [2,3]){
   $('order'+n).setAttribute('aria-pressed',String(v.order===n));$('order'+n).disabled=r;
 }
 show('appTitle',!two);show('apps',!two);show('stepOne',!two);
 show('twoTarget',two);show('unverified',two&&c==='moyu');
 show('helpThree',!two);show('helpTwo',two);
 txt('twoApp',defs[a][1]);
 txt('twoContribution',c==='moyu'?'魔域 → GAN 反向适配 · z的三次方 · 待实测':'CubeBridge 集成 · z的三次方');
 txt('mode',two?'二阶 · '+(alone?'单机跟转':'G2M Bridge V1.1'):'三阶 · '+(alone?'单机跟转':direct?'同品牌直连':(r?'手机转译中':'手机转译')+(a==='moyu'?' · '+v.profile:'')));
 txt('left',defs[c][0]);txt('right',alone?'本机跟转':defs[a][1]);
 document.querySelector('.hero').classList.toggle('long',!alone&&a==='qiyi');hero(c,a,alone,v.order);
 show('steps',!direct&&!alone);
 document.querySelectorAll('#steps span').forEach((el,i)=>el.className=[first,second,third][i]?'on':(r&&i===(second?2:first?1:0)?'busy':''));
 show('idle',!r);show('running',r);show('launch',!r);show('stop',r);show('variant',!two&&a==='moyu'&&!direct);
 txt('back',two?'返回选择魔方':'返回选择品牌和 App');
 txt('hint',r?'换魔方会结束当前连接，开始搜索前请先保存摘要。':two?'连接时会询问是否临时改名，停止后尝试恢复。':direct?'手机无需参与同品牌直连。':'单机跟转会在本机核对目标协议，不对外广播。');
 txt('rateNote',!two?'按手机收步统计，含补步，不作为官方 TPS。':alone?'步速按手机收到的转动统计。':'收步从连接实物起算，转发按蓝牙回执统计。订阅前的转动已包含在起始图案中，请在目标 App 核对。');
 const lastStep=document.querySelector('#steps span:last-child');
 lastStep.textContent=two?'目标 App':invalid?'核对指令':qiSmall?'协商中':busy?'有积压':'App 订阅';
 if(invalid||qiSmall||busy)lastStep.className='busy';
 $('stage').classList.toggle('pending',invalid||!!qiSmall||busy);
 for(let id of Object.keys(defs))for(let k of ['brands','apps']){
    let b=$(k+id);b.hidden=two&&(id==='qiyi'||k==='apps');b.disabled=r||b.hidden;
    if(k==='brands'){
      const model=b.querySelector('.model');model.hidden=!two;
      model.textContent=two?(id==='moyu'?'威魄 V5 AI':'251 UI'):'';
    }
    b.setAttribute('aria-pressed',String(id===(k==='brands'?c:a)));
    if(lastOrder!==v.order)b.firstChild.innerHTML=k==='brands'?tile(id,v.order):phone(id,v.order);
 }
 lastOrder=v.order;
 for(let p of ['A','B'])$(p.toLowerCase()).setAttribute('aria-pressed',String(p===v.profile));
 show('start',!direct);$('start').disabled=r||direct;
 txt('solo','单机跟转');
 txt('start','双机转译');
 show('routeGuide',!r&&!direct);
 txt('routeGuide','这台安卓设备连实物。另一台打开原版 '+defs[a][1]+'。');

}
 let caps={ON:'蓝牙已开启',NONE:'无蓝牙',OFF:'蓝牙已关闭',PERMISSION:'检查权限',SCAN_ONLY:'仅可接收'};
txt('bt',caps[v.cap]||'检测中');if($('ble').dataset.on!==v.cap)$('ble').dataset.on=v.cap;
 txt('how',two?(r&&v.phase==='RECONNECT'?'正在重连魔方，请短暂停手。':alone?'只在本机查看，不向其他设备广播。':!r?(c==='gan'?'请先将 GAN 251 UI 六面复原。':'选择魔方后自动匹配目标 App。'):
  third?'已连接，转动实物检查是否同步。':second?'在另一台设备的 App 里选择下方广播名称。':first?'实体已连接，请查看下方广播状态。':'请唤醒魔方，按名称和尾号选择。'):
  alone?'本机核对转动，不向其他设备广播。':direct?'同品牌可直接在官方 App 连接实物。':!r?(a==='qiyi'?'只同步面转动，不转发陀螺仪。':'本机连魔方，另一台打开目标 App。'):
  third?'目标 App 已订阅，转动实物检查是否同步。':second?'在另一台设备的 App 里选择下方名称。':first?'实体已同步，请查看下方广播状态。':'请唤醒实体魔方，并断开其他连接。');
 const phases={SCAN:'选择附近的魔方',READY:'二阶跟转已就绪',ERROR:'连接未完成',CONNECT:'正在连接实体',SYNC:'读取实体状态',RUN:two?'二阶跟转已就绪':'已同步实体魔方',RECONNECT:'等待实体重连'};
 const stages={OFF:'等待实体同步',NAME:v.naming?'正在确认蓝牙名':'选择广播名称',STARTING:'正在开启广播',ADV:'广播已开启',ADVERTISING:'广播已开启',CONNECTED:'目标 App 正在连接',SUBSCRIBED:'目标 App 已订阅',ERROR:'广播未就绪'};
 txt('phase',!two&&v.recovering?'正在重读三阶图案':phases[v.phase]||'手机蓝牙');txt('battery',v.battery>=0?'电量 '+v.battery+'%':'');
 txt('detail',first?'':v.detail||'请将魔方放在手机旁，转动几下唤醒。');show('detail',!first);
 const scanning=r&&v.phase==='SCAN',list=scanning?v.devices||[]:[];
 show('solveFirst',scanning&&two&&c==='gan');
 if(scanning||$('devices').childElementCount)choices(list,v);
show('scanBar',scanning);show('back',scanning);show('state',r&&first);
const inSession=r&&first&&!v.approval&&!v.writing&&!v.recovering;
 const offerMini=inSession&&v.canMini===true;
 const canTest=inSession&&!alone&&v.stage==='SUBSCRIBED'&&!!v.fourKey;
 const phaseFour=canTest?v.fourPhase:'idle',inTest=['move','sent','ask'].includes(phaseFour);
 show('oneTools',offerMini||canTest||inSession&&alone);
 show('mini',offerMini);$('mini').disabled=!offerMini;
 show('stepsBegin',canTest&&!inTest);$('stepsBegin').disabled=!canTest||inTest;
 txt('stepsBegin',phaseFour==='idle'?'在练习页核对四步':'重新核对四步');
 show('fourTest',canTest&&phaseFour!=='idle');
 show('oneGuide',!canTest||phaseFour==='idle');
 txt('oneGuide',canTest?'在原版练习页核对起始图案后，按提示慢拧。':
   alone?'小窗只显示实物。要连原版 App，请用双机转译。':'小窗看实物，另一台在原版 App 里选择当前广播名。');
 show('stepsStop',inTest);$('stepsStop').disabled=!inTest;
 show('askSteps',phaseFour==='ask');
 for(const id of ['stepsYes','stepsNo'])$(id).disabled=phaseFour!=='ask';
 if(canTest){
   $('fourTest').dataset.phase=phaseFour;
   txt('fourTitle',phaseFour==='match'?'已人工核对 · 4 / 4':phaseFour==='miss'?'原版画面不一致':phaseFour==='retry'?'请重新核对':'练习页核对 · '+v.fourCount+' / 4');
   txt('fourHint',v.fourHint);
   show('fourStrip',inTest);
   [...$('fourStrip').children].forEach((el,i)=>{
     el.className=i<v.fourCount?'ok':i===v.fourCount?(phaseFour==='sent'?'hold':'now'):'';
   });
 }
 txt('found','附近魔方 · '+list.length+' 只');
 const selected=r&&!scanning&&v.selected;
 $('search').classList.toggle('linked',!!(selected&&first&&!v.recovering&&['READY','RUN'].includes(v.phase)));
 show('chosen',!!selected);txt('chosen',selected?selected.name+' · 尾号 '+selected.tail:'');
 show('replace',r&&!scanning);
 $('replace').disabled=$('rescan').disabled=!!v.approval||!!v.writing;
 if(landing)window.scrollTo(0,0);
 if(scanning&&lastSearch!==v.session){
   lastSearch=v.session;$('search').scrollIntoView({block:'start'});
 }
 show('loop',!two&&first&&alone&&v.checked>=0);
 if(!two&&first&&alone&&v.checked>=0)txt('loop',v.fault?'本机回放发现差异，请停止测试并保存摘要。':defs[a][1]+' 协议 · 本机核对 '+v.checked+' / '+v.turns+' 步。未连接目标 App。');
 if(first){
   drawNet(v.faces,v.order);
   const hasNet=squares.length===6*v.order*v.order;
   show('net',hasNet);show('solved',hasNet);
   $('net').parentNode.classList.toggle('no-net',!hasNet);
   show('moves',!two||!!(v.moves&&v.moves.length));
   txt('moves',v.moves&&v.moves.length?v.moves.join('  '):'等待转动');
   txt('turns',v.turns||0);
   txt('sent',alone?'本机计数':two?'已转发 '+(v.linkMoves||0)+' 步':'通知 '+v.tx+' 次');
   txt('solved',v.solved?'记录为已复原':'记录为未复原');
 }
 show('out',r&&!alone&&(first||two&&v.stage!=='OFF'));
 if(!two){
   txt('stage',stages[v.stage]||v.stage);
   txt('outInfo',v.outDetail||'');
 }
 const sc=!two&&['qiyi','moyu'].includes(c)&&a==='gan'&&r&&first&&!alone;
 // Preserve urgent status and actions even if the detailed graphs are hidden.
 const delayed=!two&&third&&!direct&&!alone&&(v.queued||0)>0;
 show('queueAlert',delayed&&(busy||!$('queueAlert').hidden));
 if(delayed&&!$('queueAlert').hidden)txt('queueAlert','待提交 '+v.queued+' 步，请稍候。');
 $('out').classList.toggle('normalLink',!!(!two&&third&&!v.recovering&&!invalid&&!busy&&!qiSmall&&!v.wcuBusy));
 const awaiting=!!(sc&&v.stage==='NAME');
 const normalGan=!!(sc&&third&&v.ganStateAsked&&v.exchange&&v.ganStateSent&&v.ganStateReplies!==0&&!v.recovering&&!scInvalid);
 $('out').classList.toggle('awaitName',awaiting);
 $('out').classList.toggle('ganReady',normalGan);
 const stored=!!(sc&&v.ganVerified&&v.ganSaved);
 show('boundNote',!!(sc&&(v.ganBound||v.ganReuse)&&third&&!scInvalid&&!v.recovering));
 txt('boundNote',stored?(v.ganReuse?'已沿用上次核对，收到查询。':'已记住本次广播，下次可先直连。'):
  v.ganReuse?'已载入上次核对，等待本次查询和初始图案回执。':
  v.ganRemember?'已更新，收到查询和初始图案回执后记住。':'本次广播已核对，无需重复操作。');
 const qiLoss=(v.qyUncertain||v.qyResyncs||v.qyCleared);
 const warnQi=!two&&third&&a==='qiyi'&&!alone&&!direct&&!!qiLoss;
 show('qyWarning',warnQi);
 if(warnQi)txt('qyWarning','本次订阅重新同步 '+(v.qyResyncs||0)+' 次，取消发送 '+(v.qyCleared||0)+' 步，回调报错 '+(v.qyUncertain||0)+' 次。计时步骤可能不完整，请保存摘要，核对图案后另开一局。');
 const scCanSend=sc&&third&&!scInvalid&&v.ganStateSent&&!v.recovering&&!v.approval&&!v.writing;
 show('scStatus',sc&&['CONNECTED','SUBSCRIBED'].includes(v.stage));
 const screenMiss=sc&&third&&v.fourPhase==='miss';
 const rescue=!!(sc&&(scInvalid||screenMiss)&&v.rescueTicket&&v.namedAdv&&!v.ganBound&&!v.recovering&&!v.approval&&!v.writing);
 const canTry=!!(sc&&v.directTicket&&v.namedAdv&&!v.ganReuse&&!v.ganBound&&!v.directBoth&&
    !v.recovering&&!v.approval&&!v.writing&&!v.naming&&(v.stage==='ADVERTISING'||scInvalid));
 const canSwitchService=!!(sc&&v.scAuto&&v.directBoth&&v.directModelTicket&&v.directModel&&v.namedAdv&&!v.ganReuse&&
    !v.ganBound&&!v.recovering&&!v.approval&&!v.writing&&!v.naming&&(v.stage==='ADVERTISING'||scInvalid));
 show('retryDirectModel',canSwitchService);$('retryDirectModel').disabled=!canSwitchService||!!v.queued;
 if(canSwitchService)txt('retryDirectModel','换到 '+v.directModel+' 直连');
 show('retryDirect',canTry);$('retryDirect').disabled=!canTry||!!v.queued;
 txt('retryDirect',third||panel.dataset.panel==='simple'?'换方式直连':'搜不到？换方式直连');
 show('rescueGan',rescue);$('rescueGan').disabled=!rescue||!!v.queued;
 show('syncGan',!!scCanSend);
 $('syncGan').disabled=!scCanSend||!!v.queued;
 if(sc){
    const name=v.scFour?'GANi4':v.scI3?'GANi30rb':'GAN356iCarry';
    const sw=v.scFour?'「iCarry」':v.scI3?'「i4」':'「i3」';
    const tip=screenMiss?'手机发送有回执，使用者反馈未跟转。请核对本次广播和设备型号。':!third?'已建立蓝牙连接，尚未订阅转动。请在魔方星球刷新并重新连接。':
      !v.ganStateSent?'正在发送初始图案，请稍候。':
      !v.ganCommands&&!v.ganControls&&(v.ganInvalid||v.ganBadLength)?(v.ganBound?
        '已核对广播，指令未识别。请保存摘要和魔方星球版本，暂时无需再次核对。':
        canTry?'请先停手，点「换方式直连」，再到魔方星球刷新列表并重连。此步只需中转手机安装 CubeBridge。':
        canSwitchService?'已尝试两种广播方式。退出练习，换一个 GAN 型号，再用新名称连接。此步无需另一台设备安装 CubeBridge。':
        rescue?(v.ganReuse?'本次地址可能已变化。':'指令未识别。')+'请停手，点「重开并核对广播」，保留实体连接。'+
          (v.buddyRole===1?'在常用协助设备打开三阶首页。':'需另一台安装同版 CubeBridge 的安卓设备协助。'):
        '指令未识别。保存摘要后，在魔方星球里断开，保持中转端广播，点「核对本次广播」。用内置回传时，另一台安卓设备也要装同版 CubeBridge。'):
      v.ganStateAsked&&v.linkMoves>0?'已收到图案查询。请核对练习页是否逐步跟转，停手三秒后仍有差异可补发图案。':
      !(v.linkMoves>0)?'初始图案已有系统回执。请进入练习页慢拧 R、U、U′、R′。':
      '停手三秒后画面仍不动，可补发当前图案。仍无反应请保存摘要，停止后试'+sw+'方案。';
    txt('scStatus',name+' · '+tip);
 }
 const wcu=!two&&a==='moyu'&&!direct&&!alone;
 show('restartWcu',wcu&&r&&first&&third&&!!v.wcuTicket&&!v.recovering&&!v.writing&&!v.approval);
 if(two){
   txt('stage',third?defs[a][1]+' 已订阅':v.stage==='CONNECTED'?'目标 App 正在连接':stages[v.stage]||v.stage);
   txt('outInfo',v.outDetail||(!first?'实体尚未就绪，请稍候。':third?'':second?'在另一台设备上打开 '+defs[a][1]+'，按下方名称连接。':'请保持本页打开。'));
 }else if(v.recovering){
    txt('how','请短暂停手，正在原连接上重新读取状态。');
    txt('solved','等待核对');txt('moves','图案暂未更新');txt('outInfo','等待实体状态，暂缓转译。');
 }else if(wcu&&third){
    txt('stage',v.wcuBusy?'WCU 通知等待中':invalid?'WCU 已订阅 · 指令未识别':'WCU 已订阅');
    if(invalid)txt('how','请保存摘要，断开 WCU 后核对名称和方案。');
    txt('outInfo','本次订阅已发 '+(v.linkMoves||0)+' 条转动通知，收到 '+(v.myCommands||0)+' 条有效指令。'+
       (v.exchange?'已识别请求，初始图案有系统回执。':'')+(v.wcuBusy?'请短暂停手，等待蓝牙发送。':'若 WCU 已掉线，先保存连接摘要。'));
 }else if(wcu&&v.wcuDown&&v.stage==='ADVERTISING'){
    txt('how','实体仍连接，请在 WCU 设备列表刷新并重连。');
    txt('outInfo','WCU 连接已断开，手机广播已恢复。若仍找不到设备，退出 WCU 设备列表再进入，或点下方「重新开启广播」。');
 }else if(wcu&&v.wcuDown&&v.stage==='CONNECTED'){
    txt('how','WCU 尚未恢复订阅，请稍候。');
 }else if(third&&a==='qiyi'&&!alone&&!direct){
    const qiTip=qiSmall?'正在等待较大的蓝牙数据包。若重复断开，请保存摘要。':
      invalid?'请在奇艺 App 断开后按名称重连。仍不跟转请保存摘要。':
      busy?'蓝牙发送落后，请停手，等「待提交」归零，再核对两端图案。':
      warnQi?'本次订阅有同步异常，请核对图案并保存摘要。':
      v.qyHello||v.qyQueries||v.qyAcks?'已收到奇艺指令，请转动实物核对画面。':'已订阅，请到奇艺练习页核对跟转。';
    txt('stage',qiSmall?'奇艺 · 等待协商':invalid?'奇艺已订阅 · 指令未识别':busy?'奇艺 · 还有 '+v.queued+' 步待发':'奇艺已订阅');
    txt('how',qiTip);
    txt('outInfo','本次订阅入队 '+(v.qyEnqueued||0)+' 步，手机回调成功 '+(v.linkMoves||0)+' 步。收到 '+(v.qyHello||0)+' 次初始化、'+(v.qyQueries||0)+' 次图案查询、'+(v.qyAcks||0)+' 次确认。'+
      (v.ganInvalid?'未识别指令 '+v.ganInvalid+' 条。':'')+(v.outputMtu?'蓝牙 MTU '+v.outputMtu+'。':''));
 }else if(third&&a==='gan'&&!alone&&!direct){
    const commands=v.ganCommands||0;
    if(sc){
      txt('stage',scInvalid?'蓝牙已订阅 · 指令未识别':v.exchange?'魔方星球已订阅 · 已识别请求':v.ganStateSent?'魔方星球已订阅':'已订阅 · 发送初始图案中');
      txt('how',screenMiss?(rescue?'请保存摘要，停手后核对本次广播。':'四步未跟转，请保存摘要并核对型号。'):scInvalid?(v.ganBound?'指令仍未识别，请保存摘要。':canTry?'指令未识别，停手后可换方式直连。':canSwitchService?'指令未识别，可换一个 GAN 型号再试。':rescue?'停手后点「重开并核对广播」。':'指令未识别，请断开魔方星球后核对本次广播。'):!v.ganStateSent?'请稍候，正在同步初始图案。':
        v.directVerified?'已收到图案查询，转动有回执。请看练习页是否跟转。':
        !v.ganStateAsked?'等待图案查询。先在练习页慢拧四步。':'在魔方星球的练习页核对每一步。');
    }
    txt('outInfo','本次订阅已发 '+(v.linkMoves||0)+' 条转动通知，收到 '+commands+' 条有效指令。'+
      (v.ganInvalid?'未识别指令 '+v.ganInvalid+' 条。':'')+
      (v.ganControls?'控制帧 '+v.ganControls+' 条。':'')+
      (v.exchange?'已识别请求，初始图案有系统回执。':v.ganStateSent&&!commands&&!v.ganControls?'初始图案有系统回执，尚未识别到请求。':'')+
      (sc?('图案查询'+(v.ganStateAsked?'已收到。':'尚未收到。')):'请在魔方星球的练习页核对图案。'));
 }
 if(busy&&a!=='qiyi'&&!invalid&&!v.recovering&&!v.writing&&!v.approval){
    txt('stage',(a==='gan'?'魔方星球':'WCU')+' · 还有 '+v.queued+' 步待发');
    txt('how','转动发送落后，请先停手，等「待提交」归零后核对图案。');
 }
 const mayChange=!two&&!alone&&!direct&&r&&first&&(v.stage==='ADVERTISING'||awaiting)&&!v.recovering&&!v.writing&&!v.approval&&!v.naming;
 show('retry',!two&&(!awaiting||!!v.nameStatus)&&!third&&!v.recovering&&!v.writing&&!v.approval&&!v.naming&&v.stage!=='STARTING');
 syncPanel(v);
 show('outInfo',!two||$('outInfo').textContent!=='');
 const supplied=two?v.alias:v.alias||v.suggestion;
 const showName=!direct&&!alone&&!!supplied&&(two?r&&first:(!r||first)&&!third);
 show('aliasCard',showName);
 show('assistGan',!two&&!r);show('assistHelp',!two&&!r);
 const home3=!two&&!r, relayCheck=sc&&showName&&mayChange&&v.namedAdv;
 const buddyOn=!!((home3&&v.buddyRole===2||relayCheck&&v.buddyRole===1)&&v.buddyText);
 const canForget=!!(v.forgetTicket&&a==='gan'&&(home3||relayCheck&&v.ganReuse));
 const tools=$('observerBox');
 const helping=home3&&v.buddyRole===2;
 const anchor=helping?$('order'):$('assistHelp');
 if(home3&&tools.previousElementSibling!==anchor)anchor.after(tools);
 else if(!home3&&tools.parentNode!==$('aliasCard'))$('aliasCard').appendChild(tools);
 tools.classList.toggle('helping',helping);
 if(helping)txt('how','本机协助，无需搜索魔方。请保持亮屏。');
 else if(!r&&!direct&&!two)txt('how',a==='qiyi'?'只同步面转动，不转发陀螺仪。':'两台已有设备 · 无需开发板');
 else if(awaiting&&!v.recovering)txt('how',v.naming?'正在确认名称，请稍等。':'先选蓝牙名，再打开魔方星球搜索。');
 else if(sc&&mayChange&&v.namedAdv&&!v.ganReuse&&!v.ganBound&&!buddyOn){
    txt('how','在安卓或 iPad 的魔方星球选择 '+supplied+'。');
    txt('stage','广播已开启 · '+(v.serviceFirst?'服务优先':'名称优先'));
    txt('outInfo',v.directBoth?'已尝试两种广播方式，请重新搜索。':'请在魔方星球刷新设备列表。');
 }
 else if(sc&&v.ganReuse&&mayChange)txt('how','已载入上次核对，可直接连接魔方星球。');
 show('observerBox',home3||buddyOn||canForget);
 show('buddySetup',home3);
 txt('buddySetup',v.buddyRole===2?'常用协助 · 协助端':v.buddyRole===1?'常用协助 · 中转端':'设置常用协助设备');
 show('buddyStatus',buddyOn);
 txt('buddyText',buddyOn?v.buddyText:'');
 show('buddyRetry',buddyOn&&!v.buddyWaiting);
 show('forgetGan',canForget);
 txt('forgetGan',home3?'清除此路线的广播记忆':'清除并重新核对');
 const canCheck=!!(sc&&showName&&mayChange&&v.namedAdv&&v.ganTicket&&!v.ganBound);
 show('ganAddress',canCheck);show('ganCheckHelp',canCheck);
 const activeAd=r&&['ADV','ADVERTISING','CONNECTED','SUBSCRIBED'].includes(v.stage);
 const blankAd=activeAd&&!two&&v.stage==='ADVERTISING'&&v.namedAdv===false;
 txt('advLabel',blankAd?'建议名 · 本次广播未带名称':activeAd&&v.namedAdv?'广播已带名称':'建议蓝牙名');
 $('advLabel').classList.toggle('blankAd',blankAd);
 if(blankAd&&mayChange&&!v.wcuDown&&!v.wcuBusy)
   txt('how','广播未带名称，搜不到时点下方临时改名。');
 txt('alias',supplied||'');
 document.querySelector('[data-cmd=copy]').hidden=!showName;
 $('aliasCard').querySelector('[data-cmd=settings]').hidden=two;
 const named=activeAd&&!!v.namedAdv;
 const embeddedName=two&&showName&&!v.restorable;
 txt('nameHint',two?(v.nameStatus||'本次连接的广播名称。'):
  awaiting?(v.naming?'正在等待系统确认…':'建议临时改名。保持原名可能搜不到，停止转译时会尝试恢复原名。'):
  sc&&v.ganReuse&&mayChange?'已载入上次核对。可直接连接魔方星球，在练习页确认跟转。':
  sc&&v.ganBound&&mayChange?'广播已更新。请在协助设备上复查，再回魔方星球刷新列表。'+(v.ganRemember?'成功后会记住。':'仅本次使用。'):
  sc&&v.ganStale&&mayChange&&v.namedAdv&&v.ganTicket?'上次记录已失效，请重新核对本次广播。':
  sc&&mayChange&&v.namedAdv&&v.ganTicket?(canSwitchService?'请先按原名重连。仍不跟转，可换一个 GAN 型号试试。':
    v.directBoth?'请刷新并重新连接。仍不跟转时，可用安卓设备协助。':
    (v.directKnown?'已记住直连偏好。':'')+'先直接连接，练习页试转 R、U、U′、R′。'):
  sc&&mayChange&&v.namedAdv&&!v.ganTicket?'当前广播未提供核对入口。请先直接连接，若不跟转再保存摘要。':
  named?'请在另一台设备的原版 App 里搜索上方名称。':
  !r?'这是连接后可能使用的名称，尚未广播。':
  blankAd&&!v.match?'先在目标 App 搜索。如果看不到魔方，可确认临时改名并重开广播。停止时会尝试恢复。':
   v.match?'名称已匹配，广播未带名称。请尝试重新开启广播。':
   v.naming?'正在等待系统确认…':mayChange&&sc?'魔方星球可能读取系统蓝牙名。若未跟转，可临时改名，再核对广播。':mayChange?'能搜到就无需改名。若搜不到，请点下方按钮在应用内临时改名。':'连接实体后可在这里临时使用目标蓝牙名。');
 const offerName=mayChange&&!!supplied&&!named&&(awaiting||!v.match)&&!v.leased&&!v.restorable;
 show('tempName',offerName);
 txt('tempName',awaiting?'临时改名并广播':'临时改名并重新广播');
 show('keepName',awaiting&&mayChange);
 // Keep the same action nodes, handlers and subscription tickets. On recovery
 // restore their normal location without disturbing an in-progress check.
 const opening=!!(sc&&scInvalid&&v.ganIssue);
 show('ganOpening',opening);
 if(opening){
  txt('ganOpenTitle',v.ganOpenTitle);
  txt('ganOpenCounts',v.ganOpenCounts);
  txt('ganOpenHelp',v.ganOpenHelp);
 }
 const end=opening?$('ganActionsEnd'):$('outActionsEnd'), review=$('rescueGan');
 if(review.nextElementSibling!==end)end.parentNode.insertBefore(review,end);
 review.setAttribute('aria-describedby',opening?'ganOpenHelp':'scStatus');
 const nextTo=third?review:$('ganAddress');
 const modelButton=$('retryDirectModel'),retryButton=$('retryDirect');
 if(modelButton.nextElementSibling!==nextTo)nextTo.parentNode.insertBefore(modelButton,nextTo);
 if(retryButton.nextElementSibling!==modelButton)nextTo.parentNode.insertBefore(retryButton,modelButton);
 const options=$('directOptions'),fold=!third&&canTry&&!v.ganStale&&!buddyOn&&panel.dataset.panel==='simple';
 const foldKey=fold?String(v.directTicket):'open';
 show('directOptions',!third&&(canTry||canSwitchService||canCheck));
 show('directSummary',fold);
 if(options.dataset.fold!==foldKey){
    options.dataset.fold=foldKey;options.open=!fold;
 }
 $('out').classList.toggle('directFirst',fold);
 if(fold){
    show('retry',false);
    $('aliasCard').querySelector('[data-cmd=settings]').hidden=true;
 }
 const withInfo=!two&&r&&first&&!!v.protocol;
 show('identity',withInfo);
 txt('identity',withInfo?'实测协议 · '+v.protocol+(v.hardware?'　设备报告 · '+v.hardware:''):'');
 show('qiNotice',withInfo&&!alone&&a==='qiyi');
 const ganCheck=!!(sc && third && v.ganPort);
 show('ganCheck',ganCheck);
 if(ganCheck){
  txt('ganPort',[v.ganPort,v.carryStyle].filter(Boolean).join(' · '));
  txt('ganTurns',String(v.ganTurns||0));
  txt('ganPictures',String(v.ganPictures||0));
  txt('ganLevels',String(v.ganLevels||0));
  txt('ganPoses',String(v.ganPoses||0));
  txt('ganLast',v.ganLast||'等待面转回执');
  txt('ganTrace',v.ganTrace||'仅统计手机的蓝牙发送回执，请在练习页核对。');
 }
 show('nameMessage',!embeddedName&&(!!v.nameStatus||!!v.restorable));
 txt('nameStatus',v.nameStatus||'请检查系统蓝牙名称。');
 show('restoreName',!!v.restorable);
 const stopped=!!(!r&&v.closeState&&v.note);
 show('stopResult',stopped);
 $('stopResult').dataset.result=stopped?v.closeState:'';
 txt('stopText',stopped?v.note:'');
 $('stopReport').disabled=!stopped||!v.lastTest;
 const notice=[stopped?'':v.note,v.permissionHint].filter(Boolean).join(' ');
 txt('msg',v.phase==='ERROR'&&v.detail&&!r?v.detail:notice||(!r&&v.cap==='SCAN_ONLY'?'当前手机未提供广播，可使用单机跟转。':''));
 const packetState=v.packetMode||'';
 const packetsBar=['armed','active','waiting','ready'].includes(packetState);
 show('packetRow',packetState==='off');
 $('packetStart').disabled=packetState!=='off';
 show('packetBar',packetsBar);
 $('packetBar').dataset.mode=packetState;
 txt('packetText',({armed:'下一轮将记录逐包日志',active:'逐包记录中 · 停止转译后可保存',waiting:'正在收尾 · 等待断开结果',ready:'上次逐包日志仅存内存'})[packetState]||'');
 txt('packetOpen',({armed:'取消记录',active:'查看计数',waiting:'请稍候',ready:'保存逐包日志'})[packetState]||'逐包日志');
 $('packetOpen').disabled=!packetsBar||packetState==='waiting';
 show('packetMark',packetState==='active');
 $('packetMark').disabled=packetState!=='active';
 show('savedDrop',!!v.hasDrop);
 $('feedbackRow').classList.toggle('empty',!v.lastTest&&!v.health);
 $('healthRow').classList.toggle('empty',!v.health&&!v.checkingOffline);
 document.querySelector('[data-cmd=self]').disabled=!!v.checkingOffline;
 txt('health',v.health||'离线检查面转和图案，无需魔方');$('report').disabled=!v.lastTest&&!v.health;
};
