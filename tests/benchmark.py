"""Run in a v3 build with a v3 build path as argument."""
import ctypes,sys,tempfile,shutil,time
from pathlib import Path
base=Path.cwd()
source=Path(sys.argv[1]).resolve()
ids=['10010100012','10020100012','10250100012','10310100012','10510100012']
with tempfile.TemporaryDirectory(dir=base/'staging') as scratch:
 root=Path(scratch)
 for name in ['tools','staging','store/assets','store/records','data_r18_all/pc']:
  (root/name).mkdir(parents=True)
 for f in (source/'tools').glob('*.py'):shutil.copy2(f,root/'tools')
 shutil.copytree(source/'tools/vgm',root/'tools/vgm')
 sys.path[:0]=[str(root/'tools'),str(source/'tools/lib')]
 import scenes
 assert scenes.D==root
 from paths import initialize
 from catalog import scan,locate
 initialize()
 groups,_,_=scan(locate())
 start=time.perf_counter()
 for i in ids:
  g=groups[i]
  scenes.install(i,g)
 elapsed=time.perf_counter()-start
 mem=(ctypes.c_size_t*10)()
 assert ctypes.windll.psapi.GetProcessMemoryInfo(ctypes.c_void_p(-1),mem,ctypes.sizeof(mem))
 size=sum(f.stat().st_size for name in ['PlayerData/offline/store'] for f in (root/name).rglob('*') if f.is_file())
 print(source,len(ids),elapsed,size,mem[1])
