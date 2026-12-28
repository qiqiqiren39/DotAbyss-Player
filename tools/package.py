"""Create a clean portable archive. Never package the working directory wholesale."""
from pathlib import Path
from zipfile import ZipFile, ZIP_DEFLATED
from hashlib import sha256
root=Path(__file__).resolve().parents[1]
import sys
name='DotAbyss-Player-v3.0.1-win64'
target=(Path(sys.argv[1]) if len(sys.argv)>1 else root)/(name+'.zip')
files=['THIRD_PARTY.md','启动播放器.exe','更新资源.cmd','使用说明.md','index.html','style.css','setup.html',
       'src/app.js','src/library.js','src/cinema.css','vendor/pixi.min.js','vendor/cubism4.min.js','vendor/live2dcubismcore.min.js']
files+=['tools/'+k+'.py' for k in 'paths offline_delete game tasks translations banks media catalog character_names clips decode emotions import_scene library novels portraits scenes server setup_ui shared'.split()]
for sub in ('tools/runtime','tools/vgm','tools/lib'):
 for p in (root/sub).rglob('*'):
  rel=p.relative_to(root)
  if not p.is_file() or p.suffix=='.pyc' or '__pycache__' in rel.parts:continue
  if sub=='tools/lib' and rel.parts[2].startswith(('playwright','greenlet','bin','include')):continue
  if any(x.lower() in ('tests','test','examples','.pytest_cache','direct_url.json') for x in rel.parts) or p.name.startswith(('_test','_ctypes_test','test_')):continue
  if not p.resolve().is_relative_to(root):raise ValueError(rel)
  files.append(rel.as_posix())
tmp=target.with_suffix('.part')
with ZipFile(tmp,'w',ZIP_DEFLATED,compresslevel=5) as z:
 for file in sorted(files):z.write(root/file,name+'/'+file)
with ZipFile(tmp) as z:
 if z.testzip() is not None:raise ValueError('ZIP 校验失败')
 if len(z.namelist())!=len(set(files)):raise ValueError('重复文件')
tmp.replace(target)
print(target,len(files),target.stat().st_size,sha256(target.read_bytes()).hexdigest())