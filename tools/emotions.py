from decode import *
from portraits import stage_png

def xy(vec):
 return dict(x=vec.x,y=vec.y)

def export(key,p,folder):
 assets=list(objects(p))
 rects={o.path_id:o.read() for o in assets if o.type.name=='RectTransform'}
 rect=next(x for x in rects.values() if not x.m_Father.m_PathID)
 game={x.m_GameObject.m_PathID:x for x in rects.values()}
 sprites={o.path_id:o for o in assets if o.type.name=='Sprite'}
 duration=next((o.read().m_MuscleClip.m_StopTime for o in assets if o.type.name=='AnimationClip' and o.peek_name().lower()=='emo_'+key),1)
 parts=[]
 folder.mkdir(parents=True,exist_ok=True)
 for o in assets:
  if o.type.name!='MonoBehaviour':continue
  tree=o.read_typetree()
  sprite=sprites.get(tree.get('m_Sprite',{}).get('m_PathID'))
  if not sprite:continue
  x=game[tree['m_GameObject']['m_PathID']]
  name=str(len(parts))+'.png'
  stage_png(sprite.read().image,folder/name)
  parts.append(dict(file=f'parts/{key}/{name}',position=xy(x.m_AnchoredPosition),size=xy(x.m_SizeDelta),pivot=xy(x.m_Pivot),localScale=xy(x.m_LocalScale)))
 if not parts:raise ValueError('缺少表情特效图层')
 root=dict(anchoredPosition=xy(rect.m_AnchoredPosition),sizeDelta=xy(rect.m_SizeDelta),pivot=xy(rect.m_Pivot),localScale=xy(rect.m_LocalScale))
 write(folder/'meta.json',dict(rootRect=root,id=key,parts=parts,duration=duration))

def emotions(bundles,versions,errors,required):
 for n,p in bundles.values():
  m=re.search(r'charastand_prefabs_emo_([a-z]+)\.prefab_',n)
  if not m:continue
  key=m[1]
  if key not in required:continue
  folder=D/'data/emotion/charastand/parts'/key
  if versions.get(key)==n and (folder/'meta.json').exists():continue
  try:
   if not p:raise ValueError('缺少缓存')
   with tempfile.TemporaryDirectory(dir=D/'staging') as temp:
    export(key,p,Path(temp))
    folder.mkdir(parents=True,exist_ok=True)
    for f in Path(temp).glob('*.png'):f.replace(folder/f.name)
    (Path(temp)/'meta.json').replace(folder/'meta.json')
   versions[key]=n
  except Exception as exc:errors[key]=str(exc)