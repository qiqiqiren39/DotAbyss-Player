import re,shutil,tempfile
from pathlib import Path
from paths import D,OFFLINE,read,write
from decode import raw,objects,hidden,imageio_ffmpeg
from portraits import FACE, canvas, stage_png
from PIL import Image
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
def sound(p,dst,kind,cache):
 b=raw(p);j=b.index(b'@UTF')
 with tempfile.TemporaryDirectory(dir=D/'staging') as td:
  ac=Path(td)/'s.acb'
  ac.write_bytes(b[j:j+8+int.from_bytes(b[j+4:j+8],'big')])
  if kind=='BGM':
   refs=[key.decode() for o in objects(p) if o.type.name=='MonoBehaviour' for key in re.findall(rb'[a-f0-9]{32}',o.get_raw_data())]
   banks=[f for ref in refs for f in (cache/ref).glob('*/'+dst.stem+'.awb_*') if f.stat().st_size]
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


from hashlib import sha256
from emotions import export as export_emotion
from import_scene import digest

def requirements(story):
    result=set()
    for cmd in story['scripts'][0]['commands']:
        # subimage can reference a background by its full UI/BG/Novel path.
        for arg in cmd['args']:
            leaf=re.split(r'[\\/]',arg.strip().lower())[-1]
            if re.fullmatch(r'abg\d+[a-z]?',leaf):result.add(leaf)
        action=cmd['command'].removeprefix('async')
        if action not in ('charaload','seplay','bgmplay','charaemo'):
            continue
        args=cmd['args']
        key=args[1].strip().lower()
        if action in ('seplay','bgmplay') and not re.fullmatch(r'(se|bgm)\d+',key):
            continue
        if key and key not in story['audio']['cues']:
            result.add(key)
    return result

def catalog_assets(bundles):
    result={}
    for n,p in bundles.values():
        match=re.search(r'_(?:novel|outgame|ingame)_(?:se|bgm)_((?:se|bgm)\d+)\.acb_',n)
        if match:
            key=match[1]
            rel='audio/'+('BGM/'+key+'.ogg' if key.startswith('bgm') else 'se/'+key+'.wav')
        elif (match:=re.search(r'charastand(\d{7,9}[gx]?)\.prefab_',n)):
            key=match[1]
            rel='chara/'+key
        elif (match:=re.search(r'_(abg\d+[a-z]?)\.png_',n)):
            key=match[1]
            rel='backgrounds/novel/'+key+'.png'
        elif (match:=re.search(r'charastand_prefabs_emo_([a-z]+)\.prefab_',n)):
            key=match[1]
            rel='emotion/charastand/parts/'+key
        else:
            continue
        if p or key not in result:
            result[key]=(n,p,rel)
    return result

def describe(base,rel,bundle):
    target=base/rel
    if target.is_dir():
        meta=read(target/'meta.json')
        names=['meta.json']
        if rel.startswith('chara/'):
            names+=['Body.png',*meta['faces'].values()]
        else:
            names.extend(Path(part['file']).name for part in meta['parts'])
        files=[target/name for name in names]
    else:
        files=[target]
    if not all(p.is_file() and p.stat().st_size for p in files):
        raise ValueError('公共素材不完整 '+rel)
    item=dict(bundle=bundle,files={p.relative_to(base).as_posix():digest(p) for p in files})
    if rel.startswith('backgrounds/'):
        with Image.open(target) as im:
            item['size']=dict(width=im.width,height=im.height)
    return item

def asset_paths(base,items):
    return {name:base/item.get('root','')/name for item in items.values() for name in item['files']}

def indexes(items,existing=None):
    result=existing or {}
    chars=result.setdefault('chara/index.json',dict(characters=[]))['characters']
    ids={x['id'] for x in chars}
    bg=result.setdefault('backgrounds/novel/index.json',dict(backgrounds={}))['backgrounds']
    for kind in ('se','BGM'):
        result.setdefault(f'audio/{kind}/index.json',dict(cues={}))
    for k,item in items.items():
        path=next(iter(item['files']))
        if path.startswith('chara/') and k.upper() not in ids:
            chars.append(dict(id=k.upper(),body='Body.png'))
        elif 'size' in item:
            bg[k]=item['size']
        elif path.startswith('audio/'):
            kind=path.split('/')[1]
            result[f'audio/{kind}/index.json']['cues'][k]=dict(name=k,category=kind.lower(),path=path)
    return result

class SharedAssets:
    """Prepare only referenced assets. Publish immutable files before the index."""
    def __init__(self,game_cache,bundles,scratch):
        self.cache=game_cache
        self.sources=catalog_assets(bundles)
        self.scratch=scratch
        self.ready={}

    def prepare(self,key):
        if key in self.ready:
            return self.ready[key]
        n,p,rel=self.sources[key]
        if not p or not p.is_file():
            raise ValueError('游戏缺少公共素材 '+key)
        dst=self.scratch/rel
        dst.parent.mkdir(parents=True,exist_ok=True)
        if rel.startswith('audio/'):
            sound(p,dst,dst.parent.name,self.cache)
        elif rel.startswith('chara/'):
            export_portrait(key,n,p,dst)
        elif rel.startswith('emotion/'):
            export_emotion(key,p,dst)
        else:
            img=next(x for x in objects(p) if x.type.name=='Texture2D').read().image
            stage_png(img,dst)
        item=describe(self.scratch,rel,n)
        self.ready[key]=item
        return item

    def ensure(self,story):
        keys=requirements(story)
        missing=keys-self.sources.keys()
        if missing:
            raise ValueError('游戏目录缺少素材 '+', '.join(sorted(missing)))
        return keys

    def save(self,key,previous,legacy):
        n,p,rel=self.sources[key]
        base=OFFLINE/'data'
        try:
            if previous and previous['bundle']==n:
                if all(digest(path)==previous['files'][name] for name,path in asset_paths(base,{key:previous}).items()):
                    return previous
            elif not previous and legacy.get(key)==n:
                return describe(base,rel,n)
        except (ValueError,OSError,KeyError):
            pass
        item=self.prepare(key)
        root='versions/'+sha256(str(sorted(item['files'].items())).encode()).hexdigest()
        for name,h in item['files'].items():
            dst=base/root/name
            if dst.exists() and digest(dst)==h:
                continue
            dst.parent.mkdir(parents=True,exist_ok=True)
            tmp=dst.with_suffix('.tmp')
            shutil.copyfile(self.scratch/name,tmp)
            if digest(tmp)!=h:
                raise ValueError('素材复制失败 '+key)
            tmp.replace(dst)
        return dict(item,root=root)
