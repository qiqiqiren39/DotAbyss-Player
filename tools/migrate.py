"""One-shot local conversion; intentionally excluded from the release."""
from pathlib import Path
from zipfile import ZipFile
from hashlib import sha256
from collections import defaultdict
import sys,json

def read(p):
 return json.loads(p.read_text('utf-8-sig'))

def encode(obj):
 return json.dumps(obj,ensure_ascii=False,separators=(',',':')).encode()

def save(folder,name,manifest,entries):
 target=folder/(name+'.dapack')
 tmp=target.with_suffix('.part')
 hashes={}
 with ZipFile(tmp,'w') as z:
  for key,source in sorted(entries.items()):
   data=source.read_bytes() if isinstance(source,Path) else source
   h=sha256(data).hexdigest()
   if h not in z.NameToInfo:z.writestr(h,data)
   hashes[key]=h
  z.writestr('index.json',encode(dict(version=1,files=hashes,**manifest)))
 with ZipFile(tmp) as z:
  for h in set(hashes.values()):
   if sha256(z.read(h)).hexdigest()!=h:raise ValueError(h)
 tmp.replace(target)

def migrate(root,out):
 out.mkdir(parents=True,exist_ok=False)
 library=read(root/'library.json')
 groups=defaultdict(list)
 shared={}
 for row in library['stories']:
  if not row['pc']:groups[row['id'][:6]].append(row['id'])
 for actor,ids in groups.items():
  entries={}
  for i in ids:
   p=root/'data_r18_all/pc'/i
   t=read(p/'story.json')
   t.pop('root',None)
   lines=t.pop('localLines',[])
   entries[i+'/lines.json']=encode(lines)
   live=t['live2d']
   if live.get('model3'):
    live['moc']=live['moc']['path']
    for key in ['animations','fadeMotions','monobehaviour']:live.pop(key,None)
    refs=read(p/live['model3'])['FileReferences']
    for k in [refs['Moc'],*refs['Textures'],*[m['path'] for m in live['motions']]]:
     if not (p/k).is_file():raise FileNotFoundError(k)
   for cue in t['audio']['cues'].values():
    f=(p/cue['path']).resolve()
    if not f.is_relative_to(root) or not f.is_file():raise ValueError(f)
    if not f.is_relative_to(p):
     key='music/'+f.name
     shared[key]=f
     cue['path']='../'+key
    cue.pop('source',None)
   for f in p.rglob('*'):
    if f.is_file() and f.name!='story.json':entries[i+'/'+f.relative_to(p).as_posix()]=f
   entries[i+'/story.json']=encode(t)
  save(out,actor,dict(ids=ids,characters={actor:library['characterNames'][actor]}),entries)
 for f in (root/'data').rglob('*'):
  if f.is_file() and f.suffix in ('.json','.png','.wav','.ogg'):
   shared[f.relative_to(root).as_posix()]=f
 save(out,'shared',dict(ids=[]),shared)
 print(len(groups),sum(map(len,groups.values())),len(shared))

if __name__=='__main__':migrate(*[Path(p).resolve() for p in sys.argv[1:]])
