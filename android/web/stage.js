'use strict';

// Unity binds curves by CRC32 of the hierarchy path, not by parameter order.
function pathId(path) {
  let n = -1;
  for (const b of new TextEncoder().encode(path)) {
    n ^= b;
    for (let i=0;i<8;i++) n=(n>>>1)^((n&1)?0xedb88320:0);
  }
  return (~n)>>>0;
}

function readMotion(buffer, bindings, fade) {
  const v=new DataView(buffer);
  let p=0;
  const u=()=>{p+=4;return v.getUint32(p-4,true)};
  const f=()=>{p+=4;return v.getFloat32(p-4,true)};
  function str() {
    const n=u(), bytes=new Uint8Array(buffer,p,n);
    p=(p+n+3)&~3;
    return new TextDecoder().decode(bytes);
  }
  const rows=[];
  if(fade){
    p=28;str();str();p+=16;
    const count=u();
    if(count>4096)throw Error();
    const ids=Array.from({length:count},()=>pathId('Parameters/'+str()));
    if(u()!==count)throw Error();
    for(const id of ids){
      const pts=[], n=u();
      for(let i=0;i<n;i++){pts.push(f(),f());p+=20}
      p+=12;
      if(pts.length && bindings.has(id))rows.push([bindings.get(id),pts]);
    }
    return {rows,duration:v.getFloat32(buffer.byteLength-4,true)};
  }
  // SerializedFile 22, Unity mobile muscle clip with streamed, dense and constant curves.
  str();p+=1328;
  const end=u()*4+p;
  if(end+24>buffer.byteLength)throw Error();
  const values=new Map();
  function add(i,t,x){
    if(!Number.isFinite(x)||t>1e6)return;
    if(!values.has(i))values.set(i,[]);
    const a=values.get(i);
    t=Math.max(t,0);
    if(a.length && a[a.length-2]===t)a[a.length-1]=x;
    else a.push(t,x);
  }
  while(p<end){
    const t=f(), n=u();
    if(n>(end-p)/20)throw Error();
    for(let k=0;k<n;k++){const i=u();p+=12;add(i,t,f())}
  }
  const streamed=u(), frames=u(), dense=u(), rate=f(), begin=f();
  if(u()!==frames*dense || dense+streamed>4096)throw Error();
  if(dense)for(let j=0;j<frames;j++)
    for(let i=0;i<dense;i++)add(streamed+i,begin+j/rate,f());
  const constants=u();
  for(let i=0;i<constants;i++)add(streamed+dense+i,0,f());
  p+=4;
  const duration=f(), count=streamed+dense+constants;
  const limit=buffer.byteLength-28*count-4;
  // A curve count can also occur in the muscle index array. Validate actual paths.
  const start=p;
  for(p=limit;p>=start;p-=4){
    if(v.getUint32(p,true)!==count)continue;
    let match=false;
    for(let i=0;i<count;i++){
      if(bindings.has(v.getUint32(p+4+i*28,true))){match=true;break}
    }
    if(match)break;
  }
  if(p<start)throw Error('bindings');
  p+=4;
  for(let i=0;i<count;i++){
    const id=u();p+=24;
    if(bindings.has(id)&&values.has(i))rows.push([bindings.get(id),values.get(i)]);
  }
  return {rows,duration};
}

function sample(a,t){
  let lo=0,hi=a.length/2;
  while(lo+1<hi){
    const mid=(lo+hi)>>1;
    if(a[mid*2]<=t)lo=mid;else hi=mid;
  }
  const k=lo*2;
  if(k+2>=a.length || t<=a[k])return a[k+1];
  return a[k+1]+(a[k+3]-a[k+1])*(t-a[k])/(a[k+2]-a[k]);
}

// Unity uses these meshes as shader masks, not visible artwork. Cubism
// refreshes opacity on update, so filter only during the actual draw.
function filterShaderMasks(internal){
  const drawables=internal.coreModel._model.drawables;
  const masks=[];
  drawables.ids.forEach((id,i)=>{
    if(id.startsWith('Mosaic_')||id.startsWith('MosaicInsted_'))masks.push(i);
  });
  if(!masks.length)return;
  const saved=new Float32Array(masks.length);
  const draw=internal.draw;
  let reported=false;
  internal.draw=function(gl){
    const alpha=drawables.opacities;
    for(let i=0;i<masks.length;i++){
      saved[i]=alpha[masks[i]];
      alpha[masks[i]]=0;
    }
    try{
      const result=draw.call(this,gl);
      if(!reported&&saved.some(value=>value>0)){
        console.log('Stage masks '+masks.length+' active '+saved.filter(value=>value>0).length);
        reported=true;
      }
      return result;
    }finally{
      for(let i=0;i<masks.length;i++)alpha[masks[i]]=saved[i];
    }
  };
}

