/* SlideView local video encoder. @ffmpeg/core 0.12.10 (GPL-2.0-or-later). */
let core=null,files=[],log=[],busy=false;
const cdn='https://cdn.jsdelivr.net/npm/@ffmpeg/core@0.12.10/dist/esm/';
async function init(native){
 let base=new URL('./vendor/video/',self.location.href).href,create;
 try{create=(await import(base+'ffmpeg-core.js')).default}catch(e){if(native)throw Error('В APK отсутствует видеокодек');base=cdn;create=(await import(base+'ffmpeg-core.js')).default}
 const wasmURL=base+'ffmpeg-core.wasm',coreURL=base+'ffmpeg-core.js';
 core=await create({mainScriptUrlOrBlob:coreURL+'#'+btoa(JSON.stringify({wasmURL,workerURL:''}))});
 core.setLogger(m=>{log.push(String(m.message||''));if(log.length>12)log.shift()});
 core.setProgress(m=>self.postMessage({type:'progress',value:Math.max(0,Math.min(1,Number(m.progress)||0))}));
}
self.onmessage=async e=>{if(busy)return;busy=true;let d=e.data;
 try{
  if(d.type==='init'){await init(!!d.native);self.postMessage({type:'ready'});}
  else if(d.type==='slide'){if(!core||files.length>=80)throw Error('Предел 80 слайдов');let name='slide'+String(files.length).padStart(3,'0')+'.jpg';core.FS.writeFile(name,new Uint8Array(d.bytes));files.push({name,duration:Math.min(30,Math.max(1,Number(d.duration)||5))});self.postMessage({type:'added'});}
  else if(d.type==='encode'){
   if(!core||!files.length)throw Error('Нет слайдов');
   const fps=[24,30].includes(d.fps)?d.fps:24, total=files.reduce((n,f)=>n+f.duration,0);
   let list=files.map(f=>"file '"+f.name+"'\nduration "+f.duration+"\n").join('')+"file '"+files.at(-1).name+"'\n";
   core.FS.writeFile('slides.txt',new TextEncoder().encode(list));log=[];
   const code=core.exec('-f','concat','-safe','1','-i','slides.txt','-t',String(total),'-vf','fps='+fps+',format=yuv420p','-an','-c:v','libx264','-preset','ultrafast','-crf','23','-threads','1','-movflags','+faststart','-y','result.mp4');
   const ret=core.ret;core.reset();
   if((typeof code==='number'&&code!==0)||ret!==0)throw Error('Кодирование не удалось: '+log.slice(-3).join(' ').slice(0,500));
   let data=core.FS.readFile('result.mp4');
   if(data.length<512||String.fromCharCode(...data.slice(4,8))!=='ftyp')throw Error('Некорректный MP4');
   const bytes=new Uint8Array(data).buffer;
   self.postMessage({type:'done',bytes,duration:total},[bytes]);
  }
 }catch(err){self.postMessage({type:'error',message:String(err?.message||err).slice(0,600)})}finally{busy=false}
};
