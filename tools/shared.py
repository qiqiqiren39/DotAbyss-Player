from decode import *
from portraits import FACE, canvas, stage_png, audit
from PIL import Image
def portrait(key,bundle,p,folder):
 with tempfile.TemporaryDirectory(dir=D/'staging') as temp:
  staged=Path(temp)/key
  export_portrait(key,bundle,p,staged)
  if folder.exists():
   raise ValueError('已有不完整立绘目录，保留待核对')
  staged.rename(folder)

def export_portrait(key,bundle,p,folder):
 folder.mkdir(parents=True,exist_ok=True)
 (folder/'faces').mkdir(exist_ok=True)
 names={'Body':'bodyRect','Pose':'poseRect','FaceContent':'faceContentRect','EffectPos':'effectRect','EmotionPos':'emotionRect','StandZoomPos':'zoomRect'}
 meta=dict(id=key.upper(),sourceBundle=bundle,files={'body':'Body.png'},faces={},spriteSizes={})
 for item in objects(p):
  if item.type.name=='Sprite':
   x=item.read();name=x.m_Name
   if not re.fullmatch('[a-zA-Z0-9_]+',name):continue
   dest='Body.png' if name=='Body' else 'faces/'+name.lower()+'.png'
   if name!='Body':meta['faces'][name.lower()]=dest
   img=x.image
   if FACE.fullmatch(name):img,_=canvas(x,img)
   meta['spriteSizes'][name]=dict(width=img.width,height=img.height)
   stage_png(img,folder/dest)
  if item.type.name=='RectTransform':
   x=item.read();name=x.m_GameObject.read().m_Name
   field='rootRect' if name.startswith('CharaStand') else names.get(name)
   if not field:continue
   rect={}
   for attr in ('AnchoredPosition','SizeDelta','AnchorMin','AnchorMax','Pivot','LocalPosition','LocalScale'):
    vec=getattr(x,'m_'+attr)
    rect[attr[0].lower()+attr[1:]]=dict(x=vec.x,y=vec.y)
   rect['worldPosition']=rect['anchoredPosition']
   meta[field]=rect
 if not (folder/'Body.png').exists() or (key.endswith(('g','x')) and not (folder/'faces/normal.png').exists()):raise ValueError('portrait incomplete')
 write(folder/'meta.json',meta)
def sound(p,dst,kind):
 b=raw(p);j=b.index(b'@UTF')
 with tempfile.TemporaryDirectory(dir=D/'staging') as td:
  ac=Path(td)/'s.acb'
  ac.write_bytes(b[j:j+8+int.from_bytes(b[j+4:j+8],'big')])
  if kind=='BGM':
   refs=[key.decode() for o in objects(p) if o.type.name=='MonoBehaviour' for key in re.findall(rb'[a-f0-9]{32}',o.get_raw_data())]
   banks=[f for ref in refs for f in (CACHE/ref).glob('*/'+dst.stem+'.awb_*') if f.stat().st_size]
   if not banks:raise ValueError('缺少音乐音频包')
   shutil.copyfile(max(banks,key=lambda f:f.stat().st_mtime),ac.with_suffix('.awb'))
   ac=ac.with_suffix('.awb')
  wav=Path(td)/'s.wav'
  hidden([D/'tools/vgm/vgmstream-cli.exe','-i','-s','1','-o',wav,ac],capture_output=True,check=True)
  if kind=='BGM':
   ogg=wav.with_suffix('.ogg')
   hidden([imageio_ffmpeg.get_ffmpeg_exe(),'-v','error','-i',wav,'-c:a','libvorbis','-q:a','5',ogg],capture_output=True,check=True)
   ogg.replace(dst)
  else:wav.replace(dst)

