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
function pick(c,a,p,order=current.order){
 if(!current||current.running)return;
 if(order===2){
   if(c==='qiyi')c=a==='moyu'?'gan':'moyu';
   if(a==='qiyi')a=c==='moyu'?'gan':'moyu';
 }
 current.brand=c;current.app=a;current.profile=p;current.order=order;
 send('select',[c,a,p,order].join('|'));
}
for(let id of Object.keys(defs)){
 const d=defs[id];
 for(let kind of ['brands','apps']){
  const b=document.createElement('button');b.id=kind+id;b.className='pick';b.dataset.brand=id;
  b.style.setProperty('--color',d[2]);b.style.setProperty('--tint',d[3]);b.disabled=true;
  b.innerHTML=kind==='brands'?'<svg viewBox="-1 -1 62 62" style="color:white" aria-hidden="true"></svg>'+d[0]:
     '<svg viewBox="-1 -1 34 54" style="color:'+d[2]+'" aria-hidden="true"></svg>'+d[1]+'<span class="by">'+d[0]+'</span>';
  b.onclick=()=>pick(kind==='brands'?id:current.brand,kind==='apps'?id:current.app,current.profile);
  $(kind).appendChild(b);
 }
}
for(let n of [2,3])$('order'+n).onclick=()=>pick(current.brand,current.app,current.profile,n);
$('a').onclick=()=>pick(current.brand,current.app,'A');
$('b').onclick=()=>pick(current.brand,current.app,'B');
for(const [id,value] of [['speedNormal','normal'],['speedFast','fast']]){
$(id).onclick=()=>{
if(!current||current.running||current.brand===current.app||$(id).disabled)return;
send('speed',value);
};
}
const approveButton=document.querySelector('[data-cmd=approve]');
const rejectButton=document.querySelector('[data-cmd=reject]');
let sentTicket=null,promptTicket=null,armTimer=null;
document.querySelectorAll('[data-cmd]').forEach(b=>b.onclick=()=>{
 const cmd=b.dataset.cmd;
if(cmd==='g2m'||cmd==='my22gan'){
   if(current && current.order===2 && !current.running && !b.disabled)send(cmd);
}else  if(cmd==='approve'||cmd==='reject'){
   if(!current||!current.approval||b.disabled)return;
   sentTicket=current.ticket;
   approveButton.disabled=rejectButton.disabled=true;
   send(cmd,Number.isSafeInteger(sentTicket)?String(sentTicket):'');
 }else if(['viewDrop','copyDrop','clearDrop'].includes(cmd)){
  if(current&&current.hasDrop&&!b.disabled)send(cmd);
 }else if(cmd==='restartWcu'){
   if(!current||!current.wcuTicket||current.stage!=='SUBSCRIBED'||b.disabled||b.hidden)return;
   send(cmd,current.wcuTicket);
 }else if(['sensor','poseOn','poseOff','center','pocketOn','pocketOff'].includes(cmd)){
   if(current&&current.running&&current.ready&&!b.hidden&&!b.disabled)send(cmd,String(current.session));
 }else if(cmd==='marker'||cmd==='tempName'){
   if(!current||!current.running||current.stage!=='ADVERTISING'||b.disabled||b.hidden)return;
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
 const key=JSON.stringify([v.brand,v.order,v.app,v.solo,list.map(d=>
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
   const to=d.target===d.brand?'本机验转':defs[d.target][1];
   act.textContent=!d.available?'暂不可连接，请唤醒或断开其他设备':compatible?'连接这只魔方 ›':
    '切换组合 · '+defs[d.brand][0]+' → '+to+(v.solo&&d.target!==d.brand?'（单机）':'')+' ›';
   b.appendChild(act);b.disabled=!d.available;
   b.onclick=()=>{
     if(b.disabled || !current || current.phase!=='SCAN')return;
     if(performance.now()<connectAfter)return;
     if(!compatible)connectAfter=performance.now()+450;
     b.disabled=true;send(compatible?'connect':'nearby',d.id);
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
 const local=v.localReset===true;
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
 txt('syncHint',local?'仅校准本次连接，不写入实物。':'先把实物六面复原，停手两秒。');
 show('approve',prompt);
 if(prompt){
   txt('syncTitle',v.fromPhone?'确认复原同步？':'平板请求复原同步');
   txt('prompt','请核对实物六面均已复原。'+(local?'魔域二阶只校准本次连接，不写入实物，断开后需重新核对。':'确认后会写回魔方芯片并回读状态。请保持魔方静止。')+'15 秒内未确认将取消。');
   approveButton.textContent=local?'已复原，校准本次':'已复原，写回实物';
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
 document.querySelector('[data-cmd=refresh]').disabled=prompt||v.writing||!!v.recovering;
 show('reset',!prompt&&!!v.reset);txt('reset',v.reset||'');
}
$('ble').onclick=()=>send(!current||current.cap==='PERMISSION'||current.permissionHint?'permissions':'settings');
function speedControls(v,fast,two){
const selectable=!v.running&&v.brand!==v.app;
show('speedChoice',selectable);
$('speedFast').disabled=$('speedNormal').disabled=!selectable;
$('speedNormal').setAttribute('aria-pressed',String(!fast));
$('speedFast').setAttribute('aria-pressed',String(fast));
const singleStep=two&&v.brand==='moyu'&&v.app==='gan';
const exception='魔域二阶转 GAN 仍逐步发送。极速只减轻手机负担，不合发。';
const advice='若目标 App 漏步，请停止转译并切回标准。';
txt('speedHint',singleStep?exception:fast?
'排队时合发连续步，暂停向目标 App 发送姿态和空闲补帧。'+advice:
'标准逐步发送。快速连拧或对战可试极速。手机会记住选择。');
txt('speedStatus',fast?'极速':'标准');
$('speedStatus').classList.toggle('fast',fast);
show('speedAdvice',fast);
txt('speedAdvice',singleStep?exception:advice);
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
txt('submitted',v.submitted||0);txt('packed',v.packed||0);
}
let lastRoute='';
window.update=function(v){
 const two=v.order===2;
 v.order=two?2:3;
 current=v;
 let c=v.brand,a=v.app,r=v.running,alone=r&&v.solo,direct=c===a&&!alone;
let first=v.ready, second=['ADVERTISING','CONNECTED','SUBSCRIBED'].includes(v.stage),third=v.stage==='SUBSCRIBED';
const fast=!!v.fast&&!alone&&!direct;
meter(v,r&&first&&!alone&&!direct,third);
// Keep route controls and the hero unchanged while only counters or the net change.
const route=[c,a,v.order,v.profile,r,alone,first,second,third,fast].join('|');
if(route!==lastRoute){
lastRoute=route;
speedControls(v,fast,two);
 document.querySelector('main').classList.toggle('two',two);
 for(let n of [2,3]){
   $('order'+n).setAttribute('aria-pressed',String(v.order===n));$('order'+n).disabled=r;
 }
 const shortcuts=two&&!r;
 show('twoRoutes',shortcuts);
 show('g2mEntry',shortcuts);
 $('g2m').disabled=$('my22gan').disabled=!shortcuts;
 txt('mode',(two?'二阶实验':'三阶')+' · '+(alone?'单机验转':direct?'同品牌直连':(r?'手机转译中':'手机转译')+(a==='moyu'?' · '+v.profile:'')));
 txt('left',defs[c][0]);txt('right',alone?'本机验转':defs[a][1]);
 document.querySelector('.hero').classList.toggle('long',!alone&&a==='qiyi');hero(c,a,alone,v.order);
 show('steps',!direct&&!alone);
 document.querySelectorAll('#steps span').forEach((el,i)=>el.className=[first,second,third][i]?'on':(r&&i===(second?2:first?1:0)?'busy':''));
 show('idle',!r);show('running',r);show('launch',!r);show('stop',r);show('variant',a==='moyu'&&!direct);
 for(let id of Object.keys(defs))for(let k of ['brands','apps']){
    let b=$(k+id);b.hidden=two&&id==='qiyi';b.disabled=r||b.hidden;
    b.setAttribute('aria-pressed',String(id===(k==='brands'?c:a)));
    if(lastOrder!==v.order)b.firstChild.innerHTML=k==='brands'?tile(id,v.order):phone(id,v.order);
 }
 lastOrder=v.order;
 for(let p of ['A','B'])$(p.toLowerCase()).setAttribute('aria-pressed',String(p===v.profile));
 show('start',!direct);$('start').disabled=r||direct;txt('start','搜索附近魔方');
 txt('solo',direct?'单机验转实体魔方':'单机验转');
 txt('hint',r?'换魔方会结束当前连接，开始搜索前请先保存摘要。':direct?'手机无需参与同品牌直连。':'单机验转会在本机核对目标协议，不对外广播。');
}
 let caps={ON:'蓝牙已开启',NONE:'无蓝牙',OFF:'蓝牙已关闭',PERMISSION:'检查权限',SCAN_ONLY:'仅可接收'};
txt('bt',caps[v.cap]||'检测中');if($('ble').dataset.on!==v.cap)$('ble').dataset.on=v.cap;
 txt('how',alone?(two?'按 U、R、F 三轴记录，试 R R′ U U′ F F′。':'本机核对转动，不向其他设备广播。'):direct?'请在平板的官方 App 里直接连接实物。':!r?'手机连接魔方，平板打开官方 App。':
  third?'平板已订阅，转动实物检查是否同步。':second?'在平板的 App 里选择虚拟魔方。':first?'实体已同步，请查看下方广播状态。':'请唤醒实体魔方，并断开其他连接。');
 const phases={SCAN:'选择附近的魔方',CONNECT:'正在连接实体',SYNC:'读取实体状态',RUN:two?'二阶跟转已就绪':'已同步实体魔方',RECONNECT:'等待实体重连'};
 const stages={OFF:'等待实体同步',STARTING:'正在开启广播',ADVERTISING:'广播已开启',CONNECTED:'平板正在连接',SUBSCRIBED:'平板已订阅',ERROR:'广播未就绪'};
 txt('phase',v.recovering?(two?'正在重读二阶图案':'正在重读三阶图案'):phases[v.phase]||'手机蓝牙');txt('battery',v.battery>=0?'电量 '+v.battery+'%':'');
 txt('detail',first?'':v.detail||'请将魔方放在手机旁，转动几下唤醒。');show('detail',!first);
 const scanning=r&&v.phase==='SCAN',list=scanning?v.devices||[]:[];
 if(scanning||$('devices').childElementCount)choices(list,v);
show('scanBar',scanning);show('back',scanning);show('state',r&&first);
 txt('found','附近魔方 · '+list.length+' 只');
 const selected=r&&!scanning&&v.selected;
 show('chosen',!!selected);txt('chosen',selected?selected.name+' · 尾号 '+selected.tail:'');
 show('replace',r&&!scanning);
 $('replace').disabled=$('rescan').disabled=!!v.approval||!!v.writing;
 if(scanning&&lastSearch!==v.session){
   lastSearch=v.session;$('search').scrollIntoView({block:'start'});
 }
 show('loop',first&&alone&&v.checked>=0);
 if(first&&alone&&v.checked>=0)txt('loop',v.fault?'本机回放发现差异，请停止测试并保存摘要。':defs[a][1]+(two?' 实验报文':' 协议')+' · 本机核对 '+v.checked+' / '+v.turns+' 步。未连接平板。');
 if(first){drawNet(v.faces,v.order);txt('moves',v.moves.length?v.moves.join('  '):'等待转动');txt('turns',v.turns);txt('sent',alone?'本机计数':'通知 '+v.tx+' 次');txt('solved',v.solved?'记录为已复原':'记录为未复原')}
 show('out',first&&!alone);txt('stage',stages[v.stage]||v.stage);txt('outInfo',v.outDetail);
 const wcu=a==='moyu'&&!direct&&!alone;
 show('restartWcu',wcu&&r&&first&&third&&!!v.wcuTicket&&!v.recovering&&!v.writing&&!v.approval);
 if(v.recovering){
    txt('how','请短暂停手，正在原连接上重新读取状态。');
    txt('solved','等待核对');txt('moves','图案暂未更新');txt('outInfo','等待实体状态，暂缓转译。');
 }else if(wcu&&third){
    txt('stage',v.wcuBusy?'WCU 通知等待中':'WCU 已订阅');
    txt('outInfo','本次订阅已发 '+(v.linkMoves||0)+' 条转动通知，收到 '+(v.myCommands||0)+' 条有效指令。'+
       (v.wcuBusy?'请短暂停手，等待蓝牙发送。':'若 WCU 已掉线，先保存连接摘要。'));
 }else if(wcu&&v.wcuDown&&v.stage==='ADVERTISING'){
    txt('how','实体仍连接，请在 WCU 设备列表刷新并重连。');
    txt('outInfo','WCU 连接已断开，手机广播已恢复。若仍找不到设备，退出 WCU 设备列表再进入，或点下方「重新开启广播」。');
 }else if(wcu&&v.wcuDown&&v.stage==='CONNECTED'){
    txt('how','WCU 尚未恢复订阅，请稍候。');
 }else if(third&&a==='gan'&&!alone&&!direct){
    const commands=v.ganCommands||0;
    txt('outInfo','本次订阅已发 '+(v.linkMoves||0)+' 条转动通知，收到 '+commands+' 条有效指令。'+
      (!commands&&v.ganInvalid?'有未识别指令，请保存连接摘要。':'请在魔方星球的练习页核对图案。'));
 }
 const my22=two&&a==='moyu'&&!direct&&!alone;
 const mayChange=!alone&&!direct&&r&&first&&v.stage==='ADVERTISING'&&!v.recovering&&!v.writing&&!v.approval&&!v.naming;
 show('myInfo',my22&&first&&!v.recovering&&(v.stage==='ADVERTISING'||third));
 txt('markerText',(v.oldMarker?'旧版对照':'二阶识别实验')+' · '+(v.namedAdv?'已带建议名':'未附带名称')+
     (third?'。WCU 有效指令 '+(v.myCommands||0)+' 条。':v.wcuDown?'。重连时请先保持原方案和尾号。':'。若 WCU 标为三阶，可切换对照后再刷新列表。'));
 show('marker',my22&&mayChange);
 txt('marker',v.oldMarker?'切回二阶识别实验':'切换到旧版对照');
 show('retry',!third&&!v.recovering&&!v.writing&&!v.approval&&!v.naming&&v.stage!=='STARTING');
 syncPanel(v);
 const supplied=v.alias||v.suggestion;
 const alias=supplied||(two?(a==='gan'?'GAN251Ui_XXXX':'WCU_MY22_XXXX'):'');
 show('aliasCard',!direct&&!alone&&!!alias&&(!r||first)&&!third);
 show('alias',!!alias);txt('alias',alias);
 document.querySelector('[data-cmd=copy]').hidden=!supplied;
 const named=r&&v.stage==='ADVERTISING'?v.namedAdv:v.namedAdv||v.match;
 txt('nameHint',!supplied?'上方仅为示例，请等待实际建议名。':
  my22?(named?'能搜到就无需改名。请核对本次尾号。':v.match?'本机名称匹配，但本次广播未带名称。请先刷新 WCU，仍搜不到可重新开启广播。':'先用原名搜索。能搜到就无需改名，显示三阶请试广播对照。'):
  named?'广播名称已匹配。请在另一台设备中搜索上方名称。':
   v.match?'名称已匹配，广播未带名称。请尝试重新开启广播。':
   v.naming?'正在等待系统确认…':mayChange?'能搜到就无需改名。若搜不到，请点下方按钮在应用内临时改名。':'连接实体后可在这里临时使用目标蓝牙名。');
 show('tempName',mayChange&&!!supplied&&!named&&!v.match&&!v.leased&&!v.restorable);
 const liveMotion=r&&first&&!!v.protocol, activeMotion=liveMotion&&v.poseOnline;
 const availableMotion=liveMotion&&!v.recovering&&!v.writing&&!v.approval;
 show('identity',liveMotion);
 txt('identity',liveMotion?'实测协议 · '+v.protocol+(v.hardware?'　设备报告 · '+v.hardware:''):'');
 show('qiNotice',r&&first&&!alone&&a==='qiyi'&&c==='gan'&&(fast||!v.forwardPose));
 show('motion',liveMotion);
 txt('poseLabel',activeMotion?'正在接收':v.poseCount?'最近未更新':v.poseDescription||'尚未检测到姿态');
 $('poseLabel').classList.toggle('detected',!!activeMotion);
 txt('poseInfo',v.poseCount?'本次连接收到 '+v.poseCount+' 帧姿态数据'+(!fast&&(v.forwardPose||v.poseSent)?' · 已发 '+v.poseSent+' 帧':''):'请整体转动魔方。未收到数据不能确定硬件是否支持。');
 show('angleMeter',!!activeMotion);
 txt('angleText','相对朝向 '+(v.poseAngle||0)+'°');
 $('angleFill').style.width=(Math.max(0,Math.min(180,v.poseAngle||0))/1.8)+'%';
 $('center').disabled=!availableMotion;
 show('sensor',liveMotion&&c==='moyu'&&!two&&(!v.poseCount||v.sensorOn||!activeMotion));
 $('sensor').disabled=!availableMotion;
 txt('sensor',v.sensorOn?'请求关闭姿态':'请求魔域姿态');
 show('poseOn',!fast&&activeMotion&&third&&!alone&&!two&&!v.forwardPose&&!v.posePaused);
 show('poseOff',!fast&&liveMotion&&v.forwardPose);
 $('poseOn').disabled=$('poseOff').disabled=!availableMotion;
 const pocketRoute=!fast&&my22&&liveMotion&&c==='gan', keep=v.pocketKeep!==false;
 show('keepPanel',pocketRoute);
 show('pocketOn',pocketRoute&&!keep);
 show('pocketOff',pocketRoute&&keep);
 $('pocketOn').disabled=$('pocketOff').disabled=!availableMotion;
 const liveSent=v.pocketLive||0, idleSent=v.pocketIdle||0, merged=v.pocketMerged||0;
 const keepRunning=keep&&third&&availableMotion&&v.pocketSeen&&v.pocketReady&&!v.pocketPaused&&!v.pocketOff;
 txt('keepState',!keep?'本次已关闭':!third?'等待连接':!availableMotion?'等待同步':
     v.pocketOff?'WCU 已要求关闭':v.pocketPaused?'通知暂停':!v.pocketSeen?'等待图案请求':
     !v.pocketReady?'等待图案确认':liveSent?'已发姿态':idleSent?'仅空闲补帧':'等待姿态');
 $('keepState').classList.toggle('active',!!(keepRunning&&liveSent));
 show('keepCounts',pocketRoute&&(third||v.wcuDown));
 txt('sentLive',liveSent);txt('mergedLive',merged);txt('sentIdle',idleSent);
 txt('keepReport',!keep?'已暂停向 WCU 发送姿态，面转动不受此开关影响。':
     !third?(v.wcuDown?'上次订阅已断开。'+(v.hasDrop?'可在「测试与反馈」查看断开摘要。':'请先保存本次连接摘要。'):'在另一台设备上打开 WCU，连接虚拟二阶。'):
     !availableMotion?'当前操作完成后再转发姿态。':
     v.pocketOff?'已按 WCU 要求暂停姿态，仍可同步面转动。':
     v.pocketPaused?'姿态发送异常。请先保存连接摘要，再关闭并重新开启保活。':
     !v.pocketSeen?'WCU 已订阅，正在等它请求二阶图案。':
     !v.pocketReady?'图案发送成功后再等 250 毫秒，随后转发姿态。':
     !liveSent?'请整体转动魔方。空闲补帧只用于保持连接。':
     '按手机蓝牙发送回调计数。请在 WCU 核对整方朝向。');
 txt('poseHint',fast?'极速模式下可在本机查看姿态，暂停向目标 App 发送姿态与空闲补帧。':pocketRoute?'面转动优先。忙时合并姿态，只保留最新一帧。仅小 MTU 连接会空闲补帧。':v.posePaused?'姿态通知未成功，本次订阅已暂停试发。':
   v.forwardPose?'试发中。发送成功不代表目标 App 能显示，请检查方向。':
   activeMotion?(two||alone?'仅在本机检测，角度不计入步数。':'默认只转译面转动。姿态试发需要目标 App 支持。'):
   v.sensorNote||(c==='moyu'&&!two?'停手两秒后可请求姿态数据。':''));
 show('nameMessage',!!v.nameStatus||!!v.restorable);
 txt('nameStatus',v.nameStatus||'请检查系统蓝牙名称。');
 show('restoreName',!!v.restorable);
 const notice=[v.note,v.permissionHint].filter(Boolean).join(' ');
 txt('msg',v.phase==='ERROR'?v.detail:notice||(!r&&v.cap==='SCAN_ONLY'?'当前手机未提供广播，可使用单机验转。':''));
 show('savedDrop',!!v.hasDrop);
 txt('health',v.health||'离线检查转动码，无需魔方');$('report').disabled=!v.lastTest&&!v.health;
};
