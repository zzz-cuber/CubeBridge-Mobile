// SPDX-License-Identifier: GPL-3.0-only
// Bundle as a new entry point alongside a clean poliva/smartcube-web-bluetooth checkout.
// Only GATT I/O is mocked. The external protocol drivers and event delivery are unmodified.
import {spawn} from 'node:child_process';
import {createInterface} from 'node:readline';
import {installMockBluetoothFromFixture} from './src/test/bluetooth-mock';
import {ganProtocol} from './src/smartcube/protocols/gan';
import {moyu32Protocol} from './src/smartcube/protocols/moyu32';
import {qiyiProtocol} from './src/smartcube/protocols/qiyi';
import {normalizeEvent} from './src/test/helpers/events';
const delay=(ms:number)=>new Promise(r=>setTimeout(r,ms));
const cases=[
 ['gan','B','GAN356iCarry','C1:16:17:03:27:90','no'],
 ['gan','I3','GANi30rb','C1:16:17:03:27:B0','yes'],
 ['gan','G4','GANi4_27D0','C1:16:17:03:27:D0','yes'],
 ['moyu','B','WCU_MY32_27D0','CF:30:16:01:27:D0','yes'],
 ['moyu','A','WCU_MY32_27D0','CF:30:16:01:27:D0','no'],
 ['qiyi','B','QY-QYSC-S-27D0','CC:A3:00:00:27:D0','no'],
 // Legacy preferences must also advertise SC and must never output poses.
 ['qiyi','XMD','QY-QYSC-S-27D0','CC:A3:00:00:27:D0','yes']
];
async function run([brand,model,name,mac,sensor]:string[],stride:number,history:boolean){
  const proc=spawn(process.argv[2],['-ea','-cp',process.argv[3],
      'cn.cubebridge.mobile.ClientPeripheral',brand,model,''+stride,mac,sensor,history?'history':'single'],
      {windowsHide:true,stdio:['pipe','pipe','inherit']});
  const reader=createInterface({input:proc.stdout})[Symbol.asyncIterator]();
  async function line(){
    const r=await reader.next();if(r.done)throw Error('peripheral closed');return r.value.split(' ');
  }
  const ask=(q:string)=>proc.stdin.write(q+'\n');
  let conn:any,sub:any;
  try{
    const [service,notify,write,company,hexField]=await line();
    const data=Uint8Array.from(Buffer.from(hexField,'hex'));
    const published=new Map([[Number(company),new DataView(data.buffer)]]);
    // The independent MY3 reader skips two prefix bytes, while MY32 uses
    // three in this Android layout. Pass our known synthetic ID explicitly
    // for that driver, and verify the layout separately in GattSimulation.
    const mf=brand==='moyu'?null:published;
    const traffic=[{op:'discover-service',service},...Array.from(new Set([notify,write])).map(characteristic=>({op:'discover-char',service,characteristic}))];
    const {device,replayer}=installMockBluetoothFromFixture({device:{name,mac},traffic} as any,
        {deviceId:'local-test-only',maxAutoFlushNotifies:0});
    let feed:any=null,invalid=0,commands=0,queued=0;
    const events:any[]=[],expected:any[]=[],poses:any[]=[];
    const failure=(msg:string)=>{throw Error(name+' / '+stride+' '+msg)};
    replayer.registerNotifySink=(s,c,handler)=>{
      if(s.toLowerCase()!==service||c.toLowerCase()!==notify)failure('notify channel');
      feed=(hex:string)=>{const b=Buffer.from(hex,'hex');handler(new DataView(b.buffer,b.byteOffset,b.length))};
    };
    replayer.onWrite=(s,c,d)=>{
      if(s.toLowerCase()!==service||c.toLowerCase()!==write)failure('write channel');
      ++commands;++queued;
      ask('WRITE '+Buffer.from(d.buffer,d.byteOffset,d.byteLength).toString('hex'));
    };
    const protocol=brand==='qiyi'?qiyiProtocol:brand==='moyu'?moyu32Protocol:ganProtocol;
    if(!protocol.matchesDevice(device))failure('device name');
    conn=await protocol.connect(device,async()=>{
       if(brand!=='moyu')failure('advertised identity missing');
       return mac;
    },{serviceUuids:new Set([service]),
       advertisementManufacturerData:mf,enableAddressSearch:false,onStatus:undefined,signal:undefined} as any);
    if(!feed)failure('subscription');
    sub=conn.events$.subscribe({next:(e:any)=>events.push(normalizeEvent(e))});
    async function drain(){
      await delay(8);
      while(queued){
        if(queued>1500)failure('excessive queue');
        const [type,...data]=await line();--queued;
        if(type==='UNHANDLED')invalid++;
        else if(type!=='ANSWER')failure('unexpected reply '+type);
        for(const frame of data)feed(frame);
        await delay(0);
      }
    }
    if(brand==='gan'){
      for(const type of ['REQUEST_HARDWARE','REQUEST_FACELETS','REQUEST_BATTERY'])
        await conn.sendCommand({type});
    }
    await drain();
    ask('FALLBACK');
    const [,ready,...startup]=await line();
    for(const f of startup)feed(f);
    await drain();
    const initial=events.filter(e=>e.type==='FACELETS').at(-1);
    if(ready!=='true')failure('no initial request');
    if(!initial)failure('no initial state (commands '+commands+', unhandled '+invalid+')');
    ask('RUN');
    let final='',sent=0;
    for(;;){
      const [type,...data]=await line();
      if(type==='END')break;
      if(type==='MOVE'){
        expected.push(data);
        if(data.length>3)feed(data[3]);
      }else if(type==='POSE'){
        poses.push(data.slice(0,4).map(Number));
        feed(data[4]);
      }else if(type==='STATE'){
        final=data[0];feed(data[1]);sent=Number(data[2]);
      }else failure('stream event '+type);
      if(expected.length%50===0)await delay(0);
    }
    await drain();await delay(40);await drain();
    const moves=events.filter(e=>e.type==='MOVE'),states=events.filter(e=>e.type==='FACELETS'),
        gyro=events.filter(e=>e.type==='GYRO');
    // Compare notation as well as face. The type is numeric but the MoYu
    // driver numbers an inverse as 2, GAN and QiYi use 1.
    const wrong=expected.findIndex(([face,turn],i)=>moves[i]?.face!==+face ||
       moves[i]?.direction!==+turn*(brand==='moyu'?2:1) ||
       moves[i]?.move?.trim()!=='URFDLB'[+face]+(+turn?"'":''));
    if(wrong!==-1)console.log('expected',expected[wrong].slice(0,2),'observed',moves[wrong]);
    const endOK=states.at(-1)?.facelets===final;
    const axes=poses.every(([x,y,z,w],i)=>{
       const a=gyro[i]?.quaternion;
       return a && Math.abs(Math.abs(a.x*x+a.y*y+a.z*z+a.w*w)-1)<0.002;
    });
    const pass=!invalid && moves.length===expected.length && wrong===-1 &&
        axes && gyro.length===poses.length && endOK &&
        (brand==='qiyi' || sensor==='no' ? poses.length===0 : poses.length===90);
    console.log((pass?'PASS':'CHECK')+' '+brand+'/'+model+' stride='+stride+(brand==='qiyi'?' history='+history:'')+' identity='+(mf?'broadcast':'fixture')+' start-query='+ready+
        ' commands='+commands+' unmatched='+invalid+' packets='+sent+' moves='+moves.length+
        ' firstError='+wrong+' gyro='+gyro.length+'/'+poses.length+' axes='+axes+' final='+endOK);
    return pass;
  }finally{
    sub?.unsubscribe();
    if(conn)await conn.disconnect();
    proc.stdin.end('QUIT\n');
  }
}
(async()=>{
  let ok=true;
  for(const row of cases){
    if(process.argv[4]&&!row[2].startsWith(process.argv[4]))continue;
    // The default QiYi timer sends single actions only. Retain the
    // intentional loss test explicitly on the opt-in history route.
    for(const history of row[0]==='qiyi'?[false,true]:[false])
    for(const stride of row[1]==='G4'||(row[0]==='qiyi'&&!history)?[1]:row[0]==='moyu'?[1,2,3,4]:[1,6]){
      try { if(!await run(row,stride,history))ok=false; }
      catch(err:any){console.error('ERROR',row[2],String(err.message).slice(0,150));ok=false;}
    }
  }
  process.exitCode=ok?0:1;
})();
