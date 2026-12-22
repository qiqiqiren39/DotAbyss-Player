"""Exercise updates in a scratch store, with one real scene from the local game."""
from pathlib import Path
from unittest.mock import patch
import tempfile,sys
sys.path.insert(0,str(Path.cwd()/'tools'))
import scenes,import_scene,library,shared
from catalog import D,R,read,write
i='10010100012'
g={n:Path(p) for n,p in read(R/'bundles.json').values() if 'hmr_'+i in n or 'story_s_hmr_'+i[:-1]+'.png_' in n}
with tempfile.TemporaryDirectory(dir=D/'staging') as tmp:
 root=Path(tmp)
 for mod in [import_scene,scenes,library,shared]:
  mod.D=root
  mod.R=root/'reports'
  mod.RECORDS=root/'store/records'
  mod.ASSETS=root/'store/assets'
 scenes.ASSETS.mkdir(parents=True)
 rev,changed=scenes.install(i,g)
 assert changed
 empty=dict.fromkeys(g)
 assert scenes.install(i,empty)==(rev,False)
 path=scenes.RECORDS/i/rev/'manifest.json'
 record=read(path)
 target=scenes.ASSETS/(next(iter(record['files'].values()))[0]+'.bundle')
 original=target.read_bytes()
 target.write_bytes(bytes(len(original)))
 assert not scenes.intact(record)
 assert scenes.install(i,g)==(rev,True)
 assert target.read_bytes()==original and scenes.intact(read(path))
 def offline(lib,scripts,progress):
  lib.update(characterNames={i[:6]:dict(cn='test')})
 with patch.object(library,'shared',return_value=None),patch.object(library,'update',offline):
  library.publish({i:g},{i:rev},[i],{})
  library.publish({}, {},[],{})
  index=root/'library.json'
  assert read(index)['records']=={i:rev}
  before=index.read_bytes()
  try:
   with patch.object(scenes,'write',side_effect=InterruptedError):
    scenes.install(i,dict(g,changed=None))
  except InterruptedError:pass
  else:raise AssertionError('no interruption')
  assert index.read_bytes()==before and scenes.intact(read(path))
  assert scenes.install(i,dict(g,changed=None))[1]
 print('OK: reuse, empty cache, same-size corruption, interrupted publication and retry')
