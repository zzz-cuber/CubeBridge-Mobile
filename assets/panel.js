'use strict';
const $=id=>document.getElementById(id);
const txt=(id,value)=>{let e=$(id);if(e.textContent!==String(value))e.textContent=value};
const show=(id,open)=>{$(id).hidden=!open};
const send=(action,arg='')=>{if(window.Native)Native.send(action,arg)};
const defs={
 moyu:['魔域','WCU CUBE','#E44853','#FFF2F3','#ff9b96','#ff6369','#cb364b'],
 gan:['GAN','魔方星球','#3068DE','#EDF4FF','#90c5ff','#458eff','#2457d0'],
 qiyi:['奇艺','Smart Player Pro','#009570','#EAFAF4','#77edd3','#22c99a','#069478']
};
let current=null;
let lastArt='',lastNet='',lastDevices='',lastOrder=0;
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
const approveButton=document.querySelector('[data-cmd=approve]');
const rejectButton=document.querySelector('[data-cmd=reject]');
let sentTicket=null,promptTicket=null,armTimer=null;
document.querySelectorAll('[data-cmd]').forEach(b=>b.onclick=()=>{
 const cmd=b.dataset.cmd;
 if(cmd==='approve'||cmd==='reject'){
   if(!current||!current.approval||b.disabled)return;
   sentTicket=current.ticket;
   approveButton.disabled=rejectButton.disabled=true;
   send(cmd,Number.isSafeInteger(sentTicket)?String(sentTicket):'');
 }else send(cmd);
});
function drawNet(f,order){
 const key=order+'-'+f;
 if(lastNet===key)return;lastNet=key;$('net').textContent='';
 const cells=order*order;
 if(!f||f.length!==6*cells||!/^[URFDLB]+$/.test(f))return;
 const colors={U:'#fff',R:'#ef4557',F:'#1bc88b',D:'#ffdf40',L:'#ff9435',B:'#3d83ff'};
 [[2,1],[3,2],[2,2],[2,3],[1,2],[4,2]].forEach(([col,row],k)=>{
  let face=document.createElement('div');face.className='face';face.style.gridColumn=col;face.style.gridRow=row;
  for(let i=0;i<cells;i++){let sq=document.createElement('i');sq.style.background=colors[f[k*cells+i]];face.appendChild(sq)}
  $('net').appendChild(face);
 });
}
function choices(list){
 const key=JSON.stringify(list.map(d=>[d.address,d.known,d.name]));
 const wrap=$('devices');
 if(key!==lastDevices){
  lastDevices=key;wrap.textContent='';
  for(let d of list){
   const b=document.createElement('button');b.className='device';b.textContent=d.name;
   const s=document.createElement('span');b.appendChild(s);
   b.onclick=()=>{b.disabled=true;send('connect',d.address)};wrap.appendChild(b);
  }
 }
 list.forEach((d,i)=>{wrap.children[i].lastChild.textContent=(d.known?'上次连接 · ':'')+d.rssi+' dBm　连接 ›'});
}
function syncPanel(v){
 const local=v.localReset===true;
 const available=v.running&&v.ready;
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
 document.querySelector('[data-cmd=refresh]').disabled=prompt||v.writing;
 show('reset',!prompt&&!!v.reset);txt('reset',v.reset||'');
}
window.update=function(v){
 const two=v.order===2;
 v.order=two?2:3;
 current=v;
 let c=v.brand,a=v.app,r=v.running,alone=r&&v.solo,direct=c===a&&!alone;
 document.querySelector('main').classList.toggle('two',two);
 for(let n of [2,3]){
   $('order'+n).setAttribute('aria-pressed',String(v.order===n));$('order'+n).disabled=r;
 }
 show('experiment',two);
 let first=v.ready, second=['ADVERTISING','CONNECTED','SUBSCRIBED'].includes(v.stage),third=v.stage==='SUBSCRIBED';
 let caps={ON:'蓝牙已开启',NONE:'无蓝牙',OFF:'蓝牙已关闭',PERMISSION:'检查权限',SCAN_ONLY:'仅可接收'};
 txt('bt',caps[v.cap]||'检测中');$('ble').dataset.on=v.cap;
 $('ble').onclick=()=>send(v.cap==='PERMISSION'?'permissions':'settings');
 txt('mode',(two?'二阶实验':'三阶')+' · '+(alone?'单机验转':direct?'同品牌直连':(r?'手机转译中':'手机转译')+(a==='moyu'?' · '+v.profile:'')));
 txt('left',defs[c][0]);txt('right',alone?'本机验转':defs[a][1]);
 document.querySelector('.hero').classList.toggle('long',!alone&&a==='qiyi');hero(c,a,alone,v.order);
 txt('how',alone?(two?'按 U、R、F 三轴记录，试 R R′ U U′ F F′。':'本机核对转动，不向其他设备广播。'):direct?'请在平板的官方 App 里直接连接实物。':!r?'手机连接魔方，平板打开官方 App。':
  third?'平板已订阅，转动实物检查是否同步。':second?'在平板的 App 里选择虚拟魔方。':first?'实体已同步，请查看下方广播状态。':'请唤醒实体魔方，并断开其他连接。');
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
 show('start',!direct);$('start').disabled=r||direct;txt('start','搜索'+(c==='gan'?' GAN ':defs[c][0])+'魔方');
 txt('solo',direct?'单机验转实体魔方':'单机验转');
 txt('hint',r?'停止后可更换组合，连接摘要保留至下一次搜索。':direct?'手机无需参与同品牌直连。':'单机验转会在本机核对目标协议，不对外广播。');
 const phases={SCAN:'选择附近的魔方',CONNECT:'正在连接实体',SYNC:'读取实体状态',RUN:two?'二阶跟转已就绪':'已同步实体魔方',RECONNECT:'等待实体重连'};
 const stages={OFF:'等待实体同步',STARTING:'正在开启广播',ADVERTISING:'广播已开启',CONNECTED:'平板正在连接',SUBSCRIBED:'平板已订阅',ERROR:'广播未就绪'};
 txt('phase',phases[v.phase]||'手机蓝牙');txt('battery',v.battery>=0?'电量 '+v.battery+'%':'');
 txt('detail',first?'':v.detail||'请将魔方放在手机旁，转动几下唤醒。');show('detail',!first);
 choices(v.devices||[]);show('rescan',v.phase==='SCAN'&&v.devices.length===0);show('state',r&&first);
 show('loop',first&&alone&&v.checked>=0);
 if(first&&alone&&v.checked>=0)txt('loop',v.fault?'本机回放发现差异，请停止测试并保存摘要。':defs[a][1]+(two?' 实验报文':' 协议')+' · 本机核对 '+v.checked+' / '+v.turns+' 步。未连接平板。');
 if(first){drawNet(v.faces,v.order);txt('moves',v.moves.length?v.moves.join('  '):'等待转动');txt('turns',v.turns);txt('sent',alone?'本机计数':'通知 '+v.tx+' 次');txt('solved',v.solved?'记录为已复原':'记录为未复原')}
 show('out',first&&!alone);txt('stage',stages[v.stage]||v.stage);txt('outInfo',v.outDetail);
 show('retry',!third&&!v.writing&&!v.approval&&v.stage!=='STARTING');
 syncPanel(v);
 const supplied=v.alias||v.suggestion;
 const alias=supplied||(two?(a==='gan'?'GAN251Ui_XXXX':'WCU_MY22_XXXX'):'');
 show('aliasCard',!direct&&!alone&&!!alias&&(!r||first)&&!third);
 show('alias',!!alias);txt('alias',alias);
 document.querySelector('[data-cmd=copy]').hidden=!supplied;
 txt('nameHint',(two?'二阶试验名称。':'')+(!supplied?'上方仅为示例，请等待实际建议名。':v.match?'蓝牙名已匹配。改名后请重新开启广播。':'平板搜不到时，可临时将手机蓝牙名改为上方名称。测试后请恢复原名。'));
 txt('msg',v.phase==='ERROR'?v.detail:v.note||(!r&&v.cap==='SCAN_ONLY'?'当前手机未提供广播，可使用单机验转。':''));
 txt('health',v.health||'离线检查转动码，无需魔方');$('report').disabled=!v.lastTest&&!v.health;
};
