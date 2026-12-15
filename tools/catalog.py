from pathlib import Path
import json,re,shutil,datetime
from collections import defaultdict
D=Path(__file__).resolve().parents[1]
import os
CONFIG=D/'userdata/game.json'
def locate():
 chosen=os.environ.get('DOTABYSS_GAME')
 if not chosen and CONFIG.exists():
  try:chosen=json.loads(CONFIG.read_text('utf8')).get('game')
  except (ValueError,AttributeError,OSError):pass
 if chosen:return Path(chosen)/'ドットアビスX_Data/Caches'
 for drive in 'CDEFGHIJKLMNOPQRSTUVWXYZAB':
  for base in ['DMM/Games','DMMGamePlayer/Games','Games']:
   path=Path(drive+':/')/base/'dotabyss_x_cl/ドットアビスX_Data/Caches'
   if path.is_dir():return path
 return None
CACHE=locate()
CAT=Path.home()/'AppData/LocalLow/EXNOA LLC_/ドットアビスX/com.unity.addressables'
R=D/'reports'
R.mkdir(exist_ok=True)
def write(p,data):
 p.parent.mkdir(exist_ok=True,parents=True)
 tmp=p.with_suffix('.tmp')
 tmp.write_text(json.dumps(data,ensure_ascii=False,indent=1),encoding='utf8')
 tmp.replace(p)
def read(p):return json.loads(p.read_text(encoding='utf-8-sig'))
def scan():
 if not CACHE or not CACHE.is_dir():raise ValueError('未找到游戏缓存，请选择游戏根目录并完成批量下载')
 if not any(CAT.glob('*.bin')):raise ValueError('请先在当前 Windows 用户下启动游戏并完成批量下载')
 catalog=max(CAT.glob('*.bin'),key=lambda p:p.stat().st_mtime)
 names={m[1].decode():m[0].decode() for m in re.finditer(rb'[\w.-]+_([a-f0-9]{32})\.bundle',catalog.read_bytes())}
 files={p.parent.name:p for p in CACHE.glob('*/*/__data') if p.stat().st_size}
 groups=defaultdict(dict)
 for h,n in names.items():
  m=re.search(r'hmr_(\d{11})(?!\d)',n)
  if m:groups[m[1]][n]=files.get(h)
  thumb=re.search(r'story_s_hmr_(\d{10})\.png_',n)
  if thumb:groups[thumb[1]+'2'][n]=files.get(h)
 existing={p.name for p in (D/'data_r18_all/pc').glob('*') if p.is_dir()}
 scenes={}
 for id,g in sorted(groups.items()):
  if not any('_l2d_' in n for n in g):continue
  missing=[n for n,p in g.items() if p is None]
  scenes[id]=dict(new=id not in existing,total=len(g),cached=len(g)-len(missing),missing=missing)
 info=dict(time=datetime.datetime.now().isoformat(),count=len(files),bytes=sum(p.stat().st_size for p in files.values()),free=shutil.disk_usage(D).free,scenes=scenes)
 write(R/'cache.json',info)
 write(R/'bundles.json',{h:[n,str(files[h]) if h in files else None] for h,n in names.items()})
 return groups,scenes
if __name__=='__main__':scan()
