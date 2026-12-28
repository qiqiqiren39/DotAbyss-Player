from collections import Counter
from concurrent.futures import ThreadPoolExecutor
from threading import Event
import re
from paths import LOCALE, read, write

CACHE_DIR = LOCALE

def prefetch(ids,manifest,progress=print):
 from character_names import digest, fetch, CDN
 stop=Event()
 def one(scene):
  if stop.is_set():return scene,None,"absent","同步已停止"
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
   if n%10==0:
    try:progress(f'同步翻译 {n}/{len(ids)}')
    except Exception:
     stop.set()
     raise
 return versions,errors,stats