def shared(required,progress=print):
 base=D/'data'
 char=base/'chara'
 bg=base/'backgrounds/novel'
 for path in (char,bg,base/'audio/se',base/'audio/BGM',D/'staging'):path.mkdir(parents=True,exist_ok=True)
 errors={}
 bundles=read(R/'bundles.json')
 versions=read(R/'shared-versions.json') if (R/'shared-versions.json').exists() else {}
 count=0
 for n,p in bundles.values():
  a=re.search(r'_(?:novel|outgame|ingame)_(?:se|bgm)_((?:se|bgm)\d+)\.acb_',n)
  c=re.search(r'charastand(\d{7,9}[gx]?)\.prefab_',n)
  b=re.search(r'_(abg\d+[a-z]?)\.png_',n)

  if not (a or c or b):continue
  key=(a or c or b)[1]
  if key not in required and not (c and key[:6] in required):continue
  try:
   if a:
    kind='BGM' if key.startswith('bgm') else 'se'
    dest=base/'audio'/kind/(key+('.ogg' if kind=='BGM' else '.wav'))
   elif c:dest=char/key/'meta.json'
   else:dest=bg/(key+'.png')
   if dest.is_file() and dest.stat().st_size and versions.get(key)==n:
    if not c:continue
    try:
     meta=read(dest)
     if (dest.parent/'Body.png').is_file() and all((dest.parent/f).is_file() for f in meta['faces'].values()):continue
    except (OSError,ValueError,KeyError):pass
   if not p:raise ValueError("缺少缓存")
   if a:sound(p,dest,kind)
   elif c:
    with tempfile.TemporaryDirectory(dir=D/'staging') as td:
     temp=Path(td)/key
     export_portrait(key,n,p,temp)
     target=char/key
     old=char/(key+'.previous')
     if old.exists() and not target.exists():old.rename(target)
     if target.exists():target.rename(old)
     try:temp.rename(target)
     except:
      if old.exists():old.rename(target)
      raise
     if old.exists():shutil.rmtree(old)
   else:
    img=next(x for x in objects(p) if x.type.name=='Texture2D').read().image
    with tempfile.TemporaryDirectory(dir=D/'staging') as td:
     tmp=Path(td)/dest.name
     stage_png(img,tmp)
     tmp.replace(dest)
   versions[key]=n
   count+=1
   if count%25==0:
    write(R/'shared-versions.json',versions)
    progress(f'已导入 {count} 项公共素材')
  except Exception as e:errors[key]=str(e)
 write(R/'shared-versions.json',versions)
 from emotions import emotions
 emotions(bundles,versions,errors,required)
 write(R/'shared-versions.json',versions)
 audit(bundles)
 characters=[dict(id=f.parent.name.upper(),body='Body.png') for f in sorted(char.glob('*/meta.json')) if re.fullmatch(r'\d{9}[gx]',f.parent.name)]
 write(char/'index.json',dict(characters=characters))
 backgrounds={}
 for f in bg.glob('*.png'):
  with Image.open(f) as im:backgrounds[f.stem]=dict(width=im.width,height=im.height)
 write(bg/'index.json',dict(backgrounds=backgrounds))
 stats=dict(backgrounds=len(backgrounds),portraits=len(characters),updated=count)
 for kind,ext in [('BGM','*.ogg'),('se','*.wav')]:
  folder=base/'audio'/kind
  cues={f.stem:dict(name=f.stem,category=kind.lower(),path=f.relative_to(base).as_posix()) for f in folder.glob(ext)}
  write(folder/'index.json',dict(cues=cues))
  stats[kind]=len(cues)
 write(R/'shared.json',dict(errors=errors,**stats))
 progress(f'公共素材 {stats}，待核对 {len(errors)}')

def dependencies(records):
 result=set()
 for i,rev in records.items():
  t=read(D/'store/records'/i/rev/'manifest.json')['story']
  result.add(i[:6])
  for c in t['scripts'][0]['commands']:
   for arg in c['args']:
    key=arg.strip().lower()
    if re.fullmatch(r'abg\d+[a-z]?|(?:bgm|se)\d+|\d{7,9}[gx]?',key):result.add(key)
    if 'charaemo' in c['command'].lower():result.add(key)
    if 'charaload' in c['command'].lower() and key[:6].isdigit():result.add(key[:6])
 return result
