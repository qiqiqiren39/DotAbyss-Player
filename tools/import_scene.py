"""Publish immutable scene manifests. No decoded media except the thumbnail."""
import hashlib,io,tempfile
from collections import defaultdict
import re
from decode import raw,moc,objects,script,fade
from banks import tracks
from clips import embedded

from paths import ASSETS,RECORDS

def digest(p):
 with p.open('rb') as f:return hashlib.file_digest(f,'sha256').hexdigest()

def archive(p):
 h=digest(p)
 dst=ASSETS/(h+'.bundle')
 if not dst.exists() or digest(dst)!=h:
  with tempfile.NamedTemporaryFile(dir=ASSETS,delete=False) as f:
   tmp=type(dst)(f.name)
   with p.open('rb') as src:
    import shutil
    shutil.copyfileobj(src,f)
  if digest(tmp)!=h:
   tmp.unlink()
   raise ValueError('缓存正在变化')
  tmp.replace(dst)
 return h

def intact(record):
 story=record['story']
 live=story['live2d']
 if not story['scripts'][0]['messages']:return False
 required={c['path'] for c in story['audio']['cues'].values()}
 if live.get('model3'):
  refs=record['model']['FileReferences']
  if not refs['Textures'] or not live['motions']:return False
  required.update([refs['Moc'],*refs['Textures'],*(m['path'] for m in live['motions'])])
 if not required.issubset(record['files']):return False
 return all(re.fullmatch('[a-f0-9]{64}',h) and digest(ASSETS/(h+'.bundle'))==h
            for h in {record['scriptBundle'],*(v[0] for v in record['files'].values())})

def thumbnail(p):
 img=next(t for t in objects(p) if t.type.name=='Texture2D').read().image
 img.thumbnail((640,360))
 out=io.BytesIO();img.save(out,'PNG')
 return out.getvalue()

def convert(i,g,archive=archive):
 text=next(p for n,p in g.items() if '.txt_' in n)
 s=script(next(t.read().m_Script for t in objects(text) if t.type.name=='TextAsset'),i)
 if not s['messages']:raise ValueError('缺少对白')
 live=any(f'l2d_{i}.prefab_' in n for n in g)
 if (i.endswith('2') or any(c.get('model') for c in s['commands'])) and not live:
  raise ValueError('缺少模型')
 needed=set(s['audioIds'])|{c['cue'] for c in s['commands'] if c['command']=='bgvplay' and c.get('cue')}
 files={};cues={};textures=[];motions=[];model=None;prefab=None;thumb=None
 for n,p in g.items():
  if '.acb_' in n:
   if not any(x.startswith('bgv_')==('_bgv.acb_' in n) for x in needed):continue
   h=archive(p)
   for k,names in tracks(p):
    path='audio/'+names[0]+'.wav'
    files[path]=[h,'wav',k]
    for name in names:cues[name]=dict(name=name,path=path,category='bgv' if name.startswith('bgv') else 'voice',subsong=k)
  elif 'story_s_hmr_' in n and p:
   thumb=thumbnail(p)
  elif live and f'l2d_{i}.asset_' in n:
   moc(p)
   model=f'moc/l2d_{i}.moc3'
   files[model]=[archive(p),'moc',None]
  elif live and f'l2d_{i}.prefab_' in n:
   prefab=p
   h=archive(p)
   for t in objects(p):
    if t.type.name!='Texture2D':continue
    x=t.read()
    if not re.fullmatch(r'texture_\d+|GrabMask',x.m_Name):continue
    path=f'textures/{x.m_Name}.png'
    textures.append(dict(name=x.m_Name,path=path,width=x.m_Width,height=x.m_Height))
    files[path]=[h,'texture',x.m_Name]
  elif live and '.fade.asset_' in n:
   m=fade(raw(p),metadata=True)
   if not re.fullmatch(r'[\w. -]+',m['name']):raise ValueError('动作名称异常')
   motions.append(m)
   files[m['path']]=[archive(p),'fade',None]
 if needed-cues.keys():raise ValueError('缺少语音 '+str(sorted(needed-cues.keys())[:2]))
 if live and not motions:
  motions,_=embedded(prefab)
  for m in motions:files[m['path']]=[files['textures/texture_00.png'][0],'clip',m['path']]
 textures.sort(key=lambda x:x['name'])
 motions.sort(key=lambda x:x['name'])
 obj=dict(moc=model,textures=textures,motions=motions)
 result=dict(scriptBundle=archive(text),story=dict(id=i,sourceId=i,scripts=[s],primaryScript=s['id'],live2d=obj,audio=dict(cues=cues,errors=[])),files=files)
 if live:
  if not model or not motions or 'textures/texture_00.png' not in files:raise ValueError('模型资源不足')
  groups=defaultdict(list)
  for m in motions:
   group=groups[m['group']]
   m['index']=len(group)
   group.append(dict(File=m['path'],FadeInTime=m['fadeInTime'],FadeOutTime=m['fadeOutTime']))
  refs=dict(Moc=model,Textures=[x['path'] for x in textures if x['name'].startswith('texture_')],Motions=groups)
  obj['model3']=i+'.model3.json'
  result['model']=dict(Version=3,FileReferences=refs,Groups=[],HitAreas=[])
 return result,thumb
