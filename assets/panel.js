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
let lastArt='',lastNet='',lastDevices='';
function tile(id){
 let parts='',palette=defs[id];
 const face=(x,y,ax,ay,bx,by,color)=>{
   for(let i=0;i<3;i++)for(let j=0;j<3;j++){
     let u=x+ax*i+bx*j,v=y+ay*i+by*j;
     parts+='<path fill="'+color+'" d="M'+u+' '+v+'l'+ax+' '+ay+' '+bx+' '+by+' '+(-ax)+' '+(-ay)+'Z"/>';
   }
 };
 face(30,0,10,5,-10,5,palette[4]);face(0,15,10,5,0,10,palette[5]);face(30,30,10,-5,0,10,palette[6]);
 return '<g stroke="currentColor" stroke-width=".95" stroke-linejoin="round">'+parts+'</g>';
}
function phone(id){
 return '<rect x="1" y="1" width="30" height="50" rx="6" stroke="currentColor" stroke-width="2.7" fill="none"/><path d="M11 4H21M12 47H20" stroke="currentColor" stroke-width="2.4" stroke-linecap="round"/>'+
 Array.from({length:9},(_,i)=>'<rect x="'+(6+i%3*7)+'" y="'+(16+7*Math.floor(i/3))+'" width="5.5" height="5.5" rx="1" fill="'+defs[id][5]+'"/>').join('');
}
function hero(c,a,solo){
 let key=c+a+solo;if(lastArt===key)return;lastArt=key;
 $('drawing').innerHTML='<svg viewBox="0 0 119 70" aria-hidden="true"><g style="color:#173760" transform="translate('+(solo?40:2)+' 5)">'+tile(c)+'</g>'+
 (solo?'':'<path d="M66 35h13" stroke="#b2d0ff" stroke-width="3" stroke-dasharray="2,3"/><g style="color:#d5e9ff" transform="translate(83 9)">'+phone(a)+'</g>')+'</svg>';
}
function pick(c,a,p){
 if(!current||current.running)return;
 current.brand=c;current.app=a;current.profile=p;
 send('select',[c,a,p].join('|'));
}
for(let id of Object.keys(defs)){
 const d=defs[id];
 for(let kind of ['brands','apps']){
  const b=document.createElement('button');b.id=kind+id;b.className='pick';b.dataset.brand=id;
  b.style.setProperty('--color',d[2]);b.style.setProperty('--tint',d[3]);b.disabled=true;
  b.innerHTML=kind==='brands'?'<svg viewBox="-1 -1 62 62" style="color:white" aria-hidden="true">'+tile(id)+'</svg>'+d[0]:
     '<svg viewBox="-1 -1 34 54" style="color:'+d[2]+'" aria-hidden="true">'+phone(id)+'</svg>'+d[1]+'<span class="by">'+d[0]+'</span>';
  b.onclick=()=>pick(kind==='brands'?id:current.brand,kind==='apps'?id:current.app,current.profile);
  $(kind).appendChild(b);
 }
}
$('a').onclick=()=>pick(current.brand,current.app,'A');
$('b').onclick=()=>pick(current.brand,current.app,'B');
document.querySelectorAll('[data-cmd]').forEach(b=>b.onclick=()=>send(b.dataset.cmd));
function drawNet(f){
 if(lastNet===f)return;lastNet=f;$('net').textContent='';
 if(!f||!/^[URFDLB]{54}$/.test(f))return;
 const colors={U:'#fff',R:'#ef4557',F:'#1bc88b',D:'#ffdf40',L:'#ff9435',B:'#3d83ff'};
 [[2,1],[3,2],[2,2],[2,3],[1,2],[4,2]].forEach(([col,row],k)=>{
  let face=document.createElement('div');face.className='face';face.style.gridColumn=col;face.style.gridRow=row;
  for(let i=0;i<9;i++){let sq=document.createElement('i');sq.style.background=colors[f[k*9+i]];face.appendChild(sq)}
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
window.update=function(v){
 current=v;
 let c=v.brand,a=v.app,r=v.running,alone=r&&v.solo,direct=c===a&&!alone;
 let first=v.ready, second=['ADVERTISING','CONNECTED','SUBSCRIBED'].includes(v.stage),third=v.stage==='SUBSCRIBED';
 let caps={ON:'蓝牙已开启',NONE:'无蓝牙',OFF:'蓝牙已关闭',PERMISSION:'检查权限',SCAN_ONLY:'仅可接收'};
 txt('bt',caps[v.cap]||'检测中');$('ble').dataset.on=v.cap;
 $('ble').onclick=()=>send(v.cap==='PERMISSION'?'permissions':'settings');
 txt('mode',alone?'单机验转':direct?'同品牌直连':(r?'手机转译中':'手机转译')+(a==='moyu'?'　·　方案 '+v.profile:''));
 txt('left',defs[c][0]);txt('right',alone?'本机验转':defs[a][1]);
 document.querySelector('.hero').classList.toggle('long',!alone&&a==='qiyi');hero(c,a,alone);
 txt('how',alone?'本机核对转动，不向其他设备广播。':direct?'请在平板的官方 App 里直接连接实物。':!r?'手机连接魔方，平板打开官方 App。':
  third?'平板已订阅，转动实物检查是否同步。':second?'在平板的 App 里选择虚拟魔方。':first?'实体已同步，请查看下方广播状态。':'请唤醒实体魔方，并断开其他连接。');
 show('steps',!direct&&!alone);
 document.querySelectorAll('#steps span').forEach((el,i)=>el.className=[first,second,third][i]?'on':(r&&i===(second?2:first?1:0)?'busy':''));
 show('idle',!r);show('running',r);show('launch',!r);show('stop',r);show('variant',a==='moyu'&&!direct);
 for(let id of Object.keys(defs))for(let k of ['brands','apps']){
    let b=$(k+id);b.disabled=r;b.setAttribute('aria-pressed',String(id===(k==='brands'?c:a)));
 }
 for(let p of ['A','B'])$(p.toLowerCase()).setAttribute('aria-pressed',String(p===v.profile));
 show('start',!direct);$('start').disabled=r||direct;txt('start','搜索'+(c==='gan'?' GAN ':defs[c][0])+'魔方');
 txt('solo',direct?'单机验转实体魔方':'单机验转');
 txt('hint',r?'停止后可更换组合，连接摘要保留至下一次搜索。':direct?'手机无需参与同品牌直连。':'单机验转会在本机核对目标协议，不对外广播。');
 const phases={SCAN:'选择附近的魔方',CONNECT:'正在连接实体',SYNC:'读取实体状态',RUN:'已同步实体魔方',RECONNECT:'等待实体重连'};
 const stages={OFF:'等待实体同步',STARTING:'正在开启广播',ADVERTISING:'广播已开启',CONNECTED:'平板正在连接',SUBSCRIBED:'平板已订阅',ERROR:'广播未就绪'};
 txt('phase',phases[v.phase]||'手机蓝牙');txt('battery',v.battery>=0?'电量 '+v.battery+'%':'');
 txt('detail',first?'':v.detail||'请将魔方放在手机旁，转动几下唤醒。');show('detail',!first);
 choices(v.devices||[]);show('rescan',v.phase==='SCAN'&&v.devices.length===0);show('state',r&&first);
 show('loop',first&&alone&&v.checked>=0);
 if(first&&alone&&v.checked>=0)txt('loop',v.fault?'本机回放发现差异，请停止测试并保存摘要。':defs[a][1]+' 协议 · 本机核对 '+v.checked+' / '+v.turns+' 步。未连接平板。');
 if(first){drawNet(v.faces);txt('moves',v.moves.length?v.moves.join('  '):'等待转动');txt('turns',v.turns);txt('sent',alone?'本机计数':'通知 '+v.tx+' 次');txt('solved',v.solved?'记录为已复原':'记录为未复原')}
 show('out',first&&!alone);txt('stage',stages[v.stage]||v.stage);txt('outInfo',v.outDetail);
 show('retry',!third&&!v.writing&&!v.approval&&v.stage!=='STARTING');
 const fresh=$('approve').hidden&&v.approval;show('approve',v.approval);if(fresh)$('approve').scrollIntoView({block:'center'});show('reset',!v.approval&&!!v.reset);txt('reset',v.reset);
 show('aliasCard',!direct&&!alone&&!!v.suggestion&&(!r||first)&&!third);
 txt('alias',v.suggestion||'');txt('nameHint',v.match?'蓝牙名已匹配。改名后请重新开启广播。':'平板搜不到时，可临时将手机蓝牙名改为上方名称。测试后请恢复原名。');
 txt('msg',v.phase==='ERROR'?v.detail:v.note||(!r&&v.cap==='SCAN_ONLY'?'当前手机未提供广播，可使用单机验转。':''));
 txt('health',v.health||'离线检查转动码，无需魔方');$('report').disabled=!v.lastTest&&!v.health;
};
