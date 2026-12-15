from collections import Counter
from concurrent.futures import ThreadPoolExecutor
from threading import Event
import re
from catalog import D, R, read, write

ASSETS = D/'data_r18_all'
CACHE_DIR = ASSETS/'locale'

def prefetch(ids,manifest,progress=print):
 from character_names import digest, fetch, CDN
 stop=Event()
 def one(scene):
  key='novels/hmr_'+scene
  target=CACHE_DIR/(scene+'.json')
  expected=manifest.get(key)
  version=None
  try:
   saved=read(target)
   if digest(key,saved['table'])==saved['version']:version=saved['version']
  except (ValueError, KeyError, OSError, TypeError):pass
  error=None
  if expected and expected!=version:
   try:
    if stop.is_set():raise RuntimeError('暂缓同步，请稍后重试')
    if not re.fullmatch('[0-9a-f]{32}',expected):raise ValueError('无效版本')
    candidate=fetch(CDN+key+'.json')
    if not candidate or digest(key,candidate)!=expected:raise ValueError('剧情校验失败')
    write(target,dict(version=expected,table=candidate))
    return scene,expected,'downloaded',None
   except Exception as exc:error=str(exc)
  return scene,version,'cached' if version else 'absent',error
 versions={};errors={};stats=Counter();failures=0
 with ThreadPoolExecutor(4) as pool:
  for n,(scene,version,kind,error) in enumerate(pool.map(one,ids),1):
   if error:
    errors[scene]=error
    failures+=1
    if failures>=8:stop.set()
   elif kind=='downloaded':failures=0
   versions[scene]=version
   stats[kind]+=1
   if n%50==0:progress(f'同步翻译 {n}/{len(ids)}')
 return versions,errors,stats

def sync_novels(library,manifest,progress=print):
 rows=library['stories']
 versions,errors,stats=prefetch([s['id'] for s in rows],manifest,progress)
 lines=Counter();fallback={}
 for row in rows:
  scene=row['id']
  version=versions[scene]
  table=read(CACHE_DIR/(scene+'.json'))['table'] if version else {}
  data=read(ASSETS/row['path'])
  local=data.get('localLines',[])
  counts=Counter()
  for i,m in enumerate(data['scripts'][0]['messages']):
   if not m['message']:continue
   line=local[i] if i<len(local) else {}
   valid=line.get('original')==m['message'] and line.get('speaker')==m['speaker'] and line.get('text','').strip()
   counts['upstream' if (table.get(m['message']) or '').strip() else 'local' if valid else 'ja']+=1
  translated=counts['upstream']+counts['local']
  lines.update(counts)
  row.update(translation=version,cn=bool(translated),partial=bool(translated and counts['ja']))
  stats['upstream' if counts['upstream'] else 'local' if counts['local'] else 'ja']+=1
  if counts['ja']:fallback[scene]=counts
 library['stats']['cn']=sum(s['cn'] for s in rows)
 write(R/'translations.json',dict(scenes=stats,lines=lines,errors=errors,fallback=fallback))
 progress(f"中文 {library['stats']['cn']}/{len(rows)}，同步失败 {len(errors)}")