// Unity's UI canvas expands around 1920 x 1080. For the known Cubism
// canvas, treat the surrounding art as overscan, not part of the safe frame.
function stageScale(w,h,mw,mh,mode){
  if(mode==='native'&&mw===2176&&mh===1696){
    // Center 1920 units as measured in-game. Beyond 20:9 reveal more
    // of the sides instead of cropping further into the top and bottom.
    const minHeight=1920*9/20;
    return Math.min(w/1920,h/minHeight);
  }
  return Math.min(w/mw,h/mh);
}

// Draw after PIXI renders, before WebGL discards the frame. Only keep a
// small downsample and one transparent overlay while the option is enabled.
function installMosaic(app,model){
  const internal=model.internalModel, draw=internal.coreModel._model.drawables;
  const ids=[];
  draw.ids.forEach((name,i)=>{if(/^Mosaic(?:Insted)?_/.test(name))ids.push(i)});
  if(!ids.length)return;
  let layer,small,reported=false;
  app.ticker.add(()=>{
    if(!window.mosaic){
      if(layer){layer.remove();layer=small=null;reported=false;}
      return;
    }
    const src=app.view,w=src.width,h=src.height;
    if(!w||!h)return;
    if(!layer){
      small=document.createElement('canvas');
      layer=document.createElement('canvas');
      layer.style.cssText='position:absolute;inset:0;width:100%;height:100%;pointer-events:none';
      document.body.appendChild(layer);
    }
    if(layer.width!==w||layer.height!==h){
      layer.width=w;layer.height=h;
    }
    const ctx=layer.getContext('2d');
    ctx.clearRect(0,0,w,h);
    const scale=app.renderer.resolution;
    const path=new Path2D();
    let triangles=0;
    for(const i of ids){
      if(draw.opacities[i]<=0)continue;
      const v=internal.getDrawableVertices(i),ix=draw.indices[i];
      const points=[];
      for(let j=0;j<v.length;j+=2){
        const p=model.worldTransform.apply(new PIXI.Point(v[j],v[j+1]));
        points.push(p.x*scale,p.y*scale);
      }
      for(let j=0;j+2<ix.length;j+=3){
        const a=2*ix[j],b=2*ix[j+1],c=2*ix[j+2];
        path.moveTo(points[a],points[a+1]);
        path.lineTo(points[b],points[b+1]);
        path.lineTo(points[c],points[c+1]);
        path.closePath();
        triangles++;
      }
    }
    if(!triangles)return;
    const block=Math.max(2,Math.floor(Math.min(w/80,h/45)));
    const sw=Math.ceil(w/block),sh=Math.ceil(h/block);
    if(small.width!==sw||small.height!==sh){small.width=sw;small.height=sh;}
    small.getContext('2d').drawImage(src,0,0,sw,sh);
    ctx.save();
    ctx.clip(path);
    ctx.imageSmoothingEnabled=false;
    ctx.drawImage(small,0,0,w,h);
    ctx.restore();
    if(!reported){console.log('Stage mosaic triangles '+triangles);reported=true;}
  },null,PIXI.UPDATE_PRIORITY.LOW-1);
}

