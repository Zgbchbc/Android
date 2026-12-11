/* SlideView local inference: images never leave the worker. */
let libPromise,model,modelKind;
const cdn='https://cdn.jsdelivr.net/npm/@huggingface/transformers@3.8.1/dist/';
const revision='7aaa8a27c987ae9452a60443a7afeb6b2a52843a';
async function library(native){
 if(!libPromise)libPromise=(async()=>{let lib,base;try{lib=await import('./vendor/ai/transformers.web.min.js');base=new URL('./vendor/ai/',self.location.href).href}catch(e){if(native)throw Error('Локальный модуль ИИ отсутствует');lib=await import(cdn+'transformers.web.min.js');base=cdn}
 lib.env.localModelPath=new URL('./vendor/models/',self.location.href).href;lib.env.allowLocalModels=true;lib.env.allowRemoteModels=!native;lib.env.useBrowserCache=true;if(lib.env.backends?.onnx?.wasm){lib.env.backends.onnx.wasm.numThreads=1;lib.env.backends.onnx.wasm.wasmPaths=base}
 return lib})().catch(e=>{libPromise=null;throw e});return libPromise
}
async function load(kind,native,quality){
 let lib=await library(native);let key=kind==='portrait'?kind:'text:'+quality;if(modelKind===key&&model)return {lib,model};
 if(model){await model.dispose?.();model=null;modelKind=null}
 let options={device:'wasm',dtype:kind==='portrait'?'fp32':'q4',progress_callback:p=>self.postMessage({type:'progress',file:String(p.file||'').slice(0,100),progress:Number(p.progress)||0,status:String(p.status||'')})};
 if(kind==='portrait'){lib.env.allowLocalModels=true;lib.env.allowRemoteModels=!native;options.revision=revision;model=await lib.pipeline('background-removal','Xenova/modnet',options)}else{lib.env.allowLocalModels=false;lib.env.allowRemoteModels=true;model=await lib.pipeline('text-generation',quality==='light'?'onnx-community/Qwen2.5-0.5B-Instruct':'onnx-community/Qwen2.5-1.5B-Instruct',options)}
 modelKind=key;return {lib,model}
}
let busy=false;
self.onmessage=async e=>{if(busy)return;busy=true;let d=e.data;try{
 const {lib,model}=await load(d.kind,!!d.native,d.quality==='light'?'light':'smart');self.postMessage({type:'status',text:'Модель загружена. Обработка…'});
 if(d.kind==='portrait'){let rgba=new Uint8ClampedArray(d.pixels),rgb=new Uint8ClampedArray(d.width*d.height*3);for(let i=0,j=0;i<rgba.length;i+=4,j+=3){rgb[j]=rgba[i];rgb[j+1]=rgba[i+1];rgb[j+2]=rgba[i+2]}let im=new lib.RawImage(rgb,d.width,d.height,3),out=(await model(im))[0];if(!out||out.channels!==4||out.width!==d.width||out.height!==d.height)throw Error('Unexpected image result');let data=new Uint8ClampedArray(out.data);for(let i=0;i<data.length;i+=4){data[i]=rgba[i];data[i+1]=rgba[i+1];data[i+2]=rgba[i+2];data[i+3]=Math.round(data[i+3]*rgba[i+3]/255)}self.postMessage({type:'image',width:out.width,height:out.height,pixels:data.buffer},[data.buffer])}
 else{let out=await model([{role:'system',content:'You are a careful multilingual assistant specializing in presentations and educational documents. Answer the actual request in the language of the user. For a slide outline provide clear headings and concise useful facts. Do not invent facts or citations. If uncertain, say so. Avoid repeating the question or producing irrelevant text.'},{role:'user',content:String(d.prompt).slice(0,4000)}],{max_new_tokens:Math.min(768,Math.max(32,d.tokens||384)),do_sample:false,repetition_penalty:1.12,return_full_text:false});let text=out?.[0]?.generated_text;if(Array.isArray(text))text=text.at(-1)?.content;if(typeof text!=='string'||!text.trim())throw Error('Empty model output');self.postMessage({type:'text',text:text.trim()})}
 }catch(err){self.postMessage({type:'error',message:String(err?.message||err).slice(0,350)})}finally{busy=false}};
