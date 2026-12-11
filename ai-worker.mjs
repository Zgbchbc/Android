/* SlideView local inference: images never leave the worker. */
let libPromise,model;
const cdn='https://cdn.jsdelivr.net/npm/@huggingface/transformers@3.8.1/dist/';
const revision='7aaa8a27c987ae9452a60443a7afeb6b2a52843a';
async function library(native){
 if(!libPromise)libPromise=(async()=>{let lib,base;try{lib=await import('./vendor/ai/transformers.web.min.js');base=new URL('./vendor/ai/',self.location.href).href}catch(e){if(native)throw Error('Локальный модуль ИИ отсутствует');lib=await import(cdn+'transformers.web.min.js');base=cdn}
 lib.env.localModelPath=new URL('./vendor/models/',self.location.href).href;lib.env.allowLocalModels=true;lib.env.allowRemoteModels=!native;lib.env.useBrowserCache=true;if(lib.env.backends?.onnx?.wasm){lib.env.backends.onnx.wasm.numThreads=1;lib.env.backends.onnx.wasm.wasmPaths=base}
 return lib})().catch(e=>{libPromise=null;throw e});return libPromise
}
async function load(native){
 const lib=await library(native);if(model)return {lib,model};
 model=await lib.pipeline('background-removal','Xenova/modnet',{device:'wasm',dtype:'fp32',revision,progress_callback:p=>self.postMessage({type:'progress',file:String(p.file||'').slice(0,100),progress:Number(p.progress)||0,status:String(p.status||'')})});
 return {lib,model}
}
let busy=false;
self.onmessage=async e=>{if(busy)return;busy=true;let d=e.data;try{
 if(d.kind!=='portrait'||!Number.isInteger(d.width)||!Number.isInteger(d.height)||d.width<1||d.height<1||d.width>1024||d.height>1024||!(d.pixels instanceof ArrayBuffer)||d.pixels.byteLength!==d.width*d.height*4)throw Error('Некорректное изображение');
 const {lib,model}=await load(!!d.native);self.postMessage({type:'status',text:'Модель загружена. Обработка…'});
 {let rgba=new Uint8ClampedArray(d.pixels),rgb=new Uint8ClampedArray(d.width*d.height*3);for(let i=0,j=0;i<rgba.length;i+=4,j+=3){rgb[j]=rgba[i];rgb[j+1]=rgba[i+1];rgb[j+2]=rgba[i+2]}let im=new lib.RawImage(rgb,d.width,d.height,3),out=(await model(im))[0];if(!out||out.channels!==4||out.width!==d.width||out.height!==d.height)throw Error('Unexpected image result');let data=new Uint8ClampedArray(out.data);for(let i=0;i<data.length;i+=4){data[i]=rgba[i];data[i+1]=rgba[i+1];data[i+2]=rgba[i+2];data[i+3]=Math.round(data[i+3]*rgba[i+3]/255)}self.postMessage({type:'image',width:out.width,height:out.height,pixels:data.buffer},[data.buffer])}

 }catch(err){self.postMessage({type:'error',message:String(err?.message||err).slice(0,350)})}finally{busy=false}};