async function start(){
  const app=new PIXI.Application({resizeTo:window,backgroundColor:0x111621,autoDensity:true,
      resolution:Math.min(devicePixelRatio,2)});
  document.body.appendChild(app.view);
  const files=new Set(await (await fetch('clips.json')).json());
  const model=await PIXI.live2d.Live2DModel.from(location.origin+'/model.model3.json',{autoInteract:false});
  app.stage.addChild(model);
  const internal=model.internalModel, core=internal.coreModel._model;
  filterShaderMasks(internal);
  model.anchor.set(.5,.5);
  const fit=()=>{
    model.position.set(innerWidth/2,innerHeight/2);
    const mode=window.frameMode||'native';
    const scale=stageScale(innerWidth,innerHeight,internal.width,internal.height,mode);
    model.scale.set(scale);
    console.log('Stage frame '+mode+' '+internal.width+'x'+internal.height+
      ' viewport '+innerWidth+'x'+innerHeight+' scale '+scale.toFixed(4));
  };
  window.fitStage=fit;
  fit();window.addEventListener('resize',fit);
  const bindings=new Map();
  core.parameters.ids.forEach((id,i)=>bindings.set(pathId('Parameters/'+id),x=>core.parameters.values[i]=x));
  core.parts.ids.forEach((id,i)=>bindings.set(pathId('Parts/'+id),x=>core.parts.opacities[i]=x));
  const cache=new Map();
  let active=[],version=0;
  async function load(name){
    const file=['.fade','.clip'].map(ext=>name+ext).find(x=>files.has(x));
    if(!file)return null;
    if(!cache.has(file)){
      const data=await (await fetch(file)).arrayBuffer();
      let value;
      try{value=readMotion(data,bindings,file.endsWith('.fade'))}
      catch(e){console.log('Stage missing '+name+' '+e.message);return null}
      if(cache.size>=12)cache.delete(cache.keys().next().value);
      cache.set(file,value);
    }
    return cache.get(file);
  }
  async function applyPose(pose){
    const id=++version, next=[];
    try{
      for(const name of pose||['scene01_loop']){
        const current=active.find(a=>a.name===name);
        if(current){next.push(current);continue}
        const motion=await load(name);
        const loop=name.endsWith('_loop')?motion:await load(name+'_loop');
        if(id!==version)return;
        if(motion||loop)next.push({name,motion:motion||loop,loop,start:performance.now()});
      }
      if(id===version){
        active=next;
        console.log('Stage curves '+active.reduce((n,item)=>n+item.motion.rows.length,0));
      }
    }catch(e){console.log('Stage motion failed '+e.name)}
  }
  const defaults=core.parameters.defaultValues.slice(), parts=core.parts.opacities.slice();
  const mouthIds=Array.from(core.parameters.ids);
  let lip=null;
  window.speak=(suffix,values)=>{
    if(lip)core.parameters.values[lip.i]=lip.base;
    lip=null;
    if(!suffix||!values.length)return;
    for(const tail of [suffix,String(Number(suffix)),'']){
      const i=mouthIds.indexOf('ParamMouthOpenY'+tail);
      if(i<0)continue;
      lip={i,values,start:performance.now(),base:core.parameters.values[i]};
      console.log('Stage lip '+i+' samples '+values.length);
      break;
    }
  };
  let steps=[],cursor=0,started=0;
  window.playLine=(animate,visible)=>{
    window.speak('',[]);
    if(!animate||!visible){
      ++version;
      active=[];
      core.parameters.values.set(defaults);
      core.parts.opacities.set(parts);
    }
    if(!visible){steps=[];cursor=0;return;}
    steps=window.poseSteps||[];
    cursor=0;
    started=performance.now();
    applyPose(window.pose);
  };
  internal.on('beforeModelUpdate',()=>{
    const elapsed=performance.now()-started;
    const previous=cursor;
    while(cursor<steps.length && steps[cursor][0]<=elapsed)cursor++;
    if(cursor!==previous){
      const [ms,pose]=steps[cursor-1];
      console.log('Stage pose '+ms+' ms at '+Math.round(elapsed));
      applyPose(pose);
    }
    if(lip)core.parameters.values[lip.i]=lip.base;
    for(const item of active){
      let t=(performance.now()-item.start)/1000, motion=item.motion;
      if(t>=motion.duration && item.loop){
        t=(t-motion.duration)%(item.loop.duration||1);motion=item.loop;
      }
      for(const [set,points] of motion.rows)set(sample(points,t));
    }
    if(lip){
      const t=(performance.now()-lip.start)/50,k=Math.floor(t);
      if(k>=lip.values.length)lip=null;
      else{
        const strength=(lip.values[k]*(1-t+k)+(lip.values[k+1]||0)*(t-k))/100;
        lip.base=core.parameters.values[lip.i];
        core.parameters.values[lip.i]=lip.base+(core.parameters.maximumValues[lip.i]-lip.base)*strength;
      }
    }
  });
  installMosaic(app,model);
  console.log('Stage ready '+bindings.size);
}
start().catch(e=>console.log('Stage error '+e.name));
