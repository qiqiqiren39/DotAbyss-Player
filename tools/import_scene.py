from decode import *
def convert(id,g):
 out=D/'staging'/id
 out.mkdir(parents=True,exist_ok=True)
 db=out/'parts.json'
 parts=read(db) if db.exists() else {}
 errors={}
 for n,p in g.items():
  if not p or n in parts:continue
  try:
   if '.fade.asset_' in n:
    m,curve=fade(raw(p))
    if not re.fullmatch(r'[\w. -]+',m['name']):raise ValueError('无效动作名')
    write(out/m['path'],curve)
    parts[n]=dict(motion=m)
   elif f'l2d_{id}.asset_' in n:
    path=f'moc/l2d_{id}.moc3'
    model(p,out/path)
    parts[n]=dict(moc=path)
   elif f'l2d_{id}.prefab_' in n:
    tex=textures(p,out)
    if not any(t['name']=='texture_00' for t in tex):raise ValueError('no texture')
    parts[n]=dict(textures=tex)
   elif 'story_s_hmr_' in n:
    x=next(t for t in objects(p) if t.type.name=='Texture2D')
    x.read().image.save(out/'thumb.png')
    parts[n]=dict(thumb='thumb.png')
   elif '.acb_' in n:
    parts[n]=dict(cues=audio(p,out))
   elif '.txt_' in n:
    text=next(t.read().m_Script for t in objects(p) if t.type.name=='TextAsset')
    s=script(text,id)
    (out/'textassets').mkdir(exist_ok=True)
    (out/s['text']).write_text(text,encoding='utf8')
    write(out/'script.json',s)
    parts[n]=dict(script=True)
   else:continue
   write(db,parts)
  except Exception as ex:errors[n]=repr(ex)
 active=[v for k,v in parts.items() if k in g]
 value=lambda k:next((v[k] for v in active if k in v),None)
 cues={key:c for part in active for key,c in part.get('cues',{}).items()}
 motions=sorted([v['motion'] for v in active if 'motion' in v],key=lambda m:m['name'])
 if not motions and value('moc'):
  from clips import embedded
  motions=embedded(next(p for n,p in g.items() if f'l2d_{id}.prefab_' in n),out)
 s=read(out/'script.json') if value('script') else {}
 needed=set(s.get('audioIds',[]))|{x['cue'] for x in s.get('commands',[]) if x['command']=='bgvplay' and x.get('cue')}
 missing=[n for n in g if n not in parts and any(x in n for x in ('.fade.asset_',f'l2d_{id}.prefab_',f'l2d_{id}.asset_','.acb_','.txt_'))]
 report=dict(id=id,errors=errors,missing=missing,cues=len(cues),missingCues=sorted(needed-set(cues)),messages=len(s.get('messages',[])),motions=len(motions),model=bool(value('moc')),textures=len(value('textures') or []))
 if not any('_l2d_' in n for n in g):
  report['ready']=bool(not errors and not missing and not report['missingCues'] and report['messages'])
  write(R/(id+'.json'),report)
  if report['ready']:
   live=dict(moc=None,textures=[],motions=[],animations=[],fadeMotions=[])
   write(out/'story.json',dict(id=id,sourceId=id,scripts=[s],primaryScript=s['id'],live2d=live,audio=dict(cues=cues,errors=[])))
  return report
 report['ready']=bool(not errors and not missing and not report['missingCues'] and report['messages'] and motions and value('textures') and value('moc') and s['audioIds'])
 write(R/(id+'.json'),report)
 if not report['ready']:return report
 groups=defaultdict(list)
 for m in motions:
  group=groups[m['group']]
  m['index']=len(group)
  group.append(dict(File=m['path'],FadeInTime=m['fadeInTime'],FadeOutTime=m['fadeOutTime']))
 refs=dict(Moc=value('moc'),Textures=[x['path'] for x in value('textures') if x['name'].startswith('texture_')],Motions=groups)
 write(out/(id+'.model3.json'),dict(Version=3,FileReferences=refs,Groups=[],HitAreas=[]))
 live=dict(moc=value('moc'),textures=value('textures'),motions=motions,model3=id+'.model3.json',animations=[],fadeMotions=[],monobehaviour=[])
 write(out/'live2d.json',live)
 write(out/'story.json',dict(id=id,sourceId=id,root='data_r18_all/pc/'+id,scripts=[s],primaryScript=s['id'],live2d=live,audio=dict(cues=cues,errors=[],decoder='vgmstream')))
 return report
