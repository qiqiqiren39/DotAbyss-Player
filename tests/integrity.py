"""Read-only audit of a mounted historical collection."""
from pathlib import Path
import sys,json,posixpath,hashlib
from zipfile import ZipFile
sys.path.insert(0,str(Path.cwd()/'tools'))
from media import Media
m=Media()
lib=json.loads(m.get('library.json'))
assert len(m.packs.ids)==85
files={key.lower() for key in m.packs.files}
missing=set()
audio=motions=models=messages=0
def require(path):
 if path.lower() not in files and not (Path('PlayerData/offline')/path).is_file():missing.add(path)
for p in {p for p,h in m.packs.files.values()}:
 with ZipFile(p) as z:
  for h in set(json.loads(z.read('index.json'))['files'].values()):
   assert hashlib.sha256(z.read(h)).hexdigest()==h
for i in sorted(m.packs.ids):
 def get(path):return json.loads(m.get('media/'+i+'/'+path))
 t=get('story.json')
 lines=get('lines.json')
 script=t['scripts'][0]
 assert script['messages'] and len(lines)==len(script['messages']),i
 for line,msg in zip(lines,script['messages']):
  assert line['text'] and line['original']==msg['message'] and line['speaker']==msg['speaker'],i
 messages+=len(script['messages'])
 cues=t['audio']['cues']
 for cue in cues.values():
  require(posixpath.normpath(i+'/'+cue['path']))
  audio+=1
 for msg in script['messages']:
  if msg.get('voice') and msg['voice'] not in cues:missing.add(msg['voice'])
 live=t['live2d']
 if live.get('model3'):
  models+=1
  refs=get(live['model3'])['FileReferences']
  for f in [refs['Moc'],*refs['Textures']]:require(i+'/'+f)
  for motion in live['motions']:
   assert isinstance(get(motion['path'])['Curves'],list)
   motions+=1
 for c in script['commands']:
  a=c['args'];cmd=c['command'].removeprefix('async')
  if cmd=='charaload':
   prefix='data/chara/'+a[1].lower()+'/'
   require(prefix+'meta.json')
   require(prefix+'Body.png')
   key=prefix+'meta.json'
   if key in m.packs.files:
    meta=json.loads(m.packs.get(key))
    for face in meta['faces'].values():require(prefix+face)
  if cmd=='charaemo':require('data/emotion/charastand/parts/'+a[1].lower()+'/meta.json')
  if cmd=='bg':require('data/backgrounds/novel/'+a[0]+'.png')
  if cmd in ('seplay','bgmplay') and a[1] not in cues and a[1] not in ('BG_OFF','BGM_OFF'):
   require('data/audio/'+('se/'+a[1]+'.wav' if cmd=='seplay' else 'BGM/'+a[1]+'.ogg'))
print(len(m.packs.ids),models,motions,audio,messages,len(missing),sorted(missing)[:30])
assert models==28 and not missing
