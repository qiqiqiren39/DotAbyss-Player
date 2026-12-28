"""Serve the same logical filenames for archived Unity and ready-to-use packs."""
from collections import OrderedDict
from functools import lru_cache
from threading import RLock
from zipfile import ZipFile
import json,io,re,hashlib
from pathlib import Path
from paths import OFFLINE,INDEX,LOCALE,PACKS,read
from library import load,entry,stats,chapters
from shared import asset_paths,indexes
from import_scene import intact,digest,RECORDS,ASSETS
from decode import moc,objects,fade,raw
from clips import embedded
from banks import wav

def encode(obj):
 return json.dumps(obj,ensure_ascii=False,separators=(',',':')).encode()

@lru_cache(maxsize=32)
def manifest(i,rev):
 if not re.fullmatch(r'\d{11}',i) or not re.fullmatch('[a-f0-9]{64}',rev):raise KeyError(i)
 return read(RECORDS/i/rev/'manifest.json')

@lru_cache(maxsize=2)
def clips(p):
 return embedded(p)[1]

def decode(ref,source=None):
 h,kind,arg=ref
 if not re.fullmatch('[a-f0-9]{64}',h):raise ValueError('无效摘要')
 p=source[h] if source is not None else ASSETS/(h+'.bundle')
 if digest(p)!=h:raise ValueError('原包损坏')
 if kind=='moc':return moc(p)
 if kind=='wav':return wav(p,arg)
 if kind=='fade':return encode(fade(raw(p))[1])
 if kind=='clip':return encode(clips(p)[arg])
 if kind=='texture':
  x=next(t for t in objects(p) if t.type.name=='Texture2D' and t.peek_name()==arg)
  out=io.BytesIO()
  x.read().image.save(out,'PNG',compress_level=1)
  return out.getvalue()
 raise KeyError(kind)

class Packs:
 def __init__(self,folder):
  self.opened={}
  self.files={}
  self.lookup={}
  self.names={}
  self.ids=set()
  if not folder:return
  for p in sorted(Path(folder).glob('*.dapack')):
   with ZipFile(p) as z:
    meta=json.loads(z.read('index.json'))
    if meta['version']!=1:raise ValueError('请更新资源包')
    for key,h in meta['files'].items():
     if not re.fullmatch('[a-f0-9]{64}',h) or key in self.files:raise ValueError(key)
     self.files[key]=(p,h)
     self.lookup[key.casefold()]=key
    self.names.update(meta.get('characters',{}))
    self.ids.update(meta['ids'])
 def get(self,key):
  p,h=self.files[key]
  if p not in self.opened:self.opened[p]=ZipFile(p)
  data=self.opened[p].read(h)
  if hashlib.sha256(data).hexdigest()!=h:raise ValueError('个人资源损坏')
  return data

 def merge(self,lib):
  rows=lib['stories']
  for i in self.ids & lib['records'].keys():
   try:
    if intact(manifest(i,lib['records'][i])):continue
   except (OSError,KeyError,IndexError,AttributeError,TypeError,ValueError):pass
   del lib['records'][i]
   rows[:]=[r for r in rows if r['id']!=i]
  for i in sorted(self.ids-lib['records'].keys()):
   t=json.loads(self.get(i+'/story.json'))
   row=entry(i,t,False,False)
   thumb=i[:-1]+'2/thumb.png'
   if thumb in self.files:row['thumb']='media/'+thumb
   name=lib['characterNames'].setdefault(i[:6],self.names[i[:6]])['cn']
   lines=json.loads(self.get(i+'/lines.json'))
   row.update(name=name,title=name+' · '+i,new=False,cn=any(x.get('text') for x in lines))
   locale=LOCALE/(i+'.json')
   if locale.exists():
    table=read(locale)
    row.update(translation=table['version'],cn=row['cn'] or bool(table['table']))
   rows.append(row)
  rows.sort(key=lambda row:row['id'])
  lib.update(stats=stats(rows),characters=chapters(row['id'] for row in rows))
  return lib

class Media:
 def __init__(self):
  self.lock=RLock()
  self.packs=Packs(PACKS)
  self.stamp=None
  self.cache=OrderedDict()
  self.size=0

 def refresh(self):
  stamp=INDEX.stat().st_mtime_ns if INDEX.exists() else 0
  if stamp==self.stamp:return
  lib=load()
  manifest.cache_clear()
  self.assets={name.casefold():p for name,p in asset_paths(OFFLINE/'data',lib.get('shared',{})).items()}
  existing={}
  for name in indexes({}):
   p=OFFLINE/'data'/name
   if p.is_file():existing[name]=read(p)
  self.indexes=indexes(lib.get('shared',{}),existing)
  self.emotions={p.parent.name for p in (OFFLINE/'data/emotion/charastand/parts').glob('*/meta.json')}
  self.emotions.update(path.split('/')[-2] for path in list(self.assets)+list(self.packs.files)
                       if 'emotion/charastand/parts/' in path and path.endswith('/meta.json'))
  self.packs.merge(lib)
  self.records=lib['records']
  self.library=encode({k:v for k,v in lib.items() if k not in ('shared','records')})
  self.cache.clear()
  clips.cache_clear()
  self.size=0
  self.stamp=stamp

 def resolve(self,path):
  if path=='library.json':return self.library
  if path.startswith('data/'):
   name=path[5:]
   if name in self.indexes:
    public=self.indexes[name].copy()
    if path in self.packs.files:
     private=json.loads(self.packs.get(path))
     for k,v in private.items():
      if isinstance(v,dict):public[k]={**v,**public.get(k,{})}
      elif isinstance(v,list):public[k]=list({x['id']:x for x in v+public.get(k,[])}.values())
    return encode(public)
   local=self.assets.get(name.casefold(),OFFLINE/path)
   if local.is_file() and local.resolve().is_relative_to((OFFLINE/'data').resolve()):
    return local.read_bytes()
   packed=self.packs.lookup.get(path.casefold())
   if packed:return self.packs.get(packed)
   raise KeyError(path)
  key=path.removeprefix('media/')
  i,_,name=key.partition('/')
  if i not in self.records:return self.packs.get(key)
  rev=self.records[i]
  rec=manifest(i,rev)
  if name=='thumb.png':return (RECORDS/i/rev/name).read_bytes()
  return scene_data(rec,name)
 def get(self,path):
  with self.lock:
   self.refresh()
   if path in self.cache:
    self.cache.move_to_end(path)
    return self.cache[path]
   data=self.resolve(path)
   self.cache[path]=data
   self.size+=len(data)
   while self.size>256*1024**2 or len(self.cache)>256:
    self.size-=len(self.cache.popitem(last=False)[1])
   return data


def scene_data(rec,name,source=None):
 if name=='story.json':return encode(rec['story'])
 if name=='lines.json':return b'[]'
 if name==rec['story']['live2d'].get('model3'):return encode(rec['model'])
 return decode(rec['files'][name],source)